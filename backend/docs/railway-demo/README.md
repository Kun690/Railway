# 铁路改造排期与首批演示

工作台提供人员名册、物资台账、培训与办公配额、案例交流、项目搜索、问答与日报。新装环境使用下文的脚本顺序。已有前三批的环境从社区底表和 04 脚本继续。[物资台账验收](stock-ledger.md) · [培训与配额演示](training.md) · [案例与日报演示](cases-and-report.md)

2026-12-12 完成前四批最终复验。三账号跨日实训、双实例发号、窄屏工作台、Redis 故障恢复、同账号并发报名和 SSE 会话恢复的结果及复验命令见[前四批联合验收](core-acceptance.md)。其中官方模型样例和压力数据采集于 2026-12-10。

## 基线与业务口径

2026-12-10 开工时两个工作区均在 master，比各自的 origin/master 超前一个提交。后端 HEAD 为 `2f48183`，前端为 `88aafd8`，分别等于本仓库的 `pre-railway-2026-12-10`。后端已有核心方案的 19 行新增、1 行删改，以及未跟踪的 `docs/kafka/install-wsl-components.ps1`。前端工作区干净。

以工作区的[核心方案与完整接口清单](../railway-adaptation-core-plan.md)为依据。核对旧代码得到 8 个业务 Controller、49 个方法映射、11 个页面入口和首页跳转。业务参考原稿图 1 至 3 给出管理人员与劳务人员的字段和培训关联，图 3 至 6 给出机械验收、培训资源和组织地图。首批用导入名册表达组织来源。岗位授予与本人资料编辑独立。

## 批次与验收出口

| 批次及前置 | 用户操作 | 原实现 | 铁路规则与数据 | 完成判据 |
| --- | --- | --- | --- | --- |
| 一 · 身份与范围，依赖当前基线 | 注册、登录、改密、退出、编辑本人资料，选择授权范围，查看管理和劳务档案及持证材料 | UserController、UserLoginService、UserMapper、user_token、会话拦截器、LoginRequired、统一响应和 PageResult。Vue 登录、注册、改密、个人资料、LayoutIndex、Pinia、Axios | 新增项目、标段、项目成员、标段岗位、人员档案五张表。账号在同项目至多绑定一份档案，劳务可无账号。项目成员与标段岗位均须生效 | 两项目三标段，列表、总数、详情、附件和撤权一致；迟到请求不能改写工作范围。验证 72/73 字节、历史 AES/BCrypt、改密换会话及本人编辑 |
| 二 · 物资收发与调拨，依赖一 | 经办人查目标库位、领 Token、登记到货／领用／调拨，核对流水和看板 | RechargeView、RealtimeTransfer、UserCard、TransferData、TransferTable、TradeController、TradeServiceReconciliationService、UserMapper 条件更新、TradeRecordMapper、TradeBoardTaskService、TradeBoardRefreshScheduler、TradePeriodReport | 新建库存对象、流水及快照，数量 DECIMAL(18,2)。项目调拨授权、两端库位授权、同规格同单位、凭据行唯一。锁从用户 ID 改为库存行 ID | 按下节调拨样例开工，再测真实 MySQL 并发、非法数量、回滚、双向锁顺序和跨年报表 |
| 三 · 培训与办公配额，依赖一，联演接二 | 发布实训与办公次数包、报名并找回进度、登记出勤与成绩、关联档案、上传和授权取阅资料、查看剩余次数 | BenefitView、两个 Benefit Controller、BenefitActivityCacheClient、BenefitClaimService、Issuance/Status/Failure 服务、BenefitKafkaConfig、BenefitEntitlementService、UserAiEntitlementMapper | 活动与成功申请加项目、标段、类型、资格及受益人。数据库成功申请、实际出勤、个人次数各有事实；班次＋档案唯一，附件记录归属。办公次数按当前项目及本人扣减 | 1000 抢 100 席在有效资格和放行条件下确认 100，事件重放十次只确认一次；50 并发争 10 次只扣 10 次；恢复、补偿、资料隔离、出勤可回查 |
| 四 · 案例、搜索与 AI 日报，依赖一至三 | 发布案例、回复与收藏、关注作者、查榜与搜索、现场问答，从看板生成昨日说明 | CommunityPostService、CommunityFollowService、CommunityTimelineCache、HotPostRankingService、CommunityViewService、SearchAllService、SseEmitterService、DailyReconciliationPromptBuilder；复用现有社区、搜索、SseView 和 ECharts 页面 | 内容、关系、缓存键、作者版本、榜单及游标纳入项目。回复随父帖鉴权，阅读与出勤分别记录。后端先算北京时间昨日事实、单位、待核项及刷新时间，模型按用户点击解释 | 按下表验证讨论、关注、缓存降级；项目隔离到附件、统计及批量互动，昨日调拨一笔净变动零，报名与出勤各一人，SSE 首包、取消、退出与断线可验 |
| 扩展 · 机械审核、组织地图，依赖一；资源门户依赖三 | 批量设备进退场、监理审核；组织树选点、空间导入、按岗位维护网格 | 现有成员范围、表单、事务和分页；培训资料列表可供门户使用 | 设备独立编号，一单多设备，审核与在离场状态分开。地图关联项目、组织、岗位和网格；履职、监督、隐患整改另行确认发现／整改／复核人 | 重复审核只生效一次，退回保持原台账；验证 GeoJSON/KML 导入、地图与树联动和编辑归属；整改销号按正式流程单独验收 |

