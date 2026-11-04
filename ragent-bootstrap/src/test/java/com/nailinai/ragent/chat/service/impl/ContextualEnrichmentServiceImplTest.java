package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.infra.chat.ChatClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ContextualEnrichmentServiceImplTest {

    @Test
    @DisplayName("默认关闭：不调用 LLM，返回空串")
    void disabled_shouldNotCallLlm() {
        ChatClient chatClient = mock(ChatClient.class);
        ContextualEnrichmentServiceImpl service =
                new ContextualEnrichmentServiceImpl(chatClient, false, 100000, 600, 100);

        assertThat(service.buildContext("doc.md", "全文", "切片")).isEmpty();
        verify(chatClient, never()).chat(anyString());
    }

    @Test
    @DisplayName("开启：返回归一化上下文，并按文档+切片缓存")
    void enabled_shouldReturnContextAndCache() {
        ChatClient chatClient = mock(ChatClient.class);
        when(chatClient.chat(anyString())).thenReturn("  该切片位于第 2 章，讲部署参数。\n第二行  ");
        ContextualEnrichmentServiceImpl service =
                new ContextualEnrichmentServiceImpl(chatClient, true, 100000, 600, 100);

        String first = service.buildContext("doc.md", "全文", "切片内容");
        String second = service.buildContext("doc.md", "全文", "切片内容");

        assertThat(first).isEqualTo("该切片位于第 2 章，讲部署参数。 第二行");
        assertThat(second).isEqualTo(first);
        verify(chatClient, times(1)).chat(anyString());
    }

    @Test
    @DisplayName("LLM 失败：返回空串，不抛出")
    void failure_shouldReturnEmpty() {
        ChatClient chatClient = mock(ChatClient.class);
        when(chatClient.chat(anyString())).thenThrow(new RuntimeException("provider down"));
        ContextualEnrichmentServiceImpl service =
                new ContextualEnrichmentServiceImpl(chatClient, true, 100000, 600, 100);

        assertThat(service.buildContext("doc.md", "全文", "切片内容")).isEmpty();
    }

    @Test
    @DisplayName("空切片：直接返回空串，不调用 LLM")
    void blankChunk_shouldNotCallLlm() {
        ChatClient chatClient = mock(ChatClient.class);
        ContextualEnrichmentServiceImpl service =
                new ContextualEnrichmentServiceImpl(chatClient, true, 100000, 600, 100);

        assertThat(service.buildContext("doc.md", "全文", "  ")).isEmpty();
        verify(chatClient, never()).chat(anyString());
    }

    @Test
    @DisplayName("文档超长：只发送截断后的文档")
    void longDocument_shouldBeTruncated() {
        ChatClient chatClient = mock(ChatClient.class);
        when(chatClient.chat(anyString())).thenAnswer(invocation -> {
            String prompt = invocation.getArgument(0);
            assertThat(prompt).doesNotContain("TAIL-MARKER");
            return "上下文";
        });
        ContextualEnrichmentServiceImpl service =
                new ContextualEnrichmentServiceImpl(chatClient, true, 1000, 600, 100);

        service.buildContext("doc.md", "HEAD-" + "x".repeat(5000) + "TAIL-MARKER", "切片");

        verify(chatClient).chat(anyString());
    }
}