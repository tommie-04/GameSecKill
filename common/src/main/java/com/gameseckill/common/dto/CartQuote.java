package com.gameseckill.common.dto;

import java.util.List;

public record CartQuote(List<Line> lines, long subtotal, long discount, long payable) {
    public record Line(long skinId, String name, long price) {}
    public record Request(List<Long> skinIds, Long campaignId) {}
}
