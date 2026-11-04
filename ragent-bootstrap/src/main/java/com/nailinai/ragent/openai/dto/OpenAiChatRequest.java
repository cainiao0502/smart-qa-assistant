package com.nailinai.ragent.openai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * OpenAI Chat Completions 请求的最小兼容子集。
 *
 * <p>采样参数（temperature/top_p/max_tokens 等）暂不支持，会被 Jackson 忽略；
 * 通过 {@code ragent} 扩展传 KB/检索参数。</p>
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class OpenAiChatRequest {

    private String model;
    private List<Message> messages;
    private Boolean stream;

    @JsonProperty("stream_options")
    private StreamOptions streamOptions;

    /** 非标准扩展：KB、会话、检索参数 */
    private RagentOptions ragent;

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Message {
        private String role;
        /** String 或 [{type:"text",text:"..."}] */
        private Object content;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class StreamOptions {
        @JsonProperty("include_usage")
        private Boolean includeUsage;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class RagentOptions {
        @JsonProperty("session_id")
        private String sessionId;
        @JsonProperty("kb_id")
        private Long kbId;
        @JsonProperty("top_k")
        private Integer topK;
        @JsonProperty("score_threshold")
        private Double scoreThreshold;
        @JsonProperty("agent_enabled")
        private Boolean agentEnabled;
        @JsonProperty("document_ids")
        private List<Long> documentIds;
        @JsonProperty("file_types")
        private List<String> fileTypes;
    }
}