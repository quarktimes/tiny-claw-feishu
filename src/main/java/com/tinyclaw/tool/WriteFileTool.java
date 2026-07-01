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
import java.nio.file.StandardOpenOption;

/**
 * Create or overwrite a file in the workspace directory.
 * Auto-creates parent directories.
 */
public class WriteFileTool implements Tool {
    private static final Logger log = LoggerFactory.getLogger(WriteFileTool.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Path workDir;

    public WriteFileTool(Path workDir) {
        this.workDir = workDir.normalize();
    }

    @Override
    public String name() {
        return "write_file";
    }

    @Override
    public ToolDefinition definition() {
        ObjectNode properties = MAPPER.createObjectNode();
        properties.set("path", MAPPER.createObjectNode()
                .put("type", "string")
                .put("description", "Path to the file (relative to workspace)"));
        properties.set("content", MAPPER.createObjectNode()
                .put("type", "string")
                .put("description", "Content to write to the file"));

        ObjectNode schema = MAPPER.createObjectNode();
        schema.put("type", "object");
        schema.set("properties", properties);

        ArrayNode required = MAPPER.createArrayNode().add("path").add("content");
        schema.set("required", required);

        return new ToolDefinition(name(), "Create or overwrite a file in the project workspace.", schema);
    }

    @Override
    public ToolResult execute(ToolCall call) {
        try {
            String path = call.arguments().get("path").asText();
            String content = call.arguments().get("content").asText();

            Path target = ToolUtils.safeResolve(workDir, path);

            // Auto-create parent directories
            Files.createDirectories(target.getParent());

            Files.writeString(target, content, java.nio.charset.StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);

            log.info("write_file: {} ({} bytes)", path, content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
            return ToolResult.ok(call.id(), "File written: " + path);
        } catch (Exception e) {
            return ToolResult.error(call.id(), "Error writing file: " + e.getMessage());
        }
    }
}
