package com.nailinai.ragent.controller;

import com.nailinai.ragent.audit.AuditService;
import com.nailinai.ragent.framework.common.Result;
import com.nailinai.ragent.user.context.UserContext;
import com.nailinai.ragent.user.dto.AdminUserPageResponse;
import com.nailinai.ragent.user.dto.AdminUserResponse;
import com.nailinai.ragent.user.dto.UpdateUserRoleRequest;
import com.nailinai.ragent.user.dto.UpdateUserStatusRequest;
import com.nailinai.ragent.user.service.UserAdminService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 管理端用户管理。路径在 {@code AsyncSafeSaInterceptor} 的 admin-only 墙内。
 *
 * <p>列表只返回管理所需字段（不含密码哈希）；改角色 / 启停 / 解锁均写审计日志。</p>
 */
@RestController
@RequestMapping("/api/admin/users")
public class UserAdminController {

    private static final String RESOURCE_TYPE = "user";

    private final UserAdminService userAdminService;
    private final AuditService auditService;

    public UserAdminController(UserAdminService userAdminService, AuditService auditService) {
        this.userAdminService = userAdminService;
        this.auditService = auditService;
    }

    @GetMapping
    public Result<AdminUserPageResponse> list(@RequestParam(required = false) String query,
                                              @RequestParam(defaultValue = "50") int limit,
                                              @RequestParam(defaultValue = "0") int offset,
                                              HttpServletResponse response) {
        noStore(response);
        return Result.success(userAdminService.list(query, limit, offset));
    }

    @PatchMapping("/{id}/role")
    public Result<AdminUserResponse> updateRole(@PathVariable Long id,
                                                @Valid @RequestBody UpdateUserRoleRequest request) {
        AdminUserResponse updated = userAdminService.updateRole(id, request.getRole(), UserContext.currentUserId());
        auditService.record("user.role_change", RESOURCE_TYPE, String.valueOf(id), "SUCCESS",
                Map.of("username", updated.getUsername(), "role", updated.getRole()));
        return Result.success(updated);
    }

    @PatchMapping("/{id}/status")
    public Result<AdminUserResponse> updateStatus(@PathVariable Long id,
                                                  @Valid @RequestBody UpdateUserStatusRequest request) {
        boolean enabled = Boolean.TRUE.equals(request.getEnabled());
        AdminUserResponse updated = userAdminService.updateEnabled(id, enabled, UserContext.currentUserId());
        auditService.record(enabled ? "user.enable" : "user.disable", RESOURCE_TYPE, String.valueOf(id),
                "SUCCESS", Map.of("username", updated.getUsername(), "enabled", updated.getEnabled()));
        return Result.success(updated);
    }

    @PostMapping("/{id}/unlock")
    public Result<AdminUserResponse> unlock(@PathVariable Long id) {
        AdminUserResponse updated = userAdminService.unlock(id);
        auditService.record("user.unlock", RESOURCE_TYPE, String.valueOf(id), "SUCCESS",
                Map.of("username", updated.getUsername()));
        return Result.success(updated);
    }

    private void noStore(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }
}
