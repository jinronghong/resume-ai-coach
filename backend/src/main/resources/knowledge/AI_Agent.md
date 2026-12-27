# AI 应用开发（Agent/RAG）春招高频面试考点

## 1. 多模型路由与首字前无缝降级

**简历常见扣分项**：只写“接入 DeepSeek 和通义千问双模型”，实际没有任何降级机制，或者在任何报错时无脑切换备用模型导致两份不同模型的答案拼在一起。
**面试官 3 层追问**：
- L1：为什么只接入 OpenAI 兼容协议（`base-url` 不带 `/v1`）就能同时支持 DeepSeek 与 Qwen？
- L2：流式输出场景下，为什么只有在 `hasEmitted == false`（尚未向用户吐字）时才允许切换模型？首字前超时和首字后超时分别怎么处理？
- L3：Spring AI 中如何不用自动装配的单 ChatModel（`spring.ai.model.chat=none`），而是用 Builder 模式手动构建两个独立的 `ChatModel` 与 `ChatClient` Bean？
**高分 STAR 改写范例**：基于 Spring AI 1.1 `OpenAiChatModel.builder()` 手动注册 `deepseekChatClient` 与 `qwenChatClient` 双 Bean，在 `ResilientChatService` 中维护 `AtomicBoolean hasEmitted` 并设置 15s chunk 超时；首字未输出前发生超时/429 自动无感切换 Qwen，一旦吐字后断连立即终止并触发失败补偿，彻底杜绝半截上下文拼接导致的逻辑错乱。

## 2. RAG 文档切片（Chunking）策略

**简历常见扣分项**：上来就对整篇 Markdown 做固定 500 字硬切，把一个完整问答或代码块从中间截断，导致向量语义残缺、检索召回碎片化。
**面试官 3 层追问**：
- L1：为什么纯按字符长度硬切会影响 Embedding 检索质量？什么是“先语义粗切、再 Token 细切”的两级切片法？
- L2：`TokenTextSplitter(400, 100, 5, 1000, true)` 这几个参数分别代表什么含义？为什么块之间要保留重叠（overlap）并保留分隔符？
- L3：切片重叠窗口过大或过小各有什么问题？对于 FAQ/面试考点这类结构化文档，为什么保留标题上下文到 chunk 文本里很重要？
**高分 STAR 改写范例**：设计“`##` 二级标题语义粗切 + `TokenTextSplitter(400, 100, 5, 1000, true)` 细切”的两级 RAG 切片流水线，使每个 chunk 都携带完整的小节标题与三要素上下文，避免跨考点混切；在自建的 30 条岗位考点测试集上，Top-5 命中率相比固定长度硬切提升约 25%。

## 3. pgvector 向量索引与检索调优

**简历常见扣分项**：只说“用了 pgvector 存向量”，分不清 `vector(1024)` 的维度来源，不知道 HNSW 索引参数和余弦距离的选择依据。
**面试官 3 层追问**：
- L1：为什么向量列必须声明 `vector(1024)`？如果换了一个维度为 1536 的 Embedding 模型会发生什么？
- L2：HNSW 索引相比 IVFFlat 的优缺点是什么（构建速度、内存占用、召回率、小数据量表现）？
- L3：L2 距离、内积（IP）与余弦距离（COSINE_DISTANCE）分别衡量什么？为什么文本归一化向量下内积与余弦等价？`m` 与 `ef_construction` 调大有什么代价？
**高分 STAR 改写范例**：基于 PostgreSQL pgvector 扩展搭建向量库，选用阿里云 `text-embedding-v3`（1024 维）并通过 Spring AI `PgVectorStore` 自动建表；索引选择 HNSW（COSINE_DISTANCE），在 2 万条面试考点规模下 Top-5 检索延迟稳定在 15ms 以内，且无需独立运维 Milvus 集群，降低部署成本。

## 4. Prompt 结构化输出与 JSON 鲁棒性

