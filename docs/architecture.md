# GameSecKill 架构

[中文](architecture.md) · [English](architecture.en.md) · [README](../README.md)

## 当前架构

GameSecKill 是按业务域组织的 Spring Boot 应用。Nginx 提供静态商城，并把 `/api/` 转发到 `:8081`。活动目录支持 MySQL 直读、Redis 回源与 Caffeine + Redis 两级缓存。秒杀资格与实时库存由 Redis Lua 判断。

| 数据 | 职责 |
| --- | --- |
| `skin_campaign` | 活动标题、游戏、适用皮肤和优惠规则 |
| `campaign_stock` | 活动时间和 MySQL 持久库存 |
| `coupon_claim` | 玩家领券记录，用户和活动组成业务唯一键 |
| Redis | 登录会话、活动目录缓存、滑动窗口、预扣库存和短期聊天记录 |

```mermaid
flowchart TD
    B["玩家"] --> N["Nginx"]
    N --> U["静态商城"]
    N -->|"/api/"| S["Spring MVC"]
    S --> L["登录与会话"]
    L --> R[("Redis")]
    S --> C["活动目录"]
    C -->|"两级模式"| A["Caffeine L1"]
    A -->|"未命中"| E["Redis L2"]
    C -->|"Redis 模式"| E
    C -->|"MySQL 模式"| M[("MySQL")]
    E -->|"未命中"| M
    S --> P["抢券 · 用户与活动滑动窗口"]
    P -->|"通过"| T["Redis Lua · 活动窗口 / 余券 / 一人一券"]
    T -->|"预扣成功"| K["Kafka 发券事件"]
    K -->|"Broker ACK"| I["返回领券请求 ID"]
    K --> F["发券消费者"]
    F -->|"写入玩家券并条件扣减"| M
    S --> Q["按当前用户查询到账"]
    Q --> M
    S --> H["可选客服 · DeepSeek / Function Calling"]
    H --> C
    H --> Q
```

### API

以下地址经 Nginx 访问，Controller 接收去掉 `/api` 前缀后的路径。

| 能力 | 地址 |
| --- | --- |
| 登录 | `POST /api/user/login` |
| 浏览活动 | `GET /api/skin-campaigns`，可选查询参数 `gameId` |
| 抢券 | `POST /api/skin-campaigns/{campaignId}/claims` |
| 查询本人到账 | `GET /api/coupon-claims/{claimId}` |
| 智能客服 | `POST /api/support/chat`，本地 `consultant-local` profile |

抢券前先按已登录用户和活动使用 Redis 滑动窗口限流，当前默认每 10 秒最多 8 次，超限返回 HTTP 429。通过后，Lua 在一次操作中校验活动窗口、余券及一人一券，并预扣库存。Kafka 确认接收后，HTTP 返回字符串类型的请求 ID。消费端提交 MySQL 事务后，玩家可以查到账记录。

启用 `consultant-local` 并设置 `AI_API_KEY` 后，客服读取消息 JSON（`message` 和可选 UUID `conversationId`），返回 UTF-8 文本流。Redis 会话按用户和会话 ID 隔离，保留最近 20 条消息，TTL 为 24 小时。工具只读取活动规则、适用皮肤和本人领券状态。

## 文件目录

```text
GameSecKill/
├── frontend/
│   ├── conf/nginx.conf          Nginx 静态资源与 API 代理
│   └── html/gameseckill/        活动、登录与领券页面
├── src/main/java/com/gameseckill/
│   ├── GameSecKillApplication.java
│   ├── campaign/              皮肤活动目录、库存与多级缓存
│   ├── seckill/                抢券、到账查询与发券事务
│   ├── user/                   登录、用户资料及请求上下文
│   ├── ai/                     客服、工具和会话存储
│   ├── infrastructure/        Redis、Lua、Kafka 和限流
│   └── config/                MVC、MyBatis 与异常处理
├── src/main/resources/
│   ├── application.yaml
│   ├── db/                      表结构与演示活动
│   ├── mapper/                  活动目录 SQL
│   └── lua/                     抢券与限流脚本
├── src/test/java/com/gameseckill/
├── scripts/warm-skin-campaign.sh
├── .github/workflows/build.yml
└── docs/
```

