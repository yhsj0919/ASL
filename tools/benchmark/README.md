# ARM64 Linux 微基准

仅用于开发验证，不打包进 APK。源码直接调用 Linux ARM64 syscall，不依赖 Android bionic 或发行版 libc。输出为纳秒，5 轮；编译参数保持一致，将同一 ELF 复制到两个环境运行。

Windows PowerShell 示例（按本地 NDK 路径调整）：

```powershell
& 'D:\Develop\AndroidSDK\ndk\29.0.14206865\toolchains\llvm\prebuilt\windows-x86_64\bin\clang.exe' --target=aarch64-linux-android35 -nostdlib -static -fno-stack-protector -fno-builtin -O2 '-Wl,-e,_start' '-Wl,--no-dynamic-linker' '-Wl,--strip-all' tools/benchmark/start.S tools/benchmark/bench.c -o evidence/local/alr-bench
Get-FileHash evidence/local/alr-bench -Algorithm SHA256
```

Guest 中将程序放入可执行目录，执行 `chmod 755 /tmp/alr-bench`，校验 `sha256sum /tmp/alr-bench`，然后运行 `/tmp/alr-bench`。程序临时使用 `/tmp/alr-bench-v1.data`，每轮完成后删除；不要同时运行两个实例。文件为 64 MiB，采用 64 KiB 块，读取紧随写入因此是缓存读取。

计时使用 CLOCK_MONOTONIC，输出不计入耗时；检查 open、read、write、fsync、进程创建和退出结果。未锁频、绑核或清缓存，结果解释必须保留这些限制。实测报告与逐轮数据见 docs/benchmarks/2026-11-25-proot-avf.md 和 CSV。
