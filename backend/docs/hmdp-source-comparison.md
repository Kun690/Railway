# AI 云账户与指定 HMDP 仓库：实际源码技术对照

审阅日期：2026-10-01。本文保留源码比较快照与后续建议；同日后续已修复活动缓存等待单位和交易幂等内容校验，见 [修复验收记录](./correctness-fixes-2026-10-01.md)。其他建议未因此实施，也不覆盖 V1.1 的范围例外。

后续状态更新：用户又批准了 V1.2 关注/取关、共同关注及滚动信息流，代码、自动化、本地业务库迁移/启动及两组用户实机功能验收已通过，见 [交付记录](./v1.2-community-delivery.md)。
以下“没有关注”的描述是比较时快照，不能当成当前代码状态。其余 GEO/Bitmap、运维容量及上线建议未自动实施。

## 1. 结论与比较边界

对照用户提供的这个具体仓库，当前 AI 云账户更适合作为简历主项目：权益领取的幂等与失败处理、模拟交易正确性、AI 配额与流式生命周期、测试和交付证据更完整。HMDP 的优势是 Redis 应用场景更广，尤其关注关系、关注信息流、附近店铺和签到。

这不是“全面超过黑马点评”的结论，也不能推及其他作者的增强版、完整课程实现或生产系统。技术名词更多、使用 Kafka 而不是 RabbitMQ、拆成四个 Maven 模块，本身都不证明系统更强。

