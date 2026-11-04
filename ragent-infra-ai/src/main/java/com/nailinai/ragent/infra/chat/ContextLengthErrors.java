package com.nailinai.ragent.infra.chat;

import java.util.List;
import java.util.Locale;

/**
 * 识别供应商的「上下文超长」错误。
 *
 * <p>各家的文案不统一（OpenAI / MiniMax / DeepSeek 各有措辞），
 * 但都落在 400/413/422 一类的请求错误上。这里只做保守匹配：状态码先过滤，
 * 再匹配明确的长上下文短语，避免把普通的参数错误误判成超长。</p>
 */
public final class ContextLengthErrors {

    private static final List<String> PHRASES = List.of(
            "context_length_exceeded",
            "maximum context length",
            "context length",
            "too many tokens",
            "prompt is too long",
            "input is too long",
            "reduce the length",
            "maximum number of tokens",
            "token limit",
            "exceeds the maximum",
            "超过最大上下文",
            "上下文长度",
            "超出上下文"
    );

    private ContextLengthErrors() {
    }

    public static boolean isContextLengthError(int statusCode, String responseBody) {
        if (statusCode != 400 && statusCode != 413 && statusCode != 422) {
            return false;
        }
        if (responseBody == null || responseBody.isBlank()) {
            return false;
        }
        String normalized = responseBody.toLowerCase(Locale.ROOT);
        return PHRASES.stream().anyMatch(normalized::contains);
    }
}