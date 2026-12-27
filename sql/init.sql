-- 0. 开启 PostgreSQL 扩展
CREATE EXTENSION IF NOT EXISTS vector;
CREATE EXTENSION IF NOT EXISTS hstore;
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

-- 1. 用户与积分钱包表（整数积分防浮点精度问题；balance + frozen 支持两阶段冻结扣款）
CREATE TABLE users (
    id              BIGSERIAL PRIMARY KEY,
    email           VARCHAR(128) UNIQUE NOT NULL,
    password_hash   VARCHAR(255) NOT NULL,
    balance_credits INT NOT NULL DEFAULT 20 CHECK (balance_credits >= 0),
    frozen_credits  INT NOT NULL DEFAULT 0  CHECK (frozen_credits >= 0),
    version         INT NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 2. 简历文档表（file_hash 实现同文件秒传与缓存复用）
CREATE TABLE resume_documents (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT NOT NULL REFERENCES users(id),
    file_name       VARCHAR(255) NOT NULL,
    file_hash       CHAR(64) NOT NULL,
    oss_url         VARCHAR(512) NOT NULL,
    parse_status    VARCHAR(16) NOT NULL DEFAULT 'PENDING', -- PENDING/PARSING/SUCCESS/FAILED
    raw_text        TEXT,
    structured_json JSONB,
    deleted_at      TIMESTAMPTZ,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_resume_user_hash ON resume_documents(user_id, file_hash);
-- 兼容存量数据库：已存在 resume_documents 表但无 deleted_at 字段时幂等补齐（软删除）
ALTER TABLE resume_documents ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ;

-- 3. 简历诊断任务表（记录模型、Prompt 版本与 Token 消耗，支撑成本监控与缓存命中）
CREATE TABLE diagnosis_tasks (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT NOT NULL,
    resume_id       BIGINT NOT NULL REFERENCES resume_documents(id),
    target_role     VARCHAR(64) NOT NULL,
    jd_hash         CHAR(64) NOT NULL,
    jd_text         TEXT,
    status          VARCHAR(16) NOT NULL DEFAULT 'INIT', -- INIT/RUNNING/SUCCESS/FAILED
    report_content  TEXT,
    prompt_version  VARCHAR(32) NOT NULL,
    model_used      VARCHAR(64),
    tokens_in       INT DEFAULT 0,
    tokens_out      INT DEFAULT 0,
    cost_credits    INT NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_diag_cache ON diagnosis_tasks(resume_id, jd_hash, status);
CREATE INDEX idx_diag_zombie ON diagnosis_tasks(status, created_at);

-- 4. 模拟面试会话表
CREATE TABLE interview_sessions (
    id                 BIGSERIAL PRIMARY KEY,
    user_id            BIGINT NOT NULL,
    resume_id          BIGINT NOT NULL REFERENCES resume_documents(id),
    target_role        VARCHAR(64) NOT NULL,
    question_tree_json JSONB NOT NULL, -- 预生成的3层项目深挖追问树
    history_summary    TEXT,           -- 早期对话压缩摘要，控制上下文 Token
    current_round      INT NOT NULL DEFAULT 0,
    max_rounds         INT NOT NULL DEFAULT 6,
    status             VARCHAR(16) NOT NULL DEFAULT 'ACTIVE', -- ACTIVE/FINISHED/ABORTED
    summary_report     JSONB,
    cost_credits       INT NOT NULL,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 5. 模拟面试消息表
CREATE TABLE interview_messages (
    id          BIGSERIAL PRIMARY KEY,
    session_id  BIGINT NOT NULL REFERENCES interview_sessions(id),
    role        VARCHAR(16) NOT NULL, -- INTERVIEWER/CANDIDATE/SYSTEM
    content     TEXT NOT NULL,
    round_no    INT NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_msg_session_round ON interview_messages(session_id, round_no);

-- 6. 积分流水账本表（唯一 idempotency_key 彻底杜绝重复扣款与重复退款）
CREATE TABLE credit_ledger (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT NOT NULL,
    biz_type        VARCHAR(32) NOT NULL, -- REGISTER_BONUS/RECHARGE/FREEZE/SETTLE/REFUND
    biz_id          VARCHAR(64) NOT NULL,
    idempotency_key VARCHAR(128) UNIQUE NOT NULL,
    delta_credits   INT NOT NULL,
    balance_after   INT NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_ledger_user ON credit_ledger(user_id, created_at DESC);

-- 7. 支付订单表
CREATE TABLE payment_orders (
    id           BIGSERIAL PRIMARY KEY,
    order_no     VARCHAR(64) UNIQUE NOT NULL,
    user_id      BIGINT NOT NULL,
    package_code VARCHAR(32) NOT NULL,
    amount_fen   INT NOT NULL,
    credits      INT NOT NULL,
    channel      VARCHAR(32) NOT NULL, -- CDKEY / LANTU / XUNHUPAY
    status       VARCHAR(16) NOT NULL DEFAULT 'CREATED', -- CREATED/PAID/CLOSED
    trade_no     VARCHAR(128),
    paid_at      TIMESTAMPTZ,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 8. 卡密兑换表（冷启动零门槛收款）
CREATE TABLE cdkey_codes (
    id          BIGSERIAL PRIMARY KEY,
    code        VARCHAR(64) UNIQUE NOT NULL,
    credits     INT NOT NULL,
    status      VARCHAR(16) NOT NULL DEFAULT 'UNUSED', -- UNUSED/USED/DISABLED
    used_by     BIGINT,
    used_at     TIMESTAMPTZ,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
