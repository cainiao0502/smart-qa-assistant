package com.nailinai.ragent.infra.chat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ContextLengthErrorsTest {

    @Test
    @DisplayName("OpenAI 风格 context_length_exceeded：识别为超长")
    void openAiStyle_shouldMatch() {
        assertThat(ContextLengthErrors.isContextLengthError(400,
                "{\"error\":{\"message\":\"This model's maximum context length is 8192 tokens\",\"code\":\"context_length_exceeded\"}}"))
                .isTrue();
    }

    @Test
    @DisplayName("中文供应商文案：识别为超长")
    void chineseStyle_shouldMatch() {
        assertThat(ContextLengthErrors.isContextLengthError(400, "{\"message\":\"输入超过最大上下文长度\"}"))
                .isTrue();
    }

    @Test
    @DisplayName("非 400/413/422：不按超长处理")
    void nonRequestErrorStatus_shouldNotMatch() {
        assertThat(ContextLengthErrors.isContextLengthError(500, "maximum context length exceeded")).isFalse();
        assertThat(ContextLengthErrors.isContextLengthError(401, "context_length_exceeded")).isFalse();
    }

    @Test
    @DisplayName("普通 400 参数错误：不误判为超长")
    void ordinaryBadRequest_shouldNotMatch() {
        assertThat(ContextLengthErrors.isContextLengthError(400,
                "{\"error\":{\"message\":\"invalid temperature: must be <= 2\"}}"))
                .isFalse();
    }

    @Test
    @DisplayName("空 body：不误判")
    void blankBody_shouldNotMatch() {
        assertThat(ContextLengthErrors.isContextLengthError(400, " ")).isFalse();
        assertThat(ContextLengthErrors.isContextLengthError(400, null)).isFalse();
    }
}