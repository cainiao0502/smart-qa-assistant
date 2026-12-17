package com.nailinai.ragent.user.service;

/**
 * 吊销用户的登录会话。
 *
 * <p>抽成接口是为了让用户管理服务可以在单测中脱离 Sa-Token 上下文运行；
 * 生产实现调用 {@code StpUtil.kickout(userId)} 使该用户所有 token 立即失效。</p>
 */
public interface UserSessionRevoker {

    void revokeAll(Long userId);
}
