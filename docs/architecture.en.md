# GameSecKill architecture

[中文](architecture.md) · [English](architecture.en.md) · [README](../README.en.md)

## Current architecture

GameSecKill is a Spring Boot application organized by domain. Nginx serves the static storefront and proxies `/api/` to Gateway on port 8082, which strips the prefix and forwards to port 8081. The campaign catalog supports direct MySQL reads, a Redis cache with MySQL fallback, and a Caffeine + Redis two-level cache. Redis Lua checks flash-sale eligibility and live inventory.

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
    N -->|"/api/"| GW["Gateway :8082"] --> S["Spring MVC :8081"]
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

The map lists Git-tracked files. Descriptions reflect the current code; JMeter placeholders are marked as scaffolds.

### Repository, resources, and tests

```text
GameSecKill/
├── .github/  GitHub automation
│   └── workflows/  CI workflow directory
│       └── build.yml  Starts MySQL, Redis, and Kafka, loads fixtures, and runs Maven verify
├── .gitignore  Excludes build output, IDE files, logs, and local config
├── README.en.md  English overview and quick start
├── README.md  Chinese overview and quick start
├── docs/  Architecture and study documentation
│   ├── architecture.en.md  English architecture, APIs, paths, and roadmap
│   ├── architecture.md  Chinese architecture, APIs, paths, and roadmap
│   ├── interview-roadmap.md  Milestones, acceptance checks, and interview prompts
│   └── learning-guide.md  Topic-based study and interview notes
├── frontend/  Current static storefront and Nginx config
│   ├── conf/  Nginx deployment configuration
│   │   ├── mime.types  Extension-to-media-type mappings loaded by Nginx
│   │   └── nginx.conf  Serves the storefront on 8080 and proxies /api/ to 8082 with the prefix
│   └── html/  Static files served by Nginx
│       └── gameseckill/  Storefront document root
│           ├── assets/  Storefront scripts, styles, and images
│           │   ├── night-duelist.jpg  Storefront hero image
│           │   ├── store.css  Storefront layout and responsive styles
│           │   └── store.js  Calls backend APIs for sessions, campaigns, claims, status, and streaming chat
│           └── index.html  Campaign, sign-in, claim status, and chat interface
├── gateway-service/  Spring Cloud Gateway
│   ├── README.md  Block 1A
│   ├── pom.xml  Spring Boot + Spring Cloud BOM
│   └── src/
│       ├── main/  GatewayApplication.java + application.yml
│       └── test/  GatewayRoutesTest.java
├── perf/  Performance verification assets
│   └── jmeter/  Scaffold for load test plans and fixtures
│       ├── README.md  JMeter directory conventions and metrics
│       ├── fixtures/  Reserved for test accounts and inventory fixtures
│       │   └── .gitkeep  Keeps the empty fixtures directory tracked
│       └── plans/  Reserved for JMX test plans
│           └── .gitkeep  Keeps the empty plans directory tracked
├── pom.xml  Maven dependencies, Java version, and Spring Boot packaging
├── scripts/  Local operational scripts
│   └── warm-skin-campaign.sh  Reads sale windows and stock from MySQL and initializes Redis flash-sale keys
└── src/  Maven sources and tests
    ├── main/  Application sources and runtime resources
    │   ├── resources/  Runtime configuration, SQL, Lua, and support prompt
    │   │   ├── application-consultant-local.yaml  Binds the backend to loopback in the local support profile
    │   │   ├── application.yaml  Server port, service connections, cache, rate limits, and support settings
    │   │   ├── db/  MySQL initialization assets
    │   │   │   ├── schema.sql  Creates user, campaign, stock, and claim tables and the business unique constraint
    │   │   │   └── skin-campaign-demo.sql  Seeds demo campaigns and inventory
    │   │   ├── lua/  Business scripts executed in Redis
    │   │   │   ├── limiter.lua  Maintains the sliding window and checks the request limit
    │   │   │   └── seckill.lua  Atomically checks the sale window, stock, and duplicate claims before reserving stock
    │   │   ├── mapper/  Custom MyBatis SQL
    │   │   │   └── SkinCampaignMapper.xml  Joins campaigns and stock and supports filtering by game
    │   │   └── system.txt  Support system prompt for tool use and response scope
    │   └── java/com/gameseckill/  Java root package, expanded below
    └── test/java/com/gameseckill/  Application test package
        ├── GameSecKillApplicationTests.java  Verifies Redis-backed IDs remain unique under concurrency
        ├── NormalTest.java  Demonstrates bitmap-based streak counting
        └── seckill/  Claim integration tests
            └── CouponClaimFlowTest.java  Covers catalog, auth, rate limits, Kafka issuance, duplicate delivery, and owner-scoped status
```

### Java packages and entry points

