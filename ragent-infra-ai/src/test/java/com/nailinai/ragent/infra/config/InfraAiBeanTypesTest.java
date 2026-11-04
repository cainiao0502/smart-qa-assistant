package com.nailinai.ragent.infra.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nailinai.ragent.infra.chat.ChatClient;
import com.nailinai.ragent.infra.embedding.EmbeddingClient;
import com.nailinai.ragent.infra.router.EmbeddingRouter;
import com.nailinai.ragent.infra.router.ModelRouter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 锁定 chatClient / embeddingClient 的 Bean 类型边界。
 *
 * <p>{@link ModelRouter} 同时实现两个接口，如果 chatClient 的 @Bean 返回具体
 * ModelRouter 类型，Spring 会把它同时视为 EmbeddingClient 候选，导致
 * embeddingClient 不再装配、按 ChatClient 注入时反而拿到 embedding 路由。
 * C3 曾踩过该回归，这里用上下文测试钉住。</p>
 */
class InfraAiBeanTypesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(InfraAiAutoConfiguration.class)
            .withBean(ObjectMapper.class, ObjectMapper::new)
            .withPropertyValues(
                    "ai.chat.candidates[0].provider=chat-provider",
                    "ai.chat.candidates[0].base-url=http://127.0.0.1:19090/v1",
                    "ai.chat.candidates[0].api-key=chat-key",
                    "ai.chat.candidates[0].model=chat-model",
                    "ai.embedding.candidates[0].provider=embedding-provider",
                    "ai.embedding.candidates[0].base-url=http://127.0.0.1:19090/v1",
                    "ai.embedding.candidates[0].api-key=embedding-key",
                    "ai.embedding.candidates[0].model=embedding-model"
            );

    @Test
    @DisplayName("chatClient 与 embeddingClient 各自装配，按接口注入不串味")
    void chatAndEmbeddingBeansStayDistinct() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(ChatClient.class);
            assertThat(context).hasSingleBean(EmbeddingClient.class);
            assertThat(context.getBean(ChatClient.class)).isInstanceOf(ModelRouter.class);
            assertThat(context.getBean(EmbeddingClient.class)).isInstanceOf(EmbeddingRouter.class);
            assertThat(context.getBean(ChatClient.class)).isNotSameAs(context.getBean(EmbeddingClient.class));
        });
    }
}