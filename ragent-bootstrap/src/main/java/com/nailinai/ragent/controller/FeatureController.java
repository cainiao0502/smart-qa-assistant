package com.nailinai.ragent.controller;

import com.nailinai.ragent.feature.FeatureFlagService;
import com.nailinai.ragent.feature.FeatureFlagsResponse;
import com.nailinai.ragent.framework.common.Result;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/features")
public class FeatureController {

    private final FeatureFlagService featureFlagService;

    public FeatureController(FeatureFlagService featureFlagService) {
        this.featureFlagService = featureFlagService;
    }

    @GetMapping
    public Result<FeatureFlagsResponse> get(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return Result.success(featureFlagService.get());
    }
}
