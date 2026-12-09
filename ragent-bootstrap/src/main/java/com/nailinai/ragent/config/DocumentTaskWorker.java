package com.nailinai.ragent.config;

import com.nailinai.ragent.chat.service.DocumentTaskService;
import com.nailinai.ragent.entity.DocumentTask;
import com.nailinai.ragent.enums.TaskStatus;
import com.nailinai.ragent.mapper.DocumentTaskMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

/**
 * 文档入库 outbox worker。
 *
 * <p>与旧 {@code @Async + DocumentTaskScheduler} 的区别：任务由数据库租约领取
 * （{@code SELECT ... FOR UPDATE SKIP LOCKED}），多实例下同一任务只会被一个 worker 拿到；
 * 每个 worker 有并发上限，执行完成/失败后释放租约，失败按指数退避写 {@code next_attempt_at}。</p>
 *
 * <p>旧的 {@link DocumentTaskScheduler} 在 worker 开启时不再加载，避免两套领取逻辑互相抢任务。</p>
 */
@Component
@ConditionalOnProperty(prefix = "app.document.worker", name = "enabled", havingValue = "true", matchIfMissing = true)
public class DocumentTaskWorker {

    private static final Logger log = LoggerFactory.getLogger(DocumentTaskWorker.class);

    private final DocumentTaskMapper documentTaskMapper;
    private final DocumentTaskService documentTaskService;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    /**
     * 租约续约调度器。任务执行时间可能超过租约（大 PDF、视觉兜底、embedding 重试），
     * 不续约的话过期租约会被另一个 worker 重新领取，同一文档并发入库。
     */
    private final java.util.concurrent.ScheduledExecutorService leaseRenewer =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "document-task-lease");
                thread.setDaemon(true);
                return thread;
            });
    private final Semaphore permits;
    private final String instanceId;
    private final long leaseSeconds;
    private final int maxAttempts;
    private final int backoffBaseSeconds;

    public DocumentTaskWorker(DocumentTaskMapper documentTaskMapper,
                              DocumentTaskService documentTaskService,
                              @Value("${app.instance.id:local}") String instanceId,
                              @Value("${app.document.worker.concurrency:2}") int concurrency,
                              @Value("${app.document.worker.lease-seconds:600}") long leaseSeconds,
                              @Value("${app.document.worker.max-attempts:3}") int maxAttempts,
                              @Value("${app.document.worker.backoff-base-seconds:30}") int backoffBaseSeconds) {
        this.documentTaskMapper = documentTaskMapper;
        this.documentTaskService = documentTaskService;
        this.instanceId = instanceId == null ? "local" : instanceId;
        this.permits = new Semaphore(Math.max(1, concurrency));
        this.leaseSeconds = Math.max(60, leaseSeconds);
        this.maxAttempts = Math.max(1, maxAttempts);
        this.backoffBaseSeconds = Math.max(1, backoffBaseSeconds);
    }

    @Scheduled(fixedDelayString = "${app.document.worker.poll-interval-ms:2000}",
            initialDelayString = "${app.document.worker.initial-delay-ms:3000}")
    public void poll() {
        // 每轮 acquire 后 availablePermits 会减少：旧写法把它当循环上界，并发 N 时实际只领 N-1 个
        while (true) {
            if (!permits.tryAcquire()) {
                return;
            }
            DocumentTask task;
            try {
                String leaseOwner = instanceId + ":" + UUID.randomUUID();
                task = documentTaskMapper.claimNext(
                        leaseOwner, LocalDateTime.now().plusSeconds(leaseSeconds), maxAttempts);
                if (task == null) {
                    permits.release();
                    return;
                }
                final String owner = leaseOwner;
                executor.submit(() -> runTask(task, owner));
            } catch (RuntimeException ex) {
                permits.release();
                log.error("Document task claim failed", ex);
                return;
            }
        }
    }

    private void runTask(DocumentTask task, String leaseOwner) {
        Long taskId = task.getId();
        // 按租约 1/3 周期续约；续约失败只告警，由租约自然过期兜底
        long renewEverySeconds = Math.max(5, leaseSeconds / 3);
        java.util.concurrent.ScheduledFuture<?> renewal = leaseRenewer.scheduleWithFixedDelay(
                () -> renewLease(taskId, leaseOwner),
                renewEverySeconds, renewEverySeconds, java.util.concurrent.TimeUnit.SECONDS);
        try {
            // 尊重任务自身声明的 force 语义：普通「索引」不应重新解析/embedding 已索引文档
            boolean forceReindex = Boolean.TRUE.equals(task.getForceReindex());
            documentTaskService.executeSync(taskId, task.getDocId(), forceReindex);
            handleCompletion(taskId, leaseOwner, null);
        } catch (Throwable ex) {
            log.error("Document task {} failed unexpectedly", taskId, ex);
            try {
                documentTaskMapper.failTask(taskId, ex.getMessage() == null ? "unknown error" : ex.getMessage());
                handleCompletion(taskId, leaseOwner, ex);
            } catch (Exception nested) {
                log.error("Failed to mark document task {} as failed", taskId, nested);
            }
        } finally {
            renewal.cancel(false);
            permits.release();
        }
    }

    /** 延长租约；返回 0 表示租约已被其他 worker 接管（或任务已不在 RUNNING）。 */
    private void renewLease(Long taskId, String leaseOwner) {
        try {
            int renewed = documentTaskMapper.renewLease(
                    taskId, leaseOwner, LocalDateTime.now().plusSeconds(leaseSeconds));
            if (renewed == 0) {
                log.warn("Document task {} lease no longer held by {}; another worker may have claimed it",
                        taskId, leaseOwner);
            }
        } catch (RuntimeException ex) {
            log.warn("Failed to renew lease for document task {}: {}", taskId, ex.getMessage());
        }
    }

    /**
     * 成功：清租约；失败：未超上限则写 next_attempt_at 指数退避，超限保持 FAILED。
     * executeSync 内部通常已把状态写成 SUCCESS/FAILED，这里只负责租约与重试调度。
     */
    private void handleCompletion(Long taskId, String leaseOwner, Throwable error) {
        DocumentTask latest = documentTaskMapper.selectById(taskId);
        if (latest == null) {
            return;
        }
        if (latest.getStatus() == TaskStatus.FAILED) {
            int attempts = latest.getAttempts() == null ? maxAttempts : latest.getAttempts();
            if (attempts < maxAttempts) {
                long delay = Math.min(3600, (long) backoffBaseSeconds * (1L << Math.min(attempts - 1, 6)));
                documentTaskMapper.scheduleRetry(taskId, LocalDateTime.now().plusSeconds(delay));
                log.warn("Document task {} scheduled for retry in {}s (attempt {}/{})",
                        taskId, delay, attempts, maxAttempts);
                return;
            }
        }
        documentTaskMapper.clearLease(taskId, leaseOwner);
    }

    @PreDestroy
    public void shutdown() {
        leaseRenewer.shutdownNow();
        executor.shutdownNow();
    }
}