package com.gameseckill;

import com.gameseckill.campaign.service.cache.SkinCampaignCatalogCache;
import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameseckill.campaign.mapper.SkinCampaignMapper;
import com.gameseckill.infrastructure.cache.SkinCampaignCacheProperties;
import java.util.ArrayDeque;
import java.util.List;
import static org.mockito.Mockito.*;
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
    void staleReadsShareOneRefreshAndNeverResurrectInvalidatedRules() {
        long id = System.currentTimeMillis();
        String key = "gameseckill:cache:campaigns:v2:" + id;
        var tasks = new ArrayDeque<Runnable>();
        var mapper = mock(SkinCampaignMapper.class);
        var settings = new SkinCampaignCacheProperties();
        settings.setMode("redis");
        var loader = new SkinCampaignCatalogCache(mapper, redis, new ObjectMapper(), settings, tasks::add);
        String stale = """
                {"refreshAt":1,"campaigns":[{"rules":"old"}]}
                """;
        redis.opsForValue().set(key, stale);
        try {
            for (int i = 0; i < 10; i++) {
                assertThat(loader.listCampaigns(id).get(0).getRules()).isEqualTo("old");
            }
            assertThat(tasks).hasSize(1);
            verifyNoInteractions(mapper);
            when(mapper.listCampaigns(id)).thenReturn(List.of());
            tasks.remove().run();
            assertThat(loader.listCampaigns(id)).isEmpty();
            verify(mapper).listCampaigns(id);
            redis.opsForValue().set(key, stale);
            loader.listCampaigns(id);
            redis.delete(key);
            tasks.remove().run();
            assertThat(redis.hasKey(key)).isFalse();
            assertThat(redis.hasKey(key + ":refresh")).isFalse();
        } finally {
            redis.delete(List.of(key, key + ":refresh"));
        }
    }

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
