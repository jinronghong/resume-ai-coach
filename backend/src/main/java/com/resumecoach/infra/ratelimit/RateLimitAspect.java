package com.resumecoach.infra.ratelimit;

import com.resumecoach.common.BizException;
import com.resumecoach.common.UserContext;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Collections;

@Aspect
@Component
public class RateLimitAspect {

    private static final String FIXED_WINDOW_SCRIPT = """
            local c = redis.call('INCR', KEYS[1])
            if c == 1 then
                redis.call('EXPIRE', KEYS[1], ARGV[1])
            end
            return c
            """;
    private static final RedisScript<Long> FIXED_WINDOW_REDIS_SCRIPT = RedisScript.of(FIXED_WINDOW_SCRIPT, Long.class);

    private final StringRedisTemplate stringRedisTemplate;

    public RateLimitAspect(StringRedisTemplate stringRedisTemplate) {
        this.stringRedisTemplate = stringRedisTemplate;
    }

    @Around("@annotation(rateLimit)")
    public Object around(ProceedingJoinPoint joinPoint, RateLimit rateLimit) throws Throwable {
        String dimension = rateLimit.type() == LimitType.IP ? "IP" : "USER_ID";
        String identifier = rateLimit.type() == LimitType.IP ? resolveClientIp() : resolveUserId();
        String name = rateLimit.key().isBlank()
                ? joinPoint.getSignature().getDeclaringType().getSimpleName() + "." + joinPoint.getSignature().getName()
                : rateLimit.key();
        String redisKey = "rate_limit:" + name + ":" + dimension + ":" + identifier;

        Long count = stringRedisTemplate.execute(
                FIXED_WINDOW_REDIS_SCRIPT, Collections.singletonList(redisKey), String.valueOf(rateLimit.windowSeconds()));
        if (count != null && count > rateLimit.limit()) {
            throw new BizException(429, "请求过于频繁，请稍后再试");
        }
        return joinPoint.proceed();
    }

    private String resolveUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BizException(401, "请先登录");
        }
        return String.valueOf(userId);
    }

    private String resolveClientIp() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            String forwardedFor = request.getHeader("X-Forwarded-For");
            if (forwardedFor != null && !forwardedFor.isBlank()) {
                for (String part : forwardedFor.split(",")) {
                    String ip = part.trim();
                    if (!ip.isEmpty() && !"unknown".equalsIgnoreCase(ip)) {
                        return ip;
                    }
                }
            }
            String remoteAddr = request.getRemoteAddr();
            if (remoteAddr != null && !remoteAddr.isBlank()) {
                return remoteAddr;
            }
        }
        return "unknown";
    }
}
