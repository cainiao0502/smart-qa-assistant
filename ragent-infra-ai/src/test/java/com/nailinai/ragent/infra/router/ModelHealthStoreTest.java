package com.nailinai.ragent.infra.router;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 熔断状态机的关键性质：半开期单探测、探测许可必须可归还、不同能力/模型互不影响。
 */
class ModelHealthStoreTest {

    private ModelHealthStore store;

    @BeforeEach
    void setUp() {
        store = new ModelHealthStore(Duration.ofMillis(1));
    }

    @Test
    @DisplayName("两个失败打开熔断；探测期只放行一个；中性结果归还许可")
    void halfOpen_shouldAllowSingleProbeAndReleaseOnNeutral() throws Exception {
        String key = "chat:p:m";
        assertThat(store.allowCall(key)).isTrue();
        store.markFailure(key);
        store.markFailure(key);
        assertThat(store.getState(key)).isEqualTo(ModelHealthStore.CircuitState.OPEN);

        Thread.sleep(5);
        assertThat(store.allowCall(key)).isTrue();   // 本次请求成为探测者
        assertThat(store.allowCall(key)).isFalse();  // 并发请求被拒
        store.markNeutral(key);                     // 中性结果：只归还许可，不改状态
        assertThat(store.allowCall(key)).isTrue();   // 下一个请求可以继续探测
        store.markSuccess(key);
        assertThat(store.getState(key)).isEqualTo(ModelHealthStore.CircuitState.CLOSED);
    }

    @Test
    @DisplayName("熔断按 key 隔离：一个模型故障不影响另一个")
    void circuits_shouldBeIsolatedByKey() {
        // 用默认 30s 打开时长：短路状态在断言期间不会自动转半开
        ModelHealthStore isolated = new ModelHealthStore();
        isolated.markFailure("embedding:p:emb");
        isolated.markFailure("embedding:p:emb");

        assertThat(isolated.allowCall("embedding:p:emb")).isFalse();
        assertThat(isolated.allowCall("chat:p:chat")).isTrue();
    }
}
