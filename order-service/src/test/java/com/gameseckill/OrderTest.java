package com.gameseckill;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest
class OrderTest {
    @Autowired JdbcTemplate db;
    @Autowired KafkaTemplate<String,String> kafka;

    @Test
    void replayCreatesOneOrder() throws Exception {
        long id = System.currentTimeMillis();
        String payload = "{\"id\":" + id + ",\"user\":42,\"campaign\":101}";
        for (int i = 0; i < 2; i++) {
            kafka.send("coupon.reserved", Long.toString(id), payload).get();
        }
        kafka.send("coupon.reserved", Long.toString(id), payload.replace(Long.toString(id), Long.toString(id+1))).get();
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(db.queryForObject("SELECT COUNT(*) FROM purchase_order WHERE id IN (?,?)", Long.class, id, id+1)).isEqualTo(2));
        db.update("DELETE FROM purchase_order WHERE id IN (?,?)", id, id+1);
    }
}
