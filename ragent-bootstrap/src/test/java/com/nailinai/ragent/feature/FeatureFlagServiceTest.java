package com.nailinai.ragent.feature;

import com.nailinai.ragent.chat.service.McpProcessManager;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.user.context.UserIdHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FeatureFlagServiceTest {

    private static final Long ADMIN_USER_ID = 42L;

    @Mock
    private FeatureFlagMapper mapper;
    @Mock
    private McpProcessManager mcpProcessManager;

    @AfterEach
    void clearUserContext() {
        UserIdHolder.clear();
    }

    @Test
    @DisplayName("未保存功能配置时默认关闭高级功能")
    void missingConfiguration_shouldDefaultToDisabled() {
        when(mapper.select()).thenReturn(null);
        FeatureFlagService service = new FeatureFlagService(mapper, mcpProcessManager, true);

        service.load();

        assertThat(service.get()).isEqualTo(new FeatureFlagsResponse(false, false, false, true));
        verifyNoInteractions(mcpProcessManager);
    }

    @Test
    @DisplayName("启动时加载已保存的功能配置")
    void load_shouldRestorePersistedFlags() {
        when(mapper.select()).thenReturn(new FeatureFlagState(true, true, true));
        FeatureFlagService service = new FeatureFlagService(mapper, mcpProcessManager, true);

        service.load();

        assertThat(service.get()).isEqualTo(new FeatureFlagsResponse(true, true, true, true));
    }

    @Test
    @DisplayName("Agent 关闭时隐藏已保存为开启状态的 Skill 和 MCP")
    void disabledAgent_shouldHideDependentFeatures() {
        when(mapper.select()).thenReturn(new FeatureFlagState(false, true, true));
        FeatureFlagService service = new FeatureFlagService(mapper, mcpProcessManager, true);

        service.load();

        assertThat(service.get()).isEqualTo(new FeatureFlagsResponse(false, false, false, true));
    }

    @Test
    @DisplayName("部署未启用 MCP 时拒绝开启并保留原配置")
    void unconfiguredMcp_shouldBeHiddenAndRejectEnable() {
        UserIdHolder.set(ADMIN_USER_ID);
        when(mapper.select()).thenReturn(new FeatureFlagState(true, true, true));
        FeatureFlagService service = new FeatureFlagService(mapper, mcpProcessManager, false);
        service.load();

        assertThat(service.get()).isEqualTo(new FeatureFlagsResponse(true, true, false, false));
        assertThatThrownBy(() -> service.update(new UpdateFeatureFlagsRequest(true, true, true)))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.BAD_REQUEST));
        verify(mapper, never()).update(anyBoolean(), anyBoolean(), anyBoolean(), any());
        verifyNoInteractions(mcpProcessManager);
    }

    @Test
    @DisplayName("关闭 Agent 同时持久化关闭子功能并停止本地 MCP 进程")
    void disableAgent_shouldPersistDisabledDependenciesAndStopMcp() {
        UserIdHolder.set(ADMIN_USER_ID);
        when(mapper.select()).thenReturn(new FeatureFlagState(true, true, true));
        FeatureFlagService service = new FeatureFlagService(mapper, mcpProcessManager, true);
        service.load();

        FeatureFlagsResponse saved = service.update(new UpdateFeatureFlagsRequest(false, true, true));

        assertThat(saved).isEqualTo(new FeatureFlagsResponse(false, false, false, true));
        assertThat(service.get()).isEqualTo(saved);
        verify(mapper).update(false, false, false, ADMIN_USER_ID);
        verify(mcpProcessManager).stopAll();
    }

    @Test
    @DisplayName("部署已配置时允许开启全部功能并记录操作人")
    void configuredMcp_shouldAllowEnable() {
        UserIdHolder.set(ADMIN_USER_ID);
        FeatureFlagService service = new FeatureFlagService(mapper, mcpProcessManager, true);

        FeatureFlagsResponse saved = service.update(new UpdateFeatureFlagsRequest(true, true, true));

        assertThat(saved).isEqualTo(new FeatureFlagsResponse(true, true, true, true));
        verify(mapper).update(true, true, true, ADMIN_USER_ID);
        verifyNoInteractions(mcpProcessManager);
    }

    @Test
    @DisplayName("本地 MCP 停止失败时功能配置仍保持关闭")
    void failedMcpShutdown_shouldKeepFeaturesDisabled() {
        UserIdHolder.set(ADMIN_USER_ID);
        doThrow(new IllegalStateException("process shutdown failed")).when(mcpProcessManager).stopAll();
        FeatureFlagService service = new FeatureFlagService(mapper, mcpProcessManager, true);

        FeatureFlagsResponse saved = service.update(new UpdateFeatureFlagsRequest(false, false, false));

        assertThat(saved).isEqualTo(new FeatureFlagsResponse(false, false, false, true));
        assertThat(service.get()).isEqualTo(saved);
        verify(mapper).update(false, false, false, ADMIN_USER_ID);
        verify(mcpProcessManager).stopAll();
    }
}
