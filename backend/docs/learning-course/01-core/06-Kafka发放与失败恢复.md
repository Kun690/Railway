# 第 6 章：可靠异步不是“消息发出去就完成”

学习导航：[课程总目录](../README.md) · [本组目录](README.md) · [上一章](05-Lua预扣与状态机.md) · [下一章](07-AI配额与SSE对账.md)

时间：12 小时。这是最值得精读的章节之一。目标：用故障时序说明幂等、重试、DLT 与尚未覆盖的窗口。

当前本机 Kafka 已在 WSL2 Ubuntu 使用 Java 17 运行，Windows 项目/IDEA 仍是 Java 8。日常不要启动旧 Windows Broker 或重新格式化；环境原理、命令和此次故障案例另见 [第 15 章](../02-engineering/15-Kafka的Linux运行与排障.md)。本章先学习业务语义，避免把部署排障与消息一致性混为一谈。

## 1. 阅读顺序

- [BenefitClaimEventPublisher](../../../palm-bank-life-service/src/main/java/com/life/bank/palm/service/benefit/BenefitClaimEventPublisher.java)
- [BenefitKafkaConfig](../../../palm-bank-life-web/src/main/java/com/life/bank/palm/web/config/BenefitKafkaConfig.java)
- [BenefitClaimEventConsumer](../../../palm-bank-life-service/src/main/java/com/life/bank/palm/service/benefit/BenefitClaimEventConsumer.java)
- [BenefitClaimIssuanceService](../../../palm-bank-life-service/src/main/java/com/life/bank/palm/service/benefit/BenefitClaimIssuanceService.java)
- [BenefitClaimDltHandler](../../../palm-bank-life-service/src/main/java/com/life/bank/palm/service/benefit/BenefitClaimDltHandler.java)
- [BenefitClaimFailureService](../../../palm-bank-life-service/src/main/java/com/life/bank/palm/service/benefit/BenefitClaimFailureService.java)

## 2. 三个确认点

第一点：Redis 已受理。库存被预扣，但消息不一定进入 Kafka。

第二点：生产者获得 Kafka 确认。它不代表数据库已发放权益。

第三点：消费端数据库事务提交。它与消费者 offset 确认仍不是同一个 MySQL/Kafka 原子事务。

当前生产者配置 acks=all、幂等发送与重试，消息 key 是 userId，不是 activityId。不能说一个活动所有请求严格按活动有序，也不能说多分区全局有序。主题副本数为 1，acks=all 不会凭空变出多副本容灾。

Kafka 幂等生产者主要处理特定生产重试引起的日志重复，不自动消除业务重复事件或外部数据库重复写。边界参见 [Kafka 3.0 消息语义设计](https://kafka.apache.org/30/design/design/)。

## 3. 为什么发送超时不立刻退库存

应用等待确认超时，可能只是确认还没回来，Kafka 实际已收到。如果立即补偿、允许重新抢，再让旧消息消费成功，就破坏了预扣与发放之间的约束。

当前 publisher 在等待超时或等待线程中断时保留 PROCESSING；明确失败路径触发幂等补偿。注意“本地等待超时”和 Kafka 最终投递结果不是同一个时限。

但这不是完整灾难恢复：进程在 Redis 预扣后、发送前崩溃，或回调来不及执行，仍可能留下待处理记录。项目没有已落地的事务 Outbox／持久化扫描恢复闭环。面试中应该主动讲这个窗口，再提出未来设计，不能宣称已保证消息绝不丢。

## 4. 消费落库为什么需要两类唯一约束

event_id：同一个消息重复投递，不应多发权益。

(activity_id,user_id)：即使因重试／异常产生不同事件 ID，同用户对同活动也只能得到一份权益。

issue 方法在一个数据库事务内完成领取记录、库存条件扣减、权益插入、成功状态。中途失败应整体回滚。数据库库存条件更新负责最后的数量约束，不只依赖 Redis。

源码核对：发放扣库存 SQL 使用 `status=1 AND available_stock>0`，虽递增 version，但没有比较旧 version；活动配置更新的另一条 SQL 才用版本号 CAS。领取重复分支返回与权益插入冲突抛错回滚也不同，不能把所有唯一冲突都吞掉当成功。

消费提交后 offset 确认前崩溃，会重投同一消息；幂等落库应让最终权益和库存不重复变化。这是“至少一次消费＋业务幂等效果”，不是跨组件的端到端 exactly-once。

## 5. 重试和 DLT 解决什么

短暂连接异常可能重试成功；事件字段格式错误通常不该反复重试。当前配置将 BenefitEventFormatException 设为不可重试异常。

重试耗尽后先确认 DLT 发布，再写失败状态。失败记录使用独立事务，避免跟随原来已回滚的消费事务一起消失。若 DLT 已发出而失败状态持久化失败，会继续抛错，不把失败静默吞掉。

DLT 是可追查的失败去向，不是自动修复器。当前没有“一进入 DLT 就自动退预扣库存”的逻辑；人工重放同一个 FAILED 事件在服务中有重新处理路径，但上线运维还应规定检查、审批、重放、验证流程。

## 6. 故障矩阵练习

| 注入位置 | 应核对的事实 | 当前边界 |
| --- | --- | --- |
| Lua 成功，发送前进程退出 | Redis 标记、是否存在 Kafka 事件 | 没有跨组件原子提交 |
| 发送已到 Kafka，等待确认超时 | PROCESSING、最终回调、消费记录 | 不能立即补偿 |
| 消费事务中断 | DB 库存、领取、权益是否一同回滚 | 需真实数据库测试，不只 mock |
| DB 已提交，offset 尚未确认 | 重投后是否仍只有一份权益 | 业务唯一键与幂等分支 |
| 重试耗尽且 DLT 发布失败 | 原消息是否继续可重试 | 不应假装恢复成功 |
| DLT 成功、状态落库失败 | DLT 记录与失败状态差异 | 会抛错重试，不是静默成功 |

四天安排：一天跟踪发布；一天跟踪消费 SQL；一天读重试/DLT 并运行内嵌 Kafka 测试；一天完成矩阵和 5 分钟讲解。

[BenefitKafkaIntegrationTest](../../../palm-bank-life-web/src/test/java/com/life/bank/palm/web/config/BenefitKafkaIntegrationTest.java) 使用临时内嵌 Kafka 验证消费/重试等行为，不等于真实业务 MySQL 端到端证明。运行前保证回环网络可用，不要把主测试指向已有业务主题。

验收：能回答“生产者幂等了为什么消费者还要幂等？”“为什么超时不能立刻补偿？”“当前丢消息窗口在哪里？”三题，且能指出对应源码。

## 7. 把本轮实测对回概念

2026-10-16 迁移后，真实前端代理 → 后端 → Redis → Kafka → MySQL 链路通过：8 个同用户领取请求只有 1 个受理；领取 PROCESSING → SUCCESS，额度 3、库存 2 → 1。原始消息再投递一次后，消费提交位点继续前进，但权益仍一份、库存仍 1，DLT 未增长。

这分别验证入口防重与消费幂等；不是不同用户大规模争抢测试，也没有重做整套 DLT 停机恢复演练。测试账号停用后保留 SUCCESS 记录是为了维持留存消息的去重依据。脚本、位置和手工页面反馈在 [迁移第 5 步](../../kafka/wsl-migration.md)，安全复跑说明在 [实机测试文档](../../testing/README.md)。先读证据即可，不要为了课程对演示活动重复压测。

