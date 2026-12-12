# AI 云账户系统升级版技术方案设计

> 文档版本：V1.3
>
> 方案状态：V1.2、V1.3 受控演示实机验收通过；V1.3 最终 5 秒版本已完成自动化、部署策略核验及用户成组边界复验；短信暂缓，不代表公开上线就绪
>
> 更新日期：2026-10-16（边界修复、Kafka Linux 迁移及定向验收收口；业务版本仍为 V1.3）
>
> 关联需求：[AI 云账户系统升级版需求规格说明书](./ai-cloud-account-requirements.md)

## 1. 方案概述

本方案在现有四模块 Maven 单体工程上迭代，不进行微服务拆分。系统以 MySQL 作为事实数据源，Redis 承担热点缓存、原子资格校验、限流、分布式协调和排行榜，Kafka 承担权益领取后的异步削峰，DeepSeek 与 SSE 保留为差异化能力。

设计重点是完成一条可验证的高并发闭环，而不是模拟超出项目规模的生产基础设施。
2026-10-16 两处修复、测试与新包实机证据见 [修复记录](./boundary-fixes-2026-10-16.md)。随后已将 Kafka 迁入 WSL2 Ubuntu 的 ext4 工作副本，保留原集群与离线备份，完成真实清理、互通、权益发放/重复投递及用户 4 项页面验收，见 [迁移记录](./kafka/wsl-migration.md)。本轮限定范围已收口，未扩展为全站无缺陷或公网生产验收。

本次收口记录见 [V1.1 交付与验收记录](./v1-delivery-acceptance.md)。短信验证码与发送限流仍为原规划目标，
按用户决定暂缓，不能把本版本称为全部原始条款完成或可直接公开上线。

同日获用户批准的 V1.2 关注关系与滚动信息流设计见第 19 节，交付和迁移见
[V1.2 社区扩展交付记录](./v1.2-community-delivery.md)。不增加新中间件，不改变原权益、交易、AI、热帖正确性边界。

同日用户批准补齐浏览量自动上报、去重和轻量防刷，V1.3 设计见第 20 节，交付见
[V1.3 有效浏览交付记录](./v1.3-community-view-delivery.md)。业务库迁移、前后端基础启动及原 1 秒口径六项真实账号测试已于 2026-10-02 验收；用户随后批准的 5 秒版本已打包/启动，直接与代理策略均为 5000，用户确认新的两项时长边界复验通过，本阶段受控演示验收收口。

## 2. 设计原则

1. **先修正确性，再做高并发**：现有认证、交易和社区缺陷未修复前，不新增高并发入口。
2. **数据库兜底**：Redis 和分布式锁用于性能优化，MySQL 事务、条件更新和唯一约束承担最终正确性。
3. **最小可靠消息链路**：只建设一个主 Topic、一个消费组、一次有限重试链和一个 DLT。
4. **缓存策略单一明确**：击穿统一采用互斥重建，不同时引入逻辑过期和两级缓存。
5. **可验证优先**：每个关键设计必须能通过测试、日志或压测数据证明。
6. **范围克制**：不引入布隆过滤器、Outbox、Kafka 事务、分库分表和微服务。

## 3. 现状与目标架构

### 3.1 现有模块

| 模块 | 当前职责 | 升级后职责 |
|---|---|---|
| `palm-bank-life-common` | 统一响应、异常、工具类、切面 | 增加事件常量、通用枚举和公共结果定义 |
| `palm-bank-life-dao` | MyBatis Mapper、PO、MySQL/Redisson 依赖 | 增加活动、领取记录、AI 权益 Mapper 与 PO |
| `palm-bank-life-service` | 用户、交易、社区、搜索、雪花 ID | 增加缓存、活动领取、权益、排行榜和 Kafka 业务服务 |
| `palm-bank-life-web` | Controller、鉴权、SSE、配置 | 增加活动接口、Kafka 配置、限流配置和请求响应模型 |

### 3.2 目标架构

```mermaid
flowchart LR
    Client[Web / App] --> Web[Spring Boot Web]
    Web --> Auth[登录鉴权]
    Web --> Rate[Redis 轻量限流]
    Web --> Benefit[权益活动服务]
    Web --> Community[社区服务]
    Web --> AI[AI / SSE 服务]

    Benefit --> Cache[Redis 活动缓存]
    Benefit --> Lua[Redis Lua 库存与资格]
    Benefit --> Kafka[(Kafka)]
    Kafka --> Consumer[权益发放消费者]
    Consumer --> MySQL[(MySQL)]

    Community --> Rank[Redis ZSet 热帖榜]
    Community --> Social[Redis Set 共同关注 / ZSet 作者索引]
    Community --> MySQL
    AI --> Entitlement[AI 权益服务]
    Entitlement --> MySQL
    AI --> DeepSeek[DeepSeek API]
```

## 4. 领域模块设计

建议新增以下包，命名可根据现有工程规范微调：

```text
palm-bank-life-dao
└─ com.life.bank.palm.dao.benefit
   ├─ mapper
   └─ pojo

palm-bank-life-service
└─ com.life.bank.palm.service
   ├─ benefit
   ├─ cache
   ├─ community.rank
   ├─ kafka
   └─ ratelimit

palm-bank-life-web
└─ com.life.bank.palm.web
   ├─ controller.benefit
   ├─ controller.benefit.vo
   └─ config.kafka
```

主要职责：

| 服务 | 职责 |
|---|---|
| `BenefitActivityService` | 活动查询、缓存读取、预热、缓存删除 |
| `BenefitClaimService` | 限流、Lua 执行、事件构建和 Kafka 发送 |
| `EntitlementService` | 权益创建、配额查询和条件扣减 |
| `BenefitClaimConsumer` | 消费领取事件、事务落库、幂等处理 |
| `CommunityHotRankService` | 热度增减、日榜/周榜查询、榜单重建 |
| `RateLimitService` | 热点接口限流，不扩展为通用平台 |

## 5. 核心业务流程

### 5.1 权益领取主流程

```mermaid
sequenceDiagram
    participant U as 用户
    participant W as Web
    participant R as Redis
    participant K as Kafka
    participant C as Consumer
    participant D as MySQL

    U->>W: POST /benefit/activities/{id}/claim
    W->>W: 登录与参数校验
    W->>R: 领取接口限流
    alt 被限流
        R-->>W: reject
        W-->>U: 请求过于频繁
    else 放行
        W->>W: 生成 eventId
        W->>R: 执行领取 Lua
        alt 未开始/结束/无库存/重复领取
            R-->>W: 业务状态码
            W-->>U: 对应业务结果
        else 预扣成功
            R-->>W: success
            W->>K: eventId + activityId + userId
            K-->>W: ack
            W-->>U: PROCESSING + eventId
            K->>C: 投递领取事件
            C->>D: 事务创建领取记录和权益
            D-->>C: commit
            C-->>K: 提交位点
        end
    end
```

### 5.2 Lua 原子操作

Lua 脚本输入：

- `KEYS[1]`：活动库存 Key。
- `KEYS[2]`：已领取用户 Set Key。
- `KEYS[3]`：活动元信息 Key 或活动状态 Key。
- `KEYS[4]`：领取事件状态 Key。
- `ARGV[1]`：用户 ID。
- `ARGV[2]`：当前时间戳。
- `ARGV[3]`：事件 ID。

Lua 脚本输出：

| 返回码 | 含义 |
|---:|---|
| 0 | 预扣成功 |
| 1 | 活动不存在或未预热 |
| 2 | 活动未开始 |
| 3 | 活动已结束 |
| 4 | 库存不足 |
| 5 | 用户已领取 |

原子步骤：

1. 读取活动开始和结束时间。
2. 判断当前时间是否有效。
3. 判断用户是否已存在于领取 Set。
4. 判断库存是否大于零。
5. 扣减库存。
6. 将用户 ID 写入领取 Set。
7. 写入事件 `PROCESSING` 状态及活动、用户归属信息。

