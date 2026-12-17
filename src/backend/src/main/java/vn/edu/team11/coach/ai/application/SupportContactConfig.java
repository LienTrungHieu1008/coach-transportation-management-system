package vn.edu.team11.coach.ai.application;

import java.util.Optional;

/**
 * Provides the operator-configured official contact channel for UC-P12 A2.
 * Returns empty when unconfigured; never invents a fallback contact value.
 */
public final class SupportContactConfig {
    private final String channel;

    public SupportContactConfig(String channel) {
        this.channel = (channel == null || channel.isBlank()) ? null : channel.trim();
    }

    public Optional<String> getConfiguredContact() {
        return Optional.ofNullable(channel);
    }
}
