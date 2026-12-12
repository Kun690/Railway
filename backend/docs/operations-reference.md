# 运行配置与数据字典

## Redis 键

| 键模式 | 类型 | 用途/过期策略 |
|---|---|---|
| `cache:benefit:activity:{id}` | String/JSON | 活动详情，基础 TTL + 随机抖动 |
| `lock:cache:benefit:activity:{id}` | Redisson Lock | 缓存重建互斥，短 lease |
| `benefit:stock:{id}` | String/Integer | 领取预扣库存，活动结束后保留一段时间 |
| `benefit:meta:{id}` | String/JSON | Lua 使用的活动状态和时间窗 |
| `benefit:claimed:{id}` | Set | 已领取用户 ID，防止一人多份 |
| `benefit:claim:status:{eventId}` | Hash | PROCESSING/FAILED 等事件状态 |
| `benefit:claim:event:{id}` | Hash | activity + user 到 eventId 的映射 |
| `ratelimit:benefit:{id}` | Redisson RateLimiter | 活动领取入口限流 |
| `community:post:hot:daily:{yyyyMMdd}` | ZSet | 社区日榜，默认保留 8 天 |
| `community:post:hot:weekly:{yyyyWww}` | ZSet | 社区周榜，默认保留 35 天 |
| `community:following:{social}:<userId>:<关系指纹>` | Set | 共同关注 SINTER，空集哨兵 0，默认 300 秒 + 0~20% 抖动 |
| `community:timeline:{author-<userId>}:v<revision>` | ZSet | 最近作者索引默认 500 条，score=0、固定宽度时间/ID member，120 秒 + 0~20% 抖动 |
| 作者索引键后加 `:meta` | String | 完整/底部边界及数量，与索引相同 TTL，原子读写并核对 ZCARD |
| `community:view:rate:{<userId>}` | String/Integer | V1.3 登录用户浏览上报 Lua 限流，默认首次请求起 60 秒 TTL，拒绝不续期；丢失不破坏 MySQL 日去重 |

## Kafka

| 配置 | 默认值 | 说明 |
|---|---|---|
| topic | `ai-entitlement-claim-v1` | 权益领取事件 |
| group | `ai-entitlement-issuer` | 权益发放消费组 |
| DLT | `ai-entitlement-claim-v1.DLT` | 重试耗尽消息 |
| partitions | 3 | 可通过环境变量覆盖 |
| producer ack | `all` | 保证 broker 确认 |

当前本机 Broker 在 WSL2 Ubuntu 的 Linux ext4 中运行（Java 17），Windows 后端/IDEA 保持 Java 8。只用 [本地启动说明](./local-startup.md) 和 `docs/kafka/manage-wsl-kafka.sh` 启停，不再运行 Windows Broker `.bat`。数据、日志、D 盘虚拟磁盘、已验证备份及恢复范围见 [迁移记录](./kafka/wsl-migration.md)；原备份不是运行目录，日常不得重新 format。单副本下 `acks=all` 不意味着多副本容灾。

## 核心表和唯一性

| 表 | 核心约束/并发防线 |
|---|---|
| `ai_benefit_activity` | 发放以状态/库存条件扣减并检查影响行数，同时递增 version；只有活动配置更新 SQL 比较旧 version |
| `ai_benefit_claim` | `event_id` 唯一；`activity_id + user_id` 唯一 |
| `user_ai_entitlement` | `activity_id + user_id` 唯一；配额条件消费 |
| `community_post_heat_event` | 热度变化追加流水；按事件时间和 ID 有序重放日榜/周榜 |
| `community_follow` | `(follower_id,followed_id)` 复合主键防重复；当前关注人用户行锁串行化容量检查/增删 |
| `community_author_revision` | 作者用户 ID 主键；发布帖子及 revision 增加同一事务，缓存版本的事实来源 |
| `community_post_view` | `(post_id,viewer_id,view_day)` 复合主键；北京时间自然日去重，与次数增量/热度事件同事务 |
| 交易记录 | 数据库金额使用 `DECIMAL(18,2)`，Java 使用 `BigDecimal`，支持唯一业务号和账户条件更新 |

## 关键参数

| 参数前缀 | 用途 |
|---|---|
| `BENEFIT_CACHE_*` | 详情/空值 TTL、锁等待、重试、预热范围和周期 |
| `COMMUNITY_VIEW_*` | 连续停留毫秒、用户窗口额度/秒数；默认 5000/60/60；范围 500~10000、1~300、1~3600 |
| `BENEFIT_CLAIM_*` | 领取限流额度、时间窗、限流器 TTL、事件状态 TTL |
| `BENEFIT_KAFKA_*` | topic、group、分区、重试、发送确认超时 |
| `BENEFIT_ENTITLEMENT_CONSUME_RETRY_TIMES` | AI 配额并发更新重试次数 |
| `COMMUNITY_HOT_*` | 事件权重、榜单保留、默认/最大条数和重建上限 |
| `COMMUNITY_SOCIAL_*` | max-following 默认 200（1~200），timeline-capacity 默认 500（20~2000），两种基础 TTL 默认 120/300 秒（1~3600），另加抖动 |
| `SERVER_TOMCAT_*` | 接收队列、最大连接、工作线程 |