Lua 只负责 Redis 内部原子性，不承担 Kafka 和 MySQL 的跨组件事务。

### 5.3 Kafka 发送失败边界

V1 不引入 Outbox，因此 Redis 预扣与 Kafka 发送之间不是原子事务，采用以下克制策略：

1. Kafka 生产者启用幂等和 `acks=all`，优先降低发送不确定性。
2. 发送明确失败时执行补偿 Lua：恢复库存并移除用户领取标记。
3. 补偿 Lua 必须校验活动 ID、用户 ID 和预扣状态，避免重复补偿。
4. 发送结果不确定时记录事件 ID 和完整上下文，依靠消费幂等避免重复权益，并通过测试环境人工核对。
5. 若未来要求严格解决跨组件原子性，再升级 Outbox；V1 不实现。

该边界必须在 README 和面试说明中如实描述，不得宣称已经实现强一致分布式事务。

## 6. 数据库设计

### 6.1 `ai_benefit_activity` 活动表

| 字段 | 建议类型 | 约束 | 说明 |
|---|---|---|---|
| `id` | BIGINT | PK | 雪花 ID |
| `activity_name` | VARCHAR(128) | NOT NULL | 活动名称 |
| `status` | TINYINT | NOT NULL | 0 草稿、1 启用、2 停用 |
| `total_stock` | INT | NOT NULL | 总库存 |
| `available_stock` | INT | NOT NULL | 数据库可用库存，用于最终核对 |
| `quota_amount` | INT | NOT NULL | 单份 AI 配额 |
| `begin_time` | DATETIME | NOT NULL | 开始时间 |
| `end_time` | DATETIME | NOT NULL | 结束时间 |
| `version` | INT | NOT NULL DEFAULT 0 | 乐观锁版本 |
| `create_time` | DATETIME | NOT NULL | 创建时间 |
| `update_time` | DATETIME | NOT NULL | 更新时间 |

索引建议：

- 主键：`PRIMARY KEY (id)`。
- 查询索引：`INDEX idx_status_time (status, begin_time, end_time)`。
- 检查约束或应用校验：库存、配额不小于零，结束时间晚于开始时间。

### 6.2 `ai_benefit_claim` 领取记录表

| 字段 | 建议类型 | 约束 | 说明 |
|---|---|---|---|
| `id` | BIGINT | PK | 领取记录 ID |
| `event_id` | VARCHAR(64) | UNIQUE, NOT NULL | Kafka 事件幂等键 |
| `activity_id` | BIGINT | NOT NULL | 活动 ID |
| `user_id` | BIGINT | NOT NULL | 用户 ID |
| `claim_status` | TINYINT | NOT NULL | 0 处理中、1 成功、2 失败 |
| `quota_amount` | INT | NOT NULL | 发放配额 |
| `fail_reason` | VARCHAR(255) | NULL | 失败原因摘要 |
| `create_time` | DATETIME | NOT NULL | 创建时间 |
| `update_time` | DATETIME | NOT NULL | 更新时间 |

关键索引：

- `UNIQUE KEY uk_event_id (event_id)`。
- `UNIQUE KEY uk_activity_user (activity_id, user_id)`。
- `INDEX idx_user_time (user_id, create_time)`。

### 6.3 `user_ai_entitlement` 用户 AI 权益表

| 字段 | 建议类型 | 约束 | 说明 |
|---|---|---|---|
| `id` | BIGINT | PK | 权益 ID |
| `user_id` | BIGINT | NOT NULL | 用户 ID |
| `activity_id` | BIGINT | NOT NULL | 来源活动 |
| `total_quota` | INT | NOT NULL | 总配额 |
| `used_quota` | INT | NOT NULL DEFAULT 0 | 已使用配额 |
| `status` | TINYINT | NOT NULL | 1 有效、2 用尽、3 失效 |
| `version` | INT | NOT NULL DEFAULT 0 | 并发更新版本 |
| `expire_time` | DATETIME | NULL | 权益过期时间 |
| `create_time` | DATETIME | NOT NULL | 创建时间 |
| `update_time` | DATETIME | NOT NULL | 更新时间 |

关键索引：

- `UNIQUE KEY uk_activity_user (activity_id, user_id)`。
- `INDEX idx_user_status_expire (user_id, status, expire_time)`。

配额扣减示例语义：

```sql
UPDATE user_ai_entitlement
SET used_quota = used_quota + 1,
    version = version + 1,
    update_time = NOW()
WHERE id = ?
  AND status = 1
  AND used_quota < total_quota
  AND (expire_time IS NULL OR expire_time > NOW());
```

受影响行数为 1 才表示扣减成功。

### 6.4 现有账户数据整改

- 余额列应使用 `DECIMAL(18,2)` 或以最小货币单位存储的整数，不使用字符串或浮点数参与金额计算。
- 交易流水增加业务请求号唯一索引。
- 提现和转账扣款使用 `balance >= amount` 条件更新。
- 涉及两账户的锁按账户 ID 排序获取，避免相反顺序造成死锁；数据库事务仍为最终边界。

## 7. Redis 设计

### 7.1 Key 规范

| Key 模板 | 类型 | TTL | 用途 |
|---|---|---|---|
| `cache:benefit:activity:{id}` | String/JSON | 30 分钟 + 随机 0~10 分钟 | 活动详情及空值缓存 |
| `lock:cache:benefit:activity:{id}` | Redisson Lock | 最长 10 秒 | 活动缓存互斥重建 |
| `benefit:stock:{activityId}` | String/Integer | 活动结束后 1 天 | 活动可领取库存 |
| `benefit:claimed:{activityId}` | Set | 活动结束后 1 天 | 已领取用户集合 |
| `benefit:meta:{activityId}` | Hash 或 String | 活动结束后 1 天 | 开始时间、结束时间、状态 |
| `benefit:claim:status:{eventId}` | Hash | 2 天 | 领取状态、活动 ID、用户 ID 和失败原因摘要 |
| `ratelimit:benefit:{activityId}` | Redisson 内部结构 | 活动生命周期 | 活动入口限流 |
| `community:post:hot:daily:{yyyyMMdd}` | ZSet | 8 天 | 社区日榜 |
| `community:post:hot:weekly:{yyyyWww}` | ZSet | 35 天 | 社区周榜 |
| `auth:sms:{phone}` | String | 5 分钟 | 短信验证码 |
| `auth:sms:cooldown:{phone}` | String | 60 秒 | 验证码发送冷却 |

TTL 必须通过配置管理，不散落为魔法数字。

`auth:sms:*` 和 `auth:sms:cooldown:*` 仅为短信恢复时的保留设计，当前版本没有启用这些验证码能力。

### 7.2 缓存读取流程

```mermaid
flowchart TD
    A[读取活动缓存] --> B{命中?}
    B -- 实体 --> C[返回活动]
    B -- 空值 --> D[返回不存在]
    B -- 未命中 --> E{获取重建锁?}
    E -- 否 --> F[短暂退避后重读缓存]
    E -- 是 --> G[双重检查缓存]
    G --> H{仍未命中?}
    H -- 否 --> I[释放锁并返回]
    H -- 是 --> J[查询 MySQL]
    J --> K{数据存在?}
    K -- 是 --> L[写实体缓存 + 随机 TTL]
    K -- 否 --> M[写空值缓存 + 短 TTL]
    L --> N[释放锁]
    M --> N
```

实现要求：

- 获得锁后必须进行第二次缓存检查。
- 锁释放放在 `finally` 中，并确认当前线程确实持有锁。
- 回源失败不写空值，避免把系统异常伪装成数据不存在。
- 空值 TTL 建议 2~5 分钟，实体 TTL 建议 30 分钟并增加抖动。

### 7.3 Cache Aside 更新

活动信息更新流程：

1. 开启数据库事务。
2. 更新活动记录。
3. 事务提交。
4. 删除活动缓存。
5. 删除失败记录结构化日志，后续重试或人工补偿。

不采用“先删缓存再更新数据库”，也不在 V1 引入延迟双删、CDC 或订阅 Binlog。

