package com.nailinai.ragent.infra.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.infra.config.AiProperties;

/**
 * OpenAI 兼容聊天客户端的统一构造入口。
 *
 * <p>启动期（env 候选）与管理端 reload（DB 候选）共用，避免重试/超时参数在两处漂移。</p>
 */
public final class ChatClientFactory {

    private ChatClientFactory() {
    }

    public static OpenAICompatibleChatClient create(AiProperties.Candidate candidate,
                                                    AiProperties properties,
                                                    ObjectMapper objectMapper) {
        return new OpenAICompatibleChatClient(
                candidate.getProvider(),
                candidate.getBaseUrl(),
                candidate.getApiKey(),
                candidate.getModel(),
                properties.getRetry().getMaxAttempts(),
                properties.getRetry().getBackoffMs(),
                properties.getTimeout().getStreamTimeoutMs(),
                objectMapper
        );
    }
}