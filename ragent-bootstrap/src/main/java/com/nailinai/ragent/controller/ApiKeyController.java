package com.nailinai.ragent.controller;

import com.nailinai.ragent.apikey.ApiKeyCreated;
import com.nailinai.ragent.apikey.ApiKeyService;
import com.nailinai.ragent.audit.AuditService;
import com.nailinai.ragent.dto.request.CreateApiKeyRequest;
import com.nailinai.ragent.dto.response.ApiKeyResponse;
import com.nailinai.ragent.dto.response.CreatedApiKeyResponse;
import com.nailinai.ragent.entity.ApiKey;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.framework.common.Result;
import com.nailinai.ragent.user.context.UserIdHolder;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * API Key 自助管理：创建、列表、撤销自己的 key。
 *
 * <p>原始 key 只在创建响应返回一次；列表永远只返回 {@code keyPrefix}。</p>
 */
@Tag(name = "API Key", description = "OpenAI 兼容接口的访问密钥管理")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/api-keys")
public class ApiKeyController {

    private final ApiKeyService apiKeyService;
    private final AuditService auditService;

    public ApiKeyController(ApiKeyService apiKeyService, AuditService auditService) {
        this.apiKeyService = apiKeyService;
        this.auditService = auditService;
    }

    @PostMapping
    public ResponseEntity<Result<CreatedApiKeyResponse>> create(@Valid @RequestBody CreateApiKeyRequest request) {
        Long userId = UserIdHolder.get();
        ApiKeyCreated created = apiKeyService.create(userId, request.getName(), request.getExpiresAt());
        ApiKey key = created.apiKey();
        auditService.record("api_key.create", "api_key", String.valueOf(key.getId()), "SUCCESS",
                Map.of("name", key.getName(), "prefix", key.getKeyPrefix()));
        CreatedApiKeyResponse response = CreatedApiKeyResponse.builder()
                .id(key.getId())
                .name(key.getName())
                .keyPrefix(key.getKeyPrefix())
                .scopes(key.getScopes())
                .expiresAt(key.getExpiresAt())
                .createdAt(key.getCreatedAt())
                .apiKey(created.rawKey())
                .build();
        // 原始 key 不应被任何中间层缓存
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Result.success(response));
    }

    @GetMapping
    public Result<List<ApiKeyResponse>> list() {
        Long userId = UserIdHolder.get();
        List<ApiKeyResponse> responses = apiKeyService.list(userId).stream()
                .map(ApiKeyController::toResponse)
                .toList();
        return Result.success(responses);
    }

    @DeleteMapping("/{id}")
    public Result<Void> revoke(@PathVariable Long id) {
        Long userId = UserIdHolder.get();
        boolean revoked = apiKeyService.revoke(userId, id);
        if (!revoked) {
            return Result.failure(ErrorCode.NOT_FOUND, "api key not found or already revoked");
        }
        auditService.record("api_key.revoke", "api_key", String.valueOf(id), "SUCCESS", null);
        return Result.success();
    }

    private static ApiKeyResponse toResponse(ApiKey key) {
        return ApiKeyResponse.builder()
                .id(key.getId())
                .name(key.getName())
                .keyPrefix(key.getKeyPrefix())
                .scopes(key.getScopes())
                .lastUsedAt(key.getLastUsedAt())
                .expiresAt(key.getExpiresAt())
                .revokedAt(key.getRevokedAt())
                .createdAt(key.getCreatedAt())
                .build();
    }
}