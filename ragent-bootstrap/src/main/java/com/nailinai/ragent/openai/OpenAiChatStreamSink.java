package com.nailinai.ragent.openai;

import com.nailinai.ragent.agent.dto.RunUsage;
import com.nailinai.ragent.chat.service.ChatStreamSink;
import com.nailinai.ragent.dto.response.ChatResponse;
import com.nailinai.ragent.framework.util.JsonUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 把内部命名事件映射为 OpenAI `chat.completion.chunk`。
 *
 * <p>映射规则：message→content、thinking→reasoning_content、clarify→content、
 * done→finish_reason+usage+x_ragent；agent_step/tool_result/ping 等内部事件对
 * OpenAI 客户端不可见。最终 chunk 与 `[DONE]` 各只发一次（断开/异常路径也收敛）。</p>
 */
public class OpenAiChatStreamSink implements ChatStreamSink {

    private static final Logger log = LoggerFactory.getLogger(OpenAiChatStreamSink.class);

    private final SseEmitter emitter;
    private final String completionId;
    private final String requestedModel;
    private final OpenAiRequestMapper.MappedRequest mapped;
    private final boolean includeUsage;
    private final long created;

    private final AtomicBoolean started = new AtomicBoolean(false);
    private final AtomicBoolean contentSent = new AtomicBoolean(false);
    private final AtomicBoolean finished = new AtomicBoolean(false);
    private volatile Runnable disconnectCallback = () -> {
    };

    public OpenAiChatStreamSink(SseEmitter emitter, String completionId, String requestedModel,
                                OpenAiRequestMapper.MappedRequest mapped, boolean includeUsage) {
        this.emitter = emitter;
        this.completionId = completionId;
        this.requestedModel = requestedModel;
        this.mapped = mapped;
        this.includeUsage = includeUsage;
        this.created = OpenAiResponseMapper.nowSeconds();
        emitter.onCompletion(this::notifyDisconnect);
        emitter.onTimeout(this::notifyDisconnect);
        emitter.onError(ex -> notifyDisconnect());
    }

    @Override
    public boolean send(String eventName, Object payload) {
        try {
            switch (eventName) {
                case "message" -> sendContent(deltaText(payload, "delta"));
                case "thinking" -> sendReasoning(deltaText(payload, "delta"));
                case "clarify" -> {
                    if (payload instanceof Map<?, ?> map && map.get("clarification") != null) {
                        sendContent(String.valueOf(map.get("clarification")));
                    }
                }
                case "done" -> finish(payload instanceof ChatResponse response ? response : null);
                case "error" -> fail(errorMessage(payload));
                default -> {
                    // run_status / agent_step / tool_result / references / ping：对 OpenAI 客户端不可见
                }
            }
            return true;
        } catch (IOException | IllegalStateException ex) {
            notifyDisconnect();
            return false;
        }
    }

    @Override
    public void complete() {
        try {
            if (finished.compareAndSet(false, true)) {
                ensureStarted();
                writeChunk(finishChoice());
                writeDone();
            }
            emitter.complete();
        } catch (IOException | IllegalStateException ex) {
            log.debug("OpenAI stream complete failed: {}", ex.getMessage());
            emitter.completeWithError(ex);
        }
    }

    @Override
    public void completeWithError(Throwable error) {
        try {
            if (finished.compareAndSet(false, true)) {
                writeError("Internal server error", "server_error", "internal_error");
                writeDone();
            }
            emitter.complete();
        } catch (IOException | IllegalStateException ex) {
            emitter.completeWithError(error);
        }
    }

    @Override
    public void onDisconnect(Runnable callback) {
        if (callback != null) {
            this.disconnectCallback = callback;
        }
    }

    private void finish(ChatResponse response) throws IOException {
        if (!finished.compareAndSet(false, true)) {
            return;
        }
        ensureStarted();
        if (!contentSent.get() && response != null && response.getAnswer() != null
                && !response.getAnswer().isBlank()) {
            writeChunk(contentChoice(response.getAnswer()));
        }
        writeChunk(finishChoice(response));
        if (includeUsage && response != null) {
            writeChunk(usageChunk(response.getUsage()));
        }
        writeDone();
    }

    private void fail(String message) throws IOException {
        if (!finished.compareAndSet(false, true)) {
            return;
        }
        writeError(message == null ? "stream chat failed" : message,
                "server_error", "stream_error");
        writeDone();
    }

    private void sendContent(String text) throws IOException {
        if (text == null || text.isEmpty() || finished.get()) {
            return;
        }
        ensureStarted();
        contentSent.set(true);
        writeChunk(contentChoice(text));
    }

    private void sendReasoning(String text) throws IOException {
        if (text == null || text.isEmpty() || finished.get()) {
            return;
        }
        ensureStarted();
        Map<String, Object> delta = new LinkedHashMap<>();
        delta.put("reasoning_content", text);
        writeChunk(chunk(delta, null));
    }

    private void ensureStarted() throws IOException {
        if (started.compareAndSet(false, true)) {
            Map<String, Object> delta = new LinkedHashMap<>();
            delta.put("role", "assistant");
            writeChunk(chunk(delta, null));
        }
    }

    private Map<String, Object> contentChoice(String text) {
        Map<String, Object> delta = new LinkedHashMap<>();
        delta.put("content", text);
        return chunk(delta, null);
    }

    private Map<String, Object> finishChoice() {
        return finishChoice(null);
    }

    private Map<String, Object> finishChoice(ChatResponse response) {
        Map<String, Object> chunk = chunk(new LinkedHashMap<>(), "stop");
        if (response != null) {
            chunk.put("x_ragent", OpenAiResponseMapper.ragentMeta(response, mapped));
        }
        return chunk;
    }

    private Map<String, Object> usageChunk(RunUsage usage) {
        Map<String, Object> chunk = baseChunk();
        chunk.put("choices", List.of());
        chunk.put("usage", OpenAiResponseMapper.usage(usage));
        return chunk;
    }

    private Map<String, Object> chunk(Map<String, Object> delta, String finishReason) {
        Map<String, Object> choice = new LinkedHashMap<>();
        choice.put("index", 0);
        choice.put("delta", delta);
        choice.put("finish_reason", finishReason);
        Map<String, Object> chunk = baseChunk();
        chunk.put("choices", List.of(choice));
        return chunk;
    }

    private Map<String, Object> baseChunk() {
        Map<String, Object> chunk = new LinkedHashMap<>();
        chunk.put("id", completionId);
        chunk.put("object", "chat.completion.chunk");
        chunk.put("created", created);
        chunk.put("model", requestedModel);
        return chunk;
    }

    private void writeChunk(Map<String, Object> chunk) throws IOException {
        writeData(chunk);
    }

    private void writeError(String message, String type, String code) throws IOException {
        writeData(OpenAiErrors.body(message, type, code));
    }

    private void writeDone() throws IOException {
        synchronized (emitter) {
            emitter.send(SseEmitter.event().data("[DONE]"));
        }
    }

    private void writeData(Object data) throws IOException {
        synchronized (emitter) {
            emitter.send(SseEmitter.event().data(JsonUtils.toJson(data)));
        }
    }

    private static String deltaText(Object payload, String key) {
        if (payload instanceof Map<?, ?> map && map.get(key) != null) {
            return String.valueOf(map.get(key));
        }
        return null;
    }

    private static String errorMessage(Object payload) {
        if (payload instanceof Map<?, ?> map && map.get("message") != null) {
            return String.valueOf(map.get("message"));
        }
        return "stream chat failed";
    }

    private void notifyDisconnect() {
        disconnectCallback.run();
    }
}