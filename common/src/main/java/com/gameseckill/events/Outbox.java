package com.gameseckill.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.util.backoff.FixedBackOff;

@RequiredArgsConstructor
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="EVENTS_ENABLED", havingValue="true", matchIfMissing=true)
public class Outbox {
    private final JdbcTemplate db;
    private final KafkaTemplate<String,String> kafka;
    private final ObjectMapper json;

    @Bean
    DefaultErrorHandler tradeRetries() {
        var recoverer = new DeadLetterPublishingRecoverer(kafka);
        recoverer.setFailIfSendResultIsError(true);
        return new DefaultErrorHandler(recoverer, new FixedBackOff(1000, 3));
    }

    @Scheduled(fixedDelay = 200)
    public void publish() throws Exception {
        var pending = db.queryForList("SELECT * FROM outbox WHERE sent_at IS NULL ORDER BY id LIMIT 100");
        for (var row : pending) {
            var event = new TradeEvent((long) row.get("reservation_id"),
                    (long) row.get("user_id"), (long) row.get("campaign_id"));
            kafka.send((String) row.get("topic"), Long.toString(event.id()), json.writeValueAsString(event)).get();
            db.update("UPDATE outbox SET sent_at=NOW() WHERE id=?", row.get("id"));
        }
    }
}
