package com.resumecoach.modules.diagnosis.service;

import com.resumecoach.common.BizException;
import com.resumecoach.infra.ai.ResilientChatService;
import com.resumecoach.modules.billing.service.CreditBillingService;
import com.resumecoach.modules.diagnosis.dto.DiagnosisStreamRequest;
import com.resumecoach.modules.diagnosis.dto.DiagnosisTaskResponse;
import com.resumecoach.modules.diagnosis.dto.DiagnosisTaskSummaryResponse;
import com.resumecoach.modules.diagnosis.dto.TimeoutTaskInfo;
import com.resumecoach.modules.diagnosis.entity.DiagnosisTask;
import com.resumecoach.modules.diagnosis.mapper.DiagnosisTaskMapper;
import com.resumecoach.modules.resume.dto.ResumeDetailResponse;
import com.resumecoach.modules.resume.dto.ResumeListItemResponse;
import com.resumecoach.modules.resume.service.ResumeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

@Service
public class DiagnosisService {

    private static final Logger log = LoggerFactory.getLogger(DiagnosisService.class);
    private static final String PROMPT_VERSION = "jd_diagnosis_v1";
    private static final String DEFAULT_MODEL_NAME = ResilientChatService.DEEPSEEK_MODEL_NAME;
    private static final int COST_CREDITS = 20;

    private final DiagnosisTaskMapper diagnosisTaskMapper;
    private final ResumeService resumeService;
    private final VectorStore vectorStore;
    private final ResilientChatService resilientChatService;
    private final CreditBillingService creditBillingService;
    private final String systemPrompt;

    public DiagnosisService(DiagnosisTaskMapper diagnosisTaskMapper,
                            ResumeService resumeService,
                            VectorStore vectorStore,
                            ResilientChatService resilientChatService,
                            CreditBillingService creditBillingService) throws IOException {
        this.diagnosisTaskMapper = diagnosisTaskMapper;
        this.resumeService = resumeService;
        this.vectorStore = vectorStore;
        this.resilientChatService = resilientChatService;
        this.creditBillingService = creditBillingService;
        this.systemPrompt = new ClassPathResource("prompts/jd_diagnosis_v1.st")
                .getContentAsString(StandardCharsets.UTF_8);
    }

