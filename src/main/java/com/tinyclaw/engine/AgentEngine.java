package com.tinyclaw.engine;

import com.tinyclaw.context.Compactor;
import com.tinyclaw.context.PromptComposer;
import com.tinyclaw.context.RecoveryManager;
import com.tinyclaw.context.Session;
import com.tinyclaw.observability.Span;
import com.tinyclaw.observability.TraceContext;
import com.tinyclaw.provider.LlmProvider;
import com.tinyclaw.schema.Message;
import com.tinyclaw.schema.Role;
import com.tinyclaw.schema.ToolCall;
import com.tinyclaw.schema.ToolResult;
import com.tinyclaw.tool.ToolRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The core ReAct (Reasoning + Acting) loop engine.
 * <p>
 * <ul>
 *   <li>4-arg constructor (provider, registry, enableThinking, planMode)</li>
 *   <li>Run(ctx, session, reporter) with full tracing</li>
 *   <li>Two-phase: Thinking then Action</li>
 *   <li>Concurrent tool execution via virtual threads</li>
 * </ul>
 */
public class AgentEngine implements AgentRunner {
    private static final Logger log = LoggerFactory.getLogger(AgentEngine.class);

    private final LlmProvider provider;
    private final ToolRegistry registry;
    private final boolean enableThinking;
    private final boolean planMode;
    private final Compactor compactor;
    private final RecoveryManager recovery;
    private final ReminderInjector reminderInjector;

    private static final int WORKING_MEMORY_LIMIT = 20;
    private static final int MAX_SUB_TURNS = 10;

    /** Virtual-thread-per-task executor for concurrent tool execution. */
    private final ExecutorService toolExecutor = Executors.newThreadPerTaskExecutor(
            Thread.ofVirtual().name("tool-", 0).factory());

    public AgentEngine(LlmProvider provider, ToolRegistry registry, boolean enableThinking, boolean planMode) {
        this.provider = provider;
        this.registry = registry;
        this.enableThinking = enableThinking;
        this.planMode = planMode;
        this.compactor = new Compactor(200_000, 6);
        this.recovery = new RecoveryManager();
        this.reminderInjector = new ReminderInjector();
    }

    /**
     * Run the main ReAct loop against an existing session.
     *
     * @param traceCtx root trace context (may be null)
     * @param session  the conversation session
     * @param reporter output callback (may be null)
     */
    public void run(TraceContext traceCtx, Session session, Reporter reporter) {
        log.info("[Engine] 唤醒会话 [{}]，锁定工作区: {} (PlanMode: {}, EnableThinking: {})",
                session.id(), session.workDir(), planMode, enableThinking);

        
        TraceContext runCtx = traceCtx != null
                ? traceCtx.startSpan("Agent.Run")
                : null;

        if (runCtx != null) {
            Span rootSpan = runCtx.currentSpan();
            rootSpan.addAttribute("SessionID", session.id());
            rootSpan.addAttribute("WorkDir", session.workDir());
        }

        try {
            PromptComposer composer = new PromptComposer(Path.of(session.workDir()), planMode);
            String systemPrompt = composer.compose();

            int turnCount = 0;
            while (true) {
                turnCount++;
                log.debug("[Engine] Starting turn {}", turnCount);

                
                TraceContext turnCtx = runCtx != null ? runCtx.startSpan("Turn-" + turnCount) : null;

                try {
                    // Get available tool definitions
                    var availableTools = registry.getAvailableTools();

                    // Get working memory (last 20)
                    List<Message> workingMemory = session.getWorkingMemory(WORKING_MEMORY_LIMIT);

                    // Insert dummy user message if first message is not from User
                    if (!workingMemory.isEmpty() && workingMemory.get(0).role() != Role.USER) {
                        Message dummyUser = Message.user("[系统占位符] 这是为了保持上下文连贯性而注入的断点标记。请继续执行你刚才的任务。");
                        List<Message> augmented = new ArrayList<>();
                        augmented.add(dummyUser);
                        augmented.addAll(workingMemory);
                        workingMemory = augmented;
                    }

                    // Build context history: system prompt + working memory
                    List<Message> contextHistory = new ArrayList<>();
                    contextHistory.add(Message.system(systemPrompt));
                    contextHistory.addAll(workingMemory);

                    // Compact if context is too large
                    List<Message> compactedContext = compactor.compact(contextHistory);

                    if (turnCtx != null) {
                        turnCtx.currentSpan().addAttribute("context_message_count", compactedContext.size());
                    }

                    // --- Phase 1: Thinking ---
                    String currentTurnThinkingContent = "";
                    if (enableThinking) {
                        if (reporter != null) reporter.onThinking();

                        
                        TraceContext thinkCtx = turnCtx != null ? turnCtx.startSpan("LLM.Thinking") : null;
                        Message thinkResponse = provider.generate(compactedContext, List.of());
                        if (thinkCtx != null) thinkCtx.endSpan();

                        if (thinkResponse != null && thinkResponse.content() != null && !thinkResponse.content().isBlank()) {
                            currentTurnThinkingContent = thinkResponse.content();
                            compactedContext.add(thinkResponse);
                        }
                    }

                    // --- Phase 2: Action ---
                    TraceContext actCtx = turnCtx != null ? turnCtx.startSpan("LLM.Action") : null;
                    Message actionResponse = provider.generate(compactedContext, availableTools);
                    if (actCtx != null) actCtx.endSpan();

                    // Combine thinking + action content
                    String combinedContent = (currentTurnThinkingContent + "\n" +
                            (actionResponse.content() != null ? actionResponse.content() : "")).trim();
                    List<ToolCall> toolCalls = actionResponse.toolCalls() != null
                            ? actionResponse.toolCalls()
                            : List.of();

                    Message assistantMsg = Message.assistantWithTools(combinedContent, toolCalls);
                    session.append(assistantMsg);

                    // Report the message to the user
                    if (reporter != null && actionResponse.content() != null && !actionResponse.content().isBlank()) {
                        reporter.onMessage(actionResponse.content());
                    }

                    // If no tool calls, the task is complete
                    if (toolCalls.isEmpty()) {
                        log.info("[Engine] Task completed in {} turns", turnCount);
                        break;
                    }

                    // --- Execute tool calls concurrently ---
                    
                    var execResult = executeToolsConcurrently(turnCtx, toolCalls, reporter);
                    List<Message> observationMessages = execResult.observations;

                    // Append all tool results to session
                    for (Message obs : observationMessages) {
                        session.append(obs);
                    }

                    // Dead-loop detection: Go checks the FIRST tool (idx == 0)
                    ToolCall firstCall = toolCalls.get(0);
                    Message reminder = reminderInjector.checkAndInject(firstCall, execResult.firstResult);
                    if (reminder != null) {
                        session.append(reminder);
                    }

                } finally {
                    if (turnCtx != null) turnCtx.endSpan();
                }
            }
        } catch (Exception e) {
            log.error("[Engine] Run failed: {}", e.getMessage(), e);
            throw e;
        } finally {
            if (runCtx != null) {
                runCtx.endSpan();
            }
        }
    }

