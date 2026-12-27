package com.resumecoach.modules.diagnosis.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record DiagnosisStreamRequest(
        @NotNull(message = "resumeId 不能为空")
        Long resumeId,

        @NotBlank(message = "targetRole 不能为空")
        @Pattern(regexp = "^[\\u4e00-\\u9fa5A-Za-z0-9_\\- /+.#()（）]{1,64}$", message = "目标岗位名称长度需在 1-64 字符内，不能包含特殊引号")
        String targetRole,

        @Size(max = 10000, message = "JD 内容长度不能超过 10000 字符")
        String jdText
) {
}
