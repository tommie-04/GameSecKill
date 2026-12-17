package com.gameseckill;

import com.gameseckill.campaign.service.cache.SkinCampaignCatalogCache;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest
class CatalogTest {
    @Autowired SkinCampaignCatalogCache cache;
    @Autowired JdbcTemplate db;
    @Autowired com.gameseckill.campaign.service.CampaignEditor editor;
    @Autowired StringRedisTemplate redis;

    @Test
    void negativeCacheAndRemoteInvalidation() {
        long id = System.currentTimeMillis();
        assertThat(cache.listCampaigns(id)).isEmpty();
        db.update("insert into skin_campaign(game_id,game_name,skin_name,title,sub_title,rules,discount_value,stock,end_time) values (?, 'Game','Skin','Title','Sub','Rules',10000,50,now()+interval 1 day)", id);
        try {
            assertThat(cache.listCampaigns(id)).isEmpty();
            redis.delete("gameseckill:cache:campaigns:v2:" + id);
            redis.convertAndSend("gameseckill:invalidate:catalog", Long.toString(id));
            await().untilAsserted(() -> assertThat(cache.listCampaigns(id)).hasSize(1));
            editor.changeRules(id, cache.listCampaigns(id).get(0).getId(), "updated");
            assertThat(cache.listCampaigns(id).get(0).getRules()).isEqualTo("updated");
        } finally {
            db.update("delete from skin_campaign where game_id=?", id);
            cache.invalidate(id);
        }
    }
}
