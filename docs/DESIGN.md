# AI 简历诊断与深挖模拟面试官 — 完整产品与技术落地方案（2027 春招版）

> **文档版本**：v1.1（已补全工程目录、Docker/Maven/Nginx 启动配置、核心代码骨架与垂直切片开发流，可直接作为 `docs/DESIGN.md` 供 TRAE 读取）  
> **更新日期**：2026-12-25  
> **适用周期**：2026 年 12 月下旬 — 2027 年 2 月上旬（6 周 MVP 冲刺上线，赶在 2027 春招简历筛选高峰前交付）  
> **技术栈**：Java 17+ / Spring Boot 3.5 / Spring AI 1.1.0 / PostgreSQL 16 + pgvector / Redis 7 + Redisson / MyBatis / React + Vite + TypeScript + SSE / Docker

---

## 一、项目定位与目标

### 1.1 双重目标
1. **春招求职价值（替代简历旧项目）**：彻底替换简历中同质化严重的模板项目，将已有 Spring AI Agent 工程升级为具备**真实线上访问地址、真实并发交易账本、多模型容灾、RAG 增强与量化压测数据**的商业级 Java + AI 应用后端项目，精准匹配 2027 春招大/中厂的 **Java 后端开发** 与 **AI 应用工程化** 岗位。
2. **个人商业化盈利（微 SaaS 冷启动）**：切入应届生春招“投递无回音、项目不会深挖”的刚需痛点，采用“免费体验 1 次 + 积分按次付费”模式，在 2027 年 2–4 月春招流量高峰期完成首批种子用户获取与真实流水验证。

### 1.2 核心差异化
市面上的通用大模型直接审简历往往只给“多用量化数据”之类的泛泛建议。本产品通过 **岗位考点 RAG 知识库（pgvector）+ 简历结构化解析 + 3 层项目深挖追问树**，把“通用聊天”改造成面向程序员/应届生的**硬核技术面试模拟与 STAR 改写工具**。

---

## 二、MVP 功能范围与产品边界

### 2.1 核心闭环功能（MVP 必做）
1. **用户注册登录与积分钱包**
   - 邮箱 + 密码（或验证码）注册登录，JWT 无状态鉴权。
   - 新用户注册即送 **20 免费积分**（足够体验 1 次完整简历诊断，形成低门槛体验钩子）。
2. **简历上传与异步结构化解析**
   - 支持上传 PDF 简历（限制 ≤ 5MB、≤ 5 页），计算 `SHA-256` 哈希实现同文件秒传去重。
   - 后端使用 Apache PDFBox 提取纯文本，丢入异步队列调用轻量模型解析为标准 JSON（教育背景、实习经历、项目经历、技术栈）；开发期文件先存本地 `./uploads/`，上线前切换阿里云 OSS。
3. **JD 匹配诊断与 STAR 逐条改写（引流核心）**
   - 用户选择目标岗位（如 Java 后端、AI 应用开发）并粘贴目标 JD（支持默认标准 JD 画像）。
   - 结合 pgvector 检索岗位高频考点，SSE 流式输出：**综合匹配分、5 大维度扣分项、以及每条经历的“原文 vs STAR 改写版 + 改写理由”**。
4. **项目深挖模拟面试官（核心付费点）**
   - 基于解析后的项目 JSON，预生成一棵 **3 层项目追问树**（业务场景 → 技术选型与并发边界 → 线上故障排查与底层原理）。
   - 支持 6 轮实时流式对话模拟，结束后输出**面试复盘报告**（薄弱点清单 + 参考高分答法）。
5. **充值与卡密兑换中心**
   - MVP 第一阶段接入面包多/爱发电自动发卡密（CDKey），第二阶段无缝切换个人合规聚合支付回调自动加积分。

### 2.2 MVP 坚决砍掉的功能（防止 6 周内烂尾）
- **不做** 实时语音通话（ASR/TTS 延迟高、计费复杂，文字流式完全满足面试逻辑训练）。
- **不做** 在线可视化简历排版编辑器（输出结构化建议与一键复制 Markdown 即可）。
- **不做** 社区/论坛/面经广场（冷启动期无内容生态，分散开发精力）。
- **不做** 复杂多租户企业后台（个人单租户 + 极简管理员接口足够）。

