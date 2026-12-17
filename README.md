<div align="center">

# GameSecKill

[![中文](https://img.shields.io/badge/README-%E4%B8%AD%E6%96%87-1d624b)](README.md)
[![English](https://img.shields.io/badge/README-English-2563eb)](README.en.md)

**项目简介：** 游戏商城皮肤优惠券秒杀平台，提供限时活动查询、限量抢券、到账查询和智能客服。

**核心技术栈：** Java 17 · Spring Boot · Spring Cloud Gateway · MySQL · Redis + Lua · Kafka · Caffeine

**客服与规划：** LangChain4j + DeepSeek（可选客服） · JMeter、React + TypeScript（规划）

[![Build](https://github.com/tommie-04/GameSecKill/actions/workflows/build.yml/badge.svg)](https://github.com/tommie-04/GameSecKill/actions/workflows/build.yml)

[系统架构](docs/architecture.md) · [快速开始](#快速开始) · [JMeter 压测方案](docs/architecture.md#jmeter-压测方案)

</div>

## 核心链路

| 功能 | 实现 |
| --- | --- |
| 活动查询 | 展示适用游戏皮肤、券面优惠和活动时间。热点活动读 Caffeine 和 Redis，未命中时回源 MySQL。 |
| 限量抢券 | Redis Lua 原子判断活动窗口、余券与一人一券，通过后预扣库存并由 Kafka 异步发券。 |
| 到账查询 | Kafka 消费端在同一个 MySQL 事务中写入玩家券并条件扣减持久库存。玩家凭领取请求 ID 查询自己的到账状态。 |
| 智能客服 | 本地可选启用 LangChain4j + DeepSeek，通过只读工具查询活动规则、适用皮肤和本人领券结果，Redis 保存短期会话。 |

```mermaid
flowchart LR
    B["玩家"] --> N["Nginx"]
    N --> G["Spring Cloud Gateway"] --> S["Spring Boot API"]
    S --> C["活动查询 · Caffeine / Redis"]
    C --> D[("MySQL")]
    S --> R["Redis Lua · 抢券预校验"]
    R --> K["Kafka · 异步发券"]
    K --> D
    S --> Q["本人到账查询"]
    Q --> D
    S --> A["可选客服 · LangChain4j / DeepSeek"]
```

## 快速开始

准备 JDK 17、Maven、MySQL、Redis、Kafka 和 Nginx。初始化一个新的本地演示库。

```bash
mysql -u root -p -e "CREATE DATABASE gameseckill CHARACTER SET utf8mb4;"
mysql -u root -p gameseckill < backend/src/main/resources/db/schema.sql
mysql -u root -p gameseckill < backend/src/main/resources/db/skin-campaign-demo.sql

kafka-topics.sh --bootstrap-server 127.0.0.1:9092 --create --if-not-exists \
  --topic skin-coupon-claims --partitions 3 --replication-factor 1
```

配置本机 MySQL 与 Redis 密码，预热库存并启动后端。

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

本机 Redis 无密码时，将 `REDIS_PASSWORD` 设为空。后端默认监听 `:8081`，Redis 使用 DB 0，活动目录默认直读 MySQL。演示验证码见本地 DEBUG 日志。[完整应用配置](backend/src/main/resources/application.yaml)

在仓库根目录另开终端，使用与后端相同的 Redis 环境变量启动 [Gateway](gateway-service/)。再开一个终端启动 Nginx，打开[本地商城](http://127.0.0.1:8080/)。

```bash
mvn -f gateway-service/pom.xml verify
java -jar gateway-service/target/gateway-service-0.0.1-SNAPSHOT.jar
```

```bash
mkdir -p frontend/logs
nginx -p "$PWD/frontend/" -c conf/nginx.conf
```

启用本地客服时，启动后端前设置 `SPRING_PROFILES_ACTIVE=consultant-local` 和 DeepSeek 的 `AI_API_KEY`。运行后端测试时，初始化隔离的测试库、Redis 和 Kafka topic 后执行 `mvn clean verify`。

## 后续规划

- **JMeter。** 对比三档缓存模式，测 HTTP 受理、异步到账、库存及重复记录。对照直连后端和经网关的结果。
- **React + TypeScript。** 实现自适应的活动目录、登录和到账查询页面，经 Nginx 发布。

进一步阅读[架构与目录](docs/architecture.md)和[学习与面试路线](docs/learning-guide.md)。

## 来源

基于[黑马程序员 Redis 实战课程](https://www.bilibili.com/video/BV1cr4y1671t)、[基础代码](https://github.com/cs001020/hmdp)和[扩展学习材料](https://www.yuque.com/kdoxioc/qp0wtr/zvp8tfp6sunsglpt)整理。

## 实施顺序

[Gateway 实现](gateway-service/) → Kafka 异步发券 → Caffeine + Redis → DeepSeek 工具调用 → [JMeter 对账压测](perf/jmeter/)。每阶段的验收、八股和追问钩子见[学习路线](docs/interview-roadmap.md)。
