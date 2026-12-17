package com.gameseckill.seckill.controller;

import com.gameseckill.common.dto.Result;
import com.gameseckill.seckill.service.ICouponClaimService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** @author 虎哥 */
@RestController
public class CouponClaimController {
    private final ICouponClaimService claims;

    public CouponClaimController(ICouponClaimService claims) {
        this.claims = claims;
    }

    @GetMapping("/coupon-claims/{claimId}")
    public Result queryClaimStatus(@PathVariable Long claimId) {
        return claims.queryClaimStatus(claimId);
    }

    @PostMapping("/skin-campaigns/{campaignId}/claims")
    public Result claimCoupon(@PathVariable Long campaignId) {
        return claims.claimCoupon(campaignId);
    }
}
