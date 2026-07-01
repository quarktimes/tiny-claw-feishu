package com.tinyclaw.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tinyclaw.schema.ToolCall;
import com.tinyclaw.schema.ToolDefinition;
import com.tinyclaw.schema.ToolResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Execute a bash command in the workspace directory.
 * 30-second timeout, output capped at 8000 bytes.
 * empty output returns a Chinese success message.
 */
public class BashTool implements Tool {
    private static final Logger log = LoggerFactory.getLogger(BashTool.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final long TIMEOUT_SECONDS = 30;

    private final Path workDir;
    private final java.util.concurrent.ExecutorService toolReader = Executors.newThreadPerTaskExecutor(
            Thread.ofVirtual().name("bash-reader-", 0).factory());

    public BashTool(Path workDir) {
        this.workDir = workDir.normalize();
    }

    @Override
    public String name() {
        return "bash";
    }

    @Override
    public ToolDefinition definition() {
        ObjectNode properties = MAPPER.createObjectNode();
        properties.set("command", MAPPER.createObjectNode()
                .put("type", "string")
                .put("description", "要执行的 bash 命令"));

        ObjectNode schema = MAPPER.createObjectNode();
        schema.put("type", "object");
        schema.set("properties", properties);

        ArrayNode required = MAPPER.createArrayNode().add("command");
        schema.set("required", required);

        return new ToolDefinition(name(), "在工作区内执行一条 bash 命令", schema);
    }

    @Override
    public ToolResult execute(ToolCall call) {
        try {
            String command = call.arguments().get("command").asText();
            log.info("bash: {}", command);

            ProcessBuilder pb = new ProcessBuilder("bash", "-c", command)
                    .directory(workDir.toFile())
                    .redirectErrorStream(true);

            Process process = pb.start();

            // Read stdout concurrently to prevent pipe buffer deadlock (>64KB output)
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            CompletableFuture<Void> readerFuture = CompletableFuture.runAsync(() -> {
                try (InputStream is = process.getInputStream()) {
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        baos.write(buf, 0, n);
                    }
                } catch (IOException e) {
                    // process killed, stream closed — expected on timeout
                }
            }, toolReader);

            boolean finished = process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            // Wait for reader to finish draining the pipe
            readerFuture.get(5, TimeUnit.SECONDS);

            String output = baos.toString(StandardCharsets.UTF_8);

            if (!finished) {
                process.destroyForcibly();
                
                output = ToolUtils.truncateOutput(output + "\n[警告: 命令执行超时，已被强制终止]");
                return ToolResult.ok(call.id(), output);
            }

            int exitCode = process.exitValue();
            output = ToolUtils.truncateOutput(output);

            if (exitCode != 0) {
                log.warn("bash exit code {}: {}", exitCode, command);
                return ToolResult.error(call.id(), "Exit code: " + exitCode + "\n" + output);
            }

            
            if (output.isBlank()) {
                return ToolResult.ok(call.id(), "命令执行成功，无终端输出。");
            }

            return ToolResult.ok(call.id(), output);
        } catch (Exception e) {
            return ToolResult.error(call.id(), "Error executing command: " + e.getMessage());
        }
    }
}
