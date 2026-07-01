package com.tinyclaw.engine;

import com.tinyclaw.schema.Message;
import com.tinyclaw.schema.ToolCall;
import com.tinyclaw.schema.ToolResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Detects repetitive tool call failures (dead-loop) and injects
 * a system reminder message to change strategy.
 * <p>
 * After 3 consecutive identical failures for the same fingerprint
 * (tool name + arguments hash), injects a reminder.
 */
public class ReminderInjector {
    private static final Logger log = LoggerFactory.getLogger(ReminderInjector.class);

    private final ConcurrentHashMap<String, Integer> consecutiveFailures = new ConcurrentHashMap<>();

    /**
     * Check the last tool call and result. If it's a failure with the same
     * fingerprint as previous calls, increment the counter. After 3 consecutive
     * identical failures, return a reminder message.
     *
     * @return a system reminder Message if dead-loop detected, null otherwise
     */
    public Message checkAndInject(ToolCall lastToolCall, ToolResult lastResult) {
        String fingerprint = generateFingerprint(lastToolCall);

        if (lastResult == null || !lastResult.isError()) {
            // Reset all counters on success
            consecutiveFailures.clear();
            return null;
        }

        consecutiveFailures.merge(fingerprint, 1, Integer::sum);
        int failCount = consecutiveFailures.get(fingerprint);

        log.info("[Reminder] 监控到工具 {} 执行失败，该参数特征连续失败次数: {}", lastToolCall.name(), failCount);

        if (failCount >= 3) {
            log.warn("[Reminder] ⚠️ 触发死循环干预！注入强力修正指令。");

            String nudgeMsg = String.format("""
                    [SYSTEM REMINDER 警告]
                    你似乎陷入了死循环。你刚刚连续 %d 次使用相同的参数调用了 '%s' 工具，并且都失败了。
                    请立即停止这种无效的重试！你的注意力被当前的报错过度吸引了。
                    你需要：
                    1. 停止猜测参数。跳出当前的局部思维。
                    2. 彻底改变你的策略。
                    3. 如果你确实无法通过系统工具解决当前问题，请直接结束任务并向用户说明你需要什么人工帮助，而不是继续盲目消耗 API 资源尝试。""",
                    failCount, lastToolCall.name());

            return Message.user(nudgeMsg);
        }

        return null;
    }

    private static String generateFingerprint(ToolCall call) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            md.update(call.name().getBytes(StandardCharsets.UTF_8));
            md.update(call.arguments() != null
                    ? call.arguments().toString().getBytes(StandardCharsets.UTF_8)
                    : new byte[0]);
            byte[] digest = md.digest();
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            // Fallback: use identity hash
            return call.name() + "@" + System.identityHashCode(call.arguments());
        }
    }
}
