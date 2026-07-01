package com.tinyclaw.eval;

/**
 * A single test case for the benchmark suite.
 */
public record TestCase(
        String id,
        String name,
        String setupScript,
        String taskPrompt,
        String validateScript,
        int maxTurns
) {}
