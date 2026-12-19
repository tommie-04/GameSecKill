# 付费秒杀券设计

[确认范围与验收](../specs/paid-coupon/spec.md) · [业务接口和时序图](architecture.md) · [测试数据](../perf/jmeter/README.md)

## 数据库部署 / Database deployment

|Service|Compose host|Local port|Schema|Account|Tables|
|---|---|---:|---|---|---|
|user|mysql-user|13361|user_db|user_app|tb_user, tb_user_info|
|campaign|mysql-campaign|13362|campaign_db|campaign_app|skin, skin_campaign, campaign_skin, catalog_invalidation|
|coupon|mysql-coupon|13363|coupon_db|coupon_app|campaign_stock, reservation, coupon_claim, skin_purchase, outbox|
|order|mysql-order|13364|order_db|order_app|purchase_order, outbox|

容器内通过各自的主机名和 3306 端口访问。IDEA 使用 127.0.0.1 和上表端口。四个进程与数据卷独立，仍共享宿主机资源。客服经 OpenFeign 查询，网关用 Redis 会话。活动 ID 关联目录和库存，预占 ID 贯穿订单和到账，跨实例用业务 ID 和事件关联。

Set USER_DB_PASSWORD, CAMPAIGN_DB_PASSWORD, COUPON_DB_PASSWORD and ORDER_DB_PASSWORD before first boot. Compose falls back to MYSQL_PASSWORD, then local-demo. For standalone Java use MYSQL_PASSWORD per process. Use the same Compose project name and credentials on subsequent runs.

## 从单实例四库迁移 / Split an existing installation

全新安装直接运行 scripts/start.sh。旧版升级先暂停入口并排空消息，保留旧 MySQL 容器运行。首次创建目标卷之前，在原 Compose 项目名下执行以下命令。脚本停止业务写入、复制数据并逐表核对行数和校验值，保留旧容器和卷。迁移期间禁止其他客户端写库。

For an existing four-schema deployment only, drain writes and messages. Keep the old MySQL container running, use the original COMPOSE_PROJECT_NAME and run the split once before creating any target volumes. The script retains the stopped source and verifies each copy. Run reconciliation after consumers catch up.

```sh
./scripts/split-mysql.sh
./scripts/start.sh
python3 perf/jmeter/verify.py
```

## 更早的免费券版本迁移

以下 SQL 只在同一临时实例中整理旧数据，再将四个业务库分别导入对应实例。

停写旧库，排空旧队列并核对库存。在同一 MySQL 实例创建 user_db、campaign_db、coupon_db、order_db，分别执行各服务的 src/main/resources/schema.sql，跳过演示数据。使用空的 Redis 命名空间，启动服务前执行 [import-claims.sql](../deploy/import-claims.sql)。

历史活动初始配额取原剩余库存加已发券数。历史免费券保留原编号和发放时间，并生成 ISSUED 预占记录，不派生付款流水。首次启动由 Reservations.warm 恢复库存、活动窗口和有效用户。使用 [verify.py](../perf/jmeter/verify.py) 对账。

## 单游戏目录升级 / Single-game catalog upgrade

`./scripts/start.sh` 在 MySQL 就绪后运行 `scripts/migrate-skin-catalog.sh`，旧目录按皮肤名称分组生成 `skin_id`，保留原活动 ID、库存及时间，移除旧游戏字段。全新库直接初始化新结构。已有部署手动升级时先停止业务入口再执行迁移脚本。

The startup script runs the catalog migration after MySQL is ready. Existing campaign IDs, allocations and sale windows are preserved; skin IDs are assigned by skin name. Stop application traffic before running the migration manually. Fresh databases already have the updated schema.

已确认的七款皮肤、四种券、游客身份、购物车及缓存失效补偿见 [商城规格](../specs/storefront/spec.md)。旧版启动脚本先迁移皮肤目录，再执行 storefront 迁移；库存、预占和订单 ID 保留，示例活动适用规则更新。
