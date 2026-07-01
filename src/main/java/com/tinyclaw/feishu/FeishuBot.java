package com.tinyclaw.feishu;

import com.lark.oapi.Client;
import com.lark.oapi.core.enums.AppType;
import com.lark.oapi.core.request.EventReq;
import com.lark.oapi.core.response.EventResp;
import com.lark.oapi.event.EventDispatcher;
import com.lark.oapi.service.im.ImService;
import com.lark.oapi.service.im.v1.model.P2MessageReceiveV1;
import com.tinyclaw.context.Session;
import com.tinyclaw.context.SessionManager;
import com.tinyclaw.engine.AgentEngine;
import com.tinyclaw.observability.Span;
import com.tinyclaw.observability.TraceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.Executors;

/**
 * Feishu (Lark) bot using the official SDK.
 */
public class FeishuBot {
    private static final Logger log = LoggerFactory.getLogger(FeishuBot.class);

    private final Client client;
    private final String workDir;
    private final AgentEngineFactory factory;
    private final EventDispatcher eventDispatcher;

    private final java.util.concurrent.ExecutorService agentExecutor = Executors.newThreadPerTaskExecutor(
            Thread.ofVirtual().name("feishu-agent-", 0).factory());

    @FunctionalInterface
    public interface AgentEngineFactory {
        AgentEngine create(Session session);
    }

    public FeishuBot(AgentEngineFactory factory, String workDir) {
        String appId = System.getenv("FEISHU_APP_ID");
        String appSecret = System.getenv("FEISHU_APP_SECRET");
        String encryptKey = System.getenv("FEISHU_ENCRYPT_KEY");
        String verifyToken = System.getenv("FEISHU_VERIFY_TOKEN");

        if (appId == null || appId.isBlank() || appSecret == null || appSecret.isBlank()) {
            throw new IllegalStateException("请设置 FEISHU_APP_ID 和 FEISHU_APP_SECRET 环境变量");
        }

        
        this.client = Client.newBuilder(appId, appSecret)
                .appType(AppType.SELF_BUILT)
                .build();

        this.workDir = workDir;
        this.factory = factory;

        
        EventDispatcher.Builder dispatcherBuilder = EventDispatcher.newBuilder(
                verifyToken != null ? verifyToken : "",
                encryptKey != null ? encryptKey : "");

        
        dispatcherBuilder.onP2MessageReceiveV1(new ImService.P2MessageReceiveV1Handler() {
            @Override
            public void handle(P2MessageReceiveV1 event) throws Exception {
                handleMessageEvent(event);
            }
        });

        
        dispatcherBuilder.onP2MessageReadV1(new ImService.P2MessageReadV1Handler() {
            @Override
            public void handle(com.lark.oapi.service.im.v1.model.P2MessageReadV1 event) throws Exception {
                // Quietly ignore read events
            }
        });

        this.eventDispatcher = dispatcherBuilder.build();
    }

    
    public EventDispatcher getEventDispatcher() {
        return eventDispatcher;
    }

    /** Delegate an EventReq to the SDK's EventDispatcher. */
    public EventResp handleEventReq(EventReq eventReq) throws Throwable {
        return eventDispatcher.handle(eventReq);
    }

    
    private void handleMessageEvent(P2MessageReceiveV1 event) {
        try {
            var data = event.getEvent();
            if (data == null || data.getMessage() == null) return;

            String rawContent = data.getMessage().getContent();
            String chatId = data.getMessage().getChatId();

            if (rawContent == null || chatId == null) return;

            // Parse text content from Feishu's JSON format: {"text":"..."}
            String content = rawContent;
            if (content.startsWith("{\"text\":")) {
                var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                content = mapper.readTree(content).path("text").asText();
            }

            final String finalContent = content;
            log.info("[Feishu] 收到会话 {} 消息: {}", chatId, finalContent);

            // Intercept approval commands
            if (finalContent.startsWith("approve ")) {
                String taskId = finalContent.substring("approve ".length()).trim();
                ApprovalManager.GLOBAL.resolveApproval(taskId, true, "人类管理员已批准操作");
                log.info("[Feishu] 会话 {}: ✅ 已为您批准任务 {}", chatId, taskId);
                return;
            }
            if (finalContent.startsWith("reject ")) {
                String taskId = finalContent.substring("reject ".length()).trim();
                ApprovalManager.GLOBAL.resolveApproval(taskId, false, "人类管理员认为该操作存在极高风险，已无情拒绝");
                log.info("[Feishu] 会话 {}: 🚫 已拒绝任务 {}", chatId, taskId);
                return;
            }

            // Dispatch agent run in a virtual thread
            final String finalChatId = chatId;
            agentExecutor.submit(() -> handleAgentRun(finalChatId, finalContent));

        } catch (Exception e) {
            log.error("[Feishu] Error handling message event: {}", e.getMessage(), e);
        }
    }

    
    private void handleAgentRun(String chatId, String prompt) {
        FeishuReporter reporter = new FeishuReporter(client, chatId);

        try {
            Session session = SessionManager.GLOBAL.getOrCreate(chatId, workDir);
            session.append(com.tinyclaw.schema.Message.user(prompt));

            
            Span rootSpan = new Span("AgentOps.Run");
            TraceContext traceCtx = TraceContext.withReporter(rootSpan, reporter);

            AgentEngine engine = factory.create(session);
            engine.run(traceCtx, session, reporter);

        } catch (Exception e) {
            log.error("[Feishu] Agent 运行崩溃: {}", e.getMessage(), e);
            reporter.sendMsg("❌ Agent 运行崩溃: " + e.getMessage());
        }
    }
}