```text
backend/src/main/java/com/gameseckill/
├── GameSecKillApplication.java  Starts Spring Boot, scans mappers, and enables Kafka and retry support
├── ai/  Optional DeepSeek support assistant
│   ├── config/  Module configuration
│   │   ├── AiConfig.java  Wires the streaming model, LangChain4j tools, and Redis memory
│   │   └── DeepSeekHttpClientBuilder.java  Disables thinking on direct DeepSeek streaming requests for tool continuation
│   ├── controller/  HTTP entry points
│   │   └── ChatController.java  Handles chat requests, captures identity, and streams text
│   ├── repository/  Persistence adapter
│   │   └── RedisChatMemoryStore.java  Reads and writes expiring Redis chat history
│   ├── service/  Service contracts
│   │   ├── ConsultantService.java  Support service interface implemented by LangChain4j
│   │   └── SupportConversation.java  Combines user ID and conversation UUID to isolate chats
│   └── tools/  Model tools
│       └── CouponSupportTools.java  Exposes read-only model tools using catalog and owner-scoped claim services
├── campaign/  Campaign catalog, stock persistence, and caching
│   ├── controller/  HTTP entry points
│   │   └── SkinCampaignController.java  Exposes the public catalog endpoint with optional gameId
│   ├── entity/  Persistence and business entities
│   │   ├── FlashSaleStock.java  Maps durable stock and sale window
│   │   └── SkinCampaign.java  Campaign record with display stock and sale window in query results
│   ├── mapper/  MyBatis-Plus data access interfaces
│   │   ├── FlashSaleStockMapper.java  Accesses campaign_stock
│   │   └── SkinCampaignMapper.java  Declares catalog queries; list SQL is in XML
│   └── service/  Service contracts
│       ├── IFlashSaleStockService.java  Durable inventory service contract
│       ├── ISkinCampaignService.java  Campaign listing and creation contract
│       ├── cache/  Catalog cache read path
│       │   └── SkinCampaignCatalogCache.java  Selects the MySQL, Redis, or Caffeine plus Redis read path
│       └── impl/  Service implementations
│           ├── FlashSaleStockServiceImpl.java  Provides stock updates used by the issuance transaction
│           └── SkinCampaignServiceImpl.java  Reads through the catalog cache and creates campaigns with stock in a transaction
├── common/  Shared responses and constants
│   ├── SystemConstants.java  Defines the generated nickname prefix
│   └── dto/  Request and response objects
│       └── Result.java  Wraps API success, data, and errors
├── config/  Shared Spring Web and data-access configuration
│   ├── MvcConfig.java  Registers session restoration and login checks and configures public routes
│   ├── MybatisConfig.java  Registers the MyBatis-Plus pagination interceptor
│   └── WebExceptionAdvice.java  Maps rate limits to 429 and handles runtime errors
├── infrastructure/  Shared infrastructure
│   ├── cache/  Cache configuration binding
│   │   └── SkinCampaignCacheProperties.java  Binds catalog cache mode, refresh, and expiration settings
│   ├── limiter/  Claim sliding-window rate limiting
│   │   ├── ClaimRateLimiter.java  Keys the limit by player and campaign and runs limiter.lua
│   │   └── exception/  Rate-limit exception types
│   │       └── RateLimitException.java  Mapped to HTTP 429 by exception advice
│   ├── mq/  Kafka publishing, consumption, and error handling
│   │   ├── ClaimEventConsumer.java  Receives claim events and invokes the MySQL issuance transaction
│   │   ├── ClaimEventPublisher.java  Publishes claim events and waits for broker acknowledgment
│   │   └── KafkaConfig.java  Configures backoff and retries for consumer failures
│   └── redis/  Redis adapters
│       ├── FlashSaleReservations.java  Loads seckill.lua and passes sale-window, stock, and claimed-user keys
│       ├── RedisConstants.java  Centralizes Redis key prefixes and session TTLs
│       ├── RedisIdWorker.java  Generates claim IDs with time and a Redis sequence
│       ├── SignInCalendar.java  Tracks check-ins and streaks with a Redis bitmap
│       └── UserSessionStore.java  Stores verification codes and creates, restores, and renews sessions
├── seckill/  Claim submission, issuance, and status
│   ├── controller/  HTTP entry points
│   │   └── CouponClaimController.java  Handles claim submission and status requests
│   ├── entity/  Persistence and business entities
│   │   └── CouponClaim.java  Claim record also used as the Kafka payload
│   ├── mapper/  MyBatis-Plus data access interfaces
│   │   └── CouponClaimMapper.java  Reads and writes coupon_claim
│   └── service/  Service contracts
│       ├── ICouponClaimService.java  Contract for submission, status, and consumer issuance
│       └── impl/  Service implementations
│           └── CouponClaimServiceImpl.java  Coordinates rate limiting, Lua reservation, and Kafka publishing; owns issuance and status
└── user/  Login, profiles, and check-ins
    ├── auth/  Input validation and per-request identity
    │   ├── LoginInterceptor.java  Protects authenticated routes and returns 401 when signed out
    │   ├── PasswordEncoder.java  Password hashing and matching helper; current login uses a verification code
    │   ├── RefreshTokenInterceptor.java  Restores and renews the Redis session and clears request identity
    │   ├── RegexPatterns.java  Defines input-format patterns such as phone validation
    │   ├── RegexUtils.java  Provides helpers for phone, email, and code validation
    │   └── UserHolder.java  Stores request identity in a ThreadLocal
    ├── controller/  HTTP entry points
    │   └── UserController.java  Handles /user endpoints for codes, login, profiles, and check-ins
    ├── dto/  Request and response objects
    │   ├── LoginFormDTO.java  Login request fields
    │   └── UserDTO.java  User summary stored in sessions and exposed to callers
    ├── entity/  Persistence and business entities
    │   ├── User.java  Maps account data in tb_user
    │   └── UserInfo.java  Maps profile data in tb_user_info
    ├── mapper/  MyBatis-Plus data access interfaces
    │   ├── UserInfoMapper.java  Accesses the profile table
    │   └── UserMapper.java  Accesses the account table
    └── service/  Service contracts
        ├── IUserInfoService.java  User profile service contract
        ├── IUserService.java  Contract for verification, login, and check-ins
        └── impl/  Service implementations
            ├── UserInfoServiceImpl.java  Provides persistence operations for profile data
            └── UserServiceImpl.java  Validates codes, finds or creates accounts, saves sessions, and handles check-ins
```

