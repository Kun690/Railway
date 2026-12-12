# AI 云账户系统 · lkl

维护者：lkl。用于 Java 后端工程学习与面试演示，在既有项目基础上持续维护和扩展，不接入真实支付。

## 从哪里开始

- [分节教材与 33 天／99 小时学习路线](docs/learning-course/README.md)：按每天约 3 小时安排，覆盖业务主线、工程实践、故障案例和面试演练。
- [项目文档总索引](docs/README.md)：集中查找需求、设计、运行说明和历史验收。
- [本地启动说明](docs/local-startup.md)：当前机器的启动顺序与运行命令。
- [学习版本记录](docs/learning-course/CHANGELOG.md)：区分当前实现、历史快照与待验证事项。
- [项目标识与资源维护约定](docs/project-branding.md)：维护者名称、默认头像、资源清理及生效边界。

## 当前功能与技术主线

- 账户：注册登录、资料维护、改密与会话边界。
- 模拟交易：充值、提现、转账，金额精度、事务、条件扣款和请求幂等。
- AI 权益：活动缓存、Redis Lua 原子预扣、Kafka 异步发放、数据库去重与状态查询。
- AI 对话与对账说明：配额控制、SSE 流式响应、确定性汇总后生成说明。
- 社区：发帖、互动、评论回复、热榜、关注关系、共同关注和滚动信息流。
- 有效浏览：正文可见停留 5 秒，登录用户同一帖子按日去重，作者自览不计数。

这是模块化单体应用，不是生产银行支付系统；限量领取、缓存、消息等机制均有明确的失败边界。

## 运行与部署边界

Windows 后端／IDEA 使用 Java 8；Kafka Broker 在 WSL2 Ubuntu 中独立使用 Java 17。MySQL、Redis、前端及后端的启动与配置以 [本地启动说明](docs/local-startup.md) 为准，不因为阅读旧迁移记录而重复安装或 format。

本机已完成 V1.2 关注关系和 V1.3 有效浏览迁移；新环境应先备份，再按 [技术设计](docs/ai-cloud-account-technical-design.md) 与对应交付说明准备数据库，不能将全部 SQL 不加区分地执行。

短信验证码暂缓，详见 [暂缓接入说明](docs/deferred-sms-verification.md)。公开上线仍需单独完成安全、配置、监控与恢复验收。历史测试通过不等于全部代码无缺陷，也不代表所有上线条件已满足。

## 设计与证据

- [需求规格](docs/ai-cloud-account-requirements.md) / [技术设计](docs/ai-cloud-account-technical-design.md)
- [系统架构](docs/project-architecture.md) / [运行配置与数据字典](docs/operations-reference.md)
- [V1.1 功能补齐](docs/v1-delivery-acceptance.md) / [V1.2 关注与信息流](docs/v1.2-community-delivery.md) / [V1.3 有效浏览](docs/v1.3-community-view-delivery.md)
- [10 月 16 日边界修复与实机证据](docs/boundary-fixes-2026-10-16.md) / [Kafka Linux 迁移记录](docs/kafka/wsl-migration.md)
- [P5 压测复现指南](docs/p5-performance-test-guide.md) / [P5 历史报告](docs/p5-performance-report.md)
- [经典故障案例](docs/learning-course/bug-cases/README.md) / [简历与面试描述](docs/project-resume-description.md)

## 维护说明

项目展示和维护者名称统一使用 lkl。第三方依赖自带的许可证及必要版权声明保持原样。请勿提交密码、API Key、Cookie 或含真实账户信息的截图。
