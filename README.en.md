<div align="center">

# GameSecKill

[![中文](https://img.shields.io/badge/README-%E4%B8%AD%E6%96%87-1d624b)](README.md)
[![English](https://img.shields.io/badge/README-English-2563eb)](README.en.md)

### Flash sales for game skin vouchers

Reserve a ¥100 skin voucher for ¥9.90. Pay within 15 minutes to receive it or let the reservation expire and return to inventory.

[![Build](https://github.com/tommie-04/GameSecKill/actions/workflows/build.yml/badge.svg)](https://github.com/tommie-04/GameSecKill/actions/workflows/build.yml)
![Java](https://img.shields.io/badge/Java-17-dc682c) ![Spring_Cloud](https://img.shields.io/badge/Spring_Cloud-Gateway-419f45) ![Nacos](https://img.shields.io/badge/Nacos-Discovery-3484da) ![Redis](https://img.shields.io/badge/Redis-Lua-b92d20) ![Kafka](https://img.shields.io/badge/Kafka-Outbox-222222) ![MySQL](https://img.shields.io/badge/MySQL-8.4-236694) ![Caffeine](https://img.shields.io/badge/Caffeine-L1-926340) ![LangChain4j](https://img.shields.io/badge/LangChain4j-Qwen-4663dc) ![React](https://img.shields.io/badge/React-TypeScript-1487ac) ![JMeter](https://img.shields.io/badge/JMeter-5.6-9d294b)

[Architecture](docs/architecture.en.md) · [Spec](specs/paid-coupon/spec.md) · [JMeter](perf/jmeter/README.md) · [Interview guide (Chinese)](docs/interview-roadmap.md)

</div>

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

## Quick start

Four MySQL 8.4 containers share one Docker host. Each owns its data volume, schema and application account. [Ports and migration](docs/paid-coupon-design.md)

Install JDK 17, Maven, Node.js 22, npm and Docker Compose v2.20.2+. Run from the repository root.

```sh
./scripts/start.sh
docker compose logs -f user
```

Open the [storefront](http://127.0.0.1:8080), enter an 11-digit test phone number starting with 138 and request a code. Read it from the user service log. Reserve a voucher, open orders, simulate payment and redeem from the wallet. Override the port with `WEB_PORT=18080 ./scripts/start.sh`.

Set `DASHSCOPE_API_KEY` before startup to enable optional support. Defaults to `qwen-plus` on the Beijing endpoint. Override with `AI_MODEL_NAME` and `AI_BASE_URL`. Memory is scoped to the player and conversation. Schema and fixtures load on first startup. Use `docker compose stop` to retain data.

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
