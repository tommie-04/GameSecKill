# GameSecKill · 游戏商城皮肤优惠券秒杀系统

```mermaid
flowchart TD
  UI[React + TypeScript] --> N[Nginx] --> G[Gateway]
  G -.-> D[Nacos + LoadBalancer]
  G --> U[user-service]
  G --> A[campaign-service]
  G --> C[coupon-service]
  G --> O[order-service]
  G --> S[support-service]
  G --> R[(Redis)]
  U --> R
  A --> L[Caffeine] --> R
  C --> R
  C -->|coupon.reserved| K[Kafka] --> O
  O -->|order.paid / order.closed| K --> C
  S --> AI[阿里云百炼]
  S --> R
  S -. OpenFeign .-> A
  S -. OpenFeign .-> O
  S -. OpenFeign .-> C
  U --> UD[("mysql-user / user_db")]
  A --> AD[("mysql-campaign / campaign_db")]
  C --> CD[("mysql-coupon / coupon_db")]
  O --> OD[("mysql-order / order_db")]
```

```text
GameSecKill/
├── pom.xml
├── gateway-service/    GatewayApplication · SessionFilter
├── common/             Result · UserSessionStore · TradeEvent · Outbox
├── user-service/       UserController · UserServiceImpl
├── campaign-service/   SkinCampaignCatalogCache · CatalogEvents
├── coupon-service/     Reservations · Fulfillment · resources/lua/
├── order-service/      Orders · Settlement
├── support-service/    AiConfig · CouponSupportTools · RedisChatMemoryStore
├── frontend/           React · TypeScript · Vite · Tailwind
├── compose.yaml
├── deploy/             nginx.conf · import-claims.sql
├── scripts/            start.sh
├── perf/jmeter/        flow.jmx · verify.py · results/
├── specs/paid-coupon/  spec.md
└── docs/
```

## 接口与职责

|Service|HTTP|实现|
|---|---|---|
|Gateway|/api/**|StripPrefix · RedisRateLimiter · SessionFilter|
|user|POST /user/code, /user/login, /user/logout · GET /user/me|UserSessionStore|
|campaign|GET /skin-campaigns · GET /skins/{skinId} · GET /skin-campaigns/{campaignId}|SkinCampaignCatalogCache|
|coupon|POST /skin-campaigns/101/claims|ClaimRateLimiter → Reservations → outbox|
|order|GET /orders · POST /orders/{id}/pay|Orders → Settlement|
|coupon|GET /coupon-claims/{id} · GET /coupons · POST /coupons/{id}/redeem|Fulfillment → CouponController|
|support|POST /support/chat|SSE · LangChain4j · OpenFeign|

## 交易时序

```mermaid
sequenceDiagram
  participant P as Player
  participant C as Coupon
  participant K as Kafka
  participant O as Order
  P->>C: POST claims
  C->>C: Lua + SQL reservation + outbox
  C-->>P: reservation ID
  C->>K: coupon.reserved
  K->>O: create PENDING
  alt paid before expiry
    P->>O: POST pay
    O->>K: order.paid
    K->>C: issue once
    P->>C: redeem
  else expired
    O->>K: order.closed
    K->>C: release by reservation ID
  end
```

Gateway 使用 Spring Boot 4，业务服务沿用 Boot 2.7。各应用独立打包，Nacos 负责发现，服务通过 HTTP 和 Kafka 交互。应用默认本机固定地址，Compose 启用 discovery。请求身份由网关校验，下游用原会话恢复用户。

活动库中的 stock 是活动初始配额，券库 campaign_stock 保存剩余库存。券库与订单库各有 outbox。消费者提交数据库事务后按记录提交位点，失败每隔一秒重试三次，再投递到原主题加 .DLT。重放前先查预占 ID、订单和券的状态。

四个 MySQL 8.4 实例运行在同一台 Docker 主机，各有独立数据卷、业务库和账号。[端口与旧库迁移](paid-coupon-design.md)

## 活动目录与客服

星环前线单游戏商城按 `skin_id` 聚合皮肤活动，`skin_campaign.id` 唯一标识一次优惠券活动。同一皮肤可关联多条活动，首页查全部，皮肤详情查该皮肤的活动，活动详情按主键查询。三种请求分别使用 `gameseckill:cache:campaigns:v3:list`、`v3:skin:{skinId}`、`v3:campaign:{campaignId}`（后两者带相同前缀）。

启动时预热总目录。Caffeine 写入满 5 秒后由访问触发刷新，10 分钟硬过期。Redis 正常数据逻辑有效期 10 分钟，空列表 10 秒，物理 TTL 额外增加 15 至 45 秒。逻辑过期后先返回旧值，抢到 10 秒刷新锁的实例异步查库，Lua 核对锁归属及原值后回填。冷缓存使用同一互斥锁，未抢到锁的请求短暂等待后重读。规则更新时清除总目录、皮肤详情及活动详情的两层缓存及刷新锁，通过 Redis Pub/Sub 通知其他实例。

LangChain4j 通过百炼兼容接口流式调用通义千问，三个只读工具用 OpenFeign 查询活动、本人订单和券包。Redis 按玩家与会话隔离，最多保留 20 条消息，最后写入一天后到期。
