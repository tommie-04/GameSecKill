package com.gameseckill.campaign.service.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameseckill.campaign.entity.SkinCampaign;
import com.gameseckill.campaign.mapper.SkinCampaignMapper;
import com.gameseckill.infrastructure.cache.SkinCampaignCacheProperties;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.io.UncheckedIOException;
import java.util.List;
import java.util.Locale;

import static com.gameseckill.infrastructure.redis.RedisConstants.CACHE_CAMPAIGN_LIST_KEY;

@Service
public class SkinCampaignCatalogCache {
    private static final TypeReference<List<SkinCampaign>> CAMPAIGN_LIST = new TypeReference<>() {};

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
        this.catalog = Caffeine.newBuilder()
                .maximumSize(1000)
                .refreshAfterWrite(properties.getRefreshAfterWrite())
                .expireAfterWrite(properties.getExpireAfterWrite())
                .build(this::loadFromRedis);
    }

    public List<SkinCampaign> listCampaigns(long gameId) {
        return switch (properties.getMode().toLowerCase(Locale.ROOT)) {
            case "mysql" -> mapper.listCampaigns(gameId);
            case "redis" -> loadFromRedis(gameId);
            case "caffeine" -> catalog.get(gameId);
            default -> throw new IllegalStateException("Unknown campaign cache mode: " + properties.getMode());
        };
    }

    private List<SkinCampaign> loadFromRedis(long gameId) {
        String key = CACHE_CAMPAIGN_LIST_KEY + gameId;
        String cached = redis.opsForValue().get(key);
        try {
            if (cached != null) {
                return json.readValue(cached, CAMPAIGN_LIST);
            }
            List<SkinCampaign> campaigns = mapper.listCampaigns(gameId);
            redis.opsForValue().set(key, json.writeValueAsString(campaigns), properties.getRedisTtl());
            return campaigns;
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException("Could not process campaign cache " + key, e);
        }
    }
}
