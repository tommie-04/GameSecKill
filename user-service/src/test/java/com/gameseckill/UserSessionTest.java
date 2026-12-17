package com.gameseckill;

import com.gameseckill.common.dto.Result;
import com.gameseckill.infrastructure.redis.UserSessionStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UserSessionTest {
    @Autowired TestRestTemplate http;
    @Autowired UserSessionStore sessions;

    @Test
    void loginThenRevokeSession() {
        String phone = "13800000761";
        assertTrue(http.postForObject("/user/code?phone=" + phone, null, Result.class).getSuccess());
        var login = http.postForObject("/user/login",
                Map.of("phone", phone, "code", sessions.readCode(phone)), Result.class);
        assertTrue(login.getSuccess());
        var headers = new HttpHeaders();
        headers.set("Authorization", (String) login.getData());
        var auth = new HttpEntity<>(headers);
        assertEquals(200, http.exchange("/user/me", HttpMethod.GET, auth, String.class).getStatusCodeValue());
        assertTrue(http.postForObject("/user/logout", auth, Result.class).getSuccess());
        assertEquals(401, http.exchange("/user/me", HttpMethod.GET, auth, String.class).getStatusCodeValue());
    }
}
