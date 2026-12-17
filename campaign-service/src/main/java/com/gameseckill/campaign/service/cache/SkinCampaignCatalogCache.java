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

import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static com.gameseckill.infrastructure.redis.RedisConstants.CACHE_CAMPAIGN_LIST_KEY;

@Service
public class SkinCampaignCatalogCache {
    static final String CHANNEL = "gameseckill:invalidate:catalog";
    record Entry(long refreshAt, List<SkinCampaign> campaigns) {}

    private final SkinCampaignMapper mapper;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final SkinCampaignCacheProperties properties;
    private final LoadingCache<Long, List<SkinCampaign>> catalog;

    public SkinCampaignCatalogCache(SkinCampaignMapper mapper, StringRedisTemplate redis,
                                    ObjectMapper json, SkinCampaignCacheProperties properties) {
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
        try {
            if (value != null) {
                Entry entry = json.readValue(value, Entry.class);
                if (entry.refreshAt() > System.currentTimeMillis()) {
                    return entry.campaigns();
                }
            }
            var rows = mapper.listCampaigns(id);
            Duration ttl = rows.isEmpty() ? Duration.ofSeconds(10) : properties.getRedisTtl();
            Entry entry = new Entry(System.currentTimeMillis() + ttl.toMillis(), rows);
            redis.opsForValue().set(key, json.writeValueAsString(entry),
                    ttl.plusSeconds(ThreadLocalRandom.current().nextInt(1, 31)));
            return rows;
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
