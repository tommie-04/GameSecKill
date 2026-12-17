<div align="center">

# GameSecKill

[![中文](https://img.shields.io/badge/README-%E4%B8%AD%E6%96%87-1d624b)](README.md)
[![English](https://img.shields.io/badge/README-English-2563eb)](README.en.md)

**Game marketplace flash sales for skin coupons**

Browse limited-time promotions, claim coupons while supplies last, check issuance status, and ask the support assistant for help.

**Core stack** · Java 17 · Spring Boot · Spring Cloud Gateway · MySQL · Redis + Lua · Kafka · Caffeine

**Assistant and roadmap** · LangChain4j + DeepSeek (optional) · JMeter, React + TypeScript (planned)

[![Build](https://github.com/tommie-04/GameSecKill/actions/workflows/build.yml/badge.svg)](https://github.com/tommie-04/GameSecKill/actions/workflows/build.yml)

[Architecture](docs/architecture.en.md) · [Quick start](#quick-start) · [JMeter test plan](docs/architecture.en.md#jmeter-load-test-plan)

</div>

## How it works

| Feature | Implementation |
| --- | --- |
| Campaign catalog | Browse eligible game skins, discounts, and promotion dates. Caffeine and Redis cache popular campaigns, with MySQL as the source of record. |
| Limited coupon claims | Redis Lua checks the campaign window, available coupons, and one-claim-per-player rule in one operation. Kafka carries accepted claims to an asynchronous consumer. |
| Issuance status | The consumer inserts the player coupon and decrements durable stock in one MySQL transaction. Players can look up their own claim using the ID returned by the API. |
| Support assistant | The optional local LangChain4j + DeepSeek integration uses read-only functions to answer questions about campaigns, eligible skins, and the signed-in player's claim. Redis stores a short chat history. |

```mermaid
flowchart LR
    B["Player"] --> N["Nginx"]
    N --> G["Spring Cloud Gateway"] --> S["Spring Boot API"]
    S --> C["Campaign catalog · Caffeine / Redis"]
    C --> D[("MySQL")]
    S --> R["Redis Lua · Claim admission"]
    R --> K["Kafka · Async issuance"]
    K --> D
    S --> Q["Check the player's claim"]
    Q --> D
    S --> A["Optional assistant · LangChain4j / DeepSeek"]
```

## Quick start

Use JDK 17, Maven, MySQL, Redis, Kafka, and Nginx. Initialize a new local demonstration database.

```bash
mysql -u root -p -e "CREATE DATABASE gameseckill CHARACTER SET utf8mb4;"
mysql -u root -p gameseckill < backend/src/main/resources/db/schema.sql
mysql -u root -p gameseckill < backend/src/main/resources/db/skin-campaign-demo.sql

kafka-topics.sh --bootstrap-server 127.0.0.1:9092 --create --if-not-exists \
  --topic skin-coupon-claims --partitions 3 --replication-factor 1
```

Set the local MySQL and Redis credentials, warm Redis inventory, and start the API.

```bash
export MYSQL_USER=root
export MYSQL_PASSWORD='your-local-mysql-password'
export REDIS_PASSWORD='your-local-redis-password'
export SKIN_CAMPAIGN_CACHE_MODE=caffeine
export APP_LOG_LEVEL=debug

./scripts/warm-skin-campaign.sh 101 102 103
mvn -DskipTests package
java -jar backend/target/gameseckill-0.0.1-SNAPSHOT.jar
```

Set `REDIS_PASSWORD` to an empty string for a local Redis instance without a password. By default, the API listens on `:8081`, Redis uses DB 0, and the catalog uses direct MySQL reads unless you select another mode. Local sign-in codes appear in the DEBUG log. See [application settings](backend/src/main/resources/application.yaml).

Start [Gateway](gateway-service/) from the repository root with the same Redis settings as the backend. Start Nginx in another terminal, then visit the [local storefront](http://127.0.0.1:8080/).

```bash
mvn -f gateway-service/pom.xml verify
java -jar gateway-service/target/gateway-service-0.0.1-SNAPSHOT.jar
```

```bash
mkdir -p frontend/logs
nginx -p "$PWD/frontend/" -c conf/nginx.conf
```

For the optional assistant, start the API with `SPRING_PROFILES_ACTIVE=consultant-local` and set `AI_API_KEY` to a DeepSeek key. For backend tests, initialize an isolated database, Redis instance, and Kafka topic, then run `mvn clean verify`.

## Roadmap

- **JMeter.** Compare three cache modes and verify HTTP acceptance, asynchronous issuance, inventory, and duplicates under load. Compare the same workload before and after Gateway.
- **React + TypeScript.** Build a responsive campaign, sign-in, and claim-status frontend and serve it through Nginx.

See the [architecture and directory map](docs/architecture.en.md) and the [learning guide in Chinese](docs/learning-guide.md).

## Credits

Based on the [Heima Redis course](https://www.bilibili.com/video/BV1cr4y1671t), its [base code](https://github.com/cs001020/hmdp), and the [extended study materials](https://www.yuque.com/kdoxioc/qp0wtr/zvp8tfp6sunsglpt).

## Implementation sequence

[Standalone Gateway](gateway-service/) → Kafka-backed issuance → Caffeine and Redis → DeepSeek tool calls → [JMeter reconciliation](perf/jmeter/). See the [implementation and interview roadmap](docs/interview-roadmap.md) for the acceptance criteria.
