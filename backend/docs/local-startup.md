# 本地启动说明

最近同步：2026-10-16。本文提供当前运行命令；历史安装/故障过程见 [Kafka 迁移记录](kafka/wsl-migration.md)，原理与排障练习见 [教材第 15 章](learning-course/02-engineering/15-Kafka的Linux运行与排障.md)。环境已经安装完成时只需日常启停，不要重复安装、恢复或 format。

## 1. 依赖

- Windows 后端/IDEA：JDK 8、Maven 3.9+、MySQL 8、Redis。Kafka 单独运行在 WSL2 Ubuntu 的 OpenJDK 17 上，不更改项目的 Java 8。Kafka 3.9.1 使用 KRaft 模式，不需要另启 ZooKeeper。
- Node.js 18+、npm（前端）。
- 后端默认端口 8080，前端 Vite 默认端口以实际输出为准。

## 2. 初始化 MySQL

全新空数据库先执行基础表结构，再依次执行增量迁移：

```text
docs/sql/p0-baseline-schema.sql
docs/sql/p0-foundation-migration.sql
docs/sql/p1-benefit-activity-migration.sql
docs/sql/p3-ai-entitlement-migration.sql
docs/sql/p4-hot-post-event-migration.sql
docs/sql/v1.2-community-follow-migration.sql
docs/sql/v1.3-community-view-migration.sql
```

已有旧版业务库不要执行 `p0-baseline-schema.sql`，应备份后直接执行增量迁移。P4 流水上线后不要立即删除已有热榜 Redis Key，详细过渡规则见
`operations-reference.md`；P5 数据只能在专用压测库执行。

已经完成 V1.2 的本机业务库，本次只需备份后导入 `v1.3-community-view-migration.sql`，新增浏览日去重记录一表；
未执行 V1.2 的旧环境还须先完成对应两表迁移。必须先迁移再启动新后端，应用不会自动执行 DDL。
详细密码提示式命令与实机验收见 [V1.3 交付记录](./v1.3-community-view-delivery.md)，无需重导 baseline、清空 Redis 或下载新软件。

2026-10-02 原浏览规则实机通过后，用户批准将连续停留改为 5 秒。本机 `.env` 已设 `COMMUNITY_VIEW_DWELL_MILLIS=5000`；只需更新应用并重启后端、刷新社区页，不要再次迁移或重置浏览记录。策略接口应返回 `data=5000`，未重启的进程仍可能返回旧的 1000。

## 3. 配置环境变量

复制项目根目录 `.env.example` 为 `.env` 并填写本地值；应用会自动把它作为 properties 文件加载。
也可以在部署平台的密钥管理或 IDE Run Configuration 中设置同名环境变量。至少配置：

```text
DB_URL, DB_USERNAME, DB_PASSWORD
REDIS_ADDRESS, REDIS_USERNAME, REDIS_PASSWORD
KAFKA_BOOTSTRAP_SERVERS
DEEPSEEK_API_KEY
```

不要将真实密钥写入 `application.yaml`、`.env.example` 或 Git。本地 HTTP 可保持 `COOKIE_SECURE=false`，HTTPS 部署必须设为 `true`。

短信验证码暂缓接入；当前注册无需验证码，未登录找回密码不可用。原因、恢复条件和上线限制见 `deferred-sms-verification.md`。

## 4. 启动中间件

**2026-10-16：本机 Kafka 已改用 WSL2＋Ubuntu，不再运行 `D:\kafka\bin\windows\kafka-server-start.bat`。** 原生 Windows 的索引文件重命名故障已隔离复现；Linux 已恢复原集群并完成实际日志清理、Windows 双向消息收发和后端消费组重连检查。经真实前端代理的新权益领取、Kafka 消费落库、额度到账、并发重复领取和消息重复投递幂等也已通过；本轮迁移完成，但不等于全站无缺陷或公网生产就绪。证据见 [迁移分步记录](kafka/wsl-migration.md)。不要删 `D:\kafka-data`、重新 format 或禁用保留策略。

1. 启动 MySQL 并确认目标库可连接。
2. 启动 Redis，确认 `REDIS_ADDRESS` 与认证信息匹配。
3. 启动 Kafka。先在 PowerShell 打开 Ubuntu，演示期间保留这个终端会话：

```powershell
wsl -d Ubuntu-24.04 -u unkrail --cd /home/unkrail
```

在出现的 Ubuntu 提示符中执行（不是 PowerShell）：

```bash
bash /mnt/c/Users/unkrail/IdeaProjects/bank-post-project-backend/docs/kafka/manage-wsl-kafka.sh start
```

启动请求返回不代表 Broker 已就绪。稍等几秒后检查：

```bash
bash /mnt/c/Users/unkrail/IdeaProjects/bank-post-project-backend/docs/kafka/manage-wsl-kafka.sh status
```

