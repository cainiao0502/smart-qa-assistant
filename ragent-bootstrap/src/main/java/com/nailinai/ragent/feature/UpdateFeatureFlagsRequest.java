package com.nailinai.ragent.feature;

import jakarta.validation.constraints.NotNull;

public record UpdateFeatureFlagsRequest(
        @NotNull Boolean agentEnabled,
        @NotNull Boolean skillsEnabled,
        @NotNull Boolean mcpEnabled
) {
}
