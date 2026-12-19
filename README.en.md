<div align="center">

# GameSecKill

[![中文](https://img.shields.io/badge/README-%E4%B8%AD%E6%96%87-1d624b)](README.md)
[![English](https://img.shields.io/badge/README-English-2563eb)](README.en.md)

### Flash sales for game skin vouchers

Star Ring Frontline features seven original skins, four cross-skin promotions, flash-sale vouchers, shopping cart checkout and customer support. Each voucher costs ¥9.90. Pay within 15 minutes to receive it or let the reservation expire and return to inventory.

[![Build](https://github.com/tommie-04/GameSecKill/actions/workflows/build.yml/badge.svg)](https://github.com/tommie-04/GameSecKill/actions/workflows/build.yml)
![Java](https://img.shields.io/badge/Java-17-dc682c) ![Spring_Cloud](https://img.shields.io/badge/Spring_Cloud-Gateway-419f45) ![Nacos](https://img.shields.io/badge/Nacos-Discovery-3484da) ![Redis](https://img.shields.io/badge/Redis-Lua-b92d20) ![Kafka](https://img.shields.io/badge/Kafka-Outbox-222222) ![MySQL](https://img.shields.io/badge/MySQL-8.4-236694) ![Caffeine](https://img.shields.io/badge/Caffeine-L1-926340) ![LangChain4j](https://img.shields.io/badge/LangChain4j-Qwen-4663dc) ![React](https://img.shields.io/badge/React-TypeScript-1487ac) ![JMeter](https://img.shields.io/badge/JMeter-5.6-9d294b)

[Storefront preview](#storefront-preview) · [Architecture](docs/architecture.en.md) · [Storefront spec](specs/storefront/spec.md) · [Verification](docs/storefront-verification.md) · [JMeter](perf/jmeter/README.md) · [Interview guide (Chinese)](docs/interview-roadmap.md)

</div>

## Storefront preview

**Skin catalog** · Browse seven skins, compare prices and check eligible promotions as a guest.

![Anniversary storefront and skin cards](docs/screenshots/store.jpg)

**Customer support** · A player asks about promotion 102, then checks their latest payment and voucher delivery. Qwen uses LangChain4j tools to query the campaign, order and coupon services in one conversation.

![Qwen checking the two-skin discount, payment and voucher delivery](docs/screenshots/support.jpg)

<details>
<summary>View all four offers and a cart with a ¥60 discount</summary>

![Four limited-time voucher offers](docs/screenshots/offers.jpg)

The two eligible skins cost ¥129 and ¥89. Applying the bundle voucher brings the cart total to **¥158**. The voucher costs ¥9.90 separately.

![Server-calculated cart total after applying the voucher](docs/screenshots/cart.jpg)

</details>

## Runtime architecture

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
  C -. OpenFeign quote .-> A
  A <-->|catalog.invalidate| K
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

Gateway limits requests per source. Spring AOP applies a Redis sliding window to each player and campaign via `@ClaimRateLimited`. After Lua admission, one MySQL transaction decrements stock, records the reservation and stores the outgoing event. The API returns a string ID shared by the reservation, order and voucher.

The single-game storefront exposes `GET /api/skin-campaigns`, `GET /api/skins/{skinId}` and `GET /api/skin-campaigns/{campaignId}`. The Caffeine + Redis cache handles empty results, logical expiration and asynchronous rebuilds for all three views.

## Promotions and cart

|Campaign|Condition|Discount|Allocation|
|---|---|---:|---:|
|101 Anniversary|Eligible subtotal ≥ ¥100|¥30|50|
|102 Skin pair|At least two eligible skins|¥60|30|
|103 Legendary collection|Eligible subtotal ≥ ¥300|¥100|40|
|104 Welcome offer|One eligible skin|¥20|60|

Players can reserve multiple vouchers. Each reservation has a distinct ID. The server prices the cart and validates ownership, eligible skins, subtotal and quantity. A checkout uses at most one voucher and records the purchase and redemption in a single coupon database transaction.

## Quick start

Four MySQL 8.4 containers share one Docker host. Each owns its data volume, schema and application account. [Ports and migration](docs/paid-coupon-design.md)

Install JDK 17, Maven, Node.js 22, npm and Docker Compose v2.20.2+. Run from the repository root.

```sh
./scripts/start.sh
docker compose logs -f user
```

Open the [storefront](http://127.0.0.1:8080). Each browser automatically receives its own guest session. Reserve a voucher, simulate payment, select eligible skins in the cart, calculate the discount and complete simulated checkout. Override the port with `WEB_PORT=18080 ./scripts/start.sh`.

Fresh installations load their schema and fixtures; upgrades preserve campaign IDs, orders and remaining inventory while applying the new demo offer rules. Use `docker compose stop` to retain data.

Run `./scripts/preview.sh` to start an isolated preview on port 18081 while retaining an existing deployment and its data volumes.

### Enable Qwen Function Calling

1. [Create a Beijing API key](https://bailian.console.aliyun.com/cn-beijing/model/settings/api-key) with access to `qwen-plus`. Save it in the repository root's ignored `.env` file as `DASHSCOPE_API_KEY=your_key`. Keep the key on the server.
2. Run the command for your running deployment below. Compose recreates only the support service. An empty key selects the local demo.
3. Simulate a voucher payment. In the same browser, ask “活动 102 怎么用？” and “我最近一笔券订单付款了吗？”. LangChain4j exposes `getCampaign` and `listOrders` to Qwen. The service attaches the current player's session to the business API calls. Redis stores the last 20 messages per player and conversation for 24 hours.

```sh
# Default deployment
docker compose up -d --no-deps --force-recreate support

# Isolated preview · 18081
WEB_PORT=18081 docker compose -p gskstoretest -f compose.yaml -f deploy/compose.preview.yaml up -d --no-deps --force-recreate support
```

## Repository layout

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

## Verification

Integration tests require isolated databases, Redis and Kafka. See [CI setup](.github/workflows/build.yml). Set `NACOS_SERVER_ADDR` to include the two-instance discovery test. The [measurement report](perf/jmeter/README.md) includes sample sizes, failures and raw data.