### 代码与故障场景排期

| 现有实现 | 接入与验收 |
| --- | --- |
| SnowflakeIdWorker、Redis 机器号登记、TradeServiceReconciliationService 中的 trySet、withAccountLocks、事务回调 | 批二验证同毫秒批量、回拨和多实例机器号排他；长 ID 在浏览器往返用字符串。32 个并发取 Token 复用同一请求号且 TTL 不续。单库存对象锁、双对象去重升序锁、逆序解锁跨越提交／回滚；测试固定租期超时。已提交流水作幂等依据，提交后 CAS 清本次 Token。验证等锁后旧快照及调用方返回，参照 TradeTokenRedisIntegrationTest、TradeServiceReconciliationServiceTest |
| TradeBoardSnapshot、TradeBoardMySqlIntegrationTest | 批二按库位、规格和单位汇总。北京时间 1 月 2 日检查从上年 12 月 27 日起的七日、上年 7 月起的七月、全期包含窗口外流水。空期补零并承接结存；手动、定时刷新均记录实际时间，失败保留旧快照 |
| BenefitActivityCacheClient、benefit_claim_reserve.lua、benefit_claim_compensate.lua、Kafka 发布、消费与 DLT | 批三把活动详情 String 缓存、空值、随机 TTL、互斥二次检查和预热用于班次；Set 防重、Hash 记录归属和状态，Lua 预扣与补偿。停 Redis 时详情回源，新增报名零投递零占席。恢复后同人成功一次。停消费、发送确认超时保留处理中，事件与活动＋用户双重幂等；修复或补偿前核对数据库与事件归属。用 BenefitKafkaIntegrationTest、BenefitMySqlIntegrationTest 及 Redis 专项核对终态 |
| UserAiEntitlementMapper、BenefitEntitlementService、BenefitView | 批三验证按项目、本人、到期升序、无到期最后、同期限 ID 升序选包。条件扣减冲突重试，乙项目额度保持原值。页面首次恢复失败禁止提交，处理中自动轮询最多八次，再手动恢复 |
| CommunityViewService、usePostViews、热榜 Lua、CommunityFollowService、CommunityTimelineCache | 批四验证前台连续五秒、当日去重、作者自览、热度事务与 ZSet 重建。发起人数据库行锁覆盖按项目计数与写关注，上限二、已有一时并发关注两人仅新增一，重复关注仍成功。共同关注集合交集、版本化作者索引、首屏水位、长 ID 严格游标及历史回源均按项目；停 Redis 时热榜返回本项目普通列表，动态按原游标续页无重复。对照同名服务及 Redis/MySQL 专项 |
| CommunityController、CommentReplies、SearchController、SearchAllService | 批四验证点赞与取消、收藏与取消、批量互动、回复父子关系及本人删除。回复失败后保留草稿及对象，重试成功才清空。在人员、案例、物资流水三类 MyBatis 搜索中逐项核对列表与总数；成员调离后验证榜单、关注流与文件权限 |
| SseEmitterController、SseEmitterService、DailyReconciliationPromptBuilder、SseEmitterQuotaTest | 批四沿用 GET 建连、POST 普通问题／日报、OkHttp 上游与分片渲染。输入、权限、连接校验通过后才扣额；测试首包早到、切项目、断线、取消和卸载。模型只收到获授权的聚合与业务标签；验证请求跟踪、敏感字段及两份办公额度扣为一份 |
| Vue Router、Pinia、Axios、MyBatis XML、公共响应、MDC、MapStruct、现有构建和验收脚本 | 各批使用原四模块、前端基础客户端和手写领域 API；保留请求 ID、异步清理、真实依赖专项及模拟 API 页面回归。JMeter 与校验 SQL 在后续批次使用独立 Redis 键、Kafka Topic、附件目录和数据库事实测吞吐、延迟及错误分布 |