---

## 三、系统总体架构与工程目录规范

### 3.1 总体架构图

```mermaid
flowchart LR
    FE["React 前端 (SSE流式渲染 + 简历上传)"] --> API["Spring Boot 3.5 API (JWT鉴权 + Redis令牌桶限流)"]
    API --> BIZ["业务编排层 (状态机 + 两阶段积分预扣减)"]
    BIZ --> MQ["Redis Stream / RabbitMQ (PDF异步解析削峰)"]
    BIZ --> AI["Spring AI 1.1 引擎 (多模型路由 + RAG召回)"]
    AI --> PG["PostgreSQL + pgvector (业务表 + 考点向量库)"]
    AI --> LLM1["主模型 (DeepSeek-V3)"]
    AI -.->|"首字前超时/429自动降级"| LLM2["备用模型 (Qwen-Plus)"]
    BIZ --> REDIS["Redis (Redisson分布式锁 + Hash结果缓存)"]
    API --> PAY["个人收款 (CDKey核销 / 聚合支付异步回调)"]
```

### 3.2 技术栈清单
| 层级 | 技术选型 | 选型理由 |
| :--- | :--- | :--- |
| 后端框架 | Java 17+ / Spring Boot 3.5 | 贴合春招主流要求，单体模块化迭代最快 |
| AI 编排 | Spring AI 1.1.0 | 原生支持 OpenAI 兼容多模型、流式 Flux、PgVectorStore |
| 主数据库 + 向量库 | PostgreSQL 16 + pgvector | 单库同时承载事务表与向量检索（HNSW），省去独立维护 Milvus 的服务器开销 |
| 缓存与并发 | Redis 7 + Redisson | 分布式锁、令牌桶限流、同简历+JD 诊断结果缓存、异步队列 |
| 持久层 | MyBatis / MyBatis-Plus | 便于手写原子条件更新 SQL 与 PostgreSQL `ON CONFLICT` 幂等语句 |
| 前端 | React + Vite + TypeScript + Tailwind | 配合 `@microsoft/fetch-event-source` 支持带 JWT 的 POST SSE 流 |
| 文件解析与存储 | Apache PDFBox + Local/阿里云 OSS | 抽象 `FileStorageService` 接口，开发期本地存储，上线前零改动切 OSS |

### 3.3 完整仓库目录结构（Monorepo + 模块化单体）

