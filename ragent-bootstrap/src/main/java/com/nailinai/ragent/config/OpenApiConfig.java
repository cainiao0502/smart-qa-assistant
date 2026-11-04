package com.nailinai.ragent.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 3 文档与 Swagger UI。
 *
 * <p>分两组：</p>
 * <ul>
 *   <li>{@code public-v1}：面向 OpenAI SDK/第三方客户端的 {@code /v1/**}，使用 API Key；</li>
 *   <li>{@code internal-api}：前端使用的 {@code /api/**}，使用 sa-token Bearer。</li>
 * </ul>
 *
 * <p>Swagger UI 本身没有鉴权，生产环境应通过 {@code APP_OPENAPI_ENABLED=false} 关闭。</p>
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI ragentOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("RAGent API")
                        .version("1.0.0")
                        .description("""
                                RAG / Agent 服务接口。

                                - `/api/**`：前端与内部调用，使用 sa-token Bearer Token。
                                - `/v1/**`：OpenAI 兼容接口，使用 `Authorization: Bearer sk-rag-...`。
                                - SSE 流式事件协议（thinking/message/agent_step/done 等）以 API.md 为准。
                                """))
                .components(new Components()
                        .addSecuritySchemes("bearerAuth", new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("sa-token")
                                .description("登录接口返回的 sa-token，请求头格式：Authorization: Bearer <token>"))
                        .addSecuritySchemes("apiKeyAuth", new SecurityScheme()
                                .type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER)
                                .name("Authorization")
                                .description("API Key，请求头格式：Authorization: Bearer sk-rag-...")));
    }

    @Bean
    public GroupedOpenApi publicV1Api() {
        return GroupedOpenApi.builder()
                .group("public-v1")
                .pathsToMatch("/v1/**")
                .build();
    }

    @Bean
    public GroupedOpenApi internalApi() {
        return GroupedOpenApi.builder()
                .group("internal-api")
                .pathsToMatch("/api/**")
                .build();
    }
}