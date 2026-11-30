<div align="center">

# GameSecKill

[![中文](https://img.shields.io/badge/README-%E4%B8%AD%E6%96%87-1d624b)](README.md)
[![English](https://img.shields.io/badge/README-English-2563eb)](README.en.md)

**A flash-sale platform for game skin coupons**

Browse skin promotions, claim a limited coupon, and check its issuance status.

[![Build](https://github.com/tommie-04/TokenFlash/actions/workflows/build.yml/badge.svg)](https://github.com/tommie-04/TokenFlash/actions/workflows/build.yml)
![Java 17](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot 2.7.18](https://img.shields.io/badge/Spring_Boot-2.7.18-6DB33F?logo=springboot&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-Lua-DC382D?logo=redis&logoColor=white)
![Kafka](https://img.shields.io/badge/Apache_Kafka-231F20?logo=apachekafka&logoColor=white)
![Caffeine](https://img.shields.io/badge/Caffeine-L1_Cache-795548)
![MySQL](https://img.shields.io/badge/MySQL-MyBatis--Plus-4479A1?logo=mysql&logoColor=white)

[Architecture](docs/architecture.en.md) · [Quick start](#quick-start) · [Learning and interviews](docs/learning-guide.md) · [JMeter load test plan](docs/architecture.en.md#jmeter-load-test-plan)

</div>

## Development roadmap

| Area | GameSecKill plan |
| --- | --- |
| Gateway and two-stage rate limiting | Deploy Spring Cloud Gateway separately for `/api` routing. Rate-limit by source and route at the gateway with a token bucket, then by user and campaign in the claim service with a Redis sliding window. |
| High-traffic coupon claims | Adapt the existing flash-sale flow to skin promotions. Redis Lua checks the campaign window, stock, and one-claim-per-user rule and reserves inventory atomically. Kafka consumers issue the coupon and decrement durable stock in a MySQL transaction. |
| Two-level caching | Reuse the comparable MySQL, Redis, and Caffeine → Redis → MySQL read paths for popular skins and campaign details. |
| Customer support agent | Integrate the DeepSeek API through LangChain4j and keep short conversations in Redis. Read-only Function Calling tools cover campaign rules, eligible skins, and the signed-in user's claim status. |
| JMeter load testing | Exercise catalog reads, coupon claims, and status polling through Nginx. Report QPS, P95/P99, Kafka lag, and the final write rate, then reconcile inventory and duplicate claims. |

## Architecture and request flow

This diagram shows the target. The runnable TokenFlash baseline routes Nginx directly to Spring MVC and already implements Redis Lua, Kafka consumption, and MySQL persistence. Spring Cloud Gateway, JMeter test plans, the game-domain migration, and the React frontend are planned.

```mermaid
flowchart LR
    B["Browser · React + TypeScript"] --> N["Nginx · SPA and /api"]
    J["JMeter · HTTP load"] --> N
    N --> G["Gateway · Routing / token bucket"]
    G --> S["Spring Boot · MVC / session"]
    S --> C["Catalog · Caffeine → Redis → MySQL"]
    S --> L["Claim · Redis sliding window"]
    L --> R["Redis Lua · One claim / reservation"]
    R --> K["Kafka · Async issuance"]
    K --> M["MySQL · Issuance transaction"]
    S --> Q["Claim status"]
    Q --> M
```

## Directory map

```text
TokenFlash/                    Current repository path for GameSecKill
├── frontend/
│   ├── conf/nginx.conf        Current public entry point
│   ├── html/tokenflash/       Current demo
│   └── app/                  Planned React + TypeScript app
├── gateway/                   Planned standalone gateway, routes and token bucket
├── perf/jmeter/               Planned JMX files, fixtures and report notes
├── src/main/java/com/tokenflash/
│   ├── user/                  Login and sessions
│   ├── tokenpack/             Current catalog and two-level cache
│   ├── seckill/               Current reservations, order persistence and status
│   ├── infrastructure/       Redis, rate limiting and Kafka adapters
│   └── ai/                    Local assistant reference
├── src/main/resources/lua/    Redis scripts
└── docs/                      Architecture, API migration and JMeter plan
```

See the [architecture guide](docs/architecture.en.md) for source paths, current and target routes, and load-test acceptance criteria.

## Quick start

These commands start the runnable TokenFlash baseline, whose demo still shows model packs.

Install JDK 17, Maven 3.6+, MySQL, Redis, Kafka, and Nginx. Use a fresh local database. The base SQL recreates the training tables in that database.

```bash
mysql -u root -p -e "CREATE DATABASE tokenflash CHARACTER SET utf8mb4;"
mysql -u root -p tokenflash < src/main/resources/db/schema.sql
mysql -u root -p tokenflash < src/main/resources/db/token-packs.sql
mysql -u root -p tokenflash < src/main/resources/db/token-pack-demo.sql
```

For an existing learning database, back it up and apply `token-packs.sql` once. If the unique index fails to build, check for duplicate `(user_id, voucher_id)` pairs. Demo fixtures use provider and pack IDs 101–103 and open a 30-day campaign upon import.

After starting MySQL, Redis, and Kafka, create the order topic with the Kafka CLI. This example uses a single broker.

```bash
kafka-topics.sh --bootstrap-server 127.0.0.1:9092 --create --if-not-exists \
  --topic seckill-voucher-order --partitions 3 --replication-factor 1
```

Build and start the backend. The settings below enable the Caffeine mode and demo login. The training implementation writes the verification code to the local DEBUG log.

```bash
export MYSQL_USER=root
export MYSQL_PASSWORD='your-local-mysql-password'
export REDIS_PASSWORD='your-local-redis-password'
export TOKEN_PACK_CACHE_MODE=caffeine
export APP_LOG_LEVEL=debug
./scripts/warm-token-pack.sh 101 102 103
mvn -DskipTests package
java -jar target/tokenflash-0.0.1-SNAPSHOT.jar
```

Leave `REDIS_PASSWORD` empty if Redis does not require a password. The backend defaults to port `8081`, Redis DB 0 at `127.0.0.1:6379`, Kafka at `127.0.0.1:9092`, and the `mysql` catalog mode. See [application.yaml](src/main/resources/application.yaml). Match the warmup script's MySQL and Redis settings to the backend. The script sets missing stock keys and updates sale windows. Use a separate Redis database for the demo to isolate any flash-sale state from older versions.

From the repository root in a second terminal, start Nginx.

```bash
mkdir -p frontend/logs
nginx -p "$PWD/frontend/" -c conf/nginx.conf
```

Open the [local catalog](http://127.0.0.1:8080/). Choose a pack, sign in, submit the reservation, and refresh the order state. Displayed stock is a snapshot. The Redis Lua script checks availability when users submit their requests.

**Upgrading an existing checkout.** Set `MYSQL_DATABASE=hmdp` (or your existing schema name) for both the service and warmup script. Rename custom Spring properties from `hmdp.kafka`, `hmdp.ai`, and `hmdp.cache.voucher-list` to `tokenflash.kafka`, `tokenflash.ai`, and `tokenflash.cache.token-pack-list`. Table names, Redis keys, Kafka payload fields and existing HTTP routes are preserved.

**Run the checks.** With the test database, Redis and Kafka topic initialized as above, run `mvn clean verify`. The order-flow test exercises the catalog mapper, login guard, Lua admission, Kafka listener and committed stock through the HTTP routes. GitHub Actions provisions isolated services for the same command.

## Delivery order

Measure the existing TokenFlash baseline, add the gateway, and rerun the same workload. Then migrate the skin catalog and claim APIs, build the React app, and integrate the read-only assistant. Performance reports will use measured GameSecKill results. GitHub Actions currently runs the backend integration suite.

Kafka logs exhausted retries for reconciliation. Durable failure records, replay, and compensation are future work. [Learning and interview guide, in Chinese](docs/learning-guide.md)

## Credits

Based on the [Heima Redis course](https://www.bilibili.com/video/BV1cr4y1671t), its [base code](https://github.com/cs001020/hmdp), and the [extended study materials](https://www.yuque.com/kdoxioc/qp0wtr/zvp8tfp6sunsglpt). Original author attribution is preserved in the source.
