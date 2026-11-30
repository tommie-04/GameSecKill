package com.gameseckill.seckill.service.impl;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.gameseckill.campaign.service.IFlashSaleStockService;
import com.gameseckill.common.dto.Result;
import com.gameseckill.infrastructure.limiter.ClaimRateLimiter;
import com.gameseckill.infrastructure.mq.ClaimEventPublisher;
import com.gameseckill.infrastructure.redis.FlashSaleReservations;
import com.gameseckill.infrastructure.redis.RedisIdWorker;
import com.gameseckill.seckill.entity.CouponClaim;
import com.gameseckill.seckill.mapper.CouponClaimMapper;
import com.gameseckill.seckill.service.ICouponClaimService;
import com.gameseckill.user.auth.UserHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.Map;

/** @author 虎哥 */
@Service
public class CouponClaimServiceImpl extends ServiceImpl<CouponClaimMapper, CouponClaim>
        implements ICouponClaimService {

    @Resource
    private IFlashSaleStockService stockService;
    @Resource
    private RedisIdWorker ids;
    @Resource
    private ClaimRateLimiter limiter;
    @Resource
    private FlashSaleReservations reservations;
    @Resource
    private ClaimEventPublisher publisher;

    @Override
    public Result claimCoupon(Long campaignId) {
        Long userId = UserHolder.getUser().getId();
        limiter.check(campaignId, userId);
        long claimId = ids.nextId("claim");
        int result = reservations.reserve(campaignId, userId).intValue();
        switch (result) {
            case 1: return Result.fail("活动优惠券已领完");
            case 2: return Result.fail("你已领取过该活动的优惠券");
            case 3: return Result.fail("活动未开放或已结束");
            case 0: break;
            default: throw new IllegalStateException("Unexpected eligibility response: " + result);
        }

        CouponClaim claim = new CouponClaim().setId(claimId).setUserId(userId).setCampaignId(campaignId);
        if (publisher.publishAndAwaitAck(claim)) {
            return Result.ok(Long.toString(claimId));
        }
        // Keep the reservation available for reconciliation after an uncertain acknowledgment.
        return Result.fail("领券提交状态待确认，领取编号：" + claimId);
    }

    @Override
    public Result queryClaimStatus(Long claimId) {
        return queryClaimStatus(claimId, UserHolder.getUser().getId());
    }

    @Override
    public Result queryClaimStatus(Long claimId, Long userId) {
        boolean issued = lambdaQuery().eq(CouponClaim::getId, claimId)
                .eq(CouponClaim::getUserId, userId).count() > 0;
        return Result.ok(Map.of("status", issued ? "ISSUED" : "PENDING_OR_UNKNOWN"));
    }

    @Override
    @Transactional
    public void issueCoupon(CouponClaim claim) {
        if (claim.getId() == null || claim.getUserId() == null || claim.getCampaignId() == null) {
            throw new IllegalArgumentException("Claim event is missing an identifier");
        }

        if (lambdaQuery().eq(CouponClaim::getUserId, claim.getUserId())
                .eq(CouponClaim::getCampaignId, claim.getCampaignId()).count() > 0) {
            return;
        }
        if (!save(claim)) {
            throw new IllegalStateException("Could not issue coupon for claim " + claim.getId());
        }
        boolean deducted = stockService.update()
                .setSql("stock = stock - 1")
                .eq("campaign_id", claim.getCampaignId())
                .gt("stock", 0)
                .update();
        if (!deducted) {
            throw new IllegalStateException("MySQL stock unavailable for campaign " + claim.getCampaignId());
        }
    }
}
