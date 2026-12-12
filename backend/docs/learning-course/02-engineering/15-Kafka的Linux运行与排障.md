# 第 15 章：Kafka 为什么放进 Linux，以及怎样安全运行

学习导航：[课程总目录](../README.md) · [本组目录](README.md) · [上一章](../03-practice/12-面试讲解与综合演练.md) · [习题与验收](../03-practice/13-习题参考与验收.md)

时间：约 3 小时，接第 06 章学习。目标不是再安装一遍，而是能解释这次故障、定位目录、正常启停并判断业务是否恢复。安装已完成，本章不包含重新安装步骤。

## 1. 先分清三个边界

**业务进程与中间件进程。** IDEA 启动的后端仍是 Windows Java 8；Kafka 是另一进程，运行在 Ubuntu Java 17。两者通过 Kafka 协议通信，不要求使用同一个 JAVA_HOME。Broker 3.9.1 不代表后端 Maven 客户端也升级到了 3.9.1。

**磁盘位置与文件系统。** `D:\WSL\Ubuntu-24.04\ext4.vhdx` 是装在 D 盘的虚拟磁盘；其中 `/home/unkrail/kafka-runtime/data` 属于 Linux ext4。`/mnt/d/kafka-data` 则访问 Windows 盘，不能仅因路径以 `/` 开头就说已迁入 Linux 原生文件系统。空间放 D 盘与使用 Linux 文件语义可以同时满足。

**启动与健康。** STARTED 只证明当时完成启动。还要看清理任务能否运行、Windows 能否连接、消费者是否新入组、请求是否最终落库。进程状态、网络、协议和业务是四个不同问题。

## 2. 这次真正解决了什么

原生 Windows Kafka 在旧日志保留期清理时，把索引改名为 `.index.deleted` 失败，随后日志目录失效、Broker 退出。独立 1KB OffsetIndex 实验在映射未释放时重现失败，释放后改名成功；没有使用真实 Kafka 数据做破坏性实验。

