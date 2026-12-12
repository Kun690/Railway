# 项目文档总索引

整理日期：2026-10-16。这里负责“找资料”；系统学习只需从 [课程总目录](learning-course/README.md) 开始，不必把本目录所有文档都读一遍。

## 1. 按你现在要做的事进入

- **规划铁路场景改造**：[铁路施工现场协同管理系统增量改造核心方案](railway-adaptation-core-plan.md) 汇总现有功能、技术、49 个业务接口与对应的铁路规则、复用位置和验收条件。
- **开始学习／接着学**：[分节教材与日程](learning-course/README.md) → 当天章节 → 相关案例与练习。
- **确认当前学的是哪一版**：[学习版本记录](learning-course/CHANGELOG.md)。已完成、待验证、历史状态分开看。
- **把项目运行起来**：[本地启动说明](local-startup.md)。已安装的环境只做日常启停，不重新跑迁移步骤。
- **查业务规则／实现方案**：[需求规格](ai-cloud-account-requirements.md) / [技术设计](ai-cloud-account-technical-design.md)。
- **复盘 bug**：[分类故障案例](learning-course/bug-cases/README.md)，需要证据时再点进原始记录。
- **准备讲项目**：[面试演练](learning-course/03-practice/12-面试讲解与综合演练.md) / [简历描述边界](project-resume-description.md)。

## 2. 教材集中放在 learning-course

- [00-guide：学习导览](learning-course/00-guide/README.md)：当前工程状态、源码定位与参考资料。
- [01-core：业务主线](learning-course/01-core/README.md)：架构、登录、交易、缓存、领取、Kafka、AI、社区、前端联调。
- [02-engineering：工程实践](learning-course/02-engineering/README.md)：测试、交付证据和 Linux Kafka 启停排障。
- [03-practice：面试与习题](learning-course/03-practice/README.md)：综合演练、参考答案及自评。
- [bug-cases：分类案例](learning-course/bug-cases/README.md)：输入/会话、并发/事务、Kafka/WSL、构建/证据。
- [labs：隔离实验](learning-course/labs/README.md)：实验说明及对应代码；先读安全边界再执行。

根目录保留课程总目录和版本记录，各分组有独立入口。章节编号没有改变，不因分类再复制一份教材。

## 3. 当前规则与运行参考：按需查阅

- [需求规格](ai-cloud-account-requirements.md)：当前业务范围与验收口径。
- [技术设计](ai-cloud-account-technical-design.md)：接口、状态、存储和并发机制。
- [系统架构](project-architecture.md)：模块、组件与运行拓扑。
- [运行配置与数据字典](operations-reference.md)：配置、数据及运行约定。
- [本地启动说明](local-startup.md)：当前机器日常使用的命令入口。
- [短信验证码暂缓说明](deferred-sms-verification.md)：演示范围与公开上线前置条件。
- [简历与面试描述](project-resume-description.md)：能讲的能力与不能夸大的结论。
- [项目标识与资源维护](project-branding.md)：lkl 维护者信息、无推广展示、本地默认头像与兼容边界。

遇到文档和源码不一致，要核对适用日期、实际代码和验证证据；不能照旧快照改回已修复行为，也不能将当前缺陷直接改写成需求。

## 4. 工具与实操目录：路径保持不变

- [SQL 脚本目录](sql/)：建表、迁移、隔离压测准备与校验。不是学习目录，不要把其中所有 SQL 按文件名批量执行；新环境按设计及迁移说明操作，本机已完成的迁移不重复执行。
- [JMeter 使用说明](jmeter/README.md) / [P5 压测指南](p5-performance-test-guide.md)：先确认隔离数据、场景、停止条件与清理方式，不直接对演示活动压测。
- [实机回归说明](testing/README.md)：真实组件专项和测试辅助程序的边界；不是单元测试全过就应无条件执行的脚本合集。
- [Kafka 迁移记录与脚本导航](kafka/wsl-migration.md)：记录安装、恢复、排障和验收过程。日常启停回到 [本地启动说明](local-startup.md)，不要从迁移第 1 步重做。

`sql/`、`jmeter/`、`testing/`、`kafka/` 和教材中的 `labs/` 原位置不变，避免已有脚本、启动命令和取证路径失效。

## 5. 历史交付与分析：用于溯源，不是当前操作清单

这些文件保留当时的测试数字、故障与待办。先读页首日期和后续说明，不将其当作当前所有缺陷已消失的证明。

- [V1.1 功能补齐与验收](v1-delivery-acceptance.md)
- [V1.2 关注关系与信息流](v1.2-community-delivery.md)
- [V1.3 有效浏览](v1.3-community-view-delivery.md)
- [10 月 1 日正确性修复](correctness-fixes-2026-10-01.md)
- [10 月 2 日边界修复](boundary-fixes-2026-10-02.md)
- [10 月 2 日代码清理](code-cleanup-2026-10-02.md)
- [10 月 2 日学习与代码评估](learning-and-code-review-2026-10-02.md)
- [10 月 2 日交付核查](project-closure-audit-2026-10-02.md)
- [10 月 16 日边界修复与实机证据](boundary-fixes-2026-10-16.md)
- [Kafka WSL 迁移与后续验收](kafka/wsl-migration.md)
- [P5 历史实测报告](p5-performance-report.md)：不代表迁移后重新跑过相同压测。
- [黑马点评源码对比](hmdp-source-comparison.md)：比较时的分析资料，不是今日能力的自动更新清单。

本次没有挪动这些原始记录，以保留旧路径和证据引用。教材中的归纳只链接它们，不复制成多个需要同步维护的版本。

## 6. 对外分享资料

优先提供项目 README、需求与设计、教材总目录和脱敏演示截图。启动与迁移记录保留参考环境路径，不是跨机器直接复制的部署参数。源码导航采用仓库相对链接；跨仓库资料标明所属仓库及内部路径。

不要直接压缩整个工作目录：排除 `.env`、运行日志、数据库／Kafka 备份、测试账户或 Cookie、`node_modules` 和本地 `target`。发布前检查 Git 已跟踪文件；忽略规则不会自动移除历史上已经跟踪的构建产物。真实故障案例、功能限制与测试证据应保留，不将受控演示改写成生产上线结论。
