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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PromptTemplateControllerTest {

    @Mock
    private PromptTemplateService promptTemplateService;
    @Mock
    private AuditService auditService;

    private PromptTemplateController controller;
    private HttpServletResponse response;

    @BeforeEach
    void setUp() {
        controller = new PromptTemplateController(promptTemplateService, auditService);
        response = mock(HttpServletResponse.class);
    }

    @Test
    @DisplayName("列表返回全部白名单 key，并标出已自定义的版本")
    void listReturnsEveryKey() {
        PromptTemplate active = template(PromptTemplateKeys.CHAT_QUERY_REWRITE, 2, "custom {{question}}");
        when(promptTemplateService.activeTemplates()).thenReturn(List.of(active));

        Result<List<PromptTemplateSummary>> result = controller.list(response);

        assertThat(result.getData()).hasSize(PromptTemplateKeys.allKeys().size());
        PromptTemplateSummary customized = result.getData().stream()
                .filter(summary -> summary.getKey().equals(PromptTemplateKeys.CHAT_QUERY_REWRITE))
                .findFirst().orElseThrow();
        assertThat(customized.isCustomized()).isTrue();
        assertThat(customized.getActiveVersion()).isEqualTo(2);
        assertThat(result.getData().stream()
                .filter(summary -> summary.getKey().equals(PromptTemplateKeys.CHAT_RAG_SYSTEM))
                .findFirst().orElseThrow().isCustomized()).isFalse();
        verify(response).setHeader("Cache-Control", "no-store");
    }

    @Test
    @DisplayName("详情返回当前内容、默认内容与历史版本")
    void detailReturnsContentAndVersions() {
        PromptTemplate active = template(PromptTemplateKeys.CHAT_RAG_SYSTEM, 3, "SYS");
        when(promptTemplateService.spec(PromptTemplateKeys.CHAT_RAG_SYSTEM))
                .thenReturn(PromptTemplateKeys.require(PromptTemplateKeys.CHAT_RAG_SYSTEM));
        when(promptTemplateService.active(PromptTemplateKeys.CHAT_RAG_SYSTEM)).thenReturn(active);
        when(promptTemplateService.versions(PromptTemplateKeys.CHAT_RAG_SYSTEM)).thenReturn(List.of(active));
        when(promptTemplateService.defaultContent(PromptTemplateKeys.CHAT_RAG_SYSTEM)).thenReturn("DEFAULT");

        Result<PromptTemplateDetailResponse> result =
                controller.detail(PromptTemplateKeys.CHAT_RAG_SYSTEM, response);

        assertThat(result.getData().getContent()).isEqualTo("SYS");
        assertThat(result.getData().getDefaultContent()).isEqualTo("DEFAULT");
        assertThat(result.getData().getActiveVersion()).isEqualTo(3);
        assertThat(result.getData().getVersions()).hasSize(1);
        verify(response).setHeader("Cache-Control", "no-store");
    }

    @Test
    @DisplayName("发布后写审计，detail 不包含 Prompt 正文")
    void publishAuditsWithoutContent() {
        PromptPublishRequest request = new PromptPublishRequest();
        request.setContent("custom {{question}}");
        request.setNote("note");
        PromptTemplate saved = template(PromptTemplateKeys.CHAT_QUERY_REWRITE, 4, request.getContent());
        saved.setChecksum("a".repeat(64));
        when(promptTemplateService.publish(eq(PromptTemplateKeys.CHAT_QUERY_REWRITE), anyString(), any()))
                .thenReturn(saved);

        Result<PromptTemplateVersionResponse> result =
                controller.publish(PromptTemplateKeys.CHAT_QUERY_REWRITE, request);

        assertThat(result.getData().getVersion()).isEqualTo(4);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> detail = ArgumentCaptor.forClass(Map.class);
        verify(auditService).record(eq("prompt_template.publish"), eq("prompt_template"),
                eq(PromptTemplateKeys.CHAT_QUERY_REWRITE), eq("SUCCESS"), detail.capture());
        assertThat(detail.getValue()).containsKeys("version", "checksum");
        assertThat(detail.getValue()).doesNotContainValue(request.getContent());
    }

    @Test
    @DisplayName("预览透传渲染结果与缺失变量")
    void previewReturnsRenderedContent() {
        PromptPreviewRequest request = new PromptPreviewRequest();
        request.setContent("Q={{question}}");
        request.setVariables(Map.of());
        when(promptTemplateService.preview(PromptTemplateKeys.CHAT_QUERY_REWRITE,
                request.getContent(), request.getVariables()))
                .thenReturn(new PromptTemplateService.PreviewResult("Q=", java.util.Set.of("question")));

        Result<PromptPreviewResponse> result =
                controller.preview(PromptTemplateKeys.CHAT_QUERY_REWRITE, request);

        assertThat(result.getData().getRendered()).isEqualTo("Q=");
        assertThat(result.getData().getMissingVariables()).containsExactly("question");
    }

    @Test
    @DisplayName("重置写审计")
    void resetAudits() {
        controller.reset(PromptTemplateKeys.CHAT_RAG_SYSTEM);

        verify(promptTemplateService).reset(PromptTemplateKeys.CHAT_RAG_SYSTEM);
        verify(auditService).record("prompt_template.reset", "prompt_template",
                PromptTemplateKeys.CHAT_RAG_SYSTEM, "SUCCESS", Map.of());
    }

    private PromptTemplate template(String key, int version, String content) {
        PromptTemplate template = new PromptTemplate();
        template.setTemplateKey(key);
        template.setVersion(version);
        template.setContent(content);
        template.setStatus("ACTIVE");
        template.setChecksum("c".repeat(64));
        template.setCreatedAt(LocalDateTime.now());
        template.setUpdatedAt(LocalDateTime.now());
        template.setActivatedAt(LocalDateTime.now());
        return template;
    }
}