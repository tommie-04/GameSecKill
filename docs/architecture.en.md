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
  S --> AI[DeepSeek]
  S --> R
  S -. OpenFeign .-> A
  S -. OpenFeign .-> O
  S -. OpenFeign .-> C
  U --> UD[(user_db)]
  A --> AD[(campaign_db)]
  C --> CD[(coupon_db)]
  O --> OD[(order_db)]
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
├── deploy/             init.sql · nginx.conf
├── scripts/            start.sh
├── perf/jmeter/        flow.jmx · verify.sql · results/
├── specs/paid-coupon/  spec.md
└── docs/
```

## API ownership

|Service|HTTP|Implementation|
|---|---|---|
|Gateway|/api/**|StripPrefix · RedisRateLimiter · SessionFilter|
|user|POST /user/code, /user/login, /user/logout · GET /user/me|UserSessionStore|
|campaign|GET /skin-campaigns?gameId=1|SkinCampaignCatalogCache|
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

The demo starts with fresh databases. [Import previous free claims](../deploy/import-claims.sql) from the original gameseckill schema on the same MySQL instance before starting services. Use empty target schemas without demo rows and a clean Redis namespace.