### 第二批首张调拨单

项目 1 的经办人 501 已有项目调拨授权，标段 11、12 均有有效物资岗位。下一批给两个库位分别绑定这两个标段，并给经办人授予两端库位操作权。库存按项目、库位和规格唯一。先准备同规格防护网 A 库 100.00、B 库 20.00 平方米，取项目＋经办人域内的 Token，凭同一交接单行从 A 向 B 调 12.50。在数据库提交完成后丢弃首次响应，以相同 Token 和参数重交。检查两次返回指向同一流水，流水数为 1，结存 87.50 与 32.50，合计 120.00。改数量或凭据应报内容冲突；按同一实物单行换 Token 仍能识别。该库存与写入链路属于第二批。

## 首批文件与接口

- 后端 `application-railway.yaml` 与 `RailwayRoutesConfig.java` 选择独立 schema、机器号键前缀、Redis DB 14、铁路 Cookie 名和业务路由。首批停用了权益预热与消费。第三批接入铁路 v2 主题、活动预热和消费，物资看板继续按铁路调度配置运行。
- `railway-01-roster.sql` 增加五张业务表。`railway-01-demo.sql` 在一个事务中导入授权及两类人员。项目＋账号唯一绑定档案，项目＋人员编号唯一；标段复合外键校验所属项目。岗位可多选、多标段分别授权。演示导入中的管理档案都关联组织账号，劳务档案允许独立存在。
- `RailRosterController.java → RailRosterService.java → RailRosterMapper.xml` 读取旧会话的账号 ID。分页、总数、详情使用相同的行可见性条件，多岗位通过 EXISTS 去重。普通成员只查本标段本人，物资经办人、安监岗位、培训管理员可查获授标段的名册。角色集合是本批选用的演示口径。
- 前端 `LayoutIndex.vue`、`router/index.ts` 接入原工作台，`src/api/rail.ts`、`RailRosterView.vue`、`RailPeople.vue` 负责授权范围、分页和分类详情。切范围或换会话时旧组件卸载、请求取消，响应写入前再次检查是否失效。原注册、改密、资料编辑仍使用原客户端。

以下路径均位于 `/palm/bank`。注册、登录、退出、改密、本人资料读写共六个身份操作沿用原契约。

| GET 路径 | 返回与校验 |
| --- | --- |
| `/rail/scopes` | 当前会话有效的项目、标段及岗位集合；只有身份的新账号得到空数组 |
| `/rail/projects/{project}/sections/{section}/people?page=1&size=20` | 授权行和 totalSize；每页 1 至 100，非法范围返回业务错误 |
| `/rail/projects/{project}/sections/{section}/people/{id}` | 同时验证项目、标段、角色、档案 ID；不可见与不存在采用相同详情错误 |
| `/rail/projects/{project}/sections/{section}/people/{id}/credential` | 重查档案归属后读取受管目录中的持证样本；演示样本为 1001.txt，第三批再接资料上传 |

