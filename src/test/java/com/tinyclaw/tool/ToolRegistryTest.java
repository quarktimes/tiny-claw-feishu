package com.tinyclaw.tool;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tinyclaw.schema.ToolCall;
import com.tinyclaw.schema.ToolDefinition;
import com.tinyclaw.schema.ToolResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for ToolRegistry, middleware chain, and tool registration.
 */
class ToolRegistryTest {

    private ToolRegistry registry;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @BeforeEach
    void setUp() {
        registry = new ToolRegistry();
    }

    @Test
    @DisplayName("register and execute a tool")
    void registerAndExecute() {
        registry.register(new TestTool("echo"));
        ObjectNode args = MAPPER.createObjectNode().put("message", "hello");
        ToolResult result = registry.execute(null, new ToolCall("call-1", "echo", args));

        assertFalse(result.isError());
        assertEquals("hello", result.output());
    }

    @Test
    @DisplayName("unknown tool returns error")
    void unknownTool() {
        ToolResult result = registry.execute(null, new ToolCall("call-1", "nonexistent", MAPPER.createObjectNode()));
        assertTrue(result.isError());
        assertTrue(result.output().contains("Unknown tool"));
    }

    @Test
    @DisplayName("middleware can reject a tool call")
    void middlewareRejection() {
        registry.register(new TestTool("echo"));
        registry.use((ctx, call) -> ToolResult.error(call.id(), "Blocked by policy"));

        ToolResult result = registry.execute(null, new ToolCall("call-1", "echo", MAPPER.createObjectNode()));
        assertTrue(result.isError());
        assertTrue(result.output().contains("Blocked"));
    }

    @Test
    @DisplayName("middleware can allow a tool call")
    void middlewareAllow() {
        registry.register(new TestTool("echo"));
        registry.use((ctx, call) -> null);

        ToolResult result = registry.execute(null, new ToolCall("call-1", "echo", MAPPER.createObjectNode().put("message", "ok")));
        assertFalse(result.isError());
        assertEquals("ok", result.output());
    }

    @Test
    @DisplayName("multiple middlewares run in order")
    void middlewareChain() {
        registry.register(new TestTool("echo"));

        StringBuilder order = new StringBuilder();
        registry.use((ctx, call) -> {
            order.append("1");
            return null;
        });
        registry.use((ctx, call) -> {
            order.append("2");
            return null;
        });

        registry.execute(null, new ToolCall("call-1", "echo", MAPPER.createObjectNode().put("message", "test")));
        assertEquals("12", order.toString(), "Middleware should execute in order");
    }

    @Test
    @DisplayName("first middleware rejection short-circuits chain")
    void middlewareShortCircuit() {
        registry.register(new TestTool("echo"));

        StringBuilder order = new StringBuilder();
        registry.use((ctx, call) -> {
            order.append("1");
            return ToolResult.error(call.id(), "blocked");
        });
        registry.use((ctx, call) -> {
            order.append("2");
            return null;
        });

        ToolResult result = registry.execute(null, new ToolCall("call-1", "echo", MAPPER.createObjectNode()));
        assertTrue(result.isError());
        assertEquals("1", order.toString(), "Second middleware should not run");
    }

    @Test
    @DisplayName("getAvailableTools returns definitions")
    void getAvailableTools() {
        TestTool tool1 = new TestTool("read");
        TestTool tool2 = new TestTool("write");
        registry.register(tool1);
        registry.register(tool2);

        var defs = registry.getAvailableTools();
        assertEquals(2, defs.size());
        assertEquals("read", defs.get(0).name());
        assertEquals("write", defs.get(1).name());
    }

    /** A simple test tool that echoes its "message" argument. */
    static class TestTool implements Tool {
        private final String name;

        TestTool(String name) { this.name = name; }

        @Override
        public String name() { return name; }

        @Override
        public ToolDefinition definition() {
            return new ToolDefinition(name, "Test tool",
                    MAPPER.createObjectNode().put("type", "object"));
        }

        @Override
        public ToolResult execute(ToolCall call) {
            String msg = call.arguments().has("message") ? call.arguments().get("message").asText() : name;
            return ToolResult.ok(call.id(), msg);
        }
    }
}
