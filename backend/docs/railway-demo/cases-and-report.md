# 第四批 · 案例交流与昨日施工日报

## 在工作台复现

1. 在独立的 railway_demo 库完成前三批迁移。接着执行原项目的 `p4-hot-post-event-migration.sql`、`v1.2-community-follow-migration.sql`、`v1.3-community-view-migration.sql`，然后执行 `railway-04-cases.sql` 和 `railway-04-demo.sql` 各一次。完整安装顺序及四个演示账号见[演示首页](README.md)。
2. 周平（13900000504）登录后进入「案例交流」，选择东线 B。填写标题和内容，选择该标段实训和一份可见资料，发布。关联培训的案例随该标段展示。只选择项目级资料时也可发布全项目案例。
3. 宋宁（13900000502）在东线 B 关注周平，从「关注动态」连续阅读案例五秒，收藏、评论；周平可在原评论下回复。宋宁可从「我的收藏」和「项目搜索」回查。切换东线 A 后只展示全项目及 A 标段内容。许川（13900000503）的西线账号只看到西线案例。
4. 在「项目搜索」按姓名／人员编号、案例标题／正文、规格／单据行／流水号查找。各页签独立分页。搜索到的案例可直接打开详情和附件。
5. 周平在东线「物资台账 → 物资看板」点击「查看昨日台账与 AI 日报」。页面先列出北京业务日期、授权标段、汇总时间、分规格结存、调拨、实训报名、实际出勤和待核数。点击「核对物资单据」「核对实训报名」「核对出勤登记」「核对待核出勤」可分页回查原始记录。普通成员可看本人培训记录及授权库位；标段培训管理员可核对本标段培训；从安监岗位标段进入时汇总本人获授安监岗位的标段。
6. 点击「生成昨日施工日报」或发送现场问题时，服务端验证当前会话、工作范围、浏览器连接与本项目可用额度。每次受理消耗一次。普通演示环境按实际业务日期取数，今天发生的调拨到下一个北京时间业务日才进入昨日栏。模型地址和密钥沿用原 DeepSeek 配置。

## 代码与业务规则

| 操作 | 原代码与本批改动 | 可观察的结果 |
| --- | --- | --- |
| 发布、互动、收藏、附件 | 原 CommunityController、CommunityPostService、MapStruct、CommentReplies、FeedList 和 usePostViews。RailwayRoutesConfig 从会话确认角色后建立请求范围；CommunityPostMapper 的同一可见性条件用于单条、搜索、收藏、批量与作者索引。回复追溯到父评论和案例。 | 同项目跨标段、跨项目、作者退出项目、撤回案例和附件均受约束。个人收藏的数量随可见范围变化。原 5 秒规则与按日去重继续生效。 |
| 关系、关注流、热榜 | 原 CommunityFollowService 的发起人行锁覆盖项目内上限检查与写入。项目进入关注和作者版本的复合主键。SocialKeys、FeedCursor、CommunityTimelineCache 和热榜 Lua 沿用原实现，项目榜按所选标段回表筛选。 | 达到上限后重复关注成功。游标绑定账号和工作范围。Redis 不可用时，热榜从 MySQL 返回可见案例，动态可沿原游标续页。 |
| 三类搜索 | SearchAllService 增加铁路分类分页，RailReportMapper 引用原名册和库位 SQL；案例使用 CommunityPostMapper 的 search 和 searchCount。 | 列表与总数使用相同权限过滤。流水号、案例雪花编号通过字符串传给浏览器。 |
| 昨日事实与回查 | RailDailyReportService 和 RailReportMapper 按北京日界、可见库位、培训岗位及本人档案查询第二、三批事实。每一笔流水先判定两端在授权范围内的方向，再按规格和单位汇总。 | 项目内双端可见的调拨只计一次，净量为零。报名、实操出勤、日常培训出勤分别统计。待核指出截至昨日已结束且当前仍缺出勤记录的已确认报名。 |
| 现场问答与日报 | 原 SseView、SseEmitterService、DailyReconciliationPromptBuilder、OkHttp 与项目次数包。连接绑定会话、项目标段、浏览器 UUID。上游回调向原连接发送，每个分片重查权限；日报提示词取日期、范围、汇总时刻、物资与培训汇总。 | 先展示数字，再按点击调用模型。撤权、换账号、取消或切换范围后，旧连接无法继续向新页面输出。单据、姓名、附件、手机号和自由备注仅供站内核对。 |

所有路径均以 `/palm/bank/rail/projects/{project}/sections/{section}` 开头。

| 接口 | 用途 |
| --- | --- |
| 原社区读写操作挂在 `/community` 下 | 发布、点赞、评论、有效浏览、收藏、关注和动态继续使用原子路径和参数 |
| `GET /community/post/{id}`、`DELETE /community/post/{id}`、`GET /community/post/{id}/attachment` | 案例详情、作者撤回、按案例重新鉴权取阅资料 |
| `GET /search/{people,cases,movements}?q=&page=1&size=10` | 分类结果与总数 |
| `GET /report/yesterday` | 授权范围的确定性汇总 |
| `GET /report/yesterday/{stock,claims,training,pending}?date=YYYY-MM-DD&page=1` | 每页 20 条原始凭据，业务日期变化时提示刷新 |
| `GET /ai/{uuid}/connect`，`POST /ai/{uuid}/send-question`、`daily-reconciliation`、`un-connect` | 建连、普通问答、昨日说明和取消 |

