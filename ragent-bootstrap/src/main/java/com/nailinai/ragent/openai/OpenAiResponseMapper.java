package com.nailinai.ragent.openai;

import com.nailinai.ragent.agent.dto.RunUsage;
import com.nailinai.ragent.dto.response.ChatResponse;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 内部 {@link ChatResponse} → OpenAI `chat.completion`。
 *
 * <p>标准字段保持 OpenAI 形状；RAG 的 runId/引用/traceId 放在非标准
 * {@code x_ragent} 扩展里，不污染标准客户端。</p>
 */
public final class OpenAiResponseMapper {

    private OpenAiResponseMapper() {
    }

    public static Map<String, Object> completion(String completionId, String model,
                                                 ChatResponse response,
                                                 OpenAiRequestMapper.MappedRequest mapped) {
        String content = response == null ? "" : response.getAnswer();
        if (content == null && response != null && response.getClarification() != null) {
            content = response.getClarification();
        }
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "assistant");
        message.put("content", content == null ? "" : content);

        Map<String, Object> choice = new LinkedHashMap<>();
        choice.put("index", 0);
        choice.put("message", message);
        choice.put("finish_reason", "stop");

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("id", completionId);
        root.put("object", "chat.completion");
        root.put("created", nowSeconds());
        root.put("model", model);
        root.put("choices", List.of(choice));
        root.put("usage", usage(response == null ? null : response.getUsage()));
        root.put("x_ragent", ragentMeta(response, mapped));
        return root;
    }

    public static Map<String, Object> usage(RunUsage usage) {
        int prompt = usage == null ? 0 : usage.inputTokens();
        int completion = usage == null ? 0 : usage.outputTokens();
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("prompt_tokens", prompt);
        map.put("completion_tokens", completion);
        map.put("total_tokens", prompt + completion);
        return map;
    }

    public static Map<String, Object> ragentMeta(ChatResponse response, OpenAiRequestMapper.MappedRequest mapped) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("session_id", mapped.sessionId());
        meta.put("resolved_model", mapped.resolvedModel());
        if (response != null) {
            meta.put("run_id", response.getRunId());
            meta.put("trace_id", response.getTraceId());
            meta.put("references", response.getReferences() == null ? List.of() : response.getReferences());
        }
        return meta;
    }

    public static String newCompletionId() {
        return "chatcmpl-" + UUID.randomUUID().toString().replace("-", "");
    }

    public static long nowSeconds() {
        return System.currentTimeMillis() / 1000L;
    }
}