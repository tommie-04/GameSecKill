# 代码阅读路线

按 [面试手册](interview-roadmap.md) 的章节复习。每次先画一条请求路径，再做一次故障推演。

|问题|源码入口|验证|
|---|---|---|
|请求交给谁|[Gateway](../gateway-service/README.md)|发现两个实例并摘除下线实例|
|最后一张归谁|[券服务](../coupon-service/src/main/)|查 limiter.lua、seckill.lua、release.lua，复跑 ReservationTest|
|消息重复会怎样|[Outbox](../common/src/main/) → [订单](../order-service/src/main/)|追踪同一个预占 ID，模拟重复消息与关单|
|为什么目录允许短暂旧数据|[活动](../campaign-service/src/main/)|比较本地刷新和跨实例失效|
|客服能否查别人|[工具](../support-service/src/main/)|沿 SupportConversation 追踪登录令牌|
|怎样验证结果|[实测报告](../perf/jmeter/README.md)|分别核对响应、最终到账和数据库|
