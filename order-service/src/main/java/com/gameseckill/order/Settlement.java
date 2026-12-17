package com.gameseckill.order;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class Settlement {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;

    public boolean pay(long id, long user) {
        return tx.execute(status -> {
            int paid = db.update("""
                    UPDATE purchase_order SET state='PAID', paid_at=NOW(3)
                    WHERE id=? AND user_id=? AND state='PENDING' AND expires_at>NOW(3)
                    """, id, user);
            if (paid == 1) {
                enqueue(id, "order.paid");
                return true;
            }
            return db.queryForObject("SELECT COUNT(*) FROM purchase_order WHERE id=? AND user_id=? AND state='PAID'",
                    Long.class, id, user) == 1;
        });
    }

    @Scheduled(fixedDelay = 3000)
    public void expire() {
        var ids = db.queryForList("""
                SELECT id FROM purchase_order WHERE state='PENDING' AND expires_at<=NOW(3)
                ORDER BY expires_at LIMIT 200
                """, Long.class);
        for (long id : ids) {
            tx.executeWithoutResult(status -> {
                if (db.update("""
                        UPDATE purchase_order SET state='CLOSED'
                        WHERE id=? AND state='PENDING' AND expires_at<=NOW(3)
                        """, id) == 1) {
                    enqueue(id, "order.closed");
                }
            });
        }
    }

    private void enqueue(long id, String topic) {
        db.update("""
                INSERT INTO outbox(topic,reservation_id,user_id,campaign_id)
                SELECT ?,id,user_id,campaign_id FROM purchase_order WHERE id=?
                """, topic, id);
    }
}
