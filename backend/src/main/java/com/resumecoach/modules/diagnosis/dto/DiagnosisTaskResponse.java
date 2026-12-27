package com.resumecoach.modules.diagnosis.dto;

import java.time.OffsetDateTime;

public record DiagnosisTaskResponse(
        Long id,
        Long resumeId,
        String targetRole,
        String jdText,
        String status,
        String reportContent,
        String modelUsed,
        Integer costCredits,
        OffsetDateTime createdAt
) {
}
