package com.gameseckill.campaign.controller;

import com.gameseckill.campaign.service.cache.SkinCampaignCatalogCache;
import com.gameseckill.common.dto.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** @author 虎哥 */
@RestController
@RequestMapping("/skin-campaigns")
public class SkinCampaignController {
    private final SkinCampaignCatalogCache campaigns;

    public SkinCampaignController(SkinCampaignCatalogCache campaigns) {
        this.campaigns = campaigns;
    }

    @GetMapping
    public Result listCampaigns(@RequestParam(required = false) Long gameId) {
        return Result.ok(campaigns.listCampaigns(gameId == null ? 0 : gameId));
    }
}
