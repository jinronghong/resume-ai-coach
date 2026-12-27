package com.resumecoach.modules.interview.entity;

import java.time.OffsetDateTime;

public class InterviewSession {

    private Long id;
    private Long userId;
    private Long resumeId;
    private String targetRole;
    private String questionTreeJson;
    private String historySummary;
    private Integer currentRound;
    private Integer maxRounds;
    private String status;
    private String summaryReport;
    private Integer costCredits;
    private OffsetDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Long getResumeId() {
        return resumeId;
    }

    public void setResumeId(Long resumeId) {
        this.resumeId = resumeId;
    }

    public String getTargetRole() {
        return targetRole;
    }

    public void setTargetRole(String targetRole) {
        this.targetRole = targetRole;
    }

    public String getQuestionTreeJson() {
        return questionTreeJson;
    }

    public void setQuestionTreeJson(String questionTreeJson) {
        this.questionTreeJson = questionTreeJson;
    }

    public String getHistorySummary() {
        return historySummary;
    }

    public void setHistorySummary(String historySummary) {
        this.historySummary = historySummary;
    }

    public Integer getCurrentRound() {
        return currentRound;
    }

    public void setCurrentRound(Integer currentRound) {
        this.currentRound = currentRound;
    }

    public Integer getMaxRounds() {
        return maxRounds;
    }

    public void setMaxRounds(Integer maxRounds) {
        this.maxRounds = maxRounds;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getSummaryReport() {
        return summaryReport;
    }

    public void setSummaryReport(String summaryReport) {
        this.summaryReport = summaryReport;
    }

    public Integer getCostCredits() {
        return costCredits;
    }

    public void setCostCredits(Integer costCredits) {
        this.costCredits = costCredits;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
