package com.tinyclaw.schema;

/**
 * The result of executing a tool call.
 */
public record ToolResult(String toolCallId, String output, boolean isError) {
    public static ToolResult ok(String toolCallId, String output) {
        return new ToolResult(toolCallId, output, false);
    }

    public static ToolResult error(String toolCallId, String output) {
        return new ToolResult(toolCallId, output, true);
    }
}
