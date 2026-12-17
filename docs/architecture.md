# GameSecKill 架构

[中文](architecture.md) · [English](architecture.en.md) · [README](../README.md)

## 当前架构

GameSecKill 是按业务域组织的 Spring Boot 应用。Nginx 提供静态商城，并把 `/api/` 转发到 Gateway（8082），网关去掉前缀后转发到业务服务（8081）。活动目录支持 MySQL 直读、Redis 回源与 Caffeine + Redis 两级缓存。秒杀资格与实时库存由 Redis Lua 判断。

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
    N -->|"/api/"| GW["Gateway :8082"] --> S["Spring MVC :8081"]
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

按 Git 跟踪的文件展开。路径中的说明对应当前代码，JMeter 的占位目录标为规划骨架。

### 仓库、资源和测试

```text
GameSecKill/
├── .github/  GitHub 自动化配置
│   └── workflows/  CI 工作流目录
│       └── build.yml  启动 MySQL、Redis、Kafka，初始化测试数据并运行 Maven verify
├── .gitignore  排除构建产物、IDE 文件、日志和本地配置
├── README.en.md  英文项目主页与启动说明
├── README.md  中文项目主页与启动说明
├── docs/  架构与学习文档
│   ├── architecture.en.md  英文架构、API、目录与后续规划
│   ├── architecture.md  中文架构、API、目录与后续规划
│   ├── interview-roadmap.md  实现顺序、阶段验收、八股与面试钩子
│   └── learning-guide.md  按项目主题整理的学习与面试笔记
├── frontend/  当前静态商城和 Nginx 配置
│   ├── conf/  Nginx 部署配置
│   │   ├── mime.types  由 Nginx 加载的扩展名与媒体类型映射
│   │   └── nginx.conf  监听 8080，提供商城页面，将 /api/ 原样代理到 8082
│   └── html/  Nginx 静态文件
│       └── gameseckill/  商城站点根目录
│           ├── assets/  商城脚本、样式与图片
│           │   ├── night-duelist.jpg  商城宣传图
│           │   ├── store.css  商城页面布局和响应式样式
│           │   └── store.js  请求后端 API，管理登录态、活动列表、抢券、到账和流式客服
│           └── index.html  活动列表、登录、抢券结果和客服界面
├── gateway-service/  Spring Cloud Gateway
│   ├── README.md  Block 1A
│   ├── pom.xml  Spring Boot + Spring Cloud BOM
│   └── src/
│       ├── main/  GatewayApplication.java + application.yml
│       └── test/  GatewayRoutesTest.java
├── perf/  性能验证资料
│   └── jmeter/  规划骨架，存放压测计划与数据
│       ├── README.md  JMeter 目录约定和采集指标
│       ├── fixtures/  预留测试账号和库存数据目录
│       │   └── .gitkeep  让 Git 保留空数据目录
│       └── plans/  预留 JMX 测试计划目录
│           └── .gitkeep  让 Git 保留空计划目录
├── pom.xml  Maven 依赖、Java 版本与 Spring Boot 打包配置
├── scripts/  本地运维脚本
│   └── warm-skin-campaign.sh  从 MySQL 读取活动窗口和库存，初始化 Redis 秒杀键
└── src/  Maven 源码与测试
    ├── main/  应用源码和运行资源
    │   ├── resources/  运行配置、SQL、Lua 和客服提示词
    │   │   ├── application-consultant-local.yaml  客服本地 profile 将后端绑定到回环地址
    │   │   ├── application.yaml  服务端口、中间件连接、缓存、限流及客服配置
    │   │   ├── db/  MySQL 初始化资料
    │   │   │   ├── schema.sql  创建用户、活动、库存、领券表及业务唯一约束
    │   │   │   └── skin-campaign-demo.sql  插入可浏览和预热的演示活动与库存
    │   │   ├── lua/  在 Redis 执行的业务脚本
    │   │   │   ├── limiter.lua  维护滑动窗口并判断请求是否超限
    │   │   │   └── seckill.lua  原子检查活动时间、余券与重复领取，并预扣库存
    │   │   ├── mapper/  MyBatis 自定义 SQL
    │   │   │   └── SkinCampaignMapper.xml  联合活动和库存表，支持按游戏查询
    │   │   └── system.txt  客服系统提示词，规定工具使用和回答范围
    │   └── java/com/gameseckill/  Java 根包，详细文件见下方
    └── test/java/com/gameseckill/  应用测试根包
        ├── GameSecKillApplicationTests.java  验证并发生成的 Redis ID 不重复
        ├── NormalTest.java  演示连续签到位图计数
        └── seckill/  抢券业务集成测试
            └── CouponClaimFlowTest.java  覆盖目录、登录要求、限流、Kafka 发券、重复消费与本人到账查询
```

### Java 包与业务入口

