package com.gameseckill.infrastructure.mq;

import com.gameseckill.seckill.entity.CouponClaim;
import com.gameseckill.seckill.service.ICouponClaimService;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/** Lets the container commit the offset after the database transaction has returned successfully. */
@Component
public class ClaimEventConsumer {

    private final ICouponClaimService claimService;

    public ClaimEventConsumer(ICouponClaimService claimService) {
        this.claimService = claimService;
    }

    @KafkaListener(topics = "${gameseckill.kafka.claim-topic}")
    public void processClaim(CouponClaim claim) {
        claimService.issueCoupon(claim);
    }
}
