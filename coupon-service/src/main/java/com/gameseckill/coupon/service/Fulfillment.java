package com.gameseckill.coupon.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameseckill.events.TradeEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class Fulfillment {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final Reservations reservations;

    @KafkaListener(topics = "order.paid")
    public void issue(String payload) throws JsonProcessingException {
        var event = json.readValue(payload, TradeEvent.class);
        tx.executeWithoutResult(status -> {
            if (transition(event, "ISSUED")) {
                db.update("INSERT INTO coupon_claim(id,user_id,campaign_id) VALUES(?,?,?)",
                        event.id(), event.user(), event.campaign());
            }
        });
        reservations.complete(event.campaign(), event.id());
    }

    @KafkaListener(topics = "order.closed")
    public void close(String payload) throws JsonProcessingException {
        var event = json.readValue(payload, TradeEvent.class);
        tx.executeWithoutResult(status -> {
            if (transition(event, "CLOSED")) {
                db.update("UPDATE campaign_stock SET stock=stock+1 WHERE campaign_id=?", event.campaign());
            }
        });
        reservations.release(event.campaign(), event.user(), event.id());
    }

    private boolean transition(TradeEvent event, String next) {
        int changed = db.update("""
                UPDATE reservation SET state=? WHERE id=? AND user_id=? AND campaign_id=? AND state='RESERVED'
                """, next, event.id(), event.user(), event.campaign());
        if (changed == 1) return true;
        if (db.queryForObject("SELECT COUNT(*) FROM reservation WHERE id=? AND user_id=? AND campaign_id=? AND state=?",
                Long.class, event.id(), event.user(), event.campaign(), next) == 0) {
            throw new IllegalStateException("Unexpected reservation state for " + event.id());
        }
        return false;
    }
}