### 7.4 轻量限流

使用 Redisson `RRateLimiter` 或等价 Redis Lua 令牌桶实现活动级入口限流：

- 每个活动一个限流器。
- 阈值通过配置设置，并结合压测结果调整。
- 推荐先限制每秒总请求量，不建设 IP、用户等级、VIP 等多维规则。
- 用户重复提交由 Lua 用户集合和数据库唯一约束处理，不把限流当作幂等。

### 7.5 ZSet 热帖榜

热度权重初始建议：

| 行为 | 分数变化 |
|---|---:|
| 有效浏览 | +0.1 |
| 点赞 / 取消点赞 | +3 / -3 |
| 收藏 / 取消收藏 | +5 / -5 |
| 评论 / 删除评论 | +4 / -4 |

实现方式：

1. 浏览、点赞、收藏、评论及其取消操作在业务事务内追加
   `community_post_heat_event` 事实流水，流水失败则回滚本次社区写操作。
2. 事务提交后按流水中的 `occurred_at` 使用 `ZINCRBY` 更新事件所属日榜和周榜；
   Redis 更新失败只记录日志，不回滚已经成功的 MySQL 事实事务。
3. Lua 对每次加减分原子执行，并在结果小于等于零时移除成员，保证对外总分不小于零。
4. 查询使用 `ZREVRANGE WITHSCORES` 获取 Top N，批量查询帖子详情后按 Redis ID 顺序组装结果。
5. 榜单丢失时，按 `post_id、occurred_at、id` 顺序读取 MySQL 热度流水，逐条重放同一套权重和归零规则，再原子替换 ZSet；本期提供可执行的重建方法，不建设复杂调度平台。
6. 流水上线前没有历史浏览时间和已删除互动，无法精确反推。部署迁移后应保留已有 Redis 榜单完成过渡：日榜经过一个完整自然日、周榜经过一个完整周窗口后，可完全由新流水精确重建。

热度分是产品排序规则，不作为点赞、收藏数量的事实来源。

## 8. Kafka 设计

### 8.1 Topic 与消费组

| 配置项 | 设计值 |
|---|---|
| 主 Topic | `ai-entitlement-claim-v1` |
| 分区数 | 开发环境默认 3，可配置 |
| 消息 Key | `userId` |
| 消费组 | `ai-entitlement-issuer` |
| DLT | `ai-entitlement-claim-v1.DLT` |
| 消费语义 | At-Least-Once + 业务幂等 |

“3 个分区”用于演示分区、消费组和并发消费，不作为生产容量结论。分区数必须结合吞吐量、消费者并发数和 Broker 数量调整。

### 8.2 事件模型

```json
{
  "schemaVersion": 1,
  "eventId": "1949138842699776000",
  "activityId": 10001,
  "userId": 20001,
  "quotaAmount": 20,
  "occurredAt": "2026-09-23T10:30:00+08:00",
  "requestId": "c4d5a4b6f3f24f5b"
}
```

规则：

- `eventId` 全局唯一，并作为数据库消费幂等键。
- `schemaVersion` 必填，便于后续兼容演进。
- 消息中只放消费者完成业务所需的最小字段。
- 不在消息中放密码、手机号、银行卡号等敏感信息。

### 8.3 生产者配置原则

- `acks=all`。
- `enable.idempotence=true`。
- 配置合理的请求超时、投递超时和重试。
- 发送回调记录成功或失败，但不打印完整敏感载荷。
- 对同一领取事件重发时复用同一个 `eventId`。

### 8.4 消费者事务与幂等

消费者数据库事务步骤：

1. 校验事件字段，按 `event_id` 查询；已有 SUCCESS/PROCESSING 记录时返回，不重复写库存或权益；已有 FAILED 记录时允许同事件重放进入处理路径。
2. 若无同事件记录，查询 `(activity_id, user_id)`；已有记录或领取记录 `insertIgnore` 未插入时返回。这里描述当前幂等分支，不表示任意异常都可以吞掉。
3. `decrementAvailableStock` 以 `status=1 AND available_stock>0` 条件扣减，影响行数必须为 1；同时递增 version，但本条 SQL 不比较旧 version，不称为版本号 CAS。活动配置更新的另一条 SQL 才比较旧 version。
4. 创建 `user_ai_entitlement`，插入失败抛业务异常并回滚，不把权益唯一冲突一概当成功。
5. 将领取状态更新为 `SUCCESS`，更新失败同样回滚；以上写入在同一数据库事务中。
6. 事务提交后由消费者更新 Redis 成功状态，监听成功返回后容器提交 Offset；数据库与 Offset 不属于一个跨组件原子事务。失败耗尽的 DLT 路径另记录 FAILED。

消费容器使用 `AckMode.RECORD` 或等价的“监听成功后按记录提交”模式，不在业务代码中散落 `commitSync` 等手动 Offset 操作。

### 8.5 重试与 DLT

使用 Spring Kafka 的 `DefaultErrorHandler` 与 `DeadLetterPublishingRecoverer`：

- 初次失败后阻塞重试 2 次。
- 建议固定退避 1 秒，后续可配置。
- 不可重试异常，例如消息格式错误，可直接进入 DLT。
- DLT Headers 保留原 Topic、分区、Offset 和异常类型。
- DLT 回放必须复用原 `eventId`，由消费幂等保证安全。

本期不创建多级 Retry Topic，不实现无限重试。

### 8.6 本机运行拓扑与 Linux 迁移（2026-10-16）

Windows 保留前端、Java 8 后端、MySQL、Redis；仅 Kafka 3.9.1 Broker 在 WSL2 Ubuntu 24.04 中由普通用户 `unkrail` 使用 OpenJDK 17 运行。应用通过本机 `localhost:9092` 连接，不改变 Java 编译目标或 Kafka 客户端依赖。Broker 单节点、业务主题三分区单副本，不具备高可用。

- 程序：`/home/unkrail/apps/kafka_2.13-3.9.1`；数据：`/home/unkrail/kafka-runtime/data`；配置：同工作根下 `config/server.properties`；日志：`logs/server.log`。
- 上述数据在发行版 ext4 中，虚拟磁盘为 `D:\WSL\Ubuntu-24.04\ext4.vhdx`。D 盘存放 VHDX 与直接把 Kafka 数据放 `/mnt/d` 是不同的文件系统方案。
- 原 `cluster.id`、node.id 和数据副本恢复后再启动，未 format；原目录与已校验离线备份保留不动。继续原 7 天保留期及 5 分钟检查周期，不靠禁用清理掩盖故障。
- `listeners` 限定 IPv4 回环；本机 Java 默认 IPv6 映射监听未触发 Windows localhost 转发，故只对 Kafka JVM 使用 `-Djava.net.preferIPv4Stack=true`。这是本机验证后的适配，不是所有 WSL 部署的强制规则；未修改全局 IPv6、防火墙或网络模式。
- [启停脚本](./kafka/manage-wsl-kafka.sh) 管理普通用户临时 systemd 服务，`Restart=no`、`SuccessExitStatus=143`，不配置开机自启。演示期间保留 Ubuntu 会话；按 [启动说明](./local-startup.md) 区分 PowerShell 与 Ubuntu 命令。

启动、TCP 可达、Kafka 协议正常和业务完成是不同验收层。迁移核验了实际过期索引回收、干净重启、Windows/Linux 双向收发、消费组新成员重连，以及真实领取的数据库/Redis 状态；不能只凭 STARTED 或批处理退出码下结论。

### 8.7 本轮证据与未覆盖边界

同一测试用户 8 并发请求仅 1 个受理，其余 7 个返回重复领取；领取状态 PROCESSING → SUCCESS，权益 3 次，MySQL/Redis 库存 2 → 1。同一原始 Kafka 事件再投递一次，数据库仍只有一份权益、库存不再减少，提交位点前进且 lag=0，DLT 未增长。不是 8 个不同用户争抢压测，也不是本轮 DLT 故障恢复测试。

