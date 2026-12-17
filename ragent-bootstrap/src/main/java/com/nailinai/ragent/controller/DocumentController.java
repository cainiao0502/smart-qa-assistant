package com.nailinai.ragent.controller;

import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.framework.common.Result;
import com.nailinai.ragent.dto.response.DocumentDetailResponse;
import com.nailinai.ragent.dto.response.DocumentResponse;
import com.nailinai.ragent.dto.response.TaskResponse;
import com.nailinai.ragent.entity.Document;
import com.nailinai.ragent.entity.DocumentTask;
import com.nailinai.ragent.chat.service.DocumentService;
import com.nailinai.ragent.chat.service.DocumentTaskService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * 文档管理接口。
 * 提供文档上传、列表查询、异步入库触发和删除功能。
 */
@Tag(name = "文档", description = "文档上传、列表、异步索引、原文件预览与删除")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api")
public class DocumentController {

    private final DocumentService documentService;
    private final DocumentTaskService documentTaskService;
    /** worker 默认开启：Controller 只创建 PENDING 任务，由 outbox worker 领取；关闭时退回 @Async */
    @Value("${app.document.worker.enabled:true}")
    private boolean documentWorkerEnabled;

    public DocumentController(DocumentService documentService,
                              DocumentTaskService documentTaskService) {
        this.documentService = documentService;
        this.documentTaskService = documentTaskService;
    }

    /** 上传文档到指定知识库 */
    @PostMapping("/kb/{kbId}/documents/upload")
    public Result<DocumentResponse> upload(@PathVariable Long kbId, @RequestPart("file") MultipartFile file) {
        return Result.success(documentService.upload(kbId, file));
    }

    /** 查询指定知识库下的文档列表 */
    @GetMapping("/kb/{kbId}/documents")
    public Result<List<DocumentResponse>> list(@PathVariable Long kbId) {
        return Result.success(documentService.listByKbId(kbId));
    }

    /** 查询文档详情，包含原文内容和切片列表 */
    @GetMapping("/documents/{docId}")
    public Result<DocumentDetailResponse> getDetail(@PathVariable Long docId) {
        return Result.success(documentService.getDetail(docId));
    }

    /**
     * 触发文档异步入库。
     * 改造前是同步阻塞接口，改造后立即返回任务 ID，入库流程在虚拟线程中异步执行。
     * 前端通过 GET /api/tasks/{taskId} 轮询任务状态和进度。
     *
     * @param docId        文档 ID
     * @param forceReindex 是否强制重建索引（即使文档已 INDEXED），默认 false
     * @return 任务信息，包含 taskId、status、progress 等
     */
    @PostMapping("/documents/{docId}/index")
    public Result<TaskResponse> index(@PathVariable Long docId,
                                      @RequestParam(defaultValue = "false") boolean forceReindex) {
        // 校验文档存在 + 写权限（VIEWER 不能触发重建索引）并获取 kbId
        Document document = documentService.getWritableById(docId);
        // 创建任务记录，拿到 taskId
        DocumentTask task = documentTaskService.createTask(docId, document.getKbId(), forceReindex);
        // worker 开启时只落 PENDING，由 outbox worker 异步领取；关闭时退回旧 @Async 路径
        if (!documentWorkerEnabled) {
            documentTaskService.executeAsync(task.getId(), docId, forceReindex);
        }
        // 立即返回任务信息，前端据此轮询
        return Result.success(TaskResponse.builder()
                .id(task.getId())
                .docId(task.getDocId())
                .kbId(task.getKbId())
                .status(task.getStatus())
                .progress(task.getProgress())
                .errorMessage(task.getErrorMessage())
                .warningMessage(task.getWarningMessage())
                .createdAt(task.getCreatedAt())
                .updatedAt(task.getUpdatedAt())
                .build());
    }

    /** 删除文档及其关联的 chunk 数据 */
    @DeleteMapping("/documents/{docId}")
    public Result<Void> delete(@PathVariable Long docId) {
        documentService.delete(docId);
        return Result.success();
    }

    /**
     * 原文下载/预览：前端 PDF.js 通过带 Authorization 的请求读取，
     * 归属校验复用 {@link DocumentService#getById(Long)}（越权返回 404）。
     */
    @GetMapping("/documents/{docId}/file")
    public ResponseEntity<Resource> file(@PathVariable Long docId) {
        Document document = documentService.getById(docId);
        if (document == null || document.getStoragePath() == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "document file not found");
        }
        Path path = Paths.get(document.getStoragePath());
        if (!Files.exists(path)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "document file not found");
        }
        Resource resource = new FileSystemResource(path);
        // 只有 PDF 与位图允许浏览器内联渲染；其余一律按二进制下载。
        // 否则上传的 .html/.svg 会在应用源内执行脚本（存储型 XSS）。
        String fileType = document.getFileType() == null ? "" : document.getFileType().toLowerCase(java.util.Locale.ROOT);
        MediaType mediaType;
        boolean inline;
        switch (fileType) {
            case "pdf" -> {
                mediaType = MediaType.APPLICATION_PDF;
                inline = true;
            }
            case "png" -> {
                mediaType = MediaType.IMAGE_PNG;
                inline = true;
            }
            case "jpg", "jpeg" -> {
                mediaType = MediaType.IMAGE_JPEG;
                inline = true;
            }
            case "gif" -> {
                mediaType = MediaType.IMAGE_GIF;
                inline = true;
            }
            case "webp" -> {
                mediaType = MediaType.parseMediaType("image/webp");
                inline = true;
            }
            default -> {
                mediaType = MediaType.APPLICATION_OCTET_STREAM;
                inline = false;
            }
        }
        // 文件名走 Spring 的编码实现：原始拼接可被引号/换行注入额外响应头参数
        String disposition = (inline
                ? ContentDisposition.inline()
                : ContentDisposition.attachment())
                .filename(document.getName(), java.nio.charset.StandardCharsets.UTF_8)
                .build()
                .toString();
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition)
                .header("X-Content-Type-Options", "nosniff")
                .body(resource);
    }
}
