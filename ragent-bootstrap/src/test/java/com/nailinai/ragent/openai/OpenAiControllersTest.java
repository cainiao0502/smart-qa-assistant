package com.nailinai.ragent.openai;

import com.nailinai.ragent.chat.service.ChatService;
import com.nailinai.ragent.controller.OpenAiChatController;
import com.nailinai.ragent.controller.OpenAiModelsController;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.ChatResponse;
import com.nailinai.ragent.entity.KnowledgeBase;
import com.nailinai.ragent.kb.KnowledgeBaseAccessService;
import com.nailinai.ragent.openai.dto.OpenAiChatRequest;
import com.nailinai.ragent.user.context.UserIdHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OpenAiControllersTest {

    @AfterEach
    void clearHolder() {
        UserIdHolder.clear();
    }

    @Test
    @DisplayName("非流式 controller：返回 chat.completion 与 session 头")
    @SuppressWarnings("unchecked")
    void nonStream_shouldReturnCompletion() {
        ChatService chatService = mock(ChatService.class);
        OpenAiRequestMapper mapper = mock(OpenAiRequestMapper.class);
        when(mapper.map(any(), eq(7L))).thenReturn(mapped());
        when(chatService.chat(any())).thenReturn(ChatResponse.builder().answer("hi").build());
        OpenAiChatController controller = new OpenAiChatController(chatService, mapper);

        UserIdHolder.set(7L);
        OpenAiChatRequest request = new OpenAiChatRequest();
        request.setModel("kb:12");
        request.setMessages(List.of());
        ResponseEntity<?> response = controller.completions(request);

        Map<String, Object> body = (Map<String, Object>) response.getBody();
        assertThat(body).containsEntry("object", "chat.completion");
        assertThat(response.getHeaders().getFirst("X-Ragent-Session-Id")).isEqualTo("openai-7-test");
    }

    @Test
    @DisplayName("models controller：列出 ragent 与可读 kb:<id>")
    @SuppressWarnings("unchecked")
    void models_shouldListReadableKbs() {
        KnowledgeBaseAccessService accessService = mock(KnowledgeBaseAccessService.class);
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId(12L);
        kb.setName("demo");
        when(accessService.listAccessible(7L)).thenReturn(List.of(kb));
        OpenAiModelsController controller = new OpenAiModelsController(accessService);

        UserIdHolder.set(7L);
        Map<String, Object> body = controller.models();

        List<Map<String, Object>> data = (List<Map<String, Object>>) body.get("data");
        assertThat(data).extracting(item -> item.get("id")).containsExactly("ragent", "kb:12");
    }

    private static OpenAiRequestMapper.MappedRequest mapped() {
        ChatRequest request = new ChatRequest();
        request.setSessionId("openai-7-test");
        return new OpenAiRequestMapper.MappedRequest(request, "kb:12", "kb:12", "openai-7-test", false);
    }
}