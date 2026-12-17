package com.gameseckill;

import com.gameseckill.infrastructure.redis.RedisIdWorker;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import javax.annotation.Resource;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
class GameSecKillApplicationTests {
    @Resource
    private RedisIdWorker redisIdWorker;

    @Test
    void testIdWorker() throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Long>> tasks = java.util.Collections.nCopies(300, () -> redisIdWorker.nextId("test-claim"));
            Set<Long> ids = new HashSet<>();
            for (Future<Long> id : workers.invokeAll(tasks)) {
                ids.add(id.get());
            }
            assertEquals(tasks.size(), ids.size());
        } finally {
            workers.shutdown();
        }
    }

}
