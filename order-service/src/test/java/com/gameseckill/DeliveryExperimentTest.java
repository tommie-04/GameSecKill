package com.gameseckill;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameseckill.events.TradeEvent;
import com.gameseckill.order.Orders;
import java.time.Duration;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest
@EnabledIfEnvironmentVariable(named="GSK_BENCH", matches="true")
class DeliveryExperimentTest {
    @Autowired JdbcTemplate db;
    @Autowired Orders orders;
    @Autowired KafkaTemplate<String,String> kafka;
    @Autowired ObjectMapper json;

    @Test
    void compareSubmissionAfterQualification() throws Exception {
        for (String mode : new String[]{"sync", "direct", "outbox"}) {
            long first = UUID.randomUUID().getMostSignificantBits() & 0x3fffffffffffffffL;
            long[] times = new long[100];
            for (int i = -10; i < times.length; i++) {
                long id = first + i;
                String payload = json.writeValueAsString(new TradeEvent(id, id, 103));
                long start = System.nanoTime();
                switch (mode) {
                    case "sync" -> orders.create(payload);
                    case "direct" -> kafka.send("coupon.reserved", Long.toString(id), payload).get();
                    case "outbox" -> db.update("""
                            INSERT INTO outbox(topic,reservation_id,user_id,campaign_id)
                            VALUES('coupon.reserved',?,?,103)
                            """, id, id);
                }
                if (i >= 0) times[i] = System.nanoTime() - start;
            }
            await().atMost(Duration.ofSeconds(45)).untilAsserted(() ->
                    assertThat(db.queryForObject("SELECT COUNT(*) FROM purchase_order WHERE id BETWEEN ? AND ?",
                            Long.class, first-10, first+99)).isEqualTo(110));
            Arrays.sort(times);
            System.out.printf("RESULT %s avg=%.3f ms p99=%.3f ms%n", mode,
                    Arrays.stream(times).average().orElseThrow()/1e6, times[98]/1e6);
            db.update("DELETE FROM outbox WHERE reservation_id BETWEEN ? AND ?", first-10, first+99);
            db.update("DELETE FROM purchase_order WHERE id BETWEEN ? AND ?", first-10, first+99);
        }
    }
}