    public Flux<ServerSentEvent<Object>> streamDiagnosis(Long userId, DiagnosisStreamRequest request) {
        try {
            ResumeDetailResponse resume = resumeService.getDetail(userId, request.resumeId());
            if (!"SUCCESS".equals(resume.parseStatus())) {
                throw new BizException("简历尚未解析成功，当前状态为 " + resume.parseStatus());
            }

            String jdText = request.jdText() == null || request.jdText().isBlank()
                    ? defaultJd(request.targetRole())
                    : request.jdText().trim();
            String jdHash = sha256Hex(jdText);

            DiagnosisTask cached = diagnosisTaskMapper.findCachedSuccess(request.resumeId(), jdHash, userId);
            if (cached != null) {
                return Flux.just(
                        sse("chunk", payloadOf("taskId", cached.getId(), "content", cached.getReportContent(), "cached", true)),
                        sse("done", payloadOf("taskId", cached.getId(), "cached", true, "status", "SUCCESS"))
                );
            }

            DiagnosisTask task = new DiagnosisTask();
            task.setUserId(userId);
            task.setResumeId(request.resumeId());
            task.setTargetRole(request.targetRole());
            task.setJdHash(jdHash);
            task.setJdText(jdText);
            task.setStatus("RUNNING");
            task.setPromptVersion(PROMPT_VERSION);
            task.setModelUsed(DEFAULT_MODEL_NAME);
            task.setTokensIn(0);
            task.setTokensOut(0);
            task.setCostCredits(COST_CREDITS);
            diagnosisTaskMapper.insert(task);

            Long taskId = task.getId();
            // 短事务预冻结积分（锁与事务内部不包含任何 LLM 外部调用）
            try {
                creditBillingService.freeze(userId, "DIAG:" + taskId, COST_CREDITS);
            } catch (Exception e) {
                log.warn("诊断积分预冻结失败（未进入 AI 诊断，清理预检记录）, userId={}, taskId={}, reason={}", userId, taskId, e.getMessage());
                diagnosisTaskMapper.deleteRunningByIdAndUserId(taskId, userId);
                String message = e instanceof BizException ? e.getMessage() : "积分冻结失败，请稍后重试";
                return Flux.just(sse("error", payloadOf("taskId", null, "message", message)));
            }

            String knowledgeContext = buildKnowledgeContext(request.targetRole(), jdText);
            String userPrompt = buildUserPrompt(request.targetRole(), jdText, knowledgeContext, resume);

            StringBuilder reportBuilder = new StringBuilder();
            AtomicBoolean finalized = new AtomicBoolean(false);
            AtomicReference<String> actualModel = new AtomicReference<>(DEFAULT_MODEL_NAME);

            return resilientChatService.streamWithFallback(systemPrompt, userPrompt, actualModel::set)
                    .map(chunk -> {
                        reportBuilder.append(chunk);
                        return sse("chunk", payloadOf("taskId", taskId, "content", chunk, "cached", false));
                    })
                    .concatWith(Mono.defer(() -> {
                        if (!finalized.compareAndSet(false, true)) {
                            return Mono.empty();
                        }
                        String report = reportBuilder.toString().replace("\u0000", "");
                        return Mono.fromCallable(() -> completeAndSettle(taskId, userId, report, actualModel.get()))
                                .subscribeOn(Schedulers.boundedElastic());
                    }))
                    .onErrorResume(ex -> {
                        log.error("诊断流式执行失败, taskId={}, reason={}", taskId, ex.getMessage());
                        if (!finalized.compareAndSet(false, true)) {
                            return Mono.empty();
                        }
                        return Mono.fromRunnable(() -> failAndRefund(userId, taskId))
                                .subscribeOn(Schedulers.boundedElastic())
                                .then(Mono.just(sse("error", payloadOf("taskId", taskId, "message", "模型流式输出中断或调用失败，本次费用已退回"))));
                    })
                    .doOnCancel(() -> {
                        if (finalized.compareAndSet(false, true)) {
                            log.warn("客户端取消诊断流，任务标记 FAILED 并退款, taskId={}", taskId);
                            Mono.fromRunnable(() -> failAndRefund(userId, taskId))
                                    .subscribeOn(Schedulers.boundedElastic())
                                    .subscribe();
                        }
                    });
        } catch (BizException e) {
            return Flux.just(sse("error", payloadOf("taskId", null, "message", e.getMessage())));
        }
    }

    public List<TimeoutTaskInfo> findTimeoutRunningTasks() {
        return diagnosisTaskMapper.findTimeoutRunningTasks().stream()
                .map(t -> new TimeoutTaskInfo(t.getId(), t.getUserId(), t.getCostCredits()))
                .toList();
    }

    public boolean markFailedIfRunning(Long taskId, Long userId) {
        return diagnosisTaskMapper.markFailed(taskId, userId) == 1;
    }

