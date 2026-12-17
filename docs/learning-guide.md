# 学习与面试路线

按简历中的业务问题学习。每一部分先顺着代码走一次，再做验证，最后练习口述。缓存和消息队列部分参考《黑马点评》扩展材料中的多级缓存、Ack 模式、失败重试和幂等章节。

## 1. 皮肤活动目录与 Caffeine

代码路径从 `SkinCampaignController` 到 `SkinCampaignServiceImpl`、`SkinCampaignCatalogCache`，最后到 `SkinCampaignMapper.xml`。用相同请求逐个切换 `SKIN_CAMPAIGN_CACHE_MODE=mysql|redis|caffeine`，观察 L1 本地命中、Redis 共享命中和 MySQL 回源。默认值是 `mysql`，本地配置示例使用 `caffeine`。

- Caffeine 的 `maximumSize=1000` 限制单个 JVM 缓存条目数。W-TinyLFU 同时利用近期访问和历史频率挑选值得保留的条目，对短时突发和大量一次性查询有区分能力。Guava Cache 也提供容量限制、过期和加载。它有不同的基于 LRU 的容量淘汰实现，默认 `reload` 同步，也可自定义成异步。这里选择 Caffeine，是因为项目主要需要 JVM 本地缓存、热点保留与执行器上的异步刷新。命中率与延迟差异应以相同负载的测试为依据。[Caffeine 与 Guava](https://github.com/ben-manes/caffeine/wiki/Guava) · [Caffeine 淘汰策略](https://github.com/ben-manes/caffeine/wiki/Efficiency) · [Guava CacheBuilder](https://guava.dev/releases/33.4.5-jre/api/docs/com/google/common/cache/CacheBuilder.html)
- `refreshAfterWrite=5s` 到期后，下一次读触发刷新，刷新期间可返回旧值。 `expireAfterWrite=10m` 是硬过期，过期后的读取走加载。L1 刷新也可能读到 Redis 中尚有效的旧值。L2 TTL 为 30 分钟，多实例的 L1 各自持有副本，目录库存允许短时滞后，秒杀资格由 Redis Lua 决定。[Caffeine Refresh](https://github.com/ben-manes/caffeine/wiki/Refresh)
- 扩展追问覆盖热点击穿、空值防穿透、批量过期、两级失效和线程池。结合 `SkinCampaignCatalogCache` 的目录刷新时机解释本地副本的生命周期。后续可加入缓存命中率、回源次数、刷新失败次数和 P95 延迟。

口述示例：“皮肤活动目录读多写少，我用 Caffeine 缓存各实例的热点目录，Redis 提供共享缓存，未命中时回 MySQL。展示库存允许短时滞后，真正的扣减资格由 Lua 统一检查。”

## 2. Kafka 异步发券与扣库存

顺序是 **Redis Lua → Kafka broker → 发券消费者 → MySQL 事务**。Lua 原子判断窗口、库存、用户资格并预扣一份；收到 Kafka 确认后，HTTP 返回领券请求 ID。消费者写入玩家券并扣减 MySQL 库存。

| 面试问题 | 项目中的回答 |
| --- | --- |
| 生产者的 `acks=all` 确认了什么？ | broker 按 ISR 复制条件确认写入，持久性还取决于副本数和 `min.insync.replicas`。本地只有一个 broker。 |
| 消费者何时提交 offset？ | 关闭 Kafka 自动提交，容器用 `AckMode.RECORD`，监听方法成功返回后按记录提交。异常从事务方法抛出，由 Spring Kafka 执行重试。 |
| `RECORD`、`BATCH` 和 `MANUAL_IMMEDIATE` 有什么区别？ | `RECORD` 以成功处理的单条记录为提交单位，`BATCH` 按 poll 批次，`MANUAL_IMMEDIATE` 由监听器显式确认，在 consumer 线程调用时立即提交。参考文档的手动 ack 示例可以用来对照当前代码。 |
| 数据提交了，提交位点前进程崩溃怎么办？ | 记录会再次投递。已有领券记录先被识别，唯一索引兜底并发冲突。首次发券和扣库存都在同一事务里，异常整笔回滚。 |
| 重试耗尽怎么办？ | 当前默认有限重试并记录 topic、partition、offset 和 key。下一步引入 DLT、告警、人工重放及对账。错误分类防止无效消息反复执行。 |
| Kafka producer 幂等能替代发券幂等吗？ | Producer 幂等约束的是 broker 的写入重试。发券幂等由 MySQL 的业务唯一键和事务实现。 |
| Lua 成功后进程退出，或者 Kafka 发布超时怎么办？ | 此时 Redis 和 Kafka 之间存在故障窗口。当前会保留不确定的预扣状态。改进方向是持久化预扣记录与可重试发布任务，再按发券和消息状态对账补偿。先确定最终是否已发券，再决定是否回补。 |

[Spring Kafka 2.8 消费、异常和恢复](https://docs.spring.io/spring-kafka/docs/2.8.x/reference/html/)

验证时先检查一条消息对应一条玩家券，再重放相同事件、并发抢领同一个活动，以及模拟数据库异常。对照 MySQL 事务前后的领券记录与库存。后续单独练习恢复前后的 offset、DLT payload、重放条件和 Redis 补偿。如果用 DLT 承接失败，失败记录应足够做对账，恢复成功后再允许跳过原记录。

口述示例：“接口把玩家券写入和库存扣减放到 Kafka 消费侧。MySQL 事务提交后才成功结束消费方法。遇到重复投递，通过玩家与活动的唯一约束及事务保证同一领取请求只扣一次库存。”

## 3. Gateway 统一路由与二级限流

后端已按登录玩家和活动使用 Redis 滑动窗口限速。[Gateway](../gateway-service/) 位于 Nginx 和 Spring Boot 之间，对抢券路由按来源 IP 使用令牌桶限速。口述时沿着一次请求走完，说明进入后端后何时由 Lua 判定库存与一人一券。[目标架构](architecture.md#网关与前端规划)

## 4. JMeter 与全链路验证

先用 GameSecKill API 测基线，再在网关接入后按同一负载复测。面试时分开讲 HTTP 受理延迟、到账可查延迟、最终落库率和库存对账。性能数字使用带环境和对照条件的本项目实测。[测试设计](architecture.md#jmeter-压测方案)

## 5. React + TypeScript 与客服

React、TypeScript 和 React Router 实现活动目录、登录、抢券反馈与到账查询。Vite 用于开发和构建，部署时 Nginx 提供静态资源，API 交给 Gateway。[前端规划](architecture.md#网关与前端规划)

启用本地客服后，沿着 `ChatController → ConsultantService → AiConfig` 查看工具注册，再看 `RedisChatMemoryStore` 的短期会话。DeepSeek 通过 Function Calling 查询活动规则、适用皮肤与本人领券结果。用户身份来自后端会话，业务工具返回实时结果。

## 简历讲解顺序

- 网关统一路由与二级限流。讲清来源限流、用户限流和 Lua 业务校验各自发生的位置。
- 热点优惠券抢领。顺着 Redis 预扣、Kafka 确认、消费事务和数据库唯一索引讲。
- 多级缓存优化。讲清本地刷新、Redis TTL 和三档读路径的压测对照。
- Agent 客服。解释对话记忆与工具调用分别承担的职责。
- JMeter 全链路验证。说明场景、负载、两段延迟、最终到账和对账证据。