Start with [store.js](../frontend/html/gameseckill/assets/store.js) for browser behavior. For catalog reads, follow [SkinCampaignController](../backend/src/main/java/com/gameseckill/campaign/controller/SkinCampaignController.java) → `SkinCampaignServiceImpl` → [SkinCampaignCatalogCache](../backend/src/main/java/com/gameseckill/campaign/service/cache/SkinCampaignCatalogCache.java). [CouponClaimController](../backend/src/main/java/com/gameseckill/seckill/controller/CouponClaimController.java) calls `CouponClaimServiceImpl`, which uses the [Lua reservation script](../backend/src/main/resources/lua/seckill.lua) before publishing to Kafka. [ClaimEventConsumer](../backend/src/main/java/com/gameseckill/infrastructure/mq/ClaimEventConsumer.java) calls the same service's issuance transaction.

## Gateway and frontend plan


Keep the API above. Nginx forwards the full `/api` path so the gateway can match the route and strip the prefix. A gateway token bucket limits by source and route. The service sliding window still limits by signed-in player and campaign. The gateway uses Redis for shared buckets. Capture Redis operations from both layers during load tests.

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
| `gateway-service/` | Standalone gateway, routes, and token bucket |
| `perf/jmeter/` | JMX plans, test accounts, and run instructions |

[Spring Cloud Gateway](https://spring.io/projects/spring-cloud-gateway-service/) · [Spring Boot and Spring Cloud compatibility](https://spring.io/projects/spring-cloud/)

## JMeter load test plan

Measure the backend directly, then replay the same traffic through Gateway.

| Scenario | Workload and acceptance criteria |
| --- | --- |
| Catalog cache comparison | Fix the campaign ID distribution, concurrency, and measurement window. Report cold and warmed runs for `mysql`, `redis`, and `caffeine`; record QPS, P95/P99, L1 hit rate, Redis operations, and MySQL reads. |
| Concurrent claim correctness | Start with 100 signed-in accounts and 20 coupons, and issue concurrent retries from one account. Once the consumer catches up, expect 20 player coupons, zero duplicates, and a stock decrement of 20. Use a distinct high-stock run for steady-state throughput. |
| Rate-limit comparison | Use the same traffic distribution to compare backend traffic, 429s, Redis operations, and latency with and without the gateway limit. Report sold-out, duplicate, rate-limited, and system-error responses separately. |
| Issuance latency | Extract the request ID and poll at a fixed interval. Report submit HTTP P95/P99 and submit-to-visible-issuance P95/P99 separately. Record Kafka lag and the percentage of accepted claims issued. |

Run JMeter in CLI mode. Record software versions, hardware, concurrency, warmup, duration, and starting stock. Retain the JTL, HTML report, and MySQL reconciliation output. Publish measured results with their test conditions. [JMeter CLI](https://jmeter.apache.org/usermanual/get-started.html) · [JMeter HTML reports](https://jmeter.apache.org/usermanual/generating-dashboard.html)

First deploy Gateway and the existing issuance service separately, with a fixed upstream URI. Match the Spring Cloud BOM to the gateway’s own Spring Boot version. Use observed catalog load to decide whether to extract catalog reads.
