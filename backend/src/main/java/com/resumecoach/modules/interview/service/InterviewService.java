package com.resumecoach.modules.interview.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.resumecoach.common.BizException;
import com.resumecoach.infra.ai.ResilientChatService;
import com.resumecoach.modules.billing.service.CreditBillingService;
import com.resumecoach.modules.interview.dto.InterviewListItemResponse;
import com.resumecoach.modules.interview.dto.InterviewReportResponse;
import com.resumecoach.modules.interview.dto.ReplyRequest;
import com.resumecoach.modules.interview.dto.StartInterviewRequest;
import com.resumecoach.modules.interview.dto.StartInterviewResponse;
import com.resumecoach.modules.interview.entity.InterviewMessage;
import com.resumecoach.modules.interview.entity.InterviewSession;
import com.resumecoach.modules.interview.mapper.InterviewMessageMapper;
import com.resumecoach.modules.interview.mapper.InterviewSessionMapper;
import com.resumecoach.modules.resume.dto.ResumeDetailResponse;
import com.resumecoach.modules.resume.service.ResumeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

@Service
public class InterviewService {

    private static final Logger log = LoggerFactory.getLogger(InterviewService.class);
    private static final int START_COST_CREDITS = 50;
    private static final int MAX_ROUNDS = 6;
    private static final int RECENT_MESSAGE_LIMIT = 6; // 最近 3 轮对话（提问+回答）最多 6 条
    private static final int SUMMARY_MAX_CHARS = 200;
    private static final RedisScript<Long> UNLOCK_SCRIPT = RedisScript.of(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class);

    private final InterviewSessionMapper interviewSessionMapper;
    private final InterviewMessageMapper interviewMessageMapper;
    private final ResumeService resumeService;
    private final CreditBillingService creditBillingService;
    private final ResilientChatService resilientChatService;
    private final StringRedisTemplate stringRedisTemplate;
    private final ObjectMapper objectMapper;
    private final Executor summaryExecutor;
    private final String treePrompt;

    public InterviewService(InterviewSessionMapper interviewSessionMapper,
                            InterviewMessageMapper interviewMessageMapper,
                            ResumeService resumeService,
                            CreditBillingService creditBillingService,
                            ResilientChatService resilientChatService,
                            StringRedisTemplate stringRedisTemplate,
                            ObjectMapper objectMapper,
                            @Qualifier("resumeParseExecutor") Executor summaryExecutor) throws IOException {
        this.interviewSessionMapper = interviewSessionMapper;
        this.interviewMessageMapper = interviewMessageMapper;
        this.resumeService = resumeService;
        this.creditBillingService = creditBillingService;
        this.resilientChatService = resilientChatService;
        this.stringRedisTemplate = stringRedisTemplate;
        this.objectMapper = objectMapper;
        this.summaryExecutor = summaryExecutor;
        this.treePrompt = new ClassPathResource("prompts/interview_tree_v1.st")
                .getContentAsString(StandardCharsets.UTF_8);
    }