```text
backend/src/main/java/com/gameseckill/
├── GameSecKillApplication.java  启动 Spring Boot，扫描 Mapper 并启用 Kafka 与重试支持
├── ai/  可选 DeepSeek 客服
│   ├── config/  模块配置
│   │   ├── AiConfig.java  组装 DeepSeek 流式模型、LangChain4j 工具和 Redis 会话窗口
│   │   └── DeepSeekHttpClientBuilder.java  为直连 DeepSeek 的流式请求关闭思考模式，适配工具续跑
│   ├── controller/  HTTP 请求入口
│   │   └── ChatController.java  处理客服 HTTP 请求，捕获登录身份并返回文本流
│   ├── repository/  持久化适配
│   │   └── RedisChatMemoryStore.java  读写有过期时间的 Redis 聊天记录
│   ├── service/  业务服务接口或实现契约
│   │   ├── ConsultantService.java  LangChain4j 生成的客服服务接口
│   │   └── SupportConversation.java  组合用户 ID 与会话 UUID 来隔离聊天
│   └── tools/  模型工具
│       └── CouponSupportTools.java  复用活动目录和当前用户到账服务，提供只读模型工具
├── campaign/  活动目录、库存表访问与多级缓存
│   ├── controller/  HTTP 请求入口
│   │   └── SkinCampaignController.java  公开活动列表接口，接受可选 gameId
│   ├── entity/  数据库或业务实体
│   │   ├── FlashSaleStock.java  映射持久库存和活动窗口
│   │   └── SkinCampaign.java  活动记录与查询结果中的展示库存、活动时间
│   ├── mapper/  MyBatis-Plus 数据访问接口
│   │   ├── FlashSaleStockMapper.java  访问 campaign_stock
│   │   └── SkinCampaignMapper.java  声明列表查询和活动表访问，列表 SQL 在 XML
│   └── service/  业务服务接口或实现契约
│       ├── IFlashSaleStockService.java  持久库存服务接口
│       ├── ISkinCampaignService.java  活动查询和创建接口
│       ├── cache/  目录缓存读路径
│       │   └── SkinCampaignCatalogCache.java  选择 MySQL、Redis 或 Caffeine + Redis 读取路径
│       └── impl/  业务服务实现
│           ├── FlashSaleStockServiceImpl.java  发券事务通过它条件更新库存
│           └── SkinCampaignServiceImpl.java  调用缓存查目录，在事务内创建活动及库存
├── common/  共享接口返回和常量
│   ├── SystemConstants.java  定义自动生成昵称的前缀
│   └── dto/  请求或响应数据对象
│       └── Result.java  封装 API 成功、数据与错误信息
├── config/  Spring Web 与数据访问的全局配置
│   ├── MvcConfig.java  配置会话恢复、登录拦截顺序与公开路径
│   ├── MybatisConfig.java  注册 MyBatis-Plus 分页拦截器
│   └── WebExceptionAdvice.java  处理限流 429 和服务运行异常
├── infrastructure/  跨业务的技术组件
│   ├── cache/  缓存配置绑定
│   │   └── SkinCampaignCacheProperties.java  绑定目录缓存模式与刷新、过期参数
│   ├── limiter/  抢券滑动窗口限流
│   │   ├── ClaimRateLimiter.java  按玩家和活动构造 Redis 键并执行 limiter.lua
│   │   └── exception/  限流异常类型
│   │       └── RateLimitException.java  由全局异常处理转换成 HTTP 429
│   ├── mq/  Kafka 发布、消费与错误处理
│   │   ├── ClaimEventConsumer.java  接收领券消息并调用 MySQL 发券事务
│   │   ├── ClaimEventPublisher.java  发布领券事件并等待 Broker ACK
│   │   └── KafkaConfig.java  配置消费失败退避与重试处理
│   └── redis/  Redis 业务适配
│       ├── FlashSaleReservations.java  装载 seckill.lua，传入活动时间窗口、库存和领券集合键
│       ├── RedisConstants.java  集中管理 Redis 键前缀与会话 TTL
│       ├── RedisIdWorker.java  用时间与 Redis 自增序列生成领券 ID
│       ├── SignInCalendar.java  用 Redis 位图记录签到并计算连续天数
│       └── UserSessionStore.java  保存验证码，并保存、恢复和续期登录会话
├── seckill/  抢券、发券和到账查询
│   ├── controller/  HTTP 请求入口
│   │   └── CouponClaimController.java  接收抢券与到账查询请求
│   ├── entity/  数据库或业务实体
│   │   └── CouponClaim.java  领券记录，同时用作 Kafka 消息载荷
│   ├── mapper/  MyBatis-Plus 数据访问接口
│   │   └── CouponClaimMapper.java  查询和写入 coupon_claim
│   └── service/  业务服务接口或实现契约
│       ├── ICouponClaimService.java  提交、查询和消费者发券接口
│       └── impl/  业务服务实现
│           └── CouponClaimServiceImpl.java  串联用户限流、Lua 预扣、Kafka 发布，负责发券事务和本人查询
└── user/  登录、用户资料和签到
    ├── auth/  输入校验和当前用户请求上下文
    │   ├── LoginInterceptor.java  保护需登录的接口，未登录返回 401
    │   ├── PasswordEncoder.java  密码散列与匹配工具；当前登录走验证码
    │   ├── RefreshTokenInterceptor.java  恢复 Redis 会话、续期，结束请求时清理用户上下文
    │   ├── RegexPatterns.java  定义手机号等格式校验规则
    │   ├── RegexUtils.java  提供手机号、邮箱和验证码校验帮助方法
    │   └── UserHolder.java  用 ThreadLocal 保存当前请求用户
    ├── controller/  HTTP 请求入口
    │   └── UserController.java  验证码、登录、用户资料、签到等 /user 请求入口
    ├── dto/  请求或响应数据对象
    │   ├── LoginFormDTO.java  登录请求字段
    │   └── UserDTO.java  用于 Redis 会话和返回给调用方的用户摘要
    ├── entity/  数据库或业务实体
    │   ├── User.java  映射 tb_user 账户数据
    │   └── UserInfo.java  映射 tb_user_info 资料数据
    ├── mapper/  MyBatis-Plus 数据访问接口
    │   ├── UserInfoMapper.java  访问用户资料表
    │   └── UserMapper.java  访问用户账户表
    └── service/  业务服务接口或实现契约
        ├── IUserInfoService.java  用户资料服务接口
        ├── IUserService.java  验证码、登录与签到接口
        └── impl/  业务服务实现
            ├── UserInfoServiceImpl.java  提供资料表查询等持久化操作
            └── UserServiceImpl.java  校验验证码、查询或创建账户、写会话并处理签到
```

