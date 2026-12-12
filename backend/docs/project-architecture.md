# AI 云账户系统架构说明

## 1. 工程边界

| 层次 | 模块 | 职责 |
|---|---|---|
| 前端 | `bank-post-project-front-end` | Vue 3 + TypeScript，账户、交易、社区、AI 对账、AI 权益和热帖界面 |
| Web | `palm-bank-life-web` | HTTP/SSE 入口、鉴权拦截、参数校验、Kafka 容器配置、VO 转换 |
| Service | `palm-bank-life-service` | 交易、社区、活动缓存、Lua 预扣、消息发布/发放、AI 配额和排行榜 |
| DAO | `palm-bank-life-dao` | MyBatis Mapper、PO、条件更新和唯一约束对应 SQL |
| Common | `palm-bank-life-common` | 统一响应、业务异常、通用工具 |

## 2. 关键请求链路

```text
Vue -> Controller -> LoginRequired/RequestContext
    -> BenefitClaimService
       -> Redisson RateLimiter
       -> Activity Cache (Cache Aside)
       -> Redis Lua: 活动校验 + 一人一份 + 库存预扣 + 事件状态
       -> Kafka Producer (acks=all)
          -> Consumer + 本地事务
             -> claim 幂等记录
             -> MySQL 条件扣库存
             -> entitlement 唯一发放
          -> retry -> DLT
```

入口的 Redis 预扣保证高并发下不超卖和一人一份；MySQL 条件更新与唯一索引是最终一致性防线。Kafka 发送失败时按事件归属执行幂等补偿；发送结果不确定时保留 PROCESSING，由幂等消费收敛。

## 3. 缓存与排行榜

- 活动详情：Cache Aside，随机 TTL 防雪崩，空值缓存防穿透，Redisson Lock + 二次检查防击穿。
- 活动预热：定时扫描待开始和进行中活动，库存使用 `trySet` 防止覆盖已发生的扣减。
- 热帖：按浏览、点赞、收藏、评论权重计分；业务事务同步追加 MySQL 热度流水，提交后更新 Redis ZSet 日榜和周榜，榜单丢失时按流水顺序重放加减分和归零规则。
- V1.2 社交：MySQL 唯一关注关系和事务行锁；Set/SINTER 共同关注，内容指纹隔离旧缓存。读取关注作者的版本化最近 ZSet 索引，拉取合并 `(create_time,id)` 严格游标，不向粉丝逐个扇出。
- V1.3 浏览：正文曝光连续停留默认 5 秒，登录用户按北京时间自然日去重；MySQL 唯一浏览记录、累计次数和热度事件同事务，Redis Lua 用户频次限制故障时暂停计数。保留历史值，不声称 UV 或生产风控。
- 作者 ZSet 的 score 均为 0，固定宽度时间/ID member 做词典序范围，保留 Long 精度；超出默认 500 条索引的历史回源键集 SQL。发帖与数据库作者版本一起提交，Redis 故障不阻塞事实发帖。
- 信息流首屏最大 ID/时间水位隔离正常新增，刷新查看新帖；关系变化旧游标要求刷新。不是跨请求 MVCC，不宣称生产级大粉丝信息流容量，默认关注上限 200。

## 4. AI 与 SSE

AI 问答和对账说明使用 SSE 流式返回。请求前以 MySQL 原子条件更新扣减 AI 配额；本地登录、参数、SSE 连接或模型配置校验失败时不扣减，扣减成功即视为一次 AI 调用已经开始，后续外部模型失败不自动退还额度。

前端从 `src/api/ai.ts` 阅读当前 GET/SSE 与问答、对账 POST，旧错误生成封装已删除。看板从 `TradeBoardService -> TradeBoardTaskService.refreshUserSnapshot -> TradeBoardSnapshot` 阅读；AI 昨日对账走 `getDailyReconciliationResult -> DailyReconciliationPromptBuilder`，不再混用旧分渠道收入分支。

AI 页提供“生成昨日对账说明”，交易页提供跳转入口。昨日按上海时区统计本人的有效流水，
金额与笔数由后端计算，DeepSeek 只解释，不发送账户敏感字段，不声称第三方账单核验。

收支看板链路：`trade_record -> 用户行锁 + 单事务快照重建 -> trade_board -> 按完整日期合并渠道的 VO -> Vue/ECharts`。
查询时同步刷新本人，启动/每 5 分钟刷新有效用户；按用户替换派生行，失败回滚。前端展示后端精确总额及真实汇总时间。
近 7 日/月补零并包含当前期间，跨月跨年使用完整日期，避免把渠道行错当时间点。

社区评论支持回复列表分页、回复评论/回复已有回复和删除本人回复；服务端检查归属与权限。

## 5. 数据和中间件

- MySQL：用户、token、交易、社区、`community_post_heat_event`、`ai_benefit_activity`、`ai_benefit_claim`、`user_ai_entitlement`，V1.2 新增 `community_follow`、`community_author_revision`，V1.3 增量新增 `community_post_view`。
- Redis：鉴权、分布式 ID、活动缓存与库存、领取集合、限流器、热帖 ZSet、共同关注 Set 和作者 ZSet 索引。
- Kafka：`ai-entitlement-claim-v1`、消费组 `ai-entitlement-issuer`、DLT `ai-entitlement-claim-v1.DLT`。

2026-10-16 本机部署拓扑：Windows 运行 Java 8 后端、前端、MySQL、Redis；WSL2 Ubuntu 使用 Java 17 单独运行 Kafka 3.9.1。数据在 Linux ext4 内，发行版虚拟磁盘存于 D 盘，Windows 后端经 localhost 转发连接。迁移未拆微服务、未升级项目 JDK、未引入多 Broker；备份恢复、日志清理与真实权益链路已定向验收，见 [迁移记录](./kafka/wsl-migration.md)。

## 6. 安全与一致性

- 密钥、数据库、Redis 和 AI 配置通过环境变量注入；短信能力当前暂缓接入。
- 新密码使用 BCrypt，并限制 UTF-8 编码不超过 72 字节；老 AES 由 `LegacyAesPasswordDecoder` 兼容读取，只有安全长度密码在成功登录后渐进迁移。超长历史密码需主动修改，不宣称历史 BCrypt 截断风险已自动消除。
- 注册暂不验证手机号所有权，未登录找回密码入口已关闭；公开上线前必须恢复短信验证和滥用防护，详见 `deferred-sms-verification.md`。
- 资金在 MySQL 中使用 `DECIMAL(18,2)`，Java 计算使用 `BigDecimal`；条件 SQL 防止负余额，转账按账户 ID 固定顺序加锁。
- 金额、库存和配额均在数据库层保留条件更新或唯一约束防线。

详细键、表和配置见 `operations-reference.md`，原始方案见 `ai-cloud-account-technical-design.md`。

本次验证及仍未完成项见 `v1-delivery-acceptance.md`。本机单实例与用户维度全量看板重建用于面试演示，不能等同于生产高可用或大规模账务能力。
V1.2 社交扩展需两表增量迁移；本地迁移/启动及两组用户实机复验已通过，历史自动化范围和当时发现的浏览量缺口见 `v1.2-community-delivery.md`。
V1.3 修复原浏览缺口的规则、单表迁移及验证范围见 `v1.3-community-view-delivery.md`；2026-10-02 本机部署与原 1 秒口径六项真实账号复验通过，随后获准的最终 5 秒版本完成自动化、打包/启动、直接及代理策略核验和两项用户时长边界实机复验。本阶段受控演示验收收口；新旧阈值证据分开记录，公开上线门槛仍保留。