    public StartInterviewResponse startInterview(Long userId, StartInterviewRequest request) {
        ResumeDetailResponse resume = resumeService.getActiveDetail(userId, request.resumeId());
        if (!"SUCCESS".equals(resume.parseStatus())) {
            throw new BizException("简历尚未解析成功，无法开启模拟面试");
        }

        // 会话落库前先生成独立业务唯一键做冻结，与 DIAG:{taskId} 完全隔离，不会跨表撞 id
        String bizId = "INTERVIEW:" + UUID.randomUUID().toString().replace("-", "");
        creditBillingService.freeze(userId, bizId, START_COST_CREDITS);

        boolean settled = false;
        Long sessionId = null;
        try {
            // 锁与事务已由 freeze 释放提交，此处生成追问树不含任何数据库事务或分布式锁
            String treeJson = generateQuestionTree(request.targetRole(), resume.structuredJson());
            String openingQuestion = extractOpeningQuestion(treeJson);
            MatchInfo matchInfo = extractMatchInfo(treeJson);

            InterviewSession session = new InterviewSession();
            session.setUserId(userId);
            session.setResumeId(request.resumeId());
            session.setTargetRole(request.targetRole());
            session.setQuestionTreeJson(treeJson);
            session.setCurrentRound(1);
            session.setMaxRounds(MAX_ROUNDS);
            session.setStatus("ACTIVE");
            session.setCostCredits(START_COST_CREDITS);
            interviewSessionMapper.insert(session);
            sessionId = session.getId();

            int msgRows = interviewMessageMapper.insertForOwnedSession(
                    sessionId, userId, "INTERVIEWER", openingQuestion, 1);
            if (msgRows != 1) {
                throw new BizException("开场提问写入失败");
            }

            creditBillingService.settle(userId, bizId, START_COST_CREDITS);
            settled = true;
            return new StartInterviewResponse(sessionId, openingQuestion, 1, MAX_ROUNDS, START_COST_CREDITS,
                    matchInfo.matchLevel(), matchInfo.matchNote());
        } catch (Exception e) {
            log.error("开启模拟面试失败, userId={}", userId, e);
            if (sessionId != null) {
                try {
                    interviewSessionMapper.abortSession(sessionId, userId);
                } catch (Exception abortEx) {
                    log.error("终止异常会话失败, sessionId={}", sessionId, abortEx);
                }
            }
            if (!settled) {
                try {
                    creditBillingService.refund(userId, bizId, START_COST_CREDITS);
                } catch (Exception refundEx) {
                    log.error("模拟面试启动失败退款异常, userId={}", userId, refundEx);
                }
            }
            String reason = e instanceof BizException ? e.getMessage() : "生成追问树异常";
            throw new BizException("开启模拟面试失败：" + reason + (settled ? "" : "，50 积分已自动退回"));
        }
    }

    public Flux<ServerSentEvent<Object>> replyStream(Long userId, Long sessionId, ReplyRequest request) {
        String lockKey = null;
        String lockToken = null;
        try {
            InterviewSession session = interviewSessionMapper.findByIdAndUserId(sessionId, userId);
            if (session == null) {
                throw new BizException(404, "面试会话不存在");
            }
            if (!"ACTIVE".equals(session.getStatus())) {
                throw new BizException("当前面试会话已结束，请查看复盘报告");
            }
            int round = session.getCurrentRound();
            int maxRounds = session.getMaxRounds();
            if (round > maxRounds) {
                throw new BizException("已达到最大面试轮次");
            }

            lockKey = "lock:interview:reply:" + sessionId;
            lockToken = UUID.randomUUID().toString();
            Boolean acquired = stringRedisTemplate.opsForValue()
                    .setIfAbsent(lockKey, lockToken, Duration.ofSeconds(120));
            if (!Boolean.TRUE.equals(acquired)) {
                return Flux.just(sse("error", payloadOf("sessionId", sessionId,
                        "message", "当前回答正在生成中，请等待本轮结束后再提交")));
            }

            String answer = request.answer().trim().replace("\u0000", "");
            if (interviewMessageMapper.insertForOwnedSession(sessionId, userId, "CANDIDATE", answer, round) != 1) {
                throw new BizException("会话状态已变更，请刷新后重试");
            }

            String systemPrompt = buildInterviewerSystemPrompt(session, round, maxRounds);
            String userPrompt = buildControlledContext(session, round, maxRounds);

            StringBuilder replyBuilder = new StringBuilder();
            AtomicBoolean finalized = new AtomicBoolean(false);
            final String finalLockKey = lockKey;
            final String finalLockToken = lockToken;

            return resilientChatService.streamWithFallback(systemPrompt, userPrompt)
                    .map(chunk -> {
                        replyBuilder.append(chunk);
                        return sse("chunk", payloadOf("sessionId", sessionId, "round", round, "content", chunk));
                    })
                    .concatWith(Mono.defer(() -> {
                        if (!finalized.compareAndSet(false, true)) {
                            return Mono.empty();
                        }
                        String reply = replyBuilder.toString();
                        return Mono.fromCallable(() -> {
                            try {
                                return completeReply(userId, sessionId, round, maxRounds, reply);
                            } finally {
                                releaseReplyLock(finalLockKey, finalLockToken);
                            }
                        }).subscribeOn(Schedulers.boundedElastic());
                    }))
                    .onErrorResume(ex -> {
                        log.error("面试流式输出失败, sessionId={}, reason={}", sessionId, ex.getMessage());
                        if (!finalized.compareAndSet(false, true)) {
                            return Mono.empty();
                        }
                        releaseReplyLock(finalLockKey, finalLockToken);
                        return Mono.just(sse("error", payloadOf("sessionId", sessionId,
                                "message", "面试官回复生成中断，本轮进度未推进，请重新提交回答")));
                    })
                    .doOnCancel(() -> {
                        if (finalized.compareAndSet(false, true)) {
                            log.info("面试流被取消，本轮进度不推进, sessionId={}", sessionId);
                            releaseReplyLock(finalLockKey, finalLockToken);
                        }
                    });
        } catch (BizException | IOException e) {
            if (lockKey != null && lockToken != null) {
                releaseReplyLock(lockKey, lockToken);
            }
            return Flux.just(sse("error", payloadOf("sessionId", sessionId, "message", e.getMessage())));
        }
    }

