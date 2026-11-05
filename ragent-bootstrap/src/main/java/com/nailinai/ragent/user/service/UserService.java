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

@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);
    private static final String DEFAULT_ROLE = "user";
    private static final String ADMIN_ROLE = "admin";

    private final UserMapper userMapper;

    /** 自助注册开关：生产可关闭，初始管理员走环境变量预置。 */
    private boolean registrationEnabled = true;

    public UserService(UserMapper userMapper) {
        this.userMapper = userMapper;
    }

    @Value("${app.registration.enabled:true}")
    public void setRegistrationEnabled(boolean registrationEnabled) {
        this.registrationEnabled = registrationEnabled;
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
        if (user == null || !BCrypt.checkpw(request.getPassword(), user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED, "用户名或密码错误");
        }
        StpUtil.login(user.getId());
        // 角色写入登录会话：UserContext.currentRole() 与前端按角色渲染菜单都从这里取
        StpUtil.getSession().set("role", user.getRole() == null ? DEFAULT_ROLE : user.getRole());
        String token = StpUtil.getTokenValue();
        log.info("User login: id={}, username={}", user.getId(), user.getUsername());
        return new LoginResponse(token, user.getId(), user.getUsername(), user.getRole());
    }

    public void logout() {
        StpUtil.logout();
        log.info("User logout: id={}", StpUtil.getLoginIdAsLong());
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
        resp.setRole(user.getRole());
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