package com.gameseckill.campaign.service;

import com.gameseckill.campaign.service.cache.SkinCampaignCatalogCache;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class CampaignEditor {
    private final JdbcTemplate db;
    private final SkinCampaignCatalogCache catalog;

    public CampaignEditor(JdbcTemplate db, SkinCampaignCatalogCache catalog) {
        this.db = db;
        this.catalog = catalog;
    }

    public void changeRules(long gameId, long campaignId, String rules) {
        if (db.update("UPDATE skin_campaign SET rules=? WHERE id=? AND game_id=?", rules, campaignId, gameId) == 1) {
            catalog.invalidate(gameId);
        }
    }
}
