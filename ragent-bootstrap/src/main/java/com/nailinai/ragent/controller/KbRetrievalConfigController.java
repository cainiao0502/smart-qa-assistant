package com.nailinai.ragent.controller;

import com.nailinai.ragent.audit.AuditService;
import com.nailinai.ragent.chat.retrieve.KbRetrievalConfigService;
import com.nailinai.ragent.dto.request.UpdateKbRetrievalConfigRequest;
import com.nailinai.ragent.dto.response.KbRetrievalConfigResponse;
import com.nailinai.ragent.framework.common.Result;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理端每知识库检索配置。
 *
 * <p>路径在 {@code AsyncSafeSaInterceptor} 的 admin-only 墙内。所有写操作写审计；
 * 删除 KB 级覆盖（DELETE）等价于「全部继承全局」，幂等。</p>
 */
@RestController
@RequestMapping("/api/admin/kb/{kbId}/retrieval-config")
public class KbRetrievalConfigController {

    private static final String RESOURCE_TYPE = "kb_retrieval_config";

    private final KbRetrievalConfigService retrievalConfigService;
    private final AuditService auditService;

    public KbRetrievalConfigController(KbRetrievalConfigService retrievalConfigService,
                                       AuditService auditService) {
        this.retrievalConfigService = retrievalConfigService;
        this.auditService = auditService;
    }

    @GetMapping
    public Result<KbRetrievalConfigResponse> get(@PathVariable Long kbId, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        retrievalConfigService.requireKb(kbId);
        return Result.success(response(kbId));
    }

    @PutMapping
    public Result<KbRetrievalConfigResponse> update(@PathVariable Long kbId,
                                                    @Valid @RequestBody UpdateKbRetrievalConfigRequest request) {
        retrievalConfigService.update(kbId, request);
        auditService.record("kb_retrieval_config.update", RESOURCE_TYPE, String.valueOf(kbId), "SUCCESS",
                Map.of("kbId", kbId));
        return Result.success(response(kbId));
    }

    @DeleteMapping
    public Result<Void> reset(@PathVariable Long kbId) {
        retrievalConfigService.reset(kbId);
        auditService.record("kb_retrieval_config.reset", RESOURCE_TYPE, String.valueOf(kbId), "SUCCESS",
                Map.of("kbId", kbId));
        return Result.success();
    }

    private KbRetrievalConfigResponse response(Long kbId) {
        return KbRetrievalConfigResponse.builder()
                .kbId(kbId)
                .overrides(retrievalConfigService.overrides(kbId))
                .effective(retrievalConfigService.effective(kbId))
                .global(retrievalConfigService.globalSettings())
                .build();
    }
}