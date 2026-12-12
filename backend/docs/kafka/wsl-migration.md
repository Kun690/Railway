# Kafka 迁移到 WSL2＋Ubuntu：分步记录

日期：2026-10-16。用户已批准迁移，要求先备份、尽量使用 D 盘、一步步验收。第 1、2、3A、3B、4、5 步均已通过：备份、WSL2＋Ubuntu、Linux Java/Kafka、数据恢复、Windows 双向收发、实际保留期清理、干净重启，以及新权益领取到账和重复投递幂等均已核验。**本轮 Kafka 迁移与对应权益业务链路复验完成；Kafka 当前在 Ubuntu 中运行，Windows 后端仍使用 Java 8。** 这是本地定向验收，不是全站无缺陷或公网生产就绪声明。

故障证据与隔离复现见 [两处修复记录 §4](../boundary-fixes-2026-10-16.md)。本次迁移不重写业务代码，不迁移 MySQL、Redis、前端或后端，也不格式化原 Kafka 集群。

阅读导航：本页保留逐步执行历史和证据，不应从第 1 步重新操作。日常运行看 [启动说明](../local-startup.md)，学习原理看 [教材第 15 章](../learning-course/02-engineering/15-Kafka的Linux运行与排障.md)，故障推理看 [分类案例](../learning-course/bug-cases/README.md)。

## 第 1 步：离线备份——已通过

备份目录：

```text
D:\kafka-backups\before-wsl-20261016-101907-92f7027a
```

目录内容：

- `data/`：D:/kafka-data 的完整文件副本，含 KRaft 元数据、topic 日志、消费者位点相关文件和当前崩溃后的原始文件状态；373 个文件、1,321,853,439 字节。
- `config/`：D:/kafka/config 的完整副本，含 kraft/server-local.properties 和 log4j.properties；20 个文件、65,860 字节。
- `manifest.json`：共 393 个源文件的相对路径、大小、最后写入时间、SHA-256，以及备份核验状态；未复制项目 .env。

数据与配置共 1,321,919,299 字节，约 1.23 GiB（不含 manifest 文件自身）。

清单 SHA-256：

```text
9B6F28172565716E99FED0855828EAE39096BC0E40FEF53F0E963CE7FE1B6B33
```

执行脚本：[backup-before-wsl.ps1](backup-before-wsl.ps1)。脚本退出码 0，输出 BACKUP_VERIFIED=true、SOURCE_UNCHANGED=true。

校验边界：

1. 备份前、复制前、复制后、最终核验后均检查 Kafka broker 进程和 9092/9093 监听；未发现运行中的 Kafka。
2. 数据与配置目录中未发现链接/重解析点。
3. 复制前计算源文件 SHA-256，复制后逐文件核对目标大小与哈希，文件数完全一致。
4. 再次读取源文件清单、大小、写入时间和 SHA-256，与复制前完全一致。
5. 单独确认备份包含 data/meta.properties、data/__cluster_metadata-0 和 config/kraft/server-local.properties；原数据目录仍在。

仅执行复制和读取验证，没有删除、移动或覆盖原 Kafka 数据，没有修改配置或关闭保留策略。备份位于项目之外，不会被 Maven clean 删除。

这是**已验证的离线文件级副本**，不是已完成 Linux 恢复测试，也不是消息逻辑完整性的保证。原 broker 已异常退出，副本忠实保存当时状态；后续应在另一个工作副本上验证恢复，不能直接把唯一备份当运行目录。

若需重新备份，在确认 Kafka 停止后，从后端根目录执行：

```powershell
& '.\docs\kafka\backup-before-wsl.ps1'
```

重复执行会新建独立备份目录，不覆盖本次备份；会额外占用磁盘。备份目录与原数据均应保持私有，不上传公共仓库。

## 第 2 步：安装 WSL2＋Ubuntu——已通过

用户已明确批准安装。前置检查：Windows 11 64 位、固件虚拟化已开启、HypervisorPresent=true；管理员检查 VirtualMachinePlatform=Enabled，安装前没有 CBS 重启待处理标记。初始没有可用的 WSL 发行版运行环境。

