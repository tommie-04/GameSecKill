package com.gameseckill;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@org.springframework.cloud.openfeign.EnableFeignClients
@org.springframework.context.annotation.Import(com.gameseckill.events.Outbox.class)
@org.springframework.scheduling.annotation.EnableScheduling
public class CouponApplication {
    public static void main(String[] args) {
        SpringApplication.run(CouponApplication.class, args);
    }
}