测试账号/活动停用、额度过期、登录令牌移除；保留 SUCCESS 幂等记录防止留存消息失去去重依据。自动报告与用户确认的 4 项手工页面验收分别记录，不混成浏览器自动化成果。证据位置与范围见 [迁移记录第 5 步](./kafka/wsl-migration.md)。运行原理与排障练习见 [教材第 15 章](learning-course/02-engineering/15-Kafka的Linux运行与排障.md)。保留 Redis → Kafka 崩溃窗口、单副本、单实例 SSE 和公开上线安全门槛。

## 9. API 设计

### 9.1 查询活动详情

```http
GET /palm/bank/benefit/activities/{activityId}
```

当前 `data` 字段示例（外层使用统一响应）：

```json
{
  "id": 10001,
  "activityName": "AI 对话体验权益",
  "activityStatus": "IN_PROGRESS",
  "totalStock": 100,
  "displayStock": 100,
  "quotaAmount": 20,
  "beginTime": "2026-09-23T02:00:00.000+00:00",
  "endTime": "2026-09-23T12:00:00.000+00:00"
}
```

### 9.2 领取权益

```http
POST /palm/bank/benefit/activities/{activityId}/claim
Cookie: token=...
```

成功受理：

```json
{
  "eventId": "1949138842699776000",
  "status": "PROCESSING"
}
```

业务失败必须区分：活动未开始、活动已结束、库存不足、重复领取、请求过于频繁。

### 9.3 查询领取状态

```http
GET /palm/bank/benefit/claims/{eventId}
```

仅允许事件所属用户查询。Kafka 尚未完成消费时返回 `PROCESSING`，不得错误返回领取失败。

查询时优先读取 `benefit:claim:status:{eventId}`，校验其中的用户 ID 与当前登录用户一致；Redis 状态不存在时回查 MySQL 领取记录。两处均无数据时返回“事件不存在或状态已过期”，不伪造成功结果。

页面恢复使用 `GET /palm/bank/benefit/claims/activity/{activityId}`，身份仅取登录上下文。
无可查询记录时返回 `success=true, code=0, data=null`；这不是发放成功证明，也不取代领取接口的资格校验。
前端先确认状态再启用领取；查询失败展示重试按钮，恢复 `PROCESSING` 时最多轮询 8 次，每次间隔 1 秒，之后可手动刷新。
使用页面代次隔离活动/账号切换和卸载后的迟到结果；成功后刷新额度和展示库存，不再次提交领取。

### 9.4 查询我的权益

```http
GET /palm/bank/benefit/entitlements/me
```

返回总配额、已使用、剩余、来源活动和有效期。

### 9.5 查询热帖榜

```http
GET /palm/bank/community/post/hot-list?range=daily&limit=10
```

参数规则：

- `range` 仅允许 `daily`、`weekly`。
- `limit` 默认 10，最大 50。
- 返回帖子信息、热度分和当前排名。

## 10. AI 配额与 SSE 设计

AI 请求处理顺序：

1. 完成登录与 SSE 连接检查；逐条校验并复制消息，检查本地 API Key 非空。
2. 查询并条件扣减一份有效 AI 配额；扣减成功即视为本次 AI 调用开始。
3. 生成请求 ID，调用 DeepSeek。
4. 将模型响应通过 SSE 推送。
5. 在完成、超时、错误回调中清理连接和资源。

V1 配额策略：

- 本地登录、参数或 SSE 状态校验失败时，不执行配额扣减。
- 配额条件扣减成功后，无论外部模型最终回答是否完整，均消耗一次配额。
- 如果要对外部连接失败进行精确退款，需要额外使用请求状态机和幂等补偿，不属于 V1。

`validateAndCopyMessages` 在 `consumeOne` 前拒绝 null/空列表、null 元素、空白内容、未知角色和超限。最多 32 条，每条 8000、总计 32000 个 Unicode 码点，使用 `String.codePointCount`；复制消息并保留合法文本，不 trim 原文。允许 user/assistant/system 以兼容现有契约及内部对账；这不是提示词注入防护或请求体字节级限流。额度不足不调用上游，外部失败不退款策略不变。

SSE 当前采用单机内存连接表，V1 不声称支持跨实例连接路由。未来水平扩容时可增加 Redis Pub/Sub 或专用推送网关，但不在本期实现。

前端当前 AI 调用统一在 `src/api/ai.ts`：EventSource 使用 GET 流式连接，普通问答和昨日对账分别使用 POST。已移除将 SSE 当成 JSON POST 的旧生成 `AiService`；断开时页面关闭 EventSource，后端既有断开接口与连接清理保留。

### 10.1 AI 对账前端闭环

`/project` 提供“生成昨日对账说明”，交易页 `/transfer` 提供跳转入口。
建立 `GET /palm/bank/ai/conversation/connect` 后，调用 `POST /palm/bank/ai/conversation/daily-reconciliation`，
复用问答的 SSE 输出与配额条件扣减。昨日区间与提示词时间均固定为 `Asia/Shanghai`，覆盖最后一毫秒。
后端计算本人的金额、笔数、净额和渠道明细，模型只解释；提示词不包含卡号、手机号、用户 ID 或交易备注。
前端先建立回答容器再提交 POST，避免流式首包先于 HTTP 响应时丢失，处理配额拒绝、断线、超时及页面卸载。

### 10.2 评论回复前端闭环

社区评论区使用分页回复列表，支持回复评论、回复已有回复、删除本人回复。
接口为 `GET /community/post/reply-list/{commentId}`、`POST /community/comment-reply`、`POST /community/delete-reply/{replyId}`，
统一加 `/palm/bank` 前缀。服务端验证目标回复与评论归属、删除所有权，前端权限提示不代替服务端鉴权。

## 11. 基础安全与交易整改方案

### 11.1 密码和验证码

交付例外：以下短信设计保留为待恢复目标；当前没有真实短信发送和验证码校验，未登录找回密码已关闭。
详见 `deferred-sms-verification.md`。

- 新密码使用 BCrypt 编码。
- 注册/改密统一校验至少 8 位及 UTF-8 字节长度不超过 72；前端用 TextEncoder，后端用 StandardCharsets.UTF_8，登录不直接套用新密码限制。
- 旧 AES 密码成功登录后，仅在 UTF-8 长度不超过 72 字节时渐进迁移；超长旧 AES 保留兼容，待主动改密，不创建截断哈希。
- 历史格式由 `LegacyAesPasswordDecoder` 只读解码，不提供业务 AES 加密入口；测试构造密文仅在测试目录中。新密码仍只写 BCrypt。
- 已存超长 BCrypt 哈希无法恢复被截断的尾部；保留旧登录兼容避免锁号，但其风险直到用户主动改密才解除，不宣称历史哈希已自动修复。
- 前端 user store 的 sessionRevision 在登录/注册开始、成功设置身份、改密成功轮换会话和退出清理时递增；账号查询、资料保存、余额更新和鉴权拦截器绑定请求时的代次，拒绝旧账号的迟到资料及迟到 999/401。社交及浏览状态随用户 ID 清理。
- 验证码使用安全随机数生成，Redis TTL 建议 5 分钟。
- 验证码发送冷却建议 60 秒。

### 11.2 配置管理

以下内容必须改用环境变量：

- `DB_URL`、`DB_USERNAME`、`DB_PASSWORD`。
- `REDIS_ADDRESS`、`REDIS_USERNAME`、`REDIS_PASSWORD`。
- `KAFKA_BOOTSTRAP_SERVERS`。
- `DEEPSEEK_API_KEY`。

示例配置只能给出占位符，不允许包含真实密钥。

### 11.3 转账并发控制

交易令牌获取使用 `RBucket.trySet(candidate, 5, MINUTES)` 原子创建并设置 TTL，不能使用 get 后无条件 set。已有值立即返回且不续期；竞争失败者重读胜出值，若其已到期或被消费则重新尝试。最多 3 次创建尝试、末尾再读一次，仍为空返回明确“生成繁忙”错误。只保证不因首次获取并发互相覆盖，不承诺返回后永不到期或不被正常消费。正式测试覆盖已有值复用、TTL、16 线程可控时序、到期竞争、有界失败，另有真实 Redis 32 并发与到期重建测试。