```text
resume-ai-coach/
├── .gitignore                      # 忽略 .env、uploads/、backend/target/、frontend/node_modules/
├── .env.example                    # 环境变量模板（绝不提交真实 API Key）
├── .trae/
│   └── rules/
│       └── project_rules.md        # TRAE 项目级开发铁律
├── docker-compose.yml              # 本地开发：PostgreSQL(pgvector) + Redis
├── docker-compose.prod.yml         # 线上部署：Nginx + Backend + PG + Redis
├── deploy/
│   └── nginx.conf                  # 反向代理与 SSE 关闭缓冲配置
├── sql/
│   └── init.sql                    # 扩展开启 + 8 张业务表 DDL
├── docs/
│   └── DESIGN.md                   # 本文档（供 TRAE 开发时引用上下文）
├── backend/                        # Spring Boot 3.5 后端工程
│   ├── pom.xml
│   ├── Dockerfile
│   └── src/main/
│       ├── java/com/resumecoach/
│       │   ├── ResumeCoachApplication.java
│       │   ├── common/             # Result<T>、BizException、GlobalExceptionHandler、JwtUtil、HashUtil、JwtAuthInterceptor、UserContext
│       │   ├── infra/
│       │   │   ├── ai/             # AiProviderProperties、MultiModelAiConfig、ResilientChatService、KnowledgeIngestionService、AiHealthController、KnowledgeIngestionController
│       │   │   ├── storage/        # FileStorageService、LocalFileStorageImpl（已通过 FileStorageService 预留扩展点，生产可按需切换 OssFileStorageImpl）
│       │   │   ├── ratelimit/      # @RateLimit、LimitType、RateLimitAspect（基于 Redis Lua 固定窗口原子计数，支持 IP / USER_ID 维度）
│       │   │   └── config/         # WebConfig（JWT 拦截器注册）、AsyncConfig（异步线程池）；Redisson 由 Starter 自动装配
│       │   └── modules/            # 5 大业务域（每个域内聚 controller/service/mapper/dto/entity，跨模块仅调 Service 接口）
│       │       ├── auth/           # 注册、登录、获取当前用户（/api/auth/me）、JWT 签发
│       │       ├── resume/         # PDF 上传、PDFBox 提取、历史列表、异步结构化解析
│       │       ├── diagnosis/      # JD 诊断、RAG 召回、SSE 流式输出、缓存命中、历史列表、ZombieTaskReconciler 僵尸任务对账（置于本模块以消除对 billing 的反向依赖，保持 diagnosis → billing 单向依赖）
│       │       ├── interview/      # 3 层追问树、6 轮流式对话、摘要压缩、复盘报告、历史面试列表
│       │       └── billing/        # 积分钱包、两阶段冻结/结算/退款、卡密核销（支付回调为二期规划）
│       └── resources/
│           ├── application.yml     # 主配置；MyBatis 采用注解映射（@Select/@Insert 等），无 XML mapper 目录
│           ├── application-prod.yml # 生产环境覆盖配置（数据库/Redis/JWT/ADMIN_SECRET/API Key 均强制读取环境变量）
│           ├── prompts/            # Prompt 模板外置（resume_extract_v1.st / jd_diagnosis_v1.st / interview_tree_v1.st）
│           └── knowledge/          # RAG 面试考点 Markdown（Java_Backend.md / AI_Agent.md）
└── frontend/                       # React + Vite 前端工程
    ├── package.json
    ├── Dockerfile                  # Node 多阶段构建 + Nginx 托管静态资源
    ├── vite.config.ts              # 配置 /api 代理到 localhost:8080
    └── src/
        ├── api/                    # client.ts、auth.ts、resume.ts、diagnosis.ts、interview.ts、wallet.ts
        ├── hooks/useSseStream.ts   # 封装 @microsoft/fetch-event-source
        ├── stores/useAuthStore.ts  # 登录态与实时积分余额
        ├── components/             # Navbar.tsx、MarkdownReport.tsx
        ├── pages/                  # LoginPage.tsx、WorkspacePage.tsx、InterviewPage.tsx、WalletPage.tsx
        └── types/
```

---

## 四、基础设施与环境启动配置（直接复用）

### 4.1 本地开发 `docker-compose.yml`
```yaml
services:
  postgres:
    image: pgvector/pgvector:pg16
    container_name: resume-pg
    ports:
      - "5432:5432"
    environment:
      POSTGRES_DB: resume_ai
      POSTGRES_USER: postgres
      POSTGRES_PASSWORD: ${DB_PASSWORD:-dev_password_123}
    volumes:
      - pg_data:/var/lib/postgresql/data
      - ./sql/init.sql:/docker-entrypoint-initdb.d/init.sql

  redis:
    image: redis:7-alpine
    container_name: resume-redis
    ports:
      - "6379:6379"
    command: redis-server --appendonly yes

volumes:
  pg_data:
```

### 4.2 `.env.example` 模板
```env
DB_USER=postgres
DB_PASSWORD=dev_password_123
DEEPSEEK_API_KEY=sk-your-deepseek-key
QWEN_API_KEY=sk-your-dashscope-key
JWT_SECRET=change-this-to-a-32-bytes-random-secret-key
```

### 4.3 后端 `pom.xml` 核心依赖片段
```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.springframework.ai</groupId>
            <artifactId>spring-ai-bom</artifactId>
            <version>1.1.0</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>org.springframework.ai</groupId>
        <artifactId>spring-ai-starter-model-openai</artifactId>
    </dependency>
    <dependency>
        <groupId>org.springframework.ai</groupId>
        <artifactId>spring-ai-starter-vector-store-pgvector</artifactId>
    </dependency>
    <dependency>
        <groupId>org.mybatis.spring.boot</groupId>
        <artifactId>mybatis-spring-boot-starter</artifactId>
        <version>3.0.4</version>
    </dependency>
    <dependency>
        <groupId>org.redisson</groupId>
        <artifactId>redisson-spring-boot-starter</artifactId>
        <version>3.45.0</version>
    </dependency>
    <dependency>
        <groupId>org.apache.pdfbox</groupId>
        <artifactId>pdfbox</artifactId>
        <version>3.0.3</version>
    </dependency>
</dependencies>
```

