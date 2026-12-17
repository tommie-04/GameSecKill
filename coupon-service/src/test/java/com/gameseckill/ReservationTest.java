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
