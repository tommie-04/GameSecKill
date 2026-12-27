<div align="center">

# GameSecKill

[![中文](https://img.shields.io/badge/README-中文-6245b4)](README.md) [![English](https://img.shields.io/badge/README-English-2563eb)](README.en.md)

**Star Ring Frontline · Flash sales for game skin vouchers**

Players browse seven skins and four limited-time offers, buy a voucher, track its delivery and apply it at checkout.

![Java 17](https://img.shields.io/badge/Java_17-ac4917?style=flat-square) ![Spring Cloud Alibaba](https://img.shields.io/badge/Spring_Cloud_Alibaba-367237?style=flat-square&logo=spring&logoColor=white) ![Nacos](https://img.shields.io/badge/Nacos-1375af?style=flat-square) ![Redis + Lua](https://img.shields.io/badge/Redis_%2B_Lua-b63837?style=flat-square&logo=redis&logoColor=white) ![Kafka](https://img.shields.io/badge/Kafka-282633?style=flat-square&logo=apachekafka&logoColor=white) ![MySQL](https://img.shields.io/badge/MySQL-275d88?style=flat-square&logo=mysql&logoColor=white) ![Caffeine](https://img.shields.io/badge/Caffeine-7b552d?style=flat-square) ![LangChain4j](https://img.shields.io/badge/LangChain4j-4e409c?style=flat-square) ![JMeter](https://img.shields.io/badge/JMeter-893150?style=flat-square&logo=apachejmeter&logoColor=white)

[Storefront](#storefront) · [Routing](#routing) · [Catalog cache](#catalog-cache) · [Orders](#orders) · [Player support](#player-support) · [Benchmarks](#benchmarks)

</div>

![Anniversary storefront and skin catalog](docs/screenshots/store.jpg)

## Storefront

Each browser receives a guest account. Skin pages show eligible offers. Campaign pages list the qualifying skins, discount threshold and remaining allocation.

| [Limited offers](docs/screenshots/offers.jpg) | [Server-side quote](docs/screenshots/cart.jpg) |
|:---:|:---:|
| ![Four campaigns](docs/screenshots/offers.jpg) | ![Two skins with one voucher](docs/screenshots/cart.jpg) |

Campaign **102** offers ¥60 off two eligible skins. The player pays ¥9.90 separately for the voucher. At checkout the server checks eligibility and recalculates the total, **¥129 + ¥89 − ¥60 = ¥158**. Redemption and the purchase record commit together.

## Routing

Spring Cloud Gateway routes requests and validates sessions. LoadBalancer picks an instance from Nacos. A token bucket limits claim traffic by source IP. Inside the coupon service, Spring AOP applies a Redis sliding window of eight requests per player and campaign every ten seconds.

![Gateway and two rate limits](docs/architecture/access.en.svg)

| Service | Responsibility | Data |
|---|---|---|
| [User](user-service/) | Guest identity and sessions | user_db, Redis |
| [Campaign](campaign-service/) | Skins, offers, eligibility and pricing | campaign_db, Caffeine, Redis |
| [Coupon](coupon-service/) | Reservations, inventory, issuance and redemption | coupon_db, Redis |
| [Order](order-service/) | Order creation, simulated payment and expiry | order_db |
| [Support](support-service/) | Rule and account lookups | Redis, OpenFeign |

[Gateway routes](gateway-service/src/main/resources/application.yml) · [Sliding window](coupon-service/src/main/resources/lua/limiter.lua) · [Database ownership](docs/paid-coupon-design.md)

## Catalog cache

The campaign service warms the catalog and caches details by skin ID and campaign ID. Caffeine serves repeat reads inside each instance. Redis shares data across instances and briefly caches missing IDs.

![Hot reads and background refresh](docs/architecture/cache.en.svg)

After logical expiry, readers receive the cached data while one lease holder reloads it. Rule updates persist an invalidation event in the same transaction. After commit the service evicts affected entries and notifies peer instances via Kafka.

[Catalog cache](campaign-service/src/main/java/com/gameseckill/campaign/service/cache/SkinCampaignCatalogCache.java) · [Invalidation events](campaign-service/src/main/java/com/gameseckill/campaign/service/cache/CatalogEvents.java)

## Orders

A Lua script checks the sale window and reserves stock in Redis. One MySQL transaction conditionally decrements stock, saves the reservation and writes an outbox event. The player receives a reservation ID after commit. The order service consumes the Kafka event and creates a pending order.

![Reservation, payment and expiry](docs/architecture/trade.en.svg)

Players can buy multiple vouchers. Each purchase has a separate reservation ID that also deduplicates deliveries. Payment and expiry compete for the same pending order through a conditional update. Payment triggers voucher issuance. An unpaid order closes after 15 minutes and releases its allocation.

[Lua](coupon-service/src/main/resources/lua/seckill.lua) · [Reservations](coupon-service/src/main/java/com/gameseckill/coupon/service/Reservations.java) · [Orders](order-service/src/main/java/com/gameseckill/order/Orders.java) · [Fulfillment](coupon-service/src/main/java/com/gameseckill/coupon/service/Fulfillment.java)

## Player support

“How does offer 102 work?” → “What did I pay?” → “Has my voucher arrived?”

LangChain4j exposes nine read-only tools to Qwen. The conversation calls `getCampaign`, `listOrders` and `getClaim` in sequence, reusing the last order ID to check issuance. Redis keeps the last 20 messages per player and conversation for 24 hours after the last write.

![Conversation and service lookups](docs/architecture/support.en.svg)

![Support checking eligibility, payment and delivery](docs/screenshots/support.jpg)

[Local Qwen3 4B profile](deploy/compose.ollama.yaml) · [Qwen Plus session shown above](docs/storefront-verification.md) · [Tool definitions](support-service/src/main/java/com/gameseckill/ai/tools/CouponSupportTools.java)

## Benchmarks

JMeter issued **3,200 claims** through Gateway on a single host. Both paths reserve stock. The synchronous endpoint waits for the order commit. The asynchronous endpoint returns after the reservation and outbox commit. Each path ran four bursts of 16 threads with 25 requests per thread.

| Metric | Synchronous HTTP | Outbox + Kafka |
|---|---:|---:|
| Successful requests | 1,600 / 1,600 | 1,600 / 1,600 |
| Mean HTTP latency | 77.91 ms | **69.47 ms** |
| HTTP P99 | 191 ms | **184 ms** |
| HTTP throughput | 201.94 QPS | **226.40 QPS** |
| Mean time to order commit | 75.62 ms | 1,574.48 ms |

HTTP throughput rose **12.1%** as order creation moved to the background. All 3,200 reservations matched pending orders, with zero duplicate orders. Redis and MySQL both reported zero remaining units after each burst.

[Samples and results](perf/jmeter/results/claims/) · [Rate limits, cache and issuance tests](perf/jmeter/README.md) · [Service map](docs/architecture.en.md) · [Startup script](scripts/start.sh)
