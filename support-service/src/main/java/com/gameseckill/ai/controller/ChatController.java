package com.gameseckill.ai.controller;

import com.gameseckill.ai.service.ConsultantService;
import com.gameseckill.ai.service.SupportConversation;
import com.gameseckill.user.auth.UserHolder;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Profile("consultant-local")
@RestController
public class ChatController {

    private final ConsultantService consultantService;

    public ChatController(ConsultantService consultantService) {
        this.consultantService = consultantService;
    }

    @PostMapping(value = "/support/chat", produces = "text/event-stream")
    public ResponseEntity<Flux<ChatChunk>> chat(@RequestBody ChatRequest request, @org.springframework.web.bind.annotation.RequestHeader("Authorization") String token) {
        String message = request.message();
        if (request.conversationId() == null || message == null || message.isBlank() || message.length() > 2000) {
            return ResponseEntity.badRequest().body(Flux.just(new ChatChunk("请输入 1 至 2000 字的客服问题")));
        }

        SupportConversation conversation =
                new SupportConversation(UserHolder.getUser().getId(), request.conversationId(), token);
        return ResponseEntity.ok(consultantService.chat(conversation, message).map(ChatChunk::new));
    }

    public record ChatChunk(String text) {}

    public record ChatRequest(UUID conversationId, String message) {
    }
}
