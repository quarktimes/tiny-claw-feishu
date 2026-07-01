package com.tinyclaw.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tinyclaw.engine.AgentRunner;
import com.tinyclaw.engine.Reporter;
import com.tinyclaw.schema.ToolCall;
import com.tinyclaw.schema.ToolDefinition;
import com.tinyclaw.schema.ToolResult;

/**
 * Tool that allows the main agent to delegate exploration tasks to a sub-agent.
 */
public class SubAgentTool implements Tool {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final AgentRunner agentRunner;
    private final ToolRegistry readOnlyRegistry;
    private final Reporter reporter;

    public SubAgentTool(AgentRunner agentRunner, ToolRegistry readOnlyRegistry) {
        this(agentRunner, readOnlyRegistry, null);
    }

    public SubAgentTool(AgentRunner agentRunner, ToolRegistry readOnlyRegistry, Reporter reporter) {
        this.agentRunner = agentRunner;
        this.readOnlyRegistry = readOnlyRegistry;
        this.reporter = reporter;
    }

    @Override
    public String name() {
        return "spawn_subagent";
    }

    @Override
    public ToolDefinition definition() {
        ObjectNode properties = MAPPER.createObjectNode();
        properties.set("task_prompt", MAPPER.createObjectNode()
                .put("type", "string")
                .put("description", "子智能体的探索任务描述"));

        ObjectNode schema = MAPPER.createObjectNode();
        schema.put("type", "object");
        schema.set("properties", properties);

        ArrayNode required = MAPPER.createArrayNode().add("task_prompt");
        schema.set("required", required);

        return new ToolDefinition(name(),
                "派出一个专门用于深度探索（Exploration）的子智能体。子智能体只能读取文件，搜索代码。它最终会给你一份全面的研究报告。",
                schema);
    }

    @Override
    public ToolResult execute(ToolCall call) {
        try {
            String prompt = call.arguments().get("task_prompt").asText();
            String summary = agentRunner.runSub(prompt, readOnlyRegistry, reporter);
            return ToolResult.ok(call.id(), summary);
        } catch (Exception e) {
            return ToolResult.error(call.id(), "子智能体运行失败: " + e.getMessage());
        }
    }
}
