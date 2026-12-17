package com.nailinai.ragent.user.service;

import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.mapper.ApiKeyMapper;
import com.nailinai.ragent.user.dto.AdminUserPageResponse;
import com.nailinai.ragent.user.dto.AdminUserResponse;
import com.nailinai.ragent.user.entity.User;
import com.nailinai.ragent.user.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserAdminServiceTest {

    @Mock
    private UserMapper userMapper;
    @Mock
    private UserSessionRevoker sessionRevoker;
    @Mock
    private ApiKeyMapper apiKeyMapper;

    private UserAdminService service;

    @BeforeEach
    void setUp() {
        service = new UserAdminService(userMapper, sessionRevoker, apiKeyMapper);
    }

    @Test
    @DisplayName("列表：分页参数被夹紧，角色归一化，锁定状态由 lockedUntil 计算")
    void listClampsPagingAndNormalizesFields() {
        User user = user(5L, "alice", " ADMIN ", true);
        user.setLockedUntil(LocalDateTime.now().plusMinutes(10));
        user.setFailedLoginAttempts(3);
        when(userMapper.selectPage("alice", 200, 0)).thenReturn(List.of(user));
        when(userMapper.countByQuery("alice")).thenReturn(1L);

        AdminUserPageResponse page = service.list("  alice  ", 500, -5);

        assertThat(page.getLimit()).isEqualTo(200);
        assertThat(page.getOffset()).isZero();
        assertThat(page.getTotal()).isEqualTo(1L);
        AdminUserResponse item = page.getItems().get(0);
        assertThat(item.getId()).isEqualTo(5L);
        assertThat(item.getRole()).isEqualTo("admin");
        assertThat(item.getEnabled()).isTrue();
        assertThat(item.getLocked()).isTrue();
        assertThat(item.getFailedLoginAttempts()).isEqualTo(3);
    }

    @Test
    @DisplayName("列表：空查询归一为 null，enabled 为 null 的存量数据视为启用")
    void listBlankQueryAndNullEnabled() {
        User user = user(6L, "bob", "user", null);
        when(userMapper.selectPage(null, 50, 0)).thenReturn(List.of(user));
        when(userMapper.countByQuery(null)).thenReturn(1L);

        AdminUserPageResponse page = service.list("   ", 50, 0);

        assertThat(page.getItems().get(0).getEnabled()).isTrue();
        assertThat(page.getItems().get(0).getLocked()).isFalse();
    }

    @Test
    @DisplayName("改角色：非法角色直接拒绝，不触达数据库")
    void updateRoleRejectsInvalidRole() {
        assertThatThrownBy(() -> service.updateRole(5L, "superuser", 1L))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.BAD_REQUEST));
        verifyNoInteractions(userMapper, sessionRevoker, apiKeyMapper);
    }

    @Test
    @DisplayName("改角色：不能修改自己的角色")
    void updateRoleRejectsSelf() {
        when(userMapper.selectById(1L)).thenReturn(user(1L, "admin", "admin", true));

        assertThatThrownBy(() -> service.updateRole(1L, "user", 1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能修改自己的角色");
        verify(userMapper, never()).updateRole(anyLong(), anyString());
        verifyNoInteractions(sessionRevoker);
    }

    @Test
    @DisplayName("改角色：目标不存在返回 NOT_FOUND")
    void updateRoleMissingTarget() {
        when(userMapper.selectById(99L)).thenReturn(null);

        assertThatThrownBy(() -> service.updateRole(99L, "admin", 1L))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    @DisplayName("改角色：相同角色幂等返回，不写库不吊销会话")
    void updateRoleSameRoleIsNoop() {
        when(userMapper.selectById(5L)).thenReturn(user(5L, "bob", "admin", true));

        AdminUserResponse updated = service.updateRole(5L, "ADMIN", 1L);

        assertThat(updated.getRole()).isEqualTo("admin");
        verify(userMapper, never()).updateRole(anyLong(), anyString());
        verifyNoInteractions(sessionRevoker);
    }

    @Test
    @DisplayName("改角色：提升为 admin 后写库并吊销旧会话")
    void updateRolePromotesUserAndRevokesSession() {
        when(userMapper.selectById(5L)).thenReturn(user(5L, "bob", "user", true));

        AdminUserResponse updated = service.updateRole(5L, "admin", 1L);

        assertThat(updated.getRole()).isEqualTo("admin");
        verify(userMapper).updateRole(5L, "admin");
        verify(sessionRevoker).revokeAll(5L);
        verify(userMapper, never()).countEnabledAdmins();
    }

    @Test
    @DisplayName("改角色：不能降级最后一个启用的管理员")
    void updateRoleCannotDemoteLastAdmin() {
        when(userMapper.selectById(5L)).thenReturn(user(5L, "boss", "admin", true));
        when(userMapper.lockEnabledAdminIds()).thenReturn(List.of(5L));

        assertThatThrownBy(() -> service.updateRole(5L, "user", 1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("至少保留一个启用的管理员");
        verify(userMapper, never()).updateRole(anyLong(), anyString());
        verifyNoInteractions(sessionRevoker);
    }

    @Test
    @DisplayName("停用：吊销会话并吊销该用户全部 API Key")
    void disableUserRevokesSessionAndApiKeys() {
        when(userMapper.selectById(5L)).thenReturn(user(5L, "bob", "user", true));

        AdminUserResponse updated = service.updateEnabled(5L, false, 1L);

        assertThat(updated.getEnabled()).isFalse();
        verify(userMapper).updateEnabled(5L, false);
        verify(sessionRevoker).revokeAll(5L);
        verify(apiKeyMapper).revokeAllByUser(5L);
    }

    @Test
    @DisplayName("停用：不能停用当前登录账号")
    void disableSelfRejected() {
        when(userMapper.selectById(1L)).thenReturn(user(1L, "admin", "admin", true));

        assertThatThrownBy(() -> service.updateEnabled(1L, false, 1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能停用当前登录账号");
        verify(userMapper, never()).updateEnabled(anyLong(), anyBoolean());
        verifyNoInteractions(sessionRevoker, apiKeyMapper);
    }

    @Test
    @DisplayName("停用：不能停用最后一个启用的管理员")
    void disableLastAdminRejected() {
        when(userMapper.selectById(5L)).thenReturn(user(5L, "boss", "admin", true));
        when(userMapper.lockEnabledAdminIds()).thenReturn(List.of(5L));

        assertThatThrownBy(() -> service.updateEnabled(5L, false, 1L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("至少保留一个启用的管理员");
        verify(userMapper, never()).updateEnabled(anyLong(), anyBoolean());
    }

    @Test
    @DisplayName("启用：恢复正常状态，不吊销会话与 Key")
    void enableUserDoesNotRevoke() {
        when(userMapper.selectById(5L)).thenReturn(user(5L, "bob", "user", false));

        AdminUserResponse updated = service.updateEnabled(5L, true, 1L);

        assertThat(updated.getEnabled()).isTrue();
        verify(userMapper).updateEnabled(5L, true);
        verify(sessionRevoker, never()).revokeAll(anyLong());
        verify(apiKeyMapper, never()).revokeAllByUser(anyLong());
    }

    @Test
    @DisplayName("状态未变化时幂等返回，不重复写库")
    void updateEnabledSameStateIsNoop() {
        when(userMapper.selectById(5L)).thenReturn(user(5L, "bob", "user", false));

        AdminUserResponse updated = service.updateEnabled(5L, false, 1L);

        assertThat(updated.getEnabled()).isFalse();
        verify(userMapper, never()).updateEnabled(anyLong(), anyBoolean());
        verifyNoInteractions(sessionRevoker, apiKeyMapper);
    }

    @Test
    @DisplayName("解锁：清零失败次数与锁定时间")
    void unlockClearsLockout() {
        User locked = user(5L, "bob", "user", true);
        locked.setFailedLoginAttempts(5);
        locked.setLockedUntil(LocalDateTime.now().plusMinutes(5));
        when(userMapper.selectById(5L)).thenReturn(locked);

        AdminUserResponse updated = service.unlock(5L);

        assertThat(updated.getLocked()).isFalse();
        assertThat(updated.getFailedLoginAttempts()).isZero();
        assertThat(updated.getLockedUntil()).isNull();
        verify(userMapper).unlock(5L);
    }

    private User user(Long id, String username, String role, Boolean enabled) {
        User user = new User();
        user.setId(id);
        user.setUsername(username);
        user.setRole(role);
        user.setEnabled(enabled);
        user.setFailedLoginAttempts(0);
        return user;
    }
}
