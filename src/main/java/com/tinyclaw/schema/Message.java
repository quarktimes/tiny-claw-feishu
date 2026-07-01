package com.tinyclaw.schema;

import java.util.List;

/**
 * A message in the conversation, from any participant (system, user, assistant, or tool).
 */
public record Message(
        Role role,
        String content,
        List<ToolCall> toolCalls,
        String toolCallId,
        Usage usage
) {
    public static Message system(String content) {
        return new Message(Role.SYSTEM, content, null, null, null);
    }

    public static Message user(String content) {
        return new Message(Role.USER, content, null, null, null);
    }

    public static Message assistant(String content) {
        return new Message(Role.ASSISTANT, content, null, null, null);
    }

    public static Message assistantWithTools(String content, List<ToolCall> toolCalls) {
        return new Message(Role.ASSISTANT, content, toolCalls, null, null);
    }

    /**
     * Tool result message. Errors are NOT wrapped in XML tags;
     * the isError flag in ToolResult is handled at the ToolResult level.
     */
    public static Message toolResult(String toolCallId, String output) {
        return new Message(Role.USER, output, null, toolCallId, null);
    }

    public boolean hasToolCalls() {
        return toolCalls != null && !toolCalls.isEmpty();
    }
}
