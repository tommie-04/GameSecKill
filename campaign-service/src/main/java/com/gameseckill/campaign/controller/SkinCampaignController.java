package com.gameseckill.campaign.controller;

import com.gameseckill.campaign.entity.SkinCampaign;
import com.gameseckill.campaign.service.cache.SkinCampaignCatalogCache;
import com.gameseckill.common.dto.Result;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
public class SkinCampaignController {
    private final SkinCampaignCatalogCache campaigns;

    public SkinCampaignController(SkinCampaignCatalogCache campaigns) {
        this.campaigns = campaigns;
    }

    @GetMapping("/skin-campaigns")
    public Result listCampaigns() {
        return Result.ok(campaigns.listCampaigns());
    }

    public record SkinDetail(long skinId, String skinName, List<SkinCampaign> campaigns) {}

    @GetMapping("/skins/{skinId}")
    public Result skin(@PathVariable long skinId) {
        if (skinId <= 0) return Result.fail("皮肤不存在");
        var rows = campaigns.listBySkin(skinId);
        if (rows.isEmpty()) return Result.fail("皮肤不存在");
        return Result.ok(new SkinDetail(skinId, rows.get(0).getSkinName(), rows));
    }

    @GetMapping("/skin-campaigns/{campaignId}")
    public Result campaign(@PathVariable long campaignId) {
        if (campaignId <= 0) return Result.fail("活动不存在");
        var rows = campaigns.findCampaign(campaignId);
        return rows.isEmpty() ? Result.fail("活动不存在") : Result.ok(rows.get(0));
    }
}
