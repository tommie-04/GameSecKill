# GameSecKill · Flash sales for game skin vouchers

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
  S --> AI[Alibaba Cloud Model Studio]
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

## API ownership

|Service|HTTP|Implementation|
|---|---|---|
|Gateway|/api/**|StripPrefix · RedisRateLimiter · SessionFilter|
|user|POST /user/code, /user/login, /user/logout · GET /user/me|UserSessionStore|
|campaign|GET /skin-campaigns · GET /skins/{skinId} · GET /skin-campaigns/{campaignId}|SkinCampaignCatalogCache|
|coupon|POST /skin-campaigns/101/claims|ClaimRateLimiter → Reservations → outbox|
|order|GET /orders · POST /orders/{id}/pay|Orders → Settlement|
|coupon|GET /coupon-claims/{id} · GET /coupons · POST /coupons/{id}/redeem|Fulfillment → CouponController|
|support|POST /support/chat|SSE · LangChain4j · OpenFeign|

## Transaction flow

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

Gateway runs Boot 4 and business services run Boot 2.7. Applications are packaged independently and exchange HTTP requests and Kafka records. Compose enables discovery. Local standalone mode uses fixed endpoints. The gateway verifies the session and downstream services load the user from the same session.

Catalog stock is the initial allocation. The coupon database holds remaining stock. Each transactional service owns its outbox. Record offsets follow successful processing. Three retries at one-second intervals precede delivery to the original topic with a .DLT suffix. Check the reservation, order and voucher before replay.

Four MySQL 8.4 containers share one Docker host. Each owns its data volume, schema and application account. [Ports and migration](paid-coupon-design.md)

## Catalog reads and customer support

The single-game storefront groups voucher campaigns by `skin_id`. Each campaign has its own primary key. The catalog, skin details and campaign details use independent Redis keys under `gameseckill:cache:campaigns:v3:` (`list`, `skin:{skinId}`, `campaign:{campaignId}`). One skin can have multiple campaigns.

Caffeine warms the global listing and refreshes on access after 5 seconds. Redis stores normal data with a 10-minute refresh deadline (10 seconds for empty results) and an extra 15–45 seconds of physical TTL. A stale hit returns immediately. One instance acquires a 10-second lease and refreshes asynchronously. Cold misses use the same lease and reread after a short wait. Lua checks ownership and the previous entry before publishing. Rule changes evict the catalog, skin and campaign entries and their refresh locks, then notify peers via Redis Pub/Sub.

LangChain4j streams responses from Alibaba Cloud Model Studio. The three read-only tools query campaigns, orders and vouchers through OpenFeign. Redis retains up to 20 messages per player and conversation for one day after the last write.
