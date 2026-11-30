package com.gameseckill.infrastructure.mq;

import com.gameseckill.seckill.entity.CouponClaim;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.concurrent.ExecutionException;

@Slf4j
@Component
public class ClaimEventPublisher {

    @Resource
    private KafkaTemplate<String, Object> kafkaTemplate;

    @Value("${gameseckill.kafka.claim-topic}")
    private String claimTopic;

    public boolean publishAndAwaitAck(CouponClaim claim) {
        try {
            kafkaTemplate.send(claimTopic, claim.getId().toString(), claim).get();
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Interrupted while waiting for claim admission, claimId={}", claim.getId(), e);
        } catch (ExecutionException | RuntimeException e) {
            log.error("Kafka publication could not be confirmed, claimId={}", claim.getId(), e);
        }
        return false;
    }
}
