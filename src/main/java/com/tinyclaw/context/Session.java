package com.tinyclaw.context;

import com.tinyclaw.schema.Message;
import com.tinyclaw.schema.Role;
import com.tinyclaw.schema.Usage;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * A conversation session holding message history and accumulated token/cost data.
 */
public class Session {
    private final String id;
    private final String workDir;
    private final Instant createdAt;
    private final List<Message> history = new ArrayList<>();
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();

    private volatile Instant updatedAt;
    private int totalPromptTokens;
    private int totalCompletionTokens;
    private double totalCostCNY;

    public Session(String id, String workDir) {
        this.id = id != null ? id : UUID.randomUUID().toString().replace("-", "");
        this.workDir = workDir;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void append(Message... msgs) {
        lock.writeLock().lock();
        try {
            Collections.addAll(history, msgs);
            updatedAt = Instant.now();
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** Append a list of messages. */
    public void appendAll(List<Message> msgs) {
        lock.writeLock().lock();
        try {
            history.addAll(msgs);
            updatedAt = Instant.now();
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Get the last N messages as working memory.
     */
    public List<Message> getWorkingMemory(int limit) {
        lock.readLock().lock();
        try {
            int total = history.size();
            if (total <= limit || limit <= 0) {
                return List.copyOf(history);
            }

            List<Message> res = new ArrayList<>(history.subList(total - limit, total));

            // Strip leading orphan ToolResult messages
            while (!res.isEmpty()) {
                Message first = res.get(0);
                if (first.role() == Role.USER && first.toolCallId() != null && !first.toolCallId().isBlank()) {
                    res.remove(0);
                } else {
                    break;
                }
            }

            return Collections.unmodifiableList(res);
        } finally {
            lock.readLock().unlock();
        }
    }

    /** Get the full message list for context compression. */
    public List<Message> getMessages() {
        lock.readLock().lock();
        try {
            return List.copyOf(history);
        } finally {
            lock.readLock().unlock();
        }
    }

    /** Replace the entire message list (used after compression). */
    public void setMessages(List<Message> newMessages) {
        lock.writeLock().lock();
        try {
            history.clear();
            history.addAll(newMessages);
            updatedAt = Instant.now();
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     */
    public void recordUsage(int promptTokens, int completionTokens, double costCNY) {
        lock.writeLock().lock();
        try {
            totalPromptTokens += promptTokens;
            totalCompletionTokens += completionTokens;
            totalCostCNY += costCNY;
        } finally {
            lock.writeLock().unlock();
        }
    }

    /** Record usage from a Usage record (convenience, extracts tokens only). */
    public void recordUsage(Usage usage) {
        if (usage == null) return;
        recordUsage(usage.promptTokens(), usage.completionTokens(), 0.0);
    }

    

    public String id() { return id; }
    public String workDir() { return workDir; }
    public Instant createdAt() { return createdAt; }
    public Instant updatedAt() { return updatedAt; }
    public int totalPromptTokens() { return totalPromptTokens; }
    public int totalCompletionTokens() { return totalCompletionTokens; }
    public int totalTokens() { return totalPromptTokens + totalCompletionTokens; }
    public double totalCostCNY() { return totalCostCNY; }
    public int messageCount() {
        lock.readLock().lock();
        try { return history.size(); }
        finally { lock.readLock().unlock(); }
    }
}
