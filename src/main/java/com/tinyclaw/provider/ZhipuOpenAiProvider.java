package com.tinyclaw.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tinyclaw.schema.Message;
import com.tinyclaw.schema.Role;
import com.tinyclaw.schema.ToolCall;
import com.tinyclaw.schema.ToolDefinition;
import com.tinyclaw.schema.Usage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * LLM provider using the OpenAI-compatible API of Zhipu AI (智谱AI).
 * Endpoint: https://open.bigmodel.cn/api/paas/v4/chat/completions
 * Model: glm-4.5-air (default)
 */
public class ZhipuOpenAiProvider implements LlmProvider {
    private static final Logger log = LoggerFactory.getLogger(ZhipuOpenAiProvider.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String DEFAULT_BASE_URL = "https://open.bigmodel.cn/api/paas/v4";
    private static final String DEFAULT_MODEL = "glm-4.5-air";

    private final ProviderConfig config;
    private final HttpClient httpClient;

    public ZhipuOpenAiProvider(String apiKey) {
        this(ProviderConfig.builder()
                .apiKey(apiKey)
                .baseUrl(DEFAULT_BASE_URL)
                .model(DEFAULT_MODEL)
                .timeout(Duration.ofSeconds(60))
                .build());
    }

    public ZhipuOpenAiProvider(ProviderConfig config) {
        this.config = config;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(30))
                .build();
    }

    @Override
    public Message generate(List<Message> messages, List<ToolDefinition> tools) {
        try {
            String requestBody = buildRequestBody(messages, tools);
            log.debug("LLM request: {}", requestBody);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(config.baseUrl() + "/chat/completions"))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + config.apiKey())
                    .timeout(config.timeout())
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            log.debug("LLM response status={} body={}", response.statusCode(), response.body());

            if (response.statusCode() != 200) {
                throw new RuntimeException("LLM API error: HTTP " + response.statusCode()
                        + " - " + response.body());
            }

            return parseResponse(response.body());
        } catch (Exception e) {
            throw new RuntimeException("LLM API call failed: " + e.getMessage(), e);
        }
    }

    private String buildRequestBody(List<Message> messages, List<ToolDefinition> tools) throws Exception {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("model", config.model());
        root.put("stream", false);

        // Convert messages to OpenAI format
        ArrayNode msgArray = root.putArray("messages");
        for (Message msg : messages) {
            msgArray.add(convertMessage(msg));
        }

        // Add tool definitions if present
        if (tools != null && !tools.isEmpty()) {
            ArrayNode toolArray = root.putArray("tools");
            for (ToolDefinition td : tools) {
                ObjectNode toolNode = toolArray.addObject();
                toolNode.put("type", "function");
                ObjectNode funcNode = toolNode.putObject("function");
                funcNode.put("name", td.name());
                funcNode.put("description", td.description() != null ? td.description() : "");
                funcNode.set("parameters", td.inputSchema());
            }
            root.put("tool_choice", "auto");
        }

        return MAPPER.writeValueAsString(root);
    }

    private ObjectNode convertMessage(Message msg) {
        ObjectNode node = MAPPER.createObjectNode();

        if (msg.toolCallId() != null) {
            // This is a tool result message
            node.put("role", "tool");
            node.put("tool_call_id", msg.toolCallId());
            node.put("content", msg.content() != null ? msg.content() : "");
        } else {
            node.put("role", msg.role().toApiString());
            node.put("content", msg.content() != null ? msg.content() : "");

            // Add tool_calls if present (assistant messages)
            if (msg.toolCalls() != null && !msg.toolCalls().isEmpty()) {
                ArrayNode tcArray = node.putArray("tool_calls");
                for (ToolCall tc : msg.toolCalls()) {
                    ObjectNode tcNode = tcArray.addObject();
                    tcNode.put("id", tc.id());
                    tcNode.put("type", "function");
                    ObjectNode funcNode = tcNode.putObject("function");
                    funcNode.put("name", tc.name());
                    funcNode.put("arguments", tc.arguments() != null
                            ? tc.arguments().toString()
                            : "{}");
                }
            }
        }

        return node;
    }

    private Message parseResponse(String responseBody) throws Exception {
        JsonNode root = MAPPER.readTree(responseBody);

        // Parse usage
        JsonNode usageNode = root.get("usage");
        Usage usage = Usage.ZERO;
        if (usageNode != null) {
            int promptTokens = usageNode.has("prompt_tokens") ? usageNode.get("prompt_tokens").asInt(0) : 0;
            int completionTokens = usageNode.has("completion_tokens") ? usageNode.get("completion_tokens").asInt(0) : 0;
            usage = new Usage(promptTokens, completionTokens);
        }

        // Parse choices
        JsonNode choices = root.get("choices");
        if (choices == null || choices.isEmpty()) {
            throw new RuntimeException("LLM response has no choices");
        }

        JsonNode messageNode = choices.get(0).get("message");
        String content = messageNode.has("content") && !messageNode.get("content").isNull()
                ? messageNode.get("content").asText()
                : "";

        // Parse tool calls
        JsonNode tcNode = messageNode.get("tool_calls");
        List<ToolCall> toolCalls = null;
        if (tcNode != null && tcNode.isArray() && !tcNode.isEmpty()) {
            toolCalls = new ArrayList<>();
            for (JsonNode tc : tcNode) {
                String id = tc.get("id").asText();
                String name = tc.get("function").get("name").asText();
                JsonNode args = MAPPER.readTree(tc.get("function").get("arguments").asText());
                toolCalls.add(new ToolCall(id, name, args));
            }
        }

        return new Message(Role.ASSISTANT, content, toolCalls, null, usage);
    }
}
