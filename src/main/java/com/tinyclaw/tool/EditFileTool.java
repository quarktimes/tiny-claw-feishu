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
import java.util.ArrayList;
import java.util.List;

/**
 * Perform fuzzy string replacement on an existing file.
 * <p>
 * Uses a 4-level matching strategy (in order):
 * <ol>
 *   <li>Exact string match</li>
 *   <li>Newline normalization (\r\n → \n)</li>
 *   <li>Trim-space match on old_text</li>
 *   <li>Line-by-line trimmed matching (ignoring indentation)</li>
 * </ol>
 */
public class EditFileTool implements Tool {
    private static final Logger log = LoggerFactory.getLogger(EditFileTool.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Path workDir;

    public EditFileTool(Path workDir) {
        this.workDir = workDir.normalize();
    }

    @Override
    public String name() {
        return "edit_file";
    }

    @Override
    public ToolDefinition definition() {
        ObjectNode properties = MAPPER.createObjectNode();
        properties.set("path", MAPPER.createObjectNode()
                .put("type", "string")
                .put("description", "要修改的文件路径"));
        properties.set("old_text", MAPPER.createObjectNode()
                .put("type", "string")
                .put("description", "文件中原有的文本。必须包含足够的上下文，以确保在文件中的唯一性。"));
        properties.set("new_text", MAPPER.createObjectNode()
                .put("type", "string")
                .put("description", "要替换成的新文本"));

        ObjectNode schema = MAPPER.createObjectNode();
        schema.put("type", "object");
        schema.set("properties", properties);

        ArrayNode required = MAPPER.createArrayNode().add("path").add("old_text").add("new_text");
        schema.set("required", required);

        return new ToolDefinition(name(), "对现有文件进行局部的字符串替换。这比重写整个文件更安全、更快速。请提供足够的 old_text 上下文以确保匹配的唯一性。", schema);
    }

    @Override
    public ToolResult execute(ToolCall call) {
        try {
            String path = call.arguments().get("path").asText();
            String oldText = call.arguments().get("old_text").asText();
            String newText = call.arguments().get("new_text").asText();

            Path target = ToolUtils.safeResolve(workDir, path);

            if (!Files.exists(target)) {
                return ToolResult.error(call.id(), "读取文件失败，请确认路径是否正确: " + path);
            }

            String originalContent = Files.readString(target, java.nio.charset.StandardCharsets.UTF_8);
            String newContent = fuzzyReplace(originalContent, oldText, newText);

            Files.writeString(target, newContent, java.nio.charset.StandardCharsets.UTF_8);
            log.info("edit_file: {} (replacement applied)", path);
            return ToolResult.ok(call.id(), "✅ 成功修改文件: " + path);

        } catch (EditFileException e) {
            return ToolResult.error(call.id(), e.getMessage());
        } catch (Exception e) {
            return ToolResult.error(call.id(), "编辑文件失败: " + e.getMessage());
        }
    }

    /**
     * Fuzzy replacement with 4-level matching strategy.
     *
     * @return the modified content
     * @throws EditFileException if no unique match found
     */
    static String fuzzyReplace(String originalContent, String oldText, String newText) {
        // Level 1: Exact match
        int count = countOccurrences(originalContent, oldText);
        if (count == 1) {
            return originalContent.replace(oldText, newText);
        }
        if (count > 1) {
            throw new EditFileException("old_text 匹配到了 " + count + " 处，请提供更多的上下文代码以确保唯一性");
        }

        // Level 2: Newline normalization (\r\n → \n)
        String normalizedContent = originalContent.replace("\r\n", "\n");
        String normalizedOld = oldText.replace("\r\n", "\n");

        count = countOccurrences(normalizedContent, normalizedOld);
        if (count == 1) {
            return normalizedContent.replace(normalizedOld, newText);
        }

        // Level 3: Trim space on old_text
        String trimmedOld = normalizedOld.trim();
        if (!trimmedOld.isEmpty()) {
            count = countOccurrences(normalizedContent, trimmedOld);
            if (count == 1) {
                return normalizedContent.replace(trimmedOld, newText);
            }
        }

        // Level 4: Line-by-line trimmed matching
        return lineByLineReplace(normalizedContent, normalizedOld, newText);
    }

    /**
     * Line-by-line matching where each line's leading/trailing whitespace is ignored.
     */
    private static String lineByLineReplace(String content, String oldText, String newText) {
        String[] contentLines = content.split("\n", -1);
        String[] oldLines = oldText.trim().split("\n", -1);

        if (oldLines.length == 0 || contentLines.length < oldLines.length) {
            throw new EditFileException("找不到该代码片段");
        }

        // Trim each line of oldText
        String[] trimmedOldLines = new String[oldLines.length];
        for (int i = 0; i < oldLines.length; i++) {
            trimmedOldLines[i] = oldLines[i].trim();
        }

        int matchCount = 0;
        int matchStartIndex = -1;
        int matchEndIndex = -1;

        for (int i = 0; i <= contentLines.length - oldLines.length; i++) {
            boolean isMatch = true;
            for (int j = 0; j < oldLines.length; j++) {
                if (!contentLines[i + j].trim().equals(trimmedOldLines[j])) {
                    isMatch = false;
                    break;
                }
            }

            if (isMatch) {
                matchCount++;
                matchStartIndex = i;
                matchEndIndex = i + oldLines.length;
            }
        }

        if (matchCount == 0) {
            throw new EditFileException("在文件中未找到 old_text，请检查内容和缩进");
        }
        if (matchCount > 1) {
            throw new EditFileException("模糊匹配到了 " + matchCount + " 处代码，请提供更多上下文以定位");
        }

        // Build result: content before match + new_text + content after match
        List<String> result = new ArrayList<>();
        for (int i = 0; i < matchStartIndex; i++) {
            result.add(contentLines[i]);
        }
        result.add(newText);
        for (int i = matchEndIndex; i < contentLines.length; i++) {
            result.add(contentLines[i]);
        }

        return String.join("\n", result);
    }

    private static int countOccurrences(String haystack, String needle) {
        if (needle == null || needle.isEmpty()) return 0;
        int count = 0;
        int idx = 0;
        while ((idx = haystack.indexOf(needle, idx)) != -1) {
            count++;
            idx += needle.length();
        }
        return count;
    }

    /** Exception for non-unique or missing matches. */
    static class EditFileException extends RuntimeException {
        EditFileException(String message) { super(message); }
    }
}
