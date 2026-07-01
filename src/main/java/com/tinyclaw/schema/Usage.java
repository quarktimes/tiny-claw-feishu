package com.tinyclaw.schema;

/**
 * Token usage statistics from an LLM API call.
 */
public record Usage(int promptTokens, int completionTokens) {
    public int totalTokens() {
        return promptTokens + completionTokens;
    }

    public static final Usage ZERO = new Usage(0, 0);
}
