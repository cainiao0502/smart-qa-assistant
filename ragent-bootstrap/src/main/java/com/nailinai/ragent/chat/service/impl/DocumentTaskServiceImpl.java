package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.entity.Document;
import com.nailinai.ragent.entity.DocumentChunk;
import com.nailinai.ragent.entity.DocumentTask;
import com.nailinai.ragent.enums.DocumentStatus;
import com.nailinai.ragent.enums.TaskProgress;
import com.nailinai.ragent.enums.TaskStatus;
import com.nailinai.ragent.mapper.DocumentChunkMapper;
import com.nailinai.ragent.mapper.DocumentMapper;
import com.nailinai.ragent.mapper.DocumentTaskMapper;
import com.nailinai.ragent.chat.service.ChunkMetadataMapper;
import com.nailinai.ragent.chat.service.ContextualEnrichmentService;
import com.nailinai.ragent.chat.service.DocumentParser;
import com.nailinai.ragent.chat.service.DocumentTaskService;
import com.nailinai.ragent.chat.service.ParsedDocument;
import com.nailinai.ragent.chat.retrieve.KeywordTokenizer;
import com.nailinai.ragent.infra.embedding.EmbeddingClient;
import com.nailinai.ragent.chat.service.TextChunker;
import com.nailinai.ragent.framework.util.TokenEstimateUtils;
import com.nailinai.ragent.user.context.UserIdHolder;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.stream.Collectors;

/**
 * 文档异步入库任务服务实现。
 * 将原来 DocumentIndexServiceImpl 中的同步入库流程拆分为四个步骤，
 * 每个步骤之间更新任务进度，供前端轮询展示。
 * 核心方法 executeAsync 使用 @Async 在虚拟线程中执行，调用方不会阻塞。
 */
@Slf4j
@Service
public class DocumentTaskServiceImpl implements DocumentTaskService {

    private final DocumentTaskMapper documentTaskMapper;
    private final DocumentMapper documentMapper;
    private final DocumentChunkMapper documentChunkMapper;
    private final DocumentParser documentParser;
    private final TextChunker textChunker;
    private final EmbeddingClient embeddingClient;
    private final ContextualEnrichmentService contextualEnrichmentService;
    private final ChunkMetadataMapper chunkMetadataMapper;
    /** 编程式事务模板，用于在异步线程中手动控制事务边界 */
    private final TransactionTemplate transactionTemplate;
    /** 期望的向量维度，对应 document_chunk.embedding 的 VECTOR(维度) 定义 */
    private final int embeddingDim;
    /** Contextual Retrieval 并发度：默认 8（首片先串行预热前缀缓存，其余切片虚拟线程并发） */
    private int contextualConcurrency = 8;

    /**
     * 自身代理。retryStaleTasks 里必须经代理调用 executeAsync 才能触发 @Async；
     * 直接 this 调用会绕过切面，让重试任务同步阻塞在调度线程上。
     * 单元测试直接 new 时该字段为 null，走降级路径。
     */
    @Autowired
    @Lazy
    private DocumentTaskService self;

    @Autowired(required = false)
    public void setContextualConcurrency(@Value("${app.rag.contextual.concurrency:8}") int contextualConcurrency) {
        this.contextualConcurrency = Math.max(1, contextualConcurrency);
    }

    public DocumentTaskServiceImpl(DocumentTaskMapper documentTaskMapper,
                                   DocumentMapper documentMapper,
                                   DocumentChunkMapper documentChunkMapper,
                                   DocumentParser documentParser,
                                   TextChunker textChunker,
                                   EmbeddingClient embeddingClient,
                                   ContextualEnrichmentService contextualEnrichmentService,
                                   ChunkMetadataMapper chunkMetadataMapper,
                                   PlatformTransactionManager transactionManager,
                                   @Value("${app.rag.embedding-dim:1024}") int embeddingDim) {
        this.documentTaskMapper = documentTaskMapper;
        this.documentMapper = documentMapper;
        this.documentChunkMapper = documentChunkMapper;
        this.documentParser = documentParser;
        this.textChunker = textChunker;
        this.embeddingClient = embeddingClient;
        this.contextualEnrichmentService = contextualEnrichmentService;
        this.chunkMetadataMapper = chunkMetadataMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.embeddingDim = Math.max(1, embeddingDim);
    }

    @Override
    public DocumentTask createTask(Long docId, Long kbId, boolean forceReindex) {
        DocumentTask task = new DocumentTask();
        task.setDocId(docId);
        task.setKbId(kbId);
        task.setStatus(TaskStatus.PENDING);
        task.setProgress(TaskProgress.PENDING);
        task.setErrorMessage(null);
        task.setRetryCount(0);
        task.setForceReindex(forceReindex);
        // insert 后自增主键自动回填到 task.id
        documentTaskMapper.insert(task);
        return task;
    }

    @Override
    public DocumentTask getTask(Long taskId) {
        DocumentTask task = documentTaskMapper.selectById(taskId);
        if (task == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "task not found");
        }
        return task;
    }

    @Override
    public DocumentTask getLatestTaskByDocId(Long docId) {
        return documentTaskMapper.selectLatestByDocId(docId);
    }

    /**
     * 异步执行文档入库的核心方法。
     * 被 @Async("documentTaskExecutor") 标注，Spring 会将此方法提交到虚拟线程池执行，
     * Controller 调用后立即返回，方法体在独立线程中运行。
     *
     * 执行流程：解析(PARSING) → 切分(CHUNKING) → 向量化(可降级) → 写入(INDEXING)
     * 每个步骤完成后更新 document_task 表的 progress 字段，前端可据此展示进度。
     * 成功时标记 status=SUCCESS，失败时标记 status=FAILED 并记录 error_message。
     */
    @Async("documentTaskExecutor")
    @Override
    public void executeAsync(Long taskId, Long docId, boolean forceReindex) {
        executeTask(taskId, docId, forceReindex);
    }

    @Override
    public void executeSync(Long taskId, Long docId, boolean forceReindex) {
        executeTask(taskId, docId, forceReindex);
    }

    private void executeTask(Long taskId, Long docId, boolean forceReindex) {
        // 校验文档存在性
        Document document = documentMapper.selectById(docId);
        if (document == null) {
            failTask(taskId, "document not found");
            return;
        }
        // 如果文档已索引且不强制重建，直接标记任务成功
        if (DocumentStatus.INDEXED.equals(document.getStatus()) && !forceReindex) {
            completeTask(taskId);
            return;
        }

        boolean wasIndexed = DocumentStatus.INDEXED.equals(document.getStatus());
        // 标记文档为 INDEXING，任务为 RUNNING + PARSING。
        // 注意保留已有 content：DocumentMapper.update 是无条件覆盖写，
        // 若此处置 null 而后续解析失败，原本详情页可读的全文会被永久清空。
        updateDocumentStatus(document, document.getContent(), DocumentStatus.INDEXING);
        updateTask(taskId, TaskStatus.RUNNING, TaskProgress.PARSING, null);

        // 耗时追踪
        long parseDurationMs = 0;
        long chunkDurationMs = 0;
        long embedDurationMs = 0;
        long indexDurationMs = 0;

        String content = null;
        try {
            // 步骤1：结构化解析（PDF 按页保留页码；其余格式退化为单页全文）
            long parseStart = System.currentTimeMillis();
            ParsedDocument parsedDocument = documentParser.parseStructured(new File(document.getStoragePath()));
            content = parsedDocument.text();
            parseDurationMs = System.currentTimeMillis() - parseStart;
            log.info("Document {} parsed, content length: {}, took {}ms", docId, content != null ? content.length() : 0, parseDurationMs);

            // 步骤2：按语义切分文本为 chunk
            updateTask(taskId, TaskStatus.RUNNING, TaskProgress.CHUNKING, null, parseDurationMs, null, null, null);
            long chunkStart = System.currentTimeMillis();
            List<String> chunks = textChunker.split(content);
            chunkDurationMs = System.currentTimeMillis() - chunkStart;
            if (chunks.isEmpty()) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "document content is empty after parsing");
            }
            log.info("Document {} chunked into {} pieces, took {}ms", docId, chunks.size(), chunkDurationMs);

            // 步骤2.5（可选）：Contextual Retrieval——为每个切片生成文档级上下文。
            // 默认关闭；开启后首片先预热前缀缓存，其余切片在信号量限流下并发补全，保持输出有序。
            updateTask(taskId, TaskStatus.RUNNING, TaskProgress.CONTEXTUALIZING, null,
                    parseDurationMs, chunkDurationMs, null, null);
            long contextualStart = System.currentTimeMillis();
            List<String> contextHeaders = enrichChunks(document.getName(), content, chunks);
            List<String> embeddingInputs = new ArrayList<>(chunks.size());
            for (int i = 0; i < chunks.size(); i++) {
                String normalized = contextHeaders.get(i);
                embeddingInputs.add(normalized.isEmpty() ? chunks.get(i) : normalized + "\n" + chunks.get(i));
            }
            log.info("Document {} contextual enrichment finished in {}ms ({} chunks, concurrency={})",
                    docId, System.currentTimeMillis() - contextualStart, chunks.size(), contextualConcurrency);
            List<String> metadataJson = chunkMetadataMapper.map(parsedDocument, chunks);

            // 步骤3：调用 embedding 模型为每个 chunk 生成向量（最耗时步骤）
            updateTask(taskId, TaskStatus.RUNNING, TaskProgress.EMBEDDING, null, parseDurationMs, chunkDurationMs, null, null);
            long embedStart = System.currentTimeMillis();
            List<List<Float>> embeddings;
            boolean embeddingUnavailable = false;
            try {
                embeddings = embeddingClient.embedBatch(embeddingInputs);
                if (embeddings == null || embeddings.size() != chunks.size()
                        || embeddings.stream().anyMatch(vector -> vector == null || vector.isEmpty()
                        || vector.size() != embeddingDim)) {
                    throw new IllegalStateException("embedding result is missing or has an unexpected dimension");
                }
                log.info("Document {} embedded {} chunks", docId, embeddings.size());
            } catch (RuntimeException ex) {
                // Keyword tokens are generated locally and remain searchable without vectors.
                // Keep indexing new documents available during temporary embedding outages.
                embeddings = java.util.Collections.nCopies(chunks.size(), null);
                embeddingUnavailable = true;
                log.warn("Document {} indexed without vectors; keyword retrieval remains available: {}",
                        docId, ex.getMessage());
            } finally {
                embedDurationMs = System.currentTimeMillis() - embedStart;
            }
            log.info("Document {} embedding step finished in {}ms", docId, embedDurationMs);

            if (embeddingUnavailable && wasIndexed) {
                String message = "向量模型暂不可用，已保留原有索引。本次没有重建，恢复模型后可再次索引。";
                updateDocumentStatus(document, document.getContent(), DocumentStatus.INDEXED);
                completeTask(taskId, parseDurationMs, chunkDurationMs, embedDurationMs, indexDurationMs, message);
                return;
            }

            // 步骤4：在事务中删除旧 chunk 并批量插入新 chunk，最后更新文档状态为 INDEXED
            updateTask(taskId, TaskStatus.RUNNING, TaskProgress.INDEXING, null, parseDurationMs, chunkDurationMs, embedDurationMs, null);
            long indexStart = System.currentTimeMillis();
            String finalContent = content;
            List<List<Float>> finalEmbeddings = embeddings;
            transactionTemplate.executeWithoutResult(status -> {
                documentChunkMapper.deleteByDocId(docId);
                documentChunkMapper.batchInsert(buildChunks(document, chunks, finalEmbeddings, contextHeaders, metadataJson));
                updateDocumentStatus(document, finalContent, DocumentStatus.INDEXED);
            });
            indexDurationMs = System.currentTimeMillis() - indexStart;
            log.info("Document {} indexed successfully, took {}ms", docId, indexDurationMs);

            if (embeddingUnavailable) {
                completeTask(taskId, parseDurationMs, chunkDurationMs, embedDurationMs, indexDurationMs,
                        "向量模型暂不可用，已建立关键词索引。恢复向量模型后可重建索引以启用语义检索。");
            } else {
                completeTask(taskId, parseDurationMs, chunkDurationMs, embedDurationMs, indexDurationMs);
            }
        } catch (Exception ex) {
            // 异步方法中异常无法传递到 Controller，改为写入 error_message 供前端读取
            log.error("Document {} indexing failed", docId, ex);
            failDocumentStatus(document, content, ex.getMessage() != null ? ex.getMessage() : "unknown error");
            failTask(taskId, ex.getMessage() != null ? ex.getMessage() : "unknown error",
                    parseDurationMs, chunkDurationMs, embedDurationMs, indexDurationMs);
        }
    }

    /** 更新任务的状态、进度和错误信息 */
    private void updateTask(Long taskId, TaskStatus status, TaskProgress progress, String errorMessage) {
        updateTask(taskId, status, progress, errorMessage, null, null, null, null);
    }

    /** 更新任务的状态、进度、错误信息和各步骤耗时 */
    private void updateTask(Long taskId, TaskStatus status, TaskProgress progress, String errorMessage,
                            Long parseDurationMs, Long chunkDurationMs, Long embedDurationMs, Long indexDurationMs) {
        DocumentTask task = new DocumentTask();
        task.setId(taskId);
        task.setStatus(status);
        task.setProgress(progress);
        task.setErrorMessage(errorMessage);
        task.setParseDurationMs(parseDurationMs);
        task.setChunkDurationMs(chunkDurationMs);
        task.setEmbedDurationMs(embedDurationMs);
        task.setIndexDurationMs(indexDurationMs);
        documentTaskMapper.update(task);
    }

    /** 标记任务成功，progress 保留在最后一步 INDEXING */
    private void completeTask(Long taskId) {
        updateTask(taskId, TaskStatus.SUCCESS, TaskProgress.INDEXING, null);
    }

    /** 标记任务成功，附带各步骤耗时 */
    private void completeTask(Long taskId, long parseDurationMs, long chunkDurationMs, long embedDurationMs, long indexDurationMs) {
        updateTask(taskId, TaskStatus.SUCCESS, TaskProgress.INDEXING, null,
                parseDurationMs, chunkDurationMs, embedDurationMs, indexDurationMs);
    }

    private void completeTask(Long taskId, long parseDurationMs, long chunkDurationMs,
                              long embedDurationMs, long indexDurationMs, String warningMessage) {
        DocumentTask task = new DocumentTask();
        task.setId(taskId);
        task.setStatus(TaskStatus.SUCCESS);
        task.setProgress(TaskProgress.INDEXING);
        task.setWarningMessage(warningMessage);
        task.setParseDurationMs(parseDurationMs);
        task.setChunkDurationMs(chunkDurationMs);
        task.setEmbedDurationMs(embedDurationMs);
        task.setIndexDurationMs(indexDurationMs);
        documentTaskMapper.update(task);
    }

    /** 标记任务失败，progress 重置为 PENDING，记录错误信息 */
    private void failTask(Long taskId, String errorMessage) {
        updateTask(taskId, TaskStatus.FAILED, TaskProgress.PENDING, errorMessage);
    }

    /** 标记任务失败，附带已完成的步骤耗时 */
    private void failTask(Long taskId, String errorMessage,
                          long parseDurationMs, long chunkDurationMs, long embedDurationMs, long indexDurationMs) {
        updateTask(taskId, TaskStatus.FAILED, TaskProgress.PENDING, errorMessage,
                parseDurationMs, chunkDurationMs, embedDurationMs, indexDurationMs);
    }

    /** 更新文档的解析内容和状态 */
    private void updateDocumentStatus(Document document, String content, DocumentStatus status) {
        document.setContent(content);
        document.setStatus(status);
        document.setErrorMessage(null);
        documentMapper.update(document);
    }

    /** 更新文档状态为失败，并记录错误信息 */
    private void failDocumentStatus(Document document, String content, String errorMessage) {
        // 解析阶段失败时 content 为 null：实体上仍是加载时读到的旧全文，
        // 绝不能把它覆盖成 NULL（否则重新索引一个损坏文件会清空已可用的内容）。
        if (content != null) {
            document.setContent(content);
        }
        document.setStatus(DocumentStatus.FAILED);
        document.setErrorMessage(errorMessage);
        documentMapper.update(document);
    }

    /** 将切分结果和向量组装为 DocumentChunk 列表，用于批量插入。包级可见便于单测契约。 */
    List<DocumentChunk> buildChunks(Document document, List<String> chunks,
                                            List<List<Float>> embeddings, List<String> contextHeaders,
                                            List<String> metadataJson) {
        List<DocumentChunk> results = new ArrayList<>();
        int paragraphCounter = 0;
        for (int i = 0; i < chunks.size(); i++) {
            DocumentChunk chunk = new DocumentChunk();
            chunk.setKbId(document.getKbId());
            chunk.setDocId(document.getId());
            chunk.setChunkIndex(i);
            chunk.setChunkText(chunks.get(i));
            String context = contextHeaders != null && i < contextHeaders.size()
                    ? contextHeaders.get(i) : null;
            chunk.setContextHeader(context);
            chunk.setMetadataJson(metadataJson != null && i < metadataJson.size()
                    ? metadataJson.get(i) : "{\"type\":\"text\"}");
            // 分词契约：关键词索引使用「上下文 + 原文」；展示仍用 chunk_text 原文
            String keywordInput = context == null || context.isBlank()
                    ? chunks.get(i) : context + " " + chunks.get(i);
            chunk.setChunkTokens(KeywordTokenizer.toTokenString(keywordInput));
            chunk.setTokenEstimate(TokenEstimateUtils.estimate(chunks.get(i)));
            chunk.setParagraphIndex(paragraphCounter);
            List<Float> embedding = embeddings != null && i < embeddings.size() ? embeddings.get(i) : null;
            chunk.setEmbeddingLiteral(embedding == null || embedding.isEmpty() ? null : toVectorLiteral(embedding));
            results.add(chunk);
            paragraphCounter += countParagraphs(chunks.get(i));
        }
        return results;
    }

    /**
     * 为切片列表生成文档级上下文（Contextual Retrieval）。
     *
     * <p>多片且并发度 > 1 时：先串行处理第 0 片以预热 provider 的文档前缀缓存，
     * 其余切片再用信号量限流的虚拟线程并发补全，最终严格按切片原序返回。</p>
     */
    List<String> enrichChunks(String documentName, String documentContent, List<String> chunks) {
        if (chunks == null || chunks.isEmpty()) {
            return List.of();
        }
        String[] results = new String[chunks.size()];
        results[0] = safeBuildContext(documentName, documentContent, chunks.get(0));
        if (chunks.size() == 1 || contextualConcurrency <= 1) {
            for (int i = 1; i < chunks.size(); i++) {
                results[i] = safeBuildContext(documentName, documentContent, chunks.get(i));
            }
            return Arrays.asList(results);
        }

        Semaphore permits = new Semaphore(contextualConcurrency);
        Long ownerUserId = UserIdHolder.get();
        Map<String, String> parentMdc = MDC.getCopyOfContextMap();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<String>> futures = new ArrayList<>(chunks.size() - 1);
            for (int i = 1; i < chunks.size(); i++) {
                final String chunk = chunks.get(i);
                futures.add(executor.submit(() -> {
                    permits.acquire();
                    UserIdHolder.set(ownerUserId);
                    if (parentMdc != null) {
                        MDC.setContextMap(parentMdc);
                    }
                    try {
                        return safeBuildContext(documentName, documentContent, chunk);
                    } finally {
                        UserIdHolder.clear();
                        MDC.clear();
                        permits.release();
                    }
                }));
            }
            for (int i = 1; i < chunks.size(); i++) {
                try {
                    results[i] = futures.get(i - 1).get();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    log.warn("Contextual enrichment interrupted at chunk {}, remaining chunks fallback to empty", i);
                    for (int j = i; j < chunks.size(); j++) {
                        results[j] = "";
                    }
                    break;
                } catch (Exception ex) {
                    log.warn("Contextual enrichment failed for chunk {}: {}", i, ex.getMessage());
                    results[i] = "";
                }
            }
        }
        return Arrays.asList(results);
    }

    private String safeBuildContext(String documentName, String documentContent, String chunk) {
        try {
            String context = contextualEnrichmentService.buildContext(documentName, documentContent, chunk);
            return context == null ? "" : context.trim();
        } catch (Exception ex) {
            log.warn("Contextual enrichment failed for document={}: {}", documentName, ex.getMessage());
            return "";
        }
    }

    private int countParagraphs(String text) {
        if (text == null || text.isBlank()) return 1;
        int count = 1;
        for (int i = 0; i < text.length() - 1; i++) {
            if (text.charAt(i) == '\n' && text.charAt(i + 1) == '\n') {
                count++;
            }
        }
        return Math.max(1, count);
    }

    /** 将 float 列表转为 pgvector 可接受的字面量格式，如 [0.1,0.2,0.3] */
    private String toVectorLiteral(List<Float> embedding) {
        return embedding.stream()
                .map(value -> Float.isFinite(value) ? String.valueOf(value) : "0.0")
                .collect(Collectors.joining(",", "[", "]"));
    }

    private static final int MAX_RETRY = 3;
    private static final int STALE_MINUTES = 5;
    private static final int BATCH_LIMIT = 10;

    @Override
    public int retryStaleTasks() {
        java.time.LocalDateTime staleThreshold = java.time.LocalDateTime.now().minusMinutes(STALE_MINUTES);
        List<DocumentTask> candidates = documentTaskMapper.selectRetryCandidates(MAX_RETRY, staleThreshold, BATCH_LIMIT);
        if (candidates.isEmpty()) {
            return 0;
        }
        int triggered = 0;
        for (DocumentTask task : candidates) {
            try {
                // 原子认领：只有仍处于 FAILED(未超限) 或 已停滞 的任务才会被重置为 PENDING。
                // 多轮调度/多实例并发触发时只有一个调用方能认领成功，避免同一文档双跑。
                int claimed = documentTaskMapper.resetForRetry(task.getId(), staleThreshold, MAX_RETRY);
                if (claimed == 0) {
                    continue;
                }
                // 必须经代理调用：直接 this.executeAsync 会绕过 @Async 切面，
                // 重试任务会同步阻塞在调度线程上，而不是进入 documentTaskExecutor。
                if (self != null) {
                    self.executeAsync(task.getId(), task.getDocId(), true);
                } else {
                    executeAsync(task.getId(), task.getDocId(), true);
                }
                triggered++;
                log.info("Retry triggered for task {}: docId={}, retryCount={}", task.getId(), task.getDocId(), task.getRetryCount());
            } catch (Exception ex) {
                log.error("Failed to trigger retry for task {}", task.getId(), ex);
            }
        }
        return triggered;
    }
}
