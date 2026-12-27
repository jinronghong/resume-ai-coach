package com.resumecoach.modules.billing.controller;

import com.resumecoach.common.BizException;
import com.resumecoach.common.Result;
import com.resumecoach.common.UserContext;
import com.resumecoach.infra.ratelimit.LimitType;
import com.resumecoach.infra.ratelimit.RateLimit;
import com.resumecoach.modules.billing.dto.CdkeyRedeemRequest;
import com.resumecoach.modules.billing.dto.CdkeyRedeemResponse;
import com.resumecoach.modules.billing.service.CreditBillingService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/pay")
public class PayController {

    private final CreditBillingService creditBillingService;

    public PayController(CreditBillingService creditBillingService) {
        this.creditBillingService = creditBillingService;
    }

    @RateLimit(type = LimitType.USER_ID, limit = 10, windowSeconds = 60)
    @PostMapping("/cdkey/redeem")
    public Result<CdkeyRedeemResponse> redeem(@Valid @RequestBody CdkeyRedeemRequest request) {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BizException(401, "未登录");
        }
        return Result.ok(creditBillingService.redeemCdkey(userId, request.code()));
    }
}
