# P5 性能与一致性验证指南

## 1. 目标

本指南用于复现 AI 权益活动的缓存、并发领取、Kafka 可靠消费和 AI 配额并发安全性验证。压测数据仅使用保留 ID `95000` 至 `95002`、用户 `96001` 至 `97001` 和 `p5-*` token。

## 2. 环境要求

- Java 8 运行 Spring Boot 应用；JMeter 5.6.3 已在本项目的 Java 8u503 环境完成验证，不要求额外安装 JDK 17/21。
- Maven 3.9+、MySQL 8、Redis 3.2+、Kafka 3.0+、Node.js 18+。
- JMeter 固定为 5.6.3，通过 `docs/jmeter/pom.xml` 组装，不依赖全局 JMeter 安装。
- 压测库必须与业务库隔离；配额真实 MySQL 集成测试只允许 `palm_p3_it`，看板新增真实 MySQL 测试只允许本机 `palm_board_it`。开启方法见 `v1-delivery-acceptance.md`，不要使用业务库。

## 3. 数据准备

先依次执行：

```text
docs/sql/p1-benefit-activity-migration.sql
docs/sql/p3-ai-entitlement-migration.sql
docs/sql/p5-load-test-fixtures.sql
```

数据用途：

| 活动 ID | 库存 | 用途 |
|---:|---:|---|
| 95000 | 100000 | 缓存命中和冷缓存击穿 |
| 95001 | 100 | 1000 不同用户争抢 |
| 95002 | 100 | 同一用户 100 并发 |

压测前必须调用预热或确认 `benefit:stock:{activityId}` 和 `benefit:meta:{activityId}` 已存在。重跑领取场景时，应重置专用数据并清理目标活动的 Redis 领取键，不要对共享 Redis 执行 `FLUSHDB`。

## 4. 六个验收场景

| # | 场景 | 载荷/操作 | 自动化入口 | 通过条件 |
|---:|---|---|---|---|
| 1 | 活动详情热缓存 | 500 线程，10 秒升压，持续 60 秒 | `01-activity-cache-hit.jmx` | 系统错误率 <1%，P95 <200 ms，MySQL 活动查询远少于请求数 |
| 2 | 库存小于用户数 | 1000 用户、库存 100 | `02-distinct-users-claim.jmx` | 恰好 100 成功，无超卖，其余为售罄业务拒绝 |
| 3 | 同用户重复领取 | 同一 token 100 并发 | `03-same-user-claim.jmx` | 最多 1 次成功，库存只减 1 |
| 4 | Kafka 停消与恢复 | 停止消费者后发布 20 条，再启动消费者 | `BenefitKafkaIntegrationTest.shouldDrainMessagesPublishedWhileConsumerIsStopped` | 20 条全部消费 |
| 5 | Kafka 重复投递 | 同一事件连续发放 10 次 | `BenefitClaimIssuanceServiceTest.shouldIssueOnlyOnceForDuplicatedEvent` | 库存、领取记录和权益各只变更 1 次 |
| 6 | 冷缓存并发回源 | 删除 95000 详情缓存，500 用户、1 秒升压 | `04-cache-miss-stampede.jmx` | 请求成功且 MySQL 回源仅 1 次 |

AI 配额额外执行 `BenefitMySqlIntegrationTest.shouldNeverConsumeMoreThanGrantedQuotaUnderConcurrency`：初始配额 10，50 并发消费，必须 10 成功、40 拒绝、`used_quota=10`。

## 5. JMeter 执行

在 `docs/jmeter` 下执行。默认使用当前 `JAVA_HOME`；只有需要切换本机已有 JDK 时才传 `-JavaHome`：

```powershell
.\run-jmeter.ps1 -Scenario 01-activity-cache-hit -Port 18080
.\run-jmeter.ps1 -Scenario 02-distinct-users-claim -Port 18080 -ActivityId 95001 -Threads 1000 -RampUp 1
.\run-jmeter.ps1 -Scenario 03-same-user-claim -Port 18080 -ActivityId 95002 -Threads 100 -RampUp 1
.\run-jmeter.ps1 -Scenario 04-cache-miss-stampede -Port 18080 -ActivityId 95000 -Threads 500 -RampUp 1
```

`target/jmeter/results` 保存 JTL/CSV，`target/jmeter/reports` 保存 HTML 报告。也可单独汇总：

```powershell
.\summarize-jtl.ps1 -JtlPath .\target\jmeter\results\result.csv
```

业务码 `2105`（售罄）和 `2106`（重复领取）是预期业务拒绝，不计入系统错误。

## 6. 最终核对

```text
docs/sql/p5-load-test-verification.sql
```

同时核对：

- Redis：`GET benefit:stock:{id}`、`SCARD benefit:claimed:{id}`。
- MySQL：活动可用库存、领取记录数、权益数和不同用户数。
- Kafka：消费组无未处理的测试积压，重试耗尽消息进入 DLT 并携带原始元数据。
- 清理：仅在确认为专用压测库后执行 `p5-load-test-cleanup.sql`。
