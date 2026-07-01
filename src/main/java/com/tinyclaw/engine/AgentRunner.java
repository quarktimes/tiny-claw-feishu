package com.tinyclaw.engine;

import com.tinyclaw.tool.ToolRegistry;

/**
 * Interface for running sub-agents, consumed by SubAgentTool.
 */
@FunctionalInterface
public interface AgentRunner {
    /**
     * Run a sub-agent with read-only tools and return a summary.
     *
     * @param prompt        the task for the sub-agent
     * @param toolRegistry  tools available to the sub-agent (typically read-only)
     * @param reporter      reporter for sub-agent activity (may be null)
     * @return a text summary of the sub-agent's findings
     */
    String runSub(String prompt, ToolRegistry toolRegistry, Reporter reporter);
}
