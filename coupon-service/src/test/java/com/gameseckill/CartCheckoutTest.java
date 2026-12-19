package com.gameseckill;

import com.gameseckill.common.dto.CartQuote;
import com.gameseckill.common.dto.Result;
import com.gameseckill.coupon.service.CartCatalogClient;
import com.gameseckill.infrastructure.redis.UserSessionStore;
import com.gameseckill.user.dto.UserDTO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="EVENTS_ENABLED=false")
@AutoConfigureMockMvc
class CartCheckoutTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired UserSessionStore sessions;
    @MockBean CartCatalogClient catalog;

    @Test
    void onlyOwnedCouponIsConsumedAndCheckoutReplayIsIdempotent() throws Exception {
        long user = System.currentTimeMillis();
        long coupon = user;
        String token = UUID.randomUUID().toString(), other = UUID.randomUUID().toString();
        var player = new UserDTO(); player.setId(user);
        var stranger = new UserDTO(); stranger.setId(user+1);
        sessions.saveSession(token,player);
        sessions.saveSession(other,stranger);
        db.update("INSERT INTO coupon_claim(id,user_id,campaign_id) VALUES(?,?,102)",coupon,user);
        String id = UUID.randomUUID().toString();
        String body = "{\"skinIds\":[1001,1002],\"couponId\":\""+coupon+"\",\"checkoutId\":\""+id+"\"}";
        var amount = new CartQuote(List.of(new CartQuote.Line(1001,"A",12900),new CartQuote.Line(1002,"B",8900)),21800,6000,15800);
        when(catalog.quote(token,new CartQuote.Request(List.of(1001L,1002L),102L))).thenReturn(Result.ok(amount));
        try {
            mvc.perform(post("/cart/quote").header("Authorization",other).contentType("application/json").content(body))
                    .andExpect(jsonPath("$.success").value(false));
            mvc.perform(post("/cart/quote").header("Authorization",token).contentType("application/json").content(body))
                    .andExpect(jsonPath("$.data.payable").value(15800));
            for(int replay=0;replay<2;replay++) mvc.perform(post("/cart/checkout").header("Authorization",token).contentType("application/json").content(body))
                    .andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.data.payable").value(15800));
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM skin_purchase WHERE id=?",Integer.class,id));
            assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM coupon_claim WHERE id=? AND used_at IS NOT NULL",Integer.class,coupon));
            mvc.perform(post("/cart/checkout").header("Authorization",token).contentType("application/json").content(body.replace(id,UUID.randomUUID().toString())))
                    .andExpect(jsonPath("$.success").value(false));
            verify(catalog,times(2)).quote(token,new CartQuote.Request(List.of(1001L,1002L),102L));
        } finally {
            db.update("DELETE FROM skin_purchase WHERE id=?",id);
            db.update("DELETE FROM coupon_claim WHERE id=?",coupon);
            sessions.logout(token);sessions.logout(other);
        }
    }
}
