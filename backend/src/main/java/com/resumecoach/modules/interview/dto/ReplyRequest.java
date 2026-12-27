package com.resumecoach.modules.interview.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ReplyRequest(
        @NotBlank(message = "回答不能为空")
        @Size(max = 10000, message = "回答长度不能超过 10000 字符")
        String answer
) {
}