    private void releaseReplyLock(String lockKey, String lockToken) {
        try {
            stringRedisTemplate.execute(UNLOCK_SCRIPT, List.of(lockKey), lockToken);
        } catch (Exception e) {
            log.warn("释放面试回答防重锁失败, lockKey={}, reason={}", lockKey, e.getMessage());
        }
    }

    public InterviewReportResponse getReport(Long userId, Long sessionId) {
        InterviewSession session = interviewSessionMapper.findByIdAndUserId(sessionId, userId);
        if (session == null) {
            throw new BizException(404, "面试会话不存在");
        }
        List<InterviewReportResponse.MessageItem> messages = interviewMessageMapper.findBySessionId(sessionId, userId)
                .stream()
                .map(m -> new InterviewReportResponse.MessageItem(m.getRole(), m.getContent(), m.getRoundNo(), m.getCreatedAt()))
                .toList();
        JsonNode summaryReport = parseJsonQuietly(session.getSummaryReport());
        String resumeFileName = resumeService.getFileNameMap(userId)
                .getOrDefault(session.getResumeId(), "简历 #" + session.getResumeId());
        MatchInfo matchInfo = extractMatchInfo(session.getQuestionTreeJson());
        return new InterviewReportResponse(session.getId(), session.getStatus(), session.getCurrentRound(),
                session.getMaxRounds(), summaryReport, messages, session.getTargetRole(), resumeFileName,
                buildCurrentTopicInfo(session), matchInfo.matchLevel(), matchInfo.matchNote());
    }

    public List<InterviewListItemResponse> list(Long userId) {
        Map<Long, String> resumeNames = resumeService.getFileNameMap(userId);
        return interviewSessionMapper.findByUserId(userId).stream()
                .map(s -> {
                    JsonNode reportNode = parseJsonQuietly(s.getSummaryReport());
                    Integer overallScore = reportNode != null && reportNode.path("overallScore").isNumber()
                            ? reportNode.path("overallScore").intValue() : null;
                    return new InterviewListItemResponse(s.getId(), s.getResumeId(), s.getTargetRole(),
                            s.getCurrentRound(), s.getMaxRounds(), s.getStatus(), s.getCostCredits(), s.getCreatedAt(),
                            resumeNames.getOrDefault(s.getResumeId(), "简历 #" + s.getResumeId()), overallScore);
                })
                .toList();
    }

    public InterviewReportResponse finishEarly(Long userId, Long sessionId) {
        InterviewSession session = interviewSessionMapper.findByIdAndUserId(sessionId, userId);
        if (session == null) {
            throw new BizException(404, "面试会话不存在");
        }
        if (!"ACTIVE".equals(session.getStatus())) {
            throw new BizException("仅进行中的面试可以提前结束");
        }
        List<InterviewMessage> messages = interviewMessageMapper.findBySessionId(sessionId, userId);
        boolean hasCandidateReply = messages.stream().anyMatch(m -> "CANDIDATE".equals(m.getRole()));
        if (!hasCandidateReply) {
            throw new BizException("请至少回答 1 道题后再提前结束生成复盘");
        }

        String reportJson = generateSummaryReport(sessionId, userId, null);
        int updated = interviewSessionMapper.finishActiveWithReport(sessionId, userId, reportJson);
        if (updated != 1) {
            throw new BizException("会话状态已变更，请刷新后查看");
        }
        return getReport(userId, sessionId);
    }

