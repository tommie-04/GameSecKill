package com.gameseckill.ai.tools;

import com.gameseckill.common.dto.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "coupon-service", url = "${COUPON_URL:}")
public interface CouponClient {
    @GetMapping("/coupons")
    Result coupons(@RequestHeader("Authorization") String token);

    @GetMapping("/coupon-claims/{id}")
    Result claim(@PathVariable("id") String id, @RequestHeader("Authorization") String token);

    @GetMapping("/cart/purchases")
    Result purchases(@RequestHeader("Authorization") String token);
}
