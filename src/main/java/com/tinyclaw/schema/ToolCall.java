package com.tinyclaw.schema;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Represents a tool invocation requested by the LLM.
 */
public record ToolCall(String id, String name, JsonNode arguments) {
}
