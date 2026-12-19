package com.gameseckill.campaign.service;

import com.gameseckill.campaign.service.cache.SkinCampaignCatalogCache;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
public class CampaignEditor {
    private final JdbcTemplate db;
    private final SkinCampaignCatalogCache catalog;
    private final TransactionTemplate tx;

    public void changeRules(long campaignId, String rules) {
        Long eventId = tx.execute(status -> {
            if (db.update("UPDATE skin_campaign SET rules=? WHERE id=?", rules, campaignId) != 1) return null;
            var key = new org.springframework.jdbc.support.GeneratedKeyHolder();
            db.update(connection -> {
                var statement = connection.prepareStatement("INSERT INTO catalog_invalidation(campaign_id) VALUES(?)",
                        java.sql.Statement.RETURN_GENERATED_KEYS);
                statement.setLong(1, campaignId);
                return statement;
            }, key);
            return key.getKey().longValue();
        });
        if (eventId == null) return;
        try {
            invalidate(campaignId);
        } catch (DataAccessException unavailable) {
            // The committed invalidation record is published to Kafka by CatalogInvalidation.
            return;
        }
        db.update("DELETE FROM catalog_invalidation WHERE id=?", eventId);
    }

    public void invalidate(long campaignId) {
        var skins = db.queryForList("SELECT skin_id FROM campaign_skin WHERE campaign_id=?", Long.class, campaignId);
        catalog.invalidate(campaignId, skins);
    }
}
