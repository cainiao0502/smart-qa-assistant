package com.nailinai.ragent.kb;

import com.nailinai.ragent.entity.KnowledgeBase;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.mapper.KbMemberMapper;
import com.nailinai.ragent.mapper.KnowledgeBaseMapper;
import com.nailinai.ragent.user.entity.User;
import com.nailinai.ragent.user.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * 知识库权限矩阵：OWNER/EDITOR/VIEWER 的读写边界，以及「无角色 404 / 只读写 403」的错误语义。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class KnowledgeBaseAccessServiceTest {

    private static final Long KB_ID = 1L;
    private static final Long OWNER_ID = 10L;
    private static final Long EDITOR_ID = 11L;
    private static final Long VIEWER_ID = 12L;
    private static final Long STRANGER_ID = 13L;
    private static final Long ADMIN_ID = 99L;

    @Mock
    private KnowledgeBaseMapper knowledgeBaseMapper;
    @Mock
    private KbMemberMapper kbMemberMapper;
    @Mock
    private UserMapper userMapper;

    private KnowledgeBaseAccessService service;

    @BeforeEach
    void setUp() {
        service = new KnowledgeBaseAccessService(knowledgeBaseMapper, kbMemberMapper, userMapper);
        when(knowledgeBaseMapper.selectById(KB_ID)).thenReturn(kb());
        when(knowledgeBaseMapper.selectByIdAndAccess(KB_ID, OWNER_ID)).thenReturn(kb());
        when(knowledgeBaseMapper.selectByIdAndAccess(KB_ID, EDITOR_ID)).thenReturn(kb());
        when(knowledgeBaseMapper.selectByIdAndAccess(KB_ID, VIEWER_ID)).thenReturn(kb());
        when(knowledgeBaseMapper.selectByIdAndAccess(KB_ID, STRANGER_ID)).thenReturn(null);
        when(knowledgeBaseMapper.selectByIdAndOwner(KB_ID, OWNER_ID)).thenReturn(kb());
        when(knowledgeBaseMapper.selectByIdAndOwner(KB_ID, EDITOR_ID)).thenReturn(null);
        when(kbMemberMapper.selectRole(KB_ID, EDITOR_ID)).thenReturn("EDITOR");
        when(kbMemberMapper.selectRole(KB_ID, VIEWER_ID)).thenReturn("VIEWER");
        when(kbMemberMapper.selectRole(KB_ID, STRANGER_ID)).thenReturn(null);
    }

    @Test
    @DisplayName("owner 拥有全部权限")
    void owner_shouldHaveFullAccess() {
        assertThat(service.roleOf(KB_ID, OWNER_ID)).isEqualTo(KbRole.OWNER);
        assertThat(service.requireReadable(KB_ID, OWNER_ID)).isNotNull();
        assertThat(service.requireContentReadable(KB_ID, OWNER_ID)).isNotNull();
        assertThat(service.canReadDocumentContent(KB_ID, OWNER_ID)).isTrue();
        assertThat(service.requireWritable(KB_ID, OWNER_ID)).isNotNull();
        assertThat(service.requireOwner(KB_ID, OWNER_ID)).isNotNull();
    }

    @Test
    @DisplayName("editor 可读写，但不能管理成员/删库")
    void editor_shouldReadWriteButNotManage() {
        assertThat(service.roleOf(KB_ID, EDITOR_ID)).isEqualTo(KbRole.EDITOR);
        assertThat(service.requireContentReadable(KB_ID, EDITOR_ID)).isNotNull();
        assertThat(service.canReadDocumentContent(KB_ID, EDITOR_ID)).isTrue();
        assertThat(service.requireWritable(KB_ID, EDITOR_ID)).isNotNull();
        assertThatThrownBy(() -> service.requireOwner(KB_ID, EDITOR_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("viewer 只读：写操作返回 403（对方已知库存在，无需隐藏）")
    void viewer_shouldBeReadOnly() {
        assertThat(service.requireReadable(KB_ID, VIEWER_ID)).isNotNull();
        assertThat(service.requireContentReadable(KB_ID, VIEWER_ID)).isNotNull();
        assertThat(service.canReadDocumentContent(KB_ID, VIEWER_ID)).isTrue();
        assertThatThrownBy(() -> service.requireWritable(KB_ID, VIEWER_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.FORBIDDEN));
    }

    @Test
    @DisplayName("无角色：读/写/管理统一 404，不暴露知识库存在")
    void stranger_shouldGetNotFound() {
        assertThat(service.roleOf(KB_ID, STRANGER_ID)).isNull();
        assertThatThrownBy(() -> service.requireReadable(KB_ID, STRANGER_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> service.requireWritable(KB_ID, STRANGER_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("知识库不存在：roleOf 返回 null")
    void missingKnowledgeBase_shouldReturnNullRole() {
        assertThat(service.roleOf(999L, OWNER_ID)).isNull();
    }

    @Test
    @DisplayName("管理员：不受 owner/成员限制，可读写全部知识库")
    void admin_shouldAccessAllKnowledgeBases() {
        when(userMapper.selectById(ADMIN_ID)).thenReturn(user("admin"));

        assertThat(service.roleOf(KB_ID, ADMIN_ID)).isEqualTo(KbRole.OWNER);
        assertThat(service.requireReadable(KB_ID, ADMIN_ID)).isNotNull();
        assertThat(service.requireContentReadable(KB_ID, ADMIN_ID)).isNotNull();
        assertThat(service.canReadDocumentContent(KB_ID, ADMIN_ID)).isTrue();
        assertThat(service.requireWritable(KB_ID, ADMIN_ID)).isNotNull();
        assertThat(service.requireOwner(KB_ID, ADMIN_ID)).isNotNull();
    }

    @Test
    @DisplayName("普通用户：管理员打开可见性后按 VIEWER 只读")
    void publicKnowledgeBase_shouldBeReadableByStranger() {
        KnowledgeBase publicKb = kb();
        publicKb.setUserRetrievable(true);
        when(knowledgeBaseMapper.selectById(KB_ID)).thenReturn(publicKb);
        when(knowledgeBaseMapper.selectByIdAndAccess(KB_ID, STRANGER_ID)).thenReturn(publicKb);

        assertThat(service.roleOf(KB_ID, STRANGER_ID)).isEqualTo(KbRole.VIEWER);
        assertThat(service.requireReadable(KB_ID, STRANGER_ID)).isNotNull();
        assertThat(service.canReadDocumentContent(KB_ID, STRANGER_ID)).isFalse();
        assertThatThrownBy(() -> service.requireContentReadable(KB_ID, STRANGER_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> service.requireWritable(KB_ID, STRANGER_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.FORBIDDEN));
    }

    private KnowledgeBase kb() {
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId(KB_ID);
        kb.setName("shared-kb");
        kb.setOwnerUserId(OWNER_ID);
        return kb;
    }

    private User user(String role) {
        User user = new User();
        user.setId(ADMIN_ID);
        user.setRole(role);
        return user;
    }
}
