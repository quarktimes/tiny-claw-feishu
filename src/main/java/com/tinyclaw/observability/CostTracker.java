package com.tinyclaw.observability;

import com.tinyclaw.context.Session;
import com.tinyclaw.provider.LlmProvider;
import com.tinyclaw.schema.Message;
import com.tinyclaw.schema.ToolDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Decorator over {@link LlmProvider} that logs API call performance and
 * accumulates token usage and cost into a Session.
 */
public class CostTracker implements LlmProvider {
    private static final Logger log = LoggerFactory.getLogger(CostTracker.class);

    private final LlmProvider next;
    private final String modelName;
    private final Session session;

    /** Pricing: ¥ per million tokens. */
    private static final Map<String, Pricing> PRICING = new ConcurrentHashMap<>();

    static {
        PRICING.put("glm-4.5-air", new Pricing(0.15, 0.15));
    }

    private record Pricing(double inputPrice, double outputPrice) {}

    public CostTracker(LlmProvider next, String modelName, Session session) {
        this.next = next;
        this.modelName = modelName;
        this.session = session;
    }

    @Override
    public Message generate(List<Message> messages, List<ToolDefinition> tools) {
        long startTime = System.nanoTime();

        Message response;
        try {
            response = next.generate(messages, tools);
        } catch (Exception e) {
            long latencyMs = (System.nanoTime() - startTime) / 1_000_000L;
            log.warn("[Tracker] ❌ API 调用失败，耗时: {}ms", latencyMs);
            
            throw e;
        }

        long latencyMs = (System.nanoTime() - startTime) / 1_000_000L;

        if (response.usage() != null) {
            int promptTokens = response.usage().promptTokens();
            int completionTokens = response.usage().completionTokens();

            // Calculate cost
            double cost = 0.0;
            Pricing price = PRICING.get(modelName);
            if (price != null) {
                cost = (promptTokens * price.inputPrice() + completionTokens * price.outputPrice()) / 1_000_000.0;
            }

            log.info("[Tracker] 📊 API 调用完成 | 耗时: {}ms | 输入: {} tk | 输出: {} tk | 花费: ¥{}",
                    latencyMs, promptTokens, completionTokens, String.format("%.6f", cost));

            
            if (session != null) {
                session.recordUsage(promptTokens, completionTokens, cost);
                log.info("[Tracker] 💰 当前会话 ({}) 累计: {} tk | 花费: ¥{:.6f}",
                        session.id(), session.totalTokens(), session.totalCostCNY());
            }
        } else {
            log.info("[Tracker] ⚠️ API 调用完成，但未返回 Usage 数据 | 耗时: {}ms", latencyMs);
        }

        return response;
    }
}
