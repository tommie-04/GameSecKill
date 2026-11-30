# Gateway

独立 Spring Boot / Spring Cloud Gateway 入口。第一阶段向现有业务服务转发登录、目录、抢券、到账四组 API，抢券使用来源令牌桶，后端按用户与活动执行 Redis 滑动窗口。后续按实测读写负载决定是否独立部署目录服务。

Standalone gateway for routing and source-based token buckets. Start with the existing business service as a fixed upstream. Select the Spring Cloud BOM for the gateway’s own Spring Boot version.
