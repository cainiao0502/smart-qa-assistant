package com.nailinai.ragent.controller;

import com.nailinai.ragent.audit.AuditService;
import com.nailinai.ragent.chat.retrieve.EffectiveRetrievalConfig;
import com.nailinai.ragent.chat.retrieve.KbRetrievalConfigService;
import com.nailinai.ragent.chat.retrieve.RetrievalGlobalSettings;
import com.nailinai.ragent.dto.request.UpdateKbRetrievalConfigRequest;
import com.nailinai.ragent.dto.response.KbRetrievalConfigResponse;
import com.nailinai.ragent.entity.KbRetrievalConfig;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.framework.common.Result;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KbRetrievalConfigControllerTest {

    @Mock
    private KbRetrievalConfigService retrievalConfigService;
    @Mock
    private AuditService auditService;

    private KbRetrievalConfigController controller;
    private HttpServletResponse response;

    @BeforeEach
    void setUp() {
        controller = new KbRetrievalConfigController(retrievalConfigService, auditService);
        response = mock(HttpServletResponse.class);
    }

    @Test
    @DisplayName("GET 返回 overrides/effective/global，并禁缓存")
    void getReturnsConfigLayers() {
        KbRetrievalConfig overrides = new KbRetrievalConfig();
        overrides.setKbId(1L);
        overrides.setTopK(8);
        EffectiveRetrievalConfig effective = config();
        RetrievalGlobalSettings global = global();
        when(retrievalConfigService.overrides(1L)).thenReturn(overrides);
        when(retrievalConfigService.effective(1L)).thenReturn(effective);
        when(retrievalConfigService.globalSettings()).thenReturn(global);

        Result<KbRetrievalConfigResponse> result = controller.get(1L, response);

        assertThat(result.getData().getKbId()).isEqualTo(1L);
        assertThat(result.getData().getOverrides().getTopK()).isEqualTo(8);
        assertThat(result.getData().getEffective()).isSameAs(effective);
        assertThat(result.getData().getGlobal()).isSameAs(global);
        verify(response).setHeader("Cache-Control", "no-store");
    }

    @Test
    @DisplayName("PUT 写库并记录审计")
    void updateWritesAudit() {
        UpdateKbRetrievalConfigRequest request = new UpdateKbRetrievalConfigRequest();
        request.setTopK(6);
        when(retrievalConfigService.update(eq(1L), same(request))).thenReturn(new KbRetrievalConfig());
        when(retrievalConfigService.overrides(1L)).thenReturn(null);
        when(retrievalConfigService.effective(1L)).thenReturn(config());
        when(retrievalConfigService.globalSettings()).thenReturn(global());

        Result<KbRetrievalConfigResponse> result = controller.update(1L, request);

        assertThat(result.getData().getKbId()).isEqualTo(1L);
        verify(auditService).record("kb_retrieval_config.update", "kb_retrieval_config",
                "1", "SUCCESS", Map.of("kbId", 1L));
    }

    @Test
    @DisplayName("DELETE 删除覆盖并记录审计")
    void resetWritesAudit() {
        controller.reset(1L);

        verify(retrievalConfigService).reset(1L);
        verify(auditService).record("kb_retrieval_config.reset", "kb_retrieval_config",
                "1", "SUCCESS", Map.of("kbId", 1L));
    }

    @Test
    @DisplayName("KB 不存在时透传 404 语义")
    void missingKbIsNotFound() {
        doThrow(new BusinessException(ErrorCode.NOT_FOUND, "knowledge base not found"))
                .when(retrievalConfigService).requireKb(99L);

        assertThatThrownBy(() -> controller.get(99L, response))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("knowledge base not found");
    }

    private EffectiveRetrievalConfig config() {
        return new EffectiveRetrievalConfig(
                4, 0.4, false, true, true, 0.0, 0, true, 3, false, 0.0, true, 1);
    }

    private RetrievalGlobalSettings global() {
        return new RetrievalGlobalSettings(
                4, 0.6, false, true, true, 0.0, 0, true, 3, false, 0.0, true, 1);
    }
}