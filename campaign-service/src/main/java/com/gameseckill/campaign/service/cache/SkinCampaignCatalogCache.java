package com.gameseckill.campaign.service.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameseckill.campaign.entity.SkinCampaign;
import com.gameseckill.campaign.mapper.SkinCampaignMapper;
import com.gameseckill.infrastructure.cache.SkinCampaignCacheProperties;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.core.task.TaskExecutor;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import java.util.UUID;

import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static com.gameseckill.infrastructure.redis.RedisConstants.CACHE_CAMPAIGN_LIST_KEY;

@Service
public class SkinCampaignCatalogCache {
    static final String CHANNEL = "gameseckill:invalidate:catalog";
    record Entry(long refreshAt, List<SkinCampaign> campaigns) {}

    private static final DefaultRedisScript<Long> PUBLISH = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[2]) ~= ARGV[1] then return 0 end
            redis.call('DEL', KEYS[2])
            if redis.call('GET', KEYS[1]) ~= ARGV[2] then return 0 end
            redis.call('PSETEX', KEYS[1], ARGV[3], ARGV[4])
            return 1
            """, Long.class);

    private final TaskExecutor executor;
    private final SkinCampaignMapper mapper;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final SkinCampaignCacheProperties properties;
    private final LoadingCache<Long, List<SkinCampaign>> catalog;

    public SkinCampaignCatalogCache(SkinCampaignMapper mapper, StringRedisTemplate redis,
                                    ObjectMapper json, SkinCampaignCacheProperties properties, TaskExecutor executor) {
        this.executor = executor;
        this.mapper = mapper;
        this.redis = redis;
        this.json = json;
        this.properties = properties;
        catalog = Caffeine.newBuilder().maximumSize(1000)
                .refreshAfterWrite(properties.getRefreshAfterWrite())
                .expireAfterWrite(properties.getExpireAfterWrite())
                .build(this::load);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void warm() {
        listCampaigns(0);
    }

    public List<SkinCampaign> listCampaigns(long gameId) {
        return switch (properties.getMode()) {
            case "mysql" -> mapper.listCampaigns(gameId);
            case "redis" -> load(gameId);
            case "caffeine" -> catalog.get(gameId);
            default -> throw new IllegalArgumentException(properties.getMode());
        };
    }

    private List<SkinCampaign> load(long id) {
        String key = CACHE_CAMPAIGN_LIST_KEY + "v2:" + id;
        String value = redis.opsForValue().get(key);
        if (value == null) {
            Entry fresh = query(id);
            redis.opsForValue().setIfAbsent(key, encode(fresh), lifetime(fresh));
            return fresh.campaigns();
        }
        Entry entry = decode(value);
        if (entry.refreshAt() <= System.currentTimeMillis()) {
            String lock = key + ":refresh";
            String owner = UUID.randomUUID().toString();
            if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lock, owner, Duration.ofSeconds(10)))) {
                executor.execute(() -> {
                    Entry fresh = query(id);
                    redis.execute(PUBLISH, List.of(key, lock), owner, value,
                            Long.toString(lifetime(fresh).toMillis()), encode(fresh));
                });
            }
        }
        return entry.campaigns();
    }

    private Entry query(long id) {
        var rows = mapper.listCampaigns(id);
        Duration ttl = rows.isEmpty() ? Duration.ofSeconds(10) : properties.getRedisTtl();
        return new Entry(System.currentTimeMillis() + ttl.toMillis(), rows);
    }

    private Duration lifetime(Entry entry) {
        return Duration.ofMillis(entry.refreshAt() - System.currentTimeMillis())
                .plusSeconds(ThreadLocalRandom.current().nextInt(15, 46));
    }

    private String encode(Entry entry) {
        try {
            return json.writeValueAsString(entry);
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Entry decode(String value) {
        try {
            return json.readValue(value, Entry.class);
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void invalidate(long gameId) {
        for (long id : new long[]{0, gameId}) {
            redis.delete(CACHE_CAMPAIGN_LIST_KEY + "v2:" + id);
            catalog.invalidate(id);
            redis.convertAndSend(CHANNEL, Long.toString(id));
        }
    }

    void evict(long id) {
        catalog.invalidate(id);
    }
}