### 4.4 后端 `application.yml` 配置
> **关键避坑**：Spring AI 的 `OpenAiApi` 会自动拼接 `/v1/chat/completions` 与 `/v1/embeddings`，因此 `base-url` 末尾**绝不要**多写 `/v1`。

```yaml
spring:
  datasource:
    url: jdbc:postgresql://localhost:5432/resume_ai
    username: ${DB_USER:postgres}
    password: ${DB_PASSWORD:dev_password_123}

  ai:
    model:
      chat: none # 关闭默认单 ChatModel 自动装配，改为 Java Config 注册多模型 Bean
    openai:
      base-url: https://dashscope.aliyuncs.com/compatible-mode
      api-key: ${QWEN_API_KEY}
      embedding:
        options:
          model: text-embedding-v3
          dimensions: 1024
    vectorstore:
      pgvector:
        initialize-schema: true
        schema-name: public
        table-name: knowledge_chunks
        dimensions: 1024
        index-type: HNSW
        distance-type: COSINE_DISTANCE
        remove-existing-vector-store-table: false

ai:
  providers:
    deepseek:
      base-url: https://api.deepseek.com
      api-key: ${DEEPSEEK_API_KEY}
      model: deepseek-chat
      temperature: 0.3
    qwen:
      base-url: https://dashscope.aliyuncs.com/compatible-mode
      api-key: ${QWEN_API_KEY}
      model: qwen-plus
      temperature: 0.3
```

### 4.5 线上 `deploy/nginx.conf`（SSE 关键配置）
```nginx
location /api/ {
    proxy_pass http://backend:8080;
    proxy_http_version 1.1;
    proxy_set_header Connection "";
    proxy_set_header Host $host;
    proxy_set_header X-Real-IP $remote_addr;

    # SSE 流式接口必须关闭缓冲，否则会攒成一整块才吐给前端
    proxy_buffering off;
    proxy_cache off;
    proxy_read_timeout 300s;
}
```

---

## 五、核心数据库设计（`sql/init.sql`）

```sql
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
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_resume_user_hash ON resume_documents(user_id, file_hash);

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
```

> **说明**：第 9 张向量表 `knowledge_chunks` 由 Spring AI `PgVectorStore`（`initialize-schema: true`）自动创建，包含 `id / content / metadata / embedding (vector(1024))` 及 HNSW 余弦索引。

---

## 六、核心 API 接口规范

