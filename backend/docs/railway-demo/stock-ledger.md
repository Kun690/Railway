# 第二批 · 现场物资台账

## 本机交接单

铁路工作台沿用原 Vue 转账入口 `/transfer`。在 http://127.0.0.1:5173/login 用林舟（13900000501，演示密码 `RailDemo2026!`）登录，点击「物资台账」。选择东线 A 标段可看防护网 A 库，切换 B 标段后可选 B 库防护网或以米计量的钢丝绳。周平（13900000504）在东线有只读库位授权；西线安监专务许川（13900000503）只能查西线获授库位。

| 项目 1 的防护网 | A 库（1101） | B 库（1201） | 项目 |
| --- | ---: | ---: | ---: |
| 期初盘点，平方米 | 100.00 | 20.00 | 120.00 |
| 交接凭据行 DL-AB-001/1 | 发出 12.50 | 收入 12.50 | 内部调拨 1 笔 |
| 提交后丢弃响应、同 Token 重试后结存 | 87.50 | 32.50 | 120.00 |

首次实测流水号为 `960534924098904064`。在「出入库流水」可以输入该号查单，或用类型、日期和可见库位筛选。数据库保留两条独立期初事实，`kind='TRANSFER'` 的流水恰好一张。看板选「项目同规格合计」可见收入 0.00、发出 0.00、调拨 1 笔和结存 120.00；选择单库可核对两端数量。刷新时间采用北京时间，空期的收发量为零，结存承接上期。

## 数据与权限

结构和样例分别在 `docs/sql/railway-02-stock.sql`、`docs/sql/railway-02-demo.sql`。脚本显式选用 railway_demo，导入一次。核心表是库存对象 rail_stock、事实流水 rail_movement、按日快照 rail_stock_day。rail_depot 表达库位归属，rail_spec 固定规格与单位，rail_depot_grant 表达同一库位可有多个经办人、同一标段可细分不同库位的读写权。库存对象按项目、库位、规格唯一。申请人即使有库位授权，项目成员及相应标段岗位也必须有效。

| 操作 | 授权与持久化规则 |
| --- | --- |
| 查库存、流水、按号详情 | 从 Cookie 会话取账号，按有效标段岗位及库位授权过滤。收发查询一端；能查看调拨任一端的成员可核实该单双方的交接信息。两端都可见时项目列表只计一笔 |
| 到货、退料、现场领用 | 获授可写库位的物资经办人办理；一张单只有一个库存对象。存入归属、单据行、经办人、业务来源、规格、单位、数量及业务时间 |
| 调拨 | 需要项目 can_transfer、两端有效物资岗位及可写库位。两个库存对象不同、项目及规格相同，单位由规格确定。行锁内再次核权，金额精度工具复用于正数量。SQL 用 DECIMAL(18,2)，扣减须满足 quantity ≥ 数量 |
| 查看项目看板 | 只在当前账号可读该项目该规格全部库存对象时返回项目总计。部分授权的人员可查各自库位；规格、单位逐项统计 |

铁路接口位于 `/palm/bank/rail/projects/{project}` 下。

| 方法与路径 | 输入或返回 |
| --- | --- |
| GET /stocks | 授权库存、规格、单位、结存、写入与调拨能力 |
| GET /stock-token | 当前项目、经办人域内的操作号，浏览器使用十进制字符串 |
| POST /stock-movements | token、kind、fromId、toId、specId、quantity、source、documentLine；返回持久化流水 |
| GET /stock-movements | 可选 stock、kind、start、end、page、size；日期含首尾，返回权限过滤后的行及总数 |
| GET /stock-movements/{requestNo} | 查询授权流水，服务端验证所属项目和可见端点 |
| GET /stock-board | spec 必填，可选 stock；返回实际快照时间、近七日、近七月和全期收发、调拨笔数、结存 |
| POST /stock-board/refresh | 在事务中重建当前项目快照；页面与定时刷新共用该服务 |

## 从原代码到铁路链路

- 原 TradeServiceReconciliationService 中的雪花候选号、RBucket.trySet 五分钟取号、排序锁、事务提交后 compareAndSet 和完成后逆序解锁提取到 TradeCoordination。原资金入口保持原 Redis 键，铁路键使用 rail:stock 域，Token 按项目和经办人隔离，锁按库存行 ID 隔离。
- RailStockService 在写入前后核对会话、两端操作权及幂等内容。锁前先查已提交流水，锁内按库存对象升序获取 MySQL 行锁，使用 READ COMMITTED 再查事实，随后条件扣减、入账、插流水。发生数据库唯一键竞争时先回滚当前事务，再在新读视图核对获胜流水。两端库位、规格、数量、类型、来源、凭据、经办人和项目必须一致。
- 请求号全局唯一，凭据行号项目内唯一。相同请求号、相同内容返回原流水；同号改参、换 Token 重录同一交接凭据都返回业务冲突。客户端收到结果前在当前标签页 sessionStorage 保留原请求，按账号、项目、库存对象隔离，刷新后仍可重试。明确拒绝后可重新填写。
- RailStockMapper.xml 使用原 Mapper 的条件更新和条件分页方式，流水写入当时的规格、单位、库位名称和经办人。看板沿用 TradeBoardTaskService 的事务替换与调度方式，按项目锁串行重建稀疏日快照。StockReport 和原 TradeBoardSnapshot 共用七期日历。单库计入调入调出，项目统计剔除内部收发，并以调出端计一次。
- Vue 复用 TransferView、第一批的范围选择及原 ECharts BarChart；物资请求、单据表单与流水查询使用铁路契约。铁路模式由白名单开放本批 Controller，默认账户模式沿用原页面与交易入口。