## 本机验收记录

2026-12-10 使用本机独立 MySQL 8.0.13 实例（13316）、铁路后端（18086）和 Chrome 预览（5173）。原业务数据库账号缺少创建独立库的权限，验收实例使用后端 `target/rail-mysql-data` 作为数据目录。已启动的预览可直接用于下表四个账号。重启该环境时，先从后端根目录运行：

```powershell
mysqld --no-defaults "--datadir=$PWD/target/rail-mysql-data" --bind-address=127.0.0.1 --port=13316 --mysqlx=0 --console
```

再从后端根目录打开另一终端，设置该实例的运行参数。测试账号和本地生成的库密码保存在单独的演示环境中。

```powershell
$env:RAIL_DB_PORT = '13316'
$env:RAIL_DB_PASSWORD = Get-Content target/rail-local-password -Raw
$env:RAIL_LEGACY_AES_KEY = 'rail-legacy-demo'
$env:KAFKA_BOOTSTRAP_SERVERS = '127.0.0.1:19092'
java -jar palm-bank-life-web/target/palm-bank-life-web.jar --spring.profiles.active=railway
```

| 检查 | 实测结果 |
| --- | --- |
| 四模块 Maven package | 208 项，失败 0、错误 0、跳过 0。其中新增 3 项真实 MySQL 岗位、成员撤销及多岗位回归；身份专项单独执行 28 项通过 |
| 原配置前端 | type-check、生产构建、test:boundaries 和 test:acceptance 通过 |
| 铁路构建与实机 Chrome | test:railway 通过。经办人 A/B 各两人、普通成员 B 一人、西线账号无法取得东线数量、档案与附件；周平东线请求晚于西线呈现后，西线仍显示一人 |
| 旧账号及本人资料 | 三类旧凭据均通过真实登录、数据库回查和改密。72/73 字节注册与改密、旧会话作废、本人编辑、新注册账号无岗位均通过 |
| 后续实测 | 第二批调拨响应丢失、反向并发、租期超时和报表，以及第三、四批铁路版缓存／消息／配额／SSE 用例，按各批计划执行 |

本次 Maven 输出在后端 `target/rail-maven.log`，页面截图在前端 `target/acceptance/railway-roster.png`。前端构建报告主包超过 Vite 默认体积提示阈值。

## 演示环境与复现

从后端根目录运行。需要 MySQL 8、原项目的 Redis 配置和 Java 8。铁路配置默认访问本机 MySQL 3306 的 railway_demo，后端监听 127.0.0.1:18086。可用 RAIL_DB_PORT 指定独立 MySQL 端口。项目原账户使用原启动方式。两种模式分别发放 railway-demo-token 和 palm-bank-token。

首次安装时在 MySQL 创建空库 `railway_demo`（utf8mb4）并为演示用户 `railway_app` 授予该库权限。进入选中该库的 mysql 客户端后，按顺序执行下列脚本一次。先执行基线与 P0，沿用现有 user、user_token 及手机号唯一约束。首批名册重导会因主键冲突报错并回滚演示数据事务。

```sql
USE railway_demo;
SOURCE docs/sql/p0-baseline-schema.sql
SOURCE docs/sql/p0-foundation-migration.sql
SOURCE docs/sql/railway-01-roster.sql
SOURCE docs/sql/railway-01-demo.sql
SOURCE docs/sql/railway-02-stock.sql
SOURCE docs/sql/railway-02-demo.sql
SOURCE docs/sql/p1-benefit-activity-migration.sql
SOURCE docs/sql/p3-ai-entitlement-migration.sql
SOURCE docs/sql/railway-03-training.sql
SOURCE docs/sql/railway-03-demo.sql
SOURCE docs/sql/p4-hot-post-event-migration.sql
SOURCE docs/sql/v1.2-community-follow-migration.sql
SOURCE docs/sql/v1.3-community-view-migration.sql
SOURCE docs/sql/railway-04-cases.sql
SOURCE docs/sql/railway-04-demo.sql
```

