package com.gameseckill;

import com.gameseckill.ai.repository.RedisChatMemoryStore;
import com.gameseckill.ai.service.SupportConversation;
import com.gameseckill.ai.tools.CouponSupportTools;
import com.gameseckill.ai.tools.OrderClient;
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
    @Autowired RedisChatMemoryStore memory;
    @Autowired CouponSupportTools tools;
    @MockBean OrderClient orders;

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
