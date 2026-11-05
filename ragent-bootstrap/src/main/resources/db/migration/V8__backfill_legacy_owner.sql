-- ============================================================================
-- V8：历史数据 owner_user_id 回填。
--
-- 背景：V2 给 knowledge_base / chat_message / agent_run 加了 owner_user_id，
-- 但没有回填。升级前创建的这些行 owner 为 NULL，而所有读路径都按 owner 过滤
-- （assertSessionOwner、selectAccessible、检索 SQL 的 owner_user_id = ?），
-- 结果是「升级后老数据全部看不见」。
--
-- 回填口径：仅在库中已有管理员时，把 NULL owner 的行归给最早的 admin。
--   - 单租户时代的数据本就属于同一个人，归给管理员是唯一可解释的选择；
--   - 没有 admin（例如全新库、管理员由环境变量在启动后创建）时保持 NULL，
--     由应用启动流程在「全库只有一个用户」时补领（LegacyOwnerBackfill）。
-- 该迁移幂等：只更新 owner_user_id IS NULL 的行，重复执行不会改归属。
-- ============================================================================

DO $$
DECLARE
    admin_id BIGINT;
BEGIN
    SELECT id INTO admin_id
    FROM t_user
    WHERE role = 'admin'
    ORDER BY id ASC
    LIMIT 1;

    IF admin_id IS NULL THEN
        RAISE NOTICE 'V8: no admin user yet, leaving owner_user_id NULL for application-level backfill';
        RETURN;
    END IF;

    UPDATE knowledge_base SET owner_user_id = admin_id WHERE owner_user_id IS NULL;
    UPDATE chat_message   SET owner_user_id = admin_id WHERE owner_user_id IS NULL;
    UPDATE agent_run      SET owner_user_id = admin_id WHERE owner_user_id IS NULL;

    RAISE NOTICE 'V8: backfilled legacy rows to admin id=%', admin_id;
END $$;
