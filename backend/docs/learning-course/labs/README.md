# 两个边界问题的隔离回归

学习导航：[课程总目录](../README.md) · [测试章节](../02-engineering/11-测试压测与交付证据.md) · [配套案例](../bug-cases/README.md) · [习题参考](../03-practice/13-习题参考与验收.md)

日期：2026-10-16。原诊断已复现缺陷；修复后本目录改为断言正确行为，帮助学习“旧测试通过不等于没有未覆盖反例”。完整证据见 [修复记录](../../boundary-fixes-2026-10-16.md)。

文件：

- [ReviewBoundaryProbe.java](ReviewBoundaryProbe.java)：调用真实服务方法，依赖使用 Mockito 替身。
- [run-review-probes.ps1](run-review-probes.ps1)：从现有 Surefire 报告获取依赖 classpath，编译并执行诊断。

## 安全边界

不启动 Spring 上下文，不连接真实 MySQL/Redis/Kafka，不访问 HTTP 模型服务，不使用真实账户、密码或 API Key。Java 中的 dummy 字符串仅是 mock 前置参数；上游工厂已替换为 mock。

输出类文件位于后端 target/learning-audit/probes-20261016；不参与正式业务构建或正常单元测试统计。脚本不会修改业务源码、配置或数据库。

## 执行

1. 先按第 11 章重新编译并运行当前源码的 Maven 测试，产生 SseEmitterQuotaTest 的 Surefire XML。**不要用旧编译产物推断新源码。**
2. 在后端根目录执行：

```powershell
& ".\docs\learning-course\labs\run-review-probes.ps1"
```

默认 JDK 为本机 D:\Program Files\Java\jdk1.8.0_503，换机器可用 -JdkPath 指向已有 JDK。无需为了实验下载新版本。若脚本执行策略限制运行，先报告错误，不必关闭整机安全策略。

修复后实际输出（省略服务日志）：

```text
AI_NULL_ELEMENT_REJECTED_WITHOUT_QUOTA=true
AI_EMPTY_CONTENT_REJECTED_WITHOUT_QUOTA=true
TRADE_TOKEN_CONCURRENT_SAME_VALID=true
REGRESSION_FIXED=true (isolated probe; see formal tests for full coverage)
```

保留的修复前输出，**不是当前脚本应输出的结果，也不是验收成功标志**：

```text
AI_NULL_ELEMENT_QUOTA_CONSUMED=true
AI_EMPTY_CONTENT_QUOTA_CONSUMED=true
TRADE_TOKEN_CONCURRENT_DISTINCT=true
ONE_RETURNED_TOKEN_ALREADY_INVALID=true
DIAGNOSTIC_REPRODUCED=true (this means defects reproduced, NOT business tests passed)
```

## 实验 A：AI 输入校验

分别提交单元素 null 列表和空白 content 的 user 消息。旧诊断观察到两者均扣额一次并进入上游工厂。当前断言抛出 CommonBizException，额度和上游均零调用。

证明范围：当前真实服务方法在扣额前拒绝这两类输入。没有证明具体模型返回值，也没有扣真实配额；更完整的边界见正式 AiMessageValidationTest。

思考：如果只有前端按钮禁空，为什么仍需要后端测试？修复后应该在什么位置抛出哪类错误？内部对账 system 消息如何继续合法？

## 实验 B：交易令牌并发

用两个线程与 CountDownLatch，确保两个首次 get 都先看到空。旧实现随后无条件 set，会返回两个不同 token。当前 mock trySet 用 AtomicReference.compareAndSet 模拟原子创建，断言两个结果相同且等于存储值，不能调用无条件 set。

证明范围：当前逻辑通过原子创建避免获取时的覆盖；不是承诺返回后不会自然到期或被交易消费。没有执行真正转账；正式 TradeTokenRedisIntegrationTest 显式启用后在真实 Redis 验证 32 并发和到期重建。

思考：把 get/set 放到 synchronized 可以保护单实例，但多实例还成立吗？原子条件写成功者与失败者应该分别返回什么？键恰好过期时如何避免返回 null？

## 修复以后怎么用

本程序现已改为正确性断言。旧输出仅作学习记录，不要撤销业务修复来复现旧输出。

案例已迁入正式测试并采用以下正确性断言：

- 非法消息被拒绝，额度服务与上游工厂均零调用。
- 同用户空缓存并发获取令牌，返回同一当前有效值。
- 过期、令牌已存在、交易成功后比较删除等相关回归继续通过。

不要为了让诊断继续显示 true 而恢复旧错误，也不要将 DIAGNOSTIC_REPRODUCED=true 写入验收单作为“功能通过”。

