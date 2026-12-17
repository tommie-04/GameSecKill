package com.gameseckill.campaign.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.gameseckill.campaign.entity.FlashSaleStock;
import com.gameseckill.campaign.entity.SkinCampaign;
import com.gameseckill.campaign.mapper.SkinCampaignMapper;
import com.gameseckill.campaign.service.IFlashSaleStockService;
import com.gameseckill.campaign.service.ISkinCampaignService;
import com.gameseckill.campaign.service.cache.SkinCampaignCatalogCache;
import com.gameseckill.common.dto.Result;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;

/** @author 虎哥 */
@Service
public class SkinCampaignServiceImpl extends ServiceImpl<SkinCampaignMapper, SkinCampaign>
        implements ISkinCampaignService {

    @Resource
    private IFlashSaleStockService stockService;
    @Resource
    private SkinCampaignCatalogCache catalogCache;

    @Override
    public Result listCampaigns(Long gameId) {
        return Result.ok(catalogCache.listCampaigns(gameId == null ? 0 : gameId));
    }

    @Override
    @Transactional
    public void createCampaign(SkinCampaign campaign) {
        save(campaign);
        stockService.save(new FlashSaleStock()
                .setCampaignId(campaign.getId())
                .setStock(campaign.getStock())
                .setBeginTime(campaign.getBeginTime())
                .setEndTime(campaign.getEndTime()));
    }
}
