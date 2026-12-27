package com.resumecoach.modules.auth.controller;

import com.resumecoach.common.BizException;
import com.resumecoach.common.Result;
import com.resumecoach.common.UserContext;
import com.resumecoach.infra.ratelimit.LimitType;
import com.resumecoach.infra.ratelimit.RateLimit;
import com.resumecoach.modules.auth.dto.LoginRequest;
import com.resumecoach.modules.auth.dto.RegisterRequest;
import com.resumecoach.modules.auth.dto.TokenResponse;
import com.resumecoach.modules.auth.dto.UserMeResponse;
import com.resumecoach.modules.auth.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @RateLimit(type = LimitType.IP, limit = 5, windowSeconds = 60)
    @PostMapping("/register")
    public Result<TokenResponse> register(@Valid @RequestBody RegisterRequest request) {
        return Result.ok(new TokenResponse(authService.register(request)));
    }

    @RateLimit(type = LimitType.IP, limit = 10, windowSeconds = 60)
    @PostMapping("/login")
    public Result<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
        return Result.ok(new TokenResponse(authService.login(request)));
    }

    @GetMapping("/me")
    public Result<UserMeResponse> me() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BizException(401, "未登录");
        }
        return Result.ok(authService.getCurrentUser(userId));
    }
}