这支持“本机 Kafka 索引映射与 Windows 文件重命名存在冲突”，不是“确认某个杀毒软件占用”“数据库损坏”或“Java 8 根本不受支持”。Kafka 3.9 官方将 Windows 列为支持较弱的平台；Java 版本说明仍列出 Java 8 与 17。Linux Java 17 是本轮运行选择，不是证明升级 Java 单独修复了故障。[操作系统说明](https://kafka.apache.org/39/operations/hardware-and-os/)、[Java 版本说明](https://kafka.apache.org/39/operations/java-version/)。

迁移后保持原保留策略，实际看到旧日志、索引和时间索引回收，再验证独立短保留期 topic。由此证明本次失败路径在 Linux 工作副本上走通；不推广成“任何 Linux 机器永不发生文件故障”。具体实验与反例见 [运行环境案例](../bug-cases/03-Kafka与WSL运行环境.md)。

## 3. 当前目录：哪些能运行，哪些只能留存

- Kafka 程序：`/home/unkrail/apps/kafka_2.13-3.9.1`。
- 生效配置：`/home/unkrail/kafka-runtime/config/server.properties`。
- 活跃数据：`/home/unkrail/kafka-runtime/data`。
- 运行日志：`/home/unkrail/kafka-runtime/logs/server.log`。
- 原配置参考：`/home/unkrail/kafka-runtime/source-config`，不是生效配置。
- 原 Windows 数据：`D:\kafka-data`，保留、不运行、不清空。
- 离线备份：`D:\kafka-backups\before-wsl-20261016-101907-92f7027a`，不是可反复覆盖的临时目录，更不能直接用作运行目录。

安装包/程序可重新取得，业务数据、集群元数据和消费位点不能用“重新下载 Kafka”代替。完整校验指纹和恢复过程统一看 [迁移记录](../../kafka/wsl-migration.md)，不要在本章维护第二份大清单。

## 4. 日常启动：先认清提示符

在 **PowerShell** 打开 Ubuntu，演示期间保留该会话：

```powershell
wsl -d Ubuntu-24.04 -u unkrail --cd /home/unkrail
```

随后在 **Ubuntu** 中执行（当前已运行时 start 会检查并拒绝重复启动）：

```bash
bash /mnt/c/Users/unkrail/IdeaProjects/bank-post-project-backend/docs/kafka/manage-wsl-kafka.sh start
```

启动请求返回后再独立检查，不只看上一条退出码：

```bash
bash /mnt/c/Users/unkrail/IdeaProjects/bank-post-project-backend/docs/kafka/manage-wsl-kafka.sh status
```

应看到服务 active、有效 Leader/ClusterId。脚本会查询 Kafka 元数据，不只是查询进程。Windows 后端仍连接 `localhost:9092`，不用改 IDEA JDK 或 `.env`。

只在演示结束、确认不影响正在执行的请求时正常停止：

```bash
bash /mnt/c/Users/unkrail/IdeaProjects/bank-post-project-backend/docs/kafka/manage-wsl-kafka.sh stop
```

等待停止完成后再退出 Ubuntu，不在运行时直接 `wsl --shutdown`。脚本是普通用户临时 systemd 服务，没有设置电脑开机自启或自动重启；电脑重启后需重新 start。Microsoft 明确说明 systemd 服务本身不保证 WSL 实例持续存活，因此不能把后台服务等同于开机常驻。[WSL systemd 说明](https://learn.microsoft.com/en-us/windows/wsl/systemd)。

完整启动顺序以 [本地启动说明](../../local-startup.md) 为准。本章命令只适合已经迁移完成的这台机器；不要复制它们替别人初始化集群。

## 5. 只读排障：从哪一层断了开始

### 第一层：服务和文件系统

以下在 Ubuntu 执行，不改数据：

```bash
findmnt -n -o FSTYPE -T /home/unkrail/kafka-runtime/data
systemctl --user show palm-kafka.service -p ActiveState -p MainPID -p NRestarts
ss -lnt '( sport = :9092 or sport = :9093 )'
tail -n 80 /home/unkrail/kafka-runtime/logs/server.log
```

应核对 ext4、当前进程和监听；不要背诵验收时 PID，重启会变化。看日志时间与当前启动边界：历史错误不能抹掉，也不能把清理完成前的旧错误误判为现在仍失败。日志若要分享，先脱敏。

### 第二层：Windows 是否可达

在 PowerShell 执行：

```powershell
Test-NetConnection -ComputerName 127.0.0.1 -Port 9092
```

本机曾出现 Linux 内可用、Windows 不可达：Java 监听 IPv6 映射地址，未形成 Windows localhost 转发。仅 Kafka JVM 增加 `-Djava.net.preferIPv4Stack=true` 后转发和真实收发通过。该参数已封装进脚本，不要再全局关闭 IPv6、开放防火墙或监听所有网卡。

NAT 下 Windows 访问 WSL 的 localhost 与 WSL 访问 Windows 的方向不同。代理的 localhost 警告不是 Kafka 故障证据，是否可用要分别验证。[Microsoft WSL 网络说明](https://learn.microsoft.com/en-us/windows/wsl/networking)。这里的 IPv4 现象来自本机记录，不是该文档保证所有机器都需要此参数。

### 第三层：Kafka 协议和消费者

Ubuntu 中可执行只读查询：

```bash
/home/unkrail/apps/kafka_2.13-3.9.1/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 --describe --group ai-entitlement-issuer
```

TCP 通不等于客户端能使用 Broker 通告地址。查看消费组、分区及位点；有历史持久化成员记录也不等于当前后端已重连，要结合新入组/心跳和实际消费。空分区显示未提交位点 `-` 不必然是故障。`lag=0` 也不能独立证明这次业务存在或成功。

### 第四层：业务事实

关联 eventId，检查 PROCESSING → SUCCESS、唯一领取/权益、额度、Redis/数据库库存和最终消费位点。不要只凭一行“发放成功”判断次数；幂等返回后仍可能打印成功日志，事实表才决定是否重复发放。

本轮同用户 8 并发只受理 1 个、原消息再投递后仍只发一份；用户另确认 4 项页面检查。这是定向链路恢复证据，不是生产容量或所有失败场景验证。

## 6. 为什么备份、恢复、清理不能混在一起

本轮顺序：停止并确认无 Broker → 离线复制数据和配置 → 文件数/大小/SHA-256 校验 → 恢复到独立 ext4 工作副本 → 核对原集群身份 → 启动/清理/网络/业务验收。

恢复已有 KRaft 集群不等于首次建集群，日常绝不执行 storage format 或重新 random-uuid。启动后副本继续写数据、回收过期段，不能继续要求工作目录与离线备份逐字节一致；备份仍保持不动。

删除测试 topic 的元数据成功不意味着物理目录已同步回收。本次在异步回收未完成时重启曾产生临时空段索引重建错误，已保留记录；等待实际回收后干净重启才通过。不要用删除全部 Kafka 数据“修好”日志。

## 7. 一次 3 小时练习

- 45 分钟：用自己的话画出 Windows 后端、WSL Broker、D 盘 VHDX、ext4 数据目录四者关系，解释 Java 8/17 为什么不冲突。
- 45 分钟：读启停脚本，指出普通用户检查、ext4 检查、防重复启动、正常停止和未启用自启动的位置；只跑 status 等只读命令即可。
- 45 分钟：从迁移记录找出“文件备份通过、Linux 启动通过、Windows 连接通过、保留期清理通过、权益到账通过”各自的证据，说明为什么互不替代。
- 45 分钟：练 3 分钟故障讲解，再回答 [Q15](../03-practice/13-习题参考与验收.md#q15linux-kafka-运行边界)。不要为了演示重现故障而重启原生 Windows Broker。

验收标准：能说明为什么迁移、数据到底在哪里、如何安全启停、四层健康检查和仍未覆盖的生产边界。现有 Kafka 归档版本用于保持迁移变量可控；公网部署前的版本维护与安全评估另做，不把本章当最新版安装推荐。