## 最终复验补充（2026-12-12）

启用 `RAIL_CASE_UI_DIR` 时，专项还会启动本次项目的 Kafka 消费者。预先在本机 19092 启动测试 Broker，将 `KAFKA_HOME` 指向含有 `libs` 的 Kafka 目录。浏览器验收使用前端铁路构建。

1. 经办人用 7 次测试额度提问。收到首段后，将浏览器时钟推进 180001 毫秒，页面提示超时并关闭旧连接。用旧连接 ID 提交被拒绝。新连接可提问，服务端断流后页面显示中断并自动重连。
2. 输出过程中从账号菜单退出，再从登录页进入原项目。页面只显示新会话回答。4 次有效调用后剩余 3 次，旧连接的两次请求均未扣额。再依次验证主动取消、退出及撤销岗位，余量归零。截图在前端 `target/acceptance/rail-ai-timeout.png` 和 `target/acceptance/rail-ai-relogin.png`。
3. 在两个项目发布案例，记录关注流第一页游标，建立 7 席实训后停止专用 Redis。按原游标翻页，两个不同案例各出现一次。普通案例回退列表按 ID 核对，B 标段 2 条、A 标段 1 条、另一项目 1 条，每条热度为 0。同一故障下核对班次显示、拒绝报名及冷启动后的席位，见[联合验收](core-acceptance.md)。

## 专项复验

前端先在仓库根目录运行 `npm.cmd run type-check` 和 `npm.cmd run build-only -- --mode railway --outDir target/rail-dist`。后端从其仓库根目录执行下列命令。设置 PLAYWRIGHT_MODULE、PLAYWRIGHT_CHROME_EXECUTABLE 的方式与前几批一致。本机使用 Java 8、MySQL 8、Redis、Kafka 和 Chrome。

```powershell
$env:RAIL_DB_PORT = '13316'
$env:RAIL_IT_PORT = '13316'
$env:RAIL_DB_PASSWORD = Get-Content target/rail-local-password -Raw
$env:RAIL_LEGACY_AES_KEY = 'rail-legacy-demo'
$env:RAIL_CASE_UI_DIR = 'C:/Users/unkrail/Desktop/bank/bank-post-project-front-end'
mvn.cmd -pl palm-bank-life-web -am package
node docs/railway-demo/test-cases-report.cjs
```

专项在独立铁路库中为本次运行插入测试项目、昨日调拨和培训事实。测试进程启动专用 Redis、铁路 API、回环模型服务和同源前端预览。结束后按此次项目 ID 清理样本。模型服务返回 DeepSeek 格式的流式分片，记录实际送出的提示词以核对字段。脚本覆盖真实服务端权限、MySQL 事实、Redis 停机、并发关注、Chrome 阅读与讨论、项目扣次及切范围时的输出归属。页面证据位于前端 `target/acceptance/rail-cases.png` 和 `target/acceptance/rail-yesterday.png`。

## 2026-12-10 实测结果

| 检查 | 结果 |
| --- | --- |
| 四模块构建 | Maven package 216 项，失败、错误、跳过均为 0。前端 vue-tsc、原模式生产构建和铁路生产构建通过。Vite 提示部分产物超过 500 kB。 |
| 案例与项目关系 | 长 ID、受限标段、关联培训、附件、点赞与取消、收藏与取消、评论、嵌套回复、撤回、项目成员撤销、三类搜索的行数与总数均通过。关注上限为 2 时两个并发请求只新增一个关系。重复关注成功，另一项目可独立关注。 |
| Redis | 删除测试项目日榜键后，原热度事件重建得到同样的排名和分数。专用 Redis 实际停机后，按原游标续取第二页，无重复；热榜回退到本项目可见案例。 |
| 北京时间昨日台账 | 隔离样例按前日设置期初、昨日设置业务事实。期初 120.00 平方米，调拨 1 笔、12.50 平方米，净变化 0.00，结存 120.00。实训报名 1 人、实际到场 1 人。核对单据和登记返回相应记录。移除测试出勤时待核增加到 1，恢复登记后解除。 |
| 浏览器与 SSE | Chrome 验证连续阅读、失败后保留回复对象和正文、重试、从物资看板进日报、原始凭据回查、切项目丢弃迟到文本。回环上游验证项目额度 2→1、普通问答、主动取消、退出登录和输出途中撤岗。发给模型的日报载荷仅包含日期、统计时刻、范围、规格单位和汇总。 |
| 原账户模式 | test:social、test:views、test:boundaries 和 test:acceptance 均通过，覆盖关注、有效阅读、登录边界、旧工作台、问答及回复。 |
| 前三批回归 | test:railway、test:rail-stock、test:rail-training 全部通过。已提交演示单按原 Token 重试，数据库中仅有一笔调拨，A 为 87.50、B 为 32.50 平方米。短 AES、长 AES、历史 BCrypt 的真实登录与改密通过。 |

本专项使用单个铁路应用实例与本机流式模型。三账号真实操作、官方 DeepSeek 的生成结果及双实例 SSE 会话亲和实测见[前四批联合验收](core-acceptance.md)。
