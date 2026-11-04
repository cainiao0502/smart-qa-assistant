package com.nailinai.ragent.chat.service;

/**
 * 聊天流式输出目标。
 *
 * <p>把「事件产生」与「传输协议」解耦：前端 SSE 走 {@code SseChatStreamSink}，
 * OpenAI 兼容接口走 {@code OpenAiChatStreamSink}。业务层只负责按名称发送事件，
 * 由 sink 决定如何编码。</p>
 */
public interface ChatStreamSink {

    /**
     * 发送一个命名事件。
     *
     * @return false 表示连接已断开，调用方应停止后续输出
     */
    boolean send(String eventName, Object payload);

    void complete();

    void completeWithError(Throwable error);

    /** 注册客户端断开/超时/错误时的回调（用于取消 Agent 循环）。 */
    void onDisconnect(Runnable callback);
}