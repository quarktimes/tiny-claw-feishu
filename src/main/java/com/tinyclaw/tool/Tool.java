package com.tinyclaw.tool;

import com.tinyclaw.schema.ToolCall;
import com.tinyclaw.schema.ToolDefinition;
import com.tinyclaw.schema.ToolResult;

/**
 * A tool that the LLM can invoke.
 */
public interface Tool {
    /** The name used to reference this tool in LLM function calls. */
    String name();

    /** The JSON schema definition sent to the LLM. */
    ToolDefinition definition();

    /** Execute the tool with parsed arguments and return a result. */
    ToolResult execute(ToolCall call);
}
