# 铁路施工现场协同管理系统 · 前四批联合验收

## 最终结论（2026-12-12）

前四批及核心方案的五组补充条件在本机铁路演示环境通过。第五批机械审核、组织地图等扩展另行安排。下表记录本次实测。官方模型样例、千人争抢和 JMeter 压测保留 2026-12-10 的历史结果。

| 批次 | 复验操作与结果 | 本机证据 |
| --- | --- | --- |
| 身份与范围 | 从空 MySQL 库按演示首页顺序执行全部 15 份 SQL。Chrome 验证项目、标段和岗位对列表、总数、详情及证件的约束。东线请求晚于西线返回，页面仍显示西线 1 人。本人编辑、改密后旧会话失效、退出及重登均通过。 | [安装与页面日志](../../target/rail-close-clean.log) |
| 物资台账 | A 库 100.00、B 库 20.00，调拨 12.50 平方米。丢弃成功响应后刷新页面，用原 Token 重试。SQL 仅 1 张调拨单，A 库 87.50、B 库 32.50，合计 120.00。32 并发取号、反向调拨、租期到期后重试和回滚均通过。 | [库存与并发](../../target/rail-close-clean.log) |
| 培训与配额 | 同一账号对 40 席实训同时提交 32 次。受理 1 次，重复 31 次，Kafka 仅增加 1 条消息，死信增量 0。Redis 和 MySQL 均余 39 席，唯一报名匹配事件号及人员档案，出勤和 AI 发放均为 0。另验证 Kafka 停机恢复、重复补偿和 10 次重投。 | [恢复与并发](../../target/rail-close-training.log) |
| 案例与 AI 日报 | Chrome 验证阅读计数、案例讨论、搜索和看板。经办人收到首段后触发页面超时，旧流关闭，新流可以提问。另验证服务端断流、自动重连、输出中退出和重新登录。两次旧连接提交都被拒绝，4 次有效调用后测试额度从 7 降到 3。随后取消、退出及撤岗三次调用后余量为 0。 | [案例与 SSE](../../target/rail-close-cases.log) |

### 五组补充条件

1. **Redis 故障。** 两个项目有各自案例。取关注流第一页后停掉同一个 Redis，原游标续页无重复。按案例 ID 核对 B 标段 2 条、A 标段 1 条、另一个项目 1 条，热度全为 0。Chrome 的实训详情与 MySQL 同为 7／7。新报名返回 2107，Kafka 新事件和数据库占用均为 0。空缓存重启后，定时预热重建活动信息和席位，原账号提交一次成功，Redis 与 MySQL 均余 6 席。[停机时的页面](../../target/rail-cases-dykH0Y/redis-fallback.png)
2. **额度。** `RailQuotaMySqlTest` 验证当前项目内优先扣即将到期的包，同到期日按 ID 升序，长期有效的包最后扣，另一项目额度保持不变。50 个并发请求恰好扣减 10 次。
3. **关注。** 已关注 1 人，上限为 2，并发关注另外两人只新增 1 条关系。重复关注原作者成功，数量仍为 2。另一个项目单独计数。
4. **看板。** `StockReportTest` 以 1 月 2 日为截止日，复核跨年 7 日、7 月、空期结存承接及全期调拨去重。`StockBoardRollbackMySqlTest` 验证快照写入失败时保留原快照与时间。
5. **页面与旧账号。** 恢复失败时报名提交 0 次，处理中自动轮询 8 次后停止，手动刷新可确认。回复失败保留草稿和对象。注册与改密验证 72／73 字节边界，短 AES 登录后转为 BCrypt，超长 AES 保持原值至主动改密，历史 BCrypt 登录与改密成功。

### 复验条件与限制

- [本轮 Maven 日志](../../target/rail-close-maven.log)记录四模块打包成功，242 项通过，失败、错误、跳过均为 0，含 25 项独立 Redis 测试。另有 3 个面向原账户专用库的可选测试类未配置对应库，报告为 0 项，详见下方复验说明。
- 前端完成类型检查、两种模式生产构建和原账户模式的 `test:boundaries`、`test:acceptance`、`test:social`、`test:views`、`test:branding`。两种模式的 Vite 构建均提示部分产物超过 500 kB。
- Redis 空库重启的复验把预热周期缩短到 2 秒。关闭预热且丢失活动缓存时会返回 2102。恢复流量前需核对预热与未确认申请，详见[培训与配额](training.md)。另用保留快照的 Redis 重启验证了同人报名恢复。
- 超时用例只推进 Chrome 的 180 秒页面计时器，HTTP、SSE 和服务端按真实时间运行。上游由本机提供可控分片。旧流标识作废后，重登页面只出现新回答。截图在前端 `target/acceptance/rail-ai-timeout.png` 和 `target/acceptance/rail-ai-relogin.png`。本机 `target` 下的日志和截图随构建目录清理而删除。

