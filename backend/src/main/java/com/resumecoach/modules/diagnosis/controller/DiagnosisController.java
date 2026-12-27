package com.resumecoach.modules.diagnosis.controller;

import com.resumecoach.common.BizException;
import com.resumecoach.common.Result;
import com.resumecoach.common.UserContext;
import com.resumecoach.infra.ratelimit.LimitType;
import com.resumecoach.infra.ratelimit.RateLimit;
import com.resumecoach.modules.diagnosis.dto.DiagnosisStreamRequest;
import com.resumecoach.modules.diagnosis.dto.DiagnosisTaskResponse;
import com.resumecoach.modules.diagnosis.dto.DiagnosisTaskSummaryResponse;
import com.resumecoach.modules.diagnosis.service.DiagnosisService;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.List;

@RestController
@RequestMapping("/api/diagnosis")
public class DiagnosisController {

    private final DiagnosisService diagnosisService;

    public DiagnosisController(DiagnosisService diagnosisService) {
        this.diagnosisService = diagnosisService;
    }

    @RateLimit(type = LimitType.USER_ID, limit = 5, windowSeconds = 60)
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<Object>> stream(@Valid @RequestBody DiagnosisStreamRequest request) {
        return diagnosisService.streamDiagnosis(currentUserId(), request);
    }

    @GetMapping
    public Result<List<DiagnosisTaskSummaryResponse>> list() {
        return Result.ok(diagnosisService.listDiagnosisSummaries(currentUserId()));
    }

    @GetMapping("/{taskId}")
    public Result<DiagnosisTaskResponse> detail(@PathVariable Long taskId) {
        return Result.ok(diagnosisService.getTaskDetail(currentUserId(), taskId));
    }

    private Long currentUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BizException(401, "未登录");
        }
        return userId;
    }
}
