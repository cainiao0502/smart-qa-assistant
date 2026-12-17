package com.nailinai.ragent.user.service;

import cn.dev33.satoken.secure.BCrypt;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.user.dto.LoginRequest;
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

    @Test
    @DisplayName("注册：弱口令/过短口令在触达用户表前被拒绝")
    void register_withWeakPassword_shouldBeRejected() {
        service.setRegistrationEnabled(true);
        RegisterRequest request = registerRequest();
        request.setPassword("short");

        assertThatThrownBy(() -> service.register(request))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.BAD_REQUEST));
        verifyNoInteractions(userMapper);
    }

    @Test
    @DisplayName("注册：口令按长度/字节上限/弱口令表/字符多样性校验")
    void register_passwordPolicyBoundaries() {
        // 24 个汉字 = 72 字节（3 种字符）：允许
        service.validatePasswordPolicy("密".repeat(22) + "码令");
        // 8 位普通口令：允许；7 位拒绝
        service.validatePasswordPolicy("Abc12345");
        assertThatThrownBy(() -> service.validatePasswordPolicy("Abc1234"))
                .isInstanceOf(BusinessException.class);
        // 25 个汉字 = 75 字节：BCrypt 只处理前 72 字节，拒绝
        assertThatThrownBy(() -> service.validatePasswordPolicy("密".repeat(23) + "码令"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.validatePasswordPolicy("password1234"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.validatePasswordPolicy("password"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.validatePasswordPolicy("aaaaaaaaaaaa"))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.validatePasswordPolicy("short"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("登录：账号锁定期间直接拒绝，不再校验口令或累计失败")
    void login_whenLocked_shouldRejectWithoutPasswordCheck() {
        User user = new User();
        user.setId(1L);
        user.setUsername("alice");
        user.setPasswordHash(BCrypt.hashpw("correct-password-1"));
        user.setLockedUntil(java.time.LocalDateTime.now().plusMinutes(10));
        when(userMapper.selectByUsername("alice")).thenReturn(user);

        LoginRequest request = new LoginRequest();
        request.setUsername("alice");
        request.setPassword("correct-password-1");

        assertThatThrownBy(() -> service.login(request))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.UNAUTHORIZED));
        verify(userMapper, never()).recordLoginFailure(any(), org.mockito.ArgumentMatchers.anyInt(), any());
        verify(userMapper, never()).resetLoginFailures(any());
    }

    @Test
    @DisplayName("登录：账号已停用时拒绝登录，不签发 token 也不清零失败计数")
    void login_whenDisabled_shouldRejectForbidden() {
        User user = new User();
        user.setId(1L);
        user.setUsername("alice");
        user.setPasswordHash(BCrypt.hashpw("correct-password-1"));
        user.setRole("user");
        user.setEnabled(false);
        when(userMapper.selectByUsername("alice")).thenReturn(user);

        LoginRequest request = new LoginRequest();
        request.setUsername("alice");
        request.setPassword("correct-password-1");

        assertThatThrownBy(() -> service.login(request))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.FORBIDDEN));
        verify(userMapper, never()).resetLoginFailures(any());
    }

    @Test
    @DisplayName("登录：口令错误时原子累计失败次数并写入锁定时间")
    void login_wrongPassword_shouldRecordFailure() {
        User user = new User();
        user.setId(1L);
        user.setUsername("alice");
        user.setPasswordHash(BCrypt.hashpw("correct-password-1"));
        when(userMapper.selectByUsername("alice")).thenReturn(user);

        LoginRequest request = new LoginRequest();
        request.setUsername("alice");
        request.setPassword("wrong-password-1");

        assertThatThrownBy(() -> service.login(request))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getErrorCode())
                        .isEqualTo(ErrorCode.UNAUTHORIZED));
        verify(userMapper).recordLoginFailure(org.mockito.ArgumentMatchers.eq(1L),
                org.mockito.ArgumentMatchers.eq(5),
                org.mockito.ArgumentMatchers.any(java.time.LocalDateTime.class));
    }

    private RegisterRequest registerRequest() {
        RegisterRequest request = new RegisterRequest();
        request.setUsername("alice");
        request.setPassword("Str0ng-Passw0rd");
        return request;
    }
}
