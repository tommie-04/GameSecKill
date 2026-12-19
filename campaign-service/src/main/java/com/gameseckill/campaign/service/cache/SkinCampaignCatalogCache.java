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
    static final String CHANNEL = "gameseckill:invalidate:catalog:v4";
    record Entry(long refreshAt, List<SkinCampaign> campaigns) {}

    private static final DefaultRedisScript<Long> PUBLISH = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[2]) ~= ARGV[1] then return 0 end
            redis.call('DEL', KEYS[2])
            if (redis.call('GET', KEYS[1]) or '') ~= ARGV[2] then return 0 end
            redis.call('PSETEX', KEYS[1], ARGV[3], ARGV[4])
            return 1
            """, Long.class);

    private static final DefaultRedisScript<Long> UNLOCK = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) end
            return 0
            """, Long.class);

    private final TaskExecutor executor;
    private final SkinCampaignMapper mapper;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final SkinCampaignCacheProperties properties;
    private final LoadingCache<String, List<SkinCampaign>> catalog;

    public SkinCampaignCatalogCache(SkinCampaignMapper mapper, StringRedisTemplate redis,
                                    ObjectMapper json, SkinCampaignCacheProperties properties,
                                    @org.springframework.beans.factory.annotation.Qualifier("applicationTaskExecutor") TaskExecutor executor) {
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
        listCampaigns();
    }

    public List<SkinCampaign> listCampaigns() {
        return read("list");
    }

    public List<SkinCampaign> listBySkin(long skinId) {
        return read("skin:" + skinId);
    }

    public List<SkinCampaign> findCampaign(long campaignId) {
        return read("campaign:" + campaignId);
    }

    private List<SkinCampaign> read(String id) {
        return switch (properties.getMode()) {
            case "mysql" -> rows(id);
            case "redis" -> load(id);
            case "caffeine" -> catalog.get(id);
            default -> throw new IllegalArgumentException(properties.getMode());
        };
    }

    private String redisKey(String id) {
        return CACHE_CAMPAIGN_LIST_KEY + "v4:" + id;
    }

    private List<SkinCampaign> load(String id) {
        String key = redisKey(id);
        String lock = key + ":refresh";
        while (true) {
            String value = redis.opsForValue().get(key);
            String owner = UUID.randomUUID().toString();
            if (value != null) {
                Entry entry = decode(value);
                if (entry.refreshAt() <= System.currentTimeMillis() && tryLock(lock, owner)) {
                    executor.execute(() -> {
                        if (!value.equals(redis.opsForValue().get(key))) {
                            redis.execute(UNLOCK, List.of(lock), owner);
                            return;
                        }
                        Entry fresh = query(id);
                        publish(key, lock, owner, value, fresh);
                    });
                }
                return entry.campaigns();
            }
            if (tryLock(lock, owner)) {
                String current = redis.opsForValue().get(key);
                if (current != null) {
                    Entry entry = decode(current);
                    redis.execute(UNLOCK, List.of(lock), owner);
                    return entry.campaigns();
                }
                Entry fresh = query(id);
                publish(key, lock, owner, "", fresh);
                return fresh.campaigns();
            }
            try {
                Thread.sleep(25);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Cache load interrupted", e);
            }
        }
    }

    private boolean tryLock(String key, String owner) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, owner, Duration.ofSeconds(10)));
    }

    private void publish(String key, String lock, String owner, String previous, Entry fresh) {
        redis.execute(PUBLISH, List.of(key, lock), owner, previous,
                Long.toString(lifetime(fresh).toMillis()), encode(fresh));
    }

    private List<SkinCampaign> rows(String id) {
        if (id.equals("list")) return mapper.listCampaigns(null, null);
        String[] parts = id.split(":");
        long number = Long.parseLong(parts[1]);
        return parts[0].equals("skin") ? mapper.listCampaigns(number, null) : mapper.listCampaigns(null, number);
    }

    private Entry query(String id) {
        var rows = rows(id);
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

    public void invalidate(long campaignId, List<Long> skinIds) {
        var keys = new java.util.ArrayList<>(List.of("list", "campaign:" + campaignId));
        skinIds.forEach(id -> keys.add("skin:" + id));
        for (String id : keys) {
            String key = redisKey(id);
            catalog.invalidate(id);
            redis.delete(List.of(key, key + ":refresh"));
            redis.convertAndSend(CHANNEL, id);
        }
    }

    void evict(String id) {
        catalog.invalidate(id);
    }
}
