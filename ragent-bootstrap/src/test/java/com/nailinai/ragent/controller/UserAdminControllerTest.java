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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserAdminControllerTest {

    @Mock
    private UserAdminService userAdminService;
    @Mock
    private AuditService auditService;

    private UserAdminController controller;
    private HttpServletResponse response;

    @BeforeEach
    void setUp() {
        controller = new UserAdminController(userAdminService, auditService);
        response = mock(HttpServletResponse.class);
    }

    @Test
    @DisplayName("列表禁缓存并返回分页结构")
    void listNoStoreAndReturnsPage() {
        AdminUserPageResponse page = new AdminUserPageResponse(List.of(response(5L, "bob", "user", true)), 1L, 50, 0);
        when(userAdminService.list("bo", 50, 0)).thenReturn(page);

        Result<AdminUserPageResponse> result = controller.list("bo", 50, 0, response);

        assertThat(result.getData().getTotal()).isEqualTo(1L);
        assertThat(result.getData().getItems()).hasSize(1);
        verify(response).setHeader("Cache-Control", "no-store");
    }

    @Test
    @DisplayName("改角色写审计并传递当前操作人")
    void updateRoleAudits() {
        when(userAdminService.updateRole(5L, "admin", 9L)).thenReturn(response(5L, "bob", "admin", true));
        UpdateUserRoleRequest request = new UpdateUserRoleRequest();
        request.setRole("admin");

        try (MockedStatic<UserContext> userContext = mockStatic(UserContext.class)) {
            userContext.when(UserContext::currentUserId).thenReturn(9L);
            Result<AdminUserResponse> result = controller.updateRole(5L, request);
            assertThat(result.getData().getRole()).isEqualTo("admin");
        }

        verify(auditService).record("user.role_change", "user", "5", "SUCCESS",
                Map.of("username", "bob", "role", "admin"));
    }

    @Test
    @DisplayName("停用/启用写不同审计动作")
    void updateStatusAuditsEnableOrDisable() {
        when(userAdminService.updateEnabled(5L, false, 9L)).thenReturn(response(5L, "bob", "user", false));
        when(userAdminService.updateEnabled(6L, true, 9L)).thenReturn(response(6L, "carol", "user", true));
        UpdateUserStatusRequest disable = new UpdateUserStatusRequest();
        disable.setEnabled(false);
        UpdateUserStatusRequest enable = new UpdateUserStatusRequest();
        enable.setEnabled(true);

        try (MockedStatic<UserContext> userContext = mockStatic(UserContext.class)) {
            userContext.when(UserContext::currentUserId).thenReturn(9L);
            controller.updateStatus(5L, disable);
            controller.updateStatus(6L, enable);
        }

        verify(auditService).record("user.disable", "user", "5", "SUCCESS",
                Map.of("username", "bob", "enabled", false));
        verify(auditService).record("user.enable", "user", "6", "SUCCESS",
                Map.of("username", "carol", "enabled", true));
    }

    @Test
    @DisplayName("解锁写审计")
    void unlockAudits() {
        when(userAdminService.unlock(5L)).thenReturn(response(5L, "bob", "user", true));

        Result<AdminUserResponse> result = controller.unlock(5L);

        assertThat(result.getData().getId()).isEqualTo(5L);
        verify(auditService).record("user.unlock", "user", "5", "SUCCESS",
                Map.of("username", "bob"));
    }

    private AdminUserResponse response(Long id, String username, String role, boolean enabled) {
        return AdminUserResponse.builder()
                .id(id)
                .username(username)
                .role(role)
                .enabled(enabled)
                .locked(false)
                .build();
    }
}
