package com.gameseckill.coupon.service;

import com.gameseckill.common.dto.Result;
import com.gameseckill.infrastructure.limiter.ClaimRateLimited;
import com.gameseckill.infrastructure.redis.RedisIdWorker;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class Reservations {
    private static final String PENDING = "gameseckill:pending";
    private static final DefaultRedisScript<Long> RESERVE = script("seckill");
    private static final DefaultRedisScript<Long> RELEASE = script("release");
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final RedisIdWorker ids;
    private final StringRedisTemplate redis;

    private static DefaultRedisScript<Long> script(String name) {
        var script = new DefaultRedisScript<Long>();
        script.setLocation(new ClassPathResource("lua/" + name + ".lua"));
        script.setResultType(Long.class);
        return script;
    }

    private String stock(long campaign) { return "gameseckill:paid:stock:" + campaign; }
    private String holds(long campaign) { return "gameseckill:paid:reservations:" + campaign; }
    private String window(long campaign) { return "gameseckill:paid:window:" + campaign; }

    @EventListener(ApplicationReadyEvent.class)
    public void warm() {
        db.query("SELECT * FROM campaign_stock", row -> {
            long campaign = row.getLong("campaign_id");
            redis.opsForValue().setIfAbsent(stock(campaign), row.getString("stock"));
            redis.opsForHash().putAll(window(campaign), Map.of(
                    "begin", Long.toString(row.getTimestamp("begin_time").toInstant().getEpochSecond()),
                    "end", Long.toString(row.getTimestamp("end_time").toInstant().getEpochSecond())));
        });
        db.query("SELECT campaign_id,user_id,id FROM reservation WHERE state = 'RESERVED'", row -> {
            redis.opsForHash().putIfAbsent(holds(row.getLong("campaign_id")),
                    row.getString("id"), row.getString("user_id"));
        });
    }

    @ClaimRateLimited
    public Result reserve(long campaign, long user) {
        long id = ids.nextId("reservation");
        String marker = campaign + ":" + user + ":" + id;
        long code = redis.execute(RESERVE, List.of(stock(campaign), holds(campaign), window(campaign), PENDING),
                Long.toString(user), Long.toString(id), marker);
        if (code == 1) return Result.fail("库存不足");
        if (code == 3) return Result.fail("活动未开放");
        boolean accepted = tx.execute(status -> {
            int changed = db.update("""
                    UPDATE campaign_stock SET stock=stock-1
                    WHERE campaign_id=? AND stock>0 AND begin_time<=NOW() AND end_time>NOW()
                    """, campaign);
            if (changed == 0) return false;
            db.update("INSERT INTO reservation(id,user_id,campaign_id) VALUES(?,?,?)", id, user, campaign);
            db.update("INSERT INTO outbox(topic,reservation_id,user_id,campaign_id) VALUES('coupon.reserved',?,?,?)",
                    id, user, campaign);
            return true;
        });
        if (!accepted) {
            release(campaign, user, id);
            return Result.fail("活动结束或库存不足");
        }
        redis.opsForZSet().remove(PENDING, marker);
        return Result.ok(Long.toString(id));
    }

    public void release(long campaign, long user, long id) {
        redis.execute(RELEASE, List.of(stock(campaign), holds(campaign), PENDING),
                Long.toString(user), Long.toString(id), campaign + ":" + user + ":" + id);
    }

    public void complete(long campaign, long id) {
        redis.opsForHash().delete(holds(campaign), Long.toString(id));
    }

    @Scheduled(fixedDelay = 10000)
    public void reconcile() {
        for (String marker : redis.opsForZSet().rangeByScore(PENDING, 0, Instant.now().getEpochSecond() - 60, 0, 200)) {
            String[] parts = marker.split(":");
            long id = Long.parseLong(parts[2]);
            if (db.queryForObject("SELECT COUNT(*) FROM reservation WHERE id=? AND state<>'CLOSED'", Long.class, id) == 0) {
                release(Long.parseLong(parts[0]), Long.parseLong(parts[1]), id);
            } else {
                redis.opsForZSet().remove(PENDING, marker);
            }
        }
    }
}
