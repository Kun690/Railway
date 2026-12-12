# 定向实机回归

前四节针对 AI 非法输入扣额和交易令牌覆盖，第五节补充 Kafka 迁移后的真实权益链路。它们都是**定向验收**，不是全站测试或压测。正式结果见 [2026-10-16 修复记录](../boundary-fixes-2026-10-16.md) 与 [Kafka 迁移记录](../kafka/wsl-migration.md)。两套脚本彼此独立，不要混用模型配置或确认标记。

## 先理解安全范围

- 本机端口：后端 8080、前端 5173、模拟模型 18081。仅适用于当前受控演示环境。
- 使用 API 创建随机测试账号、随机密码与唯一昵称；密码/Cookie/Key 不写文件或打印。Java 辅助程序只接受 localhost/127.0.0.1:3306/palm_bank，并从已有环境配置读取数据库连接，不需要在命令行写密码。
- 只给新账号插入 5 次测试额度，不领取真实活动或扣活动库存。通过现有模拟充值/提现各操作 0.01，不涉及真实支付。
- 结束时核对账号 ID/手机号/唯一昵称、流水请求号/金额/渠道/类型，再事务性清理该临时账号与其数据。出现不符合预期的数据会拒绝清理，不能删库、清空表或删 Redis 全库。
- `live-boundary-fixture.json` 仅保存恢复定位信息，无密码、Cookie 或 Key。若清理失败，先核对脚本错误与该文件，不要盲目重跑覆盖恢复信息。
- 模型必须临时指向本机模拟器。后端不使用本机模拟配置时，**不得**设置确认标记并运行测试，否则可能误调用收费模型。

## 1. 先跑正式回归并打包

在后端根目录、没有旧 JAR 占用的情况下：

```powershell
$env:JAVA_HOME = "D:\Program Files\Java\jdk1.8.0_503"
& "D:\software\apache-maven-3.9.16\bin\mvn.cmd" -o "-Dmaven.repo.local=C:\Users\unkrail\.m2\repository" -pl palm-bank-life-web -am package --batch-mode
if ($LASTEXITCODE -ne 0) { throw '打包或测试失败，先不要启动' }
```

其中常规测试包括 AiMessageValidationTest、TradeTokenServiceTest。额外真实 Redis 测试显式运行：

```powershell
& "D:\software\apache-maven-3.9.16\bin\mvn.cmd" -o "-Dmaven.repo.local=C:\Users\unkrail\.m2\repository" -pl palm-bank-life-web -am "-Dtest=TradeTokenRedisIntegrationTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-Dit.redis.address=redis://127.0.0.1:6379" test --batch-mode
```

该测试使用 DB15 的随机独立键、冲突时跳过、结束仅删除自己的键；不能把地址改成生产 Redis。前端构建与四组模拟接口回归见 [教材第 11 章](../learning-course/02-engineering/11-测试压测与交付证据.md)。

## 2. 用临时配置启动后端

先确认旧后端已停止、8080 空闲。MySQL/Redis 要运行；本脚本不测 Kafka 领取，不能单凭它宣称权益链路可用。Kafka 现已迁入 WSL 并完成独立验证，复跑该链路见第 5 节，不要使用旧 Windows Broker 启动方式。

在后端根目录的新终端执行并保留窗口：

```powershell
& "D:\Program Files\Java\jdk1.8.0_503\bin\java.exe" -jar ".\palm-bank-life-web\target\palm-bank-life-web.jar" "--server.address=127.0.0.1" "--deepseek.api-url=http://127.0.0.1:18081/chat/completions" "--deepseek.api-key=local-regression-placeholder"
```

这两个模型配置只对该进程生效，`local-regression-placeholder` 是无效占位值，不是真实密钥。不要把它写进 .env。正常后端启动前 18081 无服务是预期，测试脚本会启动模拟器。

前端在另一个终端进入 `C:\Users\unkrail\Desktop\bank\bank-post-project-front-end`，执行 `npm.cmd run dev -- --host 127.0.0.1 --strictPort`；等待真实后端和前端启动成功。

## 3. 编译辅助程序并执行

确认后端确实使用步骤 2 的临时命令，再在后端根目录运行：

```powershell
New-Item -ItemType Directory -Path 'target/learning-audit/fixture-classes' -Force | Out-Null
& "D:\Program Files\Java\jdk1.8.0_503\bin\javac.exe" -encoding UTF-8 -d target/learning-audit/fixture-classes docs/testing/LiveBoundaryFixture.java
if ($LASTEXITCODE -ne 0) { throw '辅助程序编译失败' }
$env:PLAYWRIGHT_MODULE = "C:\Users\unkrail\.cache\codex-runtimes\codex-primary-runtime\dependencies\node\node_modules\playwright"
$env:PLAYWRIGHT_CHROME_EXECUTABLE = "C:\Program Files\Google\Chrome\Application\chrome.exe"
$env:LIVE_SMOKE_MODEL_STUB_CONFIRMED = '1'
try {
    & "D:\nodejs\node.exe" docs/testing/live-boundary-smoke.cjs
    if ($LASTEXITCODE -ne 0) { throw '实机检查失败，请核对结果及临时数据清理状态' }
} finally {
    Remove-Item Env:LIVE_SMOKE_MODEL_STUB_CONFIRMED -ErrorAction SilentlyContinue
}
```

以上使用本机已有 JDK、Node、Chrome、Playwright、MySQL JDBC 依赖路径；换机器先核实路径，不盲目下载。脚本中的路径只是测试工具路径，不是业务依赖。

