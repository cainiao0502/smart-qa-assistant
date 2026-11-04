package com.nailinai.ragent.observability;

import com.nailinai.ragent.mapper.DocumentTaskMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DocumentTaskMetricsTest {

    @Test
    @DisplayName("定时刷新把可领取任务数写入 gauge")
    void refreshUpdatesQueueDepth() {
        DocumentTaskMapper mapper = mock(DocumentTaskMapper.class);
        when(mapper.countClaimable(3)).thenReturn(7);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        DocumentTaskMetrics metrics = new DocumentTaskMetrics(mapper, registry, 3);

        metrics.refresh();

        assertThat(registry.get("ragent.document.queue.depth").gauge().value()).isEqualTo(7.0);
    }

    @Test
    @DisplayName("查询失败保留上次值，不抛异常")
    void failedRefreshKeepsLastValue() {
        DocumentTaskMapper mapper = mock(DocumentTaskMapper.class);
        when(mapper.countClaimable(3))
                .thenReturn(2)
                .thenThrow(new RuntimeException("db down"));
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        DocumentTaskMetrics metrics = new DocumentTaskMetrics(mapper, registry, 3);

        metrics.refresh();
        metrics.refresh();

        assertThat(registry.get("ragent.document.queue.depth").gauge().value()).isEqualTo(2.0);
    }
}