**简历常见扣分项**：简历写“大模型输出 JSON 非常稳定”，没有应对模型偶发输出 Markdown 代码块、前后解释废话或字段缺失的解析兜底。
**面试官 3 层追问**：
- L1：如何让模型稳定输出指定 JSON Schema？Prompt 里给出 Schema 示例和 Strongly-Typed `BeanOutputConverter` 各有什么作用与局限？
- L2：模型返回 ```json ... ``` 包裹或 JSON 后面多一段注释，直接反序列化失败怎么处理？如何先清洗再校验？
- L3：当 JSON 语法合法但业务字段类型不对或关键字段缺失时，如何设计“校验 → 错误信息回喂重试（Self-Healing）”机制？
**高分 STAR 改写范例**：简历解析链路采用“System Prompt 明确 JSON Schema + 代码层剥离 Markdown Code Fence + Jackson `readTree` 结构校验 + PostgreSQL `::jsonb` 落库”四重保障；对非法 JSON 不落脏数据而是标记任务 FAILED 并记录原始返回，避免脏 JSON 污染后续诊断上下文。

## 5. RAG 幻觉抑制与召回质量控制

**简历常见扣分项**：只做向量 TopK 检索直接塞给大模型，没有元数据过滤，导致投 Java 岗却召回 AI 考点的“串台”问题；对模型编造内容无约束。
**面试官 3 层追问**：
- L1：如何按岗位类别（`category == targetRole`）限制向量检索范围，而不是全库召回？
- L2：相似度阈值（similarityThreshold）设置过高或过低分别有什么后果？召回结果为空时应不应该继续硬塞 Prompt？
- L3：除了召回相关性，Prompt 层面如何要求模型“依据给定参考与简历事实回答，不替用户编造未提及的 QPS 和指标”？
**高分 STAR 改写范例**：诊断检索使用 `SearchRequest.builder().topK(5).filterExpression("category == '" + targetRole + "'")` 实现岗位元数据强隔离；Prompt 明确要求缺失量化指标一律以 `[需补充: 具体数值]` 占位标注，禁止编造，使诊断建议的具体可执行率与事实忠实度显著提升。

## 6. SSE 流式接口终态闭环与取消传播

**简历常见扣分项**：只实现了把 Flux 字符串推给前端的 Demo，用户关闭浏览器或网络断开时后端还在烧 Token 跑完模型，或者任务状态永远卡在 RUNNING。
**面试官 3 层追问**：
- L1：SSE 与 WebSocket 的区别是什么？为什么本项目的流式诊断用 HTTP POST + SSE 而不是 WebSocket？
- L2：前端断开连接时，Reactor 中触发的是 `onError` 还是 `onCancel`？如果不监听 `doOnCancel` 会发生什么？
- L3：为什么 `onComplete`、`onError`、`doOnCancel` 三个回调需要用同一个 `AtomicBoolean finalized` 做 CAS 互斥？终态数据库写入为什么要切到 `Schedulers.boundedElastic()`？
**高分 STAR 改写范例**：流式诊断接口基于 Reactor `Flux<ServerSentEvent>` 输出 `chunk/done/error` 三类事件，使用单个 `AtomicBoolean finalized` 保证正常完成、异常失败与客户端取消三条终态路径严格互斥仅执行一次；所有终态落库通过 `subscribeOn(Schedulers.boundedElastic())` 切离 Netty/Tomcat IO 线程，断连场景 100% 将 RUNNING 任务正确收敛为 FAILED 并停止无效模型消耗。

## 7. 多轮对话上下文窗口与记忆压缩

**简历常见扣分项**：实现 AI 多轮对话时把全部历史消息原样拼进 Prompt，第 10 轮后 Token 账单暴涨、首字延迟飙升甚至超出模型上下文窗口报错。
**面试官 3 层追问**：
- L1：为什么不能无限拼接历史消息？除了超上下文窗口，对模型注意力与推理成本还有什么影响？
- L2：滑动窗口（只保留最近 K 轮）+ 历史摘要（Summary Memory）组合方案中，什么时候触发摘要压缩最合适？
- L3：压缩历史时如何避免“丢了用户之前强调过的约束条件”？哪些信息应该结构化抽离出来不进摘要压缩？
**高分 STAR 改写范例**：模拟面试采用“系统角色 + 当前追问树节点 + 早期对话 history_summary（200 字内）+ 最近 3 轮完整原文”的上下文组装策略，每轮面试结束异步滚动更新摘要；在 6 轮面试场景中 Token 消耗相比全量历史拼接降低约 45%，首字延迟稳定可控。

