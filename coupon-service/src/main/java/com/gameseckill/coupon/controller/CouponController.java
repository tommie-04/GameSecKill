package com.gameseckill.coupon.controller;

import com.gameseckill.common.dto.Result;
import com.gameseckill.coupon.service.Reservations;
import com.gameseckill.user.auth.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class CouponController {
    private final Reservations reservations;

    private final org.springframework.jdbc.core.JdbcTemplate db;

    @GetMapping("/coupon-claims/{id}")
    public Result status(@PathVariable long id) {
        var states = db.queryForList("""
                SELECT IF(c.used_at IS NOT NULL,'USED',COALESCE(r.state,'ISSUED')) AS status
                FROM coupon_claim c LEFT JOIN reservation r ON r.id=c.id WHERE c.id=? AND c.user_id=?
                UNION ALL SELECT state FROM reservation WHERE id=? AND user_id=? AND state<>'ISSUED'
                """, String.class, id, UserHolder.getUser().getId(), id, UserHolder.getUser().getId());
        return states.isEmpty() ? Result.fail("记录不存在") : Result.ok(java.util.Map.of("status", states.get(0)));
    }

    @GetMapping("/coupons")
    public Result coupons() {
        return Result.ok(db.queryForList("""
                SELECT CAST(id AS CHAR) AS id,campaign_id,issued_at,used_at FROM coupon_claim
                WHERE user_id=? ORDER BY issued_at DESC
                """, UserHolder.getUser().getId()));
    }

    @PostMapping("/coupons/{id}/redeem")
    public Result redeem(@PathVariable long id) {
        int used = db.update("UPDATE coupon_claim SET used_at=NOW() WHERE id=? AND user_id=? AND used_at IS NULL",
                id, UserHolder.getUser().getId());
        return used == 1 ? Result.ok() : Result.fail("优惠券不可用");
    }

    @PostMapping("/skin-campaigns/{id}/claims")
    public Result claim(@PathVariable long id) {
        return reservations.reserve(id, UserHolder.getUser().getId());
    }
}
