package com.nailinai.ragent.audit;

import com.nailinai.ragent.entity.AuditLog;
import com.nailinai.ragent.infra.observability.GenAiTelemetry;
import com.nailinai.ragent.mapper.AuditLogMapper;
import com.nailinai.ragent.user.context.UserIdHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditServiceTest {

    @AfterEach
    void tearDown() {
        UserIdHolder.clear();
    }

    @Test
    @DisplayName("记录审计：actor、action、参数 hash、detail 落库")
    void record_shouldPersistSanitizedEntry() {
        AuditLogMapper mapper = mock(AuditLogMapper.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<GenAiTelemetry> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);
        UserIdHolder.set(7L);
        AuditService service = new AuditService(mapper, provider);

        service.record("tool.call", "tool", "kb_lookup", "SUCCESS", Map.of("taskKey", "t1"));

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(mapper).insert(captor.capture());
        AuditLog entry = captor.getValue();
        assertThat(entry.getActorUserId()).isEqualTo(7L);
        assertThat(entry.getAction()).isEqualTo("tool.call");
        assertThat(entry.getResourceId()).isEqualTo("kb_lookup");
        assertThat(entry.getArgsHash()).hasSize(64);
        assertThat(entry.getDetailJson()).contains("t1");
    }

    @Test
    @DisplayName("审计写失败：吞掉异常，不影响主链路")
    void recordFailure_shouldNotThrow() {
        AuditLogMapper mapper = mock(AuditLogMapper.class);
        when(mapper.insert(any(AuditLog.class))).thenThrow(new RuntimeException("db down"));
        @SuppressWarnings("unchecked")
        ObjectProvider<GenAiTelemetry> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);
        AuditService service = new AuditService(mapper, provider);

        service.record("tool.call", "tool", "x", "FAILED", Map.of());
    }
}