| 模块 | 方法与路径 | 说明 | 关键机制 |
| :--- | :--- | :--- | :--- |
| 健康检查 | `GET /api/health/ai` | 开发期验证多模型连通性（支持 `model=deepseek\|qwen`） | 仅 `dev` profile 生效（`@Profile("dev")`），免 JWT 鉴权 |
| 鉴权 | `POST /api/auth/register` | 邮箱注册 | 同事务发放 20 注册积分 + 写账本（幂等流水）；按 IP 限流 60 秒最多 5 次 |
| 鉴权 | `POST /api/auth/login` | 登录签发 JWT | BCrypt 密码校验 |
| 鉴权 | `GET /api/auth/me` | 获取当前登录用户信息 | JWT 拦截器解析写入 `UserContext` |
| 简历 | `POST /api/resumes/upload` | 上传 PDF 简历 | 校验大小/页数、`HashUtil` 计算 `file_hash` 秒传、投递异步解析 |
| 简历 | `GET /api/resumes` | 当前用户历史简历列表 | SQL 按 `user_id` 过滤防越权 |
| 简历 | `GET /api/resumes/{id}` | 轮询解析状态与结构化 JSON | 必须校验 `AND user_id = #{uid}` 防越权 |
| 诊断 | `POST /api/diagnosis/stream` | 流式简历诊断（SSE） | 按 USER_ID 限流 60 秒最多 5 次；缓存命中免费返回 → 预冻结 20 积分 → RAG + 流式输出（记录实际 `model_used`）→ 结算/退款 |
| 诊断 | `GET /api/diagnosis` | 当前用户历史诊断列表 | 过滤 `report_content` 为空的失败预检记录，仅展示 `SUCCESS` / `RUNNING` 等有效记录；SQL 带 `user_id` 防越权 |
| 诊断 | `GET /api/diagnosis/{taskId}` | 查询单次诊断任务详情与报告 | 按 `id` + `user_id` 查询防越权 |
| 面试 | `POST /api/interviews/start` | 开启模拟面试 | 按 USER_ID 限流 60 秒最多 5 次；预扣 50 积分 → 生成 3 层追问树（同步降级 callWithFallback）→ 返回开场提问，异常自动退款 |
| 面试 | `POST /api/interviews/{id}/reply` | 提交回答并流式追问（SSE） | 最近 3 轮原文 + 历史摘要压缩，第 6 轮自动触发复盘 |
| 面试 | `GET /api/interviews/{id}/report` | 获取面试复盘报告 | 返回薄弱点、得分与参考高分答法；按 `session_id` + `user_id` 校验归属 |
| 面试 | `GET /api/interviews` | 当前用户历史面试列表 | SQL 按 `user_id` 过滤防越权 |
| 知识库 | `POST /api/admin/knowledge/ingest` | 手动触发 RAG 知识库灌库 | 需 JWT 鉴权 + 请求头 `X-Admin-Secret` 校验（读取 `ADMIN_SECRET`，不匹配返回 403） |
| 钱包 | `GET /api/wallet/summary` | 查询余额、冻结积分与流水 | 返回 `balanceCredits`、`frozenCredits` 及默认最近 20 条 `credit_ledger` 流水 |
| 支付 | `POST /api/pay/cdkey/redeem` | 卡密核销充值 | `WHERE code=? AND status='UNUSED'` 原子防并发刷码 |
| 支付 | `POST /api/pay/notify/{channel}` | 聚合支付异步回调 | 二期规划（暂未实现，当前阶段通过卡密兑换积分） |

---

## 七、核心工程模块设计与关键实现规范

### 7.1 两阶段积分防超扣与幂等补偿（Java 高频考点）
1. **锁在事务外**：先获取 Redisson 用户级分布式锁 `lock:credit:{userId}`，再通过 `TransactionTemplate` 开启短事务执行冻结，事务提交后再 `unlock()`，彻底杜绝“锁先释放但事务未提交”导致的并发超扣。
2. **数据库原子条件更新兜底**：
   ```sql
   UPDATE users
   SET balance_credits = balance_credits - #{cost},
       frozen_credits  = frozen_credits + #{cost},
       version         = version + 1
   WHERE id = #{userId} AND balance_credits >= #{cost};
   ```
   叠加 `CHECK (balance_credits >= 0)` 约束。
3. **绝对不把 LLM 调用包进数据库事务或分布式锁**：冻结成功后立即提交并释放锁，再去调用大模型。
4. **幂等结算与退款**：结算（`SETTLE:{taskId}`）和退款（`REFUND:{taskId}`）均先执行 `INSERT INTO credit_ledger ... ON CONFLICT (idempotency_key) DO NOTHING`，仅当插入返回 `1` 时才更新 `users` 表，防止流式回调与定时补偿任务并发造成“一单退两次”。
5. **僵尸任务定时对账**：每 5 分钟扫描 `status='RUNNING'` 且超过 10 分钟未结束的任务，CAS 改状态为 `FAILED` 并调用幂等退款，防止服务重启导致冻结积分卡死。

### 7.2 多模型首字前降级与 SSE 终态闭环
- 在 `MultiModelAiConfig` 中通过 `OpenAiApi.builder()` + `OpenAiChatModel.builder()` 注册 `deepseekChatClient` 与 `qwenChatClient` 两个命名 Bean。
- 在 `ResilientChatService` 中维护 `AtomicBoolean hasEmitted`，设置 15 秒 chunk 超时。仅当 `hasEmitted == false`（尚未向前端吐字）且发生异常时，无缝降级到备用模型；若中途已输出部分内容后断连，直接报错触发退款，避免拼接不同模型的半截回答。
- 在 `DiagnosisController` 中用 `AtomicBoolean finalized` 保证 `onComplete`、`onError`、`doOnCancel` 三个回调严格互斥，且数据库写入切到 `Schedulers.boundedElastic()` 执行，不阻塞反应式线程。