## 2026-12-10 验收记录

| 验收范围 | 实测结果 |
| --- | --- |
| 真实 MySQL 与 Redis、浏览器提交重试 | 后端提交成功后丢弃首个响应。刷新页面，浏览器保留原参数和原 Token。数据库回查 1 张调拨流水，A 库 87.50、B 库 32.50、项目合计 120.00 平方米 |
| 四模块 Maven | 213 项通过，包括原账户交易回归、雪花号序列耗尽与回拨、跨年七日七月和快照替换失败回滚。日志为后端 `target/rail-stock-maven.log` |
| 显式 Redis 专项 | 3 项通过。复用 Token 保持原 TTL，真实过期后取得新号，旧 Token 的清理保留已替换的值。日志为后端 `target/rail-stock-redis.log` |
| 独立项目并发与故障 | 两个经办人并发领用，余额只足够一笔时仅一笔成功。双向调拨、同号 12 次并发、源或目标权限撤销、不同库存行争用同号或同凭据、超出锁租期重试均按预期收敛。接收端超出容量时已执行的扣减回滚，原 Token 可再用。日志为后端 `target/rail-stock-concurrency.log` |
| 前端 | 类型检查、原模式及铁路构建通过。原 test:acceptance、test:boundaries，首批 test:railway，第二批 test:rail-stock 均通过。两种构建均有 Vite 的主包体积提示 |

## 复验

从后端根目录运行 Maven 四模块构建，沿用首批的 RAIL_IT_PORT、RAIL_DB_PASSWORD 和 RAIL_DB_USERNAME。StockReportTest 的测试日为 1 月 2 日，覆盖跨年、窗口外期初和流水、空期承接及项目内部调拨去重。StockRequestNumberTest 验证同毫秒序列耗尽和时钟回拨。StockBoardRollbackMySqlTest 在专用项目注入快照替换失败，核对旧日行及时间戳。

后端运行后，在后端根目录设置 RAIL_DB_PORT 和 RAIL_DB_PASSWORD，运行：

```powershell
node docs/railway-demo/test-stock-concurrency.cjs
```

脚本用随机项目与专属库位执行实测，结束时清理该项目数据。覆盖 32 并发取号、两人从 10.00 各领 8.00、反向调拨、12 次同 Token 并发、双边回滚、超出 10 秒租期后重试、锁等待超时、不同库位竞争同一请求号或凭据、撤销一端权限、跨规格、跨项目、详情隔离及重复刷新。原 TradeTokenRedisIntegrationTest 支持显式指定 it.redis.address，在 Redis DB15 使用独立键检查 TTL 以及旧值清理。

从前端根目录运行以下命令构建铁路工作台。使用首批相同的 Playwright 和 Chrome 环境变量。

```powershell
npm.cmd run type-check
npm.cmd run build-only -- --mode railway --outDir target/rail-dist
npm.cmd run preview -- --mode railway --outDir target/rail-dist --host 127.0.0.1 --port 5173 --strictPort
```

在另一终端运行 `npm.cmd run test:rail-stock`。初次运行会通过网络代理读取真实后端提交结果，再中断返回浏览器的响应。页面重载后用原 Token 与原参数提交，断言流水号、流水数、两端结存和项目七期看板。再次运行会读取已提交的演示单并验证重试。页面证据写到前端 `target/acceptance/rail-stock-board.png`。

独立查库可用以下查询：

```sql
SELECT id, quantity FROM railway_demo.rail_stock
WHERE project_id=1 AND spec_id=1 ORDER BY id;
SELECT COUNT(*) AS transfers, SUM(quantity) AS transferred FROM railway_demo.rail_movement
WHERE project_id=1 AND kind='TRANSFER' AND spec_id=1;
SELECT SUM(quantity) AS closing FROM railway_demo.rail_stock WHERE project_id=1 AND spec_id=1;
```

本批的数据库与锁竞争在单应用实例验证。后续采用铁路专用的 Redis 原子机器号登记，双实例和铁路读取压测见[前四批联合验收](core-acceptance.md)。
