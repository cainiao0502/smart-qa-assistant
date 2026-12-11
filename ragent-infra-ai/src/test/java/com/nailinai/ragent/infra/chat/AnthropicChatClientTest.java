package com.nailinai.ragent.infra.chat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Anthropic Messages 协议契约测试：用本地 {@link HttpServer} 观察真实请求形状与 SSE 解析。
 */
class AnthropicChatClientTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private HttpServer server;
    private String baseUrl;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newFixedThreadPool(2));
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("非流式：x-api-key / anthropic-version / system 顶层 / 工具与工具结果映射")
    void chat_shouldTranslateOpenAiStyleMessagesAndTools() throws Exception {
        AtomicReference<JsonNode> captured = new AtomicReference<>();
        AtomicReference<String> apiKeyHeader = new AtomicReference<>();
        AtomicReference<String> versionHeader = new AtomicReference<>();
        server.createContext("/v1/messages", exchange -> {
            apiKeyHeader.set(exchange.getRequestHeaders().getFirst("x-api-key"));
            versionHeader.set(exchange.getRequestHeaders().getFirst("anthropic-version"));
            captured.set(MAPPER.readTree(readBody(exchange)));
            writeJson(exchange, 200, """
                    {"type":"message","role":"assistant",
                     "content":[{"type":"text","text":"hello"},
                                {"type":"tool_use","id":"toolu_1","name":"lookup","input":{"q":"x"}}],
                     "stop_reason":"tool_use",
                     "usage":{"input_tokens":11,"output_tokens":7,"cache_read_input_tokens":3}}
                    """);
        });

        AnthropicChatClient client = client(1, 0);
        LlmRequest request = replayRequest();

        ChatResponse response = client.chat(request);

        assertThat(apiKeyHeader.get()).isEqualTo("sk-ant-test");
        assertThat(versionHeader.get()).isEqualTo("2023-06-01");
        assertThat(response.content()).isEqualTo("hello");
        assertThat(response.toolCalls()).hasSize(1);
        assertThat(response.toolCalls().get(0).id()).isEqualTo("toolu_1");
        assertThat(response.toolCalls().get(0).name()).isEqualTo("lookup");
        assertThat(response.toolCalls().get(0).arguments()).containsEntry("q", "x");
        assertThat(response.finishReason()).isEqualTo("tool_calls");
        assertThat(response.usage().inputTokens()).isEqualTo(11);
        assertThat(response.usage().outputTokens()).isEqualTo(7);
        assertThat(response.usage().cachedTokens()).isEqualTo(3);

        JsonNode body = captured.get();
        assertThat(body.path("model").asText()).isEqualTo("claude-test");
        assertThat(body.path("system").asText()).isEqualTo("be brief");
        assertThat(body.path("max_tokens").asInt()).isEqualTo(4096);
        assertThat(body.path("stream").asBoolean()).isFalse();

        JsonNode messages = body.path("messages");
        assertThat(messages).hasSize(3);
        assertThat(messages.get(0).path("role").asText()).isEqualTo("user");
        assertThat(messages.get(0).path("content").get(0).path("text").asText()).isEqualTo("hi");
        assertThat(messages.get(1).path("role").asText()).isEqualTo("assistant");
        assertThat(messages.get(1).path("content").get(0).path("type").asText()).isEqualTo("tool_use");
        assertThat(messages.get(1).path("content").get(0).path("id").asText()).isEqualTo("call_1");
        assertThat(messages.get(1).path("content").get(0).path("name").asText()).isEqualTo("lookup");
        assertThat(messages.get(1).path("content").get(0).path("input").path("q").asText()).isEqualTo("x");
        assertThat(messages.get(2).path("role").asText()).isEqualTo("user");
        assertThat(messages.get(2).path("content").get(0).path("type").asText()).isEqualTo("tool_result");
        assertThat(messages.get(2).path("content").get(0).path("tool_use_id").asText()).isEqualTo("call_1");

        JsonNode tool = body.path("tools").get(0);
        assertThat(tool.path("name").asText()).isEqualTo("lookup");
        assertThat(tool.path("input_schema").path("type").asText()).isEqualTo("object");
    }

    @Test
    @DisplayName("流式：只转发 text_delta，并在 message_stop 后 onComplete")
    void streamChat_shouldEmitTextDeltas() {
        server.createContext("/v1/messages", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                writeEvent(out, "content_block_delta",
                        "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"你好\"}}");
                writeEvent(out, "content_block_delta",
                        "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"\\n世界\"}}");
                writeEvent(out, "message_stop", "{\"type\":\"message_stop\"}");
            }
        });

        AnthropicChatClient client = client(1, 0);
        List<String> content = new ArrayList<>();
        List<String> reasoning = new ArrayList<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        boolean[] completed = {false};

        client.streamChat(LlmRequest.of("hi"), new StreamCallback() {
            @Override
            public void onReasoning(String delta) {
                reasoning.add(delta);
            }

            @Override
            public void onContent(String delta) {
                content.add(delta);
            }

            @Override
            public void onComplete() {
                completed[0] = true;
            }

            @Override
            public void onError(Throwable ex) {
                error.set(ex);
            }
        });

        assertThat(error.get()).isNull();
        assertThat(completed[0]).isTrue();
        assertThat(String.join("", content)).isEqualTo("你好\n世界");
        assertThat(reasoning).isEmpty();
    }

    @Test
    @DisplayName("连续 user 消息合并为一条，避免 Anthropic 角色不交替")
    void consecutiveUserMessagesAreMerged() throws Exception {
        AtomicReference<JsonNode> captured = new AtomicReference<>();
        server.createContext("/v1/messages", exchange -> {
            captured.set(MAPPER.readTree(readBody(exchange)));
            writeJson(exchange, 200, """
                    {"type":"message","role":"assistant","content":[{"type":"text","text":"ok"}],
                     "stop_reason":"end_turn","usage":{"input_tokens":1,"output_tokens":1}}
                    """);
        });

        AnthropicChatClient client = client(1, 0);
        LlmRequest request = new LlmRequest(
                List.of(
                        Map.of("role", "user", "content", "first"),
                        Map.of("role", "user", "content", "second")
                ),
                List.of(), "auto", null, null);

        client.chat(request);

        JsonNode messages = captured.get().path("messages");
        assertThat(messages).hasSize(1);
        assertThat(messages.get(0).path("content")).hasSize(2);
        assertThat(messages.get(0).path("content").get(0).path("text").asText()).isEqualTo("first");
        assertThat(messages.get(0).path("content").get(1).path("text").asText()).isEqualTo("second");
    }

    @Test
    @DisplayName("base URL 同时兼容 .../v1 与裸域名")
    void buildMessagesUrl_shouldNormalize() {
        AnthropicChatClient bare = clientWithBase("https://api.anthropic.com");
        AnthropicChatClient withV1 = clientWithBase("https://api.anthropic.com/v1");
        AnthropicChatClient withSlash = clientWithBase("https://api.anthropic.com/v1/");
        AnthropicChatClient customPath = clientWithBase("https://gateway.example.com/anthropic");

        assertThat(bare.buildMessagesUrl()).isEqualTo("https://api.anthropic.com/v1/messages");
        assertThat(withV1.buildMessagesUrl()).isEqualTo("https://api.anthropic.com/v1/messages");
        assertThat(withSlash.buildMessagesUrl()).isEqualTo("https://api.anthropic.com/v1/messages");
        assertThat(customPath.buildMessagesUrl()).isEqualTo("https://gateway.example.com/anthropic/messages");
    }

    private AnthropicChatClient client(int maxAttempts, long backoffMs) {
        return new AnthropicChatClient("anthropic", baseUrl, "sk-ant-test", "claude-test",
                maxAttempts, backoffMs, 30_000, MAPPER);
    }

    private AnthropicChatClient clientWithBase(String url) {
        return new AnthropicChatClient("anthropic", url, "sk-ant-test", "claude-test",
                1, 0, 30_000, MAPPER);
    }

    private LlmRequest replayRequest() {
        Map<String, Object> assistant = new LinkedHashMap<>();
        assistant.put("role", "assistant");
        assistant.put("content", null);
        assistant.put("tool_calls", List.of(Map.of(
                "id", "call_1",
                "type", "function",
                "function", Map.of("name", "lookup", "arguments", "{\"q\":\"x\"}")
        )));
        Map<String, Object> toolMessage = new LinkedHashMap<>();
        toolMessage.put("role", "tool");
        toolMessage.put("tool_call_id", "call_1");
        toolMessage.put("content", "result-text");

        return LlmRequest.withTools(
                List.of(
                        Map.of("role", "system", "content", "be brief"),
                        Map.of("role", "user", "content", "hi"),
                        assistant,
                        toolMessage
                ),
                List.of(ToolSpec.of("lookup", "look something up",
                        Map.of("type", "object", "properties", Map.of(
                                "q", Map.of("type", "string"))))
                ));
    }

    private static String readBody(HttpExchange exchange) throws IOException {
        return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static void writeJson(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static void writeEvent(OutputStream out, String event, String data) throws IOException {
        out.write(("event: " + event + "\n").getBytes(StandardCharsets.UTF_8));
        out.write(("data: " + data + "\n\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }
}
