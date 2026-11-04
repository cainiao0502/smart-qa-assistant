package com.nailinai.ragent.controller;

import com.nailinai.ragent.agent.dto.ToolContext;
import com.nailinai.ragent.agent.dto.ToolExecutionResult;
import com.nailinai.ragent.agent.tool.DocumentDetailToolExecutor;
import com.nailinai.ragent.agent.tool.KnowledgeBaseCatalogToolExecutor;
import com.nailinai.ragent.agent.tool.KnowledgeBaseLookupToolExecutor;
import com.nailinai.ragent.dto.request.ChatRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 入站 MCP Server 的工具端点（只读）。
 *
 * <p>springdoc MCP 会把 OpenAPI operation 转成 MCP tool，并通过 HTTP 回放到
 * {@code args} 的 {@code base-url}；入站请求的 Authorization 由
 * {@code McpAuditMdcFilter} 转发，因此回放会再次经过 API Key 过滤器并绑定用户，
 * 下游的 KB RBAC 仍然是 per-user 的。</p>
 */
@Tag(name = "MCP Tools", description = "供 MCP Server 暴露给外部 Agent 的只读知识库工具")
@SecurityRequirement(name = "apiKeyAuth")
@RestController
@RequestMapping("/mcp-tools")
public class McpToolController {

    private final KnowledgeBaseLookupToolExecutor lookupExecutor;
    private final KnowledgeBaseCatalogToolExecutor catalogExecutor;
    private final DocumentDetailToolExecutor detailExecutor;

    public McpToolController(KnowledgeBaseLookupToolExecutor lookupExecutor,
                             KnowledgeBaseCatalogToolExecutor catalogExecutor,
                             DocumentDetailToolExecutor detailExecutor) {
        this.lookupExecutor = lookupExecutor;
        this.catalogExecutor = catalogExecutor;
        this.detailExecutor = detailExecutor;
    }

    @Operation(operationId = "kb_lookup", summary = "在指定知识库中做聚焦检索，返回相关片段")
    @GetMapping("/kb_lookup")
    public Map<String, Object> kbLookup(
            @Parameter(description = "知识库 ID（需当前 API Key 用户有读权限）") @RequestParam Long kbId,
            @Parameter(description = "检索查询语句") @RequestParam String query,
            @Parameter(description = "返回片段数量上限（1-8）") @RequestParam(required = false) Integer topK,
            @Parameter(description = "相似度阈值（0-1）") @RequestParam(required = false) Double scoreThreshold) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("query", query);
        if (topK != null) {
            arguments.put("topK", topK);
        }
        if (scoreThreshold != null) {
            arguments.put("scoreThreshold", scoreThreshold);
        }
        return toResult(lookupExecutor.execute(arguments, context(kbId, query)));
    }

    @Operation(operationId = "kb_catalog", summary = "列出知识库中的文档目录")
    @GetMapping("/kb_catalog")
    public Map<String, Object> kbCatalog(
            @Parameter(description = "知识库 ID（需当前 API Key 用户有读权限）") @RequestParam Long kbId) {
        return toResult(catalogExecutor.execute(Map.of(), context(kbId, "list documents")));
    }

    @Operation(operationId = "document_detail", summary = "按文档名或 ID 查看文档详情与片段")
    @GetMapping("/document_detail")
    public Map<String, Object> documentDetail(
            @Parameter(description = "知识库 ID（需当前 API Key 用户有读权限）") @RequestParam Long kbId,
            @Parameter(description = "文档 ID（与 documentName 二选一）") @RequestParam(required = false) Long docId,
            @Parameter(description = "文档名（与 docId 二选一）") @RequestParam(required = false) String documentName) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        if (docId != null) {
            arguments.put("docId", docId);
        }
        if (documentName != null && !documentName.isBlank()) {
            arguments.put("documentName", documentName);
        }
        return toResult(detailExecutor.execute(arguments, context(kbId, "document detail")));
    }

    private static ToolContext context(Long kbId, String question) {
        ChatRequest request = new ChatRequest();
        request.setKbId(kbId);
        request.setSessionId("mcp-tool");
        request.setQuestion(question == null ? "" : question);
        return ToolContext.builder().request(request).build();
    }

    private static Map<String, Object> toResult(ToolExecutionResult result) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("summary", result.getSummary());
        if (result.getSupplementalContext() != null) {
            payload.put("content", result.getSupplementalContext());
        }
        if (result.getReferences() != null) {
            payload.put("references", result.getReferences());
        }
        if (result.getRawResult() != null) {
            payload.put("result", result.getRawResult());
        }
        return payload;
    }
}