### 7.3 RAG 知识库幂等导入与格式规范
- 将 `resources/knowledge/*.md` 按 `## ` 二级标题语义粗切，再用 `TokenTextSplitter(400, 100, 5, 1000, true)` 二次防超长切片。
- 用 `UUID.nameUUIDFromBytes((category + ":" + content).getBytes(UTF_8))` 生成确定性文档 ID，按每批 10 条调用 `vectorStore.add(batch)`，重复执行天然幂等，不重复烧 Embedding 费用。
- 考点 Markdown 统一包含三要素：**简历常见扣分项 + 面试官 3 层追问 + 高分 STAR 改写范例**。

### 7.4 模拟面试上下文压缩策略
- 为防止第 5–6 轮对话上下文过长导致 Token 成本飙升，每轮组装 Prompt 时仅携带：**系统角色 + 当前追问树节点 + `history_summary`（早期轮次 200 字内异步摘要） + 最近 3 轮完整对话**。

---

## 八、三套核心 Prompt 模板与 JSON Schema 约束

### 8.1 Prompt 1：简历结构化提取（`prompts/resume_extract_v1.st`）
- **System Prompt**：
  > 你是一名严谨的简历解析引擎。请从输入的简历纯文本中提取结构化信息，严格按照指定 JSON Schema 输出，不要编造原文中不存在的数字、公司名或技术栈；缺失字段填 null 或空数组。
- **目标 JSON Schema**：
  ```json
  {
    "education": [{"school": "string", "degree": "string", "major": "string", "period": "string"}],
    "internships": [{"company": "string", "role": "string", "period": "string", "highlights": ["string"]}],
    "projects": [{"name": "string", "techStack": ["string"], "bullets": ["string"]}],
    "skills": ["string"],
    "redFlags": ["如：疑似常见模板项目、缺少量化指标、存在技术名词拼写错误等"]
  }
  ```

### 8.2 Prompt 2：JD 匹配诊断与 STAR 逐条改写（`prompts/jd_diagnosis_v1.st`）
- **System Prompt**：
  > 你是拥有 10 年经验的一线互联网技术面试官，正在帮应届生优化春招简历。请结合【岗位高频考点参考】与【目标 JD】，对候选人简历进行犀利、具体的诊断。严禁给空泛鸡汤，每条建议必须落到具体技术关键词或量化口径。
  >
  > 请严格按以下结构输出 Markdown：
  > 1. **综合匹配度评分（0–100）与一句话定性**
  > 2. **五大核心扣分项**（逐条指出简历中容易被初筛挂掉的硬伤）
  > 3. **项目/实习经历 STAR 逐条改写**（每条必须给出：`原句` → `存在问题` → `STAR 高分改写版（缺失数据用 [需补充: 如QPS/耗时] 标注，绝不替用户瞎编数字）`）
  > 4. **与目标 JD 的技术栈差距及 2 周补救建议**

### 8.3 Prompt 3：3 层项目深挖追问树生成（`prompts/interview_tree_v1.st`）
- **System Prompt**：
  > 请针对候选人简历中最核心的 2 段实习或项目经历，设计一棵用于 6 轮模拟面试的“3 层连环追问树”，严格输出 JSON：
  > - **L1（架构与业务落地）**：确认真实参与度与核心链路设计。
  > - **L2（并发、边界与异常兜底）**：深挖高并发超卖/超扣、幂等、缓存一致性、消息丢失或状态机卡死。
  > - **L3（底层原理与线上排查）**：结合简历写到的中间件/JVM/MySQL/LLM 降本原理做极限施压。
- **目标 JSON Schema**：
  ```json
  {
    "topics": [
      {
        "projectName": "string",
        "l1Question": "string",
        "l2FollowUp": "string",
        "l3DeepDive": "string",
        "keyPointsToCheck": ["面试官期待听到的3个核心得分点"]
      }
    ]
  }
  ```

---

## 九、个人商业化收款与冷启动获客方案

