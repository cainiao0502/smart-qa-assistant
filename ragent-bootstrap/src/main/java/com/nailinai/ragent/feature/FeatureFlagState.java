package com.nailinai.ragent.feature;

public record FeatureFlagState(boolean agentEnabled, boolean skillsEnabled, boolean mcpEnabled) {
    public static FeatureFlagState disabled() {
        return new FeatureFlagState(false, false, false);
    }
}
