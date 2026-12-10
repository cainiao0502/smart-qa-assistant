package com.nailinai.ragent.infra.router;

import com.nailinai.ragent.infra.chat.ChatClient;
import com.nailinai.ragent.infra.chat.ChatResponse;
import com.nailinai.ragent.infra.chat.LlmRequest;
import com.nailinai.ragent.infra.chat.LlmRequestTooLongException;
import com.nailinai.ragent.infra.chat.StreamCallback;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ModelRouterLengthErrorTest {

    private ChatClient first;
    private ChatClient second;
    private ModelHealthStore healthStore;
    private ModelRouter router;

    @BeforeEach
    void setUp() {
        first = mock(ChatClient.class);
        second = mock(ChatClient.class);
        when(first.name()).thenReturn("provider-a");
        when(first.model()).thenReturn("model-a");
        when(second.name()).thenReturn("provider-b");
        when(second.model()).thenReturn("model-b");
        healthStore = new ModelHealthStore();
        router = new ModelRouter(List.of(first, second), healthStore);
    }

    @Test
    @DisplayName("chat 超长：不切候选、不计熔断、原样上抛")
    void chat_tooLong_shouldNotFailoverOrTripBreaker() {
        when(first.chat(any(LlmRequest.class)))
                .thenThrow(new LlmRequestTooLongException("provider-a", 400, "context_length_exceeded", null));

        assertThatThrownBy(() -> router.chat(LlmRequest.of("hi")))
                .isInstanceOf(LlmRequestTooLongException.class);

        verify(second, never()).chat(any(LlmRequest.class));
        assertThat(healthStore.getState(ModelHealthStore.chatKey("provider-a", "model-a"))).isEqualTo(ModelHealthStore.CircuitState.CLOSED);
    }

    @Test
    @DisplayName("stream 超长：不切候选、不计熔断、把专用异常交给消费者")
    void stream_tooLong_shouldNotFailoverOrTripBreaker() {
        doAnswer(invocation -> {
            StreamCallback callback = invocation.getArgument(1);
            callback.onError(new LlmRequestTooLongException("provider-a", 400, "context_length_exceeded", null));
            return null;
        }).when(first).streamChat(any(LlmRequest.class), any(StreamCallback.class));

        StreamCallback consumer = mock(StreamCallback.class);
        router.streamChat(LlmRequest.of("hi"), consumer);

        verify(consumer).onError(any(LlmRequestTooLongException.class));
        verify(second, never()).streamChat(any(LlmRequest.class), any(StreamCallback.class));
        assertThat(healthStore.getState(ModelHealthStore.chatKey("provider-a", "model-a"))).isEqualTo(ModelHealthStore.CircuitState.CLOSED);
    }

    @Test
    @DisplayName("普通供应商故障仍然按原逻辑切换候选")
    void chat_genericFailure_shouldStillFailover() {
        when(first.chat(any(LlmRequest.class))).thenThrow(new IllegalStateException("provider down"));
        when(second.chat(any(LlmRequest.class))).thenReturn(new ChatResponse("ok", "provider-b"));

        ChatResponse response = router.chat(LlmRequest.of("hi"));

        assertThat(response.content()).isEqualTo("ok");
        verify(second).chat(any(LlmRequest.class));
        assertThat(healthStore.getState(ModelHealthStore.chatKey("provider-a", "model-a"))).isEqualTo(ModelHealthStore.CircuitState.CLOSED);
    }
}