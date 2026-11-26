package dev.alr.runtime

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface RuntimeBackend {
    val session: StateFlow<SessionState>
    val console: Flow<ByteArray>
    suspend fun inspect(): RuntimeReport
    suspend fun start()
    suspend fun stop()
    suspend fun send(bytes: ByteArray)
    suspend fun configuration(): RuntimeConfiguration
    suspend fun configure(resources: RuntimeResources)
    suspend fun storage(): RuntimeStorage
    suspend fun configureAccount(account: AccountCredentials)
    suspend fun enableGraphics()
    suspend fun configureDisplay(settings: DisplaySettings)
    suspend fun applications(): List<LinuxApplication>
    suspend fun exchangeClipboard(text: String?): String?
    /** A null URI selects Android shared storage after the user grants all-files access. */
    suspend fun mountAndroidDirectory(treeUri: String?, writable: Boolean)
    suspend fun unmountAndroidDirectory()
    suspend fun openCapture(source: CaptureSource): RuntimeConnection
    suspend fun openPlayback(): RuntimeConnection
    suspend fun notifications(events: Boolean, music: Boolean): LinuxNotificationState
    suspend fun controlMedia(player: String, command: LinuxMediaCommand)
    suspend fun mediaArtwork(uri: String): ByteArray?
    suspend fun seekMedia(player: String, trackId: String, positionMillis: Long)
    suspend fun invokeNotificationAction(id: Int, key: String): Boolean
    /** Returns the window id when reusing a running application. */
    suspend fun launchApplication(id: String, reuseExisting: Boolean = false, newWindow: Boolean = false): Long?
    suspend fun openSharedFile(name: String)
    suspend fun windows(): List<LinuxWindow>
    suspend fun openWindow(id: Long, width: Int, height: Int): RuntimeConnection
    suspend fun closeWindow(id: Long)
}

class AccountCredentials(val username: String, val password: String) {
    init {
        require(username.matches(Regex("[a-z_][a-z0-9_-]{0,30}")) && username !in listOf("root", "nobody", "daemon")) {
            "用户名需以小写字母或下划线开头，最多 31 位，不能使用系统保留名称"
        }
        require(password.length in 8..128 && password.none { it in "\r\n\u0000" }) { "密码需为 8–128 个字符，不能包含换行" }
    }
}

enum class ResourceMode { AUTOMATIC, MANUAL }

data class RuntimeResources(val memoryMiB: Int = 2048, val diskGiB: Int = 32,
    val mode: ResourceMode = ResourceMode.AUTOMATIC)

data class GuestStorage(val totalBytes: Long, val availableBytes: Long)

data class RuntimeStorage(val capacityBytes: Long, val allocatedBytes: Long, val hostAvailableBytes: Long,
    val guest: GuestStorage? = null, val guestError: String? = null, val guestIsLive: Boolean = false) {
    val needsExpansion: Boolean get() = guest?.let { it.availableBytes < minOf(2L * 1024 * 1024 * 1024, it.totalBytes / 10) } == true
}

data class RuntimeConfiguration(
    val resources: RuntimeResources,
    val minimumDiskGiB: Int,
    val maximumMemoryMiB: Int,
    val automaticResources: RuntimeResources = resources.copy(mode = ResourceMode.AUTOMATIC),
    val accountUsername: String? = null,
    val graphicsRequested: Boolean = false,
    val display: DisplaySettings = DisplaySettings(),
) {
    fun validate(value: RuntimeResources) {
        require(value.memoryMiB in 512..maximumMemoryMiB) { "内存需在 512 MiB 至 $maximumMemoryMiB MiB 之间" }
        require(value.diskGiB in maxOf(2, minimumDiskGiB)..128) { "磁盘只能扩容，容量需在 ${maxOf(2, minimumDiskGiB)} 至 128 GiB 之间" }
    }
}

enum class SessionPhase { STOPPED, PREPARING, STARTING, READY, STOPPING, FAILED }

enum class PreparationStep(val title: String, val detail: String, val downloadBytes: Long = 0) {
    DOWNLOAD_BOOT("下载引导组件", "Podroid-v1.3.0-release.apk · 包含 Linux 内核与 initrd，仅提取资产，无需安装", 325165405),
    VERIFY_BOOT("校验引导组件", "SHA-256 完整性校验，不额外下载"),
    EXTRACT_BOOT("提取内核与引导程序", "解压内核，准备 ASL 引导脚本；本地操作"),
    DOWNLOAD_DEBIAN("下载 Debian 系统镜像", "rootfs.tar.gz · Debian 13.8 ARM64 根文件系统", 49770086),
    VERIFY_DEBIAN("校验 Debian 镜像", "SHA-256 完整性校验，不额外下载"),
    PREPARE_DISK("准备持久化磁盘", "按选定容量在本地创建、复用或扩容系统盘，不下载同等大小的文件"),
    START_GUEST("初始化系统、中文与账户", "首次解包后联网下载 systemd、sudo、登录组件、中文语言包与字体，创建账户；后续复用已有系统"),
}

enum class StepStatus { WAITING, IN_PROGRESS, COMPLETED, REUSED, PAUSED, FAILED }
data class PreparationStatus(val step: PreparationStep, val status: StepStatus = StepStatus.WAITING)

data class GuestNetwork(val address: String? = null, val message: String = "尚未连接")

data class SessionState(
    val phase: SessionPhase = SessionPhase.STOPPED,
    val message: String = "尚未启动 Debian",
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val preparation: List<PreparationStatus> = PreparationStep.entries.map { PreparationStatus(it) },
    val initialized: Boolean = false,
    val network: GuestNetwork = GuestNetwork(),
    val username: String = "root",
    val systemd: Boolean = false,
    val graphicsReady: Boolean = false,
)

enum class CheckStatus { PASSED, FAILED, UNKNOWN }

data class RuntimeCheck(val name: String, val status: CheckStatus, val detail: String)

data class RuntimeReport(val checks: List<RuntimeCheck>) {
    val prerequisitesMet: Boolean
        get() = checks.isNotEmpty() && checks.all { it.status == CheckStatus.PASSED }
}

