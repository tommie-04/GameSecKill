package com.gameseckill.coupon.controller;

import com.gameseckill.common.dto.Result;
import com.gameseckill.coupon.service.Reservations;
import com.gameseckill.user.auth.UserHolder;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class CouponController {
    private final Reservations reservations;

    @PostMapping("/skin-campaigns/{id}/claims")
    public Result claim(@PathVariable long id) {
        return reservations.reserve(id, UserHolder.getUser().getId());
    }
}
