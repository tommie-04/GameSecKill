package com.gameseckill;

import com.gameseckill.coupon.service.Reservations;
import com.gameseckill.infrastructure.limiter.exception.RateLimitException;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "EVENTS_ENABLED=false")
class ReservationTest {
    @Autowired Reservations reservations;
    @Autowired JdbcTemplate db;

    @Autowired com.gameseckill.coupon.service.Fulfillment fulfillment;

    @Autowired org.springframework.data.redis.core.StringRedisTemplate redis;

    @Test
    void repairsOrphanOnlyOnce() {
        long id = System.currentTimeMillis();
        String stock = "gameseckill:paid:stock:" + id;
        redis.opsForValue().set(stock, "0");
        redis.opsForHash().put("gameseckill:paid:owners:" + id, "42", Long.toString(id));
        redis.opsForZSet().add("gameseckill:pending", id + ":42:" + id, 0);
        reservations.reconcile();
        reservations.reconcile();
        assertEquals("1", redis.opsForValue().get(stock));
        redis.delete(stock);
    }

    @Test
    void oldCloseCannotReleaseNewOrder() throws Exception {
        long campaign = System.currentTimeMillis();
        db.update("insert into campaign_stock values(?,1,now()-interval 1 minute,now()+interval 1 day)", campaign);
        reservations.warm();
        String first = (String) reservations.reserve(campaign, 42).getData();
        String closed = "{\"id\":" + first + ",\"user\":42,\"campaign\":" + campaign + "}";
        fulfillment.close(closed);
        String second = (String) reservations.reserve(campaign, 42).getData();
        fulfillment.close(closed);
        assertEquals("已有有效订单", reservations.reserve(campaign, 42).getErrorMsg());
        fulfillment.issue(closed.replace(first, second));
        fulfillment.issue(closed.replace(first, second));
        redis.delete("gameseckill:paid:owners:" + campaign);
        reservations.warm();
        assertEquals("已有有效订单", reservations.reserve(campaign, 42).getErrorMsg());
        assertEquals(1, db.queryForObject("SELECT COUNT(*) FROM coupon_claim WHERE campaign_id=?", Integer.class, campaign));
        assertEquals(0, db.queryForObject("SELECT stock FROM campaign_stock WHERE campaign_id=?", Integer.class, campaign));
        db.update("DELETE FROM coupon_claim WHERE campaign_id=?", campaign);
        db.update("DELETE FROM outbox WHERE campaign_id=?", campaign);
        db.update("DELETE FROM reservation WHERE campaign_id=?", campaign);
        db.update("DELETE FROM campaign_stock WHERE campaign_id=?", campaign);
    }

    @Test
    void onlyOneBuyerCanClaimTheLastUnit() {
        long campaign = System.currentTimeMillis();
        db.update("insert into campaign_stock values(?,1,now()-interval 1 minute,now()+interval 1 day)", campaign);
        reservations.warm();
        try {
            long wins = LongStream.range(1, 25).parallel()
                    .filter(user -> reservations.reserve(campaign, user).getSuccess()).count();
            assertEquals(1, wins);
            long winner = db.queryForObject("select user_id from reservation where campaign_id=?", Long.class, campaign);
            assertEquals(1, db.queryForObject("select count(*) from outbox where campaign_id=?", Integer.class, campaign));
            for (int i = 1; i < 8; i++) {
                assertEquals("已有有效订单", reservations.reserve(campaign, winner).getErrorMsg());
            }
            assertThrows(RateLimitException.class, () -> reservations.reserve(campaign, winner));
        } finally {
            db.update("delete from outbox where campaign_id=?", campaign);
            db.update("delete from reservation where campaign_id=?", campaign);
            db.update("delete from campaign_stock where campaign_id=?", campaign);
        }
    }
}