    /**
     * Run a sub-agent with read-only tools.
     */
    @Override
    public String runSub(String taskPrompt, ToolRegistry readOnlyRegistry, Reporter reporter) {
        String subSystemPrompt = """
                你是一个专门负责深度探索的探路者 (Explorer Subagent)。
                你的任务是根据主架构师的指令，在当前工作区内仔细阅读代码、查阅日志，搜集足够的信息。

                【核心纪律】
                1. 你必须、且只能依靠内置工具（如 bash 的 find/grep，或 read_file）去寻找答案。绝对不允许凭空捏造或猜测！
                2. 如果你没有找到确切的答案，你必须继续使用工具深入搜索。
                3. 当且仅当你找到了确切的线索后，停止调用工具，直接输出一段纯文本作为你的终极汇报。主架构师会根据你的汇报来做下一步决策。""";

        List<Message> contextHistory = new ArrayList<>();
        contextHistory.add(Message.system(subSystemPrompt));
        contextHistory.add(Message.user(taskPrompt));

        int turnCount = 0;
        while (true) {
            turnCount++;
            if (turnCount > MAX_SUB_TURNS) {
                throw new RuntimeException("子智能体探索过于深入，超过 " + MAX_SUB_TURNS + " 轮被强制召回，请主 Agent 给它更明确的指令");
            }

            var availableTools = readOnlyRegistry.getAvailableTools();
            List<Message> compactedContext = compactor.compact(contextHistory);

            Message actionResponse = provider.generate(compactedContext, availableTools);
            contextHistory.add(actionResponse);

            // If no tool calls, sub-agent is done
            if (actionResponse.toolCalls() == null || actionResponse.toolCalls().isEmpty()) {
                return actionResponse.content();
            }

            // Execute tools concurrently (passing reporter for sub-agent visibility)
            var execResult = executeToolsConcurrently(null, actionResponse.toolCalls(), reporter);
            contextHistory.addAll(execResult.observations);
        }
    }

    /**
     * Result of concurrent tool execution: observation messages + first tool's result.
     */
    private record ExecResult(List<Message> observations, ToolResult firstResult) {}

    /**
     * Execute all tool calls concurrently using virtual threads.
     * Returns (observations, firstToolResult) for dead-loop detection.
     */
    private ExecResult executeToolsConcurrently(TraceContext turnCtx, List<ToolCall> toolCalls, Reporter reporter) {
        int n = toolCalls.size();
        @SuppressWarnings("unchecked")
        CompletableFuture<Message>[] futures = new CompletableFuture[n];
        
        var firstResultRef = new java.util.concurrent.atomic.AtomicReference<ToolResult>();

        for (int i = 0; i < n; i++) {
            ToolCall call = toolCalls.get(i);
            final int idx = i;
            futures[i] = CompletableFuture.supplyAsync(() -> {
                // Execute through registry (creates trace span, reporter in ctx for middleware)
                ToolResult result = registry.execute(turnCtx, call);

                // Report and apply recovery
                String finalOutput = result.output();
                if (result.isError()) {
                    finalOutput = recovery.analyzeAndInject(call.name(), result.output());
                }

                if (reporter != null) {
                    String display = finalOutput.length() > 200 ? finalOutput.substring(0, 200) + "... (已截断)" : finalOutput;
                    reporter.onToolResult(call.name(), display, result.isError());
                }

                
                if (idx == 0) {
                    firstResultRef.set(result);
                }

                return Message.toolResult(call.id(), finalOutput);
            }, toolExecutor);
        }

        // Wait for all (matching sync.WaitGroup)
        try {
            CompletableFuture.allOf(futures).join();
        } catch (Exception e) {
            log.error("Tool execution error: {}", e.getMessage());
        }

        List<Message> observations = new ArrayList<>();
        for (CompletableFuture<Message> f : futures) {
            try {
                observations.add(f.get());
            } catch (Exception e) {
                log.error("Failed to get tool result: {}", e.getMessage());
            }
        }

        return new ExecResult(observations, firstResultRef.get());
    }

}
