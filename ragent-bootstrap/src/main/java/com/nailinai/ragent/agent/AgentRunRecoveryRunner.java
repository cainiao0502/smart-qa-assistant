package com.nailinai.ragent.agent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 启动时把「上一个进程遗留的 RUNNING run」标记为 INTERRUPTED。
 *
 * <p>背景：进程被 kill -9 或崩溃时，agent_run.status 会永远停在 RUNNING。
 * 这些 run 既不会继续执行，也无法被恢复接口识别。启动扫描负责把状态改写成
 * INTERRUPTED——checkpoint（state_json）保留，用户可在 RunDetail 里手动继续。
 *
 * <p>两种模式：
 * <ul>
 *   <li><b>单实例（默认）</b>：新 JVM 里不可能还有本进程的 RUNNING run，启动时直接全量标记。
 *       本项目的默认部署就是单实例（app.lock.mode=local），全量标记能保证「重启后立即可恢复」。</li>
 *   <li><b>多实例</b>：只标记心跳超时的 run，避免把其他实例仍在执行的 run 误判为中断。
 *       通过 {@code app.agent.checkpoint.single-instance=false} 开启。</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "app.agent.checkpoint.enabled", havingValue = "true", matchIfMissing = true)
public class AgentRunRecoveryRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AgentRunRecoveryRunner.class);

    private final AgentRunStore agentRunStore;
    private final boolean singleInstance;
    private final long staleMinutes;

    public AgentRunRecoveryRunner(AgentRunStore agentRunStore,
                                  @Value("${app.agent.checkpoint.single-instance:true}") boolean singleInstance,
                                  @Value("${app.agent.checkpoint.stale-minutes:5}") long staleMinutes) {
        this.agentRunStore = agentRunStore;
        this.singleInstance = singleInstance;
        this.staleMinutes = Math.max(1L, staleMinutes);
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            int interrupted = singleInstance
                    ? agentRunStore.markAllRunningInterrupted()
                    : agentRunStore.markStaleRunsInterrupted(Duration.ofMinutes(staleMinutes));
            if (interrupted > 0) {
                log.warn("Marked {} RUNNING agent run(s) as INTERRUPTED on startup (singleInstance={}, staleMinutes={}); "
                                + "they can be resumed via POST /api/chat/runs/{runId}/resume",
                        interrupted, singleInstance, staleMinutes);
            }
        } catch (Exception exception) {
            // 恢复扫描失败不能阻断应用启动：最坏情况只是旧 run 暂时不可恢复。
            log.warn("Failed to mark stale agent runs as INTERRUPTED: {}", exception.getMessage());
        }
    }
}