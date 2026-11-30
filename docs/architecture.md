# GameSecKill 架构

[中文](architecture.md) · [English](architecture.en.md) · [README](../README.md)

## 当前架构

GameSecKill 以游戏商城限时皮肤券为目标场景。当前仓库提供 TokenFlash 运行基线，下文保留实际代码、路径与接口，便于先复现现有链路。

运行基线为 Java 17、Spring Boot 2.7.18、MyBatis-Plus 3.5.3.1、MySQL Connector/J 8.0.33、Spring Kafka 2.8.11、Caffeine 2.9.3、Redisson 3.17.7。LangChain4j 1.0.1 用于本地客服参考。

| 业务概念 | 当前实现 |
| --- | --- |
| 模型供应商 | `tb_shop`，演示数据包含文本、推理、多模态三类 |
| Token 包商品 | `tb_voucher.token_units` 表示每包额度，`pay_value` 和 `actual_value` 以分计价 |
| 活动库存 | `tb_seckill_voucher.stock` 是 MySQL 持久库存，Redis 保存实时秒杀预扣库存 |
| 订单 | `tb_voucher_order`，唯一键覆盖用户 ID 和包 ID，订单号通过 JSON 字符串返回 |
| HTTP 入口 | `GET /token-packs/list/{providerId}`、`POST /token-pack-orders/seckill/{id}`、`GET /token-pack-orders/{id}` |
| 登录态 | Redis Hash → `RefreshTokenInterceptor` → `UserHolder` → `LoginInterceptor` |

目录库存是查询时的快照；用户抢购时由 Lua 校验实时库存。

## 架构与请求流程

TokenFlash 是按业务域组织的 Spring Boot 单体。查功能时先选业务包，再沿 Controller → Service → Mapper 阅读。Kafka 消费者运行在同一应用内，用独立的 MySQL 事务创建订单并扣库存。

```mermaid
flowchart TD
    B["浏览器"] --> N["Nginx"]
    N --> UI["frontend/html/tokenflash"]
    N -->|"/api/"| M["Spring MVC"]
    M --> U["user · 登录与会话"]
    U --> R[(Redis)]
    M --> P["tokenpack · 目录"]
    P -->|caffeine| C["Caffeine L1"]
    P -->|redis| RC["Redis catalog cache"]
    C -->|miss| RC
    RC -->|miss| D[(MySQL)]
    P -->|mysql| D
    M --> S["seckill · reservePack"]
    S --> G["FlashSaleReservations"]
    G -->|"seckill.lua"| R
    S -->|"预扣成功"| K["OrderEventPublisher → Kafka"]
    K -->|"broker ACK"| ID["HTTP 返回订单号"]
    K --> L["OrderEventConsumer"]
    L --> T["persistReservedOrder"]
    T -->|"同一事务写订单、扣库存"| D
    M --> Q["seckill · queryOrderStatus"]
    Q --> D
```

当前关键入口见 [MVC 登录配置](../src/main/java/com/tokenflash/config/MvcConfig.java)、[目录缓存](../src/main/java/com/tokenflash/tokenpack/service/cache/TokenPackCatalogCache.java)、[秒杀 Controller](../src/main/java/com/tokenflash/seckill/controller/TokenPackOrderController.java)、[Lua 预扣](../src/main/resources/lua/seckill.lua)和 [Kafka 消费者](../src/main/java/com/tokenflash/infrastructure/mq/OrderEventConsumer.java)。

## 文件目录架构

