package com.nailinai.ragent.user.config;

import com.nailinai.ragent.mapper.AgentRunMapper;
import com.nailinai.ragent.mapper.ChatMessageMapper;
import com.nailinai.ragent.mapper.KnowledgeBaseMapper;
import com.nailinai.ragent.user.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 历史数据归属补领：把 owner_user_id 仍为 NULL 的知识库/消息/运行归给唯一的用户。
 *
 * <p>V2 给这三张表加了 owner_user_id 却没有回填，而所有读路径都按 owner 过滤；
 * V8 迁移只能在「库中已有 admin」时回填。全新部署时 admin 由
 * {@link BootstrapAdminInitializer} 在迁移之后创建，此时 V8 已跑过，
 * 于是 seeded 的 default_kb 与任何 pre-existing 数据仍是无主状态。</p>
 *
 * <p>这里补上那一段。为避免误把多租户数据判给某一个人，只在
 * <b>全库恰好只有一个用户</b> 时执行——这正是单租户时代遗留数据的形状。
 * 多于一个用户时保持 NULL（fail-closed），由管理员自行处理。</p>
 *
 * <p>顺序：必须晚于 {@link BootstrapAdminInitializer}，否则全新部署时
 * 用户表还是空的、唯一的用户正是刚刚创建出来的管理员。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class LegacyOwnerBackfill implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LegacyOwnerBackfill.class);

    private final UserMapper userMapper;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final ChatMessageMapper chatMessageMapper;
    private final AgentRunMapper agentRunMapper;

    public LegacyOwnerBackfill(UserMapper userMapper,
                               KnowledgeBaseMapper knowledgeBaseMapper,
                               ChatMessageMapper chatMessageMapper,
                               AgentRunMapper agentRunMapper) {
        this.userMapper = userMapper;
        this.knowledgeBaseMapper = knowledgeBaseMapper;
        this.chatMessageMapper = chatMessageMapper;
        this.agentRunMapper = agentRunMapper;
    }

    @Override
    public void run(ApplicationArguments args) {
        long userCount = userMapper.count();
        if (userCount == 0) {
            return;
        }
        if (userCount > 1) {
            log.debug("Skip legacy owner backfill: {} users exist, ownership is ambiguous", userCount);
            return;
        }
        Long soleUserId = userMapper.selectSoleUserId();
        if (soleUserId == null) {
            return;
        }
        int kbs = knowledgeBaseMapper.claimOwnerless(soleUserId);
        int messages = chatMessageMapper.claimOwnerless(soleUserId);
        int runs = agentRunMapper.claimOwnerless(soleUserId);
        if (kbs + messages + runs > 0) {
            log.info("Claimed legacy ownerless rows for sole user {}: kb={}, messages={}, runs={}",
                    soleUserId, kbs, messages, runs);
        }
    }
}
