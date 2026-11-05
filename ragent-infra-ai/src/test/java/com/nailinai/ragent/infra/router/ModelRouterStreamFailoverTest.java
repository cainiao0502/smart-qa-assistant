package com.nailinai.ragent.infra.router;

import com.nailinai.ragent.infra.chat.ChatClient;
import com.nailinai.ragent.infra.chat.LlmRequest;
import com.nailinai.ragent.infra.chat.StreamCallback;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ModelRouterStreamFailoverTest {

    private ChatClient first;
    private ChatClient second;
    private ChatClient third;
    private ModelRouter router;
    private StreamCallback consumer;

    @BeforeEach
    void setUp() {
        first = mock(ChatClient.class);
        second = mock(ChatClient.class);
        third = mock(ChatClient.class);
        when(first.name()).thenReturn("provider-a");
        when(second.name()).thenReturn("provider-b");
        when(third.name()).thenReturn("provider-c");
        router = new ModelRouter(List.of(first, second, third), new ModelHealthStore());
        consumer = mock(StreamCallback.class);
    }

    @Test
    @DisplayName("前一个候选失败后，成功的候选不会被历史错误再次推进到下一个候选")
    void firstErrorWithoutContent_shouldFailOverAndCompleteOnce() {
        failWithoutContent(first, "provider-a down");
        complete(second);

        router.streamChat(LlmRequest.of("hi"), consumer);

        verify(consumer).onComplete();
        verify(consumer, never()).onError(any());
        verify(third, never()).streamChat(any(LlmRequest.class), any(StreamCallback.class));
    }

    @Test
    @DisplayName("所有候选都失败时只向上游交付一次错误（最后一条）")
    void allCandidatesError_shouldForwardSingleLastError() {
        failWithoutContent(first, "provider-a down");
        failWithoutContent(second, "provider-b down");
        failWithoutContent(third, "provider-c down");

        router.streamChat(LlmRequest.of("hi"), consumer);

        verify(consumer, times(1)).onError(any());
        verify(consumer, never()).onComplete();
    }

    @Test
    @DisplayName("已输出部分内容的候选失败时不切换候选，避免拼接重复回答")
    void contentThenError_shouldFailFastWithoutFailover() {
        doAnswer(invocation -> {
            StreamCallback callback = invocation.getArgument(1);
            callback.onContent("partial");
            callback.onError(new IllegalStateException("stream broke"));
            return null;
        }).when(first).streamChat(any(LlmRequest.class), any(StreamCallback.class));

        router.streamChat(LlmRequest.of("hi"), consumer);

        verify(consumer).onContent("partial");
        verify(consumer, times(1)).onError(any());
        verify(consumer, never()).onComplete();
        verify(second, never()).streamChat(any(LlmRequest.class), any(StreamCallback.class));
    }

    private void failWithoutContent(ChatClient client, String message) {
        doAnswer(invocation -> {
            StreamCallback callback = invocation.getArgument(1);
            callback.onError(new IllegalStateException(message));
            return null;
        }).when(client).streamChat(any(LlmRequest.class), any(StreamCallback.class));
    }

    private void complete(ChatClient client) {
        doAnswer(invocation -> {
            StreamCallback callback = invocation.getArgument(1);
            callback.onContent("answer");
            callback.onComplete();
            return null;
        }).when(client).streamChat(any(LlmRequest.class), any(StreamCallback.class));
    }
}
