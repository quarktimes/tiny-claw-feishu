package com.tinyclaw.context;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Global registry of sessions by session ID.
 * Thread-safe singleton.
 */
public class SessionManager {
    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();

    /** Get an existing session or null. */
    public Session get(String id) {
        return sessions.get(id);
    }

    /** Create or get a session. */
    public Session getOrCreate(String id, String workDir) {
        return sessions.computeIfAbsent(id, k -> new Session(k, workDir));
    }

    /** Remove a session. */
    public Session remove(String id) {
        return sessions.remove(id);
    }

    /** Number of active sessions. */
    public int size() {
        return sessions.size();
    }

    /** Singleton instance. */
    public static final SessionManager GLOBAL = new SessionManager();
}