## 联合验收环境

验收环境为本机 Chrome、两个铁路 Spring Boot JVM、MySQL、Redis 与 Kafka。经办人、参训人和安监负责人在同一个新项目办理业务，另用西线账号检查隔离。数据库只预置成员、两笔期初、一席待开放实训和负责人两次办公额度。每轮生成新的项目编号，测试结束后清理该项目。批次范围及初始安装顺序见[演示首页](README.md)。

## 一次现场实训的证据

| 操作 | 实测及判定依据 |
| --- | --- |
| 经办人交接防护网 | A、B 期初分别为 100.00 和 20.00 平方米。首个 POST 已提交，浏览器丢弃其响应。重载后比较两个 POST 的完整参数和 Token，两次请求对应同一张交接单。库存为 87.50 和 32.50 平方米。 |
| 负责人组织实训 | 先上传项目 PDF，再从页面开放一席实训。参训人成功报名，刷新后仍已确认。读取实际投递的 Kafka 消息，再投递相同消息 10 次，等消费组位点追平 11 次投递，MySQL 只有 1 条成功报名，剩余席位为 0。 |
| 负责人登记出勤 | 在名册选择已报名人员，登记日期、内容、成绩并关联上传的 PDF。参训人打开本人档案，可见本次实训与成绩。 |
| 参训人交流案例 | 负责人发布并关联本班和 PDF。参训人从关注流阅读、收藏、提问，负责人回复，参训人能读到回复。浏览器连续停留后首次计数，当天重读返回未重复计数。西线账号的搜索总数为 0，热榜及两个附件入口都按项目隔离。 |
| 次日核查 | 日报节点用北京时间推进一天。比较切换前后的调拨流水号和业务时间、报名事件和发生时间、出勤日期。昨日为调拨 1 笔、12.50 平方米、内部净量 0.00、结存 120.00，报名与实到各 1 人。页面回查同一流水号和同一人员档案。 |
| 真实模型 | 2026-12-10，官方 DeepSeek 接受一次合成日报请求，上游 HTTP 200。浏览器记录 226 个 SSE 事件（含结束事件），SQL 核对负责人总额度 2、已用 1。生成文本正确区分了实训报名 1 人、实训到场 1 人、日常出勤 0 人、待核出勤 0 人，并给出了调拨笔数、面积、零净量和 120.00 平方米结存。该结果来自一次指定样例。 |
| 手机宽度 | Chrome 使用 375 和 390 CSS 像素视口，实际点击登记、恢复报名、阅读及回复，随后从看板进入日报。窄屏日报按规格展示带字段名的数量，每个数字均在视口内。 |

2026-12-12 用本轮打包的 JAR 和铁路前端构建重跑三账号跨日流程。项目 32116437 的调拨号为 `961306636839026688`，报名事件号为 `961306643956760576`。测试时钟跨日后回查到相同调拨和培训事实。浏览器收到了本机模型的 3 个 SSE 事件，负责人剩余 1 次额度。四张页面截图留在联合日志首行指向的目录。[本轮联合日志](../../target/rail-close-core.log) · [终态 SQL](../../target/rail-cases-6LWbvd/ledger-evidence.txt) · [窄屏昨日台账](../../target/rail-cases-6LWbvd/04-yesterday.png) · [12 月 10 日真实模型回答](../../target/rail-cases-ikxNxj/model-answer.txt) · [案例与日报专项](cases-and-report.md)

## 2026-12-10 构建与回归

四模块 Maven package 通过 217 项，失败、错误、跳过均为 0。真实 MySQL 专项覆盖多项目额度隔离、同到期时间的扣减顺序及 50 个调用争 10 次的终态。短 AES、超长 AES、历史 BCrypt 均经登录、改密及数据库比对。[Maven 结果](../../target/rail-core-final.log) · [旧账号结果](../../target/rail-final-legacy.log)

