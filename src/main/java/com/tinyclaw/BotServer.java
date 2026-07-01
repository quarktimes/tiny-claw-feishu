package com.tinyclaw;

import com.lark.oapi.core.request.EventReq;
import com.lark.oapi.core.response.EventResp;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.tinyclaw.engine.AgentEngine;
import com.tinyclaw.engine.Reporter;
import com.tinyclaw.feishu.ApprovalManager;
import com.tinyclaw.feishu.FeishuBot;
import com.tinyclaw.observability.CostTracker;
import com.tinyclaw.provider.LlmProvider;
import com.tinyclaw.provider.ProviderConfig;
import com.tinyclaw.provider.ZhipuOpenAiProvider;
import com.tinyclaw.schema.ToolResult;
import com.tinyclaw.tool.BashTool;
import com.tinyclaw.tool.EditFileTool;
import com.tinyclaw.tool.ReadFileTool;
import com.tinyclaw.tool.ToolRegistry;
import com.tinyclaw.tool.WriteFileTool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Server entry point for the Feishu bot mode.
 * Uses Feishu SDK's EventDispatcher for webhook handling (auto challenge response).
 */
public class BotServer {
    private static final Logger log = LoggerFactory.getLogger(BotServer.class);

    public static void main(String[] args) throws IOException {
        System.out.println("🚀 正在启动 java-tiny-claw AgentOps 飞书服务端...");

        String apiKey = System.getenv("ZHIPU_API_KEY");
        if (apiKey == null || apiKey.isBlank()) {
            System.err.println("❌ 请先导出 ZHIPU_API_KEY 环境变量");
            System.exit(1);
        }

        // 1. 设定工作区
        Path workDir = Path.of(System.getProperty("user.dir"), "workspace").toAbsolutePath().normalize();
        Files.createDirectories(workDir);
        log.info("📁 工作区: {}", workDir);

        // 2. 初始化 LLM Provider
        String modelName = "glm-4.5-air";
        LlmProvider llmProvider = new ZhipuOpenAiProvider(ProviderConfig.builder()
                .apiKey(apiKey)
                .baseUrl("https://open.bigmodel.cn/api/paas/v4")
                .model(modelName)
                .timeout(Duration.ofSeconds(60))
                .build());

        // 3. 初始化工具注册表
        ToolRegistry registry = new ToolRegistry();
        registry.register(new ReadFileTool(workDir));
        registry.register(new WriteFileTool(workDir));
        registry.register(new EditFileTool(workDir));
        registry.register(new BashTool(workDir));

        
        registry.use((ctx, call) -> {
            String argsStr = call.arguments() != null ? call.arguments().toString() : "";
            if (ApprovalManager.isDangerousCommand(call.name(), argsStr)) {
                String taskId = call.id();
                log.info("[Middleware] 拦截到高危操作: {}, 触发审批...", call.name());
                Reporter r = ctx != null ? ctx.reporter() : null;
                ApprovalManager.ApprovalResult result = ApprovalManager.GLOBAL.waitForApproval(
                        taskId, call.name(), argsStr, r);
                if (!result.allowed()) {
                    return ToolResult.error(call.id(), "操作被拒绝: " + result.reason());
                }
            }
            return null;
        });
        log.info("🛡️ 安全防御 Middleware 已挂载。");

        // 5. 动态 Factory
        FeishuBot.AgentEngineFactory engineFactory = session -> {
            LlmProvider trackedProvider = new CostTracker(llmProvider, modelName, session);
            return new AgentEngine(trackedProvider, registry, false, false);
        };

        // 6. 初始化飞书 Bot (SDK 自动处理 challenge/加密/验证)
        FeishuBot bot = new FeishuBot(engineFactory, workDir.toString());

        // 7. 启动 HTTP Server — 将请求转发给 SDK 的 EventDispatcher
        HttpServer server = HttpServer.create(new InetSocketAddress(48080), 0);
        server.createContext("/webhook/event", new SdkWebhookHandler(bot));
        server.setExecutor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());

        log.info("📡 Webhook 服务已启动，监听端口 48080...");
        log.info("    SDK EventDispatcher 已挂载 (自动处理 URL 验证/加密/事件路由)");
        server.start();
    }

    /**
     * HTTP handler that handles URL verification challenge manually,
     * then forwards real events to the SDK's EventDispatcher.
     * This avoids SDK challenge verification issues with empty verifyToken.
     */
    static class SdkWebhookHandler implements HttpHandler {
        private final FeishuBot bot;

        SdkWebhookHandler(FeishuBot bot) {
            this.bot = bot;
        }

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    exchange.sendResponseHeaders(405, -1);
                    return;
                }

                byte[] bodyBytes = exchange.getRequestBody().readAllBytes();
                String bodyStr = new String(bodyBytes, StandardCharsets.UTF_8);

                // Check for URL verification challenge (handle before SDK)
                var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                var root = mapper.readTree(bodyStr);
                if ("url_verification".equals(root.path("type").asText())) {
                    String challenge = root.path("challenge").asText("");
                    String resp = "{\"challenge\":\"" + challenge + "\"}";
                    log.info("[Webhook] URL verification challenge, responding: {}", resp);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, resp.length());
                    try (OutputStream os = exchange.getResponseBody()) {
                        os.write(resp.getBytes(StandardCharsets.UTF_8));
                    }
                    return;
                }

                // Build EventReq for SDK
                EventReq eventReq = new EventReq();
                eventReq.setBody(bodyBytes);
                eventReq.setHttpPath(exchange.getRequestURI().toString());

                Map<String, List<String>> headers = new HashMap<>();
                for (var entry : exchange.getRequestHeaders().entrySet()) {
                    headers.put(entry.getKey(), entry.getValue());
                }
                eventReq.setHeaders(headers);

                // Delegate to SDK's EventDispatcher
                EventResp eventResp = bot.handleEventReq(eventReq);

                // Write SDK response back
                if (eventResp.getHeaders() != null) {
                    for (var entry : eventResp.getHeaders().entrySet()) {
                        if (entry.getValue() != null && !entry.getValue().isEmpty()) {
                            exchange.getResponseHeaders().put(entry.getKey(), entry.getValue());
                        }
                    }
                }

                byte[] respBody = eventResp.getBody() != null ? eventResp.getBody() : new byte[0];
                exchange.sendResponseHeaders(eventResp.getStatusCode() > 0 ? eventResp.getStatusCode() : 200,
                        respBody.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(respBody);
                }

            } catch (Throwable e) {
                log.error("[Webhook] Handler error: {}", e.getMessage(), e);
                String errorResp = "{\"code\":-1,\"msg\":\"error\"}";
                exchange.sendResponseHeaders(500, errorResp.length());
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(errorResp.getBytes(StandardCharsets.UTF_8));
                }
            }
        }
    }
}
