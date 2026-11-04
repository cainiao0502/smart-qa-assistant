package com.nailinai.ragent.openai;

import com.nailinai.ragent.agent.dto.RunUsage;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.ChatResponse;
import com.nailinai.ragent.dto.response.ReferenceChunkResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OpenAiResponseMapperTest {

    @Test
    @DisplayName("非流式：标准 chat.completion 形状 + usage + x_ragent")
    @SuppressWarnings("unchecked")
    void completion_shouldMapStandardFields() {
        ChatResponse response = ChatResponse.builder()
                .runId("run-1")
                .traceId("trace-1")
                .answer("答案")
                .usage(new RunUsage(2, 120, 30, 10, 5, 800, BigDecimal.ZERO))
                .references(List.of(ReferenceChunkResponse.builder()
                        .docId(1L).documentName("a.md").chunkIndex(0).build()))
                .build();
        OpenAiRequestMapper.MappedRequest mapped = mapped();

        Map<String, Object> body = OpenAiResponseMapper.completion("chatcmpl-x", "kb:12", response, mapped);

        assertThat(body).containsEntry("id", "chatcmpl-x")
                .containsEntry("object", "chat.completion")
                .containsEntry("model", "kb:12");
        Map<String, Object> choice = ((List<Map<String, Object>>) body.get("choices")).get(0);
        assertThat(choice).containsEntry("finish_reason", "stop");
        Map<String, Object> message = (Map<String, Object>) choice.get("message");
        assertThat(message).containsEntry("role", "assistant").containsEntry("content", "答案");
        Map<String, Object> usage = (Map<String, Object>) body.get("usage");
        assertThat(usage).containsEntry("prompt_tokens", 120)
                .containsEntry("completion_tokens", 30)
                .containsEntry("total_tokens", 150);
        Map<String, Object> meta = (Map<String, Object>) body.get("x_ragent");
        assertThat(meta).containsEntry("session_id", "openai-7-test")
                .containsEntry("resolved_model", "kb:12")
                .containsEntry("run_id", "run-1")
                .containsEntry("trace_id", "trace-1");
        assertThat((List<?>) meta.get("references")).hasSize(1);
    }

    @Test
    @DisplayName("usage 缺失时补 0；clarify 回答作为 content")
    void completion_shouldHandleNullUsageAndClarification() {
        ChatResponse response = ChatResponse.builder()
                .clarification("请补充问题")
                .build();
        OpenAiRequestMapper.MappedRequest mapped = mapped();

        Map<String, Object> body = OpenAiResponseMapper.completion("id", "ragent", response, mapped);

        @SuppressWarnings("unchecked")
        Map<String, Object> usage = (Map<String, Object>) body.get("usage");
        assertThat(usage).containsEntry("total_tokens", 0);
        @SuppressWarnings("unchecked")
        Map<String, Object> choice = ((List<Map<String, Object>>) body.get("choices")).get(0);
        @SuppressWarnings("unchecked")
        Map<String, Object> message = (Map<String, Object>) choice.get("message");
        assertThat(message).containsEntry("content", "请补充问题");
    }

    private static OpenAiRequestMapper.MappedRequest mapped() {
        ChatRequest request = new ChatRequest();
        request.setSessionId("openai-7-test");
        return new OpenAiRequestMapper.MappedRequest(request, "kb:12", "kb:12", "openai-7-test", true);
    }
}