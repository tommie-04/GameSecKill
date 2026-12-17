package com.gameseckill.ai.tools;

import com.gameseckill.common.dto.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;

@FeignClient(name = "coupon-service", url = "${COUPON_URL:}")
public interface CouponClient {
    @GetMapping("/coupons")
    Result coupons(@RequestHeader("Authorization") String token);
}
