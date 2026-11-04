package com.nailinai.ragent.config;

import com.nailinai.ragent.chat.service.DocumentTaskService;
import com.nailinai.ragent.entity.DocumentTask;
import com.nailinai.ragent.enums.TaskStatus;
import com.nailinai.ragent.mapper.DocumentTaskMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DocumentTaskWorkerTest {

    @Test
    @DisplayName("领取任务并执行成功：清租约，不安排重试")
    void success_shouldClearLease() throws Exception {
        DocumentTaskMapper mapper = mock(DocumentTaskMapper.class);
        DocumentTaskService service = mock(DocumentTaskService.class);
        DocumentTask task = task(1L, TaskStatus.RUNNING);
        when(mapper.claimNext(anyString(), any(), anyInt())).thenReturn(task);

        DocumentTask done = task(1L, TaskStatus.SUCCESS);
        when(mapper.selectById(1L)).thenReturn(done);

        CountDownLatch latch = new CountDownLatch(1);
        doAnswer(invocation -> {
            latch.countDown();
            return null;
        }).when(service).executeSync(any(), any(), anyBoolean());

        DocumentTaskWorker worker = worker(mapper, service);
        try {
            worker.poll();
            assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(100);
            verify(mapper).clearLease(eq(1L), anyString());
        } finally {
            worker.shutdown();
        }
    }

    @Test
    @DisplayName("执行失败且未超上限：写 next_attempt_at 退避，不清租约")
    void failure_shouldScheduleRetry() throws Exception {
        DocumentTaskMapper mapper = mock(DocumentTaskMapper.class);
        DocumentTaskService service = mock(DocumentTaskService.class);
        DocumentTask task = task(2L, TaskStatus.RUNNING);
        task.setAttempts(1);
        when(mapper.claimNext(anyString(), any(), anyInt())).thenReturn(task);

        DocumentTask failed = task(2L, TaskStatus.FAILED);
        failed.setAttempts(1);
        when(mapper.selectById(2L)).thenReturn(failed);

        CountDownLatch latch = new CountDownLatch(1);
        doAnswer(invocation -> {
            latch.countDown();
            return null;
        }).when(service).executeSync(any(), any(), anyBoolean());

        DocumentTaskWorker worker = worker(mapper, service);
        try {
            worker.poll();
            assertThat(latch.await(2, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(100);
            verify(mapper).scheduleRetry(anyLong(), any());
        } finally {
            worker.shutdown();
        }
    }

    private DocumentTaskWorker worker(DocumentTaskMapper mapper, DocumentTaskService service) {
        return new DocumentTaskWorker(mapper, service, "instance-1", 1, 60, 3, 1);
    }

    private DocumentTask task(Long id, TaskStatus status) {
        DocumentTask task = new DocumentTask();
        task.setId(id);
        task.setDocId(10L + id);
        task.setKbId(2L);
        task.setStatus(status);
        task.setAttempts(1);
        task.setLeaseOwner("instance-1:owner");
        return task;
    }
}