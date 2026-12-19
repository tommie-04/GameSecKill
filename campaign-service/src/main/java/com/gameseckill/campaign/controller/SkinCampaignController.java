package com.gameseckill.campaign.controller;

import com.gameseckill.campaign.entity.Skin;
import com.gameseckill.campaign.entity.SkinCampaign;
import com.gameseckill.campaign.mapper.SkinCampaignMapper;
import com.gameseckill.campaign.service.cache.SkinCampaignCatalogCache;
import com.gameseckill.common.dto.CartQuote;
import com.gameseckill.common.dto.Result;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.HashSet;
import java.util.Comparator;

@RestController
public class SkinCampaignController {
    private final SkinCampaignCatalogCache campaigns;
    private final SkinCampaignMapper mapper;

    public SkinCampaignController(SkinCampaignCatalogCache campaigns, SkinCampaignMapper mapper) {
        this.campaigns = campaigns;
        this.mapper = mapper;
    }

    @GetMapping("/skin-campaigns")
    public Result listCampaigns() {
        return Result.ok(campaigns.listCampaigns());
    }

    @GetMapping("/skins")
    public Result listSkins() {
        return Result.ok(campaigns.listCampaigns().stream().flatMap(c -> c.getSkins().stream())
                .distinct().sorted(Comparator.comparing(Skin::getId)).toList());
    }

    public record SkinDetail(long skinId, String skinName, long price, String rarity, List<SkinCampaign> campaigns) {}

    @GetMapping("/skins/{skinId}")
    public Result skin(@PathVariable long skinId) {
        if (skinId <= 0) return Result.fail("皮肤不存在");
        var rows = campaigns.listBySkin(skinId);
        if (rows.isEmpty()) return Result.fail("皮肤不存在");
        var skin = rows.get(0).getSkins().stream().filter(s -> s.getId() == skinId).findFirst().orElseThrow();
        return Result.ok(new SkinDetail(skinId, skin.getName(), skin.getPrice(), skin.getRarity(), rows));
    }

    @GetMapping("/skin-campaigns/{campaignId}")
    public Result campaign(@PathVariable long campaignId) {
        if (campaignId <= 0) return Result.fail("活动不存在");
        var rows = campaigns.findCampaign(campaignId);
        return rows.isEmpty() ? Result.fail("活动不存在") : Result.ok(rows.get(0));
    }

    @PostMapping("/catalog/quote")
    public Result quote(@RequestBody CartQuote.Request request) {
        if (request.skinIds() == null || request.skinIds().isEmpty() || request.skinIds().size() > 20)
            return Result.fail("请选择购物车皮肤");
        var selected = new HashSet<>(request.skinIds());
        if (selected.size() != request.skinIds().size()) return Result.fail("同款皮肤每次结算只能选一份");
        var lines = mapper.listSkins().stream().filter(s -> selected.contains(s.getId()))
                .map(s -> new CartQuote.Line(s.getId(), s.getName(), s.getPrice())).toList();
        if (lines.size() != selected.size()) return Result.fail("皮肤不存在");
        long subtotal = lines.stream().mapToLong(CartQuote.Line::price).sum();
        long discount = 0;
        if (request.campaignId() != null) {
            var rows = mapper.listCampaigns(null, request.campaignId());
            if (rows.isEmpty()) return Result.fail("活动不存在");
            var offer = rows.get(0);
            var eligible = offer.getSkins().stream().map(Skin::getId).filter(selected::contains).toList();
            long eligibleSpend = lines.stream().filter(item -> eligible.contains(item.skinId())).mapToLong(CartQuote.Line::price).sum();
            if (eligible.size() < offer.getMinQuantity() || eligibleSpend < offer.getMinSpend())
                return Result.fail("购物车未满足所选优惠券条件");
            discount = Math.min(eligibleSpend, offer.getDiscountValue());
        }
        return Result.ok(new CartQuote(lines, subtotal, discount, subtotal - discount));
    }
}
