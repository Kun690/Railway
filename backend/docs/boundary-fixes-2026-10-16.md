# 两处边界修复与定向实机复检（2026-10-16）

范围：用户授权修复原审查 R1/R2、补回归、重新打包和实机复检。未扩大为代码清理、框架升级或全系统无缺陷保证。原审查与学习材料在 [learning-course](learning-course/README.md)。

## 1. 修复内容

### R1：非法 AI 消息扣额

`SseEmitterService.sendAndReceiveMessage` 在 `consumeOne` 前逐条校验并复制消息：

- 列表 1–32 条；元素非 null；内容非空白。
- 角色仅 user/assistant/system，保留已有契约及后端对账提示词。
- 每条最多 8000、总计最多 32000 个 Unicode 码点，恰好上限可用；不是 UTF-16 字符数或模型 token 数。
- 非法输入为明确业务错误，额度和上游均零调用。合法文本不被 trim 或改写。
- 原有登录/SSE 检查、Key 存在性、合法调用扣一次、上游失败不退款等策略不变。

### R2：并发获取交易令牌覆盖

`TradeServiceReconciliationService.getTradeCode` 改为带 5 分钟 TTL 的原子 trySet，失败者读取胜出值；已有值不覆盖、不续期。对键到期/消费竞争最多尝试 3 次，最后再读一次，仍为空明确失败，不能返回未存储候选。

保留数据库幂等、内容匹配、账户锁和提交后比较清理。修复的是获取时互相覆盖，不是承诺令牌返回后不会自然过期或被正常消费；也没有把此问题描述成已证实的重复扣款。

## 2. 回归证据

| 检查 | 本轮结果 | 范围 |
| --- | --- | --- |
| 新增测试先跑旧实现 | 28 项，17 失败、0 错误 | 证明回归能检出旧问题，日志 fix-20261016-red.log |
| 修复后相关测试 | 57 项通过 | 新增 28 项与原有交易/SSE 测试，green.log |
| 全量 Maven package | 205 项通过，失败/错误 0 | 包含内嵌 Kafka，非跳过测试打包；package.log |
| 真实 Redis 专项 | 2 项通过 | DB15 随机独立键；32 并发共享令牌、TTL 与到期重建；只清理自己的键 |
| 前端类型检查、生产构建 | 通过 | 保留约 1.85MB 主 JS 的既有大包警告 |
| acceptance / boundaries / social / views | 4 组通过 | Chrome + 模拟 API，不冒充真实后端验证 |
| 教材隔离实验 | 通过 | REGRESSION_FIXED=true，不计入上面的正式测试数量 |
| 定向实机复检 | 通过 | 真实 Chrome、前端代理、新 JAR、MySQL、Redis；模型仅回环模拟 |

新增正式测试：`AiMessageValidationTest` 22 项、`TradeTokenServiceTest` 6 项、`TradeTokenRedisIntegrationTest` 2 项显式启用。既有 `SseEmitterQuotaTest` 的合法请求改为 mock 上游工厂，避免无意义网络连接。

日志位于本地 `target/learning-audit/`，clean 会清除；Surefire 报告会被后续运行覆盖，不能只看最后一次报告统计就混淆不同运行。真实 Redis 专项使用 `-Dit.redis.address=redis://127.0.0.1:6379`，常规测试不隐式连接它。

## 3. 新产物与实机结果

新包：`palm-bank-life-web/target/palm-bank-life-web.jar`。

- 大小：84,255,110 字节。
- SHA-256：`A0B1B946FCBEDFA640CBC8138D8D41A17D23F562B4B52E119607D05CE7B134DA`。
- Boot JarLauncher、Start-Class、BOOT-INF/classes 均存在，repackage 成功，已实际启动。
- 前端已重新构建；本机 Vite 监听 `http://127.0.0.1:5173/`。

实机脚本：[说明](testing/README.md)、[Node 浏览器验收](testing/live-boundary-smoke.cjs)、[受限临时数据辅助程序](testing/LiveBoundaryFixture.java)。

2026-10-16 10:01:59（上海时间）完整复跑返回 passed=true、fixtureRemoved=true：

1. 使用 API 创建唯一标记临时账号，只给该账号放入 5 次测试额度，不领取真实活动或扣其库存。
2. 7 类非法请求经真实页面代理提交，均被拒绝；真实数据库额度保持总计 5、已用 0、剩余 5，上游模拟器收到 0 次请求。
3. 页面普通问答、昨日对账均收到模拟 SSE 回复，各扣一次；已用 2、剩余 3，对账提示词仍为 system/user。
4. 32 个 HTTP 并发请求拿到同一交易令牌。模拟充值 0.01、同号重试后余额仍 0.01；同号改金额拒绝；新号提现 0.01 后余额归零，仅两条流水。
5. 页面无 JavaScript 异常；截图为 `target/learning-audit/live-boundary-ai.png`。
6. 精确校验测试账号身份、请求号、金额、渠道和类型后，清理其账号、额度、两条流水及派生记录。既有用户未作为测试对象，不改其余额或额度。