交易看板配置：`TRADE_BOARD_REFRESH_ENABLED` 默认 `true`，控制启动/定时刷新；
`TRADE_BOARD_REFRESH_DELAY_MS` 默认 `300000`，为定时任务初始延迟及执行后间隔。
关闭后台刷新不影响登录用户查询时重建；P5 隔离配置关闭后台刷新，压测复现时不要混入用户看板任务。

## 交易看板数据口径

- `trade_record` 为事实流水，`trade_board` 为每用户可重复替换的派生快照，汇总使用 `BigDecimal`，数据库金额仍为 `DECIMAL(18,2)`。
- `user_trade_type`：1 收入，2 支出。充值/提现按收款用户归属，转账付款方记支出、收款方记收入，不重复写事实流水。
- `date_type`：1 近 7 日，2 近 7 月，3 全部交易；`date_position` 分别为 `yyyyMMdd`、`yyyyMM`、0，统计时区 `Asia/Shanghai`。
- 每个期间各渠道分别保留收入与支出，无记录补零；当前 3 渠道产生 90 行快照。按日期查询时先合并渠道，返回 7 个点及 `periodLabel`，不能直接把 7 条渠道行当作 7 天。
- API `refreshedAt` 是实际汇总时间，不是浏览器当前时间或固定“凌晨对账时间”；全部交易接口还返回精确字符串总额 `totalIncome`、`totalExpense`。
- 更新同用户快照先锁用户行，再在一个事务中读取事实、删除该用户派生行和插入新行；失败恢复旧快照，不影响其他用户。
- 看板补齐不改表结构：下一次成功刷新会替换旧日期编码。V1.2 社交另有两张新增表，仍不能清空 `trade_record` 或重导 baseline。
- 仅覆盖内部模拟交易，不证明第三方账单一致；全量重建适合当前演示数据规模，大规模场景需单独容量设计。

## 故障处理要点

- Redis 不可用：活动详情可受控回源 MySQL；领取 Lua 不可绕过，应快速失败。
- Kafka 发送明确失败：执行 Redis 幂等补偿；结果不确定：保留 PROCESSING 并依赖消费幂等收敛。
- Kafka 消费失败：有界重试，耗尽进 DLT，通过 eventId 重放安全。
- 热帖榜丢失：从 `community_post_heat_event` 按顺序重放加减分及归零规则，原子重建 ZSet。
- 社交缓存丢失：关注事实保留在 MySQL，查询按指纹/作者版本自然重建；超出最近索引范围或 Redis 不可用时回源键集 SQL，不返回伪空页。
- 关注关系变化：旧信息流游标明确拒绝并要求刷新；用户 ID、TTL 和容量不合法返回错误/拒绝启动，不静默截断作者。

## 热榜流水上线过渡

先执行 `docs/sql/p4-hot-post-event-migration.sql`，再发布应用。旧库没有历史浏览时间和已删除互动，
因此不要在上线当天主动删除已有热榜 Key；新流水覆盖一个完整自然日后日榜可精确重建，覆盖一个完整周窗口后周榜可精确重建。

## V1.2 社交上线

先备份、由管理账号导入 `docs/sql/v1.2-community-follow-migration.sql`，再更新应用；DML-only 应用账号不提权。
历史帖子无需回灌，旧作者版本缺失按 0 首读建索引；不删除库存、权益、榜单或其他 Redis 键。
完整步骤、144 项历史回归范围和已通过用户实机复验见 [V1.2 交付记录](./v1.2-community-delivery.md)。

## V1.3 浏览上线

先备份再以管理员导入 `v1.3-community-view-migration.sql`，只新增日去重表，再部署新包。应用账号保持原 DML 权限。
旧 `/view` 接口不再匿名或无限累加，登录后 Boolean 表示本次新增计数；前端使用新 `/effective-view` 返回值。
游客与作者自览不计，默认正文起始最多 200px 区域至少 50% 可见并连续停留 5 秒；中断后重新计时，同一账号同一帖子北京时间每天最多一次。
`COMMUNITY_VIEW_DWELL_MILLIS=5000` 修改后须重启后端并刷新社区页，策略接口应返回 `data=5000`。此配置调整不需要重新导入迁移、清空缓存或回算历史次数。
Redis 限流故障暂停计数但不影响读取；排行榜更新失败不撤销已提交事实。历史累计值保留，不能反推 UV。
`community_post_view` 当前不自动清理；生产环境需制定留存策略，只清理已结束日期，不能删当日幂等记录。
最新自动化结果、隔离测试边界、原阈值实机通过记录及 5 秒调整复验状态见 [V1.3 交付记录](./v1.3-community-view-delivery.md)。
