package com.resumecoach.modules.interview.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.OffsetDateTime;
import java.util.List;

public record InterviewReportResponse(
        Long sessionId,
        String status,
        Integer currentRound,
        Integer maxRounds,
        JsonNode summaryReport,
        List<MessageItem> messages,
        String targetRole,
        String resumeFileName,
        CurrentTopicInfo currentTopic,
        String matchLevel,
        String matchNote
) {
    public record MessageItem(
            String role,
            String content,
            Integer roundNo,
            OffsetDateTime createdAt
    ) {
    }

    public record CurrentTopicInfo(
            int topicIndex,
            int totalTopics,
            String projectName,
            String levelLabel,
            List<String> keyPoints
    ) {
    }
}
