package com.tinyclaw.eval;

import com.tinyclaw.context.Session;
import com.tinyclaw.context.SessionManager;
import com.tinyclaw.engine.AgentEngine;
import com.tinyclaw.observability.CostTracker;
import com.tinyclaw.provider.LlmProvider;
import com.tinyclaw.provider.ProviderConfig;
import com.tinyclaw.provider.ZhipuOpenAiProvider;
import com.tinyclaw.schema.Message;
import com.tinyclaw.tool.BashTool;
import com.tinyclaw.tool.EditFileTool;
import com.tinyclaw.tool.ReadFileTool;
import com.tinyclaw.tool.ToolRegistry;
import com.tinyclaw.tool.WriteFileTool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/**
 * Automated benchmark runner for Agent capability testing.
 */
public class BenchmarkSuite {
    private static final Logger log = LoggerFactory.getLogger(BenchmarkSuite.class);

    private final String apiKey;
    private final String modelName;

    public BenchmarkSuite(String apiKey, String modelName) {
        this.apiKey = apiKey;
        this.modelName = modelName;
    }

    /**
     * Run all test cases and report results.
     */
    public void runSuite(List<TestCase> testCases) {
        log.info("============================================");
        log.info("🚀 开始基准测试，共 {} 个测试用例", testCases.size());
        log.info("============================================");

        java.text.DecimalFormat costFmt = new java.text.DecimalFormat("#.######");

        int passed = 0;
        int failed = 0;
        double totalCost = 0.0;
        long totalDuration = 0;

        for (TestCase tc : testCases) {
            log.info("\n--- 测试: {} ({}) ---", tc.name(), tc.id());

            long startTime = System.currentTimeMillis();
            try {
                var testResult = runSingleTest(tc);
                long durationMs = System.currentTimeMillis() - startTime;
                totalDuration += durationMs;
                totalCost += testResult.cost();

                if (testResult.passed()) {
                    passed++;
                    log.info("✅ PASS: {} (耗时: {}ms, 花费: ¥{})", tc.id(), durationMs, costFmt.format(testResult.cost()));
                } else {
                    failed++;
                    log.warn("❌ FAIL: {} (耗时: {}ms, 花费: ¥{})", tc.id(), durationMs, costFmt.format(testResult.cost()));
                }
            } catch (Exception e) {
                long durationMs = System.currentTimeMillis() - startTime;
                totalDuration += durationMs;
                failed++;
                log.error("💥 ERROR: {} - {} (耗时: {}ms)", tc.id(), e.getMessage(), durationMs);
            }
        }

        log.info("\n============================================");
        log.info("📊 测试结果: {}/{} 通过, {}/{} 失败",
                passed, testCases.size(), failed, testCases.size());
        log.info("💰 总花费: ¥{}", costFmt.format(totalCost));
        log.info("⏱️  总耗时: {}ms", totalDuration);
        double rate = testCases.isEmpty() ? 0 : (double) passed / testCases.size() * 100;
        log.info("🎯 成功率: {:.1f}%", rate);
        log.info("============================================");
    }

    /** Result of a single test case. */
    private record TestRunResult(boolean passed, double cost) {}

    /**
     * Run a single test case in an isolated sandbox.
     */
    private TestRunResult runSingleTest(TestCase tc) throws Exception {
        Path sandbox = Files.createTempDirectory("benchmark-" + tc.id());

        try {
            
            if (tc.setupScript() != null && !tc.setupScript().isBlank()) {
                Process setup = new ProcessBuilder("bash", "-c", tc.setupScript())
                        .directory(sandbox.toFile())
                        .inheritIO()
                        .start();
                int exitCode = setup.waitFor();
                if (exitCode != 0) {
                    throw new RuntimeException("靶机 Setup 失败 (exit " + exitCode + ")");
                }
            }

            // Initialize provider
            LlmProvider realProvider = new ZhipuOpenAiProvider(ProviderConfig.builder()
                    .apiKey(apiKey)
                    .baseUrl("https://open.bigmodel.cn/api/paas/v4")
                    .model(modelName)
                    .timeout(Duration.ofSeconds(60))
                    .build());

            // Create session
            String sessionId = "bench-" + tc.id() + "-" + System.currentTimeMillis();
            Session session = SessionManager.GLOBAL.getOrCreate(sessionId, sandbox.toString());
            LlmProvider trackedProvider = new CostTracker(realProvider, modelName, session);

            
            ToolRegistry registry = new ToolRegistry();
            registry.register(new ReadFileTool(sandbox));
            registry.register(new WriteFileTool(sandbox));
            registry.register(new BashTool(sandbox));
            registry.register(new EditFileTool(sandbox));

            
            AgentEngine engine = new AgentEngine(trackedProvider, registry, false, false);

            // Run the agent
            session.append(Message.user(tc.taskPrompt()));
            engine.run(null, session, null);

            
            double cost = session.totalCostCNY();

            // Validate if validation script is provided
            if (tc.validateScript() != null && !tc.validateScript().isBlank()) {
                Process validate = new ProcessBuilder("bash", "-c", tc.validateScript())
                        .directory(sandbox.toFile())
                        .redirectErrorStream(true)
                        .start();
                int exitCode = validate.waitFor();
                return new TestRunResult(exitCode == 0, cost);
            }

            return new TestRunResult(true, cost);

        } finally {
            deleteDirectory(sandbox);
        }
    }

    private static void deleteDirectory(Path path) throws IOException {
        if (Files.exists(path)) {
            try (var walk = Files.walk(path)) {
                walk.sorted(java.util.Comparator.reverseOrder())
                        .forEach(p -> {
                            try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                        });
            }
        }
    }
}
