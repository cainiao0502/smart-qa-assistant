package com.nailinai.ragent.controller;

import com.nailinai.ragent.framework.common.Result;
import com.nailinai.ragent.dto.request.CreateKnowledgeBaseRequest;
import com.nailinai.ragent.dto.request.ShareKnowledgeBaseRequest;
import com.nailinai.ragent.dto.request.UpdateKnowledgeBaseVisibilityRequest;
import com.nailinai.ragent.dto.response.KbMemberResponse;
import com.nailinai.ragent.dto.response.KnowledgeBaseResponse;
import com.nailinai.ragent.chat.service.KnowledgeBaseService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.DeleteMapping;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "知识库", description = "知识库 CRUD 与成员共享（OWNER/EDITOR/VIEWER）")
@SecurityRequirement(name = "bearerAuth")
@RestController
@RequestMapping("/api/kb")
public class KnowledgeBaseController {

    private final KnowledgeBaseService knowledgeBaseService;

    public KnowledgeBaseController(KnowledgeBaseService knowledgeBaseService) {
        this.knowledgeBaseService = knowledgeBaseService;
    }

    @PostMapping
    public Result<KnowledgeBaseResponse> create(@Valid @RequestBody CreateKnowledgeBaseRequest request) {
        return Result.success(knowledgeBaseService.create(request));
    }

    @GetMapping
    public Result<List<KnowledgeBaseResponse>> list() {
        return Result.success(knowledgeBaseService.list());
    }

    @DeleteMapping("/{kbId}")
    public Result<Void> delete(@PathVariable Long kbId) {
        knowledgeBaseService.delete(kbId);
        return Result.success();
    }

    /** 管理员开关：该知识库是否允许普通用户检索。 */
    @PutMapping("/{kbId}/visibility")
    public Result<Void> updateVisibility(@PathVariable Long kbId,
                                         @Valid @RequestBody UpdateKnowledgeBaseVisibilityRequest request) {
        knowledgeBaseService.updateVisibility(kbId, request.getUserRetrievable());
        return Result.success();
    }

    /** 成员列表（owner 在最前，role=OWNER）；仅管理员或知识库所有者可查看。 */
    @GetMapping("/{kbId}/members")
    public Result<List<KbMemberResponse>> listMembers(@PathVariable Long kbId) {
        return Result.success(knowledgeBaseService.listMembers(kbId));
    }

    /** 分享/改角色（仅 owner）。 */
    @PostMapping("/{kbId}/members")
    public Result<KbMemberResponse> addMember(@PathVariable Long kbId,
                                              @Valid @RequestBody ShareKnowledgeBaseRequest request) {
        return Result.success(knowledgeBaseService.addMember(kbId, request));
    }

    /** 移除成员（仅 owner）。 */
    @DeleteMapping("/{kbId}/members/{userId}")
    public Result<Void> removeMember(@PathVariable Long kbId, @PathVariable Long userId) {
        knowledgeBaseService.removeMember(kbId, userId);
        return Result.success();
    }
}
