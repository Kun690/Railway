# 第三批 · 培训与办公 AI 配额

工作台沿用原权益页的申请、按活动恢复、按事件轮询和本人额度明细。在「培训与办公配额」选择项目、标段及班次。项目安全总监、安监专务可在获授权标段发布本项目次数包。培训管理员组织本标段实训和日常培训、发布资料、确认到场。演示账号周平在东线 B 标段同时具有培训和办公配置岗位。

## 本机演示

打开 [铁路工作台](http://127.0.0.1:5173/benefit)。演示密码为 `RailDemo2026!`。新装环境的班次 301 有 1 个空位，302 每份 2 次，303 为日常培训。实机脚本跑过后可以直接回看这些记录。重复演示完整报名时，可另发布一席新班。

1. 周平（13900000504）选择东线 B 标段，在「发布班次或配置次数包」中配置时间窗、份数和岗位。办公包可配置每份次数及有效期。选择已发布的活动可按版本更新名称、起止时间和开停状态。资料库支持上传公共与项目两种范围，每份最多 8 MiB。
2. 宋宁（13900000502）选择 B 标段实训并申请。刷新后按班次找回本人事件。周平此时可在名册选到宋宁。实训确认只写入成功申请和档案编号。
3. 周平核对到场人员，选择日期，填写内容、成绩，可关联已上传资料。保存后，宋宁在「人员名册」打开本人档案查看已登记培训。选择日常培训可直接从两类档案批量登记，包括无登录账号的劳务人员。更正更新同一条班次与档案关联，同时记录最近的经办人及时间。
4. 周平领取 302 办公包，在东线看到 2 次及来源活动，切到西线后查看该项目单独的额度。许川（13900000503）在西线可取阅公共资料。东线项目资料的列表、取阅和下载按归属校验。

## 实现与数据

| 原有代码 | 第三批规则 | 验证落点 |
| --- | --- | --- |
| BenefitActivityService、BenefitActivityCacheClient、AiBenefitActivityMapper | 发布后预热。配置更新沿用版本校验及事务提交后失效，预热保留已预扣库存。独立库的活动编号由 MySQL 分配，事件、申请行和权益行沿用雪花发号 | 新活动开停、过期版本、缓存故障和恢复专项 |
| BenefitClaimService、两份 Lua、BenefitKafkaConfig、BenefitClaimEventConsumer、BenefitClaimIssuanceService | v2 事件带项目、标段、类型和人员档案。预占时在 Redis 中同时保存原事件，消费前核对当前资格、事件归属及有效预占。在同一数据库事务中扣一份、确认申请，实训绑定档案，办公包写入原权益表 | 1000 人争 100 席、消费者暂停、资格撤销、DLT、补偿和重复投递 |
| BenefitClaimStatusService、BenefitView、src/api/benefit.ts | 工作范围来自会话授权，事件还校验本人和源活动。页面卸载使旧轮询失效，刷新按当前活动恢复，每轮自动轮询上限为 8 次 | 真实浏览器报名和刷新、隔离账号读取拒绝、模拟持续处理中和恢复失败 |
| BenefitEntitlementService、UserAiEntitlementMapper | 项目配额关联源办公活动，检查有效成员岗位，按到期时间和记录 ID 选择。项目路径在事务内锁定候选行并沿用条件扣减，长期有效包排最后。内部方法 `consumeInProject(userId, project)` 供第四批已鉴权的模型调用使用 | RailQuotaMySqlTest 的两项目、同期限及 50 并发测试 |
| RailRosterService、RailTrainingMapper、RailTrainingController、RailResourceController | 原账号、标段角色和档案承接报名资格。新增活动范围、实际出勤和资源三张表，扩展原申请表的档案外键。班次与档案联合唯一。资料按内容签名确定媒体类型，元数据及文件保存在同一数据库行 | 名册、档案、成绩更正、无账号人员、公共和项目资料隔离 |

迁移顺序为原 P1 活动、原 P3 申请和权益、`railway-03-training.sql`、`railway-03-demo.sql`，均在独立 `railway_demo` 库执行。前两批脚本和从空库安装的完整步骤见[演示总表](README.md)。铁路配置使用 DB 14、Kafka 主题 `railway-claim-v2` 与 `railway-claim-v2.DLT`。原配置继续使用 v1 事件。新进程自行创建主题需要 Kafka Admin 具备建主题权限，也可先准备同分区数的两个主题。

## 本机验收结果 · 2026-12-10

| 场景 | 实测结果 |
| --- | --- |
| 四模块构建 | Maven package 215 项，失败 0、错误 0、跳过 0。Web 模块强制重建普通 JAR，再由 Spring Boot 重打包。已核对启动包中内嵌 Service JAR 与本次模块产物的 SHA-256 一致。构建日志在后端 target/rail-training-maven.log |
| 席位竞争 | 真实会话、MySQL、Redis、Kafka，1000 名有资格成员由 48 个并发工作线程提交。受理 100，售罄 900，数据库剩余 0，确认的档案恰好 100，出勤和 AI 发放均为 0 |
| 资格、补偿与故障 | Redis 进程关闭后，详情从 MySQL 返回 1 席，新申请返回 2107，主题位点和数据库席位占用增量均为 0。重启后同人成功一次。暂停消费时可按活动找回处理中，按事件导出待核记录。消费前撤销岗位会进 DLT，恢复资格后原事件可完成。对同一事件额外投递 10 次，业务事实保持唯一 |
| 退席与 Broker | 对一个预占执行两次补偿仅退回 1 席，已补偿事件重放不占席，重新申请成功。另实际停止专用 Kafka Broker，数据库保持零成功申请；重启后仅确认一笔 |
| 办公配额 | 东线依次使用明天到期的两份（同到期时间按记录 ID）、下周到期的一份、长期有效的一份，西线即将到期的包始终使用 0 次。真实 MySQL 下 50 个并发调用争 10 次，成功 10 次 |
| 出勤事实 | B 标段 301 确认 1 人、登记出勤 1 人，302 发放 1 份共 2 次，303 从两类档案登记出勤 2 人。隔离样本另覆盖无账号劳务的日常登记、成绩更正、最新经办人，以及批量请求带跨项目人员时回滚 |
| 资料取阅 | 东线项目 PDF 对西线成员不可见，公共 PDF 的下载字节与上传一致。Chrome 成功解码 1×1 PNG 与 64×48 MP4；ZIP 以附件返回且下载字节一致 |
| 前端及前两批 | 类型检查、原配置和铁路配置构建通过。test:boundaries、test:acceptance、test:rail-training、test:railway、test:rail-stock 全部通过。报名恢复首次失败时提交 0 次，持续处理中自动轮询 8 次后可手动确认。多范围账号刷新后恢复原标段与活动。第一批迟到请求、按 ID 隔离及密码会话、第二批单据重试与两端结存回归通过。三种旧凭据另经真实登录、改密及数据库回查 |

第四批现场问答及 SSE 日报接入模型后，需要验证实际调用开始时按项目扣次、连接取消和日报事实汇总。本次配额扣减验证调用了真实 Service 及 MySQL。当前容量证据来自单机实例。前端生产构建仍提示主包超过 Vite 默认体积阈值。

## 接口

以下路径以 `/palm/bank/rail/projects/{project}/sections/{section}/training` 为前缀，均使用原登录 Cookie。

| 方法与路径 | 操作 |
| --- | --- |
| GET /activities、POST /activities | 选择当前范围的活动、开班或配置次数包 |
| GET /activities/{id}、PUT /activities/{id} | 读取缓存或数据库详情，发布岗按版本修改本标段配置 |
| POST /activities/{id}/claim | 限流、检查时间窗、每人一份，提交 v2 申请 |
| GET /claims/activity/{id}、GET /claims/{event} | 按活动找回状态，按事件查询本人进度 |
| GET /activities/{id}/people、POST /activities/{id}/attendance | 已确认报名名册或日常培训候选人，批量登记与更正实际出勤 |
| GET /people/{id}、GET /entitlements/me | 查看授权档案的培训记录及本人当前项目的次数 |
| GET /resources、POST /resources、GET /resources/{id} | 按可见范围筛选、上传、授权预览，download=true 请求下载 |

## 并发与冷启动复验（2026-12-12）

同一参训人用一个会话对 40 席班次同时发出 32 个 HTTP 请求。1 次受理，31 次返回 2106，Kafka 增加 1 条消息，死信增量为 0。Redis 名单只有该账号，MySQL 唯一有效报名的事件号、账号和人员档案均与请求相符。两处库存均为 39，出勤和办公额度新增均为 0。脚本见 [test-training-recovery.cjs](test-training-recovery.cjs)。

Redis 停机时，详情从 MySQL 读取，提交返回 2107。恢复专项使用保存的 Redis 数据重启。另在[案例与日报专项](test-cases-report.cjs)中用空缓存重启，等待 `BenefitActivityService.warmupUpcomingActivities` 重建活动元信息和库存后，再让原参训人报名一次。预热关闭且保留数据已丢失时，Lua 返回 2102。部署应保留铁路配置的定时预热，重启后检查活动缓存与席位。涉及未确认申请时还要按事件号核对消费进度及占位。验收脚本把预热间隔缩短到 2 秒以便复验。

## 复验

本机独立 MySQL 使用 13316，Kafka 使用 19092。已初始化的本机 Kafka 可以在后端根目录用 `java -cp 'D:/kafka/libs/*' kafka.Kafka target/rail-broker.properties` 重启；其他环境可配置已有 Broker。常规演示可用原限流配置，1000 人席位测试单独将每秒放行值调至 2000。后端根目录执行以下命令。

```powershell
$env:RAIL_DB_PORT = '13316'
$env:RAIL_IT_PORT = '13316'
$env:RAIL_DB_PASSWORD = Get-Content target/rail-local-password -Raw
$env:RAIL_LEGACY_AES_KEY = 'rail-legacy-demo'
$env:KAFKA_BOOTSTRAP_SERVERS = '127.0.0.1:19092'
mvn.cmd -pl palm-bank-life-web -am package
java -jar palm-bank-life-web/target/palm-bank-life-web.jar --spring.profiles.active=railway --benefit.claim.permits-per-interval=2000
```

在继承同一组变量的另一终端执行 `node docs/railway-demo/test-training-seats.cjs` 和 `node docs/railway-demo/test-training-recovery.cjs`。若设置 `$env:RAIL_IT_OWN_BROKER='1'`，恢复脚本会创建测试专属 KRaft Broker 并实际停机重启。脚本使用本机 Java、Kafka 安装目录的 libs（通过 KAFKA_HOME 选择）、redis-server、redis-cli、mysql 和 pwsh，在临时端口运行 Redis 和测试 API，清理此次创建的 MySQL 样本。在前端根目录按铁路模式构建并启动预览，执行 `npm.cmd run test:rail-training`。浏览器脚本使用本机 Playwright 和 Chrome，变量沿用首批配置。顺序运行各脚本，可以避免演示账号的登录会话被另一脚本轮换。复验首批时可设置 `$env:RAIL_PREVIEW_RUNNING='1'` 复用已运行的 5173 预览。

核对超过 5 分钟的处理中事件时，配置用于本机 Redis 的 REDISCLI_AUTH 后，从后端目录执行 `./docs/railway-demo/list-training-pending.ps1 -ActivityId 301 -Minutes 5`。输出事件、受益人、缓存状态、等待时间和数据库状态。用同一事件号核对应用投递日志、消费组积压和 DLT，Redis 的 `benefit:claim:status:{eventId}` 中保留预占时的 envelope。持有原席位的事件可在恢复资格后按原消息重放；已经补偿的申请重新占位取得新事件。人工处理时登记事件号、所查位点、数据库状态、经办人、处置时间和最终余量。超过缓存保留期的事件需要结合日志和数据库核对。
