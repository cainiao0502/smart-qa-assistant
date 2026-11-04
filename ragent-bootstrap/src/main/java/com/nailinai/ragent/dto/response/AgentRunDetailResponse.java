package com.nailinai.ragent.dto.response;

import com.nailinai.ragent.agent.dto.AgentStep;
import com.nailinai.ragent.agent.dto.AgentPlanItem;
import com.nailinai.ragent.agent.dto.RunUsage;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
public class AgentRunDetailResponse {

    private String runId;
    private String sessionId;
    private Long kbId;
    private String userGoal;
    private String status;
    private String finalAnswer;
    /** 归属用户：非 NULL 时 run 详情接口直接据此校验；NULL（历史数据）回退会话消息校验 */
    private Long ownerUserId;
    /** OTel trace id：前端 RunDetail 可据此跳转 Grafana/Tempo/Langfuse */
    private String traceId;
    /** 子代理运行指向父 run；顶层为 null */
    private String parentRunId;
    private List<AgentPlanItem> agentPlan;
    private String currentActionKey;
    private List<String> completedTaskKeys;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private List<AgentStep> steps;
    /** 运行成本与耗时（与 SSE done.usage 同口径），供 RunDetail / Agent 轨迹评估读取 */
    private RunUsage usage;
}