前端通过 vue-tsc、原模式与铁路模式生产构建。铁路的身份、物资、培训及案例页面已复验，旧范围迟到响应和恢复失败时零报名提交均通过。原模式的 boundaries、acceptance、social、views 和 branding 回归通过。Vite 报告主包超过 500 kB。

## 铁路班次读取压测

Apache JMeter 5.6.3 同机访问真实铁路 API，32 个线程、3 秒升压、运行 20 秒。以负责人会话读取项目 1、标段 12、班次 301。每个样本断言 HTTP 成功及业务码 0。吞吐取首个请求开始至最后一个响应完成的时间窗口，延迟为单个 HTTP 请求的耗时。[JMeter 计划](../jmeter/src/test/jmeter/rail-training-detail.jmx)

| 采样数 | 请求/秒 | P50 | P95 | P99 | 最大值 | 响应分类 |
| ---: | ---: | ---: | ---: | ---: | ---: | --- |
| 70,489 | 3,580.48 | 8 ms | 12 ms | 16 ms | 96 ms | HTTP 200 且业务码 0 共 70,489，传输、HTTP 和业务失败均为 0 |

独立 SQL 在压测前后各读一次。两端结存均为 87.50／32.50，调拨 1 笔，班次余量 0、成功报名 1 人、出勤 1 人，负责人项目样例包剩余 2 次。带收费调用的联合验收使用另一份新建项目额度。[逐项摘要与 SQL 结果](../../target/rail-load-9b353175f27b40b39ac3abf18f2226ca/summary.json)

## 报名并发及故障

同一个报名脚本分别在每秒 2,000 个许可、每分钟 2 个许可的临时铁路 API 上执行。每轮创建 1,000 名合资格参训人、100 个席位。第一名参训人立即重复提交一次，其余 999 名由 48 个工作线程提交。每轮共 1,001 次 POST，消费完成后单独查库。

| 入口许可 | 受理 | 重复 | 限流 | 售罄 | 成功报名／剩余席位 | 已登记出勤／AI 发放 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 2,000／秒 | 100 | 1 | 0 | 900 | 100／0 | 0／0 |
| 2／分钟 | 1 | 1 | 999 | 0 | 1／99 | 0／0 |

两轮的成功档案数分别等于成功申请数。脚本支持通过 `RAIL_TEST_API_PORT` 指向临时实例，高放行执行 `node docs/railway-demo/test-training-seats.cjs`，低放行追加 `--limited`。[高放行结果](../../target/rail-final-seats-open.log) · [限流结果](../../target/rail-final-seats-limited.log)

专用 Kafka 真实停机期间，申请保持处理中，数据库成功报名数为 0。恢复后恰好确认 1 人。Redis 停机时，班次详情回源，新报名没有创建 Kafka 事件或增加席位占用。物资专项复验了 32 并发取号、逆向调拨、锁租期内外竞争、失败回滚及同号回查。[培训故障日志](../../target/rail-final-test-training-recovery.log) · [物资竞争日志](../../target/rail-final-test-stock-concurrency.log)

运行中曾尝试在共用 Windows Broker 上删除临时主题，Kafka 重命名分区目录时遇到文件占用并停机。已离线归档该测试主题的三个残留分区，用原目录重启并核对铁路消费组三个分区积压均为 0。随后在原演示消费者上完成了上述两轮席位核对。脚本在共用 Broker 上保留测试主题。

## 多实例运行口径

铁路配置在 Redis 同一逻辑库内分配 64 个雪花机器槽，进程标识使用独立 UUID。启动时原子占槽，续期通过 Lua 比较当前持有者，每次发号在返回前再向 Redis 确认。两个同机 JVM 同时在线，从实际案例 ID 解出的机器位分别为 0 和 1。持有者变化后原进程拒绝发号，空槽可以重新占用。下线后保留 60 秒租期。所有同时写同一铁路库的应用须使用同一 Redis 登记库、相同的发号规则和同步的系统时钟。首次由旧 IP 规则升级时，先停旧版铁路写入实例，再切换。原账户配置仍使用原注册方式。

SSE 连接保存在持有它的应用进程。测试网关按已登录 Cookie 分配后端并保持会话亲和，两个账号实际命中两个 JVM。网关核对同一连接 ID 的 GET 建连与 POST 生成命中同一 JVM，浏览器收完分片并看到剩余次数。部署使用同类会话亲和策略，并允许 SSE 响应即时转发。当前记录覆盖本机双实例路由和单机读取负载。

## 复验入口

