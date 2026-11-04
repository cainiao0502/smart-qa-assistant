package com.nailinai.ragent.observability;

import com.nailinai.ragent.mapper.DocumentTaskMapper;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * 文档入库 outbox 队列深度。
 *
 * <p>Prometheus 抓取时直接查库会让 scrape 受 DB 抖动影响；这里用定时刷新 +
 * 内存 gauge，查询失败保留上次值。</p>
 */
@Component
public class DocumentTaskMetrics {

    private static final Logger log = LoggerFactory.getLogger(DocumentTaskMetrics.class);

    private final DocumentTaskMapper documentTaskMapper;
    private final int maxAttempts;
    private final AtomicInteger queueDepth = new AtomicInteger();

    public DocumentTaskMetrics(DocumentTaskMapper documentTaskMapper,
                               MeterRegistry meterRegistry,
                               @Value("${app.document.worker.max-attempts:3}") int maxAttempts) {
        this.documentTaskMapper = documentTaskMapper;
        this.maxAttempts = Math.max(1, maxAttempts);
        Gauge.builder("ragent.document.queue.depth", queueDepth, AtomicInteger::get)
                .description("Claimable document ingestion tasks")
                .register(meterRegistry);
    }

    @Scheduled(fixedDelayString = "${app.document.worker.metrics-interval-ms:5000}",
            initialDelayString = "${app.document.worker.metrics-initial-delay-ms:5000}")
    public void refresh() {
        try {
            queueDepth.set(documentTaskMapper.countClaimable(maxAttempts));
        } catch (RuntimeException ex) {
            log.warn("Failed to refresh document queue depth: {}", ex.getMessage());
        }
    }
}