    public InterviewReportResponse regenerateReport(Long userId, Long sessionId) {
        InterviewSession session = interviewSessionMapper.findByIdAndUserId(sessionId, userId);
        if (session == null) {
            throw new BizException(404, "面试会话不存在");
        }
        if (!"FINISHED".equals(session.getStatus())) {
            throw new BizException("仅已结束的面试可重新生成复盘报告");
        }
        JsonNode existingReport = parseJsonQuietly(session.getSummaryReport());
        JsonNode existingScore = existingReport == null ? null : existingReport.get("overallScore");
        boolean canRegenerate = existingReport == null
                || existingReport.path("fallback").asBoolean(false)
                || existingScore == null
                || existingScore.isNull();
        if (!canRegenerate) {
            throw new BizException("当前复盘报告已完整生成，无需重复生成");
        }
        String reportJson = generateSummaryReport(sessionId, userId, null);
        int updated = interviewSessionMapper.updateSummaryReport(sessionId, userId, reportJson);
        if (updated != 1) {
            throw new BizException("复盘报告更新失败，请刷新后重试");
        }
        return getReport(userId, sessionId);
    }

    @Transactional
    public void deleteSession(Long userId, Long sessionId) {
        interviewMessageMapper.deleteBySessionIdAndUserId(sessionId, userId);
        int deleted = interviewSessionMapper.deleteByIdAndUserId(sessionId, userId);
        if (deleted != 1) {
            throw new BizException(404, "面试会话不存在");
        }
    }

    private JsonNode parseJsonQuietly(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (IOException ignored) {
            // 非预期脏数据时返回 null，不阻塞历史查询
            return null;
        }
    }

    private InterviewReportResponse.CurrentTopicInfo buildCurrentTopicInfo(InterviewSession session) {
        JsonNode root = parseJsonQuietly(session.getQuestionTreeJson());
        JsonNode topics = root == null ? null : root.path("topics");
        if (topics == null || !topics.isArray() || topics.isEmpty()) {
            return null;
        }
        int topicCount = topics.size();
        int maxRounds = session.getMaxRounds() == null || session.getMaxRounds() < 1 ? MAX_ROUNDS : session.getMaxRounds();
        int round = session.getCurrentRound() == null ? 1 : Math.min(Math.max(session.getCurrentRound(), 1), maxRounds);
        int topicIndex = (round - 1) % topicCount;
        int levelIndex = Math.min((round - 1) / topicCount, 2);
        String levelLabel = switch (levelIndex) {
            case 0 -> "L1 核心落地";
            case 1 -> "L2 边界与权衡";
            default -> "L3 底层深挖";
        };
        JsonNode node = topics.get(topicIndex);
        String projectName = node.path("projectName").asText("").trim();
        if (projectName.isEmpty()) {
            projectName = "核心项目";
        }
        List<String> keyPoints = new ArrayList<>();
        JsonNode kpNode = node.path("keyPointsToCheck");
        if (kpNode.isArray()) {
            for (JsonNode item : kpNode) {
                String text = item.asText("").trim();
                if (!text.isEmpty()) {
                    keyPoints.add(text);
                }
            }
        }
        return new InterviewReportResponse.CurrentTopicInfo(topicIndex, topicCount, projectName, levelLabel, keyPoints);
    }

