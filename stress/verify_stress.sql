-- =====================================================================
-- resume-ai-coach 本地并发压测：数据准备与压后核账脚本（仅限本地 dev 数据库执行）
-- 使用方法：先单独执行【第 1 部分】完成数据准备，再运行 JMeter 对应场景；
--           压测结束后单独执行【第 2 部分】进行核账。
-- 注意：请将下面 SQL 中的 'stress_test@example.com' 全部替换为 JWT_TOKEN 对应压测账号的真实邮箱！
-- =====================================================================


-- ==================== 第 1 部分：压测前数据准备 ====================

-- 1.1 准备压测卡密 STRESS-CDKEY-001（面值 100 积分；若已存在则重置回 UNUSED 方便重复压测）
INSERT INTO cdkey_codes (code, credits, status)
VALUES ('STRESS-CDKEY-001', 100, 'UNUSED')
ON CONFLICT (code) DO UPDATE
SET status = 'UNUSED', used_by = NULL, used_at = NULL;

-- 1.2 重置压测账号余额为 200 且 frozen=0
UPDATE users
SET balance_credits = 200,
    frozen_credits = 0,
    version = version + 1
WHERE email = 'stress_test@example.com';

-- 1.3 （可选）如需重复压测场景4「注册接口IP限流」，60 秒窗口内重跑会被旧计数直接拦截。
--      可在 Redis 执行：DEL rate_limit:AuthController.register:IP:127.0.0.1 （或重启容器/等待 60 秒过期）


-- ==================== 第 2 部分：压测后一键核账 ====================

-- 2.1 users 表当前余额与冻结额（约束检查：non_negative_ok 必须均为 t）
SELECT id,
       email,
       balance_credits,
       frozen_credits,
       balance_credits + frozen_credits AS total_assets,
       (balance_credits >= 0 AND frozen_credits >= 0) AS non_negative_ok,
       version
FROM users
WHERE email = 'stress_test@example.com';

-- 2.2 卡密状态与使用归属（场景1预期：code = STRESS-CDKEY-001 仅 1 行，status = USED）
SELECT code, credits, status, used_by, used_at
FROM cdkey_codes
WHERE code = 'STRESS-CDKEY-001';

-- 2.3 credit_ledger 关键流水条数统计
--      场景1预期：cdkey_recharge_ledger_count <= 1（防重兑核心指标）
--      场景2预期（单独运行场景2时）：stress_freeze_count = 10，stress_frozen_total = 200
SELECT
    COUNT(*) FILTER (
        WHERE idempotency_key = 'CDKEY:STRESS-CDKEY-001'
    ) AS cdkey_recharge_ledger_count,
    COALESCE(SUM(delta_credits) FILTER (
        WHERE idempotency_key = 'CDKEY:STRESS-CDKEY-001'
    ), 0) AS cdkey_recharge_credits,
    COUNT(*) FILTER (
        WHERE biz_type = 'FREEZE' AND idempotency_key LIKE 'FREEZE:STRESS:%'
    ) AS stress_freeze_count,
    COALESCE(-SUM(delta_credits) FILTER (
        WHERE biz_type = 'FREEZE' AND idempotency_key LIKE 'FREEZE:STRESS:%'
    ), 0) AS stress_frozen_total
FROM credit_ledger
WHERE user_id = (SELECT id FROM users WHERE email = 'stress_test@example.com');

-- 2.4 场景4「注册接口IP限流50并发」核账：压测注册成功的新用户数（60 秒窗口内预期 <= 5）
SELECT COUNT(*) AS stress_registered_users
FROM users
WHERE email LIKE '%@test.com'
  AND starts_with(email, 'stress_');

-- 2.5 综合账平校验（基于第 1 部分已将余额重置为 200、frozen 重置为 0 的前提）：
--      账面关系：balance = 200 + 卡密入账 - 压测冻结总额；frozen = 压测冻结总额（压测冻结接口不触发结算/退款）
WITH ledger_stat AS (
    SELECT
        COALESCE(SUM(delta_credits) FILTER (
            WHERE idempotency_key = 'CDKEY:STRESS-CDKEY-001'
        ), 0) AS cdkey_delta,
        COALESCE(-SUM(delta_credits) FILTER (
            WHERE biz_type = 'FREEZE' AND idempotency_key LIKE 'FREEZE:STRESS:%'
        ), 0) AS freeze_sum,
        COUNT(*) FILTER (
            WHERE idempotency_key = 'CDKEY:STRESS-CDKEY-001'
        ) AS cdkey_cnt
    FROM credit_ledger
    WHERE user_id = (SELECT id FROM users WHERE email = 'stress_test@example.com')
), user_row AS (
    SELECT balance_credits, frozen_credits
    FROM users
    WHERE email = 'stress_test@example.com'
)
SELECT
    u.balance_credits AS actual_balance,
    (200 + s.cdkey_delta - s.freeze_sum) AS expected_balance,
    u.frozen_credits AS actual_frozen,
    s.freeze_sum AS expected_frozen,
    (u.balance_credits >= 0 AND u.frozen_credits >= 0) AS non_negative_ok,
    (s.cdkey_cnt <= 1) AS cdkey_idempotent_ok,
    (u.balance_credits = 200 + s.cdkey_delta - s.freeze_sum) AS balance_match_ok,
    (u.frozen_credits = s.freeze_sum) AS frozen_match_ok
FROM user_row u
CROSS JOIN ledger_stat s;
