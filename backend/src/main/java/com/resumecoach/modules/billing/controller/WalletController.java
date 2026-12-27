package com.resumecoach.modules.billing.controller;

import com.resumecoach.common.BizException;
import com.resumecoach.common.Result;
import com.resumecoach.common.UserContext;
import com.resumecoach.modules.billing.dto.WalletSummaryResponse;
import com.resumecoach.modules.billing.service.CreditBillingService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/wallet")
public class WalletController {

    private final CreditBillingService creditBillingService;

    public WalletController(CreditBillingService creditBillingService) {
        this.creditBillingService = creditBillingService;
    }

    @GetMapping("/summary")
    public Result<WalletSummaryResponse> summary() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BizException(401, "未登录");
        }
        return Result.ok(creditBillingService.getWalletSummary(userId));
    }
}
