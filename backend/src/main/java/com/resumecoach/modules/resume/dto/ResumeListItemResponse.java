package com.resumecoach.modules.resume.dto;

import java.time.OffsetDateTime;

public record ResumeListItemResponse(
        Long id,
        String fileName,
        String parseStatus,
        OffsetDateTime createdAt
) {
}
