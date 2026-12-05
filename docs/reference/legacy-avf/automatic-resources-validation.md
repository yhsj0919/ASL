# 自动资源配置与存储验收

2026-11-25，ALR 0.7.0，Xiaomi M367FC / Android 17，Debian ARM64，Linux 7.3.0。

## 行为与 API

新安装默认自动配置，设置与初始化共用资源组件。推荐内存按设备总内存的约三分之一向下取整到 GiB，范围 512 MiB–4 GiB，并受宿主一半内存的上限约束；不根据瞬时可用内存反复改变。默认虚拟磁盘容量 32 GiB，已扩大的磁盘不缩小。手动参数在高级设置，升级保留旧手动配置。

自动配置只选择下次启动使用的上限和容量，不提供运行中热扩容或内存即时归还承诺。配置通过 RuntimeBackend.configuration / configure 使用，ResourcePolicy 负责纯策略计算。

RuntimeBackend.storage 返回四类独立数据：磁盘逻辑容量、Android stat.st_blocks × 512 的实际分配、Android 分区可用空间、Guest statfs 的文件系统可用空间。Guest 数据通过只读 vsock 服务读取，不向终端写命令。停止后仍保留本次应用进程内的最后样本，标注“上次可用”；下一次运行会更新，首次读取失败明确显示不可用。

Guest 可用空间低于文件系统容量 10% 且不足 2 GiB 时，看板提供管理存储入口，设置提供停机后选择扩容的按钮。选择后保存，下次启动保留数据扩容；128 GiB 为当前上限，达到上限时提示清理文件。Android 剩余不足 1 GiB 则提示先清理宿主空间，扩大虚拟容量不会增加真实空间。

## 真机验证

- 升级前保存的是手动 2048 MiB / 4 GiB，升级后仍显示手动 2 GiB / 4 GiB，没有静默修改。
- 选择“自动（推荐）”后显示 4 GiB / 32 GiB，手动参数收起；保存后 SharedPreferences 为 mode=AUTOMATIC、memoryMiB=4096、diskGiB=32，应用更新和重启后保留。
- 现有根文件系统从 4 GiB 扩到 32 GiB。大幅扩容要求完整文件系统检查，因此调整为 e2fsck -f -p 后再 resize2fs；失败时保留原盘与扩容标记供重试，没有格式化用户系统。
- 扩容后文件系统 UUID 仍为 3e99ba1c-68f3-4be1-9f5d-de8a23ca72c1，/root/alr-persistence.txt 仍为 ALR_PERSISTENCE_20261125，/root/alr-python-check.txt 仍为 42。Git 2.47.3、Python 3.13.5 均可执行。
- Guest MemTotal 为 3998924 kB，符合 4 GiB 上限扣除内核保留空间后的情况。
- 根镜像逻辑大小 34359738368 字节，stat 报告 2238896 个 512 字节块，实际占用 1146314752 字节（界面约 1.15 GB），不是预占 32 GiB。
- Guest df -B1 / 报告总量 33741029376 字节、可用 31631949824 字节；独立状态通道在设置中显示约 33.74 GB / 31.63 GB，与 df 一致。Guest 已用空间不能从根镜像实际分配量直接推算。
- 停止后显示“Debian 上次可用”，crosvm 进程退出；重新启动后恢复实时采样。高级设置里点击小于当前 32 GiB 的 2 GiB 选项，容量保持 32 GiB，缩容被禁用。
- 当前固件的 connectVsock 端口参数是 long；SO_RCVTIMEO 被 SELinux 拒绝，改为 Os.poll 加 1500 ms 总时限后读取成功。通道故障不影响终端、磁盘或 VM 生命周期。

配置为 4 GiB 时的一次宿主 ps 采样，crosvm RSS 为 432420 KiB，约 422 MiB；这里只用于说明配置上限不等于启动占满，不代表固定空闲占用或整个虚拟化服务的总内存。

## 内存释放实测

在切换自动配置前的 2 GiB VM 中，使用 Python mmap 申请 512 MiB，并逐 4 KiB 页实际写入，保持 20 秒后 close，再等待 30 秒。Android 每约 5 秒采样 crosvm RSS，整个窗口约一分钟。

| 观察点 | Guest 数据 | 宿主 crosvm RSS |
| --- | --- | --- |
| 压力前 | 未分配测试映射 | 325128 KiB |
| 映射写入后 | MemFree 1422944 kB，MemAvailable 1398740 kB | 686088 KiB |
| 关闭映射后 | MemFree 1931964 kB，MemAvailable 1907508 kB | 686088 KiB |
| 释放后约 40 秒 | Guest 已报告释放 | 仍约 686088 KiB |

本次确认 Guest 内存恢复可用，但没有观察到宿主 RSS 立即回落。RSS 不是 PSS 或整机内存压力指标；这不能证明固件永远不回收，也不能证明内存压力下的 balloon 行为。当前产品不宣称主动 balloon 调节或动态提高内存上限，停止 VM 后进程退出可释放其运行资源。

## 检查与证据

assembleDebug、runtime-core:test、runtime-avf:testDebugUnitTest、lintDebug 通过。核心 12 项测试（含 4 项自动策略/存储阈值测试）和网络事件 3 项测试通过。低空间判定覆盖真实 Guest 可用空间与稀疏分配量不一致、容量上限和不缩容；没有为触发提示而填满用户磁盘。

未删除用户系统重跑首次安装；新安装默认自动由配置分支和策略测试覆盖。本轮扩容、状态读取、配置迁移和持久化是上述真机结果。

本地证据位于忽略目录 evidence/local：auto-migrated.xml、auto-selected.xml、auto-saved.xml、auto-final-validation.log、auto-verified-stats.xml、auto-stopped-stats.xml、auto-shrink-disabled.xml、auto-final-settings.png、memory-reclaim.csv、memory-reclaim-guest.log。

构建需要 Android NDK 29.0.14206865；Gradle 从 app/src/main/guest 编译静态 ARM64 Linux 状态程序并打进 APK。协议见 protocol/stats.md，未增加初始化下载项。
