package com.nailinai.ragent.agent;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 启动恢复策略测试：单实例全量标记，多实例只标记心跳超时的 run。
 */
@ExtendWith(MockitoExtension.class)
class AgentRunRecoveryRunnerTest {

    @Mock
    private AgentRunStore agentRunStore;

    @Test
    @DisplayName("单实例启动：所有遗留 RUNNING 直接标记 INTERRUPTED，保证重启后可恢复")
    void singleInstance_shouldMarkAllRunningInterrupted() {
        when(agentRunStore.markAllRunningInterrupted()).thenReturn(3);

        new AgentRunRecoveryRunner(agentRunStore, true, 5).run(null);

        verify(agentRunStore).markAllRunningInterrupted();
        verify(agentRunStore, never()).markStaleRunsInterrupted(any());
    }

    @Test
    @DisplayName("多实例启动：只标记心跳超时的 run，不误伤其他实例仍在执行的任务")
    void multiInstance_shouldOnlyMarkStaleRuns() {
        when(agentRunStore.markStaleRunsInterrupted(Duration.ofMinutes(5))).thenReturn(1);

        new AgentRunRecoveryRunner(agentRunStore, false, 5).run(null);

        verify(agentRunStore).markStaleRunsInterrupted(Duration.ofMinutes(5));
        verify(agentRunStore, never()).markAllRunningInterrupted();
    }

    @Test
    @DisplayName("恢复扫描失败不阻断应用启动")
    void recoveryFailure_shouldNotBreakStartup() {
        when(agentRunStore.markAllRunningInterrupted()).thenThrow(new RuntimeException("db down"));

        new AgentRunRecoveryRunner(agentRunStore, true, 5).run(null);
    }
}