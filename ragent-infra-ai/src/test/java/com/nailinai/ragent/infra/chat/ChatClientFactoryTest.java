package com.nailinai.ragent.infra.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.infra.config.AiProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 协议分派：只有显式 ANTHROPIC 才走 Anthropic 客户端，其余一律按 OpenAI 兼容处理。 */
class ChatClientFactoryTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    @DisplayName("protocol=ANTHROPIC 构造 AnthropicChatClient")
    void anthropicProtocol() {
        AiProperties properties = new AiProperties();
        AiProperties.Candidate candidate = candidate();
        candidate.setProtocol("anthropic");

        ChatClient client = ChatClientFactory.create(candidate, properties, MAPPER);

        assertThat(client).isInstanceOf(AnthropicChatClient.class);
        assertThat(client.model()).isEqualTo("model-x");
        assertThat(client.name()).isEqualTo("provider-x");
    }

    @Test
    @DisplayName("未配置或 OPENAI 协议保持 OpenAICompatibleChatClient")
    void defaultProtocol() {
        AiProperties properties = new AiProperties();
        AiProperties.Candidate candidate = candidate();

        assertThat(ChatClientFactory.create(candidate, properties, MAPPER))
                .isInstanceOf(OpenAICompatibleChatClient.class);
        candidate.setProtocol("OPENAI");
        assertThat(ChatClientFactory.create(candidate, properties, MAPPER))
                .isInstanceOf(OpenAICompatibleChatClient.class);
    }

    private AiProperties.Candidate candidate() {
        AiProperties.Candidate candidate = new AiProperties.Candidate();
        candidate.setProvider("provider-x");
        candidate.setBaseUrl("https://api.example.com/v1");
        candidate.setApiKey("sk-test");
        candidate.setModel("model-x");
        return candidate;
    }
}
