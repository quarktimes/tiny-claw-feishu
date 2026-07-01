package com.tinyclaw.tool;

import java.nio.file.Path;

/**
 * Shared utilities for tool implementations.
 */
final class ToolUtils {

    /** Max output bytes for tool results. */
    static final int MAX_OUTPUT_BYTES = 8000;
    /** Max display bytes for reporter output. */
    static final int MAX_DISPLAY_CHARS = 200;

    /**
     * Resolve a path relative to the workspace directory.
     */
    static Path safeResolve(Path workDir, String target) {
        return workDir.resolve(target).normalize();
    }

    /**
     * Truncate output to max bytes, appending notice if truncated.
     */
    static String truncateOutput(String output) {
        byte[] bytes = output.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (bytes.length <= MAX_OUTPUT_BYTES) {
            return output;
        }
        // Truncate at byte boundary
        String truncated = new String(bytes, 0, MAX_OUTPUT_BYTES, java.nio.charset.StandardCharsets.UTF_8);
        return truncated + "\n\n...(truncated, output exceeds " + MAX_OUTPUT_BYTES + " bytes)";
    }
}