```text
TokenFlash/
├── pom.xml
├── gateway/                     # 规划 · 独立网关及路由配置
├── perf/jmeter/                 # 规划 · JMX、测试数据与运行说明
├── frontend/
│   ├── app/                     # 规划 · React + TypeScript
│   ├── conf/nginx.conf
│   └── html/tokenflash/          # 目录、登录与静态资源
├── src/main/java/com/tokenflash/
│   ├── TokenFlashApplication.java
│   ├── user/                     # 登录、用户资料与请求上下文
│   │   └── auth/ · controller/ · dto/ · entity/ · mapper/ · service/
│   ├── tokenpack/                # 目录查询、目录缓存与活动库存
│   │   └── controller/ · entity/ · mapper/ · service/{cache,impl}/
│   ├── seckill/                  # 资格判定、订单查询与落库事务
│   │   └── controller/ · entity/ · mapper/ · service/impl/
│   ├── provider/                 # 供应商资料、分类与附近查询
│   ├── community/                # 笔记、关注与图片上传
│   ├── ai/                       # 本地客服、会话仓储与工具调用
│   │   └── config/ · controller/ · entity/ · mapper/ · repository/ · service/ · tools/
│   ├── infrastructure/
│   │   ├── cache/                # 通用缓存策略
│   │   ├── redis/                # 秒杀预扣、会话、签到与索引
│   │   ├── lock/                 # 分布式锁与 Redisson 配置
│   │   ├── limiter/              # 限流注解与切面
│   │   └── mq/                   # Kafka 发布、监听与重试配置
│   ├── config/                   # MVC、MyBatis 与异常处理
│   └── common/                   # 统一返回与共享类型
├── src/main/resources/
│   ├── application.yaml
│   ├── db/                       # 基础表、增量迁移与演示数据
│   ├── mapper/TokenPackMapper.xml
│   ├── lua/                      # 预扣、限流与解锁
│   └── static/consultant.html
├── src/test/java/com/tokenflash/
├── scripts/warm-token-pack.sh
├── docs/
└── .github/workflows/build.yml
```

## GameSecKill 目标架构

当前 Nginx 将 `/api/` 转发到 `:8081` 并去掉前缀。接入 Gateway 后，Nginx 将带 `/api` 的路径交给网关，网关匹配路由后再去掉一次前缀。网关是单独部署的 Spring Boot 应用，先将各路由指向同一个业务后端，使用匹配该网关 Spring Boot 版本的 Spring Cloud BOM。

```mermaid
flowchart TD
    UI["React + TypeScript"] --> N["Nginx"]
    J["JMeter · 目录 / 抢券 / 到账"] --> N
    N -->|"保留 /api"| G["Spring Cloud Gateway"]
    G -->|"抢券路由"| T["一级 · 来源 + 路由令牌桶"]
    T -->|"超限"| H["HTTP 429"]
    T -->|"放行"| W["Spring MVC · 登录与用户上下文"]
    G -->|"目录 / 到账 / 客服"| W
    W --> C["皮肤与活动目录"]
    C --> L["Caffeine L1"]
    L -->|"miss"| R["Redis L2"]
    R -->|"miss"| D[("MySQL")]
    W --> S["抢券 · 二级 Redis 滑动窗口"]
    S -->|"超限"| H
    S -->|"放行"| A["Redis Lua · 活动 / 余量 / 一人一券"]
    A -->|"预扣成功"| K["Kafka 发券事件"]
    K -->|"broker ACK"| I["返回领券请求 ID"]
    K --> O["发券消费者"]
    O -->|"用户券写入 + 条件扣减"| D
    W --> Q["按当前用户查询到账"]
    Q --> D
    W --> F["客服 · DeepSeek / Function Calling"]
    F --> C
    F --> Q
```

- **一级限流**。Gateway 仅对抢券路由启用令牌桶，来源地址由受信任的 Nginx 转发。若采用 Redis 共享桶，将网关限流命令计入压测的 Redis 总操作量。
- **二级限流**。后端恢复登录身份后，按用户和活动限制请求频率。通过限流的请求再由 Lua 检查活动窗口、余券和一人一券。Kafka 确认后返回请求 ID，消费者持久化后才显示到账。
- **客服**。LangChain4j 调用 DeepSeek API，Redis 保存短期会话。只读工具查询规则和适用皮肤，领券结果按已登录用户的权限查询。

### 接口迁移

当前接口列为 Nginx 对外地址，Controller 实际接收去掉 `/api` 后的路径。右列是拟公开的 GameSecKill API。

| 能力 | 当前演示 | GameSecKill 目标 |
| --- | --- | --- |
| 登录 | `POST /api/user/login` | `POST /api/user/login` |
| 活动目录 | `GET /api/token-packs/list/{providerId}` | `GET /api/skin-campaigns` |
| 提交抢券 | `POST /api/token-pack-orders/seckill/{id}` | `POST /api/skin-campaigns/{campaignId}/claims` |
| 查询本人到账 | `GET /api/token-pack-orders/{id}` | `GET /api/coupon-claims/{claimId}` |
| 客服 | `/api/chat`（本地 profile） | `POST /api/support/chat` |

