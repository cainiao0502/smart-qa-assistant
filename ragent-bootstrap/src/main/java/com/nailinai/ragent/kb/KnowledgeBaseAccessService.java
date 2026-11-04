package com.nailinai.ragent.kb;

import com.nailinai.ragent.entity.KnowledgeBase;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.mapper.KbMemberMapper;
import com.nailinai.ragent.mapper.KnowledgeBaseMapper;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 知识库访问控制（owner + kb_member）。
 *
 * <p>权限矩阵：</p>
 * <table>
 *   <tr><th>角色</th><th>读（列表/详情/引用/检索）</th><th>写（上传/删除/重建）</th><th>管理成员/删库</th></tr>
 *   <tr><td>OWNER</td><td>✅</td><td>✅</td><td>✅</td></tr>
 *   <tr><td>EDITOR</td><td>✅</td><td>✅</td><td>❌</td></tr>
 *   <tr><td>VIEWER</td><td>✅</td><td>❌</td><td>❌</td></tr>
 * </table>
 *
 * <p>错误语义刻意区分：<b>无任何角色 → 404</b>（不暴露知识库存在），
 * <b>VIEWER 尝试写 → 403</b>（对方已能读到该库，隐藏存在性没有意义，明确告知越权更有用）。
 * 管理成员/删库一律要求 OWNER，非 owner 统一 404。</p>
 */
@Service
public class KnowledgeBaseAccessService {

    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final KbMemberMapper kbMemberMapper;

    public KnowledgeBaseAccessService(KnowledgeBaseMapper knowledgeBaseMapper,
                                      KbMemberMapper kbMemberMapper) {
        this.knowledgeBaseMapper = knowledgeBaseMapper;
        this.kbMemberMapper = kbMemberMapper;
    }

    /** 返回用户在知识库上的角色；不存在或无权限返回 null。 */
    public KbRole roleOf(Long kbId, Long userId) {
        if (kbId == null || userId == null) {
            return null;
        }
        KnowledgeBase knowledgeBase = knowledgeBaseMapper.selectById(kbId);
        if (knowledgeBase == null) {
            return null;
        }
        if (userId.equals(knowledgeBase.getOwnerUserId())) {
            return KbRole.OWNER;
        }
        String memberRole = kbMemberMapper.selectRole(kbId, userId);
        return memberRole == null ? null : KbRole.fromMemberRole(memberRole);
    }

    public List<KnowledgeBase> listAccessible(Long userId) {
        return knowledgeBaseMapper.selectAccessible(userId);
    }

    /** 读权限：owner / editor / viewer 均可。 */
    public KnowledgeBase requireReadable(Long kbId, Long userId) {
        KnowledgeBase knowledgeBase = knowledgeBaseMapper.selectByIdAndAccess(kbId, userId);
        if (knowledgeBase == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "knowledge base not found");
        }
        return knowledgeBase;
    }

    /** 写权限：owner / editor。viewer 返回 403；无角色返回 404。 */
    public KnowledgeBase requireWritable(Long kbId, Long userId) {
        KnowledgeBase knowledgeBase = knowledgeBaseMapper.selectByIdAndAccess(kbId, userId);
        if (knowledgeBase == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "knowledge base not found");
        }
        if (userId.equals(knowledgeBase.getOwnerUserId())) {
            return knowledgeBase;
        }
        String memberRole = kbMemberMapper.selectRole(kbId, userId);
        KbRole role = memberRole == null ? null : KbRole.fromMemberRole(memberRole);
        if (role == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "knowledge base not found");
        }
        if (!role.canWrite()) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "当前角色为只读（VIEWER），不能修改该知识库");
        }
        return knowledgeBase;
    }

    /** 管理权限：仅 owner（成员管理与删库）。 */
    public KnowledgeBase requireOwner(Long kbId, Long userId) {
        KnowledgeBase knowledgeBase = knowledgeBaseMapper.selectByIdAndOwner(kbId, userId);
        if (knowledgeBase == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "knowledge base not found");
        }
        return knowledgeBase;
    }

    /** 无登录上下文的内部调用（评估/级联删除）返回 null，由调用方决定是否跳过授权。 */
    public KnowledgeBase requireReadableIfPresent(Long kbId, Long userId) {
        return userId == null ? null : requireReadable(kbId, userId);
    }
}