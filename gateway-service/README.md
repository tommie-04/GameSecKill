# Gateway · 跟踪一次抢券

1. [Nginx](../deploy/nginx.conf) 转发 POST /api/skin-campaigns/101/claims，覆盖客户端传入的来源。
2. [路由](src/main/resources/application.yml) 匹配请求方法与路径。SessionFilter 校验 Redis 登录会话。抢购路由按来源执行令牌桶，StripPrefix 移除 /api。
3. [discovery](src/main/resources/application-discovery.yml) 使用 lb://coupon-service，LoadBalancer 从 Nacos 发现的实例中选择目标。直接启动默认走本机端口。
4. 券服务通过 Spring AOP 拦截 `@ClaimRateLimited`，按玩家和活动执行滑动窗口，随后校验库存与资格。登录失败返回 401，超限返回 429。

[路由与发现测试](src/test/java/com/gameseckill/gateway/) · [限流实验](../perf/jmeter/README.md) · [完整时序](../docs/architecture.md)
