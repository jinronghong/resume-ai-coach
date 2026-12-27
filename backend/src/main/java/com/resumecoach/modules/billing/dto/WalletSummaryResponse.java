package com.resumecoach.modules.billing.dto;

import java.time.OffsetDateTime;
import java.util.List;

public record WalletSummaryResponse(
        Integer balanceCredits,
        Integer frozenCredits,
        List<LedgerItemResponse> ledgers
) {
    public record LedgerItemResponse(
            Long id,
            String bizType,
            String bizId,
            Integer deltaCredits,
            Integer balanceAfter,
            OffsetDateTime createdAt
    ) {
    }
}
