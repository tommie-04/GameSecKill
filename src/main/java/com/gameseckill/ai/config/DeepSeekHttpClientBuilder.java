package com.gameseckill.ai.config;

import cn.hutool.json.JSONUtil;
import dev.langchain4j.http.client.HttpRequest;
import dev.langchain4j.http.client.jdk.JdkHttpClient;
import dev.langchain4j.http.client.jdk.JdkHttpClientBuilder;
import dev.langchain4j.http.client.sse.ServerSentEventListener;
import dev.langchain4j.http.client.sse.ServerSentEventParser;

import java.util.Map;

final class DeepSeekHttpClientBuilder extends JdkHttpClientBuilder {

    @Override
    public JdkHttpClient build() {
        return new JdkHttpClient(this) {
            @Override
            public void execute(HttpRequest request, ServerSentEventParser parser, ServerSentEventListener listener) {
                // Tool continuations in thinking mode require DeepSeek reasoning_content.
                String body = JSONUtil.parseObj(request.body())
                        .set("thinking", Map.of("type", "disabled"))
                        .toString();
                HttpRequest completion = HttpRequest.builder()
                        .method(request.method())
                        .url(request.url())
                        .headers(request.headers())
                        .body(body)
                        .build();
                super.execute(completion, parser, listener);
            }
        };
    }
}
