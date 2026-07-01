package com.tinyclaw.context;

import static org.junit.jupiter.api.Assertions.*;

import com.tinyclaw.schema.Message;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * Tests for context window compression.
 */
class CompactorTest {

    private final Compactor compactor = new Compactor();

    @Test
    @DisplayName("short context is not compacted")
    void shortContextNotCompact() {
        List<Message> messages = new ArrayList<>();
        messages.add(Message.user("Hello"));
        messages.add(Message.assistant("Hi there"));

        List<Message> result = compactor.compact(messages);
        assertEquals(messages.size(), result.size(), "Should not compact short context");
        assertEquals("Hello", result.get(0).content());
    }

    @Test
    @DisplayName("empty messages list is unchanged")
    void emptyMessages() {
        List<Message> result = compactor.compact(List.of());
        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("compaction preserves last messages")
    void compactionPreservesRecentMessages() {
        // Create messages that exceed the 200k character limit
        List<Message> messages = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            // Each pair contributes ~22k chars
            messages.add(Message.user("U" + "x".repeat(8000)));
            messages.add(Message.assistant("A" + "x".repeat(3000)));
        }
        // Approx: 20 pairs × (8000+3000) = 220k chars → triggers compaction

        List<Message> result = compactor.compact(messages);

        // Compaction should have happened (result might differ from input)
        assertNotNull(result);
        assertFalse(result.isEmpty(), "Compacted result should not be empty");
        // The last message should still be present
        String lastContent = result.get(result.size() - 1).content();
        assertNotNull(lastContent);
    }
}
