package com.nailinai.ragent.infra.observability;

import com.nailinai.ragent.infra.router.ModelHealthStore;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 模型熔断状态 gauge。按 provider 维度的状态通过管理端 health 查看；
 * Prometheus 侧只需要低基数的打开/半开数量。
 */
@Component
public class ModelHealthMetrics {

    public ModelHealthMetrics(ModelHealthStore healthStore, ObjectProvider<MeterRegistry> registryProvider) {
        MeterRegistry registry = registryProvider.getIfAvailable();
        if (registry == null) {
            return;
        }
        Gauge.builder("ragent.model.circuit.open", healthStore, ModelHealthStore::openCount)
                .description("Number of model providers with open circuit")
                .register(registry);
        Gauge.builder("ragent.model.circuit.half_open", healthStore, ModelHealthStore::halfOpenCount)
                .description("Number of model providers in half-open state")
                .register(registry);
    }
}