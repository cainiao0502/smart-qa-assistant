package com.nailinai.ragent.user.service;

import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import com.nailinai.ragent.mapper.ApiKeyMapper;
import com.nailinai.ragent.user.dto.AdminUserPageResponse;
import com.nailinai.ragent.user.dto.AdminUserResponse;
import com.nailinai.ragent.user.entity.User;
import com.nailinai.ragent.user.mapper.UserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 管理端用户管理：列表、改角色、启停、解锁登录锁定。
 *
 * <p>安全约束：</p>
 * <ul>
 *   <li>不能修改自己的角色，也不能停用自己的账号，避免管理员把自己锁在门外；</li>
 *   <li>降级或停用最后一个启用的管理员直接拒绝；</li>
 *   <li>改角色、停用后吊销该用户会话（改角色后需重新登录以刷新前端角色缓存），
 *       停用同时吊销其名下 API Key；</li>
 *   <li>所有写操作由 {@code UserAdminController} 写审计日志。</li>
 * </ul>
 */
@Service
public class UserAdminService {

    private static final Set<String> ALLOWED_ROLES = Set.of(
            UserService.ADMIN_ROLE, UserService.DEFAULT_ROLE);

    private static final int MAX_PAGE_SIZE = 200;

    private final UserMapper userMapper;
    private final UserSessionRevoker sessionRevoker;
    private final ApiKeyMapper apiKeyMapper;

    public UserAdminService(UserMapper userMapper,
                            UserSessionRevoker sessionRevoker,
                            ApiKeyMapper apiKeyMapper) {
        this.userMapper = userMapper;
        this.sessionRevoker = sessionRevoker;
        this.apiKeyMapper = apiKeyMapper;
    }

    public AdminUserPageResponse list(String query, int limit, int offset) {
        int safeLimit = Math.max(1, Math.min(limit, MAX_PAGE_SIZE));
        int safeOffset = Math.max(0, offset);
        String normalizedQuery = query == null ? null : query.trim();
        if (normalizedQuery != null && normalizedQuery.isEmpty()) {
            normalizedQuery = null;
        }
        List<AdminUserResponse> items = userMapper.selectPage(normalizedQuery, safeLimit, safeOffset)
                .stream()
                .map(this::toResponse)
                .toList();
        long total = userMapper.countByQuery(normalizedQuery);
        return new AdminUserPageResponse(items, total, safeLimit, safeOffset);
    }

    @Transactional
    public AdminUserResponse updateRole(Long targetId, String role, Long actorId) {
        String nextRole = UserService.normalizeRole(role);
        if (!ALLOWED_ROLES.contains(nextRole)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "角色必须是 admin 或 user");
        }
        User target = requireUser(targetId);
        if (targetId.equals(actorId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能修改自己的角色，请由其他管理员操作");
        }
        String currentRole = UserService.normalizeRole(target.getRole());
        if (nextRole.equals(currentRole)) {
            return toResponse(target);
        }
        if (UserService.ADMIN_ROLE.equals(currentRole)
                && isEnabled(target)
                && userMapper.lockEnabledAdminIds().size() <= 1) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "至少保留一个启用的管理员");
        }
        userMapper.updateRole(targetId, nextRole);
        // 角色变更后旧 token 的会话属性仍缓存旧角色，吊销后重新登录即可同步前后端
        sessionRevoker.revokeAll(targetId);
        target.setRole(nextRole);
        return toResponse(target);
    }

    @Transactional
    public AdminUserResponse updateEnabled(Long targetId, boolean enabled, Long actorId) {
        User target = requireUser(targetId);
        if (!enabled && targetId.equals(actorId)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能停用当前登录账号");
        }
        if (isEnabled(target) == enabled) {
            return toResponse(target);
        }
        if (!enabled
                && UserService.ADMIN_ROLE.equals(UserService.normalizeRole(target.getRole()))
                && userMapper.lockEnabledAdminIds().size() <= 1) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "至少保留一个启用的管理员");
        }
        userMapper.updateEnabled(targetId, enabled);
        target.setEnabled(enabled);
        if (!enabled) {
            sessionRevoker.revokeAll(targetId);
            apiKeyMapper.revokeAllByUser(targetId);
        }
        return toResponse(target);
    }

    @Transactional
    public AdminUserResponse unlock(Long targetId) {
        User target = requireUser(targetId);
        userMapper.unlock(targetId);
        target.setFailedLoginAttempts(0);
        target.setLockedUntil(null);
        return toResponse(target);
    }

    private User requireUser(Long id) {
        User user = id == null ? null : userMapper.selectById(id);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        return user;
    }

    private boolean isEnabled(User user) {
        return user.getEnabled() == null || user.getEnabled();
    }

    private AdminUserResponse toResponse(User user) {
        boolean locked = user.getLockedUntil() != null
                && user.getLockedUntil().isAfter(LocalDateTime.now());
        return AdminUserResponse.builder()
                .id(user.getId())
                .username(user.getUsername())
                .role(UserService.normalizeRole(user.getRole()))
                .enabled(isEnabled(user))
                .locked(locked)
                .failedLoginAttempts(user.getFailedLoginAttempts())
                .lockedUntil(user.getLockedUntil())
                .createdAt(user.getCreatedAt())
                .updatedAt(user.getUpdatedAt())
                .build();
    }
}
