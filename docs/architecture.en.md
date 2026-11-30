# GameSecKill architecture

[中文](architecture.md) · [English](architecture.en.md) · [README](../README.en.md)

## Current architecture

GameSecKill is a Spring Boot application organized by domain. Nginx serves the static storefront and proxies `/api/` to `:8081`. The campaign catalog supports direct MySQL reads, a Redis cache with MySQL fallback, and a Caffeine + Redis two-level cache. Redis Lua checks flash-sale eligibility and live inventory.

| Data | Responsibility |
| --- | --- |
| `skin_campaign` | Campaign title, game, eligible skin, and coupon rules |
| `campaign_stock` | Sale window and durable MySQL inventory |
| `coupon_claim` | Player claims with a business-unique user/campaign pair |
| Redis | Login sessions, catalog cache, sliding window, reservations, and short chat history |

```mermaid
flowchart TD
    B["Player"] --> N["Nginx"]
    N --> U["Static storefront"]
    N -->|"/api/"| S["Spring MVC"]
    S --> L["Login and sessions"]
    L --> R[("Redis")]
    S --> C["Campaign catalog"]
    C -->|"Two-level mode"| A["Caffeine L1"]
    A -->|"Miss"| E["Redis L2"]
    C -->|"Redis mode"| E
    C -->|"MySQL mode"| M[("MySQL")]
    E -->|"Miss"| M
    S --> P["Claim · player and campaign sliding window"]
    P -->|"Allowed"| T["Redis Lua · Window / stock / one claim"]
    T -->|"Reserved"| K["Kafka issuance event"]
    K -->|"Broker ACK"| I["Return claim request ID"]
    K --> F["Issuance consumer"]
    F -->|"Insert claim and conditionally decrement stock"| M
    S --> Q["Check the signed-in player's claim"]
    Q --> M
    S --> H["Optional support · DeepSeek / Function Calling"]
    H --> C
    H --> Q
```

### API

These are the public Nginx paths. The controllers receive them with the `/api` prefix stripped.

| Capability | Route |
| --- | --- |
| Sign in | `POST /api/user/login` |
| Browse campaigns | `GET /api/skin-campaigns` with optional `gameId` |
| Claim a coupon | `POST /api/skin-campaigns/{campaignId}/claims` |
| Check own claim | `GET /api/coupon-claims/{claimId}` |
| Support chat | `POST /api/support/chat` with the local `consultant-local` profile |

The Redis sliding window limits a signed-in player to eight requests per campaign per ten seconds by default and returns HTTP 429 when exceeded. Lua checks the sale window, stock, and one-claim-per-player rule and reserves inventory in one operation. The API returns a string request ID after Kafka acknowledges the event. Issuance appears when the consumer commits its MySQL transaction.

Enable `consultant-local` and set `AI_API_KEY` to use the assistant. It accepts JSON with a `message` and optional UUID `conversationId`, then streams UTF-8 text. Redis scopes the 20-message window by user and conversation ID with a 24-hour TTL. Read-only tools fetch campaign rules, eligible skins, and the signed-in player's claim status.

## Directory map

```text
GameSecKill/
├── frontend/
│   ├── conf/nginx.conf          Nginx static content and API proxy
│   └── html/gameseckill/        Campaigns, login, and claim pages
├── src/main/java/com/gameseckill/
│   ├── GameSecKillApplication.java
│   ├── campaign/              Skin campaign catalog, stock, and cache
│   ├── seckill/                Claims, status, and issuance transaction
│   ├── user/                   Login, profiles, and request context
│   ├── ai/                     Support assistant, tools, and memory
│   ├── infrastructure/        Redis, Lua, Kafka, and rate limits
│   └── config/                MVC, MyBatis, and exception handling
├── src/main/resources/
│   ├── application.yaml
│   ├── db/                      Schema and demo campaigns
│   ├── mapper/                  Campaign catalog SQL
│   └── lua/                     Claim admission and rate limiting
├── src/test/java/com/gameseckill/
├── scripts/warm-skin-campaign.sh
├── .github/workflows/build.yml
└── docs/
```

Follow the [campaign controller](../src/main/java/com/gameseckill/campaign/controller/SkinCampaignController.java), [catalog cache](../src/main/java/com/gameseckill/campaign/service/cache/SkinCampaignCatalogCache.java), [claim controller](../src/main/java/com/gameseckill/seckill/controller/CouponClaimController.java), [reservation script](../src/main/resources/lua/seckill.lua), and [Kafka consumer](../src/main/java/com/gameseckill/infrastructure/mq/ClaimEventConsumer.java) for the full request path.

## Gateway and frontend plan

Keep the API above. After Gateway is deployed, Nginx will forward the full `/api` path so the gateway can match the route and strip the prefix. A gateway token bucket limits by source and route. The service sliding window still limits by signed-in player and campaign. If the gateway uses Redis for shared buckets, capture Redis operations from both layers during load tests.

```mermaid
flowchart LR
    B["React + TypeScript"] --> N["Nginx"]
    J["JMeter"] --> N
    N --> G["Gateway · Routing / source token bucket"]
    G --> S["Spring Boot"]
    S --> C["Catalog / status / support"]
    S --> L["Claim · Player and campaign sliding window"]
    L --> R["Redis Lua · One claim / reservation"]
    R --> K["Kafka · Async issuance"]
    K --> M[("MySQL")]
```

| Planned path | Purpose |
| --- | --- |
| `frontend/app/` | React + TypeScript catalog, sign-in, and claims |
| `gateway/` | Standalone gateway, routes, and token bucket |
| `perf/jmeter/` | JMX plans, test accounts, and run instructions |

[Spring Cloud Gateway](https://spring.io/projects/spring-cloud-gateway/) · [Spring Boot and Spring Cloud compatibility](https://spring.io/projects/spring-cloud/)

## JMeter load test plan

Measure the current GameSecKill API, then replay the same traffic after adding Gateway.

| Scenario | Workload and acceptance criteria |
| --- | --- |
| Catalog cache comparison | Fix the campaign ID distribution, concurrency, and measurement window. Report cold and warmed runs for `mysql`, `redis`, and `caffeine`; record QPS, P95/P99, L1 hit rate, Redis operations, and MySQL reads. |
| Concurrent claim correctness | Start with 100 signed-in accounts and 20 coupons, and issue concurrent retries from one account. Once the consumer catches up, expect 20 player coupons, zero duplicates, and a stock decrement of 20. Use a distinct high-stock run for steady-state throughput. |
| Rate-limit comparison | Use the same traffic distribution to compare backend traffic, 429s, Redis operations, and latency with and without the gateway limit. Report sold-out, duplicate, rate-limited, and system-error responses separately. |
| Issuance latency | Extract the request ID and poll at a fixed interval. Report submit HTTP P95/P99 and submit-to-visible-issuance P95/P99 separately. Record Kafka lag and the percentage of accepted claims issued. |

Run JMeter in CLI mode. Record software versions, hardware, concurrency, warmup, duration, and starting stock. Retain the JTL, HTML report, and MySQL reconciliation output. Publish measured results with their test conditions. [JMeter CLI](https://jmeter.apache.org/usermanual/get-started.html) · [JMeter HTML reports](https://jmeter.apache.org/usermanual/generating-dashboard.html)

First deploy Gateway and the existing issuance service separately, with a fixed upstream URI. Match the Spring Cloud BOM to the gateway’s own Spring Boot version. Use observed catalog load to decide whether to extract catalog reads.
