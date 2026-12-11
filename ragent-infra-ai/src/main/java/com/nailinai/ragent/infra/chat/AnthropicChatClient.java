package com.nailinai.ragent.infra.chat;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.StringUtils;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Anthropic Messages API 客户端（{@code /messages}）。
 *
 * <p>与 {@link AbstractOpenAIStyleChatClient} 的差异：</p>
 * <ul>
 *   <li>认证头是 {@code x-api-key} + {@code anthropic-version}，不是 Bearer；</li>
 *   <li>system prompt 是顶层 {@code system} 字段，不在 messages 里；</li>
 *   <li>工具声明是 {@code {name, description, input_schema}}；</li>
 *   <li>工具结果是 user 消息里的 {@code tool_result} 内容块；</li>
 *   <li>响应是 content blocks 数组，停止原因是 {@code end_turn / tool_use / max_tokens}。</li>
 * </ul>
 *
 * <p>内部消息仍沿用 OpenAI 形状（assistant.tool_calls + role=tool），由本类做双向翻译，
 * 业务层无需感知协议差异。</p>
 */
public class AnthropicChatClient implements ChatClient {

    private static final Logger log = LoggerFactory.getLogger(AnthropicChatClient.class);
    private static final String ANTHROPIC_VERSION = "2023-06-01";
    private static final int DEFAULT_MAX_TOKENS = 4096;
    private static final int MAX_ERROR_BODY = 500;

