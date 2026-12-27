package com.resumecoach.modules.interview.dto;

public record StartInterviewResponse(
        Long sessionId,
        String openingQuestion,
        Integer currentRound,
        Integer maxRounds,
        Integer costCredits,
        String matchLevel,
        String matchNote
) {
}
