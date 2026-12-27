package com.resumecoach.modules.interview.controller;

import com.resumecoach.common.BizException;
import com.resumecoach.common.Result;
import com.resumecoach.common.UserContext;
import com.resumecoach.infra.ratelimit.LimitType;
import com.resumecoach.infra.ratelimit.RateLimit;
import com.resumecoach.modules.interview.dto.InterviewListItemResponse;
import com.resumecoach.modules.interview.dto.InterviewReportResponse;
import com.resumecoach.modules.interview.dto.ReplyRequest;
import com.resumecoach.modules.interview.dto.StartInterviewRequest;
import com.resumecoach.modules.interview.dto.StartInterviewResponse;
import com.resumecoach.modules.interview.service.InterviewService;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.List;

@RestController
@RequestMapping("/api/interviews")
public class InterviewController {

    private final InterviewService interviewService;

    public InterviewController(InterviewService interviewService) {
        this.interviewService = interviewService;
    }

    @RateLimit(type = LimitType.USER_ID, limit = 5, windowSeconds = 60)
    @PostMapping("/start")
    public Result<StartInterviewResponse> start(@Valid @RequestBody StartInterviewRequest request) {
        return Result.ok(interviewService.startInterview(currentUserId(), request));
    }

    @RateLimit(type = LimitType.USER_ID, limit = 10, windowSeconds = 60)
    @PostMapping(value = "/{sessionId}/reply", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<Object>> reply(@PathVariable Long sessionId,
                                               @Valid @RequestBody ReplyRequest request) {
        return interviewService.replyStream(currentUserId(), sessionId, request);
    }

    @GetMapping("/{sessionId}/report")
    public Result<InterviewReportResponse> report(@PathVariable Long sessionId) {
        return Result.ok(interviewService.getReport(currentUserId(), sessionId));
    }

    @GetMapping
    public Result<List<InterviewListItemResponse>> list() {
        return Result.ok(interviewService.list(currentUserId()));
    }

    @RateLimit(type = LimitType.USER_ID, limit = 5, windowSeconds = 60)
    @PostMapping("/{sessionId}/finish")
    public Result<InterviewReportResponse> finishEarly(@PathVariable Long sessionId) {
        return Result.ok(interviewService.finishEarly(currentUserId(), sessionId));
    }

    @RateLimit(type = LimitType.USER_ID, limit = 3, windowSeconds = 60)
    @PostMapping("/{sessionId}/regenerate-report")
    public Result<InterviewReportResponse> regenerateReport(@PathVariable Long sessionId) {
        return Result.ok(interviewService.regenerateReport(currentUserId(), sessionId));
    }

    @DeleteMapping("/{sessionId}")
    public Result<Void> delete(@PathVariable Long sessionId) {
        interviewService.deleteSession(currentUserId(), sessionId);
        return Result.ok(null);
    }

    private Long currentUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BizException(401, "未登录");
        }
        return userId;
    }
}
