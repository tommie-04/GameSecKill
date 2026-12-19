package com.gameseckill.ai.tools;

import com.gameseckill.ai.service.SupportConversation;
import com.gameseckill.common.dto.Result;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class CouponSupportTools {
    private final CampaignClient campaigns;
    private final OrderClient orders;
    private final CouponClient coupons;

    @Tool("查询活动时间、适用皮肤与规则")
    public Result listCampaigns(@ToolMemoryId SupportConversation session) {
        return campaigns.list(session.token());
    }

    @Tool("按活动ID查询具体满减条件、购买数量要求、适用皮肤、活动时间")
    public Result getCampaign(long campaignId, @ToolMemoryId SupportConversation session) {
        return campaigns.campaign(campaignId, session.token());
    }

    @Tool("查询商城全部皮肤、价格、稀有度")
    public Result listSkins(@ToolMemoryId SupportConversation session) {
        return campaigns.skins(session.token());
    }

    @Tool("按皮肤ID查询价格及适用优惠活动")
    public Result getSkin(long skinId, @ToolMemoryId SupportConversation session) {
        return campaigns.skin(skinId, session.token());
    }

    @Tool("查询本人订单和支付状态")
    public Result listOrders(@ToolMemoryId SupportConversation session) {
        return orders.orders(session.token());
    }

    @Tool("按字符串订单编号查询本人券订单，确认待支付、已支付或已关闭")
    public Result getOrder(String orderId, @ToolMemoryId SupportConversation session) {
        return orders.order(orderId, session.token());
    }

    @Tool("按字符串预占编号查询本人优惠券的发放与核销状态")
    public Result getClaim(String reservationId, @ToolMemoryId SupportConversation session) {
        return coupons.claim(reservationId, session.token());
    }

    @Tool("查询本人皮肤购物结算记录及优惠金额")
    public Result listSkinPurchases(@ToolMemoryId SupportConversation session) {
        return coupons.purchases(session.token());
    }

    @Tool("查询本人已到账优惠券和核销记录")
    public Result listCoupons(@ToolMemoryId SupportConversation session) {
        return coupons.coupons(session.token());
    }
}
