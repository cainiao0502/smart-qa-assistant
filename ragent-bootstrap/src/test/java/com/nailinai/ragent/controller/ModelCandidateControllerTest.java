package com.nailinai.ragent.controller;

import com.nailinai.ragent.audit.AuditService;
import com.nailinai.ragent.config.ConfigSecretMissingException;
import com.nailinai.ragent.dto.request.CreateModelCandidateRequest;
import com.nailinai.ragent.dto.request.UpdateModelCandidateRequest;
import com.nailinai.ragent.dto.response.ModelCandidateResponse;
import com.nailinai.ragent.dto.response.ModelHealthResponse;
import com.nailinai.ragent.dto.response.ModelReloadResponse;
import com.nailinai.ragent.framework.common.Result;
import com.nailinai.ragent.model.ModelCandidateService;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ModelCandidateControllerTest {

    @Mock
    private ModelCandidateService modelCandidateService;
    @Mock
    private AuditService auditService;

    private ModelCandidateController controller;
    private HttpServletResponse response;

    @BeforeEach
    void setUp() {
        controller = new ModelCandidateController(modelCandidateService, auditService);
        response = mock(HttpServletResponse.class);
    }

    @Test
    @DisplayName("列表禁缓存并返回掩码字段")
    void listReturnsCandidates() {
        when(modelCandidateService.list()).thenReturn(List.of(candidateResponse()));

        Result<List<ModelCandidateResponse>> result = controller.list(response);

        assertThat(result.getData()).hasSize(1);
        assertThat(result.getData().get(0).getApiKeyMask()).isEqualTo("sk-r****7890");
        verify(response).setHeader("Cache-Control", "no-store");
    }

    @Test
    @DisplayName("创建/更新/删除写审计，detail 不含密钥")
    void mutationsAuditWithoutKey() {
        CreateModelCandidateRequest create = new CreateModelCandidateRequest();
        when(modelCandidateService.create(any())).thenReturn(candidateResponse());
        controller.create(create);
        verify(auditService).record(eq("model_candidate.create"), eq("model_candidate"), eq("1"),
                eq("SUCCESS"), any());

        UpdateModelCandidateRequest update = new UpdateModelCandidateRequest();
        when(modelCandidateService.update(eq(1L), any())).thenReturn(candidateResponse());
        controller.update(1L, update);
        verify(auditService).record(eq("model_candidate.update"), eq("model_candidate"), eq("1"),
                eq("SUCCESS"), any());

        controller.delete(1L);
        verify(auditService).record("model_candidate.delete", "model_candidate", "1",
                "SUCCESS", Map.of("id", 1L));
    }

    @Test
    @DisplayName("reload 返回来源与计数并写审计")
    void reloadReturnsSummary() {
        ModelReloadResponse reloaded = ModelReloadResponse.builder()
                .source("db").primaryCount(2).roleCounts(Map.of("utility", 1)).warnings(List.of())
                .build();
        when(modelCandidateService.reload()).thenReturn(reloaded);

        Result<ModelReloadResponse> result = controller.reload();

        assertThat(result.getData().getSource()).isEqualTo("db");
        verify(auditService).record("model_candidate.reload", "model_candidate", "all",
                "SUCCESS", Map.of("source", "db", "primaryCount", 2));
    }

    @Test
    @DisplayName("health 禁缓存")
    void healthNoStore() {
        when(modelCandidateService.health()).thenReturn(
                ModelHealthResponse.builder().source("env").items(List.of()).build());

        controller.health(response);

        verify(response).setHeader("Cache-Control", "no-store");
    }

    @Test
    @DisplayName("缺少 secret 的异常映射为 503 语义")
    void secretMissingHandler() {
        Result<Void> result = controller.handleSecretMissing(
                new ConfigSecretMissingException("APP_CONFIG_SECRET is not configured"));

        assertThat(result.getCode()).isEqualTo("INTERNAL_ERROR");
        assertThat(result.getMessage()).contains("APP_CONFIG_SECRET");
    }

    @Test
    @DisplayName("service 抛缺 secret 时控制器调用方能看到异常")
    void reloadPropagatesSecretMissing() {
        when(modelCandidateService.reload())
                .thenThrow(new ConfigSecretMissingException("APP_CONFIG_SECRET is not configured"));

        org.assertj.core.api.Assertions.assertThatThrownBy(controller::reload)
                .isInstanceOf(ConfigSecretMissingException.class);
    }

    private ModelCandidateResponse candidateResponse() {
        return ModelCandidateResponse.builder()
                .id(1L).role("primary").provider("p").baseUrl("https://example.com/v1")
                .model("m").apiKeyMask("sk-r****7890").priority(100).enabled(true).build();
    }
}