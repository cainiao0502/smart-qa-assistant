package com.nailinai.ragent.feature;

public record FeatureFlagsResponse(
        boolean agentEnabled,
        boolean skillsEnabled,
        boolean mcpEnabled,
        boolean mcpConfigured
) {
}
