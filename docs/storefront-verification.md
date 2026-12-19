# Storefront verification · 2026-12-19

新需求与规则见 [商城规格](../specs/storefront/spec.md)。

|验证项|实际结果|
|---|---|
|Java 17 Maven 模块 verify|Gateway 5、user 2、campaign 6、coupon 4、order 2、support 3 项测试通过，Nacos 双实例测试和单独性能实验按开关跳过|
|React + TypeScript|生产构建通过，7 张原创皮肤图已打包|
|Nginx → Gateway → Nacos → 服务|实际 Docker 隔离环境通过活动及皮肤查询、独立游客身份、抢券、异步建单和模拟支付|
|Redis Lua|24 个请求竞争库存 1 时只有一个成功；同用户可提交多个独立预占|
|库存及消息对账|活动 102 初始 30，测试两次成交后余额 28、已发券 2；其他活动库存不变；两服务待发消息 0|
|购物车|两款皮肤 ¥129 + ¥89，应用 ¥60 券，结算 ¥158；他人券及已核销券拒绝，重复结算返回同一记录|
|活动缓存|空值、冷并发互斥、逻辑过期、失效广播测试通过；实际写入待失效记录经 Kafka 消费后可读到新规则|
|客服|模拟百炼兼容 SSE 接口验证订单和指定活动 Function Calling，浏览器验证免登录自动游客与多行活动规则完整渲染|

复现完整功能链路应使用独立预览环境，测试会创建自己的游客、订单和皮肤结算记录。

```sh
./scripts/preview.sh
python3 scripts/smoke-storefront.py http://127.0.0.1:18081
```

本轮验证的是功能与数据一致性，未重新进行 JMeter 性能对照压测。真实百炼模型尚未配置；当前商城使用标识明确的本地工具演示。
