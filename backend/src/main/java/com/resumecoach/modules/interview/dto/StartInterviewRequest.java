package com.resumecoach.modules.interview.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record StartInterviewRequest(
        @NotNull(message = "resumeId 不能为空")
        Long resumeId,

        @NotBlank(message = "targetRole 不能为空")
        @Pattern(regexp = "^[A-Za-z0-9_]{1,64}$", message = "targetRole 仅支持字母、数字、下划线，长度 1-64")
        String targetRole
) {
}
