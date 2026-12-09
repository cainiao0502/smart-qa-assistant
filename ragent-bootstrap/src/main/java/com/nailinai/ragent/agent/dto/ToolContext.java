package com.nailinai.ragent.agent.dto;

import com.nailinai.ragent.agent.AgentRuntimeListener;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.entity.ChatMessage;
import com.nailinai.ragent.entity.DocumentChunk;
import lombok.Builder;
import lombok.Data;

import java.util.List;

@Data
@Builder
public class ToolContext {

    private ChatRequest request;
    private List<ChatMessage> history;
    private List<DocumentChunk> retrievedChunks;
    /** 当前 run 的 id（子代理据此建立 parent_run_id 关联） */
    private String parentRunId;
    /** 最顶层 run 的 id（跨层共享，便于把整棵子代理树归到同一会话/预算） */
    private String rootRunId;
    /** 0 = 顶层运行；子代理每深一层 +1，用于抑制无限递归 */
    private int depth;
    /** 父级运行时监听器（可选）：供子代理透传进度轨迹与人工审批交互 */
    private AgentRuntimeListener runtimeListener;
    /**
     * 本次运行的取消信号（可选）：长耗时工具与子代理据此感知用户「停止」，
     * 而不是只在步骤边界生效。
     */
    private java.util.concurrent.atomic.AtomicBoolean cancelSignal;
}
