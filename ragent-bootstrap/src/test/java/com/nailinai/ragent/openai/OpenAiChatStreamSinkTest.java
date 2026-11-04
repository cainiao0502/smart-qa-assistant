package com.nailinai.ragent.openai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.agent.dto.RunUsage;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.ChatResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OpenAiChatStreamSinkTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    @DisplayName("流式：role → content → reasoning → finish → usage → [DONE]")
    void stream_shouldEmitOpenAiChunks() throws Exception {
        CapturingEmitter emitter = new CapturingEmitter();
        OpenAiChatStreamSink sink = new OpenAiChatStreamSink(
                emitter, "chatcmpl-1", "kb:12", mapped(), true);

        sink.send("message", Map.of("delta", "你"));
        sink.send("thinking", Map.of("delta", "想"));
        sink.send("done", ChatResponse.builder()
                .runId("run-1")
                .traceId("trace-1")
                .answer("你好")
                .usage(new RunUsage(1, 10, 2, 0, 0, 100, BigDecimal.ZERO))
                .build());
        sink.complete();

        assertThat(emitter.completed).isTrue();
        assertThat(emitter.events).filteredOn("[DONE]"::equals).hasSize(1);
        List<String> jsonEvents = emitter.events.stream()
                .map(String::valueOf)
                .filter(event -> !"[DONE]".equals(event))
                .toList();
        assertThat(jsonEvents).hasSize(5);

        JsonNode role = MAPPER.readTree(jsonEvents.get(0));
        assertThat(role.at("/choices/0/delta/role").asText()).isEqualTo("assistant");

        JsonNode content = MAPPER.readTree(jsonEvents.get(1));
        assertThat(content.at("/choices/0/delta/content").asText()).isEqualTo("你");

        JsonNode reasoning = MAPPER.readTree(jsonEvents.get(2));
        assertThat(reasoning.at("/choices/0/delta/reasoning_content").asText()).isEqualTo("想");

        JsonNode finish = MAPPER.readTree(jsonEvents.get(3));
        assertThat(finish.at("/choices/0/finish_reason").asText()).isEqualTo("stop");
        assertThat(finish.at("/x_ragent/run_id").asText()).isEqualTo("run-1");
        assertThat(finish.at("/x_ragent/session_id").asText()).isEqualTo("openai-7-test");

        JsonNode usage = MAPPER.readTree(jsonEvents.get(4));
        assertThat(usage.at("/usage/total_tokens").asInt()).isEqualTo(12);
        assertThat(usage.at("/choices")).isEmpty();
    }

    @Test
    @DisplayName("错误路径：只发 error envelope + 一次 [DONE]")
    void error_shouldEmitErrorAndDoneOnce() throws Exception {
        CapturingEmitter emitter = new CapturingEmitter();
        OpenAiChatStreamSink sink = new OpenAiChatStreamSink(
                emitter, "chatcmpl-2", "ragent", mapped(), false);

        sink.send("error", Map.of("message", "boom"));
        sink.send("error", Map.of("message", "boom-again"));
        sink.complete();

        assertThat(emitter.events).filteredOn("[DONE]"::equals).hasSize(1);
        JsonNode error = MAPPER.readTree(String.valueOf(emitter.events.get(0)));
        assertThat(error.at("/error/message").asText()).isEqualTo("boom");
        assertThat(emitter.completed).isTrue();
    }

    @Test
    @DisplayName("只有 done：先补 role + answer，再 finish")
    void doneWithoutMessage_shouldEmitAnswer() throws Exception {
        CapturingEmitter emitter = new CapturingEmitter();
        OpenAiChatStreamSink sink = new OpenAiChatStreamSink(
                emitter, "chatcmpl-3", "ragent", mapped(), false);

        sink.send("done", ChatResponse.builder().answer("直接回答").build());
        sink.complete();

        List<String> jsonEvents = emitter.events.stream()
                .map(String::valueOf)
                .filter(event -> !"[DONE]".equals(event))
                .toList();
        assertThat(jsonEvents).hasSizeGreaterThanOrEqualTo(3);
        JsonNode role = MAPPER.readTree(jsonEvents.get(0));
        assertThat(role.at("/choices/0/delta/role").asText()).isEqualTo("assistant");
        JsonNode content = MAPPER.readTree(jsonEvents.get(1));
        assertThat(content.at("/choices/0/delta/content").asText()).isEqualTo("直接回答");
        JsonNode finish = MAPPER.readTree(jsonEvents.get(2));
        assertThat(finish.at("/choices/0/finish_reason").asText()).isEqualTo("stop");
    }

    private static OpenAiRequestMapper.MappedRequest mapped() {
        ChatRequest request = new ChatRequest();
        request.setSessionId("openai-7-test");
        return new OpenAiRequestMapper.MappedRequest(request, "kb:12", "kb:12", "openai-7-test", true);
    }

    /** 捕获 SseEmitter 写入的数据（不做真实 HTTP 输出）。 */
    private static final class CapturingEmitter extends SseEmitter {
        private final List<Object> events = new ArrayList<>();
        private boolean completed;

        @Override
        public void send(SseEventBuilder builder) {
            for (ResponseBodyEmitter.DataWithMediaType data : builder.build()) {
                // SseEventBuilder 在 data 前会拼 "data:" 并补换行；测试只保留载荷
                String raw = String.valueOf(data.getData());
                String normalized = raw.replaceFirst("^data:", "").strip();
                if (!normalized.isEmpty()) {
                    events.add(normalized);
                }
            }
        }

        @Override
        public void complete() {
            completed = true;
        }
    }
}