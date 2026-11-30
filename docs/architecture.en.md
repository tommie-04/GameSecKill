# GameSecKill architecture

[中文](architecture.md) · [English](architecture.en.md) · [README](../README.en.md)

## Current system

GameSecKill targets limited-time skin coupon campaigns. The repository currently runs the TokenFlash baseline. The source, paths, and endpoints below describe the runnable version.

The build uses Java 17, Spring Boot 2.7.18, MyBatis-Plus 3.5.3.1, MySQL Connector/J 8.0.33, Spring Kafka 2.8.11, Caffeine 2.9.3, and Redisson 3.17.7. LangChain4j 1.0.1 supports the local assistant reference.

| Domain concept | Current mapping |
| --- | --- |
| Model supplier | `tb_shop`, with text, reasoning, and multimodal demo entries |
| Token pack | `tb_voucher.token_units` stores the tokens per pack. Price fields use cents. |
| Stock | MySQL stores durable inventory. Redis tracks available units for reservations. |
| Order | `tb_voucher_order` enforces one order per user and pack. HTTP returns order IDs as strings. |
| HTTP entry points | `GET /token-packs/list/{providerId}`, `POST /token-pack-orders/seckill/{id}`, `GET /token-pack-orders/{id}` |
| Session | Redis Hash → `RefreshTokenInterceptor` → `UserHolder` → `LoginInterceptor` |

The catalog displays a stock snapshot. Lua checks current availability when a user reserves a pack.

## Architecture and request flow

TokenFlash runs as one Spring Boot application. Start in a business package, then follow its controller, service and mapper. The Kafka listener runs in the same application and opens a separate MySQL transaction for each order.

```mermaid
flowchart TD
    B["Browser"] --> N["Nginx"]
    N --> UI["frontend/html/tokenflash"]
    N -->|"/api/"| M["Spring MVC"]
    M --> U["user · login and session"]
    U --> R[(Redis)]
    M --> P["tokenpack · catalog"]
    P -->|caffeine| C["Caffeine L1"]
    P -->|redis| RC["Redis catalog cache"]
    C -->|miss| RC
    RC -->|miss| D[(MySQL)]
    P -->|mysql| D
    M --> S["seckill · reservePack"]
    S --> G["FlashSaleReservations"]
    G -->|"seckill.lua"| R
    S -->|"after admission"| K["OrderEventPublisher → Kafka"]
    K -->|"broker ACK"| ID["HTTP response · order ID"]
    K --> L["OrderEventConsumer"]
    L --> T["persistReservedOrder"]
    T -->|"insert order + decrement stock"| D
    M --> Q["seckill · queryOrderStatus"]
    Q --> D
```

See the current [MVC session setup](../src/main/java/com/tokenflash/config/MvcConfig.java), [catalog cache](../src/main/java/com/tokenflash/tokenpack/service/cache/TokenPackCatalogCache.java), [flash-sale controller](../src/main/java/com/tokenflash/seckill/controller/TokenPackOrderController.java), [reservation script](../src/main/resources/lua/seckill.lua), and [Kafka consumer](../src/main/java/com/tokenflash/infrastructure/mq/OrderEventConsumer.java).

## Directory map

