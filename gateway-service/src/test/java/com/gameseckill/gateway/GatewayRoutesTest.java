package com.gameseckill.gateway;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

@SpringBootTest(webEnvironment = RANDOM_PORT)
class GatewayRoutesTest {
    static final Sinks.One<String> lastChunk = Sinks.one();
    static final DisposableServer backend = HttpServer.create().host("127.0.0.1").port(0)
            .handle((req, res) -> {
                if (req.uri().equals("/support/chat")) {
                    return res.sendGroups(Flux.just(Mono.just(res.alloc().buffer().writeByte('A')),
                            lastChunk.asMono().map(s -> res.alloc().buffer().writeByte('B'))));
                }
                if (req.uri().equals("/user/me")) {
                    return res.sendString(Mono.just(req.requestHeaders().get("X-User-Id")));
                }
                String echo = req.method() + " " + req.uri() + " " + req.requestHeaders().get("Authorization");
                return res.sendString(req.receive().aggregate().asString().defaultIfEmpty("").map(body -> echo + body));
            }).bindNow();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("BACKEND_URI", () -> "http://127.0.0.1:" + backend.port());
        registry.add("GATEWAY_CLAIM_RATE", () -> 1);
        registry.add("GATEWAY_CLAIM_BURST", () -> 60);
        registry.add("GATEWAY_CLAIM_COST", () -> 60);
    }

    @AfterAll
    static void stopBackend() {
        backend.disposeNow();
    }

    @org.springframework.beans.factory.annotation.Autowired
    org.springframework.data.redis.core.ReactiveStringRedisTemplate redis;
    final String token = UUID.randomUUID().toString();
    final String key = "gameseckill:login:session:" + token;

    @org.junit.jupiter.api.BeforeEach
    void login() {
        redis.opsForHash().put(key, "id", "42").block();
        redis.expire(key, Duration.ofMinutes(1)).block();
    }

    @org.junit.jupiter.api.AfterEach
    void logout() {
        redis.delete(key).block();
    }

    @Test
    void rejectsExpiredSessionsAndOverwritesForgedIdentity() throws Exception {
        assertEquals("42", send(request("/api/user/me").header("X-User-Id", "123")).body());
        logout();
        assertEquals(401, send(request("/api/user/me")).statusCode());
    }

    @LocalServerPort int port;
    final HttpClient client = HttpClient.newHttpClient();

    HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(5)).header("Authorization", token);
    }

    HttpResponse<String> send(HttpRequest.Builder builder) throws Exception {
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void forwardsOnlyMappedPathsWithBodyQueryAndToken() throws Exception {
        assertEquals("POST /user/login " + token + "{}", send(request("/api/user/login")
                .POST(HttpRequest.BodyPublishers.ofString("{}"))).body());
        assertEquals("GET /skin-campaigns " + token, send(request("/api/skin-campaigns")).body());
        assertEquals("GET /coupon-claims/42 " + token, send(request("/api/coupon-claims/42")).body());
        assertEquals(404, send(request("/api/internal")).statusCode());
        assertEquals(404, send(request("/api/skin-campaigns/101/claims")).statusCode());
    }

    @Test
    void routesPublicDetailsWithoutOpeningClaims() throws Exception {
        for (String path : new String[]{"/api/skins/1001", "/api/skin-campaigns/101"}) {
            var response = send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)));
            assertEquals(200, response.statusCode());
            assertEquals("GET " + path.substring(4) + " null", response.body());
        }
        assertEquals(401, send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/skin-campaigns/101/claims"))
                .POST(HttpRequest.BodyPublishers.noBody())).statusCode());
    }

    @Test
    void sharesOneBucketAcrossCampaignsButNotSourcesOrReads() throws Exception {
        String source = UUID.randomUUID().toString();
        assertEquals("POST /skin-campaigns/101/claims " + token, send(claim(source, 101)).body());
        assertEquals(429, send(claim(source, 102)).statusCode());
        assertEquals(200, send(claim(source + "-other", 101)).statusCode());
        assertEquals(200, send(request("/api/skin-campaigns").header("X-Real-IP", source)).statusCode());
    }

    HttpRequest.Builder claim(String ip, int id) {
        return request("/api/skin-campaigns/" + id + "/claims")
                .header("X-Real-IP", ip).POST(HttpRequest.BodyPublishers.noBody());
    }

    @Test
    @org.junit.jupiter.api.Timeout(10)
    void streamsBeforeUpstreamCompletes() throws Exception {
        var response = client.send(request("/api/support/chat").POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofInputStream());
        try (var body = response.body()) {
            assertEquals('A', body.read());
            lastChunk.tryEmitValue("finish");
            assertEquals('B', body.read());
        }
    }
}
