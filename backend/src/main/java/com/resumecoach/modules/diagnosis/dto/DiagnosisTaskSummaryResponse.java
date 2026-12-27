package com.resumecoach.modules.diagnosis.dto;

import java.time.OffsetDateTime;

public record DiagnosisTaskSummaryResponse(
        Long taskId,
        Long resumeId,
        String fileName,
        String targetRole,
        String status,
        String jdPreview,
        OffsetDateTime createdAt
) {
}
