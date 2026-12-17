package com.nailinai.ragent.controller;

import com.nailinai.ragent.audit.AuditService;
import com.nailinai.ragent.feature.FeatureFlagService;
import com.nailinai.ragent.feature.FeatureFlagsResponse;
import com.nailinai.ragent.feature.UpdateFeatureFlagsRequest;
import com.nailinai.ragent.framework.common.Result;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/admin/features")
public class AdminFeatureController {

    private final FeatureFlagService featureFlagService;
    private final AuditService auditService;

    public AdminFeatureController(FeatureFlagService featureFlagService, AuditService auditService) {
        this.featureFlagService = featureFlagService;
        this.auditService = auditService;
    }

    @GetMapping
    public Result<FeatureFlagsResponse> get(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return Result.success(featureFlagService.get());
    }

    @PutMapping
    public Result<FeatureFlagsResponse> update(@Valid @RequestBody UpdateFeatureFlagsRequest request) {
        FeatureFlagsResponse saved = featureFlagService.update(request);
        auditService.record("platform.features.update", "platform_features", "1", "SUCCESS", Map.of(
                "agentEnabled", saved.agentEnabled(),
                "skillsEnabled", saved.skillsEnabled(),
                "mcpEnabled", saved.mcpEnabled()
        ));
        return Result.success(saved);
    }
}
