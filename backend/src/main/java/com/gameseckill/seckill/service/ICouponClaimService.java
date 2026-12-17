package com.gameseckill.seckill.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.gameseckill.common.dto.Result;
import com.gameseckill.seckill.entity.CouponClaim;

/** @author 虎哥 */
public interface ICouponClaimService extends IService<CouponClaim> {
    Result claimCoupon(Long campaignId);

    Result queryClaimStatus(Long claimId);

    Result queryClaimStatus(Long claimId, Long userId);

    void issueCoupon(CouponClaim claim);
}
