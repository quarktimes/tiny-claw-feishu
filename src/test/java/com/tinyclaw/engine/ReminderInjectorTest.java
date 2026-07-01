package com.tinyclaw.engine;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tinyclaw.schema.Message;
import com.tinyclaw.schema.ToolCall;
import com.tinyclaw.schema.ToolResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for dead-loop detection in ReminderInjector.
 */
class ReminderInjectorTest {

    private ReminderInjector injector;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @BeforeEach
    void setUp() {
        injector = new ReminderInjector();
    }

    @Test
    @DisplayName("successful calls reset the counter")
    void successResetsCounter() {
        ToolCall call = new ToolCall("call-1", "edit_file", MAPPER.createObjectNode().put("old_text", "foo"));
        ToolResult result = ToolResult.error("call-1", "not found");

        // First failure
        assertNull(injector.checkAndInject(call, result));
        // Second failure
        assertNull(injector.checkAndInject(call, result));

        // Now a success
        ToolResult success = ToolResult.ok("call-1", "done");
        assertNull(injector.checkAndInject(call, success));

        // Should restart counting
        assertNull(injector.checkAndInject(call, result));
    }

    @Test
    @DisplayName("same failure fingerprint 3 times triggers reminder")
    void threeConsecutiveFailures() {
        ToolCall call = new ToolCall("call-1", "edit_file", MAPPER.createObjectNode().put("old_text", "foo"));
        ToolResult result = ToolResult.error("call-1", "not found");

        assertNull(injector.checkAndInject(call, result)); // 1st
        assertNull(injector.checkAndInject(call, result)); // 2nd

        Message reminder = injector.checkAndInject(call, result); // 3rd
        assertNotNull(reminder, "Should inject reminder after 3rd failure");
        assertTrue(reminder.content().contains("死循环"), "Reminder should mention dead-loop");
        assertTrue(reminder.content().contains("edit_file"), "Reminder should name the tool");
    }

    @Test
    @DisplayName("different tool calls have separate counters")
    void separateCountersPerFingerprint() {
        ToolCall editCall = new ToolCall("call-1", "edit_file", MAPPER.createObjectNode().put("old_text", "foo"));
        ToolCall bashCall = new ToolCall("call-2", "bash", MAPPER.createObjectNode().put("command", "ls"));

        ToolResult editErr = ToolResult.error("call-1", "not found");
        ToolResult bashErr = ToolResult.error("call-2", "timeout");

        // 2 failures for edit_file, 2 for bash — neither should trigger
        assertNull(injector.checkAndInject(editCall, editErr)); // edit_file:1
        assertNull(injector.checkAndInject(bashCall, bashErr)); // bash:1
        assertNull(injector.checkAndInject(editCall, editErr)); // edit_file:2
        assertNull(injector.checkAndInject(bashCall, bashErr)); // bash:2

        // 3rd edit_file failure triggers reminder
        Message editReminder = injector.checkAndInject(editCall, editErr); // edit_file:3
        assertNotNull(editReminder, "edit_file 3rd failure should trigger reminder");

        // 3rd bash failure also triggers reminder
        Message bashReminder = injector.checkAndInject(bashCall, bashErr); // bash:3
        assertNotNull(bashReminder, "bash 3rd failure should trigger reminder");
    }

    @Test
    @DisplayName("different arguments for same tool have separate counters")
    void differentArgumentsSeparateCounters() {
        ToolCall rmCall = new ToolCall("call-1", "bash", MAPPER.createObjectNode().put("command", "rm -rf /"));
        ToolCall lsCall = new ToolCall("call-2", "bash", MAPPER.createObjectNode().put("command", "ls -la"));
        ToolResult err = ToolResult.error("call-1", "failed");

        assertNull(injector.checkAndInject(rmCall, err)); // rm:1
        assertNull(injector.checkAndInject(lsCall, err)); // ls:1
        assertNull(injector.checkAndInject(rmCall, err)); // rm:2
        assertNull(injector.checkAndInject(lsCall, err)); // ls:2

        // 3rd rm call triggers reminder
        Message rmReminder = injector.checkAndInject(rmCall, err); // rm:3
        assertNotNull(rmReminder, "rm 3rd failure should trigger reminder");

        // 3rd ls call also triggers reminder (separate counter)
        Message lsReminder = injector.checkAndInject(lsCall, err); // ls:3
        assertNotNull(lsReminder, "ls 3rd failure should trigger reminder");
    }
}
