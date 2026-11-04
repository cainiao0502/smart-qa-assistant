package com.nailinai.ragent.controller;

import com.nailinai.ragent.audit.AuditService;
import com.nailinai.ragent.dto.request.PromptPreviewRequest;
import com.nailinai.ragent.dto.request.PromptPublishRequest;
import com.nailinai.ragent.dto.response.PromptPreviewResponse;
import com.nailinai.ragent.dto.response.PromptTemplateDetailResponse;
import com.nailinai.ragent.dto.response.PromptTemplateSummary;
import com.nailinai.ragent.dto.response.PromptTemplateVersionResponse;
import com.nailinai.ragent.entity.PromptTemplate;
import com.nailinai.ragent.framework.common.Result;
import com.nailinai.ragent.prompt.PromptTemplateKeys;
import com.nailinai.ragent.prompt.PromptTemplateService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 管理端 Prompt 模板配置。
 *
 * <p>路径在 {@code AsyncSafeSaInterceptor} 的 admin-only 墙内。发布/回滚/重置都写审计，
 * 审计 detail 只放 key/version/checksum，不落 Prompt 正文。</p>
 */
@RestController
@RequestMapping("/api/admin/prompts")
public class PromptTemplateController {

    private static final String RESOURCE_TYPE = "prompt_template";

    private final PromptTemplateService promptTemplateService;
    private final AuditService auditService;

    public PromptTemplateController(PromptTemplateService promptTemplateService,
                                    AuditService auditService) {
        this.promptTemplateService = promptTemplateService;
        this.auditService = auditService;
    }

    @GetMapping
    public Result<List<PromptTemplateSummary>> list(HttpServletResponse response) {
        noStore(response);
        Map<String, PromptTemplate> active = promptTemplateService.activeTemplates().stream()
                .collect(Collectors.toMap(
                        PromptTemplate::getTemplateKey,
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new));
        List<PromptTemplateSummary> summaries = PromptTemplateKeys.all().stream()
                .map(spec -> toSummary(spec, active.get(spec.key())))
                .toList();
        return Result.success(summaries);
    }

    @GetMapping("/{key}")
    public Result<PromptTemplateDetailResponse> detail(@PathVariable String key,
                                                       HttpServletResponse response) {
        noStore(response);
        PromptTemplateKeys.Spec spec = promptTemplateService.spec(key);
        PromptTemplate active = promptTemplateService.active(key);
        List<PromptTemplate> versions = promptTemplateService.versions(key);
        String content = active != null
                ? active.getContent()
                : promptTemplateService.defaultContent(key);
        PromptTemplateDetailResponse detail = PromptTemplateDetailResponse.builder()
                .key(spec.key())
                .label(spec.label())
                .activeVersion(active == null ? null : active.getVersion())
                .customized(active != null)
                .content(content)
                .defaultContent(promptTemplateService.defaultContent(key))
                .requiredVariables(spec.requiredVariables())
                .allowedVariables(spec.allowedVariables())
                .updatedAt(active == null ? null : active.getUpdatedAt())
                .versions(versions.stream().map(this::toVersion).toList())
                .build();
        return Result.success(detail);
    }

    @PostMapping("/{key}/versions")
    public Result<PromptTemplateVersionResponse> publish(@PathVariable String key,
                                                         @Valid @RequestBody PromptPublishRequest request) {
        PromptTemplate template = promptTemplateService.publish(key, request.getContent(), request.getNote());
        auditService.record("prompt_template.publish", RESOURCE_TYPE, key, "SUCCESS",
                Map.of("version", template.getVersion(),
                        "checksum", template.getChecksum() == null ? "" : template.getChecksum()));
        return Result.success(toVersion(template));
    }

    @PostMapping("/{key}/versions/{version}/activate")
    public Result<PromptTemplateVersionResponse> activate(@PathVariable String key,
                                                          @PathVariable int version) {
        PromptTemplate template = promptTemplateService.activate(key, version);
        auditService.record("prompt_template.activate", RESOURCE_TYPE, key, "SUCCESS",
                Map.of("version", version));
        return Result.success(toVersion(template));
    }

    @PostMapping("/{key}/reset")
    public Result<Void> reset(@PathVariable String key) {
        promptTemplateService.reset(key);
        auditService.record("prompt_template.reset", RESOURCE_TYPE, key, "SUCCESS", Map.of());
        return Result.success();
    }

    @PostMapping("/{key}/preview")
    public Result<PromptPreviewResponse> preview(@PathVariable String key,
                                                 @RequestBody(required = false) PromptPreviewRequest request) {
        PromptPreviewRequest actual = request == null ? new PromptPreviewRequest() : request;
        PromptTemplateService.PreviewResult preview = promptTemplateService.preview(
                key, actual.getContent(), actual.getVariables());
        return Result.success(PromptPreviewResponse.builder()
                .rendered(preview.rendered())
                .missingVariables(preview.missingVariables())
                .build());
    }

    private PromptTemplateSummary toSummary(PromptTemplateKeys.Spec spec, PromptTemplate active) {
        return PromptTemplateSummary.builder()
                .key(spec.key())
                .label(spec.label())
                .activeVersion(active == null ? null : active.getVersion())
                .customized(active != null)
                .updatedAt(active == null ? null : active.getUpdatedAt())
                .requiredVariables(spec.requiredVariables())
                .allowedVariables(spec.allowedVariables())
                .build();
    }

    private PromptTemplateVersionResponse toVersion(PromptTemplate template) {
        return PromptTemplateVersionResponse.builder()
                .version(template.getVersion())
                .status(template.getStatus())
                .note(template.getNote())
                .checksum(template.getChecksum())
                .createdBy(template.getCreatedBy())
                .createdAt(template.getCreatedAt())
                .updatedAt(template.getUpdatedAt())
                .activatedAt(template.getActivatedAt())
                .build();
    }

    private void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }
}