# 03 Kafka 与 WSL：应用没改，环境也能让链路中断

学习导航：[案例目录](README.md) · [课程总目录](../README.md) · [面试与习题](../03-practice/README.md)

操作教材在 [第 15 章](../02-engineering/15-Kafka的Linux运行与排障.md)，这里专门练故障推理；不要再执行安装、format、删除原目录或强制停止 Broker。

## C1：Kafka 启动后，保留期清理旧索引时退出

**状态：2026-10-16 隔离复现，迁移 Linux 工作副本后原清理路径实测通过。不是修改 Kafka 上游源码。**

现象：旧日志索引重命名为 `.index.deleted` 时发生 Windows FileSystemException，日志目录被标记失败，Broker 退出。再次启动可能短暂 STARTED，等清理任务运行又失败；消费者持续重连是后果，不是根因。

证据链：

1. 只读检查排除残留第二个 Broker；没有据“文件被使用”就猜测某个杀毒软件或用户编辑器。
2. 用当前 Kafka 安装的真实 OffsetIndex 创建独立临时 1KB 索引，映射未释放时 rename 失败，释放后立即成功。实验不碰业务数据；[WindowsIndexRenameProbe](../../kafka/WindowsIndexRenameProbe.java) 只清理自己创建的文件。
3. 对照 Kafka 3.9.1 [AbstractIndex](https://github.com/apache/kafka/blob/3.9.1/storage/src/main/java/org/apache/kafka/storage/internals/log/AbstractIndex.java) 与 [LogSegment](https://github.com/apache/kafka/blob/3.9.1/storage/src/main/java/org/apache/kafka/storage/internals/log/LogSegment.java)：日志段改后缀会走索引移动，不能假设当时已释放所有映射。实现和本机实验共同支持判断，不代表排除了系统所有第三方钩子。
4. 先对停机数据/配置做离线备份及 SHA-256 校验，再复制到 WSL ext4 工作目录；保留原身份，不重新建集群。
5. 沿用原 7 天保留期，实际记录旧段 `.log.deleted/.index.deleted/.timeindex.deleted` 回收成功，再用独立短保留期 topic 验证；最后干净重启及业务验收。

为什么选 Linux：既解决本机复现的文件语义冲突，又符合 Kafka 常用部署方式；但 WSL 只是本地开发运行环境，单 Broker 仍没有高可用。不是把路径改成 `/mnt/d`，也不是升级 Java 就证明修好了映射问题。原失败日志、备份和分步证据见 [迁移记录](../../kafka/wsl-migration.md)、[修复记录 §4](../../boundary-fixes-2026-10-16.md)。

不能做的“修复”：删光旧数据、禁用保留策略、关闭安全软件、盲目增加权限。这些要么破坏证据/数据，要么只是推迟触发，没有证明原清理路径恢复。

90 秒表达：我先关联清理时机与退出日志，再用独立索引复现；在已校验备份的副本上迁入 Linux 原生文件系统，保持策略不变，最后验证实际清理和权益到账。不要说“我解决了 Kafka 所有 Windows bug”。

## C2：Linux 查询成功，Windows 后端却连不上

**状态：本机已定位并适配；2026-10-16。**

首次 Linux 启动后，其内部 Kafka 查询成功，但 Windows 没有 9092 的 localhost 转发监听。Java 监听的是 IPv6 映射形式 `[::ffff:127.0.0.1]`；仅给 Kafka JVM 添加 `-Djava.net.preferIPv4Stack=true` 后出现 IPv4 监听和 Windows wslrelay，双向消息校验及后端新成员入组通过。

诊断顺序：Linux 服务 → Linux 监听地址族 → Windows TCP → Kafka 元数据/通告地址 → 新消费者入组 → 业务消息。第一次看到的消费组成员可能只是持久化旧记录，等待心跳过期前不能当成已重连证据。

这是本机现象与验证后的适配，不能推广为“所有 NAT 必须关 IPv6”。没有切换全局网络模式、关闭防火墙或对公网监听。WSL 代理警告与 Kafka 是否可用也要分开验证。网络原理及日常命令见第 15 章，实际参数已封装到 [manage-wsl-kafka.sh](../../kafka/manage-wsl-kafka.sh)。

练习：TCP 9092 通了为什么仍可能无法生产？答案应涉及 bootstrap 获取元数据、通告地址的可达性，以及授权/协议/主题状态，而非只说“端口开放了就行”。

## C3：正常停止被服务管理器标成失败

**状态：服务退出码适配已完成；2026-10-16。**

本机 SIGTERM 正常停止时 JVM 返回 143，首轮临时 systemd 单元记为失败，但 Broker 日志显示正常关闭。不能只看 failed 就认定 Kafka 又发生日志目录故障，也不能反过来忽略所有非零退出。

处理：核对退出信号、关闭日志和端口释放，再在本机启动脚本中设置 `SuccessExitStatus=143`；保留 `Restart=no`，不以自动重启隐藏崩溃。该设置仅接受已解释的正常退出码，不把任意退出码都视为成功。`SendSIGKILL=no` 也不意味着一定能顺利停止，超时仍须检查现场。

相关小坑：删除独立测试 topic 后目录仍异步回收，过早重启出现临时空段索引重建 ERROR。等真实回收完成再干净重启，才记录该启动段零 ERROR/FATAL；旧错误原样保留。验证依据是时间边界和对象归属，不是把日志文件清空。

练习：写出一次健康报告至少应包含的字段：检查时间、启动边界、PID/重启次数、协议结果、业务结果和未覆盖范围。PID 是一次观察值，不是固定配置。
