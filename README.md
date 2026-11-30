<div align="center">

# GameSecKill

[![中文](https://img.shields.io/badge/README-%E4%B8%AD%E6%96%87-1d624b)](README.md)
[![English](https://img.shields.io/badge/README-English-2563eb)](README.en.md)

**游戏商城皮肤优惠券秒杀平台**

浏览皮肤促销活动、限量抢券并查询到账结果。

[![Build](https://github.com/tommie-04/TokenFlash/actions/workflows/build.yml/badge.svg)](https://github.com/tommie-04/TokenFlash/actions/workflows/build.yml)
![Java 17](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot 2.7.18](https://img.shields.io/badge/Spring_Boot-2.7.18-6DB33F?logo=springboot&logoColor=white)
![Redis](https://img.shields.io/badge/Redis-Lua-DC382D?logo=redis&logoColor=white)
![Kafka](https://img.shields.io/badge/Apache_Kafka-231F20?logo=apachekafka&logoColor=white)
![Caffeine](https://img.shields.io/badge/Caffeine-L1_Cache-795548)
![MySQL](https://img.shields.io/badge/MySQL-MyBatis--Plus-4479A1?logo=mysql&logoColor=white)

[系统架构](docs/architecture.md) · [快速开始](#快速开始) · [学习与面试](docs/learning-guide.md) · [JMeter 压测方案](docs/architecture.md#jmeter-压测方案)

</div>

## 开发规划

| 主题 | GameSecKill 的实现计划 |
| --- | --- |
| 网关与二级限流 | 独立部署 Spring Cloud Gateway 统一 `/api` 路由。网关按来源和路由做令牌桶限速，抢券服务按用户和活动做 Redis 滑动窗口限流。 |
| 热点优惠券抢领 | 将现有秒杀链路迁移到游戏皮肤促销。Redis Lua 原子校验活动、余量与一人一券并预扣库存；Kafka 消费端在 MySQL 事务内发券和扣减持久库存。 |
| 多级缓存 | 复用 MySQL 直读、Redis 缓存、Caffeine + Redis 两级缓存三档目录读取模式，缓存热点皮肤和活动详情。 |
| Agent 客服 | 用 LangChain4j 接入 DeepSeek API，Redis 保存短期会话。Function Calling 提供活动规则、适用皮肤与本人领券结果的只读查询。 |
| JMeter 压测 | 从 Nginx 走 API 全链路，测目录、抢券和到账查询，输出 QPS、P95/P99、Kafka lag 和最终落库率，并核对库存与重复记录。 |

## 架构与请求流程

目标链路如下。当前可运行的 TokenFlash 样例由 Nginx 直接代理 Spring MVC，已包含 Redis Lua、Kafka 消费和 MySQL 落库。Spring Cloud Gateway、JMeter 测试计划、游戏业务迁移和 React 前端都在规划中。

```mermaid
flowchart LR
    B["浏览器 · React + TypeScript"] --> N["Nginx · SPA 与 /api"]
    J["JMeter · HTTP 压测"] --> N
    N --> G["Gateway · 统一路由 / 令牌桶"]
    G --> S["Spring Boot · MVC / 登录"]
    S --> C["目录 · Caffeine → Redis → MySQL"]
    S --> L["抢券 · Redis 滑动窗口"]
    L --> R["Redis Lua · 一人一券 / 预扣"]
    R --> K["Kafka · 异步发券"]
    K --> M["MySQL · 发券事务"]
    S --> Q["到账查询"]
    Q --> M
```

## 文件目录架构

```text
TokenFlash/                    当前仓库路径，项目展示名为 GameSecKill
├── frontend/
│   ├── conf/nginx.conf        当前对外入口
│   ├── html/tokenflash/       当前演示
│   └── app/                  规划 · React + TypeScript
├── gateway/                   规划 · 独立网关、路由与令牌桶
├── perf/jmeter/               规划 · JMX、测试数据与报告说明
├── src/main/java/com/tokenflash/
│   ├── user/                  登录与会话
│   ├── tokenpack/             当前目录及多级缓存
│   ├── seckill/               当前秒杀、订单落库与状态查询
│   ├── infrastructure/       Redis、限流与 Kafka 适配
│   └── ai/                    本地客服参考
├── src/main/resources/lua/    Redis 脚本
└── docs/                      架构、接口迁移与 JMeter 方案
```

完整代码路径、当前与目标路由及压测验收见[架构文档](docs/architecture.md)。

## 快速开始

以下命令启动当前 TokenFlash 基线，演示页面仍展示模型额度包。

准备 JDK 17、Maven 3.6+、MySQL、Redis、Kafka 和 Nginx。使用一个全新的本地学习库。基础 SQL 会重建其中的课程表。

```bash
mysql -u root -p -e "CREATE DATABASE tokenflash CHARACTER SET utf8mb4;"
mysql -u root -p tokenflash < src/main/resources/db/schema.sql
mysql -u root -p tokenflash < src/main/resources/db/token-packs.sql
mysql -u root -p tokenflash < src/main/resources/db/token-pack-demo.sql
```

已有学习库时，备份后只执行一次 `token-packs.sql`。如果新增唯一索引失败，先检查订单表中重复的 `(user_id, voucher_id)`。演示数据使用 101–103 号供应商和包，活动从导入起开放 30 天。

启动 MySQL、Redis 和 Kafka 后，用 Kafka 自带的 CLI 创建一个本地 topic。以下命令用单 broker 作为演示环境。

```bash
kafka-topics.sh --bootstrap-server 127.0.0.1:9092 --create --if-not-exists \
  --topic seckill-voucher-order --partitions 3 --replication-factor 1
```

启动后端。下面的环境变量用于演示登录和 Caffeine 模式。课程验证码可在本地 DEBUG 日志中查看。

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

Redis 无密码时将 `REDIS_PASSWORD` 留空。默认应用端口 `8081`，Redis `127.0.0.1:6379` 的 DB 0，Kafka `127.0.0.1:9092`，目录缓存 `mysql`。完整变量见 [application.yaml](src/main/resources/application.yaml)。变更地址或数据库时，让预热脚本的 MySQL 和 Redis 参数与后端一致。预热脚本初始化缺失的库存键，并更新活动窗口。演示应使用独立的 Redis 库，避免复用旧版本的秒杀状态。

另开终端，在仓库根目录启动 Nginx：

```bash
mkdir -p frontend/logs
nginx -p "$PWD/frontend/" -c conf/nginx.conf
```

打开 [本地首页](http://127.0.0.1:8080/)。选包、登录、提交秒杀，再刷新订单状态。页面的库存用于展示，资格以 Redis Lua 的校验为准。

**从旧项目升级**。已有学习库可设置 `MYSQL_DATABASE=hmdp`（或原库名），后端和预热脚本共用这个值。自定义配置前缀 `hmdp.kafka`、`hmdp.ai`、`hmdp.cache.voucher-list` 分别改为 `tokenflash.kafka`、`tokenflash.ai`、`tokenflash.cache.token-pack-list`。已有表名、Redis key、Kafka 消息字段和 HTTP 路由继续兼容。

**运行测试**。按上面的步骤初始化专用测试库、Redis 和 Kafka topic 后，运行 `mvn clean verify`。订单回归测试从 HTTP 路由验证目录 Mapper、登录拦截、Lua 预扣、Kafka 消费落单和实际库存。GitHub Actions 使用隔离服务运行同一命令。

## 实施顺序

先用现有 TokenFlash 样例建立基线，再接入 Gateway 并用相同负载复测。随后迁移皮肤目录和领券 API，上线 React 页面与只读客服。压测报告使用 GameSecKill 实测数据；当前 GitHub Actions 运行后端集成测试。

Kafka 重试耗尽时记录错误供对账，持久化失败记录与重放补偿是后续工作。[学习与面试](docs/learning-guide.md)

## 来源

基于[黑马程序员 Redis 实战课程](https://www.bilibili.com/video/BV1cr4y1671t)、[基础代码](https://github.com/cs001020/hmdp)和[扩展学习材料](https://www.yuque.com/kdoxioc/qp0wtr/zvp8tfp6sunsglpt)整理。保留课程作者署名。
