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

    @Autowired com.gameseckill.order.Settlement settlement;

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
        assertThat(settlement.pay(id, 43)).isFalse();
        assertThat(settlement.pay(id, 42)).isTrue();
        assertThat(settlement.pay(id, 42)).isTrue();
        db.update("UPDATE purchase_order SET expires_at=NOW()-INTERVAL 1 SECOND WHERE id=?", id+1);
        java.util.concurrent.CompletableFuture<Void> closing = java.util.concurrent.CompletableFuture.runAsync(settlement::expire);
        assertThat(settlement.pay(id+1, 42)).isFalse();
        closing.join();
        assertThat(db.queryForList("SELECT topic FROM outbox WHERE reservation_id IN (?,?) ORDER BY reservation_id", String.class, id, id+1))
                .containsExactly("order.paid", "order.closed");
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                assertThat(db.queryForObject("SELECT COUNT(*) FROM outbox WHERE reservation_id IN (?,?) AND sent_at IS NOT NULL",
                        Long.class, id, id+1)).isEqualTo(2));
        db.update("DELETE FROM outbox WHERE reservation_id IN (?,?)", id, id+1);
        db.update("DELETE FROM purchase_order WHERE id IN (?,?)", id, id+1);
    }
}
