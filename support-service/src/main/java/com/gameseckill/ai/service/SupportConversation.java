package com.gameseckill.ai.service;

import java.util.UUID;

public record SupportConversation(Long userId, UUID conversationId, String token) {
    @Override
    public String toString() {
        return userId + ":" + conversationId;
    }
}
