package com.nailinai.ragent.chat.service.impl;

import com.nailinai.ragent.audit.AuditService;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.dto.request.CreateKnowledgeBaseRequest;
import com.nailinai.ragent.dto.request.ShareKnowledgeBaseRequest;
import com.nailinai.ragent.dto.response.KbMemberResponse;
import com.nailinai.ragent.dto.response.KnowledgeBaseResponse;
import com.nailinai.ragent.entity.KbMember;
import com.nailinai.ragent.entity.KnowledgeBase;
import com.nailinai.ragent.kb.KbRole;
import com.nailinai.ragent.kb.KnowledgeBaseAccessService;
import com.nailinai.ragent.mapper.AgentRunMapper;
import com.nailinai.ragent.mapper.AgentStepMapper;
import com.nailinai.ragent.mapper.ChatMessageMapper;
import com.nailinai.ragent.mapper.DocumentMapper;
import com.nailinai.ragent.mapper.KbMemberMapper;
import com.nailinai.ragent.mapper.KnowledgeBaseMapper;
import com.nailinai.ragent.chat.service.DocumentService;
import com.nailinai.ragent.chat.service.KnowledgeBaseService;
import com.nailinai.ragent.user.context.UserContext;
import com.nailinai.ragent.user.entity.User;
import com.nailinai.ragent.user.mapper.UserMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
public class KnowledgeBaseServiceImpl implements KnowledgeBaseService {

    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final KbMemberMapper kbMemberMapper;
    private final UserMapper userMapper;
    private final DocumentMapper documentMapper;
    private final DocumentService documentService;
    private final ChatMessageMapper chatMessageMapper;
    private final AgentStepMapper agentStepMapper;
    private final AgentRunMapper agentRunMapper;
    private final KnowledgeBaseAccessService accessService;
    private AuditService auditService;

    public KnowledgeBaseServiceImpl(KnowledgeBaseMapper knowledgeBaseMapper,
                                    KbMemberMapper kbMemberMapper,
                                    UserMapper userMapper,
                                    DocumentMapper documentMapper,
                                    DocumentService documentService,
                                    ChatMessageMapper chatMessageMapper,
                                    AgentStepMapper agentStepMapper,
                                    AgentRunMapper agentRunMapper,
                                    KnowledgeBaseAccessService accessService) {
        this.knowledgeBaseMapper = knowledgeBaseMapper;
        this.kbMemberMapper = kbMemberMapper;
        this.userMapper = userMapper;
        this.documentMapper = documentMapper;
        this.documentService = documentService;
        this.chatMessageMapper = chatMessageMapper;
        this.agentStepMapper = agentStepMapper;
        this.agentRunMapper = agentRunMapper;
        this.accessService = accessService;
    }

    @Autowired(required = false)
    public void setAuditService(AuditService auditService) {
        this.auditService = auditService;
    }

    @Override
    public KnowledgeBaseResponse create(CreateKnowledgeBaseRequest request) {
        Long userId = UserContext.currentUserId();
        KnowledgeBase knowledgeBase = new KnowledgeBase();
        knowledgeBase.setName(request.getName());
        knowledgeBase.setDescription(request.getDescription());
        knowledgeBase.setOwnerUserId(userId);
        knowledgeBase.setUserRetrievable(false);
        knowledgeBaseMapper.insert(knowledgeBase);
        return toResponse(knowledgeBase, KbRole.OWNER);
    }

    @Override
    public List<KnowledgeBaseResponse> list() {
        Long userId = UserContext.currentUserId();
        List<KnowledgeBaseResponse> result = new ArrayList<>();
        for (KnowledgeBase knowledgeBase : accessService.listAccessible(userId)) {
            KbRole role = accessService.roleOf(knowledgeBase.getId(), userId);
            result.add(toResponse(knowledgeBase, role));
        }
        return result;
    }

    @Override
    @Transactional
    public void delete(Long kbId) {
        Long userId = UserContext.currentUserId();
        // 删库是 owner 专属操作：editor 能写文档但不能删除整个知识库；管理员可管理所有库
        accessService.requireOwner(kbId, userId);

        documentMapper.selectByKbId(kbId)
                .forEach(document -> documentService.delete(document.getId()));
        chatMessageMapper.deleteByKbId(kbId);
        agentStepMapper.deleteByKbId(kbId);
        agentRunMapper.deleteByKbId(kbId);
        kbMemberMapper.deleteByKbId(kbId);
        knowledgeBaseMapper.deleteById(kbId);
        if (auditService != null) {
            auditService.record("kb.delete", "knowledge_base", String.valueOf(kbId), "SUCCESS", null);
        }
    }