推荐流程：

1. 以业务请求号做数据库唯一约束，防止重复提交。
   幂等重试必须比较金额数值、渠道；转账另比较收款人、双方卡号和备注，加锁后再次校验，冲突不得复用旧成功。
2. 按账户 ID 从小到大获取账户维度锁，降低并发冲突并避免锁顺序死锁。
3. 数据库条件扣减付款方余额。
4. 更新收款方余额。
5. 写入一条包含付款人、收款人的交易事实流水，由双方查询和汇总分别识别收支方向，避免两条事实流水重复记账。
6. 同一事务提交。
7. `afterCommit` 使用 compareAndSet 清理原交易令牌，避免误删新令牌；捕获非关键清理的运行时异常并记录告警，不改变已提交结果，保留 5 分钟令牌 TTL 和业务号幂等。
8. 仅在确认持有 Redisson 锁时释放锁，事务回滚不执行提交后令牌清理。

如果 Redisson 不可用，资金写操作应快速失败，不在失去幂等和并发保护的情况下继续执行。

### 11.4 收支及对账看板汇总

`trade_record` 是事实数据，`trade_board` 是可替换派生快照。`TradeBoardTaskService.refreshUserSnapshot` 在单个事务中：

1. 锁定有效用户行，串行化同用户的查询刷新、定时刷新及账户余额写入。
2. 读取该用户截至汇总时间的有效事实流水，以 `BigDecimal` 分类汇总。
3. 生成近 7 日、近 7 月和全部交易的渠道收入/支出快照；空期间补零，当前 3 个渠道共 90 行。
4. 仅删除该用户旧的 `trade_board` 派生行并批量写入，失败全部回滚，其他用户和 `trade_record` 不变。

启动后以及默认每 5 分钟刷新全部有效用户；查询看板时也同步刷新当前用户，因此无须等待定时任务。
`TRADE_BOARD_REFRESH_ENABLED=false` 只关闭后台刷新，不关闭查询重建；P5 配置关闭此任务，避免混入额外后台负载。

接口 `GET /trade/trade-data?userTradeType=1|2` 先合并同日期各渠道，再返回 7 个日点和 7 个月点，
`date_position` 分别编码为 `yyyyMMdd`、`yyyyMM`，`periodLabel` 为完整日期，防止跨年混合。
`GET /trade/trade-checking-data` 返回全部交易的 3 渠道收入/支出、后端精确总额 `totalIncome`/`totalExpense` 和实际 `refreshedAt`。
前端只展示总额，不再使用浮点数自行累计。图表数值转换仅用于绘图，不能作为余额或账务计算来源。
上述接口统一加 `/palm/bank` 前缀、校验登录并仅取当前用户。

V1.1 看板补齐无表结构迁移；旧日期编码的派生行会在下一次成功重建时按用户替换，不删除任何历史事实流水。
这是面试演示规模下的全量重建，不宣称适用于大规模账务；数据量增长后需另外设计增量聚合、任务分页和容量验证。

## 12. 异常处理与降级

| 故障 | V1 行为 |
|---|---|
| Redis 缓存读取失败 | 普通活动查询可受控回源；权益领取快速失败 |
| Redis Lua 执行失败 | 领取失败，不发送 Kafka |
| Kafka 发送明确失败 | 记录事件并执行受控 Redis 补偿 |
| Kafka 消费失败 | 重试 2 次后进入 DLT |
| MySQL 事务失败 | 回滚本次消费，不提交位点 |
| 热帖 ZSet 不可用 | 降级数据库普通列表，不影响社区写入 |
| DeepSeek 不可用 | 返回 AI 服务不可用，不影响账户和社区 |
| SSE 断开 | 停止推送并清理本机连接 |

## 13. 日志与最小可观测性

本期不引入完整监控平台，但必须提供结构化日志：

- HTTP 请求 ID。
- 权益事件 ID。
- Kafka Topic、分区、Offset。
- 活动 ID 和脱敏后的用户标识。
- Lua 返回码。
- 缓存命中、空值命中和重建结果。
- 重试次数和 DLT 原因。
- AI 请求耗时和 SSE 结束原因。

禁止记录密码、验证码、完整手机号、银行卡号、数据库密码、Redis 密码和 AI API Key。

## 14. 测试方案

### 14.1 单元与集成测试

| 测试对象 | 核心用例 |
|---|---|
| 缓存客户端 | 实体命中、空值命中、未命中回源、并发只重建一次 |
| Lua 脚本 | 时间窗、无库存、重复领取、并发不超卖 |
| 限流 | 阈值内放行、阈值外拒绝、窗口恢复 |
| Kafka 消费者 | 正常消费、重复消息、事务回滚、重试、DLT |
| AI 配额 | 正常扣减、并发扣减、用尽拒绝、过期拒绝 |
| ZSet 排行榜 | 加减分、Top N、同分、过期、缺失帖子过滤 |
| 账户交易 | 重复请求、余额不足、并发扣款、事务回滚 |

集成测试环境应使用真实 Redis、Kafka 和 MySQL 实例或等价的隔离测试环境，不用 Mock 代替所有关键中间件行为。

本次新增看板金额/日期/用户隔离单元测试、真实 MySQL 重复及并发重建/失败回滚测试、上海昨日跨年与闰日边界测试，
以及评论回复越权测试。前端使用真实 Chrome + Playwright 与隔离模拟 API 验证交互，不消耗业务 AI 额度；
这部分是 UI 契约测试，不代替真实供应商可用性验证。

### 14.2 JMeter 压测场景

1. **活动详情缓存命中**：验证缓存命中率、P95 和数据库查询下降。
2. **库存小于并发用户数**：验证无超卖，成功数等于库存。
3. **同用户并发重复请求**：验证一人一份。
4. **Kafka 消费积压**：暂时停止消费者后恢复，验证最终落库。
5. **重复投递**：重复发送同一事件，验证消费幂等。
6. **缓存失效并发访问**：验证互斥重建时数据库未被打穿。

交付采用 4 组 JMeter HTTP 脚本覆盖场景 1/2/3/6；场景 4 使用隔离 Kafka 集成测试，场景 5 使用重复事件发放专项测试，
而不是为非 HTTP 故障注入另外编造 JMX。重复事件服务幂等测试不等同于所有 Kafka/数据库故障均已覆盖，具体证据与边界见 P5 报告。

压测报告至少包含：

- 测试环境和数据规模。
- JMeter 线程数、Ramp-Up、持续时间。
- 吞吐量、平均响应时间、P95、P99。
- HTTP 系统错误率与业务拒绝数量。
- Redis、MySQL、Kafka 最终数据核对结果。
- 优化前后对比和结论。

## 15. 实施顺序

### 阶段 P0：基础整改

- 移除硬编码配置。
- 修复验证码、密码、转账锁和余额更新问题。
- 修复社区权限及对象写入错误。
- 为现有关键流程补回归测试。

### 阶段 P1：缓存治理

- 新增活动表和活动查询。
- 封装活动缓存客户端。
- 实现空值缓存、互斥重建、随机 TTL、预热和 Cache Aside。

### 阶段 P2：高并发领取

- 新增活动库存和用户领取 Redis Key。
- 实现活动级轻量限流。
- 实现 Lua 脚本及并发测试。

### 阶段 P3：Kafka 与权益

- 接入 Kafka 生产者和消费者。
- 新增领取记录和权益表。
- 实现消费事务、唯一约束、重试和 DLT。
- 接入 AI 配额消费。

### 阶段 P4：ZSet 热帖榜

- 点赞、收藏、评论后更新日榜和周榜。
- 改造现有 `/community/post/hot-list`。
- 实现降级和榜单重建方法。

### 阶段 P5：验证与交付

