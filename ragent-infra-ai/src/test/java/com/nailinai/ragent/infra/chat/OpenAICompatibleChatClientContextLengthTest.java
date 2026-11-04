package com.nailinai.ragent.infra.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenAICompatibleChatClientContextLengthTest {

    private HttpServer server;
    private String baseUrl;
    private AtomicInteger requests;
    private OpenAICompatibleChatClient client;

    @BeforeEach
    void setUp() throws IOException {
        requests = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newFixedThreadPool(2));
        server.createContext("/chat/completions", exchange -> {
            requests.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            writeJson(exchange, 400,
                    "{\"error\":{\"message\":\"This model's maximum context length is 8192 tokens\",\"code\":\"context_length_exceeded\"}}");
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        client = new OpenAICompatibleChatClient(
                "test-provider", baseUrl, "test-key", "test-model",
                3, 0L, 5_000L, new ObjectMapper());
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("非流式超长：立即抛专用异常，不重试")
    void chat_tooLong_shouldThrowWithoutRetry() {
        assertThatThrownBy(() -> client.chat(LlmRequest.of("hi")))
                .isInstanceOf(LlmRequestTooLongException.class);
        assertThat(requests).hasValue(1);
    }

    @Test
    @DisplayName("流式超长：通过 onError 抛出专用异常，不重试")
    void stream_tooLong_shouldEmitErrorWithoutRetry() {
        AtomicReference<Throwable> error = new AtomicReference<>();
        client.streamChat(LlmRequest.of("hi"), new StreamCallback() {
            @Override
            public void onReasoning(String delta) {
            }

            @Override
            public void onContent(String delta) {
            }

            @Override
            public void onComplete() {
            }

            @Override
            public void onError(Throwable ex) {
                error.set(ex);
            }
        });

        assertThat(error.get()).isInstanceOf(LlmRequestTooLongException.class);
        assertThat(requests).hasValue(1);
    }

    private void writeJson(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}