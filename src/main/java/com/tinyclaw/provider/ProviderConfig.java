package com.tinyclaw.provider;

import java.time.Duration;

/**
 * Configuration for an LLM API provider.
 */
public record ProviderConfig(
        String apiKey,
        String baseUrl,
        String model,
        Duration timeout
) {
    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private String apiKey;
        private String baseUrl;
        private String model;
        private Duration timeout = Duration.ofSeconds(60);

        public Builder apiKey(String apiKey) { this.apiKey = apiKey; return this; }
        public Builder baseUrl(String baseUrl) { this.baseUrl = baseUrl; return this; }
        public Builder model(String model) { this.model = model; return this; }
        public Builder timeout(Duration timeout) { this.timeout = timeout; return this; }

        public ProviderConfig build() {
            if (apiKey == null || apiKey.isBlank()) throw new IllegalArgumentException("apiKey is required");
            if (baseUrl == null || baseUrl.isBlank()) throw new IllegalArgumentException("baseUrl is required");
            if (model == null || model.isBlank()) throw new IllegalArgumentException("model is required");
            return new ProviderConfig(apiKey, baseUrl, model, timeout);
        }
    }
}
