package com.gameseckill;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.retry.annotation.EnableRetry;

@MapperScan({"com.gameseckill.campaign.mapper", "com.gameseckill.seckill.mapper", "com.gameseckill.user.mapper"})
@EnableRetry
@EnableKafka
@SpringBootApplication
public class GameSecKillApplication {

    public static void main(String[] args) {
        SpringApplication.run(GameSecKillApplication.class, args);
    }

}
