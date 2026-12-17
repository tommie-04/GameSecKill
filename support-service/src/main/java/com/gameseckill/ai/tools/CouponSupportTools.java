package com.gameseckill.ai.tools;

import com.gameseckill.ai.service.SupportConversation;
import com.gameseckill.common.dto.Result;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Profile("consultant-local")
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

    @Tool("查询本人订单和支付状态")
    public Result listOrders(@ToolMemoryId SupportConversation session) {
        return orders.orders(session.token());
    }

    @Tool("查询本人已到账优惠券和核销记录")
    public Result listCoupons(@ToolMemoryId SupportConversation session) {
        return coupons.coupons(session.token());
    }
}