    private ServerSentEvent<Object> completeReply(Long userId, Long sessionId, int round, int maxRounds, String reply) {
        String cleanReply = reply.replace("\u0000", "").trim();
        if (cleanReply.isEmpty()) {
            cleanReply = "（本轮点评生成内容为空，请继续回答下一问题）";
        }
        int nextRound = Math.min(round + 1, maxRounds);

        if (round >= maxRounds) {
            String reportJson = generateSummaryReport(sessionId, userId, cleanReply);
            int updated = interviewSessionMapper.finishWithReport(sessionId, userId, nextRound, round, reportJson);
            if (updated == 1) {
                interviewMessageMapper.insertForOwnedSession(sessionId, userId, "INTERVIEWER", cleanReply, nextRound);
                if (round > 3) {
                    triggerHistorySummaryAsync(userId, sessionId, nextRound);
                }
            }
            return sse("done", payloadOf("sessionId", sessionId, "round", round, "currentRound", nextRound, "finished", true));
        }

        // 先通过 current_round CAS 抢占轮次推进，成功后才写入面试官回复，避免并发重复回答产生孤儿消息
        int updated = interviewSessionMapper.advanceRound(sessionId, userId, nextRound, round);
        if (updated == 1) {
            interviewMessageMapper.insertForOwnedSession(sessionId, userId, "INTERVIEWER", cleanReply, nextRound);
            if (round > 3) {
                triggerHistorySummaryAsync(userId, sessionId, nextRound);
            }
        }
        return sse("done", payloadOf("sessionId", sessionId, "round", round,
                "currentRound", updated == 1 ? nextRound : round, "finished", false));
    }

