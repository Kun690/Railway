# 第 5 章：把领取操作写成状态机

学习导航：[课程总目录](../README.md) · [本组目录](README.md) · [上一章](04-活动缓存与并发重建.md) · [下一章](06-Kafka发放与失败恢复.md)

时间：9 小时。这是权益链路的前半段。目标：解释原子受理与异步成功之间的区别。

## 1. 精读文件

- [BenefitClaimService](../../../palm-bank-life-service/src/main/java/com/life/bank/palm/service/benefit/BenefitClaimService.java)
- [BenefitClaimRedisClient](../../../palm-bank-life-service/src/main/java/com/life/bank/palm/service/benefit/cache/BenefitClaimRedisClient.java)
- [benefit_claim_reserve.lua](../../../palm-bank-life-service/src/main/resources/lua/benefit_claim_reserve.lua)
- [benefit_claim_compensate.lua](../../../palm-bank-life-service/src/main/resources/lua/benefit_claim_compensate.lua)
- [BenefitClaimStatusService](../../../palm-bank-life-service/src/main/java/com/life/bank/palm/service/benefit/BenefitClaimStatusService.java)

## 2. 为什么“先判断，再扣库存”会超卖

只剩 1 份，A/B 都先 GET 得到 1，随后各自扣 1。单条 Redis 命令原子，并不意味着这组命令一起原子。

预扣脚本在一次执行中检查活动元数据、时间窗口、用户是否已领取、库存，然后扣库存、加入用户集合，写 PROCESSING 状态与用户到事件的索引。

当前返回码可直接在脚本与枚举对照：0 受理，1 元数据/库存不可用或活动不可用，2 未开始，3 已结束，4 库存不足，5 重复领取。不要让前端自己根据库存展示值决定是否一定能领取。

时间边界是开始时刻可领取，达到结束时刻不能领取。客户端传用户 ID 不可信，脚本参数来自后端登录上下文。

## 3. 原子性到底保证什么

脚本运行期间其他命令不会交错执行这组操作。它不保证 Redis、Kafka、MySQL 一起提交，也不等于出现运行时错误会自动回滚所有已执行 Redis 写入。脚本参数、键类型和运行时错误都需要设计约束。

这是 Redis 脚本原子执行的范围，参见 [Redis EVAL 说明](https://redis.io/docs/latest/develop/programmability/eval-intro/)。项目的多键脚本当前按单 Redis 使用；键未统一放入同一个 Redis Cluster hash slot，不能直接声称已支持 Cluster。

## 4. 两条失败路径不能混为一谈

```text
未受理 → 检查失败：不扣库存、不发消息
未受理 → Lua 受理：Redis 库存 -1，用户标记，PROCESSING
PROCESSING → 消费事务成功：SUCCESS
PROCESSING → 发布明确失败：幂等补偿后 FAILED
PROCESSING → 消费重试耗尽/DLT：失败记录与 FAILED（不是自动退库存）
```

最后一条与发布失败补偿不是同一机制。当前 DLT handler 没有调用预扣补偿脚本。不要给面试官画出项目中不存在的“所有失败都会自动退库存”。

## 5. 为什么补偿也必须幂等

发布失败可能由 Future 回调和等待结果两个路径触发补偿。若每次都 INCR，会越补越多。

当前补偿脚本校验 eventId/activityId/userId、compensated 标记与 PROCESSING 状态。只有 SREM 真正删除用户标记才回加库存，再标记 FAILED/compensated。成功事件不能被迟到失败回调覆盖。

这些约束说明补偿不是简单的“把扣减倒着写一遍”。状态键已丢失、回调没来或进程崩溃等情况仍需要独立恢复策略，当前不能承诺全覆盖。

## 6. 状态查询与权限

eventId 是定位键，不是授权令牌。查询必须核对当前用户与该事件的所属用户，防止知道别人事件 ID 就读结果。

页面刷新后还可以按活动恢复本人的领取状态。不存在记录、处理中、成功、失败是不同状态；请求异常不应该被页面当成“从未领取”。第 10 章再看轮询和迟到响应。

## 7. 练习

1. 库存为 1，两个用户竞争；同一个用户并发两次。分别列出脚本返回码、最终库存和应发送的事件数。
2. 对同一个失败事件补偿两次。说明第二次为什么不能加库存。
3. 事件已 SUCCESS，再到一个旧失败回调。画出拒绝补偿的条件。
4. 不删真实键，在纸面上讨论“PROCESSING 状态过期、消息尚未消费”丢失了什么证据。

验收：能在不看代码的情况下解释“受理成功≠权益已到账”；能指出当前方案不存在跨 Redis/Kafka 的事务。参考第 13 章 Q5。

