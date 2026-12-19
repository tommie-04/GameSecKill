package com.gameseckill.order;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameseckill.common.dto.Result;
import com.gameseckill.events.TradeEvent;
import com.gameseckill.user.auth.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/orders")
public class Orders {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final Settlement settlement;

    @PostMapping("/{id}/pay")
    public Result pay(@PathVariable long id) {
        return settlement.pay(id, UserHolder.getUser().getId()) ? Result.ok() : Result.fail("订单已过期或不存在");
    }

    @Transactional
    @KafkaListener(topics = "coupon.reserved")
    public void create(String payload) throws JsonProcessingException {
        TradeEvent event = json.readValue(payload, TradeEvent.class);
        db.update("""
                INSERT INTO purchase_order(id,user_id,campaign_id,expires_at)
                VALUES(?,?,?,NOW(3)+INTERVAL 15 MINUTE) ON DUPLICATE KEY UPDATE id=id
                """, event.id(), event.user(), event.campaign());
    }

    @GetMapping("/{id}")
    public Result detail(@PathVariable long id) {
        var rows = db.queryForList("""
                SELECT CAST(id AS CHAR) AS id,campaign_id,amount,state,expires_at FROM purchase_order
                WHERE id=? AND user_id=?
                """, id, UserHolder.getUser().getId());
        return rows.isEmpty() ? Result.fail("订单不存在") : Result.ok(rows.get(0));
    }

    @GetMapping
    public Result list() {
        return Result.ok(db.queryForList("""
                SELECT CAST(id AS CHAR) AS id,campaign_id,amount,state,expires_at FROM purchase_order
                WHERE user_id=? ORDER BY created_at DESC LIMIT 100
                """, UserHolder.getUser().getId()));
    }
}
