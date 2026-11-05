package com.nailinai.ragent.user.config;

import com.nailinai.ragent.user.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 启动时预置初始管理员。
 *
 * <p>用 {@link ApplicationRunner} 而不是把逻辑塞进注册链路：启动期只做一次幂等检查，
 * 表非空直接跳过；凭据未配置只告警，不影响应用启动。</p>
 *
 * <p>必须早于 {@link LegacyOwnerBackfill}：后者只在「全库恰好一个用户」时补领无主数据，
 * 而全新部署的这个用户就是这里刚创建的管理员。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class BootstrapAdminInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminInitializer.class);

    private final UserService userService;
    private final BootstrapAdminProperties properties;

    public BootstrapAdminInitializer(UserService userService, BootstrapAdminProperties properties) {
        this.userService = userService;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean created = userService.bootstrapAdminIfEmpty(properties.getUsername(), properties.getPassword());
        if (!created && properties.getUsername() != null && !properties.getUsername().isBlank()) {
            log.info("Bootstrap admin not created (table not empty or already exists)");
        }
    }
}
