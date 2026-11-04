package com.nailinai.ragent.openai;

import com.nailinai.ragent.entity.KnowledgeBase;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.kb.KnowledgeBaseAccessService;
import com.nailinai.ragent.openai.dto.OpenAiChatRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OpenAiRequestMapperTest {

    private final KnowledgeBaseAccessService accessService = mock(KnowledgeBaseAccessService.class);

    @Test
    @DisplayName("messages：取最后一条 user，支持文本 part 数组")
    void shouldTakeLastUserMessageAndTextParts() {
        OpenAiRequestMapper mapper = new OpenAiRequestMapper(accessService, "12");
        OpenAiChatRequest request = request("kb:12");
        request.setMessages(List.of(
                message("user", "旧问题"),
                message("assistant", "旧回答"),
                message("user", List.of(
                        Map.of("type", "text", "text", "第一段"),
                        Map.of("type", "image_url", "image_url", Map.of("url", "x")),
                        Map.of("type", "text", "text", "第二段")))
        ));

        OpenAiRequestMapper.MappedRequest mapped = mapper.map(request, 7L);

        assertThat(mapped.chatRequest().getQuestion()).isEqualTo("第一段\n第二段");
        assertThat(mapped.chatRequest().getKbId()).isEqualTo(12L);
        assertThat(mapped.resolvedModel()).isEqualTo("kb:12");
        assertThat(mapped.sessionId()).startsWith("openai-7-");
        assertThat(mapped.sessionId()).isEqualTo(mapped.chatRequest().getSessionId());
    }

    @Test
    @DisplayName("KB 优先级：ragent.kb_id > kb:<id> > 默认配置")
    void kbPrecedence_shouldFollowExtensionThenModelThenDefault() {
        OpenAiRequestMapper mapper = new OpenAiRequestMapper(accessService, "12");

        OpenAiChatRequest withExtension = request("kb:9");
        withExtension.setRagent(options(5L));
        assertThat(mapper.map(withExtension, 7L).chatRequest().getKbId()).isEqualTo(5L);

        OpenAiChatRequest withModel = request("kb:9");
        assertThat(mapper.map(withModel, 7L).chatRequest().getKbId()).isEqualTo(9L);

        OpenAiChatRequest unknownModel = request("gpt-4o-mini");
        assertThat(mapper.map(unknownModel, 7L).chatRequest().getKbId()).isEqualTo(12L);
    }

    @Test
    @DisplayName("无默认 KB 时回落第一个可读 KB；无任何 KB 返回 400")
    void fallbackToFirstAccessibleKb() {
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId(33L);
        when(accessService.listAccessible(7L)).thenReturn(List.of(kb));
        OpenAiRequestMapper mapper = new OpenAiRequestMapper(accessService, "");

        assertThat(mapper.map(request("ragent"), 7L).chatRequest().getKbId()).isEqualTo(33L);
        verify(accessService).listAccessible(7L);

        when(accessService.listAccessible(8L)).thenReturn(List.of());
        assertThatThrownBy(() -> mapper.map(request("ragent"), 8L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("no readable knowledge base");
    }

    @Test
    @DisplayName("session_id 透传；stream_options.include_usage 解析")
    void shouldPassSessionAndUsageFlag() {
        OpenAiRequestMapper mapper = new OpenAiRequestMapper(accessService, "12");
        OpenAiChatRequest request = request("ragent");
        request.setRagent(options(null));
        request.getRagent().setSessionId(" openai-7-existing ");
        OpenAiChatRequest.StreamOptions streamOptions = new OpenAiChatRequest.StreamOptions();
        streamOptions.setIncludeUsage(true);
        request.setStreamOptions(streamOptions);

        OpenAiRequestMapper.MappedRequest mapped = mapper.map(request, 7L);

        assertThat(mapped.sessionId()).isEqualTo("openai-7-existing");
        assertThat(mapped.includeUsage()).isTrue();
    }

    @Test
    @DisplayName("缺少 user 消息 / 空内容：400")
    void invalidMessages_shouldReturn400() {
        OpenAiRequestMapper mapper = new OpenAiRequestMapper(accessService, "12");
        OpenAiChatRequest noUser = request("ragent");
        noUser.setMessages(List.of(message("assistant", "hi")));
        assertThatThrownBy(() -> mapper.map(noUser, 7L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("last user message");

        OpenAiChatRequest empty = request("ragent");
        empty.setMessages(List.of(message("user", "  ")));
        assertThatThrownBy(() -> mapper.map(empty, 7L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("last user message");
    }

    private static OpenAiChatRequest request(String model) {
        OpenAiChatRequest request = new OpenAiChatRequest();
        request.setModel(model);
        request.setMessages(List.of(message("user", "问题")));
        return request;
    }

    private static OpenAiChatRequest.Message message(String role, Object content) {
        OpenAiChatRequest.Message message = new OpenAiChatRequest.Message();
        message.setRole(role);
        message.setContent(content);
        return message;
    }

    private static OpenAiChatRequest.RagentOptions options(Long kbId) {
        OpenAiChatRequest.RagentOptions options = new OpenAiChatRequest.RagentOptions();
        options.setKbId(kbId);
        return options;
    }
}