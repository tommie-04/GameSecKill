package com.gameseckill;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameseckill.campaign.mapper.SkinCampaignMapper;
import com.gameseckill.campaign.service.CampaignEditor;
import com.gameseckill.campaign.service.cache.SkinCampaignCatalogCache;
import com.gameseckill.infrastructure.cache.SkinCampaignCacheProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "EVENTS_ENABLED=false")
@AutoConfigureMockMvc
class CatalogTest {
    @Autowired SkinCampaignCatalogCache cache;
    @Autowired MockMvc mvc;
    @Autowired SkinCampaignMapper applicationMapper;
    @Autowired JdbcTemplate db;
    @Autowired CampaignEditor editor;
    @Autowired StringRedisTemplate redis;

    @Test
    void anonymousDetailEndpointsReturnCorrectShape() throws Exception {
        mvc.perform(get("/skins")).andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(7));
        mvc.perform(get("/skin-campaigns")).andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(4))
                .andExpect(jsonPath("$.data[0].skins[0].id").value(1001));
        mvc.perform(get("/skins/1001")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.skinId").value(1001))
                .andExpect(jsonPath("$.data.campaigns[0].id").value(101));
        mvc.perform(get("/skin-campaigns/101")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(101));
        mvc.perform(get("/skins/99999999")).andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false));
        mvc.perform(get("/skin-campaigns/99999999")).andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void calculatesThresholdsAndEligibleSpendFromCatalog() {
        var controller = new com.gameseckill.campaign.controller.SkinCampaignController(cache,
                applicationMapper);
        var valid = controller.quote(new com.gameseckill.common.dto.CartQuote.Request(List.of(1001L,1002L),102L));
        assertThat(valid.getSuccess()).isTrue();
        var price = (com.gameseckill.common.dto.CartQuote) valid.getData();
        assertThat(price.subtotal()).isEqualTo(21800);
        assertThat(price.discount()).isEqualTo(6000);
        assertThat(price.payable()).isEqualTo(15800);
        assertThat(controller.quote(new com.gameseckill.common.dto.CartQuote.Request(List.of(1001L),102L)).getSuccess()).isFalse();
        assertThat(controller.quote(new com.gameseckill.common.dto.CartQuote.Request(List.of(1004L,1005L),103L)).getSuccess()).isFalse();
        assertThat(controller.quote(new com.gameseckill.common.dto.CartQuote.Request(List.of(1001L,1001L),null)).getSuccess()).isFalse();
    }

    @Test
    void staleReadsShareOneRefreshAndNeverResurrectInvalidatedRules() {
        long id = System.currentTimeMillis();
        String key = "gameseckill:cache:campaigns:v4:campaign:" + id;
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
                assertThat(loader.findCampaign(id).get(0).getRules()).isEqualTo("old");
            }
            assertThat(tasks).hasSize(1);
            verifyNoInteractions(mapper);
            when(mapper.listCampaigns(null, id)).thenReturn(List.of());
            tasks.remove().run();
            assertThat(loader.findCampaign(id)).isEmpty();
            verify(mapper).listCampaigns(null, id);
            redis.opsForValue().set(key, stale);
            loader.findCampaign(id);
            loader.invalidate(id, List.of(id));
            tasks.remove().run();
            assertThat(redis.hasKey(key)).isFalse();
            assertThat(redis.hasKey(key + ":refresh")).isFalse();
        } finally {
            loader.invalidate(id, List.of(id));
        }
    }

    @Test
    void missingSkinAndCampaignCacheEmptyResultsSeparately() {
        long id = System.currentTimeMillis();
        var mapper = mock(SkinCampaignMapper.class);
        var settings = new SkinCampaignCacheProperties();
        settings.setMode("redis");
        var loader = new SkinCampaignCatalogCache(mapper, redis, new ObjectMapper(), settings, Runnable::run);
        when(mapper.listCampaigns(id, null)).thenReturn(List.of());
        when(mapper.listCampaigns(null, id)).thenReturn(List.of());
        try {
            for (int i = 0; i < 4; i++) {
                assertThat(loader.listBySkin(id)).isEmpty();
                assertThat(loader.findCampaign(id)).isEmpty();
            }
            verify(mapper, times(1)).listCampaigns(id, null);
            verify(mapper, times(1)).listCampaigns(null, id);
            assertThat(redis.getExpire("gameseckill:cache:campaigns:v4:skin:" + id)).isBetween(20L, 55L);
            assertThat(redis.getExpire("gameseckill:cache:campaigns:v4:campaign:" + id)).isBetween(20L, 55L);
        } finally {
            loader.invalidate(id, List.of(id));
        }
    }

    @Test
    void concurrentColdMissesAcrossInstancesOnlyQueryOnce() throws Exception {
        long id = System.currentTimeMillis();
        var mapper = mock(SkinCampaignMapper.class);
        var settings = new SkinCampaignCacheProperties();
        settings.setMode("redis");
        var first = new SkinCampaignCatalogCache(mapper, redis, new ObjectMapper(), settings, Runnable::run);
        var second = new SkinCampaignCatalogCache(mapper, redis, new ObjectMapper(), settings, Runnable::run);
        var queried = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        when(mapper.listCampaigns(id, null)).thenAnswer(invocation -> {
            queried.countDown();
            assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
            return List.of();
        });
        try {
            var a = pool.submit(() -> first.listBySkin(id));
            assertThat(queried.await(5, TimeUnit.SECONDS)).isTrue();
            var b = pool.submit(() -> second.listBySkin(id));
            release.countDown();
            assertThat(a.get(5, TimeUnit.SECONDS)).isEmpty();
            assertThat(b.get(5, TimeUnit.SECONDS)).isEmpty();
            verify(mapper, times(1)).listCampaigns(id, null);
        } finally {
            release.countDown();
            pool.shutdownNow();
            first.invalidate(id, List.of(id));
        }
    }

    @Test
    void skinContainsMultipleCampaignsAndRuleChangeEvictsAllViews() {
        long skinId = System.currentTimeMillis();
        db.update("INSERT INTO skin(id,name,price,rarity) VALUES(?, 'Test skin',12900,'史诗')",skinId);
        String insert = "INSERT INTO skin_campaign(id,title,sub_title,rules,discount_value,stock,end_time) VALUES(?, 'Title','Sub','old',10000,50,NOW()+INTERVAL 1 DAY)";
        var ids = List.of(skinId,skinId+1);
        for (long id : ids) {
            db.update(insert,id);
            db.update("INSERT INTO campaign_skin VALUES(?,?)",id,skinId);
        }
        long first = ids.get(0);
        try {
            cache.invalidate(first, List.of(skinId));
            assertThat(cache.listBySkin(skinId)).hasSize(2);
            assertThat(cache.findCampaign(first)).hasSize(1);
            assertThat(cache.findCampaign(first).get(0).getRules()).isEqualTo("old");
            assertThat(cache.listCampaigns()).anyMatch(c -> c.getId().equals(first));
            editor.changeRules(first, "updated");
            assertThat(cache.findCampaign(first).get(0).getRules()).isEqualTo("updated");
            assertThat(cache.listBySkin(skinId).get(0).getRules()).isEqualTo("updated");
            assertThat(cache.listCampaigns()).anyMatch(c -> c.getId().equals(first) && c.getRules().equals("updated"));
            db.update("update skin_campaign set rules='remote' where id=?", first);
            redis.delete("gameseckill:cache:campaigns:v4:campaign:" + first);
            redis.convertAndSend("gameseckill:invalidate:catalog:v4", "campaign:" + first);
            await().untilAsserted(() -> assertThat(cache.findCampaign(first).get(0).getRules()).isEqualTo("remote"));
        } finally {
            db.update("DELETE FROM campaign_skin WHERE skin_id=?", skinId);
            ids.forEach(id -> db.update("DELETE FROM skin_campaign WHERE id=?", id));
            db.update("DELETE FROM skin WHERE id=?",skinId);
            ids.forEach(id -> cache.invalidate(id, List.of(skinId)));
        }
    }
}