首轮业务断言已通过，但清理辅助程序误把模拟微信付款方约定写为 -1（实际为 0），安全检查阻止了清理。按源码修正约定后清理成功，再完整复跑通过；该辅助程序问题不隐瞒为首次全绿。测试数据已按计划永久删除，不恢复到现有账号。

未调用外部模型或产生模型费用，未修改 `.env`。测试后停止临时模型配置的后端，重新按原 `.env` 启动同一新包，绑定本机 127.0.0.1:8080。直接与前端代理活动查询均返回 HTTP 200、code=0。
直接和代理有效浏览策略也均返回 5000。PowerShell Invoke-RestMethod 曾返回 503，而不经过其代理差异的 Node 原生 fetch 对两条路径均为 200；此处以直接请求实际结果为据，不把工具请求差异误判成业务服务故障。

## 4. 独立环境问题：Kafka 原生 Windows 故障与后续恢复

本节前半段记录故障发现时的状态；2026-10-16 11:32 的 WSL 运行恢复验收及 11:40 的新权益领取到账复验均已通过，当前状态见 §4.2。保留故障历史，不将其误读为当前服务仍不可用，也不把定向验收推广为全站无缺陷结论。

正常启动 Kafka 3.9.1 / 本机 Java 8 时，旧 `p5-ai-entitlement-claim-v1-*` 日志索引重命名为 `.index.deleted` 遇到 Windows FileSystemException（文件正被使用），随后整个日志目录被标记失败、broker 退出。正常重启曾短暂进入 STARTED，但随后复发；不能据启动成功行认定环境健康。

没有删除或格式化 `D:\kafka-data`，没有调整保留期绕开错误，也没有贸然升级运行环境。原始证据：`fix-20261016-kafka.out.log`、`fix-20261016-kafka-retry.out.log`。具体占用来源尚未查实，不能断言数据库或 Kafka 数据已经损坏。

故障排查当时 MySQL、Redis、前端和原配置后端运行，但 Kafka 9092 不可用，后端消费端连接会重试。**当时权益领取异步发放链路不能作为可用演示项，需单独处理 Kafka 后再验收；后续恢复结果见 §4.2。** 没有通过关闭 Kafka 配置掩盖故障。
只读 topic 列表查询也超时；该 Windows 批处理最终返回码仍为 0，因此未把退出码单独作为 Kafka 健康证据。

### 4.1 后续授权排查：已隔离复现 Windows 映射文件重命名失败

用户随后授权继续处理 Kafka。只读进程检查确认没有残留 Kafka broker，仅业务后端 Java 进程运行；因此不能归因于启动了两个 broker。

使用本机 Kafka 3.9.1 的真实 `OffsetIndex` 类，在项目 target/kafka-diagnostics 下创建独立 1KB 索引，重现以下行为：

```text
RENAME_WITH_MAPPING_ERROR=FileSystemException
RENAME_WITH_MAPPING_BLOCKED=true
RENAME_AFTER_UNMAP_OK=true
PROBE_REPRODUCED=true (diagnosis only, not a broker fix)
TEMPORARY_PROBE_FILES_REMOVED=true
PROBE_EXIT_CODE=0
```

映射未关闭时重命名失败，释放同一进程的映射后立即成功。实验源文件为 [WindowsIndexRenameProbe.java](kafka/WindowsIndexRenameProbe.java)，使用当前 JDK 8、当前 Kafka libs 编译运行；未启动 broker，未触碰 D:/kafka-data，实验临时文件已清理。该结果证明本机存在这一 Kafka 自身索引映射与 Windows 文件重命名的冲突，不需要假设另一个应用占用文件才能解释现象；但没有检查系统所有第三方文件钩子。

