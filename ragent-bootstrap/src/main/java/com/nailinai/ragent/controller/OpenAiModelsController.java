package com.nailinai.ragent.controller;

import com.nailinai.ragent.entity.KnowledgeBase;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.kb.KnowledgeBaseAccessService;
import com.nailinai.ragent.user.context.UserIdHolder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI `GET /v1/models`：把可读知识库暴露为 {@code kb:<id>} 模型别名。
 */
@Tag(name = "OpenAI 兼容", description = "OpenAI SDK/客户端可直接接入的 /v1 接口")
@SecurityRequirement(name = "apiKeyAuth")
@RestController
@RequestMapping("/v1")
public class OpenAiModelsController {

    private final KnowledgeBaseAccessService accessService;

    public OpenAiModelsController(KnowledgeBaseAccessService accessService) {
        this.accessService = accessService;
    }

    @Operation(summary = "模型列表", description = "返回 ragent 默认模型与当前 API Key 用户可读的 kb:<id> 别名")
    @GetMapping("/models")
    public Map<String, Object> models() {
        Long userId = UserIdHolder.get();
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "api key required");
        }
        List<Map<String, Object>> data = new ArrayList<>();
        data.add(model("ragent", "ragent"));
        for (KnowledgeBase kb : accessService.listAccessible(userId)) {
            data.add(model("kb:" + kb.getId(), kb.getName()));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("object", "list");
        result.put("data", data);
        return result;
    }

    private static Map<String, Object> model(String id, String ownedBy) {
        Map<String, Object> model = new LinkedHashMap<>();
        model.put("id", id);
        model.put("object", "model");
        model.put("created", 1735689600L);
        model.put("owned_by", ownedBy);
        return model;
    }
}