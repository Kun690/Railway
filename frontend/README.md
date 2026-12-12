# AI 云账户系统前端 · lkl

维护者：lkl。基于 Vue 3、TypeScript、Vite、Pinia 和 Element Plus，配合后端完成受控学习与面试演示，不连接真实支付渠道。

## 学习入口

教材统一维护在后端工程，避免前后端各保留一套过时课程：

- 课程总目录（后端仓库：`docs/learning-course/README.md`）
- 前端状态与联调（后端仓库：`docs/learning-course/01-core/10-前端状态与联调.md`）
- 项目文档总索引（后端仓库：`docs/README.md`）
- 完整本地启动说明（后端仓库：`docs/local-startup.md`）
- 项目标识与资源维护约定（后端仓库：`docs/project-branding.md`）

跨仓库资料使用“仓库名称 + 仓库内路径”定位，不绑定某台电脑；在后端项目中打开对应文件即可。同一仓库内的文档使用相对链接。

## 本地运行

在前端仓库根目录打开 PowerShell。已安装依赖时直接运行，不必重新安装：

```powershell
npm.cmd run dev -- --host 127.0.0.1
```

按终端实际输出打开本地地址。全新工作区需要先准备已有版本的 Node.js/npm，再执行 `npm.cmd ci` 安装锁定依赖；本次标识整理不升级依赖。

API 默认前缀为 `/palm/bank`，Vite 将 `/palm` 代理到 `http://localhost:8080/`。需要不同 API 地址时配置 `VITE_API_BASE_URL`；开发代理目标见 [vite.config.ts](vite.config.ts)。不要把前端端口和后端监听端口混为一谈。

## 源码怎么读

- 页面从 `src/views` 进入，布局在 `src/components/Layout`。
- 账户和交易使用 `src/api/services/Service.ts`。
- AI 使用 `src/api/ai.ts`，权益使用 `src/api/benefit.ts`，社区扩展使用 `src/api/community.ts`。
- 会话与社交状态在 `src/stores`；迟到响应保护不能因精简页面而删除。
- [头像适配](src/utils/avatar.ts) 与 [本地默认头像](src/assets/default-avatar.svg) 统一处理空头像和旧模板默认头像，不覆写用户数据库资料。
- 不必逐行背诵生成的 API core/models；SSE 连接使用 EventSource GET，不是 JSON POST。

## 构建与验证

```powershell
npm.cmd run build
npm.cmd run test:branding
npm.cmd run test:acceptance
npm.cmd run test:boundaries
npm.cmd run test:social
npm.cmd run test:views
```

先确认 build 成功，再顺序检查每条命令的退出码。四组页面脚本使用隔离模拟 API 与 Playwright/Chrome，不代表真实数据库、Kafka 或模型端到端验收。运行环境参数见后端教材 测试章节（后端仓库：`docs/learning-course/02-engineering/11-测试压测与交付证据.md`）。

`test:branding` 是默认头像及展示适配的离线回归，不连接业务服务。构建失败时修复类型或实现问题，不通过 `@ts-ignore`、跳过类型检查等方式掩盖错误。

## API 生成与部署

`npm.cmd run create-api` 仅从本机 `http://127.0.0.1:8080/palm/bank/v2/api-docs` 读取契约，不再指向旧公网实例。该命令会改写 `src/api`，不是日常启动步骤；生成前保存现有修改，生成后审查差异并回归，不能覆盖手写扩展后直接当作完成。

生产构建产物位于 `dist`。正式部署需要正确的静态资源、前端路由回退、API 代理和 SSE 转发配置，不能把 Vite 开发服务当成公开上线方案。当前项目仍有短信暂缓等上线门槛，详见后端说明。

项目展示和维护者名称统一为 lkl；第三方组件自带的许可证及必要版权声明保持原样。
