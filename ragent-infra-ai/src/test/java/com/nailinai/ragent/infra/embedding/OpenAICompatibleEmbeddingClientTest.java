package com.nailinai.ragent.infra.embedding;

import com.fasterxml.jackson.databind.JsonNode;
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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * embedding 批处理契约测试。
 *
 * <p>这里用 JDK 自带 {@link HttpServer} 起一个本地假供应商，直接观察真实 HTTP 请求的
 * 批大小与次数——这比 mock RestClient 更能证明「一次 POST 全部切片」确实被改成了切批。</p>
 */
class OpenAICompatibleEmbeddingClientTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private HttpServer server;
    private String baseUrl;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newFixedThreadPool(2));
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("100 条文本按 batchSize=64 拆成两批，不再一次 POST 全部")
    void embedBatch_shouldSplitIntoBatches() {
        List<Integer> batchSizes = new ArrayList<>();
        server.createContext("/embeddings", exchange -> {
            int count = readInputCount(exchange);
            batchSizes.add(count);
            writeEmbeddings(exchange, 200, count);
        });

        OpenAICompatibleEmbeddingClient client = client(64, 1, 0);
        List<List<Float>> result = client.embedBatch(texts(100));

        assertThat(result).hasSize(100);
        assertThat(batchSizes).containsExactly(64, 36);
    }

    @Test
    @DisplayName("瞬态 500 按指数退避重试，成功后不触发单条降级")
    void embedBatch_shouldRetryTransientFailure() {
        AtomicInteger requests = new AtomicInteger();
        AtomicInteger singleRequests = new AtomicInteger();
        server.createContext("/embeddings", exchange -> {
            int count = readInputCount(exchange);
            int n = requests.incrementAndGet();
            if (count == 1) {
                singleRequests.incrementAndGet();
            }
            if (n == 1) {
                writeJson(exchange, 500, "{\"error\":\"temporary\"}");
                return;
            }
            writeEmbeddings(exchange, 200, count);
        });

        OpenAICompatibleEmbeddingClient client = client(10, 3, 0);
        List<List<Float>> result = client.embedBatch(texts(10));

        assertThat(result).hasSize(10);
        assertThat(requests).hasValue(2);
        assertThat(singleRequests).hasValue(0);
    }

    @Test
    @DisplayName("单批失败只降级该批为逐条调用，其余批不受影响")
    void embedBatch_shouldFallbackOnlyFailedBatch() {
        AtomicInteger requests = new AtomicInteger();
        AtomicInteger singleRequests = new AtomicInteger();
        server.createContext("/embeddings", exchange -> {
            int count = readInputCount(exchange);
            int n = requests.incrementAndGet();
            if (count == 1) {
                singleRequests.incrementAndGet();
            }
            // 只让第一次批请求失败；后续（包括第二批与单条降级）都成功
            if (n == 1 && count > 1) {
                writeJson(exchange, 500, "{\"error\":\"batch too large\"}");
                return;
            }
            writeEmbeddings(exchange, 200, count);
        });

        OpenAICompatibleEmbeddingClient client = client(10, 1, 0);
        List<List<Float>> result = client.embedBatch(texts(20));

        assertThat(result).hasSize(20);
        // 第一批：1 次失败 + 10 次单条；第二批：1 次成功
        assertThat(singleRequests).hasValue(10);
        assertThat(requests).hasValue(12);
    }

    @Test
    @DisplayName("batchSize=1 且持续失败：直接抛出，不做无意义的单条降级")
    void embedBatch_singleItemFailure_shouldThrow() {
        server.createContext("/embeddings", exchange -> {
            readInputCount(exchange);
            writeJson(exchange, 500, "{\"error\":\"down\"}");
        });

        OpenAICompatibleEmbeddingClient client = client(1, 1, 0);

        assertThatThrownBy(() -> client.embedBatch(texts(1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HTTP 500");
    }

    @Test
    @DisplayName("返回数量与请求不一致：降级该批为单条，避免向量与切片错位")
    void embedBatch_countMismatch_shouldFallbackToSingle() {
        AtomicInteger requests = new AtomicInteger();
        server.createContext("/embeddings", exchange -> {
            int count = readInputCount(exchange);
            int n = requests.incrementAndGet();
            if (count > 1 && n <= 3) {
                // 重试 3 次都返回少一条，触发降级
                writeEmbeddings(exchange, 200, count - 1);
                return;
            }
            writeEmbeddings(exchange, 200, count);
        });

        OpenAICompatibleEmbeddingClient client = client(10, 1, 0);
        List<List<Float>> result = client.embedBatch(texts(3));

        assertThat(result).hasSize(3);
    }

    private OpenAICompatibleEmbeddingClient client(int batchSize, int maxAttempts, long backoffMs) {
        return new OpenAICompatibleEmbeddingClient(
                "test-provider", baseUrl, "test-key", "test-model", MAPPER,
                batchSize, maxAttempts, backoffMs);
    }

    private List<String> texts(int count) {
        List<String> texts = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            texts.add("text-" + i);
        }
        return texts;
    }

    private int readInputCount(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        JsonNode root = MAPPER.readTree(body);
        JsonNode input = root.path("input");
        return input.isArray() ? input.size() : 1;
    }

    private void writeEmbeddings(HttpExchange exchange, int status, int count) throws IOException {
        StringBuilder body = new StringBuilder("{\"data\":[");
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                body.append(',');
            }
            body.append("{\"embedding\":[0.1,0.2,0.3]}");
        }
        body.append("]}");
        writeJson(exchange, status, body.toString());
    }

    private void writeJson(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}