在后端根目录设置 `RAIL_DB_USERNAME`、`RAIL_DB_PASSWORD`，以及所用实例的 `RAIL_DB_PORT`，运行以下命令。证件目录默认相对于后端根目录，可通过 `RAIL_CREDENTIAL_DIRECTORY` 指定。前端在其仓库根目录启动，浏览器打开 http://127.0.0.1:5173/login。

```powershell
mvn.cmd -pl palm-bank-life-web -am package
java -jar palm-bank-life-web/target/palm-bank-life-web.jar --spring.profiles.active=railway
```

```powershell
npm.cmd run dev -- --mode railway --host 127.0.0.1 --strictPort
```

四个样例账号的演示密码均为 `RailDemo2026!`。

| 登录账号 | 操作与预期 |
| --- | --- |
| 13900000501 · 林舟 | 登录进入东线 A，看到林舟、陈峰两人。点击林舟查看岗位、学历、专业年限及持证样本；点击陈峰查看班组、工种、进场日期。切 B 可见宋宁和周平 |
| 13900000502 · 宋宁 | 仅有东线 B 普通成员岗位，名册与总数均为一人。可查本人档案 1003，周平的 1004 返回无权查看 |
| 13900000503 · 许川 | 仅有西线 C，列表一人。直接请求东线 A 列表、详情 1001 或其持证材料均返回业务错误；把 1001 放入西线合法详情路径同样被拒绝 |
| 13900000504 · 周平 | 明确获授东线 A、B 与西线 C。B 兼任两个岗位，列表两人。用自动验收脚本延后东线 A 响应，先切西线 C，放行旧响应后仍显示许川一人 |

点击右上昵称进入原个人资料及改密页。注册新账号后工作台显示待授权。授权操作由演示名册导入；线上组织同步、岗位维护界面列入后续组织管理工作。

## 回归命令

历史 AES 实测使用单独的测试密钥。启动铁路后端前设置 `RAIL_LEGACY_AES_KEY` 为专用 16 字节演示值，在相同环境执行 `./docs/railway-demo/test-legacy-login.ps1`。脚本注册三个无岗位账号，分别准备短 AES、超长 AES 和历史 BCrypt 样本，通过真实登录、改密接口并核对数据库中凭据的迁移或保留。73 字节明文的旧 AES 密文经 Base64 编码需要 108 字符，首批迁移把演示库原有的 100 字符密码列扩为 TEXT。

- 后端在上述凭据基础上设置 `RAIL_IT_PORT` 等于本机演示 MySQL 端口，再运行 Maven 测试。新增 `RailRosterMySqlTest` 在独立事务内撤销标段岗位或项目成员，验证查询、总数与详情，结束时回滚。原 `UserLoginServiceTest` 覆盖短 AES 渐进迁移、超长 AES 保留、历史 BCrypt、改密轮换会话和本人编辑。
- 前端 `npm.cmd run build` 生成原模式产物，并运行类型检查。运行 `npm.cmd run test:boundaries` 与 `npm.cmd run test:acceptance` 验证原工作台。脚本的 Playwright 与 Chrome 可通过 PLAYWRIGHT_MODULE、PLAYWRIGHT_CHROME_EXECUTABLE 指定，取值见后端 docs/testing/README.md。
- 铁路后端运行时，在前端执行 `npm.cmd run build-only -- --mode railway --outDir target/rail-dist` 和 `npm.cmd run test:railway`。脚本占用本机 5173 作为同源预览端口，请在手工演示前运行，或先结束手工前端。浏览器经 Vite 代理访问真实后端和 MySQL；迟到响应先读取真实东线数据再延后返回。每次运行会在演示库注册一个无岗位账号，验证改密、旧会话失效及个人资料编辑。
