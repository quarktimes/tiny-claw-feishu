package com.tinyclaw.provider;

import com.tinyclaw.schema.Message;
import com.tinyclaw.schema.ToolDefinition;

import java.util.List;

/**
 * Interface for LLM API providers.
 */
@FunctionalInterface
public interface LlmProvider {
    /**
     * Generate a response from the LLM.
     *
     * @param messages  the conversation history
     * @param tools     available tool definitions (may be empty for pure chat)
     * @return the assistant's response message
     */
    Message generate(List<Message> messages, List<ToolDefinition> tools);
}
