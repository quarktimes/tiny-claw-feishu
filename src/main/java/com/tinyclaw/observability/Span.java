package com.tinyclaw.observability;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * A trace span representing one operation in the agent execution tree.
 * Spans form a tree structure: a root span with child spans for turns, tools, etc.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class Span {
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT);

    private final String name;
    private final long startTimeNanos;
    private volatile long endTimeNanos;
    private volatile boolean ended;
    private final Map<String, Object> attributes = new LinkedHashMap<>();
    private final Collection<Span> children = new ConcurrentLinkedQueue<>();

    public Span(String name) {
        this.name = name;
        this.startTimeNanos = System.nanoTime();
    }

    /** End this span, recording the duration. */
    public void end() {
        if (!ended) {
            this.endTimeNanos = System.nanoTime();
            this.ended = true;
        }
    }

    /** Add a metadata attribute. */
    public void addAttribute(String key, Object value) {
        attributes.put(key, value);
    }

    /** Create and add a child span. */
    public Span startChild(String childName) {
        Span child = new Span(childName);
        children.add(child);
        return child;
    }

    // --- JSON serialization helpers ---

    public String getName() { return name; }

    public long getDurationMs() {
        long end = ended ? endTimeNanos : System.nanoTime();
        return (end - startTimeNanos) / 1_000_000L;
    }

    public Map<String, Object> getAttributes() { return attributes; }
    public List<Span> getChildren() { return List.copyOf(children); }

    /**
     * Serialize this span tree to a pretty-printed JSON string.
     */
    public String toJson() {
        try {
            return MAPPER.writeValueAsString(this);
        } catch (Exception e) {
            return "{\"error\": \"" + e.getMessage() + "\"}";
        }
    }

    // --- Jackson getters for serialization ---

    public Instant getStartTime() {
        // Approximate start time using Instant.now() minus duration
        return Instant.now().minusMillis(getDurationMs());
    }
}
