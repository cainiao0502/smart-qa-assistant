package com.nailinai.ragent.agent.dto;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@Builder
public class AgentRun {

    private String runId;
    private String sessionId;
    private Long kbId;
    private String userGoal;
    private String status;
    private String finalAnswer;
    /** 归属用户（创建 run 时从 UserIdHolder 读取），run 详情接口据此校验归属 */
    private Long ownerUserId;
    /** 与 OTel trace 关联：RunDetail 可据此跳转 Grafana/Tempo/Langfuse */
    private String traceId;
    /** 子代理运行时指向父 run；顶层运行为 null */
    private String parentRunId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
