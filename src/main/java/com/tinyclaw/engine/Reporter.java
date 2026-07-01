package com.tinyclaw.engine;

/**
 * Callback interface for reporting agent activity to the user.
 */
public interface Reporter {
    default void onThinking() {}
    default void onToolCall(String toolName, String args) {}
    default void onToolResult(String toolName, String result, boolean isError) {}
    default void onMessage(String content) {}
}
