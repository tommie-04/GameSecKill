package com.gameseckill.coupon.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameseckill.common.dto.CartQuote;
import com.gameseckill.common.dto.Result;
import com.gameseckill.coupon.service.CartCatalogClient;
import com.gameseckill.user.auth.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/cart")
@RequiredArgsConstructor
public class CartController {
    private final JdbcTemplate db;
    private final CartCatalogClient catalog;
    private final ObjectMapper json;
    private final TransactionTemplate tx;

    public record Request(List<Long> skinIds, String couponId, UUID checkoutId) {}

    @PostMapping("/quote")
    public Result quote(@RequestHeader("Authorization") String token, @RequestBody Request request) {
        long user = UserHolder.getUser().getId();
        Long campaign = null;
        if (request.couponId() != null && !request.couponId().isBlank()) {
            var ids = db.queryForList("SELECT campaign_id FROM coupon_claim WHERE id=? AND user_id=? AND used_at IS NULL",
                    Long.class, request.couponId(), user);
            if (ids.isEmpty()) return Result.fail("优惠券不存在或不可用");
            campaign = ids.get(0);
        }
        return catalog.quote(token, new CartQuote.Request(request.skinIds(), campaign));
    }

    @PostMapping("/checkout")
    public Result checkout(@RequestHeader("Authorization") String token, @RequestBody Request request) {
        if (request.checkoutId() == null) return Result.fail("缺少结算编号");
        long user = UserHolder.getUser().getId();
        String id = request.checkoutId().toString();
        var existing = db.queryForList("SELECT * FROM skin_purchase WHERE id=? AND user_id=?", id, user);
        if (!existing.isEmpty()) return Result.ok(existing.get(0));
        Result priced = quote(token, request);
        if (!priced.getSuccess()) return priced;
        CartQuote price = json.convertValue(priced.getData(), CartQuote.class);
        String coupon = request.couponId();
        try {
            return tx.execute(status -> {
                db.update("""
                        INSERT INTO skin_purchase(id,user_id,coupon_id,skin_ids,subtotal,discount,payable)
                        VALUES(?,?,?,?,?,?,?)
                        """, id, user, coupon == null || coupon.isBlank() ? null : coupon,
                        price.lines().stream().map(line -> Long.toString(line.skinId())).collect(Collectors.joining(",")),
                        price.subtotal(), price.discount(), price.payable());
                if (coupon != null && !coupon.isBlank() && db.update(
                        "UPDATE coupon_claim SET used_at=NOW() WHERE id=? AND user_id=? AND used_at IS NULL", coupon, user) != 1) {
                    status.setRollbackOnly();
                    return Result.fail("该优惠券已使用");
                }
                return Result.ok(db.queryForMap("SELECT * FROM skin_purchase WHERE id=? AND user_id=?", id, user));
            });
        } catch (org.springframework.dao.DuplicateKeyException duplicate) {
            var previous = db.queryForList("SELECT * FROM skin_purchase WHERE id=? AND user_id=?", id, user);
            return previous.isEmpty() ? Result.fail("结算编号已存在") : Result.ok(previous.get(0));
        }
    }

    @GetMapping("/purchases")
    public Result purchases() {
        return Result.ok(db.queryForList("SELECT * FROM skin_purchase WHERE user_id=? ORDER BY created_at DESC",
                UserHolder.getUser().getId()));
    }
}