    private final String providerName;
    private final String model;
    private final String baseUrl;
    private final String apiKey;
    private final int maxAttempts;
    private final long retryBackoffMs;
    private final long streamTimeoutMs;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public AnthropicChatClient(String providerName,
                               String baseUrl,
                               String apiKey,
                               String model,
                               int maxAttempts,
                               long retryBackoffMs,
                               long streamTimeoutMs,
                               ObjectMapper objectMapper) {
        this.providerName = providerName;
        this.model = model;
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.retryBackoffMs = Math.max(0, retryBackoffMs);
        this.streamTimeoutMs = Math.max(10_000, streamTimeoutMs);
        this.objectMapper = objectMapper;

        HttpClient.Builder builder = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(30));
        com.nailinai.ragent.infra.http.HttpProxySupport.configureProxy(
                builder, baseUrl != null && baseUrl.startsWith("https"),
                com.nailinai.ragent.infra.http.HttpProxySupport.hostOf(baseUrl));
        this.httpClient = builder.build();
    }

    @Override
    public String name() {
        return providerName;
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public ChatResponse chat(LlmRequest request) {
        IllegalStateException lastException = null;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                HttpRequest httpRequest = HttpRequest.newBuilder()
                        .uri(URI.create(buildMessagesUrl()))
                        .timeout(Duration.ofMillis(streamTimeoutMs))
                        .header("x-api-key", apiKey)
                        .header("anthropic-version", ANTHROPIC_VERSION)
                        .header("Content-Type", "application/json")
                        .header("Accept", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(
                                objectMapper.writeValueAsString(buildRequestBody(request, false)),
                                StandardCharsets.UTF_8))
                        .build();

                HttpResponse<String> response = httpClient.send(
                        httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                String body = response.body();
                if (status < 200 || status >= 300) {
                    if (ContextLengthErrors.isContextLengthError(status, body)) {
                        throw new LlmRequestTooLongException(name(), status, summarizeBody(body), null);
                    }
                    lastException = new IllegalStateException(buildHttpErrorMessage(status));
                    log.warn("Anthropic chat HTTP error on attempt {}/{}, provider={}, model={}, status={}, body={}",
                            attempt, maxAttempts, name(), model, status, summarizeBody(body));
                    if (attempt >= maxAttempts || !shouldRetryStatus(status)) {
                        throw lastException;
                    }
                    sleepBeforeRetry(attempt, response.headers().firstValue("Retry-After").orElse(null));
                    continue;
                }

                ChatResponse parsed = parseResponse(body);
                if (parsed.hasToolCalls() || StringUtils.hasText(parsed.content())) {
                    return parsed;
                }
                lastException = new IllegalStateException("Anthropic response content is blank");
                log.warn("Anthropic returned blank content on attempt {}/{}, provider={}, model={}",
                        attempt, maxAttempts, name(), model);
                if (attempt >= maxAttempts) {
                    throw lastException;
                }
                sleepBeforeRetry(attempt, null);
            } catch (IOException ex) {
                lastException = new IllegalStateException(
                        "failed to call Anthropic messages API: " + ex.getMessage(), ex);
                log.warn("Anthropic transport error on attempt {}/{}, provider={}, model={}, message={}",
                        attempt, maxAttempts, name(), model, ex.getMessage());
                // 请求超时后供应商可能已完成并计费：非幂等 POST 不再重试，避免重复生成/重复计费
                if (ex instanceof java.net.http.HttpTimeoutException) {
                    throw new IllegalStateException(
                            "Anthropic request timed out; it may already have been processed by the provider, "
                                    + "not retrying to avoid duplicate billing: " + ex.getMessage(), ex);
                }
                if (attempt >= maxAttempts) {
                    throw lastException;
                }
                sleepBeforeRetry(attempt, null);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Anthropic chat interrupted", ex);
            }
        }
        throw lastException == null
                ? new IllegalStateException("failed to get Anthropic chat response")
                : lastException;
    }

    @Override
    public void streamChat(LlmRequest request, StreamCallback callback) {
        IllegalStateException lastException = null;
        java.util.concurrent.atomic.AtomicBoolean anyEmitted = new java.util.concurrent.atomic.AtomicBoolean(false);
        StreamCallback tracked = new StreamCallback() {
            @Override
            public void onReasoning(String delta) {
                if (StringUtils.hasText(delta)) {
                    anyEmitted.set(true);
                }
                callback.onReasoning(delta);
            }

            @Override
            public void onContent(String delta) {
                if (!delta.isEmpty()) {
                    anyEmitted.set(true);
                }
                callback.onContent(delta);
            }

            @Override
            public void onComplete() {
                callback.onComplete();
            }

            @Override
            public void onError(Throwable ex) {
                callback.onError(ex);
            }
        };

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            boolean receivedContent = false;
            try {
                HttpRequest httpRequest = HttpRequest.newBuilder()
                        .uri(URI.create(buildMessagesUrl()))
                        .timeout(Duration.ofMillis(streamTimeoutMs))
                        .header("x-api-key", apiKey)
                        .header("anthropic-version", ANTHROPIC_VERSION)
                        .header("Content-Type", "application/json")
                        .header("Accept", "text/event-stream")
                        .POST(HttpRequest.BodyPublishers.ofString(
                                objectMapper.writeValueAsString(buildRequestBody(request, true)),
                                StandardCharsets.UTF_8))
                        .build();

                HttpResponse<InputStream> response = httpClient.send(
                        httpRequest, HttpResponse.BodyHandlers.ofInputStream());
                int status = response.statusCode();
                if (status < 200 || status >= 300) {
                    String errorBody;
                    try (InputStream body = response.body()) {
                        errorBody = new String(body.readAllBytes(), StandardCharsets.UTF_8);
                    }
                    if (ContextLengthErrors.isContextLengthError(status, errorBody)) {
                        callback.onError(new LlmRequestTooLongException(
                                name(), status, summarizeBody(errorBody), null));
                        return;
                    }
                    lastException = new IllegalStateException(buildHttpErrorMessage(status));
                    log.warn("Anthropic stream HTTP error on attempt {}/{}, provider={}, model={}, status={}, body={}",
                            attempt, maxAttempts, name(), model, status, summarizeBody(errorBody));
                    if (attempt >= maxAttempts || !shouldRetryStatus(status)) {
                        callback.onError(lastException);
                        return;
                    }
                    sleepBeforeRetry(attempt, response.headers().firstValue("Retry-After").orElse(null));
                    continue;
                }

                try (InputStream body = response.body()) {
                    receivedContent = consumeStream(body, tracked);
                }
                if (receivedContent) {
                    callback.onComplete();
                    return;
                }
                lastException = new IllegalStateException("Anthropic stream response content is blank");
                log.warn("Anthropic stream returned blank content on attempt {}/{}, provider={}, model={}",
                        attempt, maxAttempts, name(), model);
                if (anyEmitted.get()) {
                    callback.onError(new IllegalStateException(
                            "Anthropic stream ended without content after emitting partial output", lastException));
                    return;
                }
                if (attempt >= maxAttempts) {
                    callback.onError(lastException);
                    return;
                }
                sleepBeforeRetry(attempt, null);
            } catch (IOException ex) {
                lastException = new IllegalStateException("failed to read Anthropic stream response", ex);
                log.warn("Anthropic stream IO error on attempt {}/{}, provider={}, model={}, message={}",
                        attempt, maxAttempts, name(), model, ex.getMessage());
                if (anyEmitted.get()) {
                    callback.onError(new IllegalStateException(
                            "failed to read Anthropic stream response after emitting partial content", ex));
                    return;
                }
                if (attempt >= maxAttempts) {
                    callback.onError(lastException);
                    return;
                }
                sleepBeforeRetry(attempt, null);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                callback.onError(new IllegalStateException("Anthropic stream interrupted", ex));
                return;
            } catch (RuntimeException ex) {
                // Anthropic 的 error 事件会以 RuntimeException 抛出；必须转成 onError，
                // 否则异常会绕过回调直接打到调用方，SSE 连接无法按协议收尾。
                callback.onError(new IllegalStateException(
                        "Anthropic stream failed: " + ex.getMessage(), ex));
                return;
            }
        }
        callback.onError(lastException == null
                ? new IllegalStateException("failed to get Anthropic stream response")
                : lastException);
    }

    /** 组装 Anthropic Messages 请求体：system 顶层、消息内容块、工具 schema。 */
    protected Map<String, Object> buildRequestBody(LlmRequest request, boolean stream) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        int maxTokens = request.maxTokens() == null || request.maxTokens() <= 0
                ? DEFAULT_MAX_TOKENS : request.maxTokens();
        body.put("max_tokens", maxTokens);
        double temperature = request.temperature() == null ? 0.2 : request.temperature();
        body.put("temperature", Math.max(0.0, Math.min(1.0, temperature)));
        body.put("stream", stream);

        StringBuilder system = new StringBuilder();
        List<Map<String, Object>> messages = new ArrayList<>();
        for (Map<String, Object> message : request.messages()) {
            if (message == null) {
                continue;
            }
            String role = text(message.get("role")).toLowerCase();
            Object content = message.get("content");
            switch (role) {
                case "system" -> appendSystem(system, content);
                case "user" -> appendUserBlocks(messages, contentToBlocks(content));
                case "assistant" -> {
                    List<Map<String, Object>> blocks = assistantBlocks(message, content);
                    if (!blocks.isEmpty()) {
                        messages.add(Map.of("role", "assistant", "content", blocks));
                    }
                }
                case "tool" -> appendToolResult(messages, message, content);
                default -> log.debug("Skip unsupported message role '{}' for Anthropic request", role);
            }
        }
        if (!messages.isEmpty()) {
            body.put("messages", messages);
        }
        String systemPrompt = system.toString().strip();
        if (!systemPrompt.isEmpty()) {
            body.put("system", systemPrompt);
        }
        if (request.hasTools()) {
            body.put("tools", request.tools().stream().map(ToolSpec::toAnthropicFormat).toList());
            body.put("tool_choice", mapToolChoice(request.toolChoice()));
        }
        return body;
    }

    private void appendSystem(StringBuilder system, Object content) {
        String text = text(content);
        if (!text.isBlank()) {
            if (!system.isEmpty()) {
                system.append("\n\n");
            }
            system.append(text);
        }
    }

    /**
     * 连续 user 消息合并为一条。Anthropic 要求 user/assistant 交替出现；
     * 回放历史里的 compaction / steering / 尾部状态消息可能与上一轮 user 相邻。
     * tool_result 块保持在最前，新文本块追加在后（Anthropic 允许的顺序）。
     */
    private void appendUserBlocks(List<Map<String, Object>> messages,
                                  List<Map<String, Object>> blocks) {
        Map<String, Object> last = messages.isEmpty() ? null : messages.get(messages.size() - 1);
        if (last != null
                && "user".equals(last.get("role"))
                && last.get("content") instanceof List<?> existing) {
            List<Map<String, Object>> merged = new ArrayList<>();
            for (Object item : existing) {
                @SuppressWarnings("unchecked")
                Map<String, Object> block = (Map<String, Object>) item;
                merged.add(block);
            }
            merged.addAll(blocks);
            Map<String, Object> replacement = new LinkedHashMap<>(last);
            replacement.put("content", merged);
            messages.set(messages.size() - 1, replacement);
            return;
        }
        messages.add(Map.of("role", "user", "content", blocks));
    }

    private List<Map<String, Object>> contentToBlocks(Object content) {
        if (content instanceof List<?> list) {
            List<Map<String, Object>> blocks = new ArrayList<>();
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> block = (Map<String, Object>) map;
                    blocks.add(block);
                }
            }
            return blocks;
        }
        return List.of(Map.of("type", "text", "text", text(content)));
    }

    private List<Map<String, Object>> assistantBlocks(Map<String, Object> message, Object content) {
        List<Map<String, Object>> blocks = new ArrayList<>();
        String text = content instanceof String value ? value : "";
        if (!text.isBlank()) {
            blocks.add(Map.of("type", "text", "text", text));
        }
        Object rawCalls = message.get("tool_calls");
        if (rawCalls instanceof List<?> calls) {
            for (Object rawCall : calls) {
                if (!(rawCall instanceof Map<?, ?> call)) {
                    continue;
                }
                Object functionNode = call.get("function");
                if (!(functionNode instanceof Map<?, ?> function)) {
                    continue;
                }
                String name = text(function.get("name"));
                if (name.isBlank()) {
                    continue;
                }
                String callId = text(call.get("id"));
                String rawArguments = text(function.get("arguments"));
                Map<String, Object> input = parseArguments(rawArguments);
                Map<String, Object> block = new LinkedHashMap<>();
                block.put("type", "tool_use");
                block.put("id", callId.isBlank()
                        ? "toolu_" + UUID.randomUUID().toString().replace("-", "")
                        : callId);
                block.put("name", name);
                block.put("input", input);
                blocks.add(block);
            }
        }
        return blocks;
    }

    /**
     * 工具结果并入 user 消息。Anthropic 要求 tool_result 紧跟在对应的 assistant tool_use 之后；
     * 同一轮的多个 tool_result 合并进同一条 user 消息。
     */
    private void appendToolResult(List<Map<String, Object>> messages,
                                  Map<String, Object> message,
                                  Object content) {
        Map<String, Object> block = new LinkedHashMap<>();
        block.put("type", "tool_result");
        block.put("tool_use_id", text(message.get("tool_call_id")));
        block.put("content", text(content));

        Map<String, Object> last = messages.isEmpty() ? null : messages.get(messages.size() - 1);
        if (last != null && "user".equals(last.get("role")) && last.get("content") instanceof List<?> blocks) {
            boolean onlyToolResults = blocks.stream()
                    .allMatch(item -> item instanceof Map<?, ?> map && "tool_result".equals(map.get("type")));
            if (onlyToolResults) {
                List<Map<String, Object>> merged = new ArrayList<>();
                for (Object item : blocks) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> existing = (Map<String, Object>) item;
                    merged.add(existing);
                }
                merged.add(block);
                Map<String, Object> replacement = new LinkedHashMap<>(last);
                replacement.put("content", merged);
                messages.set(messages.size() - 1, replacement);
                return;
            }
        }
        List<Map<String, Object>> blocks = new ArrayList<>();
        blocks.add(block);
        messages.add(Map.of("role", "user", "content", blocks));
    }

    private Map<String, Object> mapToolChoice(Object toolChoice) {
        String value = toolChoice == null ? "auto" : String.valueOf(toolChoice);
        if ("required".equalsIgnoreCase(value)) {
            return Map.of("type", "any");
        }
        if ("auto".equalsIgnoreCase(value) || value.isBlank()) {
            return Map.of("type", "auto");
        }
        return Map.of("type", "tool", "name", value);
    }

    /** 解析非流式响应：content blocks 文本 + tool_use → 内部 ChatResponse。 */
    protected ChatResponse parseResponse(String responseBody) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            StringBuilder content = new StringBuilder();
            List<ToolCall> toolCalls = new ArrayList<>();
            JsonNode blocks = root.path("content");
            if (blocks.isArray()) {
                for (JsonNode block : blocks) {
                    String type = block.path("type").asText("");
                    if ("text".equals(type)) {
                        String text = block.path("text").asText("");
                        if (!text.isEmpty()) {
                            content.append(text);
                        }
                    } else if ("tool_use".equals(type)) {
                        String name = block.path("name").asText("");
                        if (name.isBlank()) {
                            continue;
                        }
                        String id = block.path("id").asText("");
                        JsonNode inputNode = block.path("input");
                        String rawArguments = inputNode.isMissingNode() || inputNode.isNull()
                                ? "" : inputNode.toString();
                        Map<String, Object> arguments = inputNode.isObject()
                                ? objectMapper.convertValue(inputNode, new TypeReference<>() {
                        })
                                : Map.of();
                        toolCalls.add(new ToolCall(
                                id.isBlank() ? "toolu_" + UUID.randomUUID().toString().replace("-", "") : id,
                                name,
                                arguments,
                                rawArguments));
                    }
                }
            }
            String text = content.isEmpty() ? null : content.toString();
            String stopReason = root.path("stop_reason").asText("");
            return new ChatResponse(text, name(), toolCalls, mapFinishReason(stopReason), parseUsage(root.path("usage")));
        } catch (Exception ex) {
            throw new IllegalStateException("failed to parse Anthropic response", ex);
        }
    }

    private String mapFinishReason(String stopReason) {
        return switch (stopReason == null ? "" : stopReason) {
            case "end_turn", "stop_sequence" -> "stop";
            case "tool_use" -> "tool_calls";
            case "max_tokens" -> "length";
            default -> stopReason == null ? "" : stopReason;
        };
    }

    private TokenUsage parseUsage(JsonNode usage) {
        if (usage == null || usage.isMissingNode() || usage.isNull()) {
            return TokenUsage.EMPTY;
        }
        int input = Math.max(0, usage.path("input_tokens").asInt(0));
        int output = Math.max(0, usage.path("output_tokens").asInt(0));
        int cached = Math.max(0, usage.path("cache_read_input_tokens").asInt(0));
        return TokenUsage.of(input, output, cached, 0);
    }

    /**
     * 消费 Anthropic SSE：只转发文本/思考增量，tool_use 的参数分片不推送
     * （Agent 决策走非流式 chat()，流式只用于最终回答）。
     */
    protected boolean consumeStream(InputStream inputStream, StreamCallback callback) throws IOException {
        boolean receivedContent = false;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            String line;
            long idleDeadline = System.currentTimeMillis() + streamTimeoutMs;
            while ((line = readLineWithIdleTimeout(reader, idleDeadline)) != null) {
                idleDeadline = System.currentTimeMillis() + streamTimeoutMs;
                if (!line.startsWith("data:")) {
                    continue;
                }
                String payload = line.substring(5).trim();
                if (payload.isEmpty() || "[DONE]".equals(payload)) {
                    continue;
                }
                JsonNode event;
                try {
                    event = objectMapper.readTree(payload);
                } catch (Exception ex) {
                    log.warn("Skip unparsable Anthropic stream payload: {}", summarizeBody(payload));
                    continue;
                }
                String type = event.path("type").asText("");
                switch (type) {
                    case "content_block_delta" -> {
                        JsonNode delta = event.path("delta");
                        String deltaType = delta.path("type").asText("");
                        if ("text_delta".equals(deltaType)) {
                            String text = delta.path("text").asText("");
                            if (!text.isEmpty()) {
                                if (!text.isBlank()) {
                                    receivedContent = true;
                                }
                                callback.onContent(text);
                            }
                        } else if ("thinking_delta".equals(deltaType)) {
                            String thinking = delta.path("thinking").asText("");
                            if (!thinking.isEmpty()) {
                                callback.onReasoning(thinking);
                            }
                        }
                    }
                    case "message_stop" -> {
                        return receivedContent;
                    }
                    case "error" -> {
                        String message = event.path("error").path("message").asText("Anthropic stream error");
                        throw new IllegalStateException(message);
                    }
                    default -> {
                        // message_start / content_block_start / content_block_stop / message_delta / ping
                    }
                }
            }
        }
        return receivedContent;
    }

    private String readLineWithIdleTimeout(BufferedReader reader, long idleDeadline) throws IOException {
        StringBuilder line = new StringBuilder();
        while (true) {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedIOException("Anthropic stream read interrupted");
            }
            if (System.currentTimeMillis() > idleDeadline) {
                throw new InterruptedIOException(
                        "Anthropic stream idle timeout after " + streamTimeoutMs + " ms");
            }
            if (reader.ready()) {
                int ch = reader.read();
                if (ch < 0) {
                    return line.length() == 0 ? null : line.toString();
                }
                if (ch == '\n') {
                    int last = line.length() - 1;
                    if (last >= 0 && line.charAt(last) == '\r') {
                        line.setLength(last);
                    }
                    return line.toString();
                }
                line.append((char) ch);
            } else {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new InterruptedIOException("Anthropic stream read interrupted");
                }
            }
        }
    }

    /** 兼容管理端填写 {@code https://api.anthropic.com} 与 {@code .../v1} 两种 base URL。 */
    protected String buildMessagesUrl() {
        String normalized = baseUrl == null ? "" : baseUrl.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.isEmpty()) {
            throw new IllegalStateException("Anthropic base URL is empty");
        }
        if (normalized.endsWith("/v1")) {
            return normalized + "/messages";
        }
        URI uri = URI.create(normalized);
        String path = uri.getPath();
        if (path == null || path.isEmpty() || "/".equals(path)) {
            return normalized + "/v1/messages";
        }
        return normalized + "/messages";
    }

    private String buildHttpErrorMessage(int status) {
        if (status == 401 || status == 403) {
            return "Anthropic API auth failed for provider " + name() + ", check API key";
        }
        return "failed to call Anthropic messages API: HTTP " + status;
    }

    private boolean shouldRetryStatus(int status) {
        return status == 408 || status == 429 || status == 529 || status >= 500;
    }

    private void sleepBeforeRetry(int attempt, String retryAfterHeader) {
        if (retryBackoffMs <= 0 && !StringUtils.hasText(retryAfterHeader)) {
            return;
        }
        long delay = retryBackoffMs * (1L << (attempt - 1));
        double jitter = 0.8 + Math.random() * 0.4;
        delay = (long) (delay * jitter);
        Long retryAfterMs = parseRetryAfterMs(retryAfterHeader);
        if (retryAfterMs != null) {
            delay = Math.max(delay, Math.min(retryAfterMs, 30_000L));
        }
        delay = Math.min(delay, 30_000L);
        try {
            Thread.sleep(delay);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Anthropic retry interrupted", ex);
        }
    }

    private Long parseRetryAfterMs(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            long seconds = Math.max(0L, Long.parseLong(value.trim()));
            return Math.min(seconds, 86_400L) * 1000L;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private Map<String, Object> parseArguments(String rawArguments) {
        if (!StringUtils.hasText(rawArguments)) {
            return Map.of();
        }
        try {
            JsonNode node = objectMapper.readTree(rawArguments);
            if (!node.isObject()) {
                return Map.of();
            }
            Map<String, Object> parsed = objectMapper.convertValue(node, new TypeReference<>() {
            });
            return parsed == null ? Map.of() : parsed;
        } catch (Exception ex) {
            log.warn("Failed to parse tool call arguments, falling back to empty: {}",
                    summarizeBody(rawArguments));
            return Map.of();
        }
    }

    private String text(Object value) {
        if (value == null) {
            return "";
        }
        return value instanceof String string ? string : String.valueOf(value);
    }

    private String summarizeBody(String body) {
        if (!StringUtils.hasText(body)) {
            return "<empty>";
        }
        String normalized = body.replaceAll("\\s+", " ").trim();
        return normalized.length() <= MAX_ERROR_BODY
                ? normalized
                : normalized.substring(0, MAX_ERROR_BODY) + "...";
    }
}
