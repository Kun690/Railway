# P5 JMeter 场景

本目录是独立 Maven 工程，固定使用 JMeter 5.6.3。首次执行会从 Maven Central 下载运行依赖，之后可离线复用本地 Maven 仓库。本项目已经用 Java 8u503 完成正式压测，因此无需为当前验收额外安装 JDK 17/21；`-JavaHome` 仅用于显式切换到另一个已安装 JDK。

## 场景

| 文件 | 默认负载 | 目的 |
|---|---:|---|
| `01-activity-cache-hit.jmx` | 500 线程、10 秒升压、持续 60 秒 | 活动详情缓存命中、P95、系统错误率 |
| `02-distinct-users-claim.jmx` | 1,000 用户、每人一次 | 库存 100 时无超卖，区分系统错误与售罄业务拒绝 |
| `03-same-user-claim.jmx` | 同一用户 100 并发 | 一人一份 |
| `04-cache-miss-stampede.jmx` | 500 用户、每人一次 | 删除单个活动缓存后验证互斥重建 |

Kafka 积压恢复和重复投递属于消息链路故障注入，不通过 HTTP JMeter 伪造。对应步骤与自动化证据见 `../p5-performance-test-guide.md`。

## 执行

应用和 MySQL、Redis、Kafka 启动且 P5 数据准备完成后，在 PowerShell 执行：

```powershell
.\run-jmeter.ps1 -Scenario 01-activity-cache-hit -Port 18080
.\run-jmeter.ps1 -Scenario 02-distinct-users-claim -Port 18080 -ActivityId 95001 -Threads 1000 -RampUp 1
.\run-jmeter.ps1 -Scenario 03-same-user-claim -Port 18080 -ActivityId 95002 -Threads 100 -RampUp 1
```

冷缓存场景必须只删除目标活动缓存 `cache:benefit:activity:95000`，随后立即执行：

```powershell
.\run-jmeter.ps1 -Scenario 04-cache-miss-stampede -Port 18080 -Threads 500 -RampUp 1
```

脚本会输出吞吐量、平均响应时间、P95、P99、系统错误率和业务码计数。原始 JTL 与 HTML 报告位于 `target/jmeter`，该目录不提交到 Git。
