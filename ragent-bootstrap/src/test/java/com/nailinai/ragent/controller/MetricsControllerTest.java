package com.nailinai.ragent.controller;

import com.nailinai.ragent.chat.service.FeedbackService;
import com.nailinai.ragent.framework.common.Result;
import com.nailinai.ragent.metrics.MetricsService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MetricsControllerTest {

    @Mock
    private MetricsService metricsService;

    @Mock
    private FeedbackService feedbackService;

    @InjectMocks
    private MetricsController controller;

    @Test
    void negativeFeedback_shouldDelegateToFeedbackService() {
        LocalDateTime since = LocalDateTime.of(2026, 11, 1, 0, 0);
        List<Map<String, Object>> candidates = List.of(
                Map.of("runId", "run_1", "question", "什么是 RAG?", "rating", -1)
        );
        when(feedbackService.exportNegativeCandidates(since, 100)).thenReturn(candidates);

        Result<List<Map<String, Object>>> result = controller.negativeFeedback(since, 100);

        assertThat(result.getCode()).isEqualTo("SUCCESS");
        assertThat(result.getData()).hasSize(1);
        assertThat(result.getData().get(0).get("runId")).isEqualTo("run_1");
        verify(feedbackService).exportNegativeCandidates(since, 100);
    }
}