与源码和日志的对应关系：日志清理调用 `LogSegment.changeFileSuffixes`，继而调用索引 `renameTo`；Kafka 3.9.1 的该方法直接移动文件，没有在这里先解除映射。见 [Apache AbstractIndex 源码](https://github.com/apache/kafka/blob/3.9.1/storage/src/main/java/org/apache/kafka/storage/internals/log/AbstractIndex.java) 和 [LogSegment 源码](https://github.com/apache/kafka/blob/3.9.1/storage/src/main/java/org/apache/kafka/storage/internals/log/LogSegment.java)。Apache 也有 [Windows 保留期清理失败记录 KAFKA-19438](https://issues.apache.org/jira/browse/KAFKA-19438)，但没有把它当作已提供可直接安装的修复版本。

**处理方向：将 Kafka 运行与数据迁移到 Linux 文件系统环境，而非删除旧日志、关闭保留策略、修改 Kafka JAR 或凭猜测替换 JDK。** Apache 的 [3.9 操作系统说明](https://kafka.apache.org/39/operations/hardware-and-os/) 明确提示 Windows 支持较弱；[Java 版本说明](https://kafka.apache.org/39/operations/java-version/) 包含 Java 8，不能据此宣称本故障仅因“Java 8 不受支持”。

本机检查：WSL 返回“未安装”，未找到 Docker 命令；固件虚拟化启用、HypervisorPresent=true，内存约 15.7GiB，C 盘空闲约 13GiB、D 盘约 118GiB。D:/kafka-data 共 373 个文件、约 1.23GiB（本次只读统计，不是新备份）。

建议用户批准后安装 WSL2 + Ubuntu，将发行版虚拟磁盘优先安排到 D 盘；Kafka 数据应位于发行版内的 Linux 文件系统，不能只是把 Windows 数据路径换写为 /mnt/d/kafka-data。其他应用继续保留在 Windows，不必同步迁移 MySQL、Redis、后端或前端。先离线备份原目录、核验清单，再在副本上验证恢复、保留期清理和后端消费者重连，不对原目录 format。

安装属于新增系统组件，可能需要管理员操作和重启，见 [Microsoft WSL 安装说明](https://learn.microsoft.com/en-us/windows/wsl/install)。上述隔离诊断时尚未安装、没有改变系统功能或 Java 全局设置、没有新下载软件；诊断本身未修复恢复 Kafka。用户批准后的安装进度见下文。

### 4.2 WSL 运行恢复与真实权益业务复验均已通过

用户已明确选择迁移到 WSL2＋Ubuntu，并要求分步执行。已完成原 Kafka 数据和配置的 D 盘离线备份；2026-10-16 安装 WSL 3.0.3 和 Ubuntu 24.04，模式为 WSL2，虚拟磁盘和交换文件均位于 D 盘。普通用户 unkrail 使用 OpenJDK 17.0.20.1 运行 Kafka 3.9.1；数据恢复至 `/home/unkrail/kafka-runtime/data` 的 ext4 工作副本，原集群身份保留。

11:32:50 运行验收通过：Windows Java 8 与 Ubuntu Kafka 双向消息比对成功，业务消费组自动重连；原故障涉及的过期日志及索引实际清理成功，独立短保留期测试也通过，未修改业务主题的 7 天保留策略。补充了仅 Kafka JVM 使用的 IPv4 参数以解决本机 WSL localhost 转发问题，不改项目 JDK、应用 `.env`、全局网络模式或防火墙。

启动辅助脚本完成正常启停、重复启动保护和状态查询测试。测试 topic 已清理，回收未完成时一次重启产生的临时空段索引重建日志已核查并保留证据；待目录回收后再次干净重启没有新增 ERROR/FATAL，原有业务主题未受影响。原备份及 Windows 数据各 393 个文件重新核验全部一致。第 4 步到此只验收运行环境，随后用户确认执行第 5 步。

11:40:56 第 5 步真实权益链路复验通过：独立临时账号经 Vite 代理发起 8 个并发领取，1 个受理、7 个拒绝重复；Kafka 消费后落库成功，额度从 0 到 3，MySQL/Redis 库存各只减 1。同一原始事件再投递一次后提交位点前进、lag=0，领取和权益仍各 1 条、库存及额度不变、DLT 未新增消息。测试账号与活动已停用、额度过期、登录令牌移除，保留成功领取记录作为消息重放幂等依据；既有演示数据所核验字段的摘要未变化。

结果与最终复查证据保存到 `D:\WSL\installation-logs\claim-e2e-20261016-114056-afea8d3c`。本阶段未调用外部模型、未重跑真实浏览器 UI；沿用同一新 JAR，未重启后端或改变应用配置。运行恢复和本次对应权益链路均已完成，不再将它列为尚未执行的检查。

随后用户完成补充手工页面验收并回复“4项通过”：正常登录、活动 1 的领取状态与额度显示、F5 刷新后的登录保持和数据一致性、退出再登录后的权益数据一致性。此结果单独标记为用户反馈，不计入自动测试数量，不追改原自动报告的浏览器测试标记；详细范围见迁移记录末节。

备份位置、清单指纹、阶段审计日志和后续计划见 [迁移分步记录](kafka/wsl-migration.md)，日常命令见 [本地启动说明](local-startup.md)。

## 5. 未覆盖与下一步

- 未执行真实付费模型请求、全站所有手工功能、新一轮容量压测或 Kafka 停机/DLT 恢复故障演练；本机 Kafka 领取到账及重复投递幂等已在 §4.2 补验通过。
- RR 隔离下并发同号请求的友好幂等返回仍需隔离 MySQL 时序实验；本轮只验证顺序重试，不能替代该实验。
- 短信暂缓、公开上线安全门槛、局部冗余和大包优化仍按原待办，不在两处修复里偷换为已完成。
- 两处业务修复本身无需 SQL 迁移、下载新软件或变更凭据；独立的 WSL2/Linux Kafka 迁移及对应权益链路复验也已收口。本轮已完成上述限定范围的修复、回归、打包与实机复检，不表示其他待办或上线条件已全部满足。