页面交互从 [store.js](../frontend/html/gameseckill/assets/store.js) 找起。目录查询顺着 [SkinCampaignController](../backend/src/main/java/com/gameseckill/campaign/controller/SkinCampaignController.java) → `SkinCampaignServiceImpl` → [SkinCampaignCatalogCache](../backend/src/main/java/com/gameseckill/campaign/service/cache/SkinCampaignCatalogCache.java) 阅读。抢券从 [CouponClaimController](../backend/src/main/java/com/gameseckill/seckill/controller/CouponClaimController.java) 进入 `CouponClaimServiceImpl`，经 [Lua 预扣](../backend/src/main/resources/lua/seckill.lua) 后发布 Kafka 事件。到账写入由 [ClaimEventConsumer](../backend/src/main/java/com/gameseckill/infrastructure/mq/ClaimEventConsumer.java) 调用同一 Service 的事务入口。

## 网关与前端规划


保留上一节 API。Nginx 把完整的 `/api` 路径交给网关，由网关匹配路由并去掉前缀。Gateway 的令牌桶按来源与路由限流，业务层继续按已登录玩家与活动限流。令牌桶存放在 Redis，JMeter 统计两层 Redis 操作量。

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
| `gateway-service/` | 独立网关、路由与令牌桶配置 |
| `perf/jmeter/` | JMX 计划、测试账号数据和运行说明 |

[Spring Cloud Gateway](https://spring.io/projects/spring-cloud-gateway-service/) · [Spring Boot 与 Spring Cloud 版本对应表](https://spring.io/projects/spring-cloud/)

## JMeter 压测方案

先直连业务服务，再经网关重放同一负载。

| 场景 | 负载与验收 |
| --- | --- |
| 目录缓存对照 | 固定活动 ID 分布、并发和测量窗口。分别测 `mysql`、`redis`、`caffeine`，单列冷启动与预热。记录 QPS、P95/P99、L1 命中率、Redis 操作量和 MySQL 查询量。 |
| 抢券正确性 | 100 个预登录账号争抢 20 份券，并追加同账号并发重试。等待消费追平后，预期 20 条玩家券、0 条重复、持久库存扣减 20。稳态吞吐使用独立高库存场景。 |
| 限流对照 | 使用相同分布比对启用网关限流前后的后端流量、HTTP 429、Redis 操作量和延迟。分开记录售罄、重复、限流和系统错误。 |
| 异步到账 | 提取请求 ID 并以固定间隔轮询，分开记录提交 HTTP 的 P95/P99 和首次可见到账的 P95/P99，以及 Kafka lag 与最终到账率。 |

JMeter 以 CLI 模式运行。每轮保存版本、机器规格、并发、预热、持续时间及初始库存，保留 JTL、HTML 报告与 MySQL 对账记录。性能结果以实测为准。[JMeter CLI](https://jmeter.apache.org/usermanual/get-started.html) · [JMeter HTML 报告](https://jmeter.apache.org/usermanual/generating-dashboard.html)

先把 Gateway 与现有抢券服务作为两个独立部署单元，使用固定上游地址。网关按自己的 Spring Boot 版本选 Spring Cloud BOM。测量目录读负载后，再决定是否独立部署目录服务。
