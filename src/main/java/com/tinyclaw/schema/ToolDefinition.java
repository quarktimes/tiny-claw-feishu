package com.tinyclaw.schema;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Schema definition for a tool, sent to the LLM as part of the function calling API.
 */
public record ToolDefinition(String name, String description, JsonNode inputSchema) {
}
