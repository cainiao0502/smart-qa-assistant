package com.nailinai.ragent.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Data
public class ChatRequest {

    private Long kbId;

    /** 可选多知识库列表；非空时优先，空时回退单个 kbId。 */
    private List<Long> kbIds;

    @NotBlank(message = "sessionId is required")
    private String sessionId;

    @NotBlank(message = "question is required")
    private String question;

    @Min(value = 1, message = "topK must be greater than 0")
    private Integer topK;

    @DecimalMin(value = "0.0", message = "scoreThreshold must be between 0 and 1")
    @DecimalMax(value = "1.0", message = "scoreThreshold must be between 0 and 1")
    private Double scoreThreshold;

    private List<Long> documentIds;

    private List<String> fileTypes;

    private String documentNameKeyword;

    private List<String> skillNames;

    private Boolean agentEnabled;

    /**
     * 解析本次生效的知识库 ID 列表（保序去重，兼容旧单值 {@code kbId} 与新多值 {@code kbIds}）。
     */
    @JsonIgnore
    public List<Long> resolvedKbIds() {
        Set<Long> resolved = new LinkedHashSet<>();
        if (kbIds != null) {
            for (Long id : kbIds) {
                if (id != null) {
                    resolved.add(id);
                }
            }
        }
        if (resolved.isEmpty() && kbId != null) {
            resolved.add(kbId);
        }
        return resolved.isEmpty() ? List.of() : List.copyOf(resolved);
    }

    /** 兼容单库落库列（会话消息 / 运行记录主 kb_id）。 */
    @JsonIgnore
    public Long primaryKbId() {
        if (kbId != null) {
            return kbId;
        }
        List<Long> ids = resolvedKbIds();
        return ids.isEmpty() ? null : ids.get(0);
    }
}