### 9.1 成本核算与定价策略（毛利率 > 85%）
- **单次 API 成本估算**：
  - 1 次简历解析 + JD 诊断（约 4K 输入 + 2K 输出 Token，DeepSeek/Qwen 价格）：约 **¥0.03 – ¥0.08**。
  - 1 场 6 轮模拟面试 + 复盘报告（带上下文压缩，约 15K 输入 + 4K 输出）：约 **¥0.12 – ¥0.25**。
- **推荐积分定价**：
  - 新用户注册送 **20 积分**（免费体验 1 次简历诊断）。
  - **春招冲刺包 ¥9.9**：100 积分（可做 2 次深度诊断 + 1 场模拟面试，或 2 场模拟面试）。
  - **全套护航包 ¥19.9**：260 积分（约 5 场模拟面试，适合秋招复盘/春招密集刷面）。

### 9.2 无营业执照两阶段收款路径
1. **第 1–2 周冷启动（0 门槛最快收钱）**：在**面包多**或**爱发电**上架“¥9.9 / ¥19.9 积分兑换码”，提前用脚本生成 500 个随机兑换码写入 `cdkey_codes` 表并配置自动发货。用户付款拿到码后回网站核销，合规零风险。
2. **跑通前 20 单后（无缝扫码内嵌）**：接入支持个人签约的微信官方服务商聚合支付（如蓝兔支付、虎皮椒，费率约 1%–2%），或花几百元线上注册个体工商户直接开通微信/支付宝当面付，走 `payment_orders` 异步回调幂等入账。

### 9.3 春招冷启动获客路径（0 广告费）
- **小红书 / 牛客内容钩子**：用自己“研三秋招失利 → 删掉黑马点评、4 周手撸 AI 面试官备战春招”的真实视角发帖，放出前后对比截图（原简历 vs STAR 改写 + 3 层追问树），评论区/私信引导免费体验 1 次。
- **高校春招求职群裂变**：增加简单的“邀请 1 位好友注册双方各得 20 积分”机制，利用应届生抱团备战春招的天然传播属性完成冷启动。

---

## 十、垂直切片开发顺序、6 周排期与上线验收

### 10.1 垂直切片推进节奏（配合 TRAE 开发）
- **分工原则**：核心后端（`billing`、`infra/ai`、`diagnosis`）用 **TRAE IDE 模式**逐类生成并配合 `code-review-billing` Skill 审查；前端 4 个页面用 **TRAE SOLO 模式**配合 `frontend-design` + `vercel-react-best-practices` 快速出原型。
- **切片 0（Day 1）**：Docker 起 PG+Redis → 初始化 `backend/` → 调通 `GET /api/health/ai` 并确认自动建出 `knowledge_chunks`。
- **切片 1（Day 2–4）**：注册登录（JWT）+ PDF 上传（`file_hash` 秒传 + PDFBox 提取 + 异步结构化 JSON 解析）。
- **切片 2（Day 5–8）**：灌入首批 30–60 条 Java/AI 考点 → 跑通 `POST /api/diagnosis/stream` 前后端 SSE 流式展示。
- **切片 3（Day 9–13）**：接入 `CreditBillingService` 两阶段冻结/结算/退款、5 分钟僵尸任务对账、卡密核销接口。
- **切片 4（Day 14–21）**：开发模拟面试官（3 层追问树 + 6 轮流式对话 + 上下文摘要压缩 + 复盘报告）。
- **切片 5（Day 22–28）**：云服务器（2C4G）+ 域名 HTTPS + Nginx SSE 部署 + JMeter 压测 + 牛客/小红书发帖冷启动。

### 10.2 6 周冲刺总表（2026-12-25 至 2027-02-05）
| 周期 | 核心目标 | 必须交付物 |
| :--- | :--- | :--- |
| **第 1 周**（12.25–12.31） | 地基 + 切片 1 | Docker 数据库、后端启动与 AI 探活、JWT 鉴权、PDF 上传与异步结构化解析 |
| **第 2 周**（01.01–01.07） | 切片 2（诊断 + RAG） | 多模型首字前降级、60 条 Java/AI 考点幂等灌库、SSE 流式诊断跑通 |
| **第 3 周**（01.08–01.14） | 切片 3（计费 + 面试） | 两阶段积分防超扣与僵尸对账、卡密核销、3 层追问树与 6 轮模拟面试 |
| **第 4 周**（01.15–01.21） | 切片 4–5（全栈上线） | 面试复盘报告、4 个 React 页面联调、云服务器 + 域名 HTTPS + Nginx 部署上线 |
| **第 5 周**（01.22–01.28） | 压测优化 + 冷启动获客 | JMeter 500 并发压测零超扣报告、牛客/小红书发帖获取首批真实用户与首笔付费 |
| **第 6 周**（01.29–02.05） | 反哺简历 + 面试演练 | 将线上地址、真实用户数与压测指标写入 1 页春招简历，演练 6 大深度追问 |

