package com.gameseckill.ai.tools;

import com.gameseckill.common.dto.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;

@FeignClient(name = "order-service", url = "${ORDER_URL:}")
public interface OrderClient {
    @GetMapping("/orders")
    Result orders(@RequestHeader("Authorization") String token);
}