- 对方源码固定为 [Vanzaseses/hmdp](https://github.com/Vanzaseses/hmdp/tree/25189fc1230557fd694100013748c880bcfee01b)，提交 `25189fc1230557fd694100013748c880bcfee01b`。
- 仓库有两套后端。`hm-dianping` 中的 [VoucherOrderServiceImpl](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/hm-dianping/src/main/java/com/hmdp/service/impl/VoucherOrderServiceImpl.java) 是空服务壳；主要比较对象为实现较完整的 `NoteFromVisit`，不是拿初始代码作对照。
- 对方前端为 `nginx-1.18.0/html/hmdp`；审阅了 API 公共封装、关注信息流、店铺列表/秒杀与博文详情的关键交互。没有把供应商 JS、图片、构建产物当作自研技术深度。
- 本项目比较对象为当前工作区的后端四模块与 Vue 前端，包含未提交的 P0-P5 和 V1.1 改动，不能只用 Git HEAD 表示此版本。
- 本次审阅了双方核心业务路径、SQL、配置、测试与前端调用；没有运行对方应用，也没有在相同硬件和数据下做双方压测。对可触发后果的描述属于基于源码的推导，非声称已在对方真实环境复现。

## 2. 权益领取与优惠券秒杀

### HMDP 实际实现及缺口

[seckill.lua](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/NoteFromVisit/src/main/resources/seckill.lua#L19) 读取库存、检查用户 Set 并扣库存，但写入用户的 `SADD` 已被注释。结果是新成功请求不会留下购买标记；同用户再次请求可以继续预扣库存。后续数据库查询虽然会拒绝重复创建订单，却不能自动恢复已经多扣的 Redis 库存。

[VoucherOrderServiceImpl](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/NoteFromVisit/src/main/java/com/sengang/service/impl/VoucherOrderServiceImpl.java#L194) 的开始/结束时间校验被注释，Lua 也未检查时间。因此页面不显示按钮不能代替服务端资格校验；直接调用接口仍可能绕过活动时间。

数据库使用 `stock > 0` 条件更新，属于有效的防超卖措施。不过 [初始化 SQL](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/NoteFromVisit/src/main/resources/db/hmdp.sql) 的订单表只有主键，没有 `(user_id, voucher_id)` 唯一约束，一人一单较依赖 Redis 标记与分布式锁。

### AI 云账户当前实现

[领取 Lua](../palm-bank-life-service/src/main/resources/lua/benefit_claim_reserve.lua) 在同一脚本校验活动状态、时间、重复资格和库存，执行扣库存、记录领取用户及 PROCESSING 状态。

[发放服务](../palm-bank-life-service/src/main/java/com/life/bank/palm/service/benefit/BenefitClaimIssuanceService.java) 将数据库扣库存、领取记录、权益创建和成功状态放在同一事务中；[迁移 SQL](sql/p3-ai-entitlement-migration.sql) 提供事件唯一与活动/用户唯一约束。

判断：这条路径的资格校验、数据库幂等兜底和状态可查性，比指定 HMDP 版本更完整。但不代表跨 Redis、Kafka、MySQL 已实现原子事务。

## 3. 消息可靠性：不要按中间件品牌判断

HMDP [主秒杀路径](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/NoteFromVisit/src/main/java/com/sengang/service/impl/VoucherOrderServiceImpl.java#L232) 调用 [RabbitMqHelper.sendMessage](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/NoteFromVisit/src/main/java/com/sengang/utils/RabbitMqHelper.java)。虽然工具类另有带确认的方法，主路径没有调用它，未见发送失败后的资格/库存补偿与可查失败状态。

[监听器](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/NoteFromVisit/src/main/java/com/sengang/listener/seckillVoucherListener.java) 调用下单处理；拿锁失败时业务方法直接返回，监听器不会因此抛出失败，存在消息已被当作正常处理但未落单的路径。不能因为用了 MQ 就宣称消息不丢。

此外，`@PostConstruct` 仍启动 Redis Stream 消费线程，但 Lua 的 `XADD` 已被注释。这是两条方案残留并存，而不是已经验证的双通道可靠投递。

本项目 [Kafka 配置](../palm-bank-life-web/src/main/java/com/life/bank/palm/web/config/BenefitKafkaConfig.java) 明确配置 `acks=all`、生产者幂等、关闭消费者自动提交、按记录确认、有限重试及 DLT。[发送服务](../palm-bank-life-service/src/main/java/com/life/bank/palm/service/benefit/BenefitClaimEventPublisher.java) 等待发送结果，明确失败补偿 Redis，超时不盲目回滚，以免已投递的消息与释放后的资格冲突。

边界必须保留：

- 生产者幂等不等于数据库业务只执行一次，业务仍靠唯一约束与事务。
- Redis 预扣后、Kafka 发送前的进程崩溃窗口尚未自动闭环；发送不确定也可能长期 PROCESSING。
- DLT 保存事件和失败状态不等于所有失败已自动恢复库存，仍需核对和明确的重放/补偿流程。
- 单 Broker、单副本环境中的 `acks=all` 不能证明集群高可用。

判断：本项目的可靠性处理更明确，优势来自确认、幂等、失败状态和测试，不是 Kafka 天然胜过 RabbitMQ。

## 4. 缓存策略与双方的真实问题

HMDP [ShopServiceImpl](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/NoteFromVisit/src/main/java/com/sengang/service/impl/ShopServiceImpl.java#L51) 实际调用逻辑过期：过期后先返回旧数据并异步刷新。这是值得掌握的热点读优化，适用于允许短期陈旧的店铺资料。

但 [CacheUtils](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/NoteFromVisit/src/main/java/com/sengang/utils/CacheUtils.java#L113) 存在实现问题：

- 提交异步重建后立即在外层 finally 删锁，不能覆盖实际重建过程；未获得锁的调用也会删同一个锁。
- [锁常量](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/NoteFromVisit/src/main/java/com/sengang/utils/RedisConstants.java) 为 10，而加锁单位是毫秒，不能将注释或技术名当作正确实现。
- 空值分支写入空字符串后没有返回，继续用逻辑过期对象覆盖；后续读到空 data 也不能直接当成有效的实体缓存。

本项目 [活动缓存](../palm-bank-life-service/src/main/java/com/life/bank/palm/service/benefit/cache/BenefitActivityCacheClient.java) 已有空值标记、随机 TTL、持锁双检、有限重试、损坏缓存重建及重复预热不覆盖已扣库存。

没有逻辑过期不是欠缺一个必选功能：[方案](ai-cloud-account-technical-design.md) 明确采用互斥重建。若将来对允许陈旧的展示资料引入逻辑过期，应作为独立策略，不用于领取资格或资金事实判定。

### 本次发现及后续修复：锁等待时间单位错误

[配置](../palm-bank-life-service/src/main/java/com/life/bank/palm/service/benefit/config/BenefitCacheProperties.java) 为 `lockWaitMillis=50`，但 [二次获取锁](../palm-bank-life-service/src/main/java/com/life/bank/palm/service/benefit/cache/BenefitActivityCacheClient.java) 将它与秒单位一起传入。

[Redisson 3.16.3 的 RLock 接口](https://github.com/redisson/redisson/blob/redisson-3.16.3/redisson/src/main/java/org/redisson/api/RLock.java#L52) 使用同一个 unit 解释 waitTime 和 leaseTime。因此这里实际等待上限为 50 秒，而非 50 毫秒；只有进入该分支且锁持续不可用时才会体现，不是每次请求都等待 50 秒。

发现时的并发测试回源耗时短，通常在前面的重试期间完成，不能证明这个等待上限正确。后续按用户要求已统一传入毫秒并换算租期，补充持续持锁、重试耗尽、超时不误解锁、中断恢复和轮询期间缓存完成等测试。这里描述的是修复前原因，不表示当前实现仍按秒等待；测试范围见修复验收记录。

## 5. HMDP 真正领先的地方：社交与 Redis 场景广度

以下能力在源码中确实存在，不只是 README 清单：

- [关注与共同关注](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/NoteFromVisit/src/main/java/com/sengang/service/impl/FollowServiceImpl.java#L75)：MySQL 关系 + Redis Set + 交集。
- [关注信息流](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/NoteFromVisit/src/main/java/com/sengang/service/impl/BlogServiceImpl.java#L157)：发帖向粉丝收件箱写入 ZSet，按时间分数与偏移滚动读取；[前端](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/nginx-1.18.0/html/hmdp/info.html) 也接了关注页加载。
- [附近店铺](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/NoteFromVisit/src/main/java/com/sengang/service/impl/ShopServiceImpl.java#L147)：Redis GEO 搜索距离、截取分页、按 Redis 顺序回表。页面坐标是固定演示值，不等于完成了真实用户定位。
- [签到](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/NoteFromVisit/src/main/java/com/sengang/service/impl/UserServiceImpl.java#L112)：Bitmap 与 BITFIELD 计算当月连续签到。
- HyperLogLog 只在 [测试演示](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/NoteFromVisit/src/test/java/com/sengang/test.java#L97) 中出现，不计作已接入的业务 UV 统计。

比较时本项目没有关注关系、共同关注、关注时间线、GEO 或 Bitmap 业务。V1.2 已补前三项的实现及自动化，GEO/Bitmap 仍未增加。热帖 ZSet 不等价于关注时间线。

最值得迁入的是“关注关系 + 信息流滚动分页”，因为现有社区已有明确的承接场景，可以讲推/拉模型、粉丝扇出成本、游标重复时间边界、缓存重建与删除帖子处理。需自建唯一约束和修复边界，不能直接复制对方实现：其滚动分页每页重置 offset，在超过一页的大量同分数数据下可能重复读取；这是基于该方法的边界推导。

GEO、签到可单独学习；除非用户确认要增加附近网点或签到活动，不建议为了数据结构数量硬塞进账户系统。

## 6. 本项目应该保持的差异化优势

### 模拟交易正确性

[交易服务](../palm-bank-life-service/src/main/java/com/life/bank/palm/service/trade/TradeServiceReconciliationService.java) 用 BigDecimal、账户顺序锁、数据库条件扣减、同事务余额与流水写入；锁释放推迟到事务结束。[基础迁移](sql/p0-foundation-migration.sql) 使用 DECIMAL 与请求号唯一约束。

这是比普通优惠券业务更丰富的领域讨论，但仍是模拟余额系统，不是双录账本、真实支付、外部支付对账或金融级安全系统。保留 MySQL 事实来源和明确事务边界，不把资金变更交给 AI 或 Redis 排行缓存。

发现时另有幂等内容边界：[findIdempotentRecord](../palm-bank-life-service/src/main/java/com/life/bank/palm/service/trade/TradeServiceReconciliationService.java) 原先只校验用户与交易类型。同一请求号携带不同交易内容，可能直接返回旧成功而未执行新内容，不会因此再次扣款，但成功语义容易误导。后续按用户要求已补金额/渠道校验，转账还校验收款人、双方卡号与备注，并覆盖加锁后的二次检查；相同金额的不同字符串形式仍视为同一请求。修复不改变模拟支付定位和资金事务。

### AI 权益和受控 AI 输出

[配额 SQL](../palm-bank-life-dao/src/main/resources/mapper/UserAiEntitlementMapper.xml) 以条件更新防止超额消费；[SSE 服务](../palm-bank-life-web/src/main/java/com/life/bank/palm/web/sse/SseEmitterService.java) 处理断线、超时、旧连接替换和上游请求取消。

[昨日说明](../palm-bank-life-web/src/main/java/com/life/bank/palm/web/sse/DailyReconciliationPromptBuilder.java) 由后端计算金额、笔数与净额，仅把汇总交给模型解释，不提交卡号、手机号或原始备注。比“接一个模型聊天接口”更有业务依据，但目前不是 RAG、Agent 或跨实例推送平台。

### 可恢复热榜及社区交互

[热帖排行](../palm-bank-life-service/src/main/java/com/life/bank/palm/service/community/HotPostRankingService.java) 有加权日榜/自然周榜、事务提交后更新、MySQL 热度事件重放和 Redis 故障后的普通列表降级；这是派生数据可重建的设计。原子替换榜单不意味着回放期间的并发事件绝不丢展示增量，若做大规模实时排行，还需水位/并发重建方案。

本项目已有真实评论、回复、分页与本人删除交互。对方 [博文详情](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/nginx-1.18.0/html/hmdp/blog-detail.html#L86) 的评论区域是静态示例循环，评论服务也只是通用 Service 壳，不能当成已交付完整评论回复闭环。

## 7. 认证、测试与工程证据

### 认证不能只看 JWT 字样

HMDP [登录](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/NoteFromVisit/src/main/java/com/sengang/service/impl/UserServiceImpl.java#L54) 生成验证码、放 Redis、输出日志，未见真实短信供应商调用。[RefreshInterceptor](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/NoteFromVisit/src/main/java/com/sengang/interceptor/RefreshInterceptor.java#L42) 的 JWT 解析被注释，实际用完整 token 查 Redis Hash 并续期，不能称为已完成无状态 JWT 鉴权。

本项目 [认证服务](../palm-bank-life-service/src/main/java/com/life/bank/palm/service/user/UserLoginService.java) 使用 BCrypt、安全随机 token、数据库校验和旧密码兼容升级，不必为追逐 JWT 改掉可撤销会话。当前认证请求依赖数据库查询，若高并发需测量后考虑缓存，并同时解决登出/改密失效一致性。

本项目短信由用户决定暂缓，手机号尚未验证归属，匿名找回密码关闭。对方面试演示验证码也不能替代真实短信上线；公开上线前必须恢复所有权校验与防滥用，见 [暂缓记录](deferred-sms-verification.md)。

### 测试质量与范围

HMDP 完整后端的 [test.java](https://github.com/Vanzaseses/hmdp/blob/25189fc1230557fd694100013748c880bcfee01b/NoteFromVisit/src/test/java/com/sengang/test.java) 有 ID 输出、文件路径生成、GEO 导入与 HyperLogLog 演示，未见对重复购买、超卖、发送失败、缓存锁生命周期的业务断言。它们更像实验/准备脚本，不能算同等的回归保障。

本次只读复核本地 Surefire XML，已有报告共 90 项测试，失败/异常/跳过为 0，最新时间为 2026-10-01 09:29:38；没有重新执行本轮测试。这些包括单元、Mock、EmbeddedKafka 和显式启用的 3 项 MySQL 看板测试。部分真实 Redis/MySQL 测试组未启用，在 XML 中为 0 项，不可把 90 项全称作真实中间件集成测试。

同日后续修复阶段已重新运行：定向 35 项、常规全量 `package` 112 项均通过；新增 25 项，但本轮未启用此前的 3 项 MySQL 看板测试，其他真实 Redis/MySQL 专项也未启用。上述 90 项为比较时历史快照，当前结果与范围见修复验收记录，不能混成全部真实环境覆盖。

[Kafka 测试](../palm-bank-life-web/src/test/java/com/life/bank/palm/web/config/BenefitKafkaIntegrationTest.java) 有重试后 DLT 与消费者停止期间积压断言。前端 验收脚本（前端仓库：`scripts/acceptance-smoke.cjs`） 是真实 Chrome 配模拟 API 的契约测试，不是全部真实服务端端到端测试。

[P5 压测报告](p5-performance-report.md) 的 500 并发、5504.18 次/秒、P95 164ms 是 2026-09-27 本机热缓存活动详情结果，不是整个项目吞吐量；1000 用户抢 100 份验证库存一致性。这轮未重跑，且没有 HMDP 同环境数据，不能算出“比它快几倍”。

工程方面，本项目 Vue 3/TypeScript、有构建类型检查和前端验收脚本，维护链路比页面内联 JS 更明确；四模块仍是模块化单体，不是微服务。当前双方都是较早的 Spring Boot 2.x 基线，版本号高低不直接证明安全，上线前需专门评估维护状态与升级兼容性。本项目路由同步加载、已有大 chunk 警告，尚有前端加载优化空间。

## 8. 如何补齐，且保持优势

以下为后续路线；阶段一的前两项已完成，其他条目仍为建议，应分阶段评估与独立验收，不改变已冻结的 V1 范围。

### 阶段一：先补正确性和边界测试

- 已完成：修复活动缓存等待单位错误；补持续持锁、重试耗尽、轮询期间缓存完成和中断清理测试。
- 已完成：严格校验同请求号的交易内容，原请求相同则幂等返回，金额/收款方/渠道等冲突则拒绝；不修改模拟支付定位。
- 补真正跨 Redis + Kafka + MySQL 的故障场景证据；不能仅用 Mock 验证事务或把已成功的 90 项当作所有边界覆盖。

### 阶段二：改善现有业务扩展性与恢复运维

- [看板刷新](../palm-bank-life-service/src/main/java/com/life/bank/palm/service/trade/TradeBoardTaskService.java) 当前加载本人全历史并事务替换快照。数据变大应先明确统计窗口、按时间/用户设计 SQL 聚合和索引、按需刷新；需总历史统计时另建可核对聚合，不直接删掉历史口径。
- 流水列表与转账用户查询完善分页；用 EXPLAIN 和数据量测试证明效果，不先上分库分表或 ES。
- 整理超时 PROCESSING、DLT 的核对/受控重放/库存补偿流程；严格跨组件恢复需求应重新设计可持久化领取意图与补发，不是单加一张 Outbox 表就使 Redis 预扣原子化。Outbox 当前为 V1 非目标，只能作为获准的后续范围。
- 补可重复运行的 CI 与隔离环境流程，记录请求延迟、缓存回源、Kafka lag、DLT 和连接数；保留原始压测证据。容器化是可选交付方式，不强制用户现在下载新软件。
- 前端按路由拆包，再验证实际首屏体积和交互；不能只是提高 chunk 告警阈值。

### 阶段三：补最有业务价值的 HMDP 优势

- 已获准完成实现及自动化：社区关注、取关、共同关注和关注时间线。本地迁移、新版后端启动及两组用户真实账号功能复验已通过。
- MySQL 关系复合主键及当前人行锁、内容寻址 Set、持久作者版本 ZSet，Redis 故障数据库回源。
- 采用拉取模型而非对方的粉丝收件箱推模型：发帖不扇出，读取随关注数增长，默认上限 200。两者取舍不同，不声称复制了对方全部推送架构或生产级容量。
- `(时间,ID)` 严格游标，固定宽度词典序保留大 ID 精度；测试同时间多页、新增水位、删除、旧索引外历史及缓存丢失。首屏水位不是跨请求 MVCC 快照。
- 保留现有热帖榜；当前全量 144 项含 7 项真实 Redis 社交测试、前端两套模拟 API 交互回归通过，不能称全部真实 MySQL/后端端到端场景已覆盖。
- V1.2 页面核对曾发现浏览量只展示累计值、未上报/去重；用户随后批准的 V1.3 补齐见 `v1.3-community-view-delivery.md`。2026-10-02 本机迁移/启动及原 1 秒口径六项用户实机测试通过，最终 5 秒版本的自动化、打包/启动、策略核验及两项用户时长边界复验也已通过，受控演示验收收口。有效浏览累计不是 UV 或生产级风控，社交扩展不意味着全部公开上线门槛已满足。

### 独立上线门槛

公开上线前恢复短信归属校验与限流，完成 HTTPS、反向代理/SSE 超时、安全配置、主机网络隔离、备份恢复和目标环境容量验证。多实例 SSE、集群高可用、双录账本、RAG 与微服务不因本次比较自动成为必须新增功能。

## 9. 面试定位

建议将“AI 云账户与权益服务平台（个人项目/模拟资金业务）”作为主项目，能讲深以下三条线：

1. 热点领取：限流 → Redis 原子资格/库存 → 可靠投递 → 事务幂等发放 → 状态查询与失败恢复边界。
2. 模拟交易：金额精度 → 两账户并发与锁顺序 → 条件更新与唯一请求号 → 事务回滚 → 可重算收支快照。
3. 受控 AI：配额条件扣减 → SSE 生命周期与上游取消 → 后端确定性计算 → 最小化数据输出。

这些足以支撑有深度的项目讨论，但“项目能讲”不等于“大厂面试必过”。关键是本人能够解释、复现和修改代码，回答崩溃窗口、重复请求、事务边界、测试覆盖、量化证据与设计取舍；同时仍需 Java、并发、JVM、SQL、网络和算法基础。

保留差异化和真实证据，先修实现缺口再扩业务；不要照抄技术清单，也不要宣传真实支付、Exactly Once、集群高可用或金融级系统。
