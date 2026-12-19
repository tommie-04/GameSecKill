package com.gameseckill.campaign.service.cache;

import com.gameseckill.campaign.service.CampaignEditor;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name="EVENTS_ENABLED", havingValue="true", matchIfMissing=true)
public class CatalogInvalidation {
    private final JdbcTemplate db;
    private final KafkaTemplate<String,String> kafka;
    private final CampaignEditor editor;

    @Scheduled(fixedDelay = 1000)
    public void publish() throws Exception {
        for (var row : db.queryForList("SELECT id,campaign_id FROM catalog_invalidation ORDER BY id LIMIT 100")) {
            String campaign = row.get("campaign_id").toString();
            kafka.send("catalog.invalidate", campaign, campaign).get();
            db.update("DELETE FROM catalog_invalidation WHERE id=?", row.get("id"));
        }
    }

    @KafkaListener(topics = "catalog.invalidate")
    public void invalidate(String campaign) {
        editor.invalidate(Long.parseLong(campaign));
    }

    @Bean
    DefaultErrorHandler catalogRetries() {
        var backoff = new ExponentialBackOffWithMaxRetries(3);
        backoff.setInitialInterval(1000);
        backoff.setMultiplier(2);
        var recoverer = new DeadLetterPublishingRecoverer(kafka);
        recoverer.setFailIfSendResultIsError(true);
        return new DefaultErrorHandler(recoverer, backoff);
    }
}
