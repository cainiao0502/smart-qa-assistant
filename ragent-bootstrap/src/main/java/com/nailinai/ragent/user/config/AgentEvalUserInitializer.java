package com.nailinai.ragent.user.config;

import cn.dev33.satoken.secure.BCrypt;
import com.nailinai.ragent.user.entity.User;
import com.nailinai.ragent.user.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Agent 轨迹评估专用账号初始化（仅在 {@code app.agent-eval.enabled=true} 时生效）。
 *
 * <p>CI 的评估库是全新空库：{@code seed.sql} 里的知识库 owner_user_id=1，
 * 但 t_user 表没有 id=1 的用户，评估脚本就无法登录。本初始化器在空库上创建
 * 第一个用户（id=1），使「评估账号」与「知识库 owner」对齐。</p>
 *
 * <p><b>安全边界</b>：默认关闭，密码只从环境变量读取，且账号角色固定为普通 user；
 * 生产环境绝不应开启。若密码为空则跳过并告警，不影响正常启动。</p>
 */
@Component
@ConditionalOnProperty(prefix = "app.agent-eval", name = "enabled", havingValue = "true")
public class AgentEvalUserInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AgentEvalUserInitializer.class);

    private final UserMapper userMapper;
    private final String username;
    private final String password;

    public AgentEvalUserInitializer(UserMapper userMapper,
                                    @Value("${app.agent-eval.username:agent-eval}") String username,
                                    @Value("${app.agent-eval.password:}") String password) {
        this.userMapper = userMapper;
        this.username = username;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!StringUtils.hasText(password)) {
            log.warn("app.agent-eval.enabled=true but app.agent-eval.password is empty; "
                    + "skip evaluation user initialization.");
            return;
        }
        if (userMapper.selectByUsername(username) != null) {
            log.info("Agent evaluation user '{}' already exists; skip creation.", username);
            return;
        }
        User user = new User();
        user.setUsername(username);
        user.setPasswordHash(BCrypt.hashpw(password));
        user.setRole("user");
        userMapper.insert(user);
        log.info("Agent evaluation user '{}' created with id={} (role=user).", username, user.getId());
    }
}