package com.nailinai.ragent.user.config;

import com.nailinai.ragent.user.entity.User;
import com.nailinai.ragent.user.mapper.UserMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StpInterfaceImplTest {

    @Mock
    private UserMapper userMapper;

    private StpInterfaceImpl stpInterface;

    @BeforeEach
    void setUp() {
        stpInterface = new StpInterfaceImpl(userMapper);
    }

    @Test
    @DisplayName("角色统一小写后返回，兼容历史大写数据")
    void roleIsNormalizedToLowercase() {
        User user = new User();
        user.setRole(" ADMIN ");
        when(userMapper.selectById(1L)).thenReturn(user);

        assertThat(stpInterface.getRoleList(1L, "login")).containsExactly("admin");
    }

    @Test
    @DisplayName("空角色或用户不存在返回空角色列表")
    void missingUserOrRoleReturnsEmpty() {
        when(userMapper.selectById(1L)).thenReturn(null);
        assertThat(stpInterface.getRoleList(1L, "login")).isEmpty();

        User noRole = new User();
        when(userMapper.selectById(2L)).thenReturn(noRole);
        assertThat(stpInterface.getRoleList(2L, "login")).isEmpty();
    }
}
