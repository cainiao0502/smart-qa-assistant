package com.nailinai.ragent.user.service;

import cn.dev33.satoken.stp.StpUtil;
import org.springframework.stereotype.Component;

@Component
public class SaTokenUserSessionRevoker implements UserSessionRevoker {

    @Override
    public void revokeAll(Long userId) {
        if (userId == null) {
            return;
        }
        StpUtil.kickout(userId);
    }
}
