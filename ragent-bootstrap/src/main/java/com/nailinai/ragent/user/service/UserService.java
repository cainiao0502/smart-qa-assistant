package com.nailinai.ragent.user.service;

import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.user.dto.LoginRequest;
import com.nailinai.ragent.user.dto.LoginResponse;
import com.nailinai.ragent.user.dto.RegisterRequest;
import com.nailinai.ragent.user.dto.UserInfoResponse;
import com.nailinai.ragent.user.entity.User;
import com.nailinai.ragent.user.mapper.UserMapper;
import org.springframework.dao.DuplicateKeyException;
import cn.dev33.satoken.secure.BCrypt;
import cn.dev33.satoken.stp.StpUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Set;

@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);
    static final String DEFAULT_ROLE = "user";
    static final String ADMIN_ROLE = "admin";

    /** 口令最小长度；BCrypt 只处理前 72 字节，超出部分静默失效，因此上限按字节校验。 */
    static final int MIN_PASSWORD_LENGTH = 8;
    static final int BCRYPT_MAX_BYTES = 72;

    /** 常见弱口令（小写比较）。只拦最典型的几个，重点是长度与字符多样性。 */
    private static final Set<String> COMMON_WEAK_PASSWORDS = Set.of(
            "password", "password1", "password1234", "password12345",
            "12345678", "123456789012", "qwerty123", "qwertyuiop12",
            "admin123", "admin1234567", "letmein1", "letmein123456",
            "iloveyou", "iloveyou1234", "changeme1234");

    /** 用户不存在时也做一次 BCrypt 校验，避免按响应时间枚举用户名。 */
    private static final String DUMMY_HASH = BCrypt.hashpw("dummy-password-for-timing");

    private final UserMapper userMapper;

    /** 自助注册开关：默认关闭，初始管理员走环境变量预置。 */
    private boolean registrationEnabled = false;
    private int lockoutMaxAttempts = 5;
    private long lockoutMinutes = 15;

    public UserService(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @Value("${app.registration.enabled:false}")
    public void setRegistrationEnabled(boolean registrationEnabled) {
        this.registrationEnabled = registrationEnabled;
    }

    @Value("${app.auth.lockout.max-attempts:5}")
    public void setLockoutMaxAttempts(int lockoutMaxAttempts) {
        this.lockoutMaxAttempts = Math.max(1, lockoutMaxAttempts);
    }

    @Value("${app.auth.lockout.minutes:15}")
    public void setLockoutMinutes(long lockoutMinutes) {
        this.lockoutMinutes = Math.max(1, lockoutMinutes);
    }

    /**
     * 自助注册。
     *
     * <p>角色恒为 {@code user}：初始管理员必须由部署方通过环境变量预置，
     * 不能由「谁先注册谁当管理员」产生——admin 可配置 stdio MCP（拉起外部进程），
     * 让公网第一个注册者拿到 admin 等于开放宿主命令执行。</p>
     */
    public synchronized LoginResponse register(RegisterRequest request) {
        if (!registrationEnabled) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "注册已关闭");
        }
        validatePasswordPolicy(request.getPassword());
        User existing = userMapper.selectByUsername(request.getUsername());
        if (existing != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "用户名已存在");
        }
        User user = new User();
        user.setUsername(request.getUsername());
        user.setPasswordHash(BCrypt.hashpw(request.getPassword()));
        user.setRole(DEFAULT_ROLE);
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException ex) {
            // selectByUsername 检查与 insert 之间存在竞态，并发同名注册会撞 DB
            // unique 约束抛裸异常，这里转成友好文案
            throw new BusinessException(ErrorCode.CONFLICT, "用户名已存在");
        }
        log.info("User registered: id={}, username={}, role={}", user.getId(), user.getUsername(), user.getRole());
        return login(buildLoginRequest(request.getUsername(), request.getPassword()));
    }

    /**
     * 空库时预置初始管理员。凭据为空、表非空或用户名已存在都视为「无需创建」。
     *
     * <p>事务级 advisory lock 保证多实例同时启动时只有一个实例执行 count→insert，
     * 避免两个实例各插入一个 admin。</p>
     *
     * @return 是否创建了管理员
     */
    @Transactional
    public boolean bootstrapAdminIfEmpty(String username, String password) {
        if (!StringUtils.hasText(username) || !StringUtils.hasText(password)) {
            log.warn("Bootstrap admin skipped: APP_BOOTSTRAP_ADMIN_USERNAME / PASSWORD not configured. "
                    + "Create an admin out-of-band or set them for the first boot.");
            return false;
        }
        try {
            validatePasswordPolicy(password);
        } catch (BusinessException ex) {
            // 不阻断启动（可能是升级既有部署），但必须让部署方看到弱口令风险
            log.warn("Bootstrap admin password does not meet the password policy: {}", ex.getMessage());
        }
        userMapper.acquireBootstrapLock();
        if (userMapper.count() > 0) {
            return false;
        }
        if (userMapper.selectByUsername(username) != null) {
            return false;
        }
        User admin = new User();
        admin.setUsername(username);
        admin.setPasswordHash(BCrypt.hashpw(password));
        admin.setRole(ADMIN_ROLE);
        try {
            userMapper.insert(admin);
            log.info("Bootstrap admin created: username={}", username);
            return true;
        } catch (DuplicateKeyException ex) {
            // 另一个实例已抢先插入同一用户名：幂等处理
            log.info("Bootstrap admin already created by another instance: username={}", username);
            return false;
        }
    }

    public LoginResponse login(LoginRequest request) {
        User user = userMapper.selectByUsername(request.getUsername());
        if (user == null) {
            // 固定成本：无论用户是否存在都做一次 BCrypt，避免按耗时枚举用户名
            BCrypt.checkpw(request.getPassword(), DUMMY_HASH);
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "用户名或密码错误");
        }
        // 先校验口令、再区分锁定：锁定提示只对「口令正确」的用户出现，
        // 不给攻击者提供「该用户名存在且已锁定」的枚举信号。
        if (!BCrypt.checkpw(request.getPassword(), user.getPasswordHash())) {
            // 失败计数与锁定时间在同一条 UPDATE 中原子写入；锁定期间不延长锁定
            userMapper.recordLoginFailure(user.getId(), lockoutMaxAttempts,
                    LocalDateTime.now().plusMinutes(lockoutMinutes));
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "用户名或密码错误");
        }
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(LocalDateTime.now())) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "登录失败次数过多，账号已临时锁定，请稍后再试");
        }
        if (Boolean.FALSE.equals(user.getEnabled())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "账号已停用，请联系管理员");
        }
        userMapper.resetLoginFailures(user.getId());
        StpUtil.login(user.getId());
        // 角色写入登录会话：UserContext.currentRole() 与前端按角色渲染菜单都从这里取
        String role = normalizeRole(user.getRole());
        StpUtil.getSession().set("role", role);
        String token = StpUtil.getTokenValue();
        log.info("User login: id={}, username={}", user.getId(), user.getUsername());
        return new LoginResponse(token, user.getId(), user.getUsername(), role);
    }

    /**
     * 角色统一小写（trim 后）：兼容历史大写数据（V1/V2 默认值 'USER'）与
     * Sa-Token {@code checkRole("admin")} 的精确匹配。空值回落到普通用户。
     */
    public static String normalizeRole(String role) {
        if (role == null || role.isBlank()) {
            return DEFAULT_ROLE;
        }
        return role.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 口令策略：长度、BCrypt 字节上限与最基本的弱口令检查。
     *
     * <p>服务层再校验一次而不是只依赖 DTO 注解：{@code register} 也可能被内部代码调用。</p>
     */
    void validatePasswordPolicy(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "密码至少 " + MIN_PASSWORD_LENGTH + " 位");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "密码过长（BCrypt 最多处理 " + BCRYPT_MAX_BYTES + " 字节）");
        }
        String lower = password.toLowerCase(Locale.ROOT);
        if (COMMON_WEAK_PASSWORDS.contains(lower) || password.chars().distinct().count() < 3) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "密码过于简单，请使用更长且更多样的密码");
        }
    }

    public void logout() {
        // 先取 id 再登出：登出后 token 已失效，再取登录 id 必然抛 NotLoginException
        // 并被全局异常处理器映射成 401（“登出成功却返回失败”）。
        Long loginId = null;
        try {
            loginId = StpUtil.getLoginIdAsLong();
        } catch (RuntimeException ignored) {
            // 未登录时登出应保持幂等
        }
        StpUtil.logout();
        log.info("User logout: id={}", loginId);
    }

    public UserInfoResponse currentUser() {
        Long userId = StpUtil.getLoginIdAsLong();
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        UserInfoResponse resp = new UserInfoResponse();
        resp.setUserId(user.getId());
        resp.setUsername(user.getUsername());
        resp.setRole(normalizeRole(user.getRole()));
        return resp;
    }

    public Long currentUserId() {
        return StpUtil.getLoginIdAsLong();
    }

    private LoginRequest buildLoginRequest(String username, String password) {
        LoginRequest req = new LoginRequest();
        req.setUsername(username);
        req.setPassword(password);
        return req;
    }
}