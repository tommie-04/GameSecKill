package com.gameseckill.ai.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameseckill.ai.service.SupportConversation;
import com.gameseckill.ai.tools.CouponSupportTools;
import com.gameseckill.common.dto.Result;
import com.gameseckill.user.auth.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.regex.Pattern;

@Profile("!consultant-local")
@RestController
@RequiredArgsConstructor
public class DemoChatController {
    private final CouponSupportTools tools;
    private final ObjectMapper json;

    @PostMapping(value="/support/chat", produces="text/event-stream")
    public Flux<ChatController.ChatChunk> chat(@RequestBody ChatController.ChatRequest request, @RequestHeader("Authorization") String token) {
        String question = request.message();
        if (question == null || question.isBlank() || question.length() > 2000 || request.conversationId() == null)
            return Flux.just(new ChatController.ChatChunk("请输入 1 至 2000 字的客服问题"));
        var session = new SupportConversation(UserHolder.getUser().getId(), request.conversationId(), token);
        String answer;
        if (question.contains("到账") || question.contains("券包") || question.contains("核销")) {
            answer = format(tools.listOrders(session), "订单", "id", "state")
                    + "\n" + format(tools.listCoupons(session), "已到账优惠券", "id", "campaign_id", "used_at");
        } else if (question.contains("结算") || question.contains("购物")) {
            answer = format(tools.listSkinPurchases(session), "皮肤结算记录", "skin_ids", "payable", "created_at");
        } else if (question.contains("订单") || question.contains("支付") || question.contains("付款")) {
            var number = Pattern.compile("\\d{10,}").matcher(question);
            answer = number.find() ? format(tools.getOrder(number.group(), session), "订单", "id", "state", "amount")
                    : format(tools.listOrders(session), "订单", "id", "state", "amount");
        } else if (question.contains("皮肤") && !question.contains("优惠") && !question.contains("规则")) {
            answer = format(tools.listSkins(session), "皮肤", "id", "name", "price", "rarity");
        } else {
            answer = format(tools.listCampaigns(session), "活动", "id", "title", "rules");
        }
        return Flux.just(new ChatController.ChatChunk("【本地工具演示 · 未配置大模型】\n"),
                new ChatController.ChatChunk(answer));
    }

    private String format(Result result, String label, String... fields) {
        if (!result.getSuccess()) return result.getErrorMsg();
        JsonNode data = json.valueToTree(result.getData());
        var lines = new ArrayList<String>();
        for (JsonNode row : data.isArray() ? data : json.createArrayNode().add(data)) {
            var text = new ArrayList<String>();
            for (String field : fields) {
                if (!row.hasNonNull(field)) continue;
                JsonNode value = row.get(field);
                if (field.equals("price") || field.equals("amount") || field.equals("payable"))
                    text.add("¥" + String.format("%.2f", value.asLong()/100.0));
                else if (field.equals("state")) text.add(switch (value.asText()) {
                    case "PENDING" -> "待支付";
                    case "PAID" -> "已支付";
                    case "CLOSED" -> "已关闭";
                    default -> value.asText();
                });
                else text.add(value.asText());
            }
            lines.add(String.join(" · ", text));
        }
        return lines.isEmpty() ? "暂无" + label : label + "\n" + String.join("\n", lines);
    }
}
