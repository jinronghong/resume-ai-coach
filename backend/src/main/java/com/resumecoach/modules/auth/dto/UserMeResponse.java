package com.resumecoach.modules.auth.dto;

public record UserMeResponse(
        Long id,
        String email,
        Integer balanceCredits,
        Integer frozenCredits
) {
}