    @Override
    @Transactional
    public void updateVisibility(Long kbId, boolean userRetrievable) {
        Long userId = UserContext.currentUserId();
        accessService.requireOwner(kbId, userId);
        int updated = knowledgeBaseMapper.updateUserRetrievable(kbId, userRetrievable);
        if (updated == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "knowledge base not found");
        }
        if (auditService != null) {
            auditService.record("kb.visibility", "knowledge_base", String.valueOf(kbId), "SUCCESS",
                    java.util.Map.of("userRetrievable", userRetrievable));
        }
    }

    @Override
    public List<KbMemberResponse> listMembers(Long kbId) {
        Long userId = UserContext.currentUserId();
        KnowledgeBase knowledgeBase = accessService.requireReadable(kbId, userId);

        List<KbMemberResponse> members = new ArrayList<>();
        members.add(toMemberResponse(knowledgeBase.getOwnerUserId(), KbRole.OWNER));
        for (KbMember member : kbMemberMapper.selectByKbId(kbId)) {
            members.add(toMemberResponse(member.getUserId(),
                    KbRole.fromMemberRole(member.getRole())));
        }
        return members;
    }

    @Override
    @Transactional
    public KbMemberResponse addMember(Long kbId, ShareKnowledgeBaseRequest request) {
        Long userId = UserContext.currentUserId();
        accessService.requireOwner(kbId, userId);

        User targetUser = request.getUserId() != null
                ? userMapper.selectById(request.getUserId())
                : (StringUtils.hasText(request.getUsername())
                        ? userMapper.selectByUsername(request.getUsername().trim())
                        : null);
        if (targetUser == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "user not found");
        }
        Long targetUserId = targetUser.getId();
        KnowledgeBase knowledgeBase = knowledgeBaseMapper.selectById(kbId);
        if (knowledgeBase != null && targetUserId.equals(knowledgeBase.getOwnerUserId())) {
            // owner 已拥有全部权限，写成员表会造成「两处定义 owner」的矛盾
            throw new BusinessException(ErrorCode.BAD_REQUEST, "owner already has full access");
        }

        String role = StringUtils.hasText(request.getRole())
                ? request.getRole().trim().toUpperCase(Locale.ROOT)
                : "VIEWER";
        if (!"VIEWER".equals(role) && !"EDITOR".equals(role)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "role must be VIEWER or EDITOR");
        }

        KbMember member = new KbMember();
        member.setKbId(kbId);
        member.setUserId(targetUserId);
        member.setRole(role);
        kbMemberMapper.upsert(member);
        if (auditService != null) {
            auditService.record("kb.share", "knowledge_base", String.valueOf(kbId), "SUCCESS",
                    java.util.Map.of("targetUserId", targetUserId, "role", role));
        }
        return toMemberResponse(targetUserId, KbRole.fromMemberRole(role));
    }

    @Override
    @Transactional
    public void removeMember(Long kbId, Long memberUserId) {
        Long userId = UserContext.currentUserId();
        accessService.requireOwner(kbId, userId);
        if (memberUserId == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "userId is required");
        }
        int deleted = kbMemberMapper.delete(kbId, memberUserId);
        if (deleted == 0) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "member not found");
        }
        if (auditService != null) {
            auditService.record("kb.unshare", "knowledge_base", String.valueOf(kbId), "SUCCESS",
                    java.util.Map.of("targetUserId", memberUserId));
        }
    }

    private KbMemberResponse toMemberResponse(Long userId, KbRole role) {
        User user = userId == null ? null : userMapper.selectById(userId);
        return KbMemberResponse.builder()
                .userId(userId)
                .username(user == null ? "unknown" : user.getUsername())
                .role(role == null ? null : role.name())
                .owner(role == KbRole.OWNER)
                .build();
    }

    private KnowledgeBaseResponse toResponse(KnowledgeBase knowledgeBase, KbRole role) {
        return KnowledgeBaseResponse.builder()
                .id(knowledgeBase.getId())
                .name(knowledgeBase.getName())
                .description(knowledgeBase.getDescription())
                .createdAt(knowledgeBase.getCreatedAt())
                .role(role == null ? null : role.name())
                .ownerUserId(knowledgeBase.getOwnerUserId())
                .userRetrievable(Boolean.TRUE.equals(knowledgeBase.getUserRetrievable()))
                .build();
    }
}