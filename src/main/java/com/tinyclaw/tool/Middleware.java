package com.tinyclaw.tool;

import com.tinyclaw.observability.TraceContext;
import com.tinyclaw.schema.ToolCall;
import com.tinyclaw.schema.ToolResult;

/**
 * Middleware that intercepts tool calls before execution.
 * Return null to allow the call, or a ToolResult to reject it.
 */
@FunctionalInterface
public interface Middleware {
    ToolResult intercept(TraceContext ctx, ToolCall call);
}
