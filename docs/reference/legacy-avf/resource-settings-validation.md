# 首次引导与资源设置验收

2026-11-25，ALR 0.4.0，M367FC / OS4.0.21.0.XBMCNXM。

## 页面与资源

- 未完成初始化时进入基础环境页，选择资源后开始下载与七步准备；首次 shell 就绪后记为安装完成。
- 已有安装保留状态，冷启动直接进入终端主页。基础环境、准备清单和诊断放在设置中。
- 首次引导与设置共用资源选择组件。新安装默认内存 2 GiB、磁盘 16 GiB；已有安装保留原容量和原默认内存。
- 当前为固定内存和固定虚拟磁盘容量；停机保存后下次启动生效。内存上限取宿主总内存一半，最多 8 GiB；磁盘 2 至 128 GiB，仅扩容。

## 实现与实测

configuration() / configure(resources) 为公共 API。后端在生命周期锁内保存配置，拒绝运行中修改、缩容和越界内存。启动前先停止旧 VM；扩大现有磁盘文件后，Guest 在挂载前执行 e2fsck -p 和 resize2fs。引导脚本按内容指纹更新覆盖层，升级无需重下引导包。

| 检查 | 结果 |
| --- | --- |
| 已有安装冷启动 | 直接显示终端，无初始化面板 |
| 配置保存 | 2048 MiB 内存、4 GiB 磁盘，冷启动后保留 |
| 应用时机 | 保存时原磁盘仍为 2 GiB，下次启动才扩大 |
| ext4 扩容 | 从 524288 增长至 1048576 个 4 KiB 块 |
| Guest 内存 | MemTotal 为 2005944 kB，符合 2 GiB 分配扣除内核保留 |
| Guest 磁盘 | df -h / 显示 /dev/vda 为 3.9G |
| 数据保留 | /root/alr-persistence.txt 仍为 ALR_PERSISTENCE_20261125 |
| 文件系统身份 | UUID 3e99ba1c-68f3-4be1-9f5d-de8a23ca72c1 不变 |
| 运行中配置 | 选项不可操作，提示先停止 Debian |
| 拒绝缩容 | 2 GiB 选项不改变当前 4 GiB 选择；API 同样校验 |

8 项核心测试与 Android lint 通过。本机证据在忽略的 evidence/local/resource-expansion.log、resources-home.xml 和 resources-settings.xml。

本轮保留现有数据验证升级与扩容，没有清空系统重新下载。首次完整下载记录见 terminal-validation.md。
