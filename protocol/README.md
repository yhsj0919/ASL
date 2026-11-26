# Guest 控制协议 v0 草案（未实现）

首选 vsock；CID、端口及 VM 会话绑定方式待 PoC 确定。不暴露公网 TCP 监听。

候选编码为 UTF-8 JSON Lines，每帧不超过 64 KiB。控制通道不承载图像。请求具有 version、id、sessionId、method、timeoutMs、params；响应使用相同 id，包含 result 或 error（code、message）。握手完成前不接受应用操作；版本不兼容返回 VERSION_UNSUPPORTED 后关闭。所有字段及长度需校验，超时以接收端单调时钟执行。

规划方法：hello、health、apps.list、apps.start、apps.stop、state.sync；事件：app.exited、log。仅允许登记的 appId 和经过验证的参数，不提供任意 shell 命令。进程以统一普通用户会话运行，重连先同步进程及窗口状态。

```json
{"version":0,"id":"req-1","sessionId":"vm-session-id","method":"hello","timeoutMs":5000,"params":{"versions":[0]}}
```

鉴权、请求去重、进程句柄、取消、重连语义及具体 schema 在 P1 实现前补齐；此草案不表示已有安全边界或可用 Agent。
