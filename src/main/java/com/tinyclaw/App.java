package com.tinyclaw;

import com.tinyclaw.context.Session;
import com.tinyclaw.context.SessionManager;
import com.tinyclaw.engine.AgentEngine;
import com.tinyclaw.engine.TerminalReporter;
import com.tinyclaw.observability.CostTracker;
import com.tinyclaw.observability.Span;
import com.tinyclaw.observability.TraceContext;
import com.tinyclaw.observability.Tracer;
import com.tinyclaw.provider.LlmProvider;
import com.tinyclaw.provider.ProviderConfig;
import com.tinyclaw.provider.ZhipuOpenAiProvider;
import com.tinyclaw.schema.Message;
import com.tinyclaw.tool.BashTool;
import com.tinyclaw.tool.EditFileTool;
import com.tinyclaw.tool.ReadFileTool;
import com.tinyclaw.tool.ToolRegistry;
import com.tinyclaw.tool.WriteFileTool;

import java.nio.file.Path;
import java.time.Duration;

/**
 * CLI entry point for tiny-claw-feishu.
 * <p>
 * Usage: tiny-claw-feishu -prompt "your task" [-dir /path/to/workdir] [-session session_id]
 */
public class App {

    public static void main(String[] args) {
        // Parse arguments
        String prompt = null;
        String workDirStr = ".";
        String sessionId = "cli_default_session";

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "-prompt" -> { if (i + 1 < args.length) prompt = args[++i]; }
                case "-dir" -> { if (i + 1 < args.length) workDirStr = args[++i]; }
                case "-session" -> { if (i + 1 < args.length) sessionId = args[++i]; }
                case "-h", "--help" -> {
                    System.out.println("用法: java-tiny-claw -prompt \"你的任务描述\" [-dir /path/to/workdir] [-session session_id]");
                    System.exit(0);
                }
            }
        }

        if (prompt == null || prompt.isBlank()) {
            System.err.println("用法: java-tiny-claw -prompt \"你的任务描述\" [-dir /path/to/workdir] [-session session_id]");
            System.exit(1);
        }

        // 解析工作区路径
        Path workDir = Path.of(workDirStr).toAbsolutePath().normalize();
        String apiKey = System.getenv("ZHIPU_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            System.err.println("请设置 ZHIPU_API_KEY 环境变量");
            System.exit(1);
        }

        System.out.println("==================================================");
        System.out.println("🚀 启动 java-tiny-claw CLI 引擎...");
        System.out.println("📁 锁定工作区: " + workDir);
        System.out.println("==================================================");

        // 初始化 LLM Provider
        String modelName = "glm-4.5-air";
        LlmProvider realProvider = new ZhipuOpenAiProvider(ProviderConfig.builder()
                .apiKey(apiKey)
                .baseUrl("https://open.bigmodel.cn/api/paas/v4")
                .model(modelName)
                .timeout(Duration.ofSeconds(60))
                .build());

        // 获取持久化 Session
        Session session = SessionManager.GLOBAL.getOrCreate(sessionId, workDir.toString());

        // CostTracker 包装
        LlmProvider trackedProvider = new CostTracker(realProvider, modelName, session);

        // 初始化工具注册表
        ToolRegistry registry = new ToolRegistry();
        registry.register(new ReadFileTool(workDir));
        registry.register(new WriteFileTool(workDir));
        registry.register(new BashTool(workDir));
        registry.register(new EditFileTool(workDir));

        // 初始化引擎
        AgentEngine engine = new AgentEngine(trackedProvider, registry, false, true);

        // 初始化链路追踪 Root Span
        Span rootSpan = new Span("CLI.TaskRun");
        rootSpan.addAttribute("Prompt", prompt);
        rootSpan.addAttribute("WorkDir", workDir.toString());
        TraceContext traceCtx = new TraceContext(rootSpan);

        // 初始化终端报告器
        TerminalReporter reporter = new TerminalReporter();

        System.out.println("\n🎯 收到任务: " + prompt + "\n");

        // 将用户的 Prompt 压入 Session 记忆
        session.append(Message.user(prompt));

        long startTime = System.currentTimeMillis();
        try {
            // 运行引擎
            engine.run(traceCtx, session, reporter);

            long durationMs = System.currentTimeMillis() - startTime;
            System.out.println("\n==================================================");
            System.out.println("✨ 任务圆满结束。总耗时: " + (durationMs / 1000.0) + "s");
            System.out.println("💰 Session 累计花费: ¥" + String.format("%.6f", session.totalCostCNY())
                    + " | Token: Input " + session.totalPromptTokens()
                    + ", Output " + session.totalCompletionTokens());
            System.out.println("==================================================");

        } catch (Exception e) {
            System.err.println("\n💥 引擎运行崩溃: " + e.getMessage());
            e.printStackTrace();
            System.exit(1);
        } finally {
            rootSpan.end();
            Tracer.exportTraceToFile(rootSpan, workDir, session.id());
        }
    }
}
