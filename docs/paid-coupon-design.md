# 付费秒杀券设计

[确认范围与验收](../specs/paid-coupon/spec.md) · [业务接口和时序图](architecture.md) · [测试数据](../perf/jmeter/README.md)

## 数据迁移

停写旧库，排空旧队列并核对库存。在同一 MySQL 实例创建 user_db、campaign_db、coupon_db、order_db，分别执行各服务的 src/main/resources/schema.sql，跳过演示数据。使用空的 Redis 命名空间，启动服务前执行 [import-claims.sql](../deploy/import-claims.sql)。

历史活动初始配额取原剩余库存加已发券数。历史免费券保留原编号和发放时间，并生成 ISSUED 预占记录，不派生付款流水。首次启动由 Reservations.warm 恢复库存、活动窗口和有效用户。使用 [verify.sql](../perf/jmeter/verify.sql) 对账。
