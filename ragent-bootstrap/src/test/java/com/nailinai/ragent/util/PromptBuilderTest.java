package com.nailinai.ragent.util;

import com.nailinai.ragent.prompt.PromptTemplateKeys;
import com.nailinai.ragent.prompt.PromptTemplateService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PromptBuilderTest {

    @Test
    @DisplayName("无配置服务时使用默认模板，渲染结构与旧行为一致")
    void defaultsWhenServiceMissing() {
        PromptBuilder builder = new PromptBuilder();

        String prompt = builder.renderFromParts("问题", "user: 历史", "切片正文",
                null, "文档目录", null, true);

        assertThat(prompt).contains(builder.knowledgeBaseSystemPrompt());
        assertThat(prompt).contains("Question:\n问题");
        assertThat(prompt).contains("Recent conversation:\nuser: 历史");
        assertThat(prompt).contains("Knowledge context:\n切片正文");
        assertThat(prompt).contains("Knowledge base document catalog:\n文档目录");
    }

    @Test
    @DisplayName("非知识库模式使用 direct user 模板")
    void directModeTemplate() {
        PromptBuilder builder = new PromptBuilder();

        String prompt = builder.renderFromParts("问题", "user: 历史", "",
                null, null, null, false);

        assertThat(prompt).contains(builder.generalAssistantSystemPrompt());
        assertThat(prompt).contains("Question:\n问题");
        assertThat(prompt).doesNotContain("Knowledge context:");
    }

    @Test
    @DisplayName("配置服务返回自定义模板时优先使用，占位符替换不回归")
    void customTemplatesOverrideDefaults() {
        PromptTemplateService service = mock(PromptTemplateService.class);
        when(service.get(PromptTemplateKeys.CHAT_RAG_SYSTEM)).thenReturn("SYS");
        when(service.get(PromptTemplateKeys.CHAT_RAG_USER))
                .thenReturn("Q={{question}}|H={{history}}|C={{context}}|D={{document_catalog}}");
        PromptBuilder builder = new PromptBuilder();
        builder.setPromptTemplateService(service);

        String prompt = builder.renderFromParts("问题", "历史", "上下文",
                null, "目录", null, true);

        assertThat(prompt).isEqualTo("SYS\n\nQ=问题|H=历史|C=上下文|D=目录");
        verify(service).get(PromptTemplateKeys.CHAT_RAG_SYSTEM);
    }

    @Test
    @DisplayName("工具上下文与 Skill 上下文仍追加在用户消息尾部")
    void supplementalAndSkillContextAppended() {
        PromptBuilder builder = new PromptBuilder();

        String prompt = builder.renderFromParts("问题", "", "上下文",
                "<tool_output>工具数据</tool_output>", "", "技能说明", true);

        assertThat(prompt).contains("Supplemental tool context:");
        assertThat(prompt).contains("<tool_output>工具数据</tool_output>");
        assertThat(prompt).contains("Selected skills:");
        assertThat(prompt).contains("技能说明");
    }
}