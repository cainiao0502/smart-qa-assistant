package com.nailinai.ragent.kb;

import com.nailinai.ragent.entity.KnowledgeBase;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.mapper.KbMemberMapper;
import com.nailinai.ragent.mapper.KnowledgeBaseMapper;
import com.nailinai.ragent.user.entity.User;
import com.nailinai.ragent.user.mapper.UserMapper;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 知识库访问控制（owner + kb_member + 管理员可见性开关）。
 *
 * <p>服务化部署下，普通用户只消费知识库：管理员对每个 KB 设置
 * {@code user_retrievable}，打开后普通用户可检索；管理员始终可读写全部 KB。
 * 原有 OWNER / EDITOR / VIEWER 规则保留给管理端与后续“内部员工 RAG”扩展。</p>
 *
 * <p>错误语义刻意区分：<b>无任何权限 → 404</b>（不暴露知识库存在），
 * <b>VIEWER 尝试写 → 403</b>（对方已能读到该库，隐藏存在性没有意义，明确告知越权更有用）。</p>
 */
@Service
public class KnowledgeBaseAccessService {

    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final KbMemberMapper kbMemberMapper;
    private final UserMapper userMapper;

    public KnowledgeBaseAccessService(KnowledgeBaseMapper knowledgeBaseMapper,
                                      KbMemberMapper kbMemberMapper,
                                      UserMapper userMapper) {
        this.knowledgeBaseMapper = knowledgeBaseMapper;
        this.kbMemberMapper = kbMemberMapper;
        this.userMapper = userMapper;
    }

    /** 返回用户在知识库上的角色；不存在或无权限返回 null。管理员视为 OWNER。 */
    public KbRole roleOf(Long kbId, Long userId) {
        if (kbId == null || userId == null) {
            return null;
        }
        KnowledgeBase knowledgeBase = knowledgeBaseMapper.selectById(kbId);
        if (knowledgeBase == null) {
            return null;
        }
        if (isAdmin(userId)) {
            return KbRole.OWNER;
        }
        if (userId.equals(knowledgeBase.getOwnerUserId())) {
            return KbRole.OWNER;
        }
        String memberRole = kbMemberMapper.selectRole(kbId, userId);
        if (memberRole != null) {
            return KbRole.fromMemberRole(memberRole);
        }
        return Boolean.TRUE.equals(knowledgeBase.getUserRetrievable()) ? KbRole.VIEWER : null;
    }

    public List<KnowledgeBase> listAccessible(Long userId) {
        if (userId == null) {
            return List.of();
        }
        return isAdmin(userId)
                ? knowledgeBaseMapper.selectAll()
                : knowledgeBaseMapper.selectAccessible(userId);
    }

    /** 读权限：管理员 / owner / 成员 / 管理员标记为普通用户可检索。 */
    public KnowledgeBase requireReadable(Long kbId, Long userId) {
        KnowledgeBase knowledgeBase = isAdmin(userId)
                ? knowledgeBaseMapper.selectById(kbId)
                : knowledgeBaseMapper.selectByIdAndAccess(kbId, userId);
        if (knowledgeBase == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "knowledge base not found");
        }
        return knowledgeBase;
    }

    /** 文档源内容权限：管理员、知识库所有者或成员可读，普通可检索开关只授权问答。 */
    public KnowledgeBase requireContentReadable(Long kbId, Long userId) {
        KnowledgeBase knowledgeBase = kbId == null ? null : knowledgeBaseMapper.selectById(kbId);
        if (knowledgeBase == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "knowledge base not found");
        }
        if (canReadDocumentContent(knowledgeBase, kbId, userId)) {
            return knowledgeBase;
        }
        throw new BusinessException(ErrorCode.NOT_FOUND, "knowledge base not found");
    }

    /** 判断用户是否能读取知识库文档源内容，不把普通问答检索开关当作文档浏览权限。 */
    public boolean canReadDocumentContent(Long kbId, Long userId) {
        if (kbId == null || userId == null) {
            return false;
        }
        KnowledgeBase knowledgeBase = knowledgeBaseMapper.selectById(kbId);
        return knowledgeBase != null && canReadDocumentContent(knowledgeBase, kbId, userId);
    }

    private boolean canReadDocumentContent(KnowledgeBase knowledgeBase, Long kbId, Long userId) {
        return isAdmin(userId)
                || (userId != null && userId.equals(knowledgeBase.getOwnerUserId()))
                || (userId != null && kbMemberMapper.selectRole(kbId, userId) != null);
    }

    /** 写权限：管理员；普通用户按 owner / editor。 */
    public KnowledgeBase requireWritable(Long kbId, Long userId) {
        if (isAdmin(userId)) {
            KnowledgeBase knowledgeBase = kbId == null ? null : knowledgeBaseMapper.selectById(kbId);
            if (knowledgeBase == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "knowledge base not found");
            }
            return knowledgeBase;
        }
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
            // 管理员打开可见性的知识库，普通用户是只读 VIEWER：写操作明确 403
            if (Boolean.TRUE.equals(knowledgeBase.getUserRetrievable())) {
                throw new BusinessException(ErrorCode.FORBIDDEN,
                        "当前角色为只读（VIEWER），不能修改该知识库");
            }
            throw new BusinessException(ErrorCode.NOT_FOUND, "knowledge base not found");
        }
        if (!role.canWrite()) {
            throw new BusinessException(ErrorCode.FORBIDDEN,
                    "当前角色为只读（VIEWER），不能修改该知识库");
        }
        return knowledgeBase;
    }

    /** 管理权限：管理员；普通用户仅 owner（成员管理与删库）。 */
    public KnowledgeBase requireOwner(Long kbId, Long userId) {
        if (isAdmin(userId)) {
            KnowledgeBase knowledgeBase = kbId == null ? null : knowledgeBaseMapper.selectById(kbId);
            if (knowledgeBase == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "knowledge base not found");
            }
            return knowledgeBase;
        }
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

    /** 管理员判定走数据库角色，避免依赖仅请求线程可见的 sa-token 会话（API Key / 异步路径也能用）。 */
    public boolean isAdmin(Long userId) {
        if (userId == null) {
            return false;
        }
        User user = userMapper.selectById(userId);
        return user != null && "admin".equalsIgnoreCase(user.getRole());
    }
}
