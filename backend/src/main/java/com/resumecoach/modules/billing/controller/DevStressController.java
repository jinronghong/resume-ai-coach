package com.resumecoach.modules.billing.controller;

import com.resumecoach.common.BizException;
import com.resumecoach.common.Result;
import com.resumecoach.common.UserContext;
import com.resumecoach.modules.billing.service.CreditBillingService;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@Profile("dev")
@RestController
@RequestMapping("/api/dev/stress")
public class DevStressController {

    private final CreditBillingService creditBillingService;

    public DevStressController(CreditBillingService creditBillingService) {
        this.creditBillingService = creditBillingService;
    }

    @PostMapping("/freeze")
    public Result<String> freeze(@RequestBody(required = false) StressFreezeRequest request) {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BizException(401, "请先登录");
        }
        int cost = request != null && request.cost() != null ? request.cost() : 20;
        if (cost <= 0) {
            throw new BizException("cost 必须大于 0");
        }
        String bizId = request != null && request.bizId() != null && !request.bizId().isBlank()
                ? request.bizId().trim()
                : "STRESS:" + UUID.randomUUID();
        creditBillingService.freeze(userId, bizId, cost);
        return Result.ok("ok");
    }

    public record StressFreezeRequest(Integer cost, String bizId) {
    }
}
