package com.nailinai.ragent.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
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

    /** 旧版兼容字段；普通聊天忽略，由管理员检索配置决定。内部调试/评估可显式设置。 */
    private Integer topK;

    /** 旧版兼容字段；普通聊天忽略，由管理员检索配置决定。内部调试/评估可显式设置。 */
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
