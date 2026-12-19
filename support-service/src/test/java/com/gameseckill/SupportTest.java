package com.gameseckill;

import com.gameseckill.ai.service.ConsultantService;
import com.gameseckill.common.dto.Result;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.mockito.Mockito.when;
import com.gameseckill.ai.repository.RedisChatMemoryStore;
import com.gameseckill.ai.service.SupportConversation;
import com.gameseckill.ai.tools.CouponSupportTools;
import com.gameseckill.ai.tools.OrderClient;
import com.gameseckill.ai.tools.CampaignClient;
import dev.langchain4j.data.message.UserMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ActiveProfiles("consultant-local")
@SpringBootTest(properties = "gameseckill.ai.api-key=test-only")
class SupportTest {
    static HttpServer model;
    static final List<String> requests = new CopyOnWriteArrayList<>();
    @Autowired ConsultantService consultant;

    @DynamicPropertySource
    static void endpoint(DynamicPropertyRegistry properties) throws IOException {
        model = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        model.createContext("/compatible-mode/v1/chat/completions", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(body);
            boolean toolResponse = false;
            for (var message : new com.fasterxml.jackson.databind.ObjectMapper().readTree(body).path("messages")) {
                if ("tool".equals(message.path("role").asText())) toolResponse = true;
            }
            String chunk = !toolResponse && body.contains("活动101") ? """
                    data: {"id":"1","model":"qwen-plus","choices":[{"index":0,"delta":{"role":"assistant","tool_calls":[{"index":0,"id":"call_2","type":"function","function":{"name":"getCampaign","arguments":"{\\"campaignId\\":101}"}}]},"finish_reason":"tool_calls"}]}
                    """ : !toolResponse ? """
                    data: {"id":"1","model":"qwen-plus","choices":[{"index":0,"delta":{"role":"assistant","tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"listOrders","arguments":"{}"}}]},"finish_reason":"tool_calls"}]}
                    """ : """
                    data: {"id":"2","model":"qwen-plus","choices":[{"index":0,"delta":{"role":"assistant","content":"已支付"},"finish_reason":"stop"}]}
                    """;
            byte[] bytes = (chunk + "\ndata: [DONE]\n\n").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        });
        model.start();
        properties.add("gameseckill.ai.base-url", () -> "http://127.0.0.1:" + model.getAddress().getPort() + "/compatible-mode/v1");
    }

    @AfterAll
    static void stopModel() {
        model.stop(0);
    }

    @Test
    void streamsOrderAnswerUsingCurrentSession() {
        requests.clear();
        var session = new SupportConversation(7L, UUID.randomUUID(), "private-session");
        when(orders.orders(session.token())).thenReturn(Result.ok("PAID"));
        var reply = consultant.chat(session, "我付款了吗").collectList().block(Duration.ofSeconds(10));
        assertThat(String.join("", reply)).isEqualTo("已支付");
        verify(orders).orders(session.token());
        assertThat(requests).hasSize(2);
        assertThat(requests.get(0)).contains("qwen-plus", "listCampaigns", "listCoupons", "listOrders");
        assertThat(requests.get(1)).contains("PAID").doesNotContain(session.token());
        memory.deleteMessages(session);
    }

    @Test
    void modelCanCallSpecificCampaignFunction() {
        requests.clear();
        var session = new SupportConversation(8L,UUID.randomUUID(),"catalog-session");
        when(campaigns.campaign(101,session.token())).thenReturn(Result.ok("满100减30"));
        consultant.chat(session,"活动101规则是什么").collectList().block(Duration.ofSeconds(10));
        verify(campaigns).campaign(101,session.token());
        assertThat(requests).hasSize(2);
        assertThat(requests.get(1)).contains("满100减30").doesNotContain(session.token());
        memory.deleteMessages(session);
    }

    @Autowired RedisChatMemoryStore memory;
    @Autowired CouponSupportTools tools;
    @MockBean OrderClient orders;
    @MockBean CampaignClient campaigns;

    @Test
    void isolatesUsersAndForwardsSession() {
        var id = UUID.randomUUID();
        var one = new SupportConversation(1L,id,"test-one");
        var two = new SupportConversation(2L,id,"test-two");
        memory.updateMessages(one, List.of(UserMessage.from("订单")));
        assertThat(memory.getMessages(two)).isEmpty();
        assertThat(memory.getMessages(one)).hasSize(1);
        tools.listOrders(one);
        verify(orders).orders("test-one");
        memory.deleteMessages(one);
    }
}
