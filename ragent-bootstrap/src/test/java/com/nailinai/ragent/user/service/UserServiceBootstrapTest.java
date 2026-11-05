package com.nailinai.ragent.user.service;

import cn.dev33.satoken.secure.BCrypt;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.user.dto.RegisterRequest;
import com.nailinai.ragent.user.entity.User;
import com.nailinai.ragent.user.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceBootstrapTest {

    @Mock
    private UserMapper userMapper;

    private UserService service;

    @BeforeEach
    void setUp() {
        service = new UserService(userMapper);
    }

    @Test
    @DisplayName("空表 + 已配置凭据：创建 admin，密码以 BCrypt 存储")
    void bootstrapAdmin_whenEmptyTable_shouldCreateAdmin() {
        when(userMapper.count()).thenReturn(0L);
        when(userMapper.selectByUsername("admin")).thenReturn(null);

        boolean created = service.bootstrapAdminIfEmpty("admin", "s3cret-pass");

        assertThat(created).isTrue();
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(captor.capture());
        User inserted = captor.getValue();
        assertThat(inserted.getUsername()).isEqualTo("admin");
        assertThat(inserted.getRole()).isEqualTo("admin");
        assertThat(inserted.getPasswordHash()).isNotEqualTo("s3cret-pass");
        assertThat(BCrypt.checkpw("s3cret-pass", inserted.getPasswordHash())).isTrue();

        InOrder order = inOrder(userMapper);
        order.verify(userMapper).acquireBootstrapLock();
        order.verify(userMapper).count();
        order.verify(userMapper).insert(any());
    }

    @Test
    @DisplayName("表已有用户：不创建管理员")
    void bootstrapAdmin_whenUsersExist_shouldSkip() {
        when(userMapper.count()).thenReturn(1L);

        assertThat(service.bootstrapAdminIfEmpty("admin", "s3cret-pass")).isFalse();

        verify(userMapper, never()).insert(any());
    }

    @Test
    @DisplayName("未配置凭据：跳过且不触达数据库")
    void bootstrapAdmin_whenCredentialsBlank_shouldSkip() {
        assertThat(service.bootstrapAdminIfEmpty("", "")).isFalse();

        verifyNoInteractions(userMapper);
    }

    @Test
    @DisplayName("空表但用户名已存在：跳过，不重复插入")
    void bootstrapAdmin_whenUsernameExists_shouldSkip() {
        User existing = new User();
        existing.setUsername("admin");
        when(userMapper.count()).thenReturn(0L);
        when(userMapper.selectByUsername("admin")).thenReturn(existing);

        assertThat(service.bootstrapAdminIfEmpty("admin", "s3cret-pass")).isFalse();

        verify(userMapper, never()).insert(any());
    }

    @Test
    @DisplayName("并发实例抢先插入：DuplicateKeyException 视为幂等成功跳过")
    void bootstrapAdmin_whenDuplicateKey_shouldNotThrow() {
        when(userMapper.count()).thenReturn(0L);
        when(userMapper.selectByUsername("admin")).thenReturn(null);
        when(userMapper.insert(any())).thenThrow(new DuplicateKeyException("duplicate"));

        assertThat(service.bootstrapAdminIfEmpty("admin", "s3cret-pass")).isFalse();
    }

    @Test
    @DisplayName("注册关闭：直接拒绝，不触达用户表")
    void register_whenDisabled_shouldThrowForbidden() {
        service.setRegistrationEnabled(false);

        assertThatThrownBy(() -> service.register(registerRequest()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.FORBIDDEN));

        verifyNoInteractions(userMapper);
    }

    @Test
    @DisplayName("空表自助注册：角色必须是 user，不再自动成为 admin")
    void register_whenTableEmpty_shouldCreateUserRole() {
        service.setRegistrationEnabled(true);
        when(userMapper.selectByUsername("alice")).thenReturn(null);

        // insert 后 login 回查仍为 null，会在签发 token 前抛出 UNAUTHORIZED；
        // 这里只关心「写入数据库的角色不是 admin」。
        assertThatThrownBy(() -> service.register(registerRequest()))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.UNAUTHORIZED));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(captor.capture());
        assertThat(captor.getValue().getRole()).isEqualTo("user");
    }

    private RegisterRequest registerRequest() {
        RegisterRequest request = new RegisterRequest();
        request.setUsername("alice");
        request.setPassword("password123");
        return request;
    }
}
