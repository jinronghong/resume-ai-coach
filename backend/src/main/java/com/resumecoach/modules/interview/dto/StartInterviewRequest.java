package com.resumecoach.modules.interview.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record StartInterviewRequest(
        @NotNull(message = "resumeId 不能为空")
        Long resumeId,

        @NotBlank(message = "targetRole 不能为空")
        @Pattern(regexp = "^[\\u4e00-\\u9fa5A-Za-z0-9_\\- /+.#()（）]{1,64}$", message = "目标岗位名称长度需在 1-64 字符内，不能包含特殊引号")
        String targetRole
) {
}
