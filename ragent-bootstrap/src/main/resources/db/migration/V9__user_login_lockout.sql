-- 登录失败锁定：连续失败达到阈值后锁定一段时间，成功登录后清零。
-- 阈值/时长由 app.auth.lockout.*（APP_AUTH_LOCKOUT_*）控制，列结构对单实例与多实例一致。
ALTER TABLE t_user ADD COLUMN IF NOT EXISTS failed_login_attempts INT NOT NULL DEFAULT 0;
ALTER TABLE t_user ADD COLUMN IF NOT EXISTS locked_until TIMESTAMP;