安装按 Microsoft 官方说明分开进行，避免默认把 Ubuntu 放入 C 盘：

1. 仅安装 WSL Windows 组件；通过正常 UAC 管理员确认，不修改 PowerShell 执行策略，不自动重启。
2. 选择 Ubuntu 24.04 LTS，将发行版虚拟磁盘放入 `D:\WSL\Ubuntu-24.04`。Windows 组件自身仍会占用 C 盘。
3. 安装包和日志分别放入 `D:\WSL\downloads`、`D:\WSL\installation-logs`。安装完成后检查发行版 VERSION=2、实际存储路径和 Linux 启动状态。

已检查原本不存在 `C:\Users\unkrail\.wslconfig`，从 [wslconfig.example](wslconfig.example) 复制新配置，仅将 `swapFile` 指向 `D:\WSL\swap.vhdx`；不改内存、CPU 或网络默认值。该配置作用于 WSL2 全局，避免默认交换文件占用 C 盘；安装后已确认该 D 盘交换文件实际创建。

首次 `wsl --install --no-distribution --web-download` 返回退出码 1，错误为“与服务器的连接被重置”，没有成功安装。日志保留在 `D:\WSL\installation-logs\components-20261016-102408-153a1495`。随后改为下载官方离线安装包，并先校验再安装：

