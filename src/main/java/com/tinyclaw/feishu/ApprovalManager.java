package com.tinyclaw.feishu;

import com.tinyclaw.engine.Reporter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Human-in-the-loop approval manager.
 * <p>
 * When a dangerous command is detected, the ApprovalManager blocks the calling
 * virtual thread until a human approves or rejects via Feishu chat.
 */
public class ApprovalManager {
    private static final Logger log = LoggerFactory.getLogger(ApprovalManager.class);

    private final ConcurrentHashMap<String, CompletableFuture<ApprovalResult>> pendingTasks = new ConcurrentHashMap<>();

    /** Singleton instance. */
    public static final ApprovalManager GLOBAL = new ApprovalManager();

    public record ApprovalResult(boolean allowed, String reason) {}

    /**
     * Wait for human approval of a tool call.
     * Blocks the current virtual thread until approved/rejected.
     */
    public ApprovalResult waitForApproval(String taskId, String toolName, String args, Reporter reporter) {
        CompletableFuture<ApprovalResult> future = new CompletableFuture<>();
        pendingTasks.put(taskId, future);

        String noticeMsg = String.format("""
                ⚠️ **高危操作审批请求**
                Agent 试图执行以下动作:
                - 工具: %s
                - 参数: %s

                任务 ID: **%s**

                👉 请回复 "approve %s" 或 "reject %s" 决定是否放行。""",
                toolName, args, taskId, taskId, taskId);

        if (reporter instanceof FeishuReporter fr) {
            fr.sendMsg(noticeMsg);
        } else {
            System.out.println("\n" + noticeMsg);
        }

        log.info("[Approval] 发送审批请求 (TaskID: {}), 虚拟线程挂起等待...", taskId);

        try {
            ApprovalResult result = future.get(5, TimeUnit.MINUTES);
            pendingTasks.remove(taskId);
            return result;
        } catch (java.util.concurrent.TimeoutException e) {
            pendingTasks.remove(taskId);
            return new ApprovalResult(false, "审批超时（5分钟），已自动拒绝");
        } catch (Exception e) {
            pendingTasks.remove(taskId);
            return new ApprovalResult(false, "审批系统错误: " + e.getMessage());
        }
    }

    /**
     * Resolve a pending approval.
     */
    public void resolveApproval(String taskId, boolean allowed, String reason) {
        CompletableFuture<ApprovalResult> future = pendingTasks.get(taskId);
        if (future != null) {
            log.info("[Approval] 收到审批结果 (TaskID: {}, Allowed: {})", taskId, allowed);
            future.complete(new ApprovalResult(allowed, reason));
        }
    }

    // --- Dangerous command detection ---

    /**
     * Check whether a tool call needs human approval.
     */
    public static boolean isDangerousCommand(String toolName, String args) {
        if ("read_file".equals(toolName)) return false;
        if ("write_file".equals(toolName) || "edit_file".equals(toolName)) return true;

        if ("bash".equals(toolName)) {
            String[] dangerousPatterns = {
                    "rm\\s+-[rRf]+", "sudo\\s+", "drop\\s+",
                    ">.*\\.java", "nginx\\s+-s", "systemctl\\s+", "kill\\s+"
            };
            for (String pattern : dangerousPatterns) {
                if (Pattern.compile(pattern).matcher(args).find()) return true;
            }
        }
        return false;
    }
}