### 10.3 上线前安全与验收清单
- [ ] **并发防超扣压测**：JMeter 模拟同一用户 100 并发请求消耗积分，验证 `balance_credits` 不为负、`credit_ledger` 无重复流水。
- [ ] **降级演练**：故意填错主模型 Key 或制造超时，验证首字前自动切到备用模型并正常完成结算；两个模型全挂时验证冻结积分自动退回。
- [ ] **防越权检查**：用账号 B 的 JWT 请求账号 A 的 `resumeId` / `taskId` / `sessionId`，确认全部拦截返回 403/404。
- [ ] **隐私与限流**：单 IP / 单用户 Redis 令牌桶限流防恶意刷接口；支持用户一键删除已上传简历及云端文件。

---

## 十一、春招简历转化模板与高频面试深挖题库

### 11.1 写入 1 页简历的 STAR 模板（上线后替换括号内真实数据）
> **AI 简历诊断与深挖模拟面试官（独立全栈开发 · 已上线）** | `https://你的域名`  
> **技术栈**：Spring Boot 3.5、Spring AI 1.1、PostgreSQL (pgvector)、Redis (Redisson)、MyBatis、React、SSE  
> - **系统架构与商业闭环**：独立设计并上线面向应届生的 AI 简历诊断与项目深挖模拟面试 SaaS 平台，累计服务 `[X]` 名真实用户、完成 `[Y]` 次简历诊断并跑通个人商业化变现。  
> - **两阶段积分防超扣与对账体系**：针对 LLM 耗时调用与高并发扣费冲突，设计“Redisson 锁外事务 + 数据库原子条件更新 + 唯一幂等键账本”的冻结/结算/退款闭环，并配 5 分钟僵尸任务对账补偿；JMeter `[500]` 并发压测零超扣、零重复退款。  
> - **多模型容灾与 RAG 降本优化**：封装 Spring AI `ChatClient` 首字前超时/429 自动降级链路；基于 pgvector (HNSW) 沉淀岗位高频考点库实现确定性 UUID 幂等灌库；结合 `file_hash + jd_hash` 缓存与滑动窗口摘要压缩，单场模拟面试 Token 成本降低 `[XX]%`。

### 11.2 春招面试官必问 6 大深度追问
1. **为什么把分布式锁放在 `TransactionTemplate` 事务外面，而不是直接写 `@Transactional`？**（锁在事务内提前释放会导致并发线程读到未提交旧余额，引发超扣。）
2. **如果 Redis 主从切换导致 Redisson 锁丢失，你的积分系统会超扣吗？**（不会，数据库 `WHERE balance_credits >= cost` 原子更新 + `CHECK` 约束 + `idempotency_key` 唯一索引构成三层兜底。）
3. **SSE 流式输出中途用户直接关掉浏览器，冻结的积分怎么处理？**（`doOnCancel` 配合 `AtomicBoolean finalized` 互斥触发异步补偿；若服务器直接宕机丢回调，由 5 分钟僵尸任务定时对账兜底退款。）
4. **为什么多模型降级只允许在首字输出前触发？**（一旦开始向前端流式吐字，中途切换模型会导致上下文语境断裂和半截句子拼接，此时应直接抛错并自动退款。）
5. **Spring AI + pgvector 知识库怎么避免每次发版重启重复写入浪费 Embedding 费用？**（基于 `category + content` 生成确定性 UUID 作为 `Document.id`，重复导入自动幂等覆盖。）
6. **多轮模拟面试怎么防止上下文无限膨胀导致 Token 账单失控？**（只保留最近 3 轮原文，将更早轮次异步压缩为 200 字结构化摘要，并用后端追问树状态机强制控制 6 轮结束。）