```text
TokenFlash/
├── pom.xml
├── gateway/                     # Planned standalone gateway and routes
├── perf/jmeter/                 # Planned JMX plans, fixtures, and run notes
├── frontend/
│   ├── app/                     # Planned React + TypeScript
│   ├── conf/nginx.conf
│   └── html/tokenflash/          # Catalog, login and assets
├── src/main/java/com/tokenflash/
│   ├── TokenFlashApplication.java
│   ├── user/                     # Login, profiles and request context
│   │   └── auth/ · controller/ · dto/ · entity/ · mapper/ · service/
│   ├── tokenpack/                # Catalog, catalog cache and sale stock
│   │   └── controller/ · entity/ · mapper/ · service/{cache,impl}/
│   ├── seckill/                  # Admission, order status and persistence
│   │   └── controller/ · entity/ · mapper/ · service/impl/
│   ├── provider/                 # Provider profiles, categories and nearby search
│   ├── community/                # Posts, follows and image uploads
│   ├── ai/                       # Local assistant, memory and tools
│   │   └── config/ · controller/ · entity/ · mapper/ · repository/ · service/ · tools/
│   ├── infrastructure/
│   │   ├── cache/                # Reusable cache strategies
│   │   ├── redis/                # Reservations, sessions, sign-ins and indexes
│   │   ├── lock/                 # Distributed locks and Redisson configuration
│   │   ├── limiter/              # Rate-limit annotations and aspect
│   │   └── mq/                   # Kafka publisher, listener and retry policy
│   ├── config/                   # MVC, MyBatis and exception handling
│   └── common/                   # API results and shared types
├── src/main/resources/
│   ├── application.yaml
│   ├── db/                       # Schema, migration and demo fixtures
│   ├── mapper/TokenPackMapper.xml
│   ├── lua/                      # Reservation, rate limiting and unlock
│   └── static/consultant.html
├── src/test/java/com/tokenflash/
├── scripts/warm-token-pack.sh
├── docs/
└── .github/workflows/build.yml
```

## GameSecKill target architecture

Today Nginx proxies `/api/` to `:8081` and drops the prefix. With Gateway in place, Nginx will forward the full `/api` path. Gateway will match the route and strip the prefix once. Run Gateway as a separate Spring Boot application, start with one backend target, and select the Spring Cloud BOM that matches the gateway's Spring Boot version.

```mermaid
flowchart TD
    UI["React + TypeScript"] --> N["Nginx"]
    J["JMeter · Catalog / claim / status"] --> N
    N -->|"Keep /api"| G["Spring Cloud Gateway"]
    G -->|"Claim route"| T["Stage 1 · Token bucket by source and route"]
    T -->|"Rate limited"| H["HTTP 429"]
    T -->|"Allowed"| W["Spring MVC · Session and identity"]
    G -->|"Catalog / status / support"| W
    W --> C["Skin and campaign catalog"]
    C --> L["Caffeine L1"]
    L -->|"miss"| R["Redis L2"]
    R -->|"miss"| D[("MySQL")]
    W --> S["Claim · Stage 2 Redis sliding window"]
    S -->|"Rate limited"| H
    S -->|"Allowed"| A["Redis Lua · Campaign / stock / one claim"]
    A -->|"Reserved"| K["Kafka issuance event"]
    K -->|"Broker ACK"| I["Return claim request ID"]
    K --> O["Issuance consumer"]
    O -->|"Insert user coupon + conditional decrement"| D
    W --> Q["Check signed-in user's claim status"]
    Q --> D
    W --> F["Support · DeepSeek / Function Calling"]
    F --> C
    F --> Q
```

- **Stage 1**. Apply the token bucket to claim routes and read the source address from trusted Nginx forwarding. If using a shared Redis bucket, include gateway rate-limit commands in total Redis operations.
- **Stage 2**. Resolve the logged-in user and limit requests by user and campaign. Lua then checks the campaign window, stock, and one-claim-per-user rule. Broker acknowledgment returns a request ID; the status shows issuance once the consumer commits it.
- **Support**. LangChain4j calls DeepSeek, with a short chat window in Redis. Read-only tools fetch campaign rules, eligible skins, and claim status scoped to the signed-in user.

### API migration

The current column lists client-facing paths. Nginx strips `/api` before the request reaches the existing controllers. The target column lists the proposed GameSecKill API.

| Capability | Current demo | GameSecKill target |
| --- | --- | --- |
| Sign in | `POST /api/user/login` | `POST /api/user/login` |
| Campaign catalog | `GET /api/token-packs/list/{providerId}` | `GET /api/skin-campaigns` |
| Claim a coupon | `POST /api/token-pack-orders/seckill/{id}` | `POST /api/skin-campaigns/{campaignId}/claims` |
| Check own claim | `GET /api/token-pack-orders/{id}` | `GET /api/coupon-claims/{claimId}` |
| Support chat | `/api/chat` (local profile) | `POST /api/support/chat` |

[Spring Cloud Gateway](https://spring.io/projects/spring-cloud-gateway/) · [Spring Boot and Spring Cloud compatibility](https://spring.io/projects/spring-cloud/)

## JMeter load test plan

Measure the existing API first. Rerun the same workload after adding Gateway, then reuse the scenarios and assertions against the game API to produce the GameSecKill report.

| Scenario | Workload and acceptance criteria |
| --- | --- |
| Catalog cache comparison | Fix the requested ID distribution, concurrency, and measurement window. Measure `mysql`, `redis`, and `caffeine` with cold and warmed runs reported separately. Record QPS, P95/P99, L1 hit rate, Redis operations, and MySQL reads. |
| Concurrent claims and persistence | Start with 100 signed-in accounts for 20 available coupons and concurrent retries from one account. Raise or disable the rate limits in this correctness run so requests reach Lua. After the consumer catches up, expect 20 user coupons, zero duplicates, and a MySQL stock decrease of 20. Use a separate high-stock run for throughput so sold-out responses do not dominate. |
| Gateway rate-limit comparison | Replay the same traffic with gateway limiting on and off and measure the backend limit as well. Record 429s per layer, traffic reaching the backend, total Redis operations, and latency. Report sold-out responses, duplicate claims, rate limits, and system errors separately. |
| Issuance latency | Submit through Nginx, extract the request ID, and poll at a fixed interval. Report both submit HTTP P95/P99 and submit-to-first-visible-issuance P95/P99. Include Kafka lag and the final write rate (issued claims divided by accepted requests). |

Run JMeter in CLI mode and record software versions, hardware, concurrency, warmup, duration, starting stock, and cache mode. The planned `perf/jmeter/` directory will contain JMX plans, fixtures, and run instructions. Retain the JTL and HTML report for each run and publish results with the inputs and inventory reconciliation. Performance figures are pending measurement.

[JMeter CLI](https://jmeter.apache.org/usermanual/get-started.html) · [JMeter HTML reports](https://jmeter.apache.org/usermanual/generating-dashboard.html)

## React full-stack plan

```mermaid
flowchart LR
    Browser -->|HTTPS| Nginx
    Nginx -->|"Static files / SPA fallback"| Web["React + TypeScript SPA"]
    Web -->|"Same-origin /api"| Nginx
    Nginx -->|"Keep /api"| Gateway["Spring Cloud Gateway"]
    Gateway -->|"Match route and strip /api"| Boot["Spring Boot MVC · :8081"]
    Boot --> Caffeine
    Boot --> Redis[(Redis)]
    Caffeine --> Redis
    Boot --> Kafka --> Consumer
    Boot --> DB[(MySQL)]
    Consumer --> DB
    Boot -. future .-> Tools["Assistant function calls"]
```

```text
frontend/
  app/                      Proposed React + TypeScript application
    src/
      api/                  HTTP client and domain endpoints
      routes/               Catalog, login, and order details
      auth/                 Sign-in session and React Context
      features/
        catalog/            Skin and campaign cards
        orders/             Claim feedback and status polling
      components/           Shared UI
    vite.config.ts
  conf/                     Nginx serves dist and sends /api to Gateway
  html/tokenflash/          Static demo during migration
src/main/                   Existing backend and migrations
```

1. Define the response types for the catalog, claim submission, and status. Keep claim request IDs as strings and distinguish issuance from unknown or pending requests.
2. Build the campaign catalog, login, and claim status pages with React, TypeScript, and React Router. Share the sign-in session through React Context and use Hooks for component and feature logic. Proxy `/api` through Vite during local development.
3. Build `frontend/app/dist/` with Vite and serve it with Nginx, using `try_files $uri $uri/ /index.html` for browser routes and a dedicated `/api/` proxy to Gateway. Verify sign-in, coupon claims, and issuance status as a single flow.
4. Keep the backend as a Spring Boot monolith with a Kafka listener. Use cache hit ratios, consumer lag, and transaction latency to guide future scaling decisions.

The React frontend, Gateway integration, and game support tools are future work. [React TypeScript guide](https://react.dev/learn/typescript) · [Vite guide](https://vite.dev/guide/) · [React Router guide](https://reactrouter.com/start/declarative/installation)
