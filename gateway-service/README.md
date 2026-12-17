# Block 1A · 一次抢券请求如何经过 Gateway

Spring Boot 负责启动和配置应用。Spring Cloud 提供分布式应用组件，项目先使用其中的 Gateway 做 API 路由和入口限流。网关是独立的 WebFlux 应用，业务后端沿用 Spring MVC。两者通过 HTTP 通信，各自管理依赖版本。

## 从浏览器跟到 Controller

```mermaid
sequenceDiagram
    participant P as 玩家
    participant N as Nginx 8080
    participant G as Gateway 8082
    participant B as Spring MVC 8081
    participant R as Redis
    P->>N: POST /api/skin-campaigns/101/claims
    N->>G: 保留路径，覆盖 X-Real-IP
    G->>G: 匹配 Method 和 Path，去掉 /api
    G->>R: 按抢券路由和 IP 取令牌
    alt 无令牌
        G-->>N: 429 空响应
    else 有令牌
        G->>B: POST /skin-campaigns/101/claims + Authorization
        B->>B: 恢复会话，未登录返回 401
        B->>R: 按玩家和活动检查滑动窗口
        alt 超过频率
            B-->>G: 429 JSON
        else 允许抢券
            B->>R: Lua 判断时间、库存和一人一券
            B-->>G: 返回业务结果，成功时携带领取编号
        end
    end
```

从 [Nginx 配置](../frontend/conf/nginx.conf) 开始，对照 [路由配置](backend/src/main/resources/application.yml) 和 [来源解析](backend/src/main/java/com/gameseckill/gateway-service/GatewayApplication.java)。

| 概念 | 在这条请求中做什么 |
| --- | --- |
| Route | 一条转发规则，包含 ID、目标 URI、匹配条件和过滤器。当前五条路由都指向同一个后端。 |
| Predicate | 判断请求是否匹配。抢券要求 POST 和路径同时命中。GET 活动列表走另一条路由。 |
| Filter | 对匹配的请求执行操作。所有路由使用 StripPrefix=1，只有抢券路由使用 RequestRateLimiter。 |
| KeyResolver | 生成限流键中的来源部分。Nginx 用连接对端地址覆盖 X-Real-IP，网关仅监听回环地址。本地直连且无该头时使用连接地址。 |
| RedisRateLimiter | Redis 保存各桶的令牌余量和时间。默认每秒补 5 枚，最多 20 枚，每次消耗 1 枚。满桶时可承接短时突发。 |

## 面试时怎么讲

**为什么有 Nginx 还用 Gateway？** Nginx 已经可以反向代理和限流。这里让它提供静态页面并确定来源 IP，把 API 路由和 Redis 共享限流策略放在 Java 网关。以后接服务发现时可以从固定地址切换到服务名。代价是多一次网络转发和一个需要监控的进程。

**入口已经限流，业务层为什么还要做？** 入口看到的是来源 IP，同一校园网可能有很多玩家共用一个出口。登录后才可以按玩家和活动精确计数。当前后端默认每人每活动 10 秒最多 8 次。两者都只控制频率，最终能否领券由库存和领取资格决定。

**为什么是 5 和 20？** 这是一组便于本地演示的初始值。同一 IP 抢不同活动共享一个桶。后续用 JMeter 分别模拟共享出口和多来源流量，记录后端吞吐、P99 和误限比例，再调整。按 IP 限速无法限制所有来源的总流量。

**怎么判断 429 在哪一层产生？** 本版网关拒绝时返回空响应，业务层返回带“抢券请求过于频繁”的 JSON。结合后端是否收到请求定位。重复领取属于业务拒绝，本版返回 HTTP 200 和 success=false。

**现在做到哪一步？** 登录校验保留在 [MVC 拦截器](../backend/src/main/java/com/gameseckill/config/MvcConfig.java)。固定上游，未引入 Nacos 或负载均衡。演示请走 8080，直连后端会绕过网关。仅在本机信任代理头，部署到其他网络前需要限制直连。付费订单由[后续设计](../docs/paid-coupon-design.md)覆盖。

## 运行与验证

在仓库根目录按 [启动说明](../README.md#快速开始) 准备环境。网关沿用 REDIS_HOST、REDIS_PORT、REDIS_DATABASE 和 REDIS_PASSWORD。独立测试需要可用 Redis，测试内启动模拟上游。GATEWAY_PORT 默认 8082，BACKEND_URI 默认 http://127.0.0.1:8081。修改网关端口需同步 Nginx。

运行[路由测试](backend/src/test/java/com/gameseckill/gateway-service/GatewayRoutesTest.java)，启动网关。完整链路启动后，可在另一个终端访问活动。

```bash
mvn -f gateway-service/pom.xml verify
java -jar gateway-service/target/gateway-service-0.0.1-SNAPSHOT.jar
```

```bash
curl -i 'http://127.0.0.1:8080/api/skin-campaigns?gameId=1'
```

本地隔离环境验证记录（2026-12-14）

- 3 项网关测试通过，覆盖路径、请求体、查询参数、身份头、来源分桶和流式响应。客服测试用模拟上游先发第一段，客户端收到后才放行第二段。
- 真实 Nginx、Gateway、业务后端、Redis、Kafka 和 MySQL 联调。未登录抢券返回 401。登录后活动 101 成功发券，查询得到 ISSUED。连续重试并改变客户端提交的来源头，观察到两层 429，活动查询继续成功。
- [演示数据](../backend/src/main/resources/db/skin-campaign-demo.sql)中三个活动初始库存为 50、30、40。测试结束为 49、30、40，活动 101 只有一张券。这是功能验证，吞吐和延迟留待压测。

## 用 SQL 看业务结果

本阶段没有新增 MySQL 表。现有 [schema.sql](../backend/src/main/resources/db/schema.sql) 包含以下五张表。

| 表 | 内容 |
| --- | --- |
| tb_user | 登录账号、用户 ID、昵称 |
| tb_user_info | 可选个人资料、积分、等级 |
| skin_campaign | 游戏、皮肤、活动规则、优惠面值（分） |
| campaign_stock | 活动 ID、持久库存、起止时间 |
| coupon_claim | 领取编号、玩家、活动、到账时间，玩家与活动联合唯一 |

在已初始化的本地 gameseckill 库中运行以下只读 SQL，查看每场活动的库存和实际到账量。

```sql
SHOW TABLES;
SHOW CREATE TABLE coupon_claim;
SELECT c.id, c.title, s.stock, COUNT(q.id) AS issued
FROM skin_campaign c
JOIN campaign_stock s ON s.campaign_id = c.id
LEFT JOIN coupon_claim q ON q.campaign_id = c.id
GROUP BY c.id, c.title, s.stock
ORDER BY c.id;
```
