package com.tinyclaw.schema;

public enum Role {
    SYSTEM,
    USER,
    ASSISTANT;

    public String toApiString() {
        return name().toLowerCase();
    }

    public static Role fromApiString(String s) {
        return switch (s.toLowerCase()) {
            case "system" -> SYSTEM;
            case "user" -> USER;
            case "assistant" -> ASSISTANT;
            default -> throw new IllegalArgumentException("Unknown role: " + s);
        };
    }
}
