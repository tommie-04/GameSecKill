package com.gameseckill.ai.tools;

import com.gameseckill.ai.service.SupportConversation;
import com.gameseckill.campaign.service.ISkinCampaignService;
import com.gameseckill.common.dto.Result;
import com.gameseckill.seckill.service.ICouponClaimService;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Profile("consultant-local")
@Component
public class CouponSupportTools {

    private final ISkinCampaignService campaigns;
    private final ICouponClaimService claims;

    public CouponSupportTools(ISkinCampaignService campaigns, ICouponClaimService claims) {
        this.campaigns = campaigns;
        this.claims = claims;
    }

    @Tool("查询 GameSecKill 游戏皮肤优惠券活动、适用皮肤、活动时间和领取规则")
    public Object listCampaigns() {
        return campaigns.listCampaigns(null).getData();
    }

    @Tool("根据领券请求编号查询当前登录用户自己的领取结果")
    public Result queryOwnClaim(
            @P("用户提供的领券请求编号，使用字符串保留完整数字") String claimId,
            @ToolMemoryId SupportConversation conversation) {
        try {
            return claims.queryClaimStatus(Long.valueOf(claimId), conversation.userId());
        } catch (NumberFormatException exception) {
            return Result.fail("领券请求编号格式错误");
        }
    }
}
