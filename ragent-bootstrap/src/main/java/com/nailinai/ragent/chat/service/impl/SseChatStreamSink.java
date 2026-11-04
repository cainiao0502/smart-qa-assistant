package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.chat.service.ChatStreamSink;
import com.nailinai.ragent.framework.util.JsonUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;

/**
 * 现有前端 SSE 协议的 sink：保持事件名与 JSON 序列化不变。
 *
 * <p>心跳线程与业务线程会并发调用 {@link #send}，而 {@code SseEmitter.send} 不是线程安全的；
 * 以 emitter 实例作为每条流的专用锁，保证帧不交叉。</p>
 */
public class SseChatStreamSink implements ChatStreamSink {

    private final SseEmitter emitter;
    private volatile Runnable disconnectCallback = () -> {
    };

    public SseChatStreamSink(SseEmitter emitter) {
        this.emitter = emitter;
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
                return true;
            } catch (IOException | IllegalStateException ex) {
                return false;
            }
        }
    }

    @Override
    public void complete() {
        emitter.complete();
    }

    @Override
    public void completeWithError(Throwable error) {
        emitter.completeWithError(error);
    }

    @Override
    public void onDisconnect(Runnable callback) {
        if (callback != null) {
            this.disconnectCallback = callback;
        }
    }

    private void notifyDisconnect() {
        disconnectCallback.run();
    }
}