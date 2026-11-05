package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.dto.response.DocumentDetailResponse;
import com.nailinai.ragent.dto.response.DocumentResponse;
import com.nailinai.ragent.entity.Document;
import com.nailinai.ragent.entity.DocumentChunk;
import com.nailinai.ragent.enums.DocumentStatus;
import com.nailinai.ragent.entity.DocumentTask;
import com.nailinai.ragent.enums.TaskStatus;
import com.nailinai.ragent.mapper.DocumentChunkMapper;
import com.nailinai.ragent.mapper.DocumentMapper;
import com.nailinai.ragent.mapper.DocumentTaskMapper;
import com.nailinai.ragent.user.context.UserIdHolder;
import com.nailinai.ragent.chat.service.DocumentService;
import com.nailinai.ragent.chat.service.FileStorageService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class DocumentServiceImpl implements DocumentService {

    /**
     * 入库支持的扩展名白名单。
     *
     * <p>此前任何文件都能上传并以 {@code inline} 回显（浏览器按扩展名推断 Content-Type），
     * 成员往共享知识库放一个 {@code .html}/{@code .svg} 即可在其他成员预览时执行脚本。
     * 白名单只放行文档与位图；解码后的 MIME 仍由 Tika 在解析阶段判定。</p>
     */
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(
            "pdf", "doc", "docx", "txt", "md", "markdown", "rtf", "odt", "ods", "odp",
            "html", "htm", "csv", "json", "xml", "epub",
            "xls", "xlsx", "ppt", "pptx",
            "png", "jpg", "jpeg", "gif", "bmp", "webp", "tif", "tiff");

    private final FileStorageService fileStorageService;
    private final DocumentMapper documentMapper;
    private final DocumentChunkMapper documentChunkMapper;
    private final DocumentTaskMapper documentTaskMapper;
    private final com.nailinai.ragent.kb.KnowledgeBaseAccessService accessService;

    public DocumentServiceImpl(FileStorageService fileStorageService,
                               DocumentMapper documentMapper,
                               DocumentChunkMapper documentChunkMapper,
                               DocumentTaskMapper documentTaskMapper,
                               com.nailinai.ragent.kb.KnowledgeBaseAccessService accessService) {
        this.fileStorageService = fileStorageService;
        this.documentMapper = documentMapper;
        this.documentChunkMapper = documentChunkMapper;
        this.documentTaskMapper = documentTaskMapper;
        this.accessService = accessService;
    }

    @Override
    public DocumentResponse upload(Long kbId, MultipartFile file) {
        Long userId = com.nailinai.ragent.user.context.UserContext.currentUserId();
        // 上传是写操作：owner / editor 可做，viewer 返回 403
        accessService.requireWritable(kbId, userId);
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "file is required");
        }
        String filename = resolveFilename(file.getOriginalFilename());
        String fileType = resolveFileType(filename);
        if (!ALLOWED_EXTENSIONS.contains(fileType)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "不支持的文件类型: " + (fileType.isEmpty() ? "未知" : fileType));
        }

        String storagePath = null;
        Document document = new Document();
        try {
            storagePath = fileStorageService.save(file);
            document.setKbId(kbId);
            document.setName(filename);
            document.setFileType(fileType);
            document.setStoragePath(storagePath);
            document.setContent(null);
            document.setStatus(DocumentStatus.UPLOADED);
            documentMapper.insert(document);
            return toResponse(document);
        } catch (RuntimeException ex) {
            if (StringUtils.hasText(storagePath)) {
                fileStorageService.delete(storagePath);
            }
            throw ex;
        }
    }

    @Override
    public List<DocumentResponse> listByKbId(Long kbId) {
        requireAccessibleKnowledgeBase(kbId);
        return documentMapper.selectByKbId(kbId).stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * 按文档 ID 查询文档实体。
     * 异步入库流程中 DocumentController 通过此方法获取文档的 kbId，
     * 用于创建 DocumentTask 记录。
     */
    @Override
    public Document getById(Long docId) {
        Document document = requireAccessibleDocument(docId);
        if (document == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "document not found");
        }
        return document;
    }

    @Override
    public Document getWritableById(Long docId) {
        Document document = documentMapper.selectById(docId);
        if (document == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "document not found");
        }
        Long userId = UserIdHolder.get();
        if (userId == null) {
            // 入库 worker / 知识库级联删除等内部路径
            return document;
        }
        try {
            accessService.requireWritable(document.getKbId(), userId);
        } catch (BusinessException exception) {
            if (exception.getErrorCode() == ErrorCode.FORBIDDEN) {
                throw exception;
            }
            throw new BusinessException(ErrorCode.NOT_FOUND, "document not found");
        }
        return document;
    }

    @Override
    public DocumentDetailResponse getDetail(Long docId) {
        Document document = requireAccessibleDocument(docId);
        if (document == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "document not found");
        }
        List<DocumentChunk> chunks = documentChunkMapper.selectByDocId(docId);
        List<DocumentDetailResponse.ChunkItem> chunkItems = chunks.stream()
                .map(c -> DocumentDetailResponse.ChunkItem.builder()
                        .chunkIndex(c.getChunkIndex())
                        .chunkText(c.getChunkText())
                        .tokenEstimate(c.getTokenEstimate())
                        .paragraphIndex(c.getParagraphIndex())
                        .page(com.nailinai.ragent.util.ChunkMetadataUtils.page(c.getMetadataJson()))
                        .section(com.nailinai.ragent.util.ChunkMetadataUtils.section(c.getMetadataJson()))
                        .type(com.nailinai.ragent.util.ChunkMetadataUtils.type(c.getMetadataJson()))
                        .build())
                .toList();
        return DocumentDetailResponse.builder()
                .id(document.getId())
                .kbId(document.getKbId())
                .name(document.getName())
                .fileType(document.getFileType())
                .status(document.getStatus())
                .chunkCount(document.getChunkCount())
                .createdAt(document.getCreatedAt())
                .content(document.getContent())
                .chunks(chunkItems)
                .build();
    }

    @Override
    @Transactional
    public void delete(Long docId) {
        Document document = getWritableById(docId);
        if (document == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "document not found");
        }
        // 竞态守卫：存在进行中/待执行/仍可被重试调度的入库任务时拒绝删除。
        // FAILED 且 retry_count 未耗尽的任务仍可能被 retryStaleTasks 原子认领转 PENDING
        // 后重新执行，把 chunk 重新批量插入已删文档（孤儿行）；
        // 重试额度已耗尽的 FAILED 任务不会再被认领，可安全删除。
        DocumentTask latestTask = documentTaskMapper.selectLatestByDocId(docId);
        boolean taskMayStillRun = latestTask != null && (
                latestTask.getStatus() == TaskStatus.RUNNING
                        || latestTask.getStatus() == TaskStatus.PENDING
                        || (latestTask.getStatus() == TaskStatus.FAILED
                                && latestTask.getRetryCount() != null
                                && latestTask.getRetryCount() < 3));
        if (taskMayStillRun) {
            throw new BusinessException(ErrorCode.CONFLICT,
                    "document has an indexing task in progress, try again later");
        }
        documentChunkMapper.deleteByDocId(docId);
        documentTaskMapper.deleteByDocId(docId);
        documentMapper.deleteById(docId);
        // 文件删除移到事务提交后执行：若先删文件而事务回滚，文档记录还在但文件已丢，
        // 该文档将永久无法重新入库。无事务上下文的调用方（理论不应有）直接删，兜底。
        String storagePath = document.getStoragePath();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    fileStorageService.delete(storagePath);
                }
            });
        } else {
            fileStorageService.delete(storagePath);
        }
    }

    /**
     * 取文档并校验归属：只有所属知识库的所有者才能读到它。
     *
     * <p>为什么必须在这里做：文档的读接口（详情、触发入库、删除）此前只用 {@code selectById(docId)}，
     * 只要知道 docId 就能读到别人的知识库内容、甚至删掉别人的文档——而知识库入口
     * （上传、删除知识库）是校验了 owner 的，等于数据出口比入口更松。</p>
     *
     * <p><b>没有登录上下文的内部调用直接放行</b>（例如知识库级联删除、离线评估）：
     * 这些路径的归属由上游负责，其中级联删除在删知识库前已经校验过 owner。
     * 用户请求一定会带 userId——它要么在请求线程里取自 Sa-Token，
     * 要么由 {@code ChatController} 预先绑定到异步线程（见 {@code UserIdHolder}）。</p>
     */
    private Document requireAccessibleDocument(Long docId) {
        Document document = documentMapper.selectById(docId);
        if (document == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "document not found");
        }
        Long userId = UserIdHolder.get();
        if (userId == null) {
            return document;
        }
        try {
            accessService.requireReadable(document.getKbId(), userId);
        } catch (BusinessException exception) {
            // 对外一律返回「不存在」，不暴露「这个文档存在但不属于你」
            throw new BusinessException(ErrorCode.NOT_FOUND, "document not found");
        }
        return document;
    }

    /**
     * 校验知识库对当前用户可见。
     *
     * <p>文档列表是知识库内容的出口之一，但此前只按 kbId 查询、没有归属校验：
     * 任何登录用户只要猜到（自增的）kbId，就能列出别人知识库下的文档名、类型与状态。
     * 同一份数据的其它出口——文档详情、触发入库、删除——都走
     * {@link #requireAccessibleDocument} 校验了归属，知识库入口（上传、删库）也校验了 owner，
     * 只有这里漏了，等于数据出口比入口更松。</p>
     *
     * <p>与 {@link #requireAccessibleDocument} 同口径：<b>没有登录上下文的内部调用直接放行</b>
     * （离线评估、知识库级联删除等，其归属由上游负责）。用户请求一定带 userId——
     * 要么在请求线程里取自 Sa-Token，要么由 {@code ChatController} 预先绑定到异步线程
     * （见 {@link UserIdHolder}）。</p>
     */
    private void requireAccessibleKnowledgeBase(Long kbId) {
        Long userId = UserIdHolder.get();
        if (userId == null) {
            return;
        }
        // 与文档读接口保持同一口径：不暴露「这个知识库存在但不属于你」
        accessService.requireReadable(kbId, userId);
    }

    private String resolveFilename(String filename) {
        if (!StringUtils.hasText(filename)) {
            return "unknown";
        }
        // 客户端可伪造带路径的文件名（C:\fakepath\x.pdf、../../x.pdf）：
        // 只保留最后一段，并剥离控制字符与响应头注入字符
        String name = filename;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[\\p{Cntrl}\"\\r\\n]", "").trim();
        if (name.isEmpty()) {
            return "unknown";
        }
        return name.length() > 200 ? name.substring(0, 200) : name;
    }

    private String resolveFileType(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }
        return filename.substring(filename.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    private DocumentResponse toResponse(Document document) {
        return DocumentResponse.builder()
                .id(document.getId())
                .kbId(document.getKbId())
                .name(document.getName())
                .fileType(document.getFileType())
                .status(document.getStatus())
                .chunkCount(document.getChunkCount())
                .createdAt(document.getCreatedAt())
                .build();
    }
}
