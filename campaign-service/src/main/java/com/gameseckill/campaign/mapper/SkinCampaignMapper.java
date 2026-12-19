package com.gameseckill.campaign.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.gameseckill.campaign.entity.SkinCampaign;
import com.gameseckill.campaign.entity.Skin;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** @author 虎哥 */
public interface SkinCampaignMapper extends BaseMapper<SkinCampaign> {
    List<Skin> listSkins();
    List<SkinCampaign> listCampaigns(@Param("skinId") Long skinId, @Param("campaignId") Long campaignId);
}
