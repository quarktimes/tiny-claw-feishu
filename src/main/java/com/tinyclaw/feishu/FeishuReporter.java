package com.tinyclaw.feishu;

import com.lark.oapi.Client;
import com.lark.oapi.service.im.v1.model.CreateMessageReq;
import com.lark.oapi.service.im.v1.model.CreateMessageReqBody;
import com.tinyclaw.engine.Reporter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reporter that sends agent activity to a Feishu chat using the official SDK.
 */
public class FeishuReporter implements Reporter {
    private static final Logger log = LoggerFactory.getLogger(FeishuReporter.class);

    private final Client client;
    private final String chatId;

    public FeishuReporter(Client client, String chatId) {
        this.client = client;
        this.chatId = chatId;
    }

    @Override
    public void onThinking() {
        sendMsg("🤔 模型正在慢思考 (Thinking)...");
    }

    @Override
    public void onToolCall(String toolName, String args) {
        String display = args.length() > 100 ? args.substring(0, 100) + "..." : args;
        sendMsg("🛠️ **正在执行工具**：`" + toolName + "`\n参数：`" + display + "`");
    }

    @Override
    public void onToolResult(String toolName, String result, boolean isError) {
        if (isError) {
            String display = result != null && result.length() > 200 ? result.substring(0, 200) + "..." : result;
            sendMsg("⚠️ **执行报错** (" + toolName + ")：\n" + display);
        } else {
            sendMsg("✅ **执行成功** (" + toolName + ")");
        }
    }

    @Override
    public void onMessage(String content) {
        if (content == null || content.isBlank()) return;
        sendMsg(content);
    }

    /**
     * Send a text message using the SDK.
     */
    public void sendMsg(String text) {
        try {
            String contentJson = "{\"text\":\"" + escapeJson(text) + "\"}";

            CreateMessageReqBody body = new CreateMessageReqBody();
            body.setReceiveId(chatId);
            body.setMsgType("text");
            body.setContent(contentJson);

            CreateMessageReq req = new CreateMessageReq();
            req.setCreateMessageReqBody(body);
            req.setReceiveIdType("chat_id");

            var resp = client.im().message().create(req);

            if (resp.getCode() != 0) {
                log.warn("[Feishu] Send message failed: code={}, msg={}", resp.getCode(), resp.getMsg());
            }
        } catch (Exception e) {
            log.warn("[Feishu] Failed to send message: {}", e.getMessage());
        }
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}