    private String buildInterviewerSystemPrompt(InterviewSession session, int round, int maxRounds) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("你是一名拥有 10 年经验的「").append(session.getTargetRole())
                .append("」资深面试官，风格严谨、追问犀利。正在面试该岗位的候选人，当前是第 ")
                .append(round).append("/").append(maxRounds).append(" 轮。\n")
                .append("要求：\n")
                .append("1. 先用 2-4 句话对候选人刚才的回答做具体点评（指出亮点、技术遗漏或答非所问之处，严禁空泛夸奖）。\n")
                .append("2. 结合【当前追问树节点】的核心考点与候选人的实际回答提出一个明确的追问，不要重复已问过的问题。\n");
        if (round < maxRounds) {
            prompt.append("3. 本轮只输出点评与下一层追问，不要替候选人作答。\n");
        } else {
            prompt.append("3. 这是第 6 轮最后一题，请在点评后输出简短的面试收尾总结，不要再提出新的追问。\n");
        }
        MatchInfo matchInfo = extractMatchInfo(session.getQuestionTreeJson());
        if ("LOW".equals(matchInfo.matchLevel())) {
            String note = matchInfo.matchNote() != null ? matchInfo.matchNote() : "简历与目标岗位相关性较低";
            prompt.append("【跨行/转岗考察模式】当前候选人简历与目标岗位跨度较大（").append(note)
                    .append("）。请保持专业温和但客观严谨的面试官态度，重点考察可迁移能力、目标岗位实战拆解与核心基础，不要生硬拷打简历中与目标岗位完全无关的领域细节。");
        }
        return prompt.toString();
    }

    private String buildControlledContext(InterviewSession session, int round, int maxRounds) throws IOException {
        // 严格受控上下文：当前追问树节点 + history_summary + 最近 3 轮完整对话（禁止拼接全量历史）
        JsonNode root = objectMapper.readTree(session.getQuestionTreeJson());
        JsonNode topics = root.path("topics");
        String nodeJson = "{}";
        if (topics.isArray() && !topics.isEmpty()) {
            nodeJson = topics.get((round - 1) % topics.size()).toString();
        }

        String summary = session.getHistorySummary() == null || session.getHistorySummary().isBlank()
                ? "（暂无早期摘要）" : session.getHistorySummary();

        List<InterviewMessage> recentDesc = interviewMessageMapper.findRecentBySessionId(
                session.getId(), session.getUserId(), RECENT_MESSAGE_LIMIT);
        List<InterviewMessage> recentChrono = new ArrayList<>(recentDesc);
        Collections.reverse(recentChrono);
        String recentText = recentChrono.stream()
                .map(this::formatMessageLine)
                .collect(Collectors.joining("\n"));

        return "【当前追问树节点】\n" + nodeJson
                + "\n\n【早期对话摘要 history_summary】\n" + summary
                + "\n\n【最近 3 轮完整对话】\n" + recentText;
    }

    private String formatMessageLine(InterviewMessage m) {
        String roleName = switch (m.getRole()) {
            case "INTERVIEWER" -> "面试官";
            case "CANDIDATE" -> "候选人";
            default -> m.getRole();
        };
        String content = m.getContent() == null ? "" : m.getContent();
        if (content.length() > 1500) {
            content = content.substring(0, 1500) + "...";
        }
        return roleName + "（第" + m.getRoundNo() + "轮）：" + content;
    }

    private void triggerHistorySummaryAsync(Long userId, Long sessionId, int nextRound) {
        // 异步在独立线程池执行压缩，不阻塞 SSE done 事件与反应式线程
        summaryExecutor.execute(() -> {
            try {
                int cutoffRound = nextRound - 2; // 仅压缩最近 3 轮之外的早期轮次
                List<InterviewMessage> olderMessages = interviewMessageMapper.findBySessionId(sessionId, userId)
                        .stream()
                        .filter(m -> m.getRoundNo() != null && m.getRoundNo() < cutoffRound)
                        .toList();
                if (olderMessages.isEmpty()) {
                    return;
                }
                InterviewSession session = interviewSessionMapper.findByIdAndUserId(sessionId, userId);
                String previousSummary = session != null && session.getHistorySummary() != null ? session.getHistorySummary() : "";
                String rawHistory = olderMessages.stream().map(this::formatMessageLine).collect(Collectors.joining("\n"));

                String compressed = resilientChatService.callWithFallback(
                        "你是面试记录摘要助手。请将输入的早期模拟面试内容压缩为不超过 200 字的中文摘要，保留已考察技术点、候选人技术薄弱点与亮点，只输出摘要正文，严禁超过 200 字。",
                        "已有摘要：" + previousSummary + "\n待压缩早期记录：\n" + rawHistory);
                if (compressed == null || compressed.isBlank()) {
                    return;
                }
                String summary = compressed.replaceAll("\\s+", " ").trim();
                if (summary.length() > SUMMARY_MAX_CHARS) {
                    summary = summary.substring(0, SUMMARY_MAX_CHARS);
                }
                interviewSessionMapper.updateHistorySummary(sessionId, userId, summary);
            } catch (Exception e) {
                log.warn("异步压缩 history_summary 失败, sessionId={}, reason={}", sessionId, e.getMessage());
            }
        });
    }

    private String generateSummaryReport(Long sessionId, Long userId, String lastReply) {
        String fallbackSummary = lastReply != null && !lastReply.isBlank()
                ? lastReply
                : "已记录本场面试对话。结构化复盘报告暂时生成失败，请点击「重新生成结构化复盘」重试。";
        String fallback = objectNodeFallback(fallbackSummary);
        try {
            InterviewSession session = interviewSessionMapper.findByIdAndUserId(sessionId, userId);
            String targetRole = session != null ? session.getTargetRole() : "目标岗位";
            List<InterviewMessage> messages = interviewMessageMapper.findBySessionId(sessionId, userId);
            String transcript = messages.stream().map(this::formatMessageLine).collect(Collectors.joining("\n"));
            String lastReplySection = lastReply != null && !lastReply.isBlank()
                    ? "\n\n最后一轮收尾点评：\n" + lastReply : "";

            String reportSystemPrompt = "你是拥有 10 年经验的面试复盘专家。请严格按候选人的实际回答质量打 overallScore（0-100 整数）："
                    + "若候选人多次回答“不会/忘了”或答非所问，应如实打 0-40 分，绝不给同情及格分；回答扎实且量化清晰才可给高分。"
                    + "必须返回完整 JSON 对象且包含全部字段：overallScore（0-100 整数）、summary（简明中文总评字符串）、"
                    + "strengths（字符串数组，亮点）、weaknesses（字符串数组，薄弱点清单）、"
                    + "referenceAnswers（数组，每项含 topic 与 answer 参考高分答法）、suggestions（字符串数组，2 周改进建议）。"
                    + "仅输出合法 JSON 对象，不要 Markdown 代码块标记或额外解释。";
            String reportUserPromptBase = "目标岗位：" + targetRole + "\n候选人已回答轮次与对话如下：\n" + transcript + lastReplySection;
            MatchInfo matchInfo = session != null ? extractMatchInfo(session.getQuestionTreeJson()) : new MatchInfo(null, null);
            String crossRoleHint = "";
            if ("LOW".equals(matchInfo.matchLevel())) {
                String note = matchInfo.matchNote() != null ? matchInfo.matchNote() : "简历与目标岗位跨度较大";
                crossRoleHint = "【跨行提示】本场属于跨行/转岗模拟面试（" + note + "），请在 suggestions 中给出针对性的跨行转岗补救路线与简历重构建议。\n";
            }
            final String reportUserPrompt = reportUserPromptBase + crossRoleHint;

            String raw = Mono.fromCallable(() -> resilientChatService.callWithFallback(reportSystemPrompt, reportUserPrompt))
                    .subscribeOn(Schedulers.boundedElastic())
                    .timeout(Duration.ofSeconds(90))
                    .block();
            String jsonText = extractJsonObject(stripCodeFence(raw));
            JsonNode node = jsonText != null ? objectMapper.readTree(jsonText) : null;
            if (node != null && node.isObject() && node.path("overallScore").isNumber()) {
                return objectMapper.writeValueAsString(node);
            }
            log.warn("复盘报告返回非标准 JSON 或缺少数字评分, sessionId={}, rawPreview={}", sessionId,
                    raw == null ? "null" : raw.substring(0, Math.min(raw.length(), 200)));
            return fallback;
        } catch (Exception e) {
            log.warn("生成复盘报告 JSON 失败，使用降级标记报告, sessionId={}, reason={}", sessionId, e.getMessage());
            return fallback;
        }
    }

    private String extractJsonObject(String text) {
        if (text == null) {
            return null;
        }
        int start = text.indexOf('{');
        int end = text.lastIndexOf('}');
        return start >= 0 && end > start ? text.substring(start, end + 1) : null;
    }

    private String objectNodeFallback(String summary) {
        ObjectNode node = objectMapper.createObjectNode();
        node.putNull("overallScore");
        node.put("fallback", true);
        node.put("summary", summary);
        return node.toString();
    }

    private String generateQuestionTree(String targetRole, JsonNode structuredJson) throws Exception {
        String resumeJson = structuredJson != null ? structuredJson.toString() : "{}";
        String userPrompt = "目标岗位：" + targetRole + "\n候选人简历结构化 JSON：\n" + resumeJson;
        String raw = Mono.fromCallable(() -> resilientChatService.callWithFallback(treePrompt, userPrompt))
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(Duration.ofSeconds(90))
                .block();
        JsonNode node = objectMapper.readTree(stripCodeFence(raw));
        if (node == null || !node.isObject() || !node.path("topics").isArray() || node.path("topics").isEmpty()) {
            throw new IllegalStateException("模型返回的追问树缺少有效 topics");
        }
        return objectMapper.writeValueAsString(node);
    }

    private String extractOpeningQuestion(String treeJson) throws IOException {
        JsonNode root = objectMapper.readTree(treeJson);
        String l1Question = root.path("topics").path(0).path("l1Question").asText("");
        if (l1Question.isBlank()) {
            return "请挑选你简历中最核心的一个项目，介绍它的业务背景、整体架构以及你本人负责的核心模块。";
        }
        return l1Question;
    }

    private MatchInfo extractMatchInfo(String treeJson) {
        if (treeJson == null || treeJson.isBlank()) {
            return new MatchInfo(null, null);
        }
        try {
            JsonNode root = objectMapper.readTree(treeJson);
            JsonNode levelNode = root == null ? null : root.get("matchLevel");
            if (levelNode == null || !levelNode.isTextual()) {
                return new MatchInfo(null, null);
            }
            String level = levelNode.asText().trim().toUpperCase();
            if (!"HIGH".equals(level) && !"MEDIUM".equals(level) && !"LOW".equals(level)) {
                return new MatchInfo(null, null);
            }
            JsonNode noteNode = root.get("matchNote");
            String note = noteNode != null && noteNode.isTextual() ? noteNode.asText() : null;
            return new MatchInfo(level, note);
        } catch (Exception e) {
            return new MatchInfo(null, null);
        }
    }

    private record MatchInfo(String matchLevel, String matchNote) {
    }

    private String stripCodeFence(String content) {
        if (content == null) {
            return "";
        }
        String text = content.trim();
        if (text.startsWith("```")) {
            int firstNewline = text.indexOf('\n');
            int lastFence = text.lastIndexOf("```");
            if (firstNewline > 0 && lastFence > firstNewline) {
                text = text.substring(firstNewline + 1, lastFence).trim();
            }
        }
        return text;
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
}