- 完成核心自动化测试。
- 完成 JMeter 压测。
- 整理启动文档、架构说明、测试证据和简历描述。

## 16. 技术决策与取舍

| 决策 | 采用方案 | 未采用方案 | 原因 |
|---|---|---|---|
| 架构形态 | 模块化单体 | Spring Cloud 微服务 | 当前规模下单体更可控，便于完整掌握 |
| 缓存击穿 | 互斥重建 | 逻辑过期 + 异步重建 | 避免同时维护两套策略 |
| 缓存穿透 | 参数校验 + 空值缓存 | 布隆过滤器 | 数据规模不足以支撑额外维护成本 |
| 消息队列 | Kafka | Kafka + RabbitMQ 并存 | 避免重复学习与运维成本 |
| Offset | 容器按记录提交 | 大量手动 Offset 代码 | 可靠性足够，复杂度更低 |
| 消息重试 | 阻塞重试 2 次 + DLT | 多级 Retry Topic | 符合项目规模，便于讲清楚 |
| 消息一致性 | 生产可靠性 + 消费幂等 + 明确失败补偿 | Outbox / Kafka 事务 | V1 控制学习和实现范围 |
| 排行榜 | Redis ZSet | 数据库实时聚合 | 高频 Top N 查询性能和语义更匹配 |
| AI 架构 | DeepSeek + SSE | RAG / 多 Agent | 保留差异化，避免偏离后端主线 |

## 17. 已知限制

1. Redis 预扣与 Kafka 发送之间不存在强一致分布式事务。
2. SSE 连接表是单实例内存状态，不支持跨实例路由。
3. 单 Redis、单 Kafka 开发环境不能证明生产级高可用。
4. 热帖分数允许最终一致，可通过重建纠正。
5. V1 不处理跨地域、多活和大规模数据分片。
6. 短信两项暂缓，手机号注册不验证所有权，未登录找回密码不可用，当前不得面向公众开放注册。
7. 看板在演示数据规模内按用户全量重建，不能据此承诺大规模实时账务汇总容量。
8. V1.2 拉取型信息流默认关注上限 200，读成本随关注作者数增长，未证明大型社交平台容量；游标水位不是跨请求 MVCC 快照。
9. V1.3 最终 5 秒版本已通过自动化、运行策略及用户时长边界实机复验，但历史累计值不可反推 UV；前端停留信号不可由服务器证明，用户级限流不是多账号/IP/网络级风控。调整不回算或删除已有浏览事实，受控演示验收不代表公开上线或生产容量承诺。

以上限制应在项目说明中明确，不使用“生产级无限扩展”“绝对不丢消息”等无法证明的表述。

## 18. 完成定义

只有同时满足以下条件，规划版才视为完成：

- P0 正确性和安全整改完成。
- 缓存三件套均有代码和测试证明。
- Lua 并发领取无超卖、无重复发放。
- Kafka 正常、重复、失败、重试和 DLT 场景均验证通过。
- ZSet 热帖榜已接入真实社区操作。
- AI 配额能够并发安全地扣减。
- JMeter 压测报告可复现并包含一致性核对。
- README、需求文档、方案文档与实际代码保持一致。

达到此状态后冻结范围，不继续加入新的中间件或大型基础设施能力。

V1.1 实际交付说明：除用户明确暂缓的短信两项外，受控演示范围按验收记录闭环；
保留上述限制，不把单机测试、模拟 UI 测试或历史压测升级为生产就绪承诺。

V1.2 是独立验收的社区业务扩展；其他非目标不在本版本范围内。

## 19. V1.2 关注关系与滚动信息流

对应需求：`FR-FOLLOW-001/002`、`FR-FEED-001/002/003`。保留全部帖子、日/周热榜、评论回复，增加关注动态而非替换热度排序。

### 19.1 模型选择：拉取而非粉丝收件箱扇出

发帖只写 MySQL 帖子和作者版本，不遍历粉丝。读取关注动态时取得当前有效关注作者及各自版本，
每个作者取 `limit + 1` 个满足边界的候选，合并去重后按 `(create_time DESC, id DESC)` 排序，
返回前 `limit` 条；多出一条表示 `hasMore=true`。每作者都保留至多 `limit+1` 个候选足以取得全局前 `limit+1`。

取舍：发布成本不随粉丝量增长，关系变更无需清理大量收件箱，Redis 丢失可以从事实库恢复；代价是读取随关注数增长、
正文回表和冷缓存 SQL 较多。因此默认最多关注 200 人，页大小固定协议上限 20，不能宣传明星扇出或千万级容量。
若后续规模要求推拉混合，需另行测量、设计异步扇出/补偿；本次没有 Kafka 社交事件或新 Topic。

### 19.2 数据库与事务

增量脚本：`docs/sql/v1.2-community-follow-migration.sql`，仅新增表，不重导 baseline、不删除旧帖子/交易。

- `community_follow`：`follower_id INT`、`followed_id INT`、`create_time DATETIME(3)`；复合主键防重复，反向索引 `(followed_id,follower_id)` 支持粉丝查询。用户 ID 延用原 `user.id` 的 INT，不能擅自升级为 BIGINT。
- `community_author_revision`：`user_id INT PRIMARY KEY`、`revision BIGINT DEFAULT 0`；历史作者无行时视为版本 0，新发帖后 upsert 增加版本。
- 关注/取关事务先 `SELECT ... FOR UPDATE` 锁当前有效用户行，随后校验目标、现有关系与容量再写；所有相同关注人的写操作串行化。上限包含未清理的无效目标关系，取关仍允许清理它们。
- 关注使用 `INSERT ... ON DUPLICATE KEY UPDATE` 幂等，取关按当前人和目标人删除；不允许请求指定其他操作人。
- 发帖 `createOne` 加本地事务，帖子插入和作者版本递增一起提交；任一失败全部回滚。不在事务中调用 Redis，不因缓存故障撤销已提交事实。
- 作者分页 SQL 使用既有 `(user_id,create_time)` InnoDB 索引及主键 ID，条件为 `id <= snapshotMaxId AND (create_time < beforeTime OR (create_time = beforeTime AND id < beforeId))`，倒序取有界候选。当前 baseline 已有该索引；其他旧库上线前需检查，不能仅凭代码承诺 EXPLAIN 或容量结果。
- 关注/粉丝列表仅显示有效用户，按关注时间及用户 ID 倒序，属于普通页码分页；稳定滚动契约只适用于关注动态。

### 19.3 Redis 派生投影

键集中在 `SocialKeys`，所有集合/成员使用 `StringCodec`，避免跨客户端序列化歧义。

- 共同关注 Set：`community:following:{social}:<userId>:<SHA256(排序后的有效关注ID)>`。
  不可变、内容寻址；空集合存不可成为有效用户的哨兵 `0`。Lua 原子初始化并设 TTL，`SINTER` 的结果移除哨兵。
  关系变更即换指纹键，旧读重建不会覆盖新关系，不依赖异步删除缓存；两集合相同 hash tag 可进行同槽交集，但本项目没有部署 Redis Cluster，集中 `{social}` 也不能作为分片容量方案。
- 作者最近 ZSet：`community:timeline:{author-<userId>}:v<revision>`，默认最近 500 条。
  所有 score **均为 0**，member 为 `19位补零毫秒时间:19位补零帖子ID`，以 `ZREVRANGEBYLEX` 严格排他边界读取。
  时间和 ID 分别精确编码，不把大雪花 ID 转 double，也不把时间与 ID 合成浮点 score。
- 元信息 String：作者键后加 `:meta`，内容为 `COMPLETE|数量` 或 `最低已索引复合成员|数量`。
  回源取容量+1 条判断是否还有历史；Lua 原子替换 ZSet/元信息及 TTL，读取校验 `ZCARD` 与元信息数量，成员/整个 ZSet 独立丢失也会重建；空索引的 `COMPLETE|0` 是合法状态。
