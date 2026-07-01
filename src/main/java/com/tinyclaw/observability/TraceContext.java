package com.tinyclaw.observability;

import com.tinyclaw.engine.Reporter;

/**
 * Lightweight context for propagating trace spans and reporter through the system.
 * Each layer creates a child span and returns a new context, mimicking
 */
public class TraceContext {
    private final Span currentSpan;
    private final Reporter reporter;

    /** Create a context starting from a root span. */
    public TraceContext(Span rootSpan) {
        this.currentSpan = rootSpan;
        this.reporter = null;
    }

    /** Internal: create a context with span and reporter. */
    private TraceContext(Span span, Reporter reporter) {
        this.currentSpan = span;
        this.reporter = reporter;
    }

    /** Create a context with root span and reporter (for server mode). */
    public static TraceContext withReporter(Span rootSpan, Reporter reporter) {
        return new TraceContext(rootSpan, reporter);
    }

    /** Get the current span in this context. */
    public Span currentSpan() {
        return currentSpan;
    }

    
    public Reporter reporter() {
        return reporter;
    }

    /**
     * Start a child span and return a new context with it.
     * Preserves the reporter from parent context.
     */
    public TraceContext startSpan(String name) {
        Span child = currentSpan.startChild(name);
        return new TraceContext(child, reporter);
    }

    /** End the current span. */
    public void endSpan() {
        if (currentSpan != null) {
            currentSpan.end();
        }
    }
}
