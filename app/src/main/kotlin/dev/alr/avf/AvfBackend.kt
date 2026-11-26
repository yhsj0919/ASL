package dev.alr.avf

import android.content.Context
import android.content.pm.PackageManager
import dev.alr.runtime.CheckStatus
import dev.alr.runtime.RuntimeBackend
import dev.alr.runtime.RuntimeCheck
import dev.alr.runtime.RuntimeReport
import dev.alr.runtime.RuntimeResources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.lang.reflect.InvocationTargetException

class AvfBackend(context: Context) : RuntimeBackend {
    private val context = context.applicationContext
    private val guest = AvfGuestSession(this.context)
    override val session = guest.state
    override val console = guest.console
    override suspend fun start() = guest.start()
    override suspend fun stop() = guest.stop()
    override suspend fun send(bytes: ByteArray) = guest.send(bytes)
    override suspend fun configuration() = guest.configuration()
    override suspend fun storage() = guest.storage()
    override suspend fun configureAccount(account: dev.alr.runtime.AccountCredentials) = guest.configureAccount(account)
    override suspend fun enableGraphics() = guest.enableGraphics()
    override suspend fun configureDisplay(settings: dev.alr.runtime.DisplaySettings) = guest.configureDisplay(settings)
    override suspend fun applications() = guest.applications()
    override suspend fun exchangeClipboard(text: String?) = guest.exchangeClipboard(text)
    override suspend fun mountAndroidDirectory(treeUri: String?, writable: Boolean) =
        guest.mountAndroidDirectory(treeUri, writable)
    override suspend fun unmountAndroidDirectory() = guest.unmountAndroidDirectory()
    override suspend fun openCapture(source: dev.alr.runtime.CaptureSource) = guest.openCapture(source)
    override suspend fun openPlayback() = guest.openPlayback()
    override suspend fun notifications(events: Boolean, music: Boolean) = guest.notifications(events, music)
    override suspend fun controlMedia(player: String, command: dev.alr.runtime.LinuxMediaCommand) =
        guest.controlMedia(player, command)
    override suspend fun mediaArtwork(uri: String) = guest.mediaArtwork(uri)
    override suspend fun seekMedia(player: String, trackId: String, positionMillis: Long) =
        guest.seekMedia(player, trackId, positionMillis)
    override suspend fun invokeNotificationAction(id: Int, key: String) = guest.invokeNotificationAction(id, key)
    override suspend fun launchApplication(id: String, reuseExisting: Boolean, newWindow: Boolean) =
        guest.launchApplication(id, reuseExisting, newWindow)
    override suspend fun openSharedFile(name: String) = guest.openSharedFile(name)
    override suspend fun windows() = guest.windows()
    override suspend fun openWindow(id: Long, width: Int, height: Int) = guest.openWindow(id, width, height)
    override suspend fun closeWindow(id: Long) = guest.closeWindow(id)
    override suspend fun configure(resources: RuntimeResources) = guest.configure(resources)

    override suspend fun inspect(): RuntimeReport = withContext(Dispatchers.IO) {
        val checks = mutableListOf<RuntimeCheck>()
        fun check(name: String, passed: Boolean, detail: String) {
            checks += RuntimeCheck(name, if (passed) CheckStatus.PASSED else CheckStatus.FAILED, detail)
        }
        check("AVF feature", context.packageManager.hasSystemFeature(
            "android.software.virtualization_framework"), "设备声明的虚拟化能力")
        for (permission in listOf("MANAGE_VIRTUAL_MACHINE", "USE_CUSTOM_VIRTUAL_MACHINE")) {
            check(permission, context.checkSelfPermission("android.permission.$permission") ==
                PackageManager.PERMISSION_GRANTED, "当前应用：${context.packageName}")
        }
        check("AVF APEX", File("/apex/com.android.virt/bin").isDirectory, "/apex/com.android.virt")
        try {
            AvfApi.enableAccess()
            val manager = AvfApi.manager(context)
            check("AVF 系统服务", true, "已从 ASL 进程取得管理入口")
            val capabilities = AvfApi.call(manager, "getCapabilities") as Int
            val flag = manager.javaClass.getField("CAPABILITY_NON_PROTECTED_VM").getInt(null)
            check("非保护 VM", capabilities and flag != 0, "capabilities=$capabilities")
            val customClass = AvfApi.type("VirtualMachineCustomImageConfig")
            AvfApi.type("VirtualMachineCustomImageConfig\$Builder")
                .getMethod("setKernelPath", String::class.java)
            AvfApi.type("VirtualMachineConfig\$Builder")
                .getMethod("setCustomImageConfig", customClass)
            check("自定义镜像 API", true, "内核路径与自定义配置接口存在")
        } catch (e: ReflectiveOperationException) {
            checks += RuntimeCheck("AVF 系统 API", CheckStatus.UNKNOWN, failureMessage(e))
        } catch (e: RuntimeException) {
            checks += RuntimeCheck("AVF 系统 API", CheckStatus.FAILED, failureMessage(e))
        }
        guest.refreshPreparation()
        RuntimeReport(checks)
    }

}

internal fun failureMessage(error: Exception): String {
    val cause = if (error is InvocationTargetException) error.targetException else error
    return "${cause.javaClass.simpleName}: ${cause.message}"
}
