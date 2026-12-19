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
        redis.opsForHash().put("gameseckill:paid:reservations:" + id, Long.toString(id), "42");
        redis.opsForZSet().add("gameseckill:pending", id + ":42:" + id, 0);
        reservations.reconcile();
        reservations.reconcile();
        assertEquals("1", redis.opsForValue().get(stock));
        redis.delete(stock);
    }

    @Test
    void samePlayerMayBuyMultipleAndReplayDoesNotReleaseOtherReservations() throws Exception {
        long campaign = System.currentTimeMillis();
        db.update("insert into campaign_stock values(?,3,now()-interval 1 minute,now()+interval 1 day)", campaign);
        reservations.warm();
        try {
            String first = (String) reservations.reserve(campaign, 42).getData();
            String second = (String) reservations.reserve(campaign, 42).getData();
            String third = (String) reservations.reserve(campaign, 42).getData();
            assertNotEquals(first,second);
            assertEquals("库存不足", reservations.reserve(campaign,42).getErrorMsg());
            String closed = "{\"id\":" + first + ",\"user\":42,\"campaign\":" + campaign + "}";
            fulfillment.close(closed);
            fulfillment.close(closed);
            assertEquals("1",redis.opsForValue().get("gameseckill:paid:stock:"+campaign));
            assertEquals(1,db.queryForObject("SELECT stock FROM campaign_stock WHERE campaign_id=?",Integer.class,campaign));
            fulfillment.issue(closed.replace(first,second));
            fulfillment.issue(closed.replace(first,second));
            fulfillment.issue(closed.replace(first,third));
            assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM coupon_claim WHERE campaign_id=?", Integer.class, campaign));
            assertEquals(1, db.queryForObject("SELECT stock FROM campaign_stock WHERE campaign_id=?", Integer.class, campaign));
        } finally {
            cleanup(campaign);
        }
    }

    @Test
    void onlyOneBuyerCanClaimTheLastUnit() {
        long campaign = System.currentTimeMillis();
        db.update("insert into campaign_stock values(?,1,now()-interval 1 minute,now()+interval 1 day)", campaign);
        reservations.warm();
        try {
            long wins = LongStream.range(1, 25).parallel()
                    .filter(user -> reservations.reserve(campaign,user).getSuccess()).count();
            assertEquals(1,wins);
            long winner = db.queryForObject("select user_id from reservation where campaign_id=?", Long.class,campaign);
            assertEquals(1,db.queryForObject("select count(*) from outbox where campaign_id=?",Integer.class,campaign));
            for (int i=1;i<8;i++) assertEquals("库存不足",reservations.reserve(campaign,winner).getErrorMsg());
            assertThrows(RateLimitException.class,()->reservations.reserve(campaign,winner));
        } finally {
            cleanup(campaign);
        }
    }

    private void cleanup(long campaign) {
        db.update("DELETE FROM coupon_claim WHERE campaign_id=?",campaign);
        db.update("DELETE FROM outbox WHERE campaign_id=?",campaign);
        db.update("DELETE FROM reservation WHERE campaign_id=?",campaign);
        db.update("DELETE FROM campaign_stock WHERE campaign_id=?",campaign);
        redis.delete(java.util.List.of("gameseckill:paid:stock:"+campaign,"gameseckill:paid:reservations:"+campaign,"gameseckill:paid:window:"+campaign));
    }
}
