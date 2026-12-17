package com.gameseckill.campaign.controller;

import com.gameseckill.campaign.service.ISkinCampaignService;
import com.gameseckill.common.dto.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** @author 虎哥 */
@RestController
@RequestMapping("/skin-campaigns")
public class SkinCampaignController {
    private final ISkinCampaignService campaigns;

    public SkinCampaignController(ISkinCampaignService campaigns) {
        this.campaigns = campaigns;
    }

    @GetMapping
    public Result listCampaigns(@RequestParam(required = false) Long gameId) {
        return campaigns.listCampaigns(gameId);
    }
}
