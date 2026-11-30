package com.gameseckill.seckill;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameseckill.campaign.entity.SkinCampaign;
import com.gameseckill.campaign.service.ISkinCampaignService;
import com.gameseckill.infrastructure.redis.UserSessionStore;
import com.gameseckill.seckill.entity.CouponClaim;
import com.gameseckill.seckill.service.ICouponClaimService;
import com.gameseckill.user.dto.UserDTO;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import javax.annotation.Resource;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.gameseckill.infrastructure.redis.RedisConstants.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "gameseckill.cache.skin-campaign-list.mode=caffeine",
        "gameseckill.claim.rate-limit.window-seconds=120",
        "gameseckill.claim.rate-limit.requests=8"
})
@AutoConfigureMockMvc
class CouponClaimFlowTest {
    @Resource private MockMvc mvc;
    @Resource private ObjectMapper json;
    @Resource private ISkinCampaignService campaigns;
    @Resource private ICouponClaimService claims;
    @Resource private StringRedisTemplate redis;
    @Resource private UserSessionStore sessions;
    @Resource private JdbcTemplate db;

    @Test
    void catalogAndClaimFlowUsesTheSameCampaign() throws Exception {
        long userId = UUID.randomUUID().getMostSignificantBits() & 0x3fff_ffff_ffff_ffffL;
        Instant now = Instant.now();
        SkinCampaign campaign = new SkinCampaign().setGameId(userId).setGameName("星环前线")
                .setSkinName("星轨守望者").setTitle("星轨限时券").setSubTitle("先锋系列")
                .setRules("每人限领一张").setDiscountValue(2000L).setStock(2)
                .setBeginTime(now.minus(Duration.ofHours(1))).setEndTime(now.plus(Duration.ofHours(1)));
        campaigns.createCampaign(campaign);
        long id = campaign.getId();
        String token = createSession(userId);
        String otherToken = createSession(userId + 1);
        try {
            redis.opsForValue().set(SECKILL_STOCK_KEY + id, "2");
            redis.opsForHash().putAll(SECKILL_WINDOW_KEY + id, Map.of(
                    "begin", Long.toString(campaign.getBeginTime().getEpochSecond()),
                    "end", Long.toString(campaign.getEndTime().getEpochSecond())));

            mvc.perform(get("/skin-campaigns").param("gameId", Long.toString(userId)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[0].id").value(id))
                    .andExpect(jsonPath("$.data[0].skinName").value("星轨守望者"))
                    .andExpect(jsonPath("$.data[0].discountValue").value(2000))
                    .andExpect(jsonPath("$.data[0].beginTime").isString());
            assertThat(redis.opsForValue().get(CACHE_CAMPAIGN_LIST_KEY + userId)).contains("星轨守望者");

            mvc.perform(post("/skin-campaigns/{id}/claims", id)).andExpect(status().isUnauthorized());
            String response = mvc.perform(post("/skin-campaigns/{id}/claims", id).header("authorization", token))
                    .andExpect(jsonPath("$.success").value(true)).andReturn().getResponse().getContentAsString();
            String claimId = json.readTree(response).get("data").asText();

            for (int request = 2; request <= 8; request++) {
                mvc.perform(post("/skin-campaigns/{id}/claims", id).header("authorization", token))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.errorMsg").value("你已领取过该活动的优惠券"));
            }
            mvc.perform(post("/skin-campaigns/{id}/claims", id).header("authorization", token))
                    .andExpect(status().isTooManyRequests());

            long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (System.nanoTime() < deadline && db.queryForObject(
                    "SELECT COUNT(*) FROM coupon_claim WHERE id = ?", Integer.class, claimId) == 0) {
                Thread.sleep(100);
            }
            mvc.perform(get("/coupon-claims/{id}", claimId).header("authorization", token))
                    .andExpect(jsonPath("$.data.status").value("ISSUED"));
            mvc.perform(get("/coupon-claims/{id}", claimId).header("authorization", otherToken))
                    .andExpect(jsonPath("$.data.status").value("PENDING_OR_UNKNOWN"));

            claims.issueCoupon(new CouponClaim().setId(Long.parseLong(claimId))
                    .setCampaignId(id).setUserId(userId));
            assertThat(db.queryForObject("SELECT COUNT(*) FROM coupon_claim WHERE campaign_id = ?",
                    Integer.class, id)).isEqualTo(1);
            assertThat(redis.opsForValue().get(SECKILL_STOCK_KEY + id)).isEqualTo("1");
            assertThat(db.queryForObject("SELECT stock FROM campaign_stock WHERE campaign_id = ?",
                    Integer.class, id)).isEqualTo(1);
        } finally {
            redis.delete(List.of(SECKILL_STOCK_KEY + id, SECKILL_CLAIM_KEY + id, SECKILL_WINDOW_KEY + id,
                    CLAIM_RATE_KEY + id + ":" + userId, CACHE_CAMPAIGN_LIST_KEY + userId,
                    LOGIN_USER_KEY + token, LOGIN_USER_KEY + otherToken));
            db.update("DELETE FROM coupon_claim WHERE campaign_id = ?", id);
            db.update("DELETE FROM campaign_stock WHERE campaign_id = ?", id);
            campaigns.removeById(id);
        }
    }

    private String createSession(long userId) {
        String token = UUID.randomUUID().toString();
        UserDTO user = new UserDTO();
        user.setId(userId);
        sessions.saveSession(token, user);
        return token;
    }
}
