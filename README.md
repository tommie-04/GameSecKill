<div align="center">

# GameSecKill

[![中文](https://img.shields.io/badge/README-%E4%B8%AD%E6%96%87-1d624b)](README.md)
[![English](https://img.shields.io/badge/README-English-2563eb)](README.en.md)

### 游戏商城皮肤优惠券秒杀系统

星环前线单游戏商城包含 7 款原创皮肤、4 个跨皮肤优惠活动、限时抢券、购物车结算与智能客服。玩家用 ¥9.90 抢购不同面值的优惠券，订单保留 15 分钟，付款后异步发券，超时归还库存。

[![Build](https://github.com/tommie-04/GameSecKill/actions/workflows/build.yml/badge.svg)](https://github.com/tommie-04/GameSecKill/actions/workflows/build.yml)
![Java](https://img.shields.io/badge/Java-17-dc682c) ![Spring_Cloud](https://img.shields.io/badge/Spring_Cloud-Gateway-419f45) ![Nacos](https://img.shields.io/badge/Nacos-Discovery-3484da) ![Redis](https://img.shields.io/badge/Redis-Lua-b92d20) ![Kafka](https://img.shields.io/badge/Kafka-Outbox-222222) ![MySQL](https://img.shields.io/badge/MySQL-8.4-236694) ![Caffeine](https://img.shields.io/badge/Caffeine-L1-926340) ![LangChain4j](https://img.shields.io/badge/LangChain4j-Qwen-4663dc) ![React](https://img.shields.io/badge/React-TypeScript-1487ac) ![JMeter](https://img.shields.io/badge/JMeter-5.6-9d294b)

[界面预览](#界面预览) · [架构与接口](docs/architecture.md) · [商城 Spec](specs/storefront/spec.md) · [功能验证](docs/storefront-verification.md) · [JMeter](perf/jmeter/README.md) · [面试手册](docs/interview-roadmap.md)

</div>

## 界面预览

**皮肤商城** · 游客进入商城即可浏览 7 款皮肤，查看价格和适用活动。

![星环前线周年庆首页与皮肤图鉴](docs/screenshots/store.jpg)

**智能客服** · 玩家先问活动 102 的优惠门槛，再查最近一笔订单和发券状态。百炼千问通过 LangChain4j 调用活动、订单和优惠券服务，沿用同一会话回答追问。

![星环客服查询双皮肤组合规则、实付金额和优惠券到账状态](docs/screenshots/support.jpg)

<details>
<summary>查看 4 场限时抢券活动和购物车减免明细</summary>

![周年庆限时抢券活动与适用条件](docs/screenshots/offers.jpg)

星轨守望者 ¥129，余烬突袭者 ¥89。使用双皮肤组合券减 ¥60，购物车预计实付 **¥158**。购券费用 ¥9.90 单独支付。

![服务端计算两款皮肤的用券优惠与实付金额](docs/screenshots/cart.jpg)

</details>

## 运行架构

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
  C -. OpenFeign quote .-> A
  A <-->|catalog.invalidate| K
  C -->|coupon.reserved| K[Kafka] --> O
  O -->|order.paid / order.closed| K --> C
  S --> AI[阿里云百炼]
  S --> R
  S -. OpenFeign .-> A
  S -. OpenFeign .-> O
  S -. OpenFeign .-> C
  U --> UD[("mysql-user / user_db")]
  A --> AD[("mysql-campaign / campaign_db")]
  C --> CD[("mysql-coupon / coupon_db")]
  O --> OD[("mysql-order / order_db")]
```

Gateway 按请求来源执行令牌桶限流，券服务通过 Spring AOP 拦截 `@ClaimRateLimited`，按用户和活动执行 Redis 滑动窗口。Lua 预扣通过后，MySQL 在同一事务写入预占、条件扣库存并记录待发事件。接口返回字符串预占 ID，订单和券使用同一编号。

首页、皮肤和活动详情分别通过 `GET /api/skin-campaigns`、`GET /api/skins/{skinId}`、`GET /api/skin-campaigns/{campaignId}` 查询。Caffeine + Redis 二级缓存统一处理空结果、逻辑过期与异步重建。

## 活动与购物车

|活动|优惠条件|优惠面值|配额|
|---|---|---:|---:|
|101 周年庆满减|指定皮肤满 ¥100|¥30|50|
|102 双皮肤组合|至少两款适用皮肤|¥60|30|
|103 传说收藏季|指定皮肤满 ¥300|¥100|40|
|104 新玩家好礼|至少一款适用皮肤|¥20|60|

每次抢券产生独立预占 ID，同一玩家允许多次抢购。订单支付后发放优惠券。购物车服务端根据真实价格、适用皮肤、金额及数量门槛计算优惠，一笔结算最多使用一张券。结算记录与券核销在券库同一事务完成。

## 快速开始

四个 MySQL 8.4 实例运行在同一台 Docker 主机，各有独立数据卷、业务库和账号。[端口与旧库迁移](docs/paid-coupon-design.md)

准备 JDK 17、Maven、Node.js 22、npm、Docker Compose v2.20.2+。从仓库根目录运行。

```sh
./scripts/start.sh
docker compose logs -f user
```

访问 [本地商城](http://127.0.0.1:8080)，浏览器自动创建独立游客会话。选择活动 → 我的订单 → 模拟支付 → 我的券包 → 购物车选择适用皮肤 → 计算优惠 → 模拟结算。端口冲突时运行 `WEB_PORT=18080 ./scripts/start.sh`。

测试库首次启动自动初始化；旧版通过迁移脚本保留活动 ID、订单与剩余库存。示例活动规则调整为新优惠方案。运行 `docker compose stop` 停止服务并保留数据。

现有旧数据卷需要保留时，可用 `./scripts/preview.sh` 启动独立预览商城（18081 端口），其数据库与原商城隔离。

### 启用百炼通义千问 Function Calling

1. 在[百炼北京控制台](https://bailian.console.aliyun.com/cn-beijing/model/settings/api-key)创建允许访问 `qwen-plus` 的 API Key。将 `DASHSCOPE_API_KEY=你的密钥` 写入仓库根目录的 `.env`，该文件已被 Git 忽略。密钥只放在服务端。
2. 按当前运行环境选择下方一条命令，单独重建客服容器。Key 留空时启用本地工具演示。
3. 模拟支付一张券，在同一浏览器问“活动 102 怎么用？”和“我最近一笔券订单付款了吗？”。千问通过 LangChain4j 选择 `getCampaign`、`listOrders` 等工具，客服服务携带当前玩家会话调用业务接口。Redis 按玩家和会话保存最近 20 条消息，过期时间为 24 小时。

```sh
# 常规环境
docker compose up -d --no-deps --force-recreate support

# 独立预览环境 · 18081
WEB_PORT=18081 docker compose -p gskstoretest -f compose.yaml -f deploy/compose.preview.yaml up -d --no-deps --force-recreate support
```

## 仓库目录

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

## 验证

集成测试使用单独数据库、Redis 和 Kafka，环境见 [CI](.github/workflows/build.yml)。配置 `NACOS_SERVER_ADDR` 可运行双实例发现测试。压测短样本及失败记录见 [实测报告](perf/jmeter/README.md)。