从 [活动 Controller](../src/main/java/com/gameseckill/campaign/controller/SkinCampaignController.java)、[活动缓存](../src/main/java/com/gameseckill/campaign/service/cache/SkinCampaignCatalogCache.java)、[抢券 Controller](../src/main/java/com/gameseckill/seckill/controller/CouponClaimController.java)、[Lua 预扣](../src/main/resources/lua/seckill.lua) 和 [Kafka 消费者](../src/main/java/com/gameseckill/infrastructure/mq/ClaimEventConsumer.java) 可以顺着代码看完整链路。

## 网关与前端规划

保留上一节 API。部署 Spring Cloud Gateway 后，Nginx 把完整的 `/api` 路径交给网关，由网关匹配路由并去掉前缀。Gateway 的令牌桶按来源与路由限流，业务层继续按已登录玩家与活动限流。若使用 Redis 共享令牌桶，JMeter 统计两层 Redis 操作量。

```mermaid
flowchart LR
    B["React + TypeScript"] --> N["Nginx"]
    J["JMeter"] --> N
    N --> G["Gateway · API 路由 / 来源令牌桶"]
    G --> S["Spring Boot"]
    S --> C["目录 / 到账 / 客服"]
    S --> L["抢券 · 玩家 + 活动滑动窗口"]
    L --> R["Redis Lua · 一人一券 / 预扣"]
    R --> K["Kafka · 异步发券"]
    K --> M[("MySQL")]
```

| 规划路径 | 内容 |
| --- | --- |
| `frontend/app/` | React + TypeScript 活动目录、登录、抢券与到账页面 |
| `gateway/` | 独立网关、路由与令牌桶配置 |
| `perf/jmeter/` | JMX 计划、测试账号数据和运行说明 |

[Spring Cloud Gateway](https://spring.io/projects/spring-cloud-gateway/) · [Spring Boot 与 Spring Cloud 版本对应表](https://spring.io/projects/spring-cloud/)

## JMeter 压测方案

先测当前 GameSecKill API，再接入网关重放同一负载。

| 场景 | 负载与验收 |
| --- | --- |
| 目录缓存对照 | 固定活动 ID 分布、并发和测量窗口。分别测 `mysql`、`redis`、`caffeine`，单列冷启动与预热。记录 QPS、P95/P99、L1 命中率、Redis 操作量和 MySQL 查询量。 |
| 抢券正确性 | 100 个预登录账号争抢 20 份券，并追加同账号并发重试。等待消费追平后，预期 20 条玩家券、0 条重复、持久库存扣减 20。稳态吞吐使用独立高库存场景。 |
| 限流对照 | 使用相同分布比对启用网关限流前后的后端流量、HTTP 429、Redis 操作量和延迟。分开记录售罄、重复、限流和系统错误。 |
| 异步到账 | 提取请求 ID 并以固定间隔轮询，分开记录提交 HTTP 的 P95/P99 和首次可见到账的 P95/P99，以及 Kafka lag 与最终到账率。 |

JMeter 以 CLI 模式运行。每轮保存版本、机器规格、并发、预热、持续时间及初始库存，保留 JTL、HTML 报告与 MySQL 对账记录。性能结果以实测为准。[JMeter CLI](https://jmeter.apache.org/usermanual/get-started.html) · [JMeter HTML 报告](https://jmeter.apache.org/usermanual/generating-dashboard.html)

先把 Gateway 与现有抢券服务作为两个独立部署单元，使用固定上游地址。网关按自己的 Spring Boot 版本选 Spring Cloud BOM。测量目录读负载后，再决定是否独立部署目录服务。
