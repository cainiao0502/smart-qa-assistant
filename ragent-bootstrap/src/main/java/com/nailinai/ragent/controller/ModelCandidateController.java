package com.nailinai.ragent.controller;

import com.nailinai.ragent.audit.AuditService;
import com.nailinai.ragent.config.ConfigSecretMissingException;
import com.nailinai.ragent.dto.request.CreateModelCandidateRequest;
import com.nailinai.ragent.dto.request.UpdateModelCandidateRequest;
import com.nailinai.ragent.dto.response.ModelCandidateResponse;
import com.nailinai.ragent.dto.response.ModelHealthResponse;
import com.nailinai.ragent.dto.response.ModelReloadResponse;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.framework.common.Result;
import com.nailinai.ragent.model.ModelCandidateService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 管理端聊天模型候选。
 *
 * <p>路径在 {@code AsyncSafeSaInterceptor} 的 admin-only 墙内。密钥只回显掩码；
 * 写操作不自动生效，需显式 {@code POST /reload}。缺少 {@code APP_CONFIG_SECRET} 时
 * 写密钥/reload DB 密文返回 503。</p>
 */
@RestController
@RequestMapping("/api/admin/models")
public class ModelCandidateController {

    private static final String RESOURCE_TYPE = "model_candidate";

    private final ModelCandidateService modelCandidateService;
    private final AuditService auditService;

    public ModelCandidateController(ModelCandidateService modelCandidateService,
                                    AuditService auditService) {
        this.modelCandidateService = modelCandidateService;
        this.auditService = auditService;
    }

    @GetMapping("/candidates")
    public Result<List<ModelCandidateResponse>> list(HttpServletResponse response) {
        noStore(response);
        return Result.success(modelCandidateService.list());
    }

    @PostMapping("/candidates")
    public Result<ModelCandidateResponse> create(@Valid @RequestBody CreateModelCandidateRequest request) {
        ModelCandidateResponse created = modelCandidateService.create(request);
        // 保存即生效：先提交行，再原子重载路由；重载失败返回错误（行已落库，可修复后手动重载）
        modelCandidateService.reload();
        auditService.record("model_candidate.create", RESOURCE_TYPE, String.valueOf(created.getId()),
                "SUCCESS", detail(created));
        return Result.success(created);
    }

    @PutMapping("/candidates/{id}")
    public Result<ModelCandidateResponse> update(@PathVariable Long id,
                                                 @Valid @RequestBody UpdateModelCandidateRequest request) {
        ModelCandidateResponse updated = modelCandidateService.update(id, request);
        modelCandidateService.reload();
        auditService.record("model_candidate.update", RESOURCE_TYPE, String.valueOf(id),
                "SUCCESS", detail(updated));
        return Result.success(updated);
    }

    @DeleteMapping("/candidates/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        modelCandidateService.delete(id);
        modelCandidateService.reload();
        auditService.record("model_candidate.delete", RESOURCE_TYPE, String.valueOf(id),
                "SUCCESS", Map.of("id", id));
        return Result.success();
    }

    @PostMapping("/reload")
    public Result<ModelReloadResponse> reload() {
        ModelReloadResponse reloaded = modelCandidateService.reload();
        auditService.record("model_candidate.reload", RESOURCE_TYPE, "all", "SUCCESS",
                Map.of("source", reloaded.getSource(),
                        "primaryCount", reloaded.getPrimaryCount()));
        return Result.success(reloaded);
    }

    @GetMapping("/health")
    public Result<ModelHealthResponse> health(HttpServletResponse response) {
        noStore(response);
        return Result.success(modelCandidateService.health());
    }

    /** 密钥缺失/格式非法：503，而不是静默写明文或回落到 env。 */
    @ExceptionHandler(ConfigSecretMissingException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public Result<Void> handleSecretMissing(ConfigSecretMissingException ex) {
        return Result.failure(ErrorCode.INTERNAL_ERROR, ex.getMessage());
    }

    private Map<String, Object> detail(ModelCandidateResponse response) {
        return Map.of("id", response.getId(),
                "role", response.getRole(),
                "provider", response.getProvider(),
                "model", response.getModel(),
                "protocol", response.getProtocol() == null ? "" : response.getProtocol(),
                "capability", response.getCapability() == null ? "" : response.getCapability(),
                "apiKeyMask", response.getApiKeyMask() == null ? "" : response.getApiKeyMask());
    }

    private void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }
}