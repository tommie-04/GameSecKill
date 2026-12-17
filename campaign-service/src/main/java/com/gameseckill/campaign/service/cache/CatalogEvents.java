package com.gameseckill.campaign.service.cache;

import java.nio.charset.StandardCharsets;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

@Configuration
class CatalogEvents {
    @Bean
    RedisMessageListenerContainer invalidations(RedisConnectionFactory factory, SkinCampaignCatalogCache cache) {
        var container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        container.addMessageListener((message, pattern) ->
                cache.evict(Long.parseLong(new String(message.getBody(), StandardCharsets.UTF_8))),
                new ChannelTopic(SkinCampaignCatalogCache.CHANNEL));
        return container;
    }
}