- 非完整索引且边界已过索引底部、候选不足，回退同一数据库键集查询；索引最多 500 条不是只能读 500 条历史。
- 命中索引后按 ID 回表并保持索引顺序；缺失、删除、作者改变或时间改变的成员触发本作者整页数据库补足，避免泄露其他作者或错误结束翻页。
- Redis 读失败使用数据库键集查询；缓存写失败保留数据库查询结果。旧作者版本键自然过期，旧重建不能污染新版本。

共同关注**每次仍读取两份数据库有效关注集合**来确定键指纹，并核对 Redis 交集与事实交集一致；这是真实 Set/SINTER 场景，
但不声称消除了关系 SQL 或必然比直接数据库求交更快。默认每人有界关系量下，以可恢复及一致性可解释为优先。

容量配置 `community.social`（同名大写环境变量可覆盖）：

- `COMMUNITY_SOCIAL_MAX_FOLLOWING=200`，允许 1~200；调低后原超限用户需先取关，信息流不会悄悄截断作者。
- `COMMUNITY_SOCIAL_TIMELINE_CAPACITY=500`，允许 20~2000。
- `COMMUNITY_SOCIAL_TIMELINE_TTL_SECONDS=120`、`COMMUNITY_SOCIAL_FOLLOWING_SET_TTL_SECONDS=300`，基础值允许 1~3600 秒。
- 实际 TTL 另加 0~20% 随机抖动；同一作者索引及元信息共用本次 TTL，初始化校验不合法配置即失败。
- 协议限制：feed 默认 10、最多 20；关系列表默认 10、最多 50；状态批查最多 50；这些防滥用硬上界不是生产容量结论。

### 19.4 游标与新增水位

`FeedCursor` 将 `版本1|当前用户ID|关系指纹|snapshotMaxId|snapshotTime|beforeTime|beforeId`
以 Base64URL 无填充编码。客户端只回传，不自行 Number 转换或改写；服务端限制长度 300、格式、数值范围、时间顺序、用户归属及当前关系指纹。
第一页取数据库当前 `MAX(id)` 与服务端时间，末条作为下一页严格排他边界；后续沿用水位。

- 大于首屏水位的新帖不插入旧页，刷新重新建水位后可见；同时间多条按 ID 精确连续读取，不使用同分 offset。
- 关系发生变化返回“关注关系已变化，请刷新关注动态”；跨账号/格式错误返回游标业务错误。
- 水位不是数据库跨请求快照：较小 ID 的在途事务延迟提交、手工回填时间/ID、编辑历史排序字段不在完整快照保证内。正文也按查询时事实返回，不能称内容不可变快照。
- 游标是非敏感分页标记，不是签名令牌或授权凭证；即使客户端修改它，服务端仍只读取当前登录用户的当前关注作者，不依据游标授予访问权。

### 19.5 API 和字段白名单

运行前缀统一 `/palm/bank`，以下六个方法全部 `@LoginRequired`，延用 Cookie token 与统一响应：

- `POST /community/follows/{userId}` → `data=true`；`DELETE` 同路径 → `data=false`，均可幂等重试。
- `POST /community/follows/status`，JSON `[8,9]` → `data={"8":true,"9":false}`。
- `GET /community/follows?kind=following|followers&pageNo=1&pageSize=10` → 现有 `PageResult`，字段 `result/totalSize/pageSize/pageNumber`。
- `GET /community/follows/{userId}/common?pageNo=1&pageSize=10` → 同上，交集按用户 ID 升序。
- `GET /community/feed/following?limit=10&cursor=...` → `data={result:[...],hasMore:true,nextCursor:"..."}`，无后续时游标 null。

关系用户 VO 仅包含 `id/nickname/logo/following`；帖子作者仅 `id/nickname/logo`。
普通帖子列表与关注动态均补作者信息，帖子 ID 延用字符串。不能直接序列化 `UserPO`；其他账户字段不出现在社交返回中。

### 19.6 Vue 交互与并发响应

沿用 `/community`，不新增导航层级：全部/关注切换、我的关注/粉丝弹窗、作者关注与共同关注按钮。
`social` Pinia store 批量加载状态、按用户版本防迟到结果覆盖操作，关注按钮提交期间禁用，各列表同步同作者状态。
账号切换重置 store；关注变更刷新当前关注流，其他终端变化由服务端游标指纹拒绝后提示刷新。

`IntersectionObserver` 触发加载，同时保留键盘可点击“加载更多”；失败保留已有行并暂停自动重试。
请求序号隔离刷新、切换列表、换账号、弹窗目标改变和卸载后的旧响应；ID 去重，互动状态每批不超过 50 条。
UI 显式提供加载/失败/空/结束状态、关系失败重试、可关闭弹窗，并修复窄屏原有顶部导航横向溢出。

### 19.7 迁移、测试与完成边界

先备份 `palm_bank`，以数据库管理账号执行增量 SQL，再更新后端 JAR、刷新 Vite 或替换静态 dist。
应用不会自动执行 DDL，原 DML-only `palm_bank_app` 无须提权；无迁移时发帖的版本写入及新增社交查询会失败，因此不能先把新包上线。
历史帖子无需回灌：作者初始 revision=0，时间线首次读取按原帖子重建。没有 Redis 全库清空、库存重置或业务账户预置操作。

自动化覆盖：同时间跨多页、超过 JavaScript 精度的大 ID、新增水位、删除/作者改变、500条外历史、独立索引/成员丢失、真实 SINTER、Redis 故障降级、非法/跨账号/关系变更游标、权限与上限、配置边界及前端失败重试/迟到响应/窄屏。
真实 Redis 用独立实例、DB15、随机作者 ID，只清理本测试创建的键；DAO SQL解析和事务方法单元测试不等于真实 MySQL 并发/回滚测试。
浏览器使用现有 Chrome + Playwright + 隔离模拟 API，原 AI/评论/看板回归继续执行，不消费真实模型配额。
本地备份、两表迁移及新版后端启动已验收；准确执行结果、复验命令和用户人工验收范围见 V1.2 交付记录；本次不借用 P5 报告声称信息流压测达标。
用户确认两组测试通过：关注/粉丝、发布后刷新动态、取关及刷新持久化、共同关注/交集变化、跨页滚动和翻页期间新增水位。
本阶段受控演示验收已收口；人工验收不增加自动化执行计数，不替代真实 MySQL 并发／故障或目标环境容量测试。
V1.2 阶段曾仅解释并记录浏览量缺口；用户随后授权的 V1.3 修复见第 20 节，不将后续能力回填为 V1.2 的历史成果。

## 20. V1.3 有效浏览统计闭环

### 20.1 口径与前端触发

对应需求 FR-VIEW-001/002，继续使用现有 `/community`。`FeedList` 的正文内放置无交互、`aria-hidden` 的曝光探针，
高度为正文高度且最多 200px，单个 `IntersectionObserver` 在探针至少 50% 可见时启动连续停留计时；默认 5000ms（5 秒）。2026-10-02 用户在原 1 秒口径验收通过后批准调整，不改变历史事实或同日去重规则。
页面隐藏、滚出、已知弹窗或组件卸载取消计时；作者自览与未登录不发请求。隐藏后恢复或重新进入视口重新计时。
未知父级弹窗还在计时结束时核查可见 `.el-overlay`，保守地不报被遮挡内容；这不是浏览器层完全可见性证明。

服务器 `GET /community/post/view-policy` 返回有效停留毫秒数，前端验证配置范围后启用；未获取策略不启动上报，
所以前端刷新到旧后端不会误调用仍未升级的旧 `/view` 接口。视口阈值 50% 与探针上界 200px 属于固定业务契约。
前端按当前用户、北京时间日及帖子抑制重复请求；失败本次曝光不自动重试，统计说明/手动重试与阅读、评论操作分离。
被动上报使用独立 Axios 客户端（Cookie、5 秒超时、AbortController），不触发共享全局错误 toast 或自动路由跳转。
收到有效响应后显示服务端累计值与列表值的较大者，不预增、不因迟到响应回退；换账号或移除卡片后的旧响应丢弃。
客户端抑制只是节省流量，安全与幂等依靠服务器；刷新/多标签不依赖本地存储保证唯一。

