package com.gameseckill.gateway;

import com.alibaba.nacos.api.NacosFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import reactor.netty.http.server.HttpServer;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "NACOS_ENABLED=true", "USER_URI=lb://user-probe", "spring.cloud.nacos.discovery.register-enabled=false"
})
@EnabledIfEnvironmentVariable(named = "NACOS_SERVER_ADDR", matches = ".+")
class DiscoveryTest {
    @LocalServerPort int port;

    @Test
    void balancesAndRemovesOfflineInstance() throws Exception {
        var naming = NacosFactory.createNamingService(System.getenv("NACOS_SERVER_ADDR"));
        var other = NacosFactory.createNamingService(System.getenv("NACOS_SERVER_ADDR"));
        var server = HttpServer.create().host("127.0.0.1").port(0);
        var first = server.handle((req, res) -> res.sendString(Mono.just("A"))).bindNow();
        var second = server.handle((req, res) -> res.sendString(Mono.just("B"))).bindNow();
        try {
            naming.registerInstance("user-probe", "127.0.0.1", first.port());
            other.registerInstance("user-probe", "127.0.0.1", second.port());
            await().atMost(30, TimeUnit.SECONDS).untilAsserted(() -> assertEquals(Set.of("A","B"), sample()));
            other.deregisterInstance("user-probe", "127.0.0.1", second.port());
            await().atMost(30, TimeUnit.SECONDS).untilAsserted(() -> assertEquals(Set.of("A"), sample()));
        } finally {
            naming.shutDown();
            other.shutDown();
            first.disposeNow();
            second.disposeNow();
        }
    }

    Set<String> sample() throws Exception {
        var client = HttpClient.newHttpClient();
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/user/code")).build();
        Set<String> responses = new HashSet<>();
        for (int i = 0; i < 4; i++) {
            responses.add(client.send(request, HttpResponse.BodyHandlers.ofString()).body());
        }
        return responses;
    }
}