- WSL 3.0.3 x64 MSI：[Microsoft 官方发布](https://github.com/microsoft/WSL/releases/tag/3.0.3)，发布清单 SHA-256 为 `AE977286974255BD26BF925F00F40F5692C6B2084155CBC0563C09AEA091F211`；安装前还要求 Microsoft Authenticode 签名有效。
- Ubuntu 24.04.5 amd64 WSL 镜像：[Ubuntu 官方下载](https://releases.ubuntu.com/24.04.5/ubuntu-24.04.5-wsl-amd64.wsl)，[Microsoft 发行版清单](https://github.com/microsoft/WSL/blob/master/distributions/DistributionInfo.json) 的 SHA-256 为 `BB415D824822C4B878125729AF451A5D18FB13D1CF5CBED9A7393AD64AC6039E`。

组件安装辅助脚本：[install-wsl-components.ps1](install-wsl-components.ps1)。失败日志、下载完成和安装成功是不同状态，不能仅凭安装包存在宣布安装完成。

参考：[Microsoft 安装与离线安装说明](https://learn.microsoft.com/en-us/windows/wsl/install)、[WSL 命令说明](https://learn.microsoft.com/en-us/windows/wsl/basic-commands)。本阶段不复制 Kafka 数据到运行目录、不执行 storage format，也不启动原生 Windows Kafka。

### 安装核验结果（2026-10-16 10:42）

- 两个下载文件的完整 SHA-256 均与上列官方清单一致；MSI Authenticode 状态 Valid，签名者 Microsoft Corporation。
- WSL MSI 安装退出码 0；`wsl --version`、`wsl --status` 均退出 0。WSL 软件版本 3.0.3.0，随包内核 6.18.54.1-1，默认发行版运行版本为 2。软件版本号与 WSL1/WSL2 运行模式不是同一概念。
- VirtualMachinePlatform 安装前后均为 Enabled，安装后没有 CBS 重启待处理标记；没有执行 Windows 重启。
- 组件成功日志：`D:\WSL\installation-logs\components-20261016-104033-5d37ec8a`。
- Ubuntu 安装退出码 0，日志：`D:\WSL\installation-logs\ubuntu-20261016-104153-036d7346`。
- `wsl --list --verbose` 返回 `Ubuntu-24.04 / Stopped / 2`；Stopped 表示当前未运行，不是安装失败。
- 注册表发行版 BasePath 为 `D:\WSL\Ubuntu-24.04`、Version 为 2；`ext4.vhdx` 位于该目录，核验时文件长度 1,421,869,056 字节。
- `D:\WSL\swap.vhdx` 已创建；核验时 C 盘空闲约 11.43 GiB，D 盘约 114.69 GiB。镜像和安装日志保留在 D 盘，原 Kafka 目录与备份保留。

安装使用已核验的本地镜像，命令为（**已执行，不要重复安装**）：

```powershell
wsl --install --from-file D:\WSL\downloads\ubuntu-24.04.5-wsl-amd64.wsl --location D:\WSL\Ubuntu-24.04 --name Ubuntu-24.04 --version 2 --no-launch
```

### 首次启动并创建 Linux 账号——已完成

在普通 PowerShell 中执行：

```powershell
wsl -d Ubuntu-24.04
```

按首次启动提示创建普通 Linux 用户（本机已使用 `unkrail`），在本机输入并再次确认独立密码。输入密码时没有字符/星号回显是正常行为，不要将密码发到聊天中。本机已完成此步骤，不需要重新创建账号。

进入 Ubuntu 命令行后可执行下面三个只读检查（用户已执行并回传结果）：

```bash
whoami
uname -r
cat /etc/os-release
```

完成账号初始化验收后，再征得继续确认并迁移 Kafka；不在本步骤安装 JDK、启动 Kafka 或导入业务数据。

### 首次启动复核（2026-10-16 10:58）

- 用户输出：`whoami=unkrail`，内核 `6.18.54.1-microsoft-standard-WSL2`，系统 `Ubuntu 24.04.5 LTS`。
- 实机 `id` 返回 uid/gid=1000，用户属于 sudo 组。未读取密码，尚未验证交互式 sudo 密码认证；后续安装时再验收。
- localhost 代理警告不是安装失败：当前 NAT 模式不能直接使用 Windows 的 localhost 代理。本次 Ubuntu 内访问 `https://archive.ubuntu.com/ubuntu/` 返回 HTTP 200、curl 退出码 0，说明该仓库 HTTPS 可达；不代表所有下载源或 apt 安装均已验证。保持现有网络配置，不为消除警告直接切换模式或关闭防火墙。网络机制参考 [Microsoft WSL networking](https://learn.microsoft.com/en-us/windows/wsl/networking)。
- 欢迎页的 100% 指向 `/usr/lib/linux-tools/6.18.54.1-microsoft-standard-WSL2`。`findmnt` 确认其来自 `/dev/sdb` 的独立工具目录挂载、选项含 `ro`（只读），不是 Ubuntu 根目录已满。`df -h /` 显示根目录约 1.3G 已用、使用率 1%。
- 提示符 `/mnt/c/Users/unkrail` 是从 Windows PowerShell 继承的当前工作目录，不改变已核验的 D 盘发行版存储位置；进入 Linux 主目录可执行 `cd ~`。
- 本轮只读取用户、挂载、磁盘和网络状态并更新记录，没有安装 JDK/Kafka、复制 Kafka 数据或修改网络配置。

## 第 3A 步：Linux Java 与 Kafka 程序环境——已通过

2026-10-16 11:04 验收。用户批准继续准备环境，本阶段仅安装程序，不恢复 Kafka 数据，不启动 Broker。

### Java

- 仅在 Ubuntu 中安装 `openjdk-17-jdk-headless`，实际 JDK/JRE 包版本为 `17.0.20.1+1-1~24.04`，`java -version` 和 `javac -version` 均返回 17.0.20.1。
- Java 路径：`/usr/lib/jvm/java-17-openjdk-amd64/bin/java`。该路径在发行版 ext4 内，实际存储于 D 盘的虚拟磁盘。
- 先执行官方包索引更新，再模拟安装，确认 7 个新增包、0 升级、0 删除；正式安装使用 `--no-install-recommends --no-upgrade`，退出码 0，没有执行整机 `apt upgrade`。
- 必要依赖为 ca-certificates-java、java-common、libnspr4、libnss3、libpcsclite1 及 OpenJDK 17 JRE。APT 本机审计日志位于 `/var/log/apt/history.log` 和 `/var/log/apt/term.log`。
- `unkrail` 的 sudo 需要交互式密码，本轮没有索取或尝试密码。软件安装通过 Windows 所属 WSL 的 `-u root` 管理入口执行，未修改 sudoers；安装后用 `unkrail` 验证，Kafka 程序亦归普通用户所有。
- Windows `java -version` 仍是 `1.8.0_503`，路径仍为 `D:\Program Files\Java\jdk1.8.0_503\bin\java.exe`。未修改 Windows 的 JAVA_HOME、PATH 或后端构建 JDK。

Kafka 3.9 官方说明支持 Java 17，见 [Java 版本说明](https://kafka.apache.org/39/operations/java-version/)。本次选择 Linux JDK 17 是运行环境准备，不将此前 Windows 索引文件重命名故障归因于 Java 8。

### Kafka 程序文件

- 复用已有 `D:\software\kafka_2.13-3.9.1.tgz`，没有重新下载大包。通过 HTTPS 读取 [Apache 官方 SHA-512](https://archive.apache.org/dist/kafka/3.9.1/kafka_2.13-3.9.1.tgz.sha512)，Windows 和 Linux 两侧的文件哈希均匹配：

```text
1EA204BA73411737A275429CA976D440F007FF0957B90B19BE41DC5A4BAE52617267769BE9F0B5791714D0B3C4C760605BD426FAEA39EDD90763585523FA2CFE
```

- 安装目录：`/home/unkrail/apps/kafka_2.13-3.9.1`，所有者 `unkrail:unkrail`，目录和启动脚本权限 755，程序目录约 122MiB。
- 解压前检查目标不存在、父目录不是符号链接、归档成员均在版本根目录内且不含 `..` 路径；只解压到新目录，不覆盖 Windows 安装或数据。
- `findmnt` 确认安装目录在 `/dev/sdd` 的 **ext4** 根文件系统中，不是 `/mnt/d` 的 Windows 共享目录。
- 使用普通用户运行 `bin/kafka-topics.sh --version` 返回 **3.9.1**；`bin/kafka-storage.sh --help` 退出 0。只读取帮助，没有执行 `format` 或生成新集群 ID。
- `kafka-server-start.sh`、`kafka-run-class.sh`、`kafka-topics.sh`、`kafka-storage.sh` 的 `bash -n` 语法检查通过；启动脚本存在且有执行权限，但尚未启动 Broker。
- Ubuntu 与 Windows 均未发现 9092/9093 监听；最终环境核验退出码 0。
- 原备份 `manifest.json` SHA-256 再次核对为第 1 步所记录值。本阶段不复制、格式化或改动 Kafka 业务数据，也没有改代理、网络模式、防火墙或全局 Java 配置。

保留 Kafka 3.9.1 是为了先隔离操作系统迁移变量，并不是将归档版本当作未来公网部署的安全版本推荐。完成数据恢复与回归后，上线前仍需单独评估受支持版本、安全更新和升级兼容性。

可在 Ubuntu 中复查（不启动服务）：

```bash
java -version
javac -version
/home/unkrail/apps/kafka_2.13-3.9.1/bin/kafka-topics.sh --version
```

第 3A 步完成时暂停在“程序环境已就绪”，不能据此标记 Kafka 故障已修复。用户随后确认保留“Windows 项目 Java 8、Ubuntu Kafka Java 17”配置，并批准继续第 3B 步。

## 第 3B 步：恢复 Linux 工作副本及适配配置——已通过

2026-10-16 11:14:57（北京时间）完成。恢复脚本 [restore-wsl-working-copy.ps1](restore-wsl-working-copy.ps1) 的只读预检和实际执行均退出 0；没有启动 Broker，没有执行 storage format、生成新集群 ID、删除或覆盖原数据。

### 工作目录与配置

Ubuntu 工作根目录：`/home/unkrail/kafka-runtime`，位于 Linux ext4 文件系统；虚拟磁盘仍在 `D:\WSL\Ubuntu-24.04`。

- `data/`：373 个 Kafka 数据文件的工作副本，包含 KRaft 元数据、业务 topic、消费者位点相关文件及异常退出时的原始文件状态。
- `source-config/`：20 个 Windows 原配置的原样副本，仅作对照，不作为 Linux 启动配置。
- `config/server.properties`：实际待用的 Linux 配置，来源于 [server-wsl.properties](server-wsl.properties)。
- `logs/`：预留的 Kafka 运行日志目录，和消息数据目录分开。
- `verification/`：原清单、逐文件校验清单、storage info 输出和本次恢复结果。

目录所有者为 `unkrail:unkrail`，工作目录及子目录权限 700，数据、配置与核验文件权限 600。恢复不需要以 root 运行 Kafka。

相对原配置，仅两项有效配置改变，脚本按 key/value 逐项检查，其余保持一致：

1. `log.dirs`：从 `D:/kafka-data` 改为 `/home/unkrail/kafka-runtime/data`。
2. `listeners`：从通配监听改为 `PLAINTEXT://127.0.0.1:9092,CONTROLLER://127.0.0.1:9093`，限制在本机回环地址，不新增 LAN/公网监听或防火墙放行。

`node.id=1`、`controller.quorum.voters=1@localhost:9093`、原 advertised.listeners、单副本设置、7 天保留期和 5 分钟清理检查周期不变。`metadata.log.dir` 保持未显式设置，KRaft 元数据继续使用 `log.dirs` 指向的同一目录。Windows 到 WSL 的 localhost 转发仍须在下一步实机验收，离线配置通过不等于网络联通已验证。

Linux 配置 SHA-256：

```text
BEEE0C344691AAE716E526B53E4433FDF932089EE1DEE8D63C1CB9FBF5AB7029
```

### 核验结果与边界

- 复制前后均对备份和 Windows 原目录进行文件数、大小、SHA-256 核验，393 个文件全部与第 1 步的原始清单一致；备份清单指纹也未变化。
- Linux 副本共 373 个数据文件＋20 个原配置文件，总原始字节数 1,321,919,299；复制后与 storage info 后分别执行 SHA-256 检查，均通过。复制保留文件时间，不修改消息内容或 checkpoint。
- 用普通用户及进程级 Java 17 执行 `kafka-storage.sh info --config /home/unkrail/kafka-runtime/config/server.properties`，退出码 0。该命令只检查配置和存储元数据，不启动 Broker、不格式化存储，语义已对照 [Kafka 3.9.1 StorageTool 源码](https://github.com/apache/kafka/blob/3.9.1/core/src/main/scala/kafka/tools/StorageTool.scala)。
- 读取到原 `cluster.id=yQoAhPPkTx-5Ifi9KEdftw`、`node.id=1`、`directory.id=t2D5ZMGFf2hrDhJ4shPsDw`、存储元文件 `version=1`，均未修改。
- 复制过程前后确认没有 Kafka Broker 进程及 9092/9093 监听，最终独立回读目录、权限、配置指纹与结果文件通过。
- 恢复日志：`D:\WSL\installation-logs\restore-20261016-111431-f3905f24`。`result.json` 状态为 `VERIFIED_LINUX_WORKING_COPY_NOT_STARTED`；Linux 内也保存到 `verification/restore-result.json`。

这是**文件级恢复和离线配置/存储检查通过**，不是所有消息可读取、消费者状态正确、保留期清理无故障或后端业务已恢复的证明。下一步仍须启动并验证；启动后原保留策略可能清理已过期消息，不能用“历史消息条数永远不变”作为成功标准。原备份继续保持不动。

恢复脚本是本机一次性操作辅助，不是日常启动脚本。若目标目录已存在，它会拒绝执行（包括预检），不能为了重复运行而删除工作目录；失败时也保留现场。当前已完成恢复，不要再次执行恢复或 format 命令。

下一步启动时使用 Linux 配置、普通用户和独立 `logs/`，不得误用 `source-config/` 下的 Windows 配置或 Kafka 安装包的默认配置。本步仅完成数据恢复，启动验收结果见下一节。

## 第 4 步：启动及运行验收——已通过

2026-10-16 用户批准后开始，本阶段仅验收 Kafka 运行环境，不提交真实权益领取请求。

### 启动与 Windows 连接适配

- 启动前再次通过 Linux 工作副本 393 个文件的 SHA-256 校验；原配置指纹不变。以 `unkrail` 启动普通用户临时服务 `palm-kafka.service`，不用 root，不设置开机自启或自动重启。
- 11:19:47 首次启动就绪，原集群 ID、4 个业务/压测 topic 和 `__consumer_offsets` 恢复。此前异常退出留下的 Broker 注册短暂出现 `DUPLICATE_BROKER_REGISTRATION`，之后自然完成注册；没有改集群 ID 或格式化。
- **首轮 Linux 成功不等于 Windows 成功**：Java 默认监听 `[::ffff:127.0.0.1]`，Linux 查询正常，但 Windows 没有 localhost 9092 转发监听，客户端超时。首次消费组查询显示的成员是从日志恢复的旧记录，随后心跳过期，不能当成后端重连证据。
- 正常停止 Broker，仅给 Kafka JVM 设置 `KAFKA_OPTS=-Djava.net.preferIPv4Stack=true` 后重新启动。11:22:54 后 Linux 使用 IPv4 `127.0.0.1:9092/9093`，Windows `wslrelay.exe` 同时出现对应回环监听，Windows Java 8 Kafka AdminClient 主题查询成功。
- 未修改 `.wslconfig` 的网络模式、Windows/Ubuntu 防火墙、系统 IPv6、Windows JAVA_HOME 或应用 `.env`；未使用 `0.0.0.0` 对外监听，也未做 LAN 端口转发。NAT localhost 机制参考 [Microsoft WSL networking](https://learn.microsoft.com/en-us/windows/wsl/networking)。
- 正常 SIGTERM 停止时 Java 返回 143，首次临时 systemd 单元将其记作失败；Broker 日志显示正常关闭。这是服务退出码配置问题，现已在辅助脚本设 `SuccessExitStatus=143`、`Restart=no` 和 `--collect`，不是日志目录故障再次发生。

### 消息、元数据与后端消费者

- KRaft 原 `cluster.id=yQoAhPPkTx-5Ifi9KEdftw`、`node.id=1` 保留；主题及所有原分区均有 Leader=1、Replica=1、ISR=1。原业务与压测主题都是 3 分区、单副本，没有重建或删除它们。
- 已运行的 Windows 后端无需重启或改地址，11:22:57 出现**新成员入组和 generation 15 分区分配**；之后多次查询 `ai-entitlement-issuer` 均为 Stable、1 member。分区 2 的 committed offset=2、log end=2、lag=0；空分区 0/1 仍没有提交位点，显示 `-` 属正常情况，不伪称每个分区都有已提交位点。
- 创建独立测试 topic `wsl-migration-smoke-20261016-1123-f6467dff`，1 分区、1 副本；只在该 topic 设置 retention.ms=60000、segment.ms=1000、file.delete.delay.ms=1000。Broker 全局仍为 7 天保留、300000ms 检查周期。
- Windows Java 8 生产一条带唯一标记的消息，Ubuntu Java 17 消费并精确比对；Ubuntu 再生产另一条，Windows 消费并精确比对，双向通过。消费指定分区、不自动提交位点，不使用业务消费组，不向真实权益 topic 发送测试事件。
- 一次测试命令误用了不匹配 Kafka 3.9.1 的 ConsoleProducer 类名，在客户端启动阶段失败、没有发送消息；按本机官方脚本改正入口后完整收发通过。Windows `.bat` 在连接失败时也可能返回 0，所以验收依据为协议结果和消息内容，不单看批处理退出码。

### 正常保留期清理及备份保护

- 11:20:05 按原 7 天保留策略选中过期的 `p5-ai-entitlement-claim-v1-2`、`ai-entitlement-claim-v1-2` 旧段；11:21:11 日志记录它们的 `.log.deleted`、`.index.deleted`、`.timeindex.deleted` 均成功删除。**原先 Windows 失败的那条索引清理链路在 Linux 工作副本上实际执行成功**，不是仅看到 STARTED。
- 这些是工作副本中过期 Kafka 消息的正常回收，不是清空业务库、修改用户权益、手工删除原 topic 或重置消费位点。旧消息原文件仍在不可变备份中；后续如确需取证应从备份复制到隔离环境，不覆盖当前运行目录。
- 11:25:58 再对备份和 Windows 原目录各 393 个文件逐项核验大小与 SHA-256，文件数和内容全部不变；备份 manifest 指纹仍为第 1 步记录值。工作副本正常运行后会变化，不再要求其与离线快照逐字节相同。
- 本阶段审计目录：`D:\WSL\installation-logs\runtime-20261016-1126-340506a6`。包含备份完整性报告与运行核验输出；Linux 原始日志在 `/home/unkrail/kafka-runtime/logs/server.log`。

### 日常操作

新增 [manage-wsl-kafka.sh](manage-wsl-kafka.sh)，提供 start/status/stop、防重复启动、端口占用和 ext4 检查；不执行 format、恢复数据或自动安装。命令见 [本地启动说明](../local-startup.md)。保留 Ubuntu 终端会话；Microsoft 明确指出 [systemd 服务本身不能保证 WSL 持续存活](https://learn.microsoft.com/en-us/windows/wsl/systemd)。暂不设置电脑开机自启。

### 最终验收及测试清理（11:32:50）

- 11:28:59 原定清理任务回收测试 topic 的两条消息，11:29:00 对应两个段的日志、offset index、time index 均删除成功。起止位点由 0/2 变为 2/2；原进程仍存活、自动重启次数为 0，证明不是靠自动重启掩盖失败。11:28:57 的一次检查早于任务执行约两秒，曾未通过；后续以实际日志和位点确认，不靠固定等待时长推断成功。
- 只删除本轮唯一测试 topic，删除前同时核验名称及 Topic ID `SKqAZNjbTLu1QG2PwheJ1A`。主题元数据先消失，目录异步回收：过早执行启停测试曾留下 1 条仅针对该测试 topic 的 `-delete` 临时目录的索引重建 ERROR；对应空段被 Kafka 自动恢复，11:31:39 目录完成删除。没有手工删 Kafka 文件，没有影响业务主题。这条历史日志保留在证据里，不能宣称整份历史日志零错误。
- 等测试目录完全清理后，11:32:02 再通过交付脚本正常启停，11:32:50 完成复核：**此次干净启动日志 ERROR/FATAL=0**，未发现 FileSystemException 或日志目录全部失败。原集群 ID/目录 ID、5 个原主题、2 个原消费组均保留；隔离测试 topic 及其目录均已不存在。两条非业务测试消息已按测试策略永久清理，无需恢复。
- 脚本的 `bash -n`、非法参数拒绝、重复 start 不启动第二进程、真实 stop/start、status Kafka 协议查询均通过。服务保留为运行中，普通用户、IPv4 回环监听、`Restart=no`、`SendSIGKILL=no`；没有新增电脑开机自启。
- 干净重启后 Windows Java 8 再次列出原主题；业务消费组 Stable/1 member，Windows 后端 PID 18216 也有已建立的 9092 连接。无需改应用 JDK 或重启后端。
- 最终报告 `result.json` 状态为 `VERIFIED_KAFKA_RUNTIME_BUSINESS_E2E_PENDING`；旁边保留 `backup-integrity.json`、`retention-passed-and-test-cleanup.log`、`clean-stop-start.log`、`clean-start-server.log`、`runtime-final-passed.log`、`windows-topics-after-restart.log` 与完整服务日志快照。先前未通过的检查输出也保留，最终结论以已通过报告为准。

本阶段已收口并暂停。运行恢复通过不代表单副本具备高可用、全量过期历史消息都可重新读取、所有业务无 bug 或已经达到公网生产部署标准。

## 第 5 步：真实权益领取与重复投递复验——已通过

用户确认继续后，2026-10-16 11:40:56（北京时间）完成。使用正在运行的原配置后端、前端 Vite 代理、MySQL、Redis 和 Ubuntu Kafka，不替换业务实现、不直接插入领取或权益记录，也不调用外部 AI 模型。

### 实测结果

1. 经真实注册接口创建独立随机测试账号，再创建仅供本次验收的活动：库存 2 份、每份 3 次额度。等待后端定时任务实际预热 Redis，初始额度为 0；未登录领取被拒绝。
2. 同一账号发起 **8 个并发领取请求：1 个返回 PROCESSING，7 个返回 2106（重复领取）**。受理事件随后变为 SUCCESS，MySQL 只有 1 条成功领取、1 条有效权益；额度为总计 3、已用 0、剩余 3。
3. Redis 与 MySQL 活动库存均由 2 变为 1，数据库库存版本只增加 1。Kafka 分区 0 的原始事件 offset=0，业务消费组提交到 1、lag=0。
4. 精确读取本次事件的原始 key 和完整消息，将同一事件再次投递一次；消费者提交到 offset=2、lag=0。领取/权益仍各 1 条，额度和库存不变，再次 HTTP 领取仍返回 2106。三个 DLT 分区末位点始终为 0。
5. 测试结束后停用测试账号和活动、过期测试权益、移除该账号登录令牌和派生看板，并精确删除本次活动相关缓存。旧 Cookie 已不能访问用户信息；跨过后续预热周期再查，停用状态与缓存检查仍通过。
6. 前后对比既有账号余额/删除状态、活动库存及状态、领取记录、权益额度及状态的摘要一致。没有以用户原演示账号领取、扣额、交易或充值；这不是对全库每个字段的逐字节比较。

测试账号 ID 为 `7`，活动 ID 为 `1792122024694530`，事件 ID 为 `940572820860305409`。数据库保留该测试账号、活动、已过期权益和 SUCCESS 领取记录作为可定位的审计痕迹，**没有将“停用”表述成删除全部记录**。保留成功领取记录是为了让 Kafka 保留期内的同一消息再次被读取时仍有幂等依据；两条测试事件交给原保留策略自然回收，不删业务 topic 或重置消费位点。

最终只读复查：服务仍为 MainPID=16667、NRestarts=0、ActiveState=active；业务消费组 Stable/1 member，分区 0 和 2 均 lag=0，空分区 1 无已提交位点；11:32:02 干净启动以来未新增 ERROR/FATAL。后端 JAR SHA-256 仍为 `A0B1B946FCBEDFA640CBC8138D8D41A17D23F562B4B52E119607D05CE7B134DA`，本阶段未重启或重新打包后端。

### 证据、复跑与范围

已将结果复制并校验到不会被 Maven clean 清除的目录：

```text
D:\WSL\installation-logs\claim-e2e-20261016-114056-afea8d3c
```

包含 `result.json`、`issuance.json`、`duplicate-delivery.json`、`retirement.json`、基线与定位文件、仅本次事件的后端日志、最终运行检查和 SHA-256 清单。`result.json` 为 passed=true、fixtureRetired=true、liveKafkaClaimTested=true、externalModelCalled=false、realBrowserUiTested=false。首次提取活动日志时遭遇写入进程的共享访问限制，改用只读共享打开后成功，未为保存日志重启应用；该过程记录在 `final-check.json`。

原工作结果在 `target/learning-audit/wsl_claim_afea8d3ce919c442bab8e548528754f0`。两个阶段的报告独立保留：第 4 步的 `BUSINESS_E2E_PENDING` 代表当时状态，不追改历史文件；本节第 5 步报告补齐业务证据。测试脚本、显式启用条件和复跑注意事项见 [实机测试说明第 5 节](../testing/README.md#5-wsl-迁移后的真实权益链路复验)。

上述自动测试请求走真实前端代理，但没有重新操作浏览器 UI；后续用户手工页面验收见下节。没有付费模型调用、Kafka 停机故障注入/DLT 恢复演练、新容量压测或高可用验证。单节点单副本仍不具备高可用能力。**本轮迁移与该权益链路已完成，按分步约定停在此处，不扩展为全站或生产部署验收。**

### 补充：用户手工页面验收——4 项通过

2026-10-16，用户按本轮检查清单操作后明确回复“4项通过”，据此记录：

1. 使用已有测试账号登录，正常进入账户页，没有错误提示。
2. AI 权益页查询活动 `1`，活动信息、已领取状态及额度与此前使用情况一致。
3. F5 刷新后仍保持登录，领取状态与剩余额度没有异常变化。
4. 退出并重新登录同一账号后，AI 权益数据与退出前一致。

证据来源是用户的手工验收反馈，不是代理自动操作或新截图证据。该清单不包含新增领取、AI 对话、充值或转账；新领取及消息重复投递已有上节独立自动测试证据。因此保留原 `result.json` 的 `realBrowserUiTested=false`，不修改历史报告来冒充自动浏览器测试。至此本轮迁移的运行、权益后台链路和上述页面检查均已完成。
