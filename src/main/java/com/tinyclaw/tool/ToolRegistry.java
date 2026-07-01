package com.tinyclaw.tool;

import com.tinyclaw.observability.Span;
import com.tinyclaw.observability.TraceContext;
import com.tinyclaw.schema.ToolCall;
import com.tinyclaw.schema.ToolDefinition;
import com.tinyclaw.schema.ToolResult;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe registry of tools with an ordered middleware chain.
 * <p>
 * Each tool call passes through all registered middleware before execution.
 */
public class ToolRegistry {
    private final Map<String, Tool> tools = new LinkedHashMap<>();
    private final List<Middleware> middlewares = new CopyOnWriteArrayList<>();

    /** Register a tool. Replaces any existing tool with the same name. */
    public void register(Tool tool) {
        tools.put(tool.name(), tool);
    }

    /** Add a middleware to the end of the chain. */
    public void use(Middleware middleware) {
        middlewares.add(middleware);
    }

    /** Get the list of tool definitions for LLM function calling. */
    public List<ToolDefinition> getAvailableTools() {
        return tools.values().stream()
                .map(Tool::definition)
                .toList();
    }

    /** Get tools available as a read-only map. */
    public Map<String, Tool> getToolMap() {
        return Collections.unmodifiableMap(tools);
    }

    /**
     * Execute a tool call through the middleware chain, with tracing.
     */
    public ToolResult execute(TraceContext ctx, ToolCall call) {
        
        TraceContext toolCtx = ctx != null
                ? ctx.startSpan("Tool.Execute." + call.name())
                : null;

        if (toolCtx != null) {
            Span span = toolCtx.currentSpan();
            span.addAttribute("tool_name", call.name());
            span.addAttribute("arguments", call.arguments() != null ? call.arguments().toString() : "{}");
        }

        try {
            
            for (Middleware mw : middlewares) {
                ToolResult rejection = mw.intercept(ctx, call);
                if (rejection != null) {
                    return rejection;
                }
            }

            // Execute tool
            Tool tool = tools.get(call.name());
            if (tool == null) {
                return ToolResult.error(call.id(), "Unknown tool: " + call.name());
            }

            return tool.execute(call);
        } finally {
            if (toolCtx != null) {
                toolCtx.endSpan();
            }
        }
    }
}
