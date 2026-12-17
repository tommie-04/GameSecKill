package com.gameseckill.ai.config;

import com.gameseckill.ai.repository.RedisChatMemoryStore;
import com.gameseckill.ai.service.ConsultantService;
import com.gameseckill.ai.tools.CouponSupportTools;
import dev.langchain4j.memory.chat.ChatMemoryProvider;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import dev.langchain4j.service.AiServices;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.util.Assert;

import java.net.URI;

@Profile("consultant-local")
@Configuration
public class AiConfig {

    @Value("${gameseckill.ai.base-url:https://api.deepseek.com/v1}")
    private String baseUrl;

    @Value("${gameseckill.ai.api-key:}")
    private String apiKey;

    @Value("${gameseckill.ai.model-name:deepseek-flash}")
    private String modelName;

    @Value("${gameseckill.ai.log-requests:false}")
    private boolean logRequests;

    @Value("${gameseckill.ai.log-responses:false}")
    private boolean logResponses;

    @Bean
    public StreamingChatModel streamingChatModel() {
        Assert.hasText(apiKey, "Set AI_API_KEY to enable GameSecKill support");
        var model = OpenAiStreamingChatModel.builder()
                .baseUrl(baseUrl)
                .apiKey(apiKey)
                .modelName(modelName)
                .logRequests(logRequests)
                .logResponses(logResponses);
        if ("api.deepseek.com".equalsIgnoreCase(URI.create(baseUrl).getHost())) {
            model.httpClientBuilder(new DeepSeekHttpClientBuilder());
        }
        return model.build();
    }

    @Bean
    public ChatMemoryProvider chatMemoryProvider(RedisChatMemoryStore redisChatMemoryStore) {
        return memoryId -> MessageWindowChatMemory.builder()
                .id(memoryId)
                .maxMessages(20)
                .chatMemoryStore(redisChatMemoryStore)
                .build();
    }

    @Bean
    public ConsultantService consultantService(
            StreamingChatModel streamingChatModel,
            ChatMemoryProvider chatMemoryProvider,
            CouponSupportTools supportTools
    ) {
        return AiServices.builder(ConsultantService.class)
                .streamingChatModel(streamingChatModel)
                .chatMemoryProvider(chatMemoryProvider)
                .tools(supportTools)
                .build();
    }
}
