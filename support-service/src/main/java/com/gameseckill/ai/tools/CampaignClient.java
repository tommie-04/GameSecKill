package com.gameseckill.ai.tools;

import com.gameseckill.common.dto.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "campaign-service", url = "${CAMPAIGN_URL:}")
public interface CampaignClient {
    @GetMapping("/skin-campaigns")
    Result list(@RequestHeader("Authorization") String token);

    @GetMapping("/skin-campaigns/{id}")
    Result campaign(@PathVariable("id") long id, @RequestHeader("Authorization") String token);

    @GetMapping("/skins/{id}")
    Result skin(@PathVariable("id") long id, @RequestHeader("Authorization") String token);

    @GetMapping("/skins")
    Result skins(@RequestHeader("Authorization") String token);
}
