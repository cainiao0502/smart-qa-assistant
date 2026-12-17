package com.nailinai.ragent.feature;

import com.nailinai.ragent.chat.service.McpProcessManager;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.user.context.UserIdHolder;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FeatureFlagService {

    private static final Logger log = LoggerFactory.getLogger(FeatureFlagService.class);
    private static final long CACHE_TTL_MILLIS = 3000L;

    private final FeatureFlagMapper mapper;
    private final McpProcessManager mcpProcessManager;
    private final boolean mcpConfigured;
    private volatile FeatureFlagState state = FeatureFlagState.disabled();
    private volatile long expiresAtMillis;

    public FeatureFlagService(FeatureFlagMapper mapper,
                              McpProcessManager mcpProcessManager,
                              @Value("${app.mcp.enabled:false}") boolean mcpConfigured) {
        this.mapper = mapper;
        this.mcpProcessManager = mcpProcessManager;
        this.mcpConfigured = mcpConfigured;
    }

    @PostConstruct
    public void load() {
        refresh();
    }

    public FeatureFlagsResponse get() {
        if (System.currentTimeMillis() >= expiresAtMillis) {
            refresh();
        }
        FeatureFlagState current = state;
        return new FeatureFlagsResponse(
                current.agentEnabled(),
                current.agentEnabled() && current.skillsEnabled(),
                current.agentEnabled() && current.mcpEnabled() && mcpConfigured,
                mcpConfigured
        );
    }

    @Transactional
    public synchronized FeatureFlagsResponse update(UpdateFeatureFlagsRequest request) {
        if (Boolean.TRUE.equals(request.mcpEnabled()) && !mcpConfigured) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "MCP integration is disabled by deployment configuration (APP_MCP_ENABLED=false)");
        }
        boolean agentEnabled = Boolean.TRUE.equals(request.agentEnabled());
        boolean skillsEnabled = agentEnabled && Boolean.TRUE.equals(request.skillsEnabled());
        boolean mcpEnabled = agentEnabled && Boolean.TRUE.equals(request.mcpEnabled());
        mapper.update(agentEnabled, skillsEnabled, mcpEnabled, UserIdHolder.get());
        state = new FeatureFlagState(agentEnabled, skillsEnabled, mcpEnabled);
        expiresAtMillis = System.currentTimeMillis() + CACHE_TTL_MILLIS;
        if (!mcpEnabled) {
            try {
                mcpProcessManager.stopAll();
            } catch (RuntimeException ex) {
                log.warn("MCP was disabled but a local process could not be stopped cleanly: {}", ex.getMessage());
            }
        }
        return get();
    }

    private synchronized void refresh() {
        try {
            FeatureFlagState loaded = mapper.select();
            state = loaded == null ? FeatureFlagState.disabled() : loaded;
        } catch (RuntimeException ex) {
            log.warn("Unable to refresh platform feature flags, keeping the last known settings: {}", ex.getMessage());
        }
        expiresAtMillis = System.currentTimeMillis() + CACHE_TTL_MILLIS;
    }
}
