package com.tinyclaw.context;

import com.tinyclaw.schema.Message;
import com.tinyclaw.schema.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Compresses the context window when it exceeds the maximum character threshold.
 * <p>
 * <ul>
 *   <li>System messages always preserved unchanged</li>
 *   <li>Messages not in the last RETAIN_LAST: truncate tool outputs ~200 chars,
 *       collapse assistant thinking</li>
 *   <li>Messages in the last RETAIN_LAST: preserve first 500 + last 500 chars</li>
 * </ul>
 */
public class Compactor {
    private static final Logger log = LoggerFactory.getLogger(Compactor.class);

    private final int maxChars;
    private final int retainLast;

    public Compactor() {
        this(200_000, 6);
    }

    public Compactor(int maxChars, int retainLast) {
        this.maxChars = maxChars;
        this.retainLast = retainLast;
    }

    /**
     * Estimate total length including tool call payloads.
     */
    private static int estimateLength(List<Message> msgs) {
        int total = 0;
        for (Message m : msgs) {
            total += m.content() != null ? m.content().length() : 0;
            if (m.toolCalls() != null) {
                for (var tc : m.toolCalls()) {
                    total += tc.name().length();
                    total += tc.arguments() != null ? tc.arguments().toString().length() : 0;
                }
            }
        }
        return total;
    }

    /**
     * Compact the message list if it exceeds the character limit.
     */
    public List<Message> compact(List<Message> messages) {
        if (messages.isEmpty()) return messages;

        int totalChars = estimateLength(messages);
        if (totalChars <= maxChars) {
            return messages;
        }

        log.info("Context too large ({} chars > {}), compressing...", totalChars, maxChars);

        int retainFrom = Math.max(0, messages.size() - retainLast);
        List<Message> compacted = new ArrayList<>();

        for (int i = 0; i < messages.size(); i++) {
            Message msg = messages.get(i);
            String content = msg.content();

            
            if (msg.role() == Role.SYSTEM) {
                compacted.add(msg);
                continue;
            }

            if (i < retainFrom) {
                // Early messages: heavier truncation
                if (msg.toolCalls() != null && !msg.toolCalls().isEmpty()) {
                    
                    content = content != null ? "...[早期的推理思考过程已折叠]..." : null;
                } else if (msg.toolCallId() != null && content != null && content.length() > 200) {
                    // Early tool result — truncate to ~200 chars
                    content = content.substring(0, 200) + "\n... (前 " + content.length() + " 个字符，已截断)";
                } else if (msg.role() == Role.ASSISTANT && content != null && content.length() > 200) {
                    // Early assistant message — truncate
                    content = content.substring(0, 200) + "\n... (已截断)";
                }
            } else {
                // Recent messages: milder truncation (only for tool results)
                if (msg.toolCallId() != null && content != null && content.length() > 1000) {
                    int half = 500;
                    content = content.substring(0, half) + "\n... [中间 " + (content.length() - 1000) + " 个字符已省略] ...\n"
                            + content.substring(content.length() - half);
                }
            }

            compacted.add(new Message(msg.role(), content, msg.toolCalls(), msg.toolCallId(), msg.usage()));
        }

        log.info("Compressed from {} to {} messages ({} -> {} chars)",
                messages.size(), compacted.size(),
                totalChars, estimateLength(compacted));

        return compacted;
    }
}