正常应出现 `ActiveState=active`、`LeaderId: 1` 和原 `ClusterId: yQoAhPPkTx-5Ifi9KEdftw`。脚本将 Kafka 作为当前 WSL 会话内的普通用户临时服务运行；不会设置开机自启或自动重启。WSL 关闭/电脑重启后需重新 `start`。单有 systemd 服务不能保证 WSL 一直存活，因此演示期间保留 Ubuntu 会话，不执行 `wsl --shutdown`。

停止 Kafka 使用以下命令，等待正常退出后再关闭 Ubuntu：

```bash
bash /mnt/c/Users/unkrail/IdeaProjects/bank-post-project-backend/docs/kafka/manage-wsl-kafka.sh stop
```

日志为 `/home/unkrail/kafka-runtime/logs/server.log`，数据为 `/home/unkrail/kafka-runtime/data`，二者都在 Linux ext4 内，实际存储于 D 盘的 Ubuntu 虚拟磁盘。脚本只给 Kafka JVM 设置 Java 17、512MiB～1GiB 堆和 `-Djava.net.preferIPv4Stack=true`；本机验证需要 IPv4 栈才能建立 WSL localhost 转发。后端仍连接 `localhost:9092`，不需要改 `.env`。不启动原生 Windows Broker，不执行恢复脚本或 storage format，不将数据改放 `/mnt/d`。

运行 P5 隔离环境时可参考 `docs/kafka/p5-*.properties` 和 `docs/jmeter/application-p5-noauth.yaml`；这些仅用于本地测试。

## 5. 启动后端

```powershell
mvn -pl palm-bank-life-web -am clean package -DskipTests
java -jar .\palm-bank-life-web\target\palm-bank-life-web.jar
```

或在 IDE 中运行 `PalmBankLifeApplication`。启动时会初始化 Kafka 消费者，并按配置延迟执行活动缓存预热。
2026-10-01 版本还会重建有效用户的交易看板快照，默认每 5 分钟再次刷新；查询看板也会同步重建当前用户。
看板补齐本身不改表结构；但 V1.2 社交扩展必须先执行第 2 节的新迁移，不需要重建业务数据库。`trade_board` 是派生数据，原交易流水不变。

容量参数可通过下列环境变量覆盖：

```text
SERVER_TOMCAT_ACCEPT_COUNT
SERVER_TOMCAT_MAX_CONNECTIONS
SERVER_TOMCAT_MAX_THREADS
SERVER_TOMCAT_MIN_SPARE_THREADS
BENEFIT_CLAIM_PERMITS_PER_INTERVAL
TRADE_BOARD_REFRESH_ENABLED
TRADE_BOARD_REFRESH_DELAY_MS
COMMUNITY_SOCIAL_MAX_FOLLOWING
COMMUNITY_SOCIAL_TIMELINE_CAPACITY
COMMUNITY_SOCIAL_TIMELINE_TTL_SECONDS
COMMUNITY_SOCIAL_FOLLOWING_SET_TTL_SECONDS
```

## 6. 启动前端

在前端工程目录执行：

```powershell
npm install
npm run dev
```

Vite 的 `/palm` 代理应指向后端地址。本地 CORS 默认允许 `localhost:5173` 和 `127.0.0.1:5173`；生产环境使用 `CORS_ALLOWED_ORIGINS` 显式配置实际域名，不允许通配来源与携带凭证同时使用。

## 7. 快速验证

1. 登录并查看用户信息。
2. 查询 `/palm/bank/benefit/activities/{id}`。
3. 领取后查询 claim 状态和用户 entitlement。
4. 访问社区日榜/周榜，验证名次和并列分数。
5. 运行 `mvn -pl palm-bank-life-web -am test`。真实 Redis/MySQL 集成测试的开启方式见 `p5-performance-test-guide.md`。

## 8. 本次补齐功能的入口

- AI 对话页 `/project`：等待连接成功后点击“生成昨日对账说明”，消费 1 次 AI 额度；今天才发生的交易不会进入昨日说明。
- 社区 `/community`：打开“查看评论”，选择“查看回复”或“回复评论”；可分页、回复已有回复、删除本人回复。
- V1.2 社区 `/community`：作者处关注/取关、查看共同关注；顶部我的关注/我的粉丝、全部帖子/关注动态切换及滚动加载。共同关注验收需三个正常账号，切勿直接造业务数据库记录。
- 交易 `/transfer`：“刷新汇总”取得全部内部流水收支，“收支汇总”显示金额和渠道；“AI 昨日对账说明”跳转到 AI 页面。
- 收支报表 `/report`：收入/支出各显示近 7 日与近 7 月，包含当前日/月，支持“刷新图表”并显示实际汇总时间。

这些“对账”能力是内部模拟交易的统计/解释，没有接入微信或支付宝真实支付和外部账单核验。
更换为本次重新打包的 `palm-bank-life-web.jar` 后重启后端，Vite 页面刷新即可加载前端改动。
详细复验方法见 `v1-delivery-acceptance.md`。
社交扩展的先迁移后启动、测试覆盖与剩余动作以 `v1.2-community-delivery.md` 为准；尚未迁移的业务库不能直接用新包发布帖子。
