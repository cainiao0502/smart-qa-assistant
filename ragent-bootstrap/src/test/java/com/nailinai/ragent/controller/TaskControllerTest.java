package com.nailinai.ragent.controller;

import com.nailinai.ragent.chat.service.DocumentService;
import com.nailinai.ragent.chat.service.DocumentTaskService;
import com.nailinai.ragent.entity.DocumentTask;
import com.nailinai.ragent.enums.TaskProgress;
import com.nailinai.ragent.enums.TaskStatus;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TaskControllerTest {

    private final DocumentTaskService taskService = mock(DocumentTaskService.class);
    private final DocumentService documentService = mock(DocumentService.class);
    private final TaskController controller = new TaskController(taskService, documentService);

    @Test
    @DisplayName("查询任务：先按文档校验归属，再返回任务")
    void getTask_shouldVerifyDocumentAccess() {
        DocumentTask task = task(7L, 10L, 2L);
        when(taskService.getTask(7L)).thenReturn(task);

        var response = controller.getTask(7L);

        assertThat(response.getData().getId()).isEqualTo(7L);
        assertThat(response.getData().getKbId()).isEqualTo(2L);
    }

    @Test
    @DisplayName("他人文档的任务：文档校验抛 NOT_FOUND，不返回任务详情")
    void getTask_whenDocumentNotReadable_shouldPropagateNotFound() {
        DocumentTask task = task(7L, 10L, 2L);
        when(taskService.getTask(7L)).thenReturn(task);
        when(documentService.getById(10L))
                .thenThrow(new BusinessException(ErrorCode.NOT_FOUND, "document not found"));

        assertThatThrownBy(() -> controller.getTask(7L))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.NOT_FOUND));
    }

    private DocumentTask task(Long id, Long docId, Long kbId) {
        DocumentTask task = new DocumentTask();
        task.setId(id);
        task.setDocId(docId);
        task.setKbId(kbId);
        task.setStatus(TaskStatus.SUCCESS);
        task.setProgress(TaskProgress.INDEXING);
        return task;
    }
}
