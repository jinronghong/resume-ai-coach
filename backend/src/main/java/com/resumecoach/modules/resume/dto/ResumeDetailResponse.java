package com.resumecoach.modules.resume.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.OffsetDateTime;

public record ResumeDetailResponse(
        Long id,
        String fileName,
        String parseStatus,
        JsonNode structuredJson,
        String rawText,
        OffsetDateTime createdAt
) {
}