成功必须同时看到 `passed=true`、`fixtureRemoved=true`、`externalModelCalled=false`、`localModelMockCalls=2`。检查项包括 7 类非法输入零扣额、真实 UI 问答与对账、32 并发交易令牌一致、模拟交易重试幂等与清理。浏览器没有 JavaScript 异常后保存截图。

结果为 `target/learning-audit/live-boundary-result.json`；截图为同目录 `live-boundary-ai.png`。`liveKafkaClaimTested=false` 是诚实的范围标记，不是漏掉断言或失败。

## 4. 必须恢复原配置

无论测试成功与否，先检查临时数据清理结果；停止步骤 2 的测试后端（在其窗口 Ctrl+C），再在后端根目录按原 .env 启动：

```powershell
& "D:\Program Files\Java\jdk1.8.0_503\bin\java.exe" -jar ".\palm-bank-life-web\target\palm-bank-life-web.jar" "--server.address=127.0.0.1"
```

不要留下指向已关闭模拟器的后端。恢复后只读检查活动接口与前端代理即可，不必为确认配置额外发收费模型请求。Kafka、短信、上线安全等另行验收。

## 5. WSL 迁移后的真实权益链路复验

脚本：[live-kafka-claim-smoke.cjs](live-kafka-claim-smoke.cjs)，受限数据库/缓存辅助程序：[LiveKafkaClaimFixture.java](LiveKafkaClaimFixture.java)。仅用于本机演示环境的显式测试，不加入业务模块或自动在 Maven 测试中运行；无需新增库、下载软件或迁移表结构。

前提：MySQL、Redis、WSL Kafka、正常配置后端 8080、Vite 5173 已启动。Kafka 启动命令见 [本地启动说明](../local-startup.md)。本脚本不调用 AI，不需要步骤 2 的模型模拟配置，也不需要重启已正常运行的后端。执行期间不要同时操作业务数据，以免与基线摘要或 Kafka 位点断言相互干扰。

它会通过真实接口创建唯一随机测试账号，再插入库存 2、额度 3 的独立测试活动，等待真实定时预热。**不会直接插入领取或权益记录**；这些必须由真实业务链路生成。验证匿名拒绝、8 并发只有一次受理、PROCESSING → SUCCESS、MySQL 与 Redis 库存、额度到账、同一 Kafka 事件精确重复投递与消费幂等、DLT 不增长。

在后端根目录执行：

```powershell
New-Item -ItemType Directory -Path 'target/learning-audit/fixture-classes' -Force | Out-Null
& 'D:\Program Files\Java\jdk1.8.0_503\bin\javac.exe' -encoding UTF-8 -d target/learning-audit/fixture-classes docs/testing/LiveKafkaClaimFixture.java
if ($LASTEXITCODE -ne 0) { throw '辅助程序编译失败' }
& 'D:\nodejs\node.exe' --check docs/testing/live-kafka-claim-smoke.cjs
if ($LASTEXITCODE -ne 0) { throw '测试脚本语法检查失败' }
$env:LIVE_KAFKA_CLAIM_TEST_CONFIRMED = '1'
try {
    & 'D:\nodejs\node.exe' docs/testing/live-kafka-claim-smoke.cjs
    if ($LASTEXITCODE -ne 0) { throw '检查未完全通过，请先核对该次结果和临时数据状态，不要盲目重跑' }
} finally {
    Remove-Item Env:LIVE_KAFKA_CLAIM_TEST_CONFIRMED -ErrorAction SilentlyContinue
}
```

脚本复用 Windows Java 8、`D:\kafka\libs` 的客户端工具和本机 Maven 缓存中的 MySQL JDBC 驱动；Kafka Broker 仍在 Ubuntu 使用 Java 17。固定路径是本机验收工具约束，不是新增业务依赖，也不能据此在 Windows 再启动一个 Broker。数据库和 Redis 凭据从已有本地配置读取，不放入命令参数或输出；测试密码与 Cookie 仅保存在进程内存。

每次使用新的 `target/learning-audit/wsl_claim_<随机标记>/`，包含定位文件、基线、发放/重复投递/停用结果及 `result.json`。成功要求退出码 0 且 passed=true、fixtureRetired=true、liveKafkaClaimTested=true；externalModelCalled=false、realBrowserUiTested=false 明确表示本脚本不验证付费模型和浏览器 UI。请求确实经过前端代理，但不能称为点击页面的自动化测试。

只有确认消息消费提交后才停用临时数据：账号软删除、活动关闭、权益过期、登录令牌和派生看板移除、精确活动缓存删除。**SUCCESS 领取记录保留**，避免 Kafka 仍保留的事件失去幂等依据；因此不是清空测试痕迹。其余独立限流键按原 TTL 自然过期。若中途失败或消息未确认消费，脚本可能保留现场，应读取该次定位信息并调查，不得清空 topic、重置消费位点或批量删表/缓存来让断言通过。

2026-10-16 11:40:56 完整通过，最终只读复查仍通过，原应用 JAR 哈希未变。证据另存于 `D:\WSL\installation-logs\claim-e2e-20261016-114056-afea8d3c`，不会被 Maven clean 清除；详细结果及范围见迁移记录第 5 步。保留该证据不等于自动配置了定期备份。

后续同日，用户回复“4项通过”，确认登录、活动 1 的权益展示、F5 刷新保持登录及数据一致、退出再登录后数据一致。该补充属于用户手工验收，不是本脚本自动执行的浏览器测试，不修改原报告的 `realBrowserUiTested=false`，也不扩大为全站功能验收。
