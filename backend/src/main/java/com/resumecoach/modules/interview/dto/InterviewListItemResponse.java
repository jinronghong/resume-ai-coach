package com.resumecoach.modules.interview.dto;

import java.time.OffsetDateTime;

public record InterviewListItemResponse(
        Long id,
        Long resumeId,
        String targetRole,
        Integer currentRound,
        Integer maxRounds,
        String status,
        Integer costCredits,
        OffsetDateTime createdAt,
        String resumeFileName,
        Integer overallScore
) {
}