    private ServerSentEvent<Object> completeAndSettle(Long taskId, Long userId, String report, String modelUsed) {
        // CAS 置 SUCCESS 成功才结算，避免与僵尸任务退款并发造成既结算又退款
        int updated = diagnosisTaskMapper.markSuccess(taskId, userId, report, modelUsed);
        if (updated != 1) {
            return sse("error", payloadOf("taskId", taskId, "message", "任务已被系统超时回收并退款，本次未扣费"));
        }
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                creditBillingService.settle(userId, "DIAG:" + taskId, COST_CREDITS);
                return sse("done", payloadOf("taskId", taskId, "cached", false, "status", "SUCCESS"));
            } catch (Exception e) {
                log.warn("结算重试第 {} 次失败, taskId={}, reason={}", attempt, taskId, e.getMessage());
                try {
                    Thread.sleep(500L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        log.error("诊断结算连续失败需人工核查冻结积分, taskId={}, userId={}", taskId, userId);
        return sse("done", payloadOf("taskId", taskId, "cached", false, "status", "SUCCESS"));
    }

    private void failAndRefund(Long userId, Long taskId) {
        // CAS 抢占 RUNNING -> FAILED，仅流转成功者退款；REFUND:{taskId} 幂等键再兜底
        if (diagnosisTaskMapper.markFailed(taskId, userId) == 1) {
            try {
                creditBillingService.refund(userId, "DIAG:" + taskId, COST_CREDITS);
            } catch (Exception e) {
                log.error("诊断退款执行异常需人工核查, taskId={}, userId={}", taskId, userId, e);
            }
        }
    }

    public DiagnosisTaskResponse getTaskDetail(Long userId, Long taskId) {
        DiagnosisTask task = diagnosisTaskMapper.findByIdAndUserId(taskId, userId);
        if (task == null) {
            throw new BizException(404, "诊断任务不存在");
        }
        return new DiagnosisTaskResponse(task.getId(), task.getResumeId(), task.getTargetRole(),
                task.getStatus(), task.getReportContent(), task.getModelUsed(), task.getCostCredits(), task.getCreatedAt());
    }

    public List<DiagnosisTaskSummaryResponse> listDiagnosisSummaries(Long userId) {
        List<DiagnosisTask> tasks = diagnosisTaskMapper.findByUserId(userId);
        Map<Long, String> resumeNames = resumeService.list(userId).stream()
                .collect(Collectors.toMap(ResumeListItemResponse::id, ResumeListItemResponse::fileName, (a, b) -> a));
        return tasks.stream()
                .map(t -> new DiagnosisTaskSummaryResponse(
                        t.getId(),
                        t.getResumeId(),
                        resumeNames.getOrDefault(t.getResumeId(), "简历 #" + t.getResumeId()),
                        t.getTargetRole(),
                        t.getStatus(),
                        toJdPreview(t.getJdText()),
                        t.getCreatedAt()))
                .toList();
    }

    private String toJdPreview(String jdText) {
        if (jdText == null || jdText.isBlank()) {
            return "默认岗位 JD";
        }
        String normalized = jdText.replaceAll("\\s+", " ").trim();
        return normalized.length() > 40 ? normalized.substring(0, 40) : normalized;
    }

    private String buildKnowledgeContext(String targetRole, String jdText) {
        try {
            String query = (targetRole + "\n" + jdText);
            if (query.length() > 4000) {
                query = query.substring(0, 4000);
            }
            SearchRequest searchRequest = SearchRequest.builder()
                    .query(query)
                    .topK(5)
                    .filterExpression("category == '" + targetRole + "'")
                    .build();
            List<Document> docs = vectorStore.similaritySearch(searchRequest);
            if (docs == null || docs.isEmpty()) {
                return "（知识库暂未检索到对应考点，请依据岗位通用标准进行诊断）";
            }
            return docs.stream()
                    .map(Document::getText)
                    .filter(text -> text != null && !text.isBlank())
                    .collect(Collectors.joining("\n\n---\n\n"));
        } catch (Exception e) {
            log.warn("RAG 考点召回失败，降级为纯模型诊断, targetRole={}, reason={}", targetRole, e.getMessage());
            return "（知识库检索暂不可用，请依据岗位通用标准进行诊断）";
        }
    }

    private String buildUserPrompt(String targetRole, String jdText, String knowledgeContext, ResumeDetailResponse resume) {
        String resumeJson = resume.structuredJson() != null ? resume.structuredJson().toString() : "（无结构化内容）";
        return "【目标岗位】\n" + targetRole
                + "\n\n【目标 JD】\n" + jdText
                + "\n\n【岗位高频考点参考】\n" + knowledgeContext
                + "\n\n【候选人简历结构化内容】\n" + resumeJson;
    }

    private String defaultJd(String targetRole) {
        if ("AI_Agent".equals(targetRole)) {
            return "AI 应用开发工程师（校招）：熟悉 Java/Python 后端基础，了解大模型 API 调用、Prompt 工程、RAG 检索增强与向量数据库（pgvector/Milvus），理解流式 SSE 接口开发与多轮对话上下文管理，有高并发或 AI Agent 项目经验者优先。";
        }
        return "Java 后端开发工程师（校招）：扎实的 Java 基础，熟悉 Spring Boot、MyBatis、MySQL/PostgreSQL 索引与事务、Redis 缓存及常见缓存问题，了解分布式锁、消息队列削峰与幂等设计，有高并发项目或完整工程落地经验者优先。";
    }

    private ServerSentEvent<Object> sse(String eventName, Object data) {
        return ServerSentEvent.<Object>builder().event(eventName).data(data).build();
    }

    private Map<String, Object> payloadOf(Object... kv) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            map.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return map;
    }

    private String sha256Hex(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 算法不可用", e);
        }
    }
}
