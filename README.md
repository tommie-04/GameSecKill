<div align="center">

# GameSecKill

[![中文](https://img.shields.io/badge/README-中文-6245b4)](README.md) [![English](https://img.shields.io/badge/README-English-2563eb)](README.en.md)

**星环前线 · 高并发游戏商城优惠券秒杀系统**

7 款皮肤，4 场限时活动。玩家从活动页抢券、查看订单和到账状态，在购物车核对优惠后结算。

![Java 17](https://img.shields.io/badge/Java_17-ac4917?style=flat-square) ![Spring Cloud Alibaba](https://img.shields.io/badge/Spring_Cloud_Alibaba-367237?style=flat-square&logo=spring&logoColor=white) ![Nacos](https://img.shields.io/badge/Nacos-1375af?style=flat-square) ![Redis + Lua](https://img.shields.io/badge/Redis_%2B_Lua-b63837?style=flat-square&logo=redis&logoColor=white) ![Kafka](https://img.shields.io/badge/Kafka-282633?style=flat-square&logo=apachekafka&logoColor=white) ![MySQL](https://img.shields.io/badge/MySQL-275d88?style=flat-square&logo=mysql&logoColor=white) ![Caffeine](https://img.shields.io/badge/Caffeine-7b552d?style=flat-square) ![LangChain4j](https://img.shields.io/badge/LangChain4j-4e409c?style=flat-square) ![JMeter](https://img.shields.io/badge/JMeter-893150?style=flat-square&logo=apachejmeter&logoColor=white)

[活动与结算](#活动与结算) · [网关与限流](#网关与限流) · [热点缓存](#热点缓存) · [抢券与发放](#抢券与发放) · [智能客服](#智能客服) · [性能对照](#性能对照)

</div>

![星环前线周年庆与商城皮肤图鉴](docs/screenshots/store.jpg)

## 活动与结算

玩家进入商城后自动获得独立游客身份。点开皮肤能看到可用活动，点开活动能看到适用皮肤、金额门槛和剩余名额。

| [限时抢券](docs/screenshots/offers.jpg) | [购物车试算](docs/screenshots/cart.jpg) |
|:---:|:---:|
| ![周年庆四场优惠活动](docs/screenshots/offers.jpg) | ![使用双皮肤组合券后实付 158 元](docs/screenshots/cart.jpg) |

以活动 **102 · 双皮肤组合** 为例，玩家用 ¥9.90 购买一张组合券。选购星轨守望者和余烬突袭者后，服务端按适用商品重新计价，**¥129 + ¥89 − ¥60 = ¥158**。购券费用单独支付。结算时，券核销和购物记录在同一事务提交。

## 网关与限流

Spring Cloud Gateway 统一路由与鉴权，Nacos 维护实例列表，LoadBalancer 选择目标实例。抢券请求先按来源 IP 消耗令牌，再由券服务通过 AOP 和 Redis 滑动窗口限制同一玩家对同一活动的请求频率。默认窗口为 **10 秒 8 次**。

![网关、服务发现与两级限流](docs/architecture/access.svg)

| 业务服务 | 职责 | 数据 |
|---|---|---|
| [用户](user-service/) | 创建游客、登录与会话校验 | user_db、Redis |
| [活动](campaign-service/) | 皮肤详情、活动规则、适用范围与报价 | campaign_db、Caffeine、Redis |
| [优惠券](coupon-service/) | 预占、库存、发券与购物车核销 | coupon_db、Redis |
| [订单支付](order-service/) | 异步建单、模拟支付与超时关闭 | order_db |
| [客服](support-service/) | 通过工具查询规则、支付和券状态 | Redis、OpenFeign |

[网关路由](gateway-service/src/main/resources/application.yml) · [滑动窗口](coupon-service/src/main/resources/lua/limiter.lua) · [四个 MySQL 实例与表结构](docs/paid-coupon-design.md)

## 热点缓存

活动开始前，页面反复读取相同的皮肤和规则。活动服务预热目录，按皮肤 ID 和活动 ID 分别缓存详情。Caffeine 吸收重复访问，Redis 共享跨实例结果，短时缓存空值减少无效 ID 穿透。

![目录与详情查询、热点异步刷新](docs/architecture/cache.svg)

热点数据逻辑过期后，请求先拿到已有结果，取得刷新锁的实例异步回源。规则变更时，活动服务在更新数据库的同一事务记录失效事件，提交后清理关联缓存，并通过 Kafka 通知其他实例。

[缓存读写](campaign-service/src/main/java/com/gameseckill/campaign/service/cache/SkinCampaignCatalogCache.java) · [失效事件](campaign-service/src/main/java/com/gameseckill/campaign/service/cache/CatalogEvents.java)

## 抢券与发放

Redis Lua 原子校验活动时间和剩余库存并预扣。券服务在一个 MySQL 事务内完成条件扣减、保存预占和写入 Outbox。事务提交后，玩家拿到预占 ID，订单服务消费 Kafka 事件创建待支付订单。

![预占、异步建单与订单状态流转](docs/architecture/trade.svg)

**同一玩家可以多次抢购。** 每次抢购使用独立预占 ID，重复投递按该 ID 去重。支付和超时关单竞争同一笔待支付订单，只有成功更新状态的一方触发后续处理。支付成功后异步发券，超过 15 分钟未支付则关闭订单并释放对应库存。

[Lua 预扣](coupon-service/src/main/resources/lua/seckill.lua) · [预占事务](coupon-service/src/main/java/com/gameseckill/coupon/service/Reservations.java) · [订单状态](order-service/src/main/java/com/gameseckill/order/Orders.java) · [发券与释放](coupon-service/src/main/java/com/gameseckill/coupon/service/Fulfillment.java)

## 智能客服

「活动 102 怎么用？」→「最近一笔券订单付了多少钱？」→「刚买的券到账了吗？」

LangChain4j 向 Qwen 提供 9 个只读工具。三轮对话依次调用 `getCampaign`、`listOrders` 和 `getClaim`，最后一轮沿用订单号核对实际发放状态。Redis 按玩家与会话保留最近 20 条消息，最后一次写入后 24 小时过期。

![玩家身份与客服查询工具](docs/architecture/support.svg)

![星环客服查询优惠条件、支付金额与到账情况](docs/screenshots/support.jpg)

[本地 Qwen3 4B 配置](deploy/compose.ollama.yaml) · [截图对应的 Qwen Plus 调用记录](docs/storefront-verification.md) · [工具实现](support-service/src/main/java/com/gameseckill/ai/tools/CouponSupportTools.java)

## 性能对照

JMeter 通过网关发起 **3,200 次抢券请求**。两组共用预占逻辑，同步组等待订单提交，异步组在预占与本地消息提交后响应。每组 4 轮，每轮 16 线程各请求 25 次。

| 单机短时压测 | 同步 HTTP | Outbox + Kafka |
|---|---:|---:|
| 请求成功 | 1,600 / 1,600 | 1,600 / 1,600 |
| HTTP 平均耗时 | 77.91 ms | **69.47 ms** |
| HTTP P99 | 191 ms | **184 ms** |
| HTTP 吞吐 | 201.94 QPS | **226.40 QPS** |
| 从发起到订单提交的平均耗时 | 75.62 ms | 1,574.48 ms |

异步组的接口吞吐提升 **12.1%**，建单等待转移到后台。3,200 条预占均能匹配到待支付订单，重复订单 0 笔，八轮结束时 Redis 和 MySQL 剩余库存均为 0。

[分轮统计与样本](perf/jmeter/results/claims/) · [限流、缓存与到账验证](perf/jmeter/README.md) · [服务目录与交易时序](docs/architecture.md) · [启动脚本](scripts/start.sh)
