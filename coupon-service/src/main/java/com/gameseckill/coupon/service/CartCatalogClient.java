package com.gameseckill.coupon.service;

import com.gameseckill.common.dto.CartQuote;
import com.gameseckill.common.dto.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

@FeignClient(name = "campaign-service", url = "${CART_CAMPAIGN_URL:}")
public interface CartCatalogClient {
    @PostMapping("/catalog/quote")
    Result quote(@RequestHeader("Authorization") String token, @RequestBody CartQuote.Request request);
}