[Spring Cloud Gateway](https://spring.io/projects/spring-cloud-gateway/) · [Spring Boot 与 Spring Cloud 版本对应表](https://spring.io/projects/spring-cloud/)

## JMeter 压测方案

先用现有接口记录基线，加入网关后用同一套负载复测。游戏接口迁移后复用场景和断言，生成 GameSecKill 的报告。

| 场景 | 负载与验收口径 |
| --- | --- |
| 目录缓存对照 | 固定供应商或活动 ID 分布、并发和测量窗口。分别测 `mysql`、`redis`、`caffeine`，分开记录冷启动与预热。汇总 QPS、P95/P99、L1 命中率、Redis 操作量和 MySQL 查询量。 |
| 并发抢券与落库 | 首轮用 100 个预登录账号争抢 20 份库存，并追加同账号并发重试。正确性测试单独调高或关闭限流阈值，确保请求到达 Lua 校验。消费完成后预期 20 条用户券、重复 0、MySQL 库存扣减 20。另用高库存场景测稳态吞吐，避免售罄响应主导指标。 |
| 网关限流对照 | 使用相同请求分布对比一级限流开关和后端限流效果。记录各层 429、到达后端的流量、Redis 总操作量和接口延迟。区分售罄、重复领取、限流拒绝与系统错误。 |
| 异步到账 | 从 Nginx 提交请求，提取领券请求 ID 并以固定间隔轮询。分别统计提交 HTTP 的 P95/P99 和提交至首次可查询到账的 P95/P99。附上 Kafka lag 与最终落库率（已到账请求 ÷ 已受理请求）。 |

使用 JMeter CLI 运行测试，保留版本、硬件配置、并发、预热、持续时间、初始库存和缓存模式。计划把 JMX、测试数据和运行说明放在 `perf/jmeter/`，每次运行保留 JTL 与 HTML 报告，发布结果时附复现参数和对账数据。当前性能数字待实测。

[JMeter CLI](https://jmeter.apache.org/usermanual/get-started.html) · [JMeter HTML 报告](https://jmeter.apache.org/usermanual/generating-dashboard.html)

## React 全栈方案

```mermaid
flowchart LR
    U[用户浏览器] -->|HTTPS| N[Nginx]
    N -->|"静态文件 / SPA 回退"| Web["React + TypeScript SPA"]
    Web -->|"同源 /api"| N
    N -->|"保留 /api"| G["Spring Cloud Gateway"]
    G -->|"匹配路由并去掉 /api"| S["Spring Boot / MVC · :8081"]
    S --> L["Caffeine L1"]
    S --> R[(Redis)]
    L --> R
    S --> K[Kafka]
    K --> C[订单消费者]
    S --> M[(MySQL)]
    C --> M
    S -. 后续增量 .-> A[Function Calling]
```

```text
frontend/
  app/                       拟新增 React + TypeScript 应用
    src/
      api/                   HTTP 客户端、目录和订单接口
      routes/                目录、登录、订单详情路由
      auth/                  登录会话与 React Context
      features/
        catalog/             皮肤与活动展示
        orders/              抢券反馈、到账状态和轮询
      components/            跨页面复用组件
    vite.config.ts
  conf/                      Nginx 提供 dist、将 /api 交给 Gateway
  html/tokenflash/           迁移期间的静态演示
src/main/                    现有 Java 服务端与迁移脚本
```

1. 先确定三条 API 的字段和错误语义。领券请求 ID 使用 `string`，状态区分已到账与暂未查到。
2. 用 React、TypeScript 和 React Router 实现活动目录、登录和到账页。用 React Context 共享登录会话，组件和业务逻辑使用 Hooks。开发环境由 Vite 代理 `/api`。
3. 用 Vite 构建 `frontend/app/dist/` 后交给 Nginx，静态路由使用 `try_files $uri $uri/ /index.html`，`/api/` 转发到 Gateway。用端到端测试走一遍登录、抢券和到账查询。
4. 保留 Spring Boot 单体与单独的 Kafka 消费线程。要扩展时先测量目录命中率、Kafka lag 和 MySQL 事务延迟，再判断是否拆分。

前端与后端保持同源，减少部署时的跨域配置。缓存与消息队列继续由后端负责。React 前端、Gateway 接入及游戏客服工具属于后续阶段。[React TypeScript 指南](https://react.dev/learn/typescript) · [Vite 指南](https://vite.dev/guide/) · [React Router 指南](https://reactrouter.com/start/declarative/installation)