## 8. Function Calling / 工具调用安全边界

**简历常见扣分项**：写“实现 ReAct Agent 自主调用工具”，但没有限制最大调用轮次，工具直接执行模型生成的 SQL 或未校验的参数，存在安全与死循环风险。
**面试官 3 层追问**：
- L1：Function Calling 的完整交互流程是什么（模型返回 tool_call → 应用执行工具 → tool_result 回喂 → 模型总结）？
- L2：模型生成的函数参数可信吗？如何在工具执行前做 Schema 校验、参数范围校验与用户身份越权校验？
- L3：为什么 Agent 必须设置最大迭代轮数（maxSteps）与单工具超时？模型陷入反复调用同一个工具的循环怎么破？
**高分 STAR 改写范例**：为简历检索与积分查询封装只读工具函数，入参强制绑定 `UserContext.getUserId()` 而非信任模型传入的 userId，所有 SQL 强制携带 `user_id` 过滤；设置单次会话最多 5 轮工具调用与单工具 5s 超时，超限强制收敛输出，保证 Agent 不失控、不越权。

## 9. Token 成本核算与结果缓存复用

**简历常见扣分项**：只关注“功能跑通”，对一次诊断消耗多少 Token、多少钱毫无概念；相同简历重复诊断每次都真金白银重新调模型。
**面试官 3 层追问**：
- L1：如何统计一次流式对话的输入/输出 Token 消耗？流式接口最后一个 chunk 里通常有什么信息？
- L2：对于同一份简历 + 同一个 JD 的重复诊断请求，如何设计结果缓存 key 与失效策略？命中缓存为什么还要落一条 0 成本或缓存标记记录？
- L3：Prompt 里把变化的内容（JD）放在前面还是固定不变的内容（System Prompt）放在前面，对 Prompt Caching（前缀缓存）命中率有什么影响？
**高分 STAR 改写范例**：在 `diagnosis_tasks` 表中设计 `jd_hash` 与 `(resume_id, jd_hash, status)` 复合索引缓存命中逻辑，同简历同 JD 诊断直接返回历史 `SUCCESS` 报告；任务表预留 `model_used`、`tokens_in`、`tokens_out` 字段支撑成本核算，重复诊断的模型调用成本直接降为 0。

## 10. 异步任务状态机与僵尸任务对账

**简历常见扣分项**：异步 LLM 调用只有 PENDING/RUNNING 状态，服务重启或线程池宕机后任务永远卡住，用户积分或名额永久被冻结。
**面试官 3 层追问**：
- L1：画出简历解析/诊断任务的状态流转图（INIT/PENDING → RUNNING → SUCCESS/FAILED），哪些状态允许重试，哪些必须走人工或补偿？
- L2：Spring 应用 graceful shutdown 或 K8s 滚动更新时，正在执行的异步 LLM 流式任务会怎样？如何避免优雅停机变“粗暴杀进程”？
- L3：设计一个每 5 分钟执行的僵尸任务定时对账任务：扫描条件是什么？如何与正常完成的结算/退款回调防止并发双写（CAS 状态更新）？
**高分 STAR 改写范例**：设计状态机驱动的异步任务生命周期，结合 Spring 线程池 `setWaitForTasksToCompleteOnShutdown(true)` 优雅停机与定时补偿兜底；对账任务扫描 `status = 'RUNNING'` 且超过 10 分钟未更新的僵尸任务，使用带原状态条件的 `UPDATE ... SET status='FAILED' WHERE id=? AND status='RUNNING'` 原子认领，保证与实时回调并发执行也绝不重复补偿。
