package com.nailinai.ragent.infra.embedding;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class OpenAICompatibleEmbeddingClient implements EmbeddingClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAICompatibleEmbeddingClient.class);

    private static final int DEFAULT_BATCH_SIZE = 64;
    private static final int DEFAULT_MAX_ATTEMPTS = 3;
    private static final long DEFAULT_RETRY_BACKOFF_MS = 800;

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String providerName;
    private final String embeddingModel;
    private final String apiKey;
    private final boolean miniMaxEmbeddingApi;
    /** 单次 HTTP 请求的最大文本数：OpenAI 兼容接口常见上限为 64/100，超出会 400 */
    private final int batchSize;
    private final int maxAttempts;
    private final long retryBackoffMs;

    public OpenAICompatibleEmbeddingClient(String providerName,
                                           String baseUrl,
                                           String apiKey,
                                           String embeddingModel,
                                           ObjectMapper objectMapper) {
        this(providerName, baseUrl, apiKey, embeddingModel, objectMapper,
                DEFAULT_BATCH_SIZE, DEFAULT_MAX_ATTEMPTS, DEFAULT_RETRY_BACKOFF_MS);
    }

    public OpenAICompatibleEmbeddingClient(String providerName,
                                           String baseUrl,
                                           String apiKey,
                                           String embeddingModel,
                                           ObjectMapper objectMapper,
                                           int batchSize,
                                           int maxAttempts,
                                           long retryBackoffMs) {
        // 代理支持（HTTPS_PROXY/系统属性）：embedding 供应商可能是仅代理可达的海外站，
        // 与 chat/rerank 客户端共用同一探测优先级（HttpProxySupport）
        java.net.http.HttpClient.Builder httpClientBuilder = java.net.http.HttpClient.newBuilder()
                .connectTimeout(java.time.Duration.ofSeconds(15));
        com.nailinai.ragent.infra.http.HttpProxySupport.configureProxy(
                httpClientBuilder, baseUrl.startsWith("https"),
                com.nailinai.ragent.infra.http.HttpProxySupport.hostOf(baseUrl));
        org.springframework.http.client.JdkClientHttpRequestFactory requestFactory =
                new org.springframework.http.client.JdkClientHttpRequestFactory(httpClientBuilder.build());
        requestFactory.setReadTimeout(java.time.Duration.ofSeconds(30));
        this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
        this.objectMapper = objectMapper;
        this.providerName = providerName;
        this.embeddingModel = embeddingModel;
        this.apiKey = apiKey;
        this.miniMaxEmbeddingApi = baseUrl.contains("minimaxi.com") || embeddingModel.startsWith("embo-");
        this.batchSize = Math.max(1, batchSize);
        this.maxAttempts = Math.max(1, maxAttempts);
        this.retryBackoffMs = Math.max(0L, retryBackoffMs);
    }

    @Override
    public String name() {
        return providerName;
    }

    @Override
    public String model() {
        return embeddingModel;
    }

    @Override
    public List<Float> embed(String text) {
        IllegalStateException lastError = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                String responseBody = restClient.post()
                        .uri("/embeddings")
                        .header("Authorization", "Bearer " + apiKey)
                        .header("Content-Type", "application/json")
                        .body(buildEmbeddingRequestBody(List.of(text), "query"))
                        .retrieve()
                        .body(String.class);
                return parseEmbedding(responseBody);
            } catch (RestClientResponseException ex) {
                lastError = new IllegalStateException(buildProviderHttpError(ex), ex);
                if (!isRetryable(ex) || attempt >= maxAttempts) {
                    throw lastError;
                }
                sleepBeforeRetry(attempt, 1, ex);
            } catch (RestClientException ex) {
                lastError = new IllegalStateException("failed to call embedding API", ex);
                if (attempt >= maxAttempts) {
                    throw lastError;
                }
                sleepBeforeRetry(attempt, 1, ex);
            } catch (IllegalStateException ex) {
                lastError = ex;
                if (attempt >= maxAttempts) {
                    throw lastError;
                }
                sleepBeforeRetry(attempt, 1, ex);
            }
        }
        throw lastError == null ? new IllegalStateException("failed to call embedding API") : lastError;
    }

    @Override
    public List<List<Float>> embedBatch(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }
        // 大文档（max-parse-chars=200000 / chunk-size=500）最多约 400 个切片。
        // 旧实现一次 POST 全部文本，超时后降级为 400 次串行单条调用（2~7 分钟）；
        // 现在按供应商常见批上限切批，单批失败只降级该批，其余批不受影响。
        List<List<Float>> results = new ArrayList<>(texts.size());
        int totalBatches = (texts.size() + batchSize - 1) / batchSize;
        for (int start = 0; start < texts.size(); start += batchSize) {
            int end = Math.min(start + batchSize, texts.size());
            List<String> batch = texts.subList(start, end);
            int batchIndex = start / batchSize;
            results.addAll(embedBatchWithFallback(batch, batchIndex, totalBatches));
        }
        return results;
    }

    /**
     * 单批 embedding：先按 maxAttempts 重试；整批仍失败时才降级为该批逐条调用。
     * 单条失败直接抛出——继续重试单条只会把错误放大成 N 倍耗时。
     */
    private List<List<Float>> embedBatchWithFallback(List<String> batch, int batchIndex, int totalBatches) {
        try {
            return embedBatchWithRetry(batch, batchIndex, totalBatches);
        } catch (RuntimeException ex) {
            if (batch.size() == 1) {
                throw ex instanceof IllegalStateException illegalStateException
                        ? illegalStateException
                        : new IllegalStateException("embedding batch failed", ex);
            }
            log.warn("embedding batch {}/{} (size={}) failed after {} attempts for provider {}; "
                            + "falling back to single embed for this batch only: {}",
                    batchIndex + 1, totalBatches, batch.size(), maxAttempts, providerName, ex.getMessage());
            List<List<Float>> fallback = new ArrayList<>(batch.size());
            for (String text : batch) {
                fallback.add(embed(text));
            }
            return fallback;
        }
    }

    private List<List<Float>> embedBatchWithRetry(List<String> batch, int batchIndex, int totalBatches) {
        IllegalStateException lastError = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                String responseBody = restClient.post()
                        .uri("/embeddings")
                        .header("Authorization", "Bearer " + apiKey)
                        .header("Content-Type", "application/json")
                        .body(buildEmbeddingRequestBody(batch, "db"))
                        .retrieve()
                        .body(String.class);
                List<List<Float>> embeddings = parseEmbeddings(responseBody);
                if (embeddings.size() != batch.size()) {
                    // 数量不匹配可能是供应商截断/返回乱序：重试一次，仍不匹配则降级该批
                    throw new IllegalStateException("embedding count mismatch for batch " + (batchIndex + 1)
                            + "/" + totalBatches + ": expected " + batch.size()
                            + " but got " + embeddings.size());
                }
                return embeddings;
            } catch (RestClientResponseException ex) {
                lastError = new IllegalStateException(buildProviderHttpError(ex), ex);
                if (!isRetryable(ex) || attempt >= maxAttempts) {
                    throw lastError;
                }
                sleepBeforeRetry(attempt, batch.size(), ex);
            } catch (RestClientException ex) {
                lastError = new IllegalStateException("failed to call embedding API", ex);
                if (attempt >= maxAttempts) {
                    throw lastError;
                }
                sleepBeforeRetry(attempt, batch.size(), ex);
            } catch (IllegalStateException ex) {
                lastError = ex;
                if (attempt >= maxAttempts) {
                    throw lastError;
                }
                sleepBeforeRetry(attempt, batch.size(), ex);
            }
        }
        throw lastError == null
                ? new IllegalStateException("embedding batch failed for provider " + providerName)
                : lastError;
    }

    /**
     * 429 / 5xx 是瞬态错误，可重试；4xx（401/403/400 批过大）重试不会成功，
     * 直接交给上层降级或快速失败。
     */
    private boolean isRetryable(RestClientResponseException ex) {
        int status = ex.getStatusCode().value();
        return status == 429 || status >= 500;
    }

    private void sleepBeforeRetry(int attempt, int batchSize, Exception cause) {
        long delay = retryBackoffMs * (1L << Math.min(attempt - 1, 5));
        log.warn("embedding request failed for provider {} (batchSize={}, attempt={}/{}), "
                        + "retrying in {}ms: {}",
                providerName, batchSize, attempt, maxAttempts, delay, cause.getMessage());
        if (delay <= 0) {
            return;
        }
        try {
            Thread.sleep(delay);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while retrying embedding request", interrupted);
        }
    }

    private String buildProviderHttpError(RestClientResponseException ex) {
        String responseBody = ex.getResponseBodyAsString();
        if (responseBody != null && !responseBody.isBlank()) {
            return "embedding API request failed with HTTP " + ex.getStatusCode().value() + ": " + responseBody;
        }
        return "embedding API request failed with HTTP " + ex.getStatusCode().value();
    }

    private List<Float> parseEmbedding(String responseBody) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode embeddingNode = resolveEmbeddingArray(root, 0);
            return toFloatList(embeddingNode);
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("failed to parse embedding response", ex);
        }
    }

    private List<List<Float>> parseEmbeddings(String responseBody) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode dataNode = resolveEmbeddingContainer(root);
            List<List<Float>> embeddings = new ArrayList<>();
            for (JsonNode item : dataNode) {
                embeddings.add(resolveBatchItem(item));
            }
            return embeddings;
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("failed to parse batch embedding response", ex);
        }
    }

    private Map<String, Object> buildEmbeddingRequestBody(List<String> texts, String miniMaxType) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", embeddingModel);
        if (miniMaxEmbeddingApi) {
            body.put("texts", texts);
            body.put("type", miniMaxType);
        } else if (texts.size() == 1) {
            body.put("input", texts.get(0));
        } else {
            body.put("input", texts);
        }
        return body;
    }

    private JsonNode resolveEmbeddingContainer(JsonNode root) {
        JsonNode vectorsNode = root.path("vectors");
        if (vectorsNode.isArray()) {
            return vectorsNode;
        }
        JsonNode dataNode = root.path("data");
        if (dataNode.isArray()) {
            return dataNode;
        }
        throwIfProviderReturnedError(root);
        throw new IllegalStateException("embedding array is missing in response");
    }

    private JsonNode resolveEmbeddingArray(JsonNode root, int index) {
        JsonNode container = resolveEmbeddingContainer(root);
        JsonNode node = container.get(index);
        if (node == null || node.isMissingNode() || node.isNull()) {
            throw new IllegalStateException("embedding item is missing in response");
        }
        if (node.isArray()) {
            return node;
        }
        JsonNode embeddingNode = node.path("embedding");
        if (embeddingNode.isArray()) {
            return embeddingNode;
        }
        throw new IllegalStateException("embedding field is missing or invalid");
    }

    private List<Float> resolveBatchItem(JsonNode item) {
        if (item.isArray()) {
            return toFloatList(item);
        }
        JsonNode embeddingNode = item.path("embedding");
        if (embeddingNode.isArray()) {
            return toFloatList(embeddingNode);
        }
        throw new IllegalStateException("embedding field is missing or invalid");
    }

    private void throwIfProviderReturnedError(JsonNode root) {
        JsonNode baseRespNode = root.path("base_resp");
        if (!baseRespNode.isObject()) {
            return;
        }
        String statusMessage = baseRespNode.path("status_msg").asText(null);
        int statusCode = baseRespNode.path("status_code").asInt(0);
        if (statusMessage != null && !statusMessage.isBlank()) {
            throw new IllegalStateException("embedding provider error (" + statusCode + "): " + statusMessage);
        }
    }

    private List<Float> toFloatList(JsonNode embeddingNode) {
        if (!embeddingNode.isArray()) {
            throw new IllegalStateException("embedding field is missing or invalid");
        }
        List<Float> result = new ArrayList<>(embeddingNode.size());
        for (JsonNode valueNode : embeddingNode) {
            result.add((float) valueNode.asDouble());
        }
        return result;
    }
}