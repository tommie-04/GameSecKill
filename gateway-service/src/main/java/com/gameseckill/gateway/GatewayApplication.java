package com.gameseckill.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import reactor.core.publisher.Mono;

@SpringBootApplication
public class GatewayApplication {
    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }

    @Bean
    KeyResolver sourceIp() {
        return exchange -> {
            var request = exchange.getRequest();
            // Only the local Nginx proxy supplies X-Real-IP, overwriting any client value.
            String ip = request.getHeaders().getFirst("X-Real-IP");
            return Mono.just(ip != null ? ip : request.getRemoteAddress().getAddress().getHostAddress());
        };
    }
}
