package com.tinyclaw.observability;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

/**
 * Manages trace spans and exports them to JSON files.
 */
public class Tracer {
    private static final Logger log = LoggerFactory.getLogger(Tracer.class);

    /**
     * Export a completed root span to a JSON trace file.
     *
     * @param rootSpan the completed root span
     * @param workDir  the workspace directory
     * @param sessionId the session ID for file naming
     */
    public static void exportTraceToFile(Span rootSpan, Path workDir, String sessionId) {
        if (rootSpan == null) return;

        try {
            Path traceDir = workDir.resolve(".claw/traces");
            Files.createDirectories(traceDir);

            String filename = String.format("trace_%s_%d.json",
                    sessionId, Instant.now().toEpochMilli());
            Path traceFile = traceDir.resolve(filename);

            String json = rootSpan.toJson();
            Files.writeString(traceFile, json);

            log.info("📊 [Tracing] Trace exported to {}", traceFile);
        } catch (Exception e) {
            log.warn("Failed to export trace: {}", e.getMessage());
        }
    }
}