### 20.2 数据模型与事务

增量迁移 `docs/sql/v1.3-community-view-migration.sql` 仅新增 `community_post_view`：
`post_id BIGINT`、`viewer_id INT`、`view_day DATE`、`create_time DATETIME(3)`，复合主键 `(post_id,viewer_id,view_day)`，日期辅助索引。
用户 ID 保持既有 INT；日界线以 `Instant` 转 `Asia/Shanghai` 得到，不使用 JVM 默认时区或客户端日期。
以 ISO 日期字符串绑定 MySQL DATE，避免 `java.sql.Date` 在 JDBC/JVM 时区之间再次转换导致日期偏移。
新发帖强制 `viewCnt/zanCnt/collectCnt=0`，防止 DTO 传入伪造计数；不批量重写历史数据。

`CommunityViewService.recordView` 经 Spring 事务代理，执行顺序：

1. 校验登录和正数帖子 ID；Redis 入口限流失败时直接返回未计数（不查询帖子，不追加去重/热度事实）。事务代理可能已获取数据库连接，这不等于无需数据库或零连接开销。
2. 查询帖子并校验存在，作者自览返回 `SELF_VIEW`。
3. 普通 INSERT 写日去重记录；只捕获 `DuplicateKeyException`，MySQL 重复 INSERT 语句失败不回滚整个事务，返回 `ALREADY_COUNTED`。其他数据库错误必须抛出，不以 `INSERT IGNORE` 吞掉。
4. 条件 SQL 累加 `view_cnt`，插入原 VIEW 热度事件；任何写失败抛异常，去重记录、计数和事件全部回滚。
5. 延用 `HotPostRankingService.recordViewAfterCommit`，事务提交后日/周榜按事件时间各加配置权重（默认 0.1）；Redis 榜单写失败不回滚 MySQL，可由事件重建。
6. 响应使用 `SELECT ... FOR UPDATE` 当前读取得计数，避免重复请求的旧一致性快照值；只代表请求处理时计数，不能承诺所有并发访客实时同步。

去重事实在 MySQL 中，Redis 限流键丢失、重启、过期不会导致同日再次计数；响应丢失重试亦不重复加热度。
记录当前不自动清理，演示数据规模有界；公开上线须制定留存/清理策略，若删除旧日记录，只能清理已经结束的日期，不能删当日来允许刷量。
不保存 IP、正文、token 或密码到浏览表/限流键，不把该表直接开放为他人的阅读历史接口。

### 20.3 Redis 入口限流与接口兼容

键 `community:view:rate:{<userId>}`，String 整数，统一 `StringCodec`。
Lua 原子校验额度并 INCR，首次成功请求设置 TTL；拒绝不增加计数或延长 TTL。按首次请求开始的固定窗口，不是滑动窗口；窗口交界可突发，Redis 键被提前驱逐可重新获得预算。
默认 `COMMUNITY_VIEW_PERMITS_PER_WINDOW=60`、`COMMUNITY_VIEW_RATE_WINDOW_SECONDS=60`；
`COMMUNITY_VIEW_DWELL_MILLIS=5000`。允许范围分别 1~300、1~3600 秒、500~10000 毫秒，不合法即启动失败。
Java 配置类、YAML 回退值、示例配置及本机非提交 `.env` 一致为 5000；前端从策略接口读取，不硬编码另一套时长。修改配置须重启后端，已打开的社区页须刷新以重新取策略。
Lua/Redis 故障返回 `TEMPORARILY_UNAVAILABLE`，不无保护降级写 MySQL；用户级预算不能代替 IP、网关、CSRF 或生产风控。

- `POST /community/post/{postId}/effective-view`：`@LoginRequired`，返回 `data={counted,viewCnt,reason}`。
  reason 为 `COUNTED/ALREADY_COUNTED/SELF_VIEW/RATE_LIMITED/TEMPORARILY_UNAVAILABLE`；限流拒绝时 `viewCnt=null`，前端保留旧值。
- 旧 `POST /community/post/{postId}/view` 也加 `@LoginRequired`，委托同一服务，Boolean 表示本次是否新增计数；重复、自览、限流为 false。旧匿名无限累加语义明确废止。
- 普通帖子列表仍公开可读；游客不参与该计数，注册手机号所有权验证依然暂缓。

### 20.4 验证及发布边界

单元覆盖用户身份、缺帖、自己、重复、每个写失败、事件顺序、时区/配置和新旧接口登录保护。
真实 MySQL 使用现有隔离 `palm_p3_it` 内本测试专属 `view_it_post/view_it_daily/view_it_heat`，开始时拒绝覆盖已存在表；
只将生产 XML/增量迁移中的表名替换为测试表，不连接 `palm_bank`。实际验证并发同用户仅一次、不同用户各一次、三写回滚后可重试、跨日及提交后回调。
真实 Redis 只连 127.0.0.1:16379 DB14、随机测试用户键，验证并发额度、TTL/拒绝不续期、不同用户和故障；不清空业务 Redis。
Chrome 浏览器使用隔离模拟 API 验证视口/连续停留、隐藏取消、快速滚动、自览、响应后更新、失败手动重试/无 toast、刷新去重、换用户、卸载和窄屏。5 秒调整专项明确断言前台停留 4 秒不报、隐藏后重新计满 5 秒而非累加、4 秒后滚出不报，以及等待完整阈值后刷新确实发出重复请求但不涨数；不代替真实后端浏览器实机验收。
执行结果以 V1.3 交付记录为准；新环境先备份业务库并执行单表迁移，再更新新 JAR／前端并进行真实账号验收。2026-10-02 本机迁移及原 1 秒口径实机验收已通过；5 秒版本打包／启动、直接与代理策略及匿名保护核验通过后，完成两组手工验收，覆盖不足时长滚离、正常计数与刷新去重、后台中断后重新计时。本阶段受控演示验收已收口，不将手工反馈计入自动化数量，也不替代生产容量或完整风控验证。

## 21. 项目标识与默认头像适配（2026-10-16）

项目展示和维护者名称统一为 lkl。README 使用本地需求、设计与课程入口，不再附带推广素材；第三方依赖自带的必要许可证声明保持原样，说明与位置示例见项目标识维护文档。

- 后端：`UserPOFactory.initUser` 将新用户 `logo` 初始化为空字符串，不再存入第三方个人默认地址。既有数据库记录不迁移。
- 前端：默认 SVG 随 Vite 资源构建；`src/utils/avatar.ts` 的纯函数将空值及旧默认资源的固定身份适配为本地头像。仅用于渲染，不改 Pinia/API/数据库中的用户资料，也不屏蔽同站其他自定义头像。
- 使用点：布局、个人资料、转账用户列表与确认框、社区用户展示共 5 处头像绑定，统一调用适配函数。
- 工具：API 生成命令改为本机契约地址，不执行生成、不覆盖手写扩展，也不修改业务 API 的 URL、鉴权或响应结构。
- 验证：注册 mock 测试检查空 `logo`，离线测试检查路径规则与绑定，隔离浏览器检查实际渲染及自定义头像保留；不混作真实账号迁移。
- 发布：前端新资源可由开发服务加载或重新部署 dist；后端新用户默认字段需下一次正常打包部署。本轮不重启服务，不修改中间件或用户数据。

详细清理及回归结果见 [项目标识与资源维护](./project-branding.md)。

补充展示约定：浏览器图标复用 `src/assets/default-avatar.svg` 并由 Vite 构建生成资源地址；`/project` 路由保持兼容，仅将菜单文案改为“AI 助手”。教材中的同仓库链接使用相对路径，跨仓库引用标注所属仓库及内部路径。根目录旧 HTML 手册只保留当前课程导航；前端 `.env` 与本地覆盖配置加入 Git 忽略规则，保留 `.env.example`。这些调整不涉及接口、数据库或运行参数变更。

