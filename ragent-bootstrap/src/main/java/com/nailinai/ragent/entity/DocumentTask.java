package com.nailinai.ragent.entity;

import com.nailinai.ragent.framework.common.BaseEntity;
import com.nailinai.ragent.enums.TaskProgress;
import com.nailinai.ragent.enums.TaskStatus;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 文档异步入库任务实体。
 * 每次用户触发文档索引时创建一条任务记录，用于追踪异步处理的状态和进度。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class DocumentTask extends BaseEntity {

    /** 关联的文档 ID */
    private Long docId;

    /** 关联的知识库 ID */
    private Long kbId;

    /** 任务整体状态：PENDING / RUNNING / SUCCESS / FAILED */
    private TaskStatus status;

    /** 当前执行到的步骤：PENDING / PARSING / CHUNKING / EMBEDDING / INDEXING */
    private TaskProgress progress;

    /** 失败时的错误信息，成功时为 null */
    private String errorMessage;

    /** 任务成功但使用降级能力时的提示信息 */
    private String warningMessage;

    /** 解析步骤耗时（毫秒） */
    private Long parseDurationMs;

    /** 切分步骤耗时（毫秒） */
    private Long chunkDurationMs;

    /** 向量化步骤耗时（毫秒） */
    private Long embedDurationMs;

    /** 写入步骤耗时（毫秒） */
    private Long indexDurationMs;

    /** 重试次数，失败后自动重试，超过最大次数则放弃 */
    private Integer retryCount;

    /** outbox 租约：哪个实例/线程持有 */
    private String leaseOwner;
    /** 租约到期时间；过期后可被其他实例重新领取 */
    private java.time.LocalDateTime leaseUntil;
    /** 总尝试次数（跨实例） */
    private Integer attempts;
    /** 下次可重试时间（指数退避） */
    private java.time.LocalDateTime nextAttemptAt;

    /**
     * 是否强制重建索引。
     *
     * <p>worker 领取任务后必须知道这一点：此前 worker 固定传 true，
     * 导致对已 INDEXED 文档的普通「索引」也会重新解析并调用 embedding 计费。</p>
     */
    private Boolean forceReindex;
}
