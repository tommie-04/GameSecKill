package com.gameseckill.infrastructure.redis;

public class RedisConstants {
    public static final String LOGIN_CODE_KEY = "gameseckill:login:code:";
    public static final Long LOGIN_CODE_TTL = 2L;
    public static final String LOGIN_USER_KEY = "gameseckill:login:session:";
    public static final Long LOGIN_USER_TTL = 36000L;

    public static final String CACHE_CAMPAIGN_LIST_KEY = "gameseckill:cache:campaigns:";
    public static final String CLAIM_RATE_KEY = "gameseckill:claim:rate:";
    public static final String SECKILL_STOCK_KEY = "gameseckill:stock:";
    public static final String SECKILL_CLAIM_KEY = "gameseckill:claim:users:";
    public static final String SECKILL_WINDOW_KEY = "gameseckill:window:";
    public static final String USER_SIGN_KEY = "gameseckill:sign:";
}
