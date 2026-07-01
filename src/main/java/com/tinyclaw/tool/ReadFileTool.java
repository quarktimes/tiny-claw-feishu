package com.tinyclaw.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tinyclaw.schema.ToolCall;
import com.tinyclaw.schema.ToolDefinition;
import com.tinyclaw.schema.ToolResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Read a file from the workspace directory.
 * Capped at 8000 bytes; truncated with notice.
 */
public class ReadFileTool implements Tool {
    private static final Logger log = LoggerFactory.getLogger(ReadFileTool.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Path workDir;

    public ReadFileTool(Path workDir) {
        this.workDir = workDir.normalize();
    }

    @Override
    public String name() {
        return "read_file";
    }

    @Override
    public ToolDefinition definition() {
        ObjectNode properties = MAPPER.createObjectNode();
        properties.set("path", MAPPER.createObjectNode()
                .put("type", "string")
                .put("description", "Path to the file (relative to workspace)"));

        ObjectNode schema = MAPPER.createObjectNode();
        schema.put("type", "object");
        schema.set("properties", properties);

        ArrayNode required = MAPPER.createArrayNode().add("path");
        schema.set("required", required);

        return new ToolDefinition(name(), "Read file contents from the project workspace.", schema);
    }

    @Override
    public ToolResult execute(ToolCall call) {
        try {
            String path = call.arguments().get("path").asText();
            Path target = ToolUtils.safeResolve(workDir, path);

            if (!Files.exists(target)) {
                return ToolResult.error(call.id(), "File not found: " + path);
            }
            if (!Files.isRegularFile(target)) {
                return ToolResult.error(call.id(), "Not a regular file: " + path);
            }

            byte[] raw = Files.readAllBytes(target);
            String content = new String(raw, java.nio.charset.StandardCharsets.UTF_8);
            content = ToolUtils.truncateOutput(content);

            log.info("read_file: {} ({} bytes)", path, raw.length);
            return ToolResult.ok(call.id(), content);
        } catch (Exception e) {
            return ToolResult.error(call.id(), "Error reading file: " + e.getMessage());
        }
    }
}
