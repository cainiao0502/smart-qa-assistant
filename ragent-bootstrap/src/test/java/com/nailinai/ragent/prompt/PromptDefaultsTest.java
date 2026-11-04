package com.nailinai.ragent.prompt;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class PromptDefaultsTest {

    @Test
    @DisplayName("每个白名单 key 都有非空默认模板")
    void everyKeyHasDefaultContent() {
        assertThat(PromptTemplateKeys.allKeys()).hasSize(9);
        for (PromptTemplateKeys.Spec spec : PromptTemplateKeys.all()) {
            assertThat(PromptDefaults.get(spec.key()))
                    .as("default content for %s", spec.key())
                    .isNotBlank();
        }
    }

    @Test
    @DisplayName("RAG system/user 默认值与 classpath 资源逐字节一致")
    void ragDefaultsMatchClasspathResources() throws Exception {
        assertThat(PromptDefaults.get(PromptTemplateKeys.CHAT_RAG_SYSTEM))
                .isEqualTo(new ClassPathResource("prompt/rag-system.txt")
                        .getContentAsString(StandardCharsets.UTF_8));
        assertThat(PromptDefaults.get(PromptTemplateKeys.CHAT_RAG_USER))
                .isEqualTo(new ClassPathResource("prompt/rag-user.txt")
                        .getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("默认模板满足各自的必需占位符")
    void defaultsSatisfyRequiredVariables() {
        for (PromptTemplateKeys.Spec spec : PromptTemplateKeys.all()) {
            assertThat(PromptTemplateService.extractPlaceholders(PromptDefaults.get(spec.key())))
                    .as("placeholders for %s", spec.key())
                    .containsAll(spec.requiredVariables());
        }
    }
}