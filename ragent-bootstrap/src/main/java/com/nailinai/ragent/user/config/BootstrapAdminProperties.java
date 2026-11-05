package com.nailinai.ragent.user.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 初始管理员预置配置。
 *
 * <p>只在 {@code t_user} 为空时创建一次。凭据留空表示不预置——
 * 此时新部署只能注册普通用户，不会出现「第一个注册者自动成为管理员」的提权面。</p>
 */
@Component
@ConfigurationProperties(prefix = "app.bootstrap-admin")
public class BootstrapAdminProperties {

    private String username = "";
    private String password = "";

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }
}
