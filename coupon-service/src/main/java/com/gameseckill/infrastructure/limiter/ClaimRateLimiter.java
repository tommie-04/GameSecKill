package com.gameseckill.infrastructure.limiter;

import com.gameseckill.infrastructure.limiter.exception.RateLimitException;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

import static com.gameseckill.infrastructure.redis.RedisConstants.CLAIM_RATE_KEY;

@Aspect
@Component
public class ClaimRateLimiter {
    private static final DefaultRedisScript<Long> SCRIPT = new DefaultRedisScript<>();

    static {
        SCRIPT.setLocation(new ClassPathResource("lua/limiter.lua"));
        SCRIPT.setResultType(Long.class);
    }

    private final StringRedisTemplate redis;
    private final long windowMillis;
    private final String limit;

    public ClaimRateLimiter(StringRedisTemplate redis,
                            @Value("${gameseckill.claim.rate-limit.window-seconds}") long windowSeconds,
                            @Value("${gameseckill.claim.rate-limit.requests}") int requests) {
        this.redis = redis;
        this.windowMillis = windowSeconds * 1000;
        this.limit = Integer.toString(requests);
    }

    @Before(value = "@annotation(com.gameseckill.infrastructure.limiter.ClaimRateLimited) && args(campaignId,userId)",
            argNames = "campaignId,userId")
    public void check(long campaignId, long userId) {
        String key = CLAIM_RATE_KEY + campaignId + ":" + userId;
        long accepted = redis.execute(SCRIPT, List.of(key), Long.toString(windowMillis),
                limit, Long.toString(System.currentTimeMillis()), UUID.randomUUID().toString());
        if (accepted == 0) {
            throw new RateLimitException("抢券请求过于频繁，请稍后再试");
        }
    }
}
