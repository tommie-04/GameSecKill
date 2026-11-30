package com.gameseckill.campaign.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.gameseckill.campaign.entity.SkinCampaign;
import com.gameseckill.common.dto.Result;

/** @author 虎哥 */
public interface ISkinCampaignService extends IService<SkinCampaign> {
    Result listCampaigns(Long gameId);

    void createCampaign(SkinCampaign campaign);
}
