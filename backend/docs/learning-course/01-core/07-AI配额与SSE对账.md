# 第 7 章：AI 入口的额度和流式生命周期

学习导航：[课程总目录](../README.md) · [本组目录](README.md) · [上一章](06-Kafka发放与失败恢复.md) · [下一章](08-热榜与有效浏览.md)

时间：6 小时。目标：讲清业务集成，不把调用模型包装成 RAG 或复杂智能体。

## 1. 核心入口

- [SseEmitterController](../../../palm-bank-life-web/src/main/java/com/life/bank/palm/web/controller/sse/SseEmitterController.java)
- [SseEmitterService](../../../palm-bank-life-web/src/main/java/com/life/bank/palm/web/sse/SseEmitterService.java)
- [BenefitEntitlementService](../../../palm-bank-life-service/src/main/java/com/life/bank/palm/service/benefit/BenefitEntitlementService.java)
- [UserAiEntitlementMapper.xml](../../../palm-bank-life-dao/src/main/resources/mapper/UserAiEntitlementMapper.xml)
- [DailyReconciliationPromptBuilder](../../../palm-bank-life-web/src/main/java/com/life/bank/palm/web/sse/DailyReconciliationPromptBuilder.java)
- SseView.vue（前端仓库：`src/views/Sse/SseView.vue`）

## 2. 两条 HTTP 通道

GET connect 建立服务器到浏览器的事件流；POST send-question 提交消息；POST daily-reconciliation 触发昨日对账说明。连接成功不等于问题已经发送，提交成功也不等于已经生成完整回答。

服务端按用户保存当前连接并管理上游 EventSource。断开、完成、异常和替换连接都需要释放资源；旧连接回调不应误删新连接。它是单实例内存连接管理，不是跨实例共享路由，也没有数据库聊天历史系统。

只用一个“loading=false”处理全部退出路径容易留下空占位、旧回答或迟到更新；读前端时把提交状态与事件流生命周期分开。

## 3. 配额的真正并发防线

假设剩 1 次，两次请求同时查询都看到剩余 1。安全扣减靠带 used_quota < total_quota、有效状态等条件的 UPDATE，并检查影响行数，而不是依靠之前查到的余额。

version 字段虽然自增，当前扣减并不是 WHERE version=:oldVersion 的版本号 CAS，不应称为“基于版本字段的乐观锁”。准确描述是“数据库条件更新防止额度超扣”。

当前入口按调用先扣一次，再开始模型流式请求；不是按 token 数结算。上游失败后的计费规则必须以实现为准，不要自行承诺“失败自动退额度”。未来若设计退款，应有消费流水／调用 ID／幂等补偿，而非随便减回 used_quota。

## 4. 本轮 R1：校验必须发生在扣额之前

列表非空不代表每条消息合法。旧实现允许 [null] 或空白 content 进入扣额；现已修复。前端不允许空输入仍然不能替代后端校验。

当前顺序为身份与连接检查 → 校验并复制消息 → API Key 存在性检查 → 扣额 → 上游调用。最多 32 条、每条 8000 个 Unicode 码点、总计 32000 个码点；内容不能空白，角色只允许 user/assistant/system。保留 system 兼容已有契约及内部对账，不把角色校验夸大成提示词注入防护。非空白内容不做 trim 改写。

练习：先自行写 6 条输入断言：空列表、null 元素、空白 content、未知 role、超长内容、合法 user 内容；再对照 AiMessageValidationTest 的 22 项回归。前五条应不调用 quota 与上游，最后一条正常调用；补充恰好上限、emoji 码点与真实对账提示词的边界。

完整“旧现象—最小复现—修复—实机证据”见 [案例 A1](../bug-cases/01-输入校验与会话.md#a1列表非空但非法-ai-消息仍然扣额)。本地非法输入不计费与已开始调用后上游失败不退款，是两个不同的规则，学习时不要合并。

## 5. 对账为什么不让模型算账

后端从昨日内部流水确定性计算收入、支出、净额和渠道汇总，再给模型生成文字解释。提示词不包含用户 ID、卡号、原始备注。

例如充值 1.00、提现 0.40，后端得出收入 1.00、支出 0.40、净额 0.60；模型负责解释，不能成为余额真相来源。历史提现流水字段有特定约定，汇总按交易类型判断方向，不能只看付款人/收款人列名猜测。

这里没有导入真实微信／支付宝账单，因此不是第三方账实核验。提示词约束也不能数学上保证模型永不改写数值；若要求强保证，确定性数字应直接展示，生成说明单独标注。

### 顺着对账再看收支看板

[TradeBoardTaskService](../../../palm-bank-life-service/src/main/java/com/life/bank/palm/service/trade/TradeBoardTaskService.java) 与 [TradeBoardSnapshot](../../../palm-bank-life-service/src/main/java/com/life/bank/palm/service/trade/TradeBoardSnapshot.java) 提供另一种“事实 → 派生结果”的例子：

- 事实是 trade_record；trade_board 是可重复生成的用户汇总快照，不是另一份应当独立修改的账。
- 刷新时锁定当前用户行，在数据库事务中构建并替换该用户快照。替换失败要保留原一致状态，不能删完旧汇总就让异常被吞掉。
- 日/月序列各有七个日期标签，并补零；应先合并同一天的各渠道，再输出七期，不能把七条渠道记录误当成七天。
- 昨日 AI 对账查询与看板快照刷新是不同用途的路径，不能仅凭“看板显示正常”认定昨日查询也正确。

现在刷新会加载该用户的相关全部流水，定时任务遍历用户。演示规模容易理解，但随历史数据增长会变重；将来可讨论索引、分段聚合和增量快照，同时补充迟到/撤销流水的修正方案。此处不是已落地的增量汇总系统。

## 6. 练习与验收

第一天：画完整生命周期，标出“何时扣额”“何时调用模型”“断开取消谁”“哪些状态留在 JVM”。读 SseEmitterQuotaTest，解释已有用例为什么没挡住 R1。

第二天：手算三条流水的昨日结果；再检查无流水与异常金额如何计数。运行 labs 的 AI 修复回归，对比保留的旧反例，不使用真实 Key、不调用收费接口。

验收：能说明“额度条件更新的正确性”和“入口计费语义正确性”是两件事；能解释 AI 对账的事实来源与输出可信边界。

