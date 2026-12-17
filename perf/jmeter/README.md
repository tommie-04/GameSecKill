# GameSecKill 本地测试记录

2026-12-16，macOS，Docker Desktop 3.825 GiB，JDK 17，JMeter 5.6.3 与服务同机。入口经过 Nginx 和 Gateway。独立活动查询时保留 MySQL、Nacos、Kafka、Redis、网关、活动服务及 Nginx。切换模式后先请求目录确认已就绪。每组 4 线程，1 秒启动，25 次循环，3 条活动。吞吐按首个样本起点至最后样本结束计算，P99 取升序第 99 个样本。

|查询模式|成功|请求/秒|平均 ms|P99 ms|
|---|---:|---:|---:|---:|
|MySQL|100/100|109.6|8.66|38|
|Redis|100/100|125.2|5.41|16|
|Caffeine + Redis|100/100|112.2|5.12|43|

短测受线程启动、连接建立及同机资源竞争影响。二级缓存平均延迟最低，尾延迟最高。吞吐上限及稳定收益尚无结论。前一次全服务探索性测试出现超时和 503，循环超出预期后人工停止。上表采用修正后的固定样本。

## 复现

从仓库根目录执行，确保 jmeter 在 PATH 中。每轮等待活动 API 成功。可将 CACHE_MODE 改为 redis 或 caffeine。

```sh
CACHE_MODE=mysql docker compose up -d --no-deps --force-recreate campaign
PLAYERS=4 LOOPS=25 ./perf/jmeter/run.sh
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot' < perf/jmeter/verify.sql
```

抢购实测使用隔离环境中 8 个不同 Redis 测试会话，单一来源，1 秒启动，每人请求一次。将 SESSION_PREFIX 设为测试令牌的共同前缀，编号从 1 开始。仅在演示库使用，操作会预占真实测试库存。

```sh
PLAYERS=8 LOOPS=1 METHOD=POST API_PATH=skin-campaigns/103/claims ./perf/jmeter/run.sh
PLAYERS=8 LOOPS=1 API_PATH=orders ./perf/jmeter/run.sh
```

8/8 受理，平均 211.38 ms，最大 527 ms。订单列表 8/8 查询成功，另经 SQL 确认 8 笔待支付。活动 103 初始 40，剩余 32。将这 8 条测试订单的到期时间调至过去，定时扫描和异步释放后 MySQL 和 Redis 均为 40。另两次完整流程各发放并核销 1 张，活动 101、102 分别余 49、29。对账无重复券、无状态冲突、无未发送事件。8 个样本只验证功能。持续饱和压测需独立采样。

## 建单提交实验

设置 GSK_BENCH=true，运行 order-service 的 DeliveryExperimentTest，使用隔离 MySQL、Redis、Kafka。单线程，每种方式预热 10 次，采样 100 次。每组最终核验 110 笔订单。以下时间从资格判断完成后开始，分别止于订单事务提交、Kafka ACK、本地消息行提交。实验复用订单库的同结构 outbox，排除资格判断、预占写入、网络入口和后续消费时间。

|提交方式|平均 ms|P99 ms|
|---|---:|---:|
|同步建单|4.923|15.282|
|直接 Kafka|3.370|58.165|
|本地消息表|1.196|2.310|

三个计时终点对应不同的持久化结果。端到端到账时间还包括调度、消费、用户支付和发券。此处只能用于讨论请求线程等待哪一步。

## 从提交到到账

隔离 Compose 启用 web、gateway、coupon、order 及中间件。通过测试会话串行模拟 10 名玩家，从抢购请求发出开始计时，每 50 ms 轮询，看到订单立即模拟支付。包含首笔冷启动，排除玩家思考时间。[逐笔采样](results/receipt.csv)。

|观察终点|均值 ms|中位数 ms|最大值 ms|
|---|---:|---:|---:|
|拿到预占 ID|156.82|21.45|1291.5|
|查到订单|419.14|149.60|2727.1|
|查到已发券|569.30|299.45|3020.6|

10/10 到账。103 活动剩余 30，预占 0，已发 10，合计 40。两库待发消息 0，状态冲突和重复券均为 0。样本量仅适合验证链路。

## 限流对照

固定同一来源、玩家、活动、时间点，执行 Gateway 依赖中的令牌桶脚本及业务窗口脚本。每组独立 Redis Key。40 次请求无限流放行 40，单级放行 20，二级放行 8。对应拒绝率 0%、50%、80%。该实验只比较限流决策，不含 HTTP 和库存校验。

从仓库根目录执行。第一条需要已构建网关和独立 Redis，第二条会在测试 Compose 活动 103 消耗 10 张券，第三条对账。

```sh
REDIS_PORT=6379 bash perf/jmeter/limits.sh
python3 perf/jmeter/receipt.py
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot' < perf/jmeter/verify.sql
```
