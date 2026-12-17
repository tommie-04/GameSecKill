package com.gameseckill.ai.tools;

import com.gameseckill.common.dto.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;

@FeignClient(name = "campaign-service", url = "${CAMPAIGN_URL:}")
public interface CampaignClient {
    @GetMapping("/skin-campaigns")
    Result list(@RequestHeader("Authorization") String token);
}
