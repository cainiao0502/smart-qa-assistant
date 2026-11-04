package com.nailinai.ragent.chat.service;

import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.AgentRunDetailResponse;
import com.nailinai.ragent.dto.response.ChatResponse;
import com.nailinai.ragent.dto.response.RetrievalResult;
import com.nailinai.ragent.dto.response.SessionSummaryResponse;
import com.nailinai.ragent.entity.ChatMessage;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

public interface ChatService {

    ChatResponse chat(ChatRequest request);

    void streamChat(ChatRequest request, SseEmitter emitter);

    /**
     * 流式聊天的传输无关入口：前端 SSE 与 OpenAI 兼容接口共用同一套事件产生逻辑。
     */
    void streamChat(ChatRequest request, ChatStreamSink sink);

    List<ChatMessage> getSessionMessages(String sessionId);

    List<SessionSummaryResponse> listSessions();

    void deleteSession(String sessionId);

    AgentRunDetailResponse getRunDetail(String runId);

    /**
     * 从 checkpoint 继续一次被中断的 Agent 运行（仅 run 的所有者、且状态为 INTERRUPTED）。
     *
     * <p>恢复是幂等的：若上一次进程已保存过助手消息，只补写终态并返回既有回答，
     * 不会重复调用模型、也不会重复计费。</p>
     */
    ChatResponse resumeRun(String runId);

    /**
     * 向正在运行的 Agent 投递一条插话。
     *
     * <p>仅 run 所有者、且 run 处于 RUNNING 时可投递；消息会在下一轮 Planner
     * 决策前进入轨迹（steering 步骤）。插话不能修改 system prompt，也不能绕过工具审批。</p>
     *
     * @return true 表示已入队；false 表示没有可用的插话通道（如同步运行）
     */
    boolean steerRun(String runId, String message);

    /**
     * 提交一次工具审批决定（仅发起该次运行的用户可提交）。
     *
     * @return 是否命中了一个仍在等待、且属于当前用户的审批
     */
    boolean decideApproval(String approvalId, boolean approved);
}
