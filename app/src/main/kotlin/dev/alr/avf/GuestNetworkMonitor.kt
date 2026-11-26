package dev.alr.avf

import dev.alr.runtime.GuestNetwork

/** Guest status lines can be split across console reads. Shell echoes are not events. */
internal class GuestNetworkMonitor {
    private var pending = ""

    fun consume(bytes: ByteArray): GuestNetwork? {
        pending += bytes.toString(Charsets.UTF_8).replace("\r", "")
        var latest: GuestNetwork? = null
        while ('\n' in pending) {
            val line = pending.substringBefore('\n')
            pending = pending.substringAfter('\n')
            when {
                line == "ALR_NETWORK_CONFIGURING" -> latest = GuestNetwork(message = "正在获取网络地址")
                line == "ALR_NETWORK_FAILED" -> latest = GuestNetwork(message = "未获取网络配置，将自动重试")
                line.matches(Regex("ALR_NETWORK_READY:[0-9.]+")) ->
                    latest = GuestNetwork(line.substringAfter(':'), "已获取网络地址")
            }
        }
        pending = pending.takeLast(4096)
        return latest
    }
}