按[演示首页](README.md)准备独立数据库和账号。首次安装在空库按顺序执行 SQL，已安装的环境直接复用。设置铁路库凭据和下文的浏览器变量。Redis 集成测试使用专用的 127.0.0.1:16379，确保该端口为本次测试独占。切换到后端根目录执行以下 PowerShell 命令。

```powershell
$env:RAIL_IT_PORT = $env:RAIL_DB_PORT
$redis = 'redis://127.0.0.1:16379'
mvn.cmd -pl palm-bank-life-web -am package "-Dit.redis.address=$redis" "-Dit.social.redis.address=$redis" "-Dit.view.redis.address=$redis"
```

本轮采用 13316 的 `railway_demo` 验证铁路 MySQL 用例。原账户测试类 `BenefitMySqlIntegrationTest`、`CommunityViewMySqlIntegrationTest` 和 `TradeBoardMySqlIntegrationTest` 另外使用 `palm_p3_it` 或 `palm_board_it` 专库，本轮没有启用这三类测试。原账户前端五组回归和铁路库集成测试均单独执行。

前端工作区如经 Windows 目录联接跨盘访问，先执行 `Set-Location -LiteralPath (node -p "require('fs').realpathSync(process.cwd())")`，让 Vite 使用项目的实际路径。进入前端仓库，按顺序执行以下命令。原账户五组脚本用原模式产物。

```powershell
npm.cmd run type-check
npm.cmd run build-only
npm.cmd run build-only -- --mode railway --outDir target/rail-dist
npm.cmd run preview -- --mode railway --outDir target/rail-dist --host 127.0.0.1 --port 5173 --strictPort
```

本轮另用全新的 13317 MySQL 和 16381 Redis 复验安装。按[演示首页](README.md)启动独立的 18086 铁路后端，依次运行 `./docs/railway-demo/test-legacy-login.ps1` 和 `node docs/railway-demo/test-stock-concurrency.cjs`。在另一前端终端设置 `$env:RAIL_PREVIEW_RUNNING='1'` 复用上述预览，依次运行 `npm.cmd run test:railway`、`npm.cmd run test:rail-stock`、`npm.cmd run test:rail-training`。旧账号与注册测试会创建演示用户，建议使用空库安装的演示副本。

启用前端联验需设置 `RAIL_CASE_UI_DIR` 为前端根目录，以及 `PLAYWRIGHT_MODULE` 和 `PLAYWRIGHT_CHROME_EXECUTABLE`。如验收脚本日志缺少 Chrome 的通过记录，请检查这些变量。以本机 19092 的独立 Kafka 运行下列脚本，培训恢复脚本另起专用 Broker 测试停机。

```powershell
$env:RAIL_IT_OWN_BROKER = '1'
node docs/railway-demo/test-training-recovery.cjs
node docs/railway-demo/test-cases-report.cjs
node docs/railway-demo/test-core.cjs
```

### 联合流程、官方模型与压测

1. 保留 Web 模块的测试类目录，次日入口从其中加载测试时钟。后端脚本使用 `RAIL_DB_PORT` 和 `RAIL_DB_PASSWORD` 连接独立演示库，Kafka 安装目录可用 `KAFKA_HOME` 指定。
2. 联合脚本启动独立 Redis、两个应用实例、测试网关和浏览器，核对终态并清理本轮 MySQL 样本。每轮独占 Kafka Topic 与消费组，在共用演示 Broker 上保留以便查询。
3. 真实模型复验命令为 `node docs/railway-demo/test-core.cjs --live-model`。项目配置提供 `DEEPSEEK_API_KEY`，该入口只向官方地址发起该次合成日报生成。普通复验命令使用本机流式响应，无模型费用。
4. 压测在已启动的铁路演示后端执行。设置相同数据库变量并运行 `./docs/railway-demo/measure-training.ps1 -JMeterJar D:/software/apache-jmeter-5.6.3/bin/ApacheJMeter.jar`。每轮在后端 target 下创建独立目录，包含逐请求 CSV、JMeter 日志和业务状态摘要。多个验收脚本依次运行，以免轮换同一演示账号的会话。

五组补充验收对应的原始专项包括 Redis 不可用时实训和社区的读写结果、项目内多包扣次顺序、并发关注上限、跨年物资快照，以及页面恢复和旧密码兼容。[物资台账](stock-ledger.md) · [培训与配额](training.md) · [社区与日报](cases-and-report.md) · [身份与范围](README.md)
