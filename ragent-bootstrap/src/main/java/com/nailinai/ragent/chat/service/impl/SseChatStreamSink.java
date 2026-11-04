package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.chat.service.ChatStreamSink;
import com.nailinai.ragent.framework.util.JsonUtils;
import com.nailinai.ragent.observability.SseMetrics;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 现有前端 SSE 协议的 sink：保持事件名与 JSON 序列化不变。
 *
 * <p>心跳线程与业务线程会并发调用 {@link #send}，而 {@code SseEmitter.send} 不是线程安全的；
 * 以 emitter 实例作为每条流的专用锁，保证帧不交叉。</p>
 */
public class SseChatStreamSink implements ChatStreamSink {

    private static final Set<String> FIRST_TOKEN_EVENTS = Set.of("message", "thinking", "clarify");

    private final SseEmitter emitter;
    private final SseMetrics metrics;
    private final long startedNanos = System.nanoTime();
    private final AtomicBoolean firstTokenRecorded = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile Runnable disconnectCallback = () -> {
    };

    public SseChatStreamSink(SseEmitter emitter) {
        this(emitter, null);
    }

    public SseChatStreamSink(SseEmitter emitter, SseMetrics metrics) {
        this.emitter = emitter;
        this.metrics = metrics;
        if (metrics != null) {
            metrics.streamOpened();
        }
        emitter.onCompletion(this::notifyDisconnect);
        emitter.onTimeout(this::notifyDisconnect);
        emitter.onError(ex -> notifyDisconnect());
    }

    @Override
    public boolean send(String eventName, Object payload) {
        synchronized (emitter) {
            try {
                emitter.send(SseEmitter.event()
                        .name(eventName)
                        .data(JsonUtils.toJson(payload)));
                recordFirstToken(eventName);
                return true;
            } catch (IOException | IllegalStateException ex) {
                if (metrics != null) {
                    metrics.sendFailure(eventName);
                }
                return false;
            }
        }
    }

    @Override
    public void complete() {
        closeWith("completed");
        emitter.complete();
    }

    @Override
    public void completeWithError(Throwable error) {
        closeWith("error");
        emitter.completeWithError(error);
    }

    @Override
    public void onDisconnect(Runnable callback) {
        if (callback != null) {
            this.disconnectCallback = callback;
        }
    }

    private void notifyDisconnect() {
        closeWith("disconnect");
        disconnectCallback.run();
    }

    private void recordFirstToken(String eventName) {
        if (metrics == null || !FIRST_TOKEN_EVENTS.contains(eventName)) {
            return;
        }
        if (firstTokenRecorded.compareAndSet(false, true)) {
            metrics.firstToken(startedNanos);
        }
    }

    private void closeWith(String result) {
        if (closed.compareAndSet(false, true) && metrics != null) {
            metrics.streamClosed(result);
        }
    }
}