package com.gameseckill.gateway;

import java.util.List;
import java.util.Set;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpMethod;
import org.springframework.web.util.pattern.PathPatternParser;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
public class SessionFilter implements GlobalFilter, Ordered {
    private static final Set<String> PUBLIC = Set.of("/api/user/login", "/api/user/code", "/api/user/guest", "/api/skin-campaigns", "/api/skins");
    private static final PathPatternParser PATHS = new PathPatternParser();
    private static final List<PathPattern> PUBLIC_DETAILS = List.of(
            PATHS.parse("/api/skins/{skinId}"), PATHS.parse("/api/skin-campaigns/{campaignId}"));
    private final ReactiveStringRedisTemplate redis;

    public SessionFilter(ReactiveStringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public int getOrder() {
        return -10;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        var request = exchange.getRequest().mutate().headers(h -> h.remove("X-User-Id")).build();
        if (PUBLIC.contains(request.getURI().getPath()) || (request.getMethod() == HttpMethod.GET &&
                PUBLIC_DETAILS.stream().anyMatch(path -> path.matches(PathContainer.parsePath(request.getURI().getPath()))))) {
            return chain.filter(exchange.mutate().request(request).build());
        }
        String token = request.getHeaders().getFirst("Authorization");
        if (token == null || token.isBlank()) {
            return unauthorized(exchange);
        }
        return redis.<String, String>opsForHash().get("gameseckill:login:session:" + token, "id")
                .defaultIfEmpty("")
                .flatMap(id -> {
                    if (id.isEmpty()) {
                        return unauthorized(exchange);
                    }
                    var trusted = request.mutate().headers(h -> h.set("X-User-Id", id)).build();
                    return chain.filter(exchange.mutate().request(trusted).build());
                });
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        return exchange.getResponse().setComplete();
    }
}
