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
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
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

    private final InterviewSessionMapper interviewSessionMapper;
    private final InterviewMessageMapper interviewMessageMapper;
    private final ResumeService resumeService;
    private final CreditBillingService creditBillingService;
    private final ResilientChatService resilientChatService;
    private final ChatClient deepseekChatClient;
    private final ObjectMapper objectMapper;
    private final Executor summaryExecutor;
    private final String treePrompt;

    public InterviewService(InterviewSessionMapper interviewSessionMapper,
                            InterviewMessageMapper interviewMessageMapper,
                            ResumeService resumeService,
                            CreditBillingService creditBillingService,
                            ResilientChatService resilientChatService,
                            @Qualifier("deepseekChatClient") ChatClient deepseekChatClient,
                            ObjectMapper objectMapper,
                            @Qualifier("resumeParseExecutor") Executor summaryExecutor) throws IOException {
        this.interviewSessionMapper = interviewSessionMapper;
        this.interviewMessageMapper = interviewMessageMapper;
        this.resumeService = resumeService;
        this.creditBillingService = creditBillingService;
        this.resilientChatService = resilientChatService;
        this.deepseekChatClient = deepseekChatClient;
        this.objectMapper = objectMapper;
        this.summaryExecutor = summaryExecutor;
        this.treePrompt = new ClassPathResource("prompts/interview_tree_v1.st")
                .getContentAsString(StandardCharsets.UTF_8);
    }

    public StartInterviewResponse startInterview(Long userId, StartInterviewRequest request) {
        ResumeDetailResponse resume = resumeService.getDetail(userId, request.resumeId());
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
            return new StartInterviewResponse(sessionId, openingQuestion, 1, MAX_ROUNDS, START_COST_CREDITS);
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

            String answer = request.answer().trim().replace("\u0000", "");
            if (interviewMessageMapper.insertForOwnedSession(sessionId, userId, "CANDIDATE", answer, round) != 1) {
                throw new BizException("会话状态已变更，请刷新后重试");
            }

            String systemPrompt = buildInterviewerSystemPrompt(session, round, maxRounds);
            String userPrompt = buildControlledContext(session, round, maxRounds);

            StringBuilder replyBuilder = new StringBuilder();
            AtomicBoolean finalized = new AtomicBoolean(false);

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
                        return Mono.fromCallable(() -> completeReply(userId, sessionId, round, maxRounds, reply))
                                .subscribeOn(Schedulers.boundedElastic());
                    }))
                    .onErrorResume(ex -> {
                        log.error("面试流式输出失败, sessionId={}, reason={}", sessionId, ex.getMessage());
                        if (!finalized.compareAndSet(false, true)) {
                            return Mono.empty();
                        }
                        return Mono.just(sse("error", payloadOf("sessionId", sessionId,
                                "message", "面试官回复生成中断，本轮进度未推进，请重新提交回答")));
                    })
                    .doOnCancel(() -> {
                        if (finalized.compareAndSet(false, true)) {
                            log.info("面试流被取消，本轮进度不推进, sessionId={}", sessionId);
                        }
                    });
        } catch (BizException | IOException e) {
            return Flux.just(sse("error", payloadOf("sessionId", sessionId, "message", e.getMessage())));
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
        JsonNode summaryReport = null;
        if (session.getSummaryReport() != null && !session.getSummaryReport().isBlank()) {
            try {
                summaryReport = objectMapper.readTree(session.getSummaryReport());
            } catch (IOException ignored) {
                // 非预期脏数据时返回 null，不阻塞历史消息查询
            }
        }
        return new InterviewReportResponse(session.getId(), session.getStatus(), session.getCurrentRound(),
                session.getMaxRounds(), summaryReport, messages);
    }

    public List<InterviewListItemResponse> list(Long userId) {
        return interviewSessionMapper.findByUserId(userId).stream()
                .map(s -> new InterviewListItemResponse(s.getId(), s.getResumeId(), s.getTargetRole(),
                        s.getCurrentRound(), s.getMaxRounds(), s.getStatus(), s.getCostCredits(), s.getCreatedAt()))
                .toList();
    }

    private ServerSentEvent<Object> completeReply(Long userId, Long sessionId, int round, int maxRounds, String reply) {
        String cleanReply = reply.replace("\u0000", "").trim();
        if (cleanReply.isEmpty()) {
            cleanReply = "（本轮点评生成内容为空，请继续回答下一问题）";
        }
        int nextRound = Math.min(round + 1, maxRounds);

        if (round >= maxRounds) {
            String reportJson = generateSummaryReport(sessionId, userId, round, cleanReply);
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
        prompt.append("你是一名严谨、犀利的互联网技术面试官，正在面试「").append(session.getTargetRole())
                .append("」岗位的候选人。当前是第 ").append(round).append("/").append(maxRounds).append(" 轮。\n")
                .append("要求：\n")
                .append("1. 先用 2-4 句话对候选人刚才的回答做具体点评（指出亮点、技术遗漏或答非所问之处，严禁空泛夸奖）。\n")
                .append("2. 结合【当前追问树节点】的核心考点与候选人的实际回答提出一个明确的追问，不要重复已问过的问题。\n");
        if (round < maxRounds) {
            prompt.append("3. 本轮只输出点评与下一层追问，不要替候选人作答。\n");
        } else {
            prompt.append("3. 这是第 6 轮最后一题，请在点评后输出简短的面试收尾总结，不要再提出新的追问。\n");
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

                String compressed = deepseekChatClient.prompt()
                        .system("你是面试记录摘要助手。请将输入的早期模拟面试内容压缩为不超过 200 字的中文摘要，保留已考察技术点、候选人技术薄弱点与亮点，只输出摘要正文，严禁超过 200 字。")
                        .user("已有摘要：" + previousSummary + "\n待压缩早期记录：\n" + rawHistory)
                        .call()
                        .content();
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

    private String generateSummaryReport(Long sessionId, Long userId, int round, String lastReply) {
        String fallback = objectNodeFallback(lastReply);
        try {
            List<InterviewMessage> messages = interviewMessageMapper.findBySessionId(sessionId, userId);
            String transcript = messages.stream().map(this::formatMessageLine).collect(Collectors.joining("\n"));
            String raw = Mono.fromCallable(() -> deepseekChatClient.prompt()
                            .system("你是面试复盘专家。请根据整场模拟面试记录输出复盘报告 JSON：overallScore（0-100整数）、strengths（亮点数组）、weaknesses（薄弱点清单数组）、referenceAnswers（数组，每项含 topic 与 answer 参考高分答法）、suggestions（2周改进建议数组）。仅输出合法 JSON 对象，不要 Markdown 代码块标记。")
                            .user("本场共 " + round + " 轮，最后一轮点评：" + lastReply + "\n完整面试记录：\n" + transcript)
                            .call()
                            .content())
                    .subscribeOn(Schedulers.boundedElastic())
                    .timeout(Duration.ofSeconds(60))
                    .block();
            JsonNode node = objectMapper.readTree(stripCodeFence(raw));
            return node != null && node.isObject() ? objectMapper.writeValueAsString(node) : fallback;
        } catch (Exception e) {
            log.warn("生成复盘报告 JSON 失败，使用兜底报告, sessionId={}, reason={}", sessionId, e.getMessage());
            return fallback;
        }
    }

    private String objectNodeFallback(String summary) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("overallScore", 60);
        node.put("summary", summary);
        return node.toString();
    }

    private String generateQuestionTree(String targetRole, JsonNode structuredJson) throws Exception {
        String resumeJson = structuredJson != null ? structuredJson.toString() : "{}";
        String raw = Mono.fromCallable(() -> deepseekChatClient.prompt()
                        .system(treePrompt)
                        .user("目标岗位：" + targetRole + "\n候选人简历结构化 JSON：\n" + resumeJson)
                        .call()
                        .content())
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
