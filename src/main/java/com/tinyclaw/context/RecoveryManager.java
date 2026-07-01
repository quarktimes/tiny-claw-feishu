package com.tinyclaw.context;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Analyzes tool execution errors and injects actionable recovery hints.
 */
public class RecoveryManager {
    private static final Logger log = LoggerFactory.getLogger(RecoveryManager.class);

    /**
     * Analyze a tool error and append a recovery hint.
     *
     * @param toolName    the name of the tool that failed
     * @param errorOutput the error output
     * @return the original output with an appended recovery hint, or the output as-is
     */
    public String analyzeAndInject(String toolName, String errorOutput) {
        if (errorOutput == null || errorOutput.isBlank()) {
            return errorOutput;
        }

        String hint = generateHint(toolName, errorOutput);
        if (hint == null) {
            return errorOutput;
        }

        log.debug("Injected recovery hint for {}: {}", toolName, hint);
        return errorOutput + "\n\n[系统救援指南]: " + hint;
    }

    /**
     * Generate a recovery hint based on tool name and error content.
     */
    static String generateHint(String toolName, String errorContent) {
        if (errorContent == null) return null;

        String lower = errorContent.toLowerCase();

        if ("edit_file".equals(toolName)) {
            if (errorContent.contains("未找到") || errorContent.contains("找不到") || errorContent.contains("找不到该代码片段")) {
                return "在文件中未找到 old_text。请先用 read_file 检查文件实际内容，然后复制准确的文本段进行匹配。注意缩进、空格和换行符的差异。";
            }
            if (errorContent.contains("匹配到了") || errorContent.contains("多处")) {
                return "old_text 匹配到了多处。请提供更多的上下文代码（增加前后几行）以确保在文件中的唯一性。";
            }
        }

        if ("read_file".equals(toolName) || "write_file".equals(toolName)) {
            if (lower.contains("no such file") || lower.contains("not found") || errorContent.contains("not found")) {
                return "文件不存在。请先用 bash (ls) 确认文件路径和名称是否正确，注意当前工作目录和文件名大小写。";
            }
            if (lower.contains("permission denied") || errorContent.contains("拒绝访问")) {
                return "权限不足。请使用 bash (ls -la) 检查文件权限，或尝试其他可读写的位置。";
            }
        }

        if ("bash".equals(toolName)) {
            if (lower.contains("command not found") || errorContent.contains("未找到命令")) {
                return "命令不存在。请检查命令名称是否正确，或使用 bash (which / where) 查找可用的命令路径。";
            }
            if (lower.contains("timed out") || lower.contains("timeout") || lower.contains("deadlineexceeded") || errorContent.contains("超时")) {
                return "命令执行超时（30秒限制）。请使用更轻量的操作，或通过管道/重定向减少输出量。";
            }
            if (lower.contains("syntax error") || errorContent.contains("语法错误")) {
                return "命令语法错误。请检查命令中的引号、括号和特殊字符是否正确转义。";
            }
        }

        // Generic fallback
        return null;
    }

    /** Convenience method matching old call sites that don't have toolName. */
    @Deprecated
    static String generateHint(String errorContent) {
        return generateHint("unknown", errorContent);
    }
}
