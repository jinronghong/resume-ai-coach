package com.resumecoach.modules.billing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CdkeyRedeemRequest(
        @NotBlank(message = "卡密不能为空")
        @Size(max = 64, message = "卡密长度不能超过 64 字符")
        String code
) {
}
