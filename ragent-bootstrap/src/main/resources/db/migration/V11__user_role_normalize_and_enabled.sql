-- 账号角色与启停管理：
-- 1) 统一角色值为小写。V1/V2 的列默认值是大写 'USER'，而代码常量与 Sa-Token
--    checkRole("admin") 使用小写，历史行若存了大写值会在鉴权时出现不一致。
UPDATE t_user
SET role = LOWER(BTRIM(role))
WHERE role IS NOT NULL AND role <> LOWER(BTRIM(role));

ALTER TABLE t_user ALTER COLUMN role SET DEFAULT 'user';

-- 2) 账号启用状态。停用后禁止登录并吊销会话/API Key；默认启用兼容存量账号。
ALTER TABLE t_user ADD COLUMN IF NOT EXISTS enabled BOOLEAN NOT NULL DEFAULT TRUE;
