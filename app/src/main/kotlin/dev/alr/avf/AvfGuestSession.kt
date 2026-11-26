package dev.alr.avf

import android.content.Context
import android.os.ParcelFileDescriptor
import dev.alr.runtime.AccountCredentials
import dev.alr.runtime.GuestStorage
import dev.alr.images.GuestImageStore
import dev.alr.integration.files.AndroidDirectoryServer
import dev.alr.runtime.SessionPhase
import dev.alr.runtime.SessionState
import dev.alr.runtime.PreparationStep
import dev.alr.runtime.StepStatus
import dev.alr.runtime.RuntimeResources
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.InputStream
import java.io.OutputStream

internal class AvfGuestSession(private val context: Context) {
    private val mutableState = MutableStateFlow(SessionState())
    val state = mutableState.asStateFlow()
    private val output = MutableSharedFlow<ByteArray>(extraBufferCapacity = 64)
    val console = output.asSharedFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycle = Mutex()
    private val writer = Mutex()
    private val directoryLock = Mutex()
    private var directoryConnection: dev.alr.runtime.RuntimeConnection? = null
    private var manager: Any? = null
    private var vm: Any? = null
    private var inputStream: InputStream? = null
    private var outputStream: OutputStream? = null
    private var reader: Job? = null
    private var bootTimeout: Job? = null
    private var pendingAccount: AccountCredentials? = null
    private var accountTransfer: Job? = null
    private var lastGuestStorage: GuestStorage? = null
    private var syncAcknowledged: CompletableDeferred<Unit>? = null
    private val vmName = "alr-debian"
    private val configurationStore by lazy { RuntimeConfigurationStore(context) }

    suspend fun configuration() = withContext(Dispatchers.IO) { configurationStore.read() }

    suspend fun enableGraphics() = withContext(Dispatchers.IO) {
        lifecycle.withLock {
            check(vm == null) { "请先停止 Linux，再安装图形组件" }
            configurationStore.enableGraphics()
        }
    }

    suspend fun configureDisplay(settings: dev.alr.runtime.DisplaySettings) = withContext(Dispatchers.IO) {
        configurationStore.saveDisplay(settings)
    }

    private fun graphicsHandle(): Any {
        check(state.value.phase == SessionPhase.READY && state.value.graphicsReady) { "请先安装并启动图形组件" }
        return checkNotNull(vm)
    }

    private fun displayRequest(): org.json.JSONObject {
        val metrics = context.resources.displayMetrics
        return org.json.JSONObject().put("width", metrics.widthPixels).put("height", metrics.heightPixels)
            .put("dpi", configurationStore.read().display.dpi(metrics.densityDpi))
    }

    suspend fun applications() = withContext(Dispatchers.IO) {
        GraphicsBridge.applications(graphicsHandle(), displayRequest())
    }

    suspend fun exchangeClipboard(text: String?) = withContext(Dispatchers.IO) {
        GraphicsBridge.exchangeClipboard(graphicsHandle(), text)
    }

    suspend fun openCapture(source: dev.alr.runtime.CaptureSource) = withContext(Dispatchers.IO) {
        GraphicsBridge.openCapture(graphicsHandle(), source)
    }

    suspend fun openPlayback() = withContext(Dispatchers.IO) {
        GraphicsBridge.openPlayback(graphicsHandle())
    }

    suspend fun notifications(events: Boolean, music: Boolean) = withContext(Dispatchers.IO) {
        GraphicsBridge.notifications(graphicsHandle(), events, music)
    }

    suspend fun controlMedia(player: String, command: dev.alr.runtime.LinuxMediaCommand) = withContext(Dispatchers.IO) {
        GraphicsBridge.controlMedia(graphicsHandle(), player, command)
    }

    suspend fun mediaArtwork(uri: String) = withContext(Dispatchers.IO) {
        GraphicsBridge.mediaArtwork(graphicsHandle(), uri)
    }

    suspend fun seekMedia(player: String, trackId: String, positionMillis: Long) = withContext(Dispatchers.IO) {
        GraphicsBridge.seekMedia(graphicsHandle(), player, trackId, positionMillis)
    }

    suspend fun invokeNotificationAction(id: Int, key: String) = withContext(Dispatchers.IO) {
        GraphicsBridge.invokeNotificationAction(graphicsHandle(), id, key)
    }

    suspend fun mountAndroidDirectory(treeUri: String?, writable: Boolean) = withContext(Dispatchers.IO) {
        directoryLock.withLock {
            check(state.value.phase == SessionPhase.READY) { "请先启动 Debian" }
            val handle = checkNotNull(vm)
            check(GraphicsBridge.directoryStatus(handle, 'U')) { "无法卸载原共享目录" }
            directoryConnection?.close()
            val server = AndroidDirectoryServer(context.contentResolver, treeUri?.let(android.net.Uri::parse), writable)
            val connection = GraphicsBridge.directoryConnection(handle, if (writable) 'W' else 'M')
            directoryConnection = connection
            scope.launch {
                connection.use {
                    try { server.serve(it.input, it.output) }
                    catch (e: Exception) { android.util.Log.w("ALR", "Directory stream ended", e) }
                }
            }
            try {
                check(GraphicsBridge.directoryStatus(handle, 'S')) { "Debian 无法挂载 Android 目录" }
            } catch (e: Exception) {
                connection.close()
                directoryConnection = null
                throw e
            }
        }
    }

    suspend fun unmountAndroidDirectory() = withContext(Dispatchers.IO) {
        directoryLock.withLock {
            val handle = vm
            if (handle != null && state.value.phase == SessionPhase.READY) {
                check(GraphicsBridge.directoryStatus(handle, 'U')) { "无法卸载 Android 目录" }
            }
            directoryConnection?.close()
            directoryConnection = null
        }
    }

    suspend fun launchApplication(id: String, reuseExisting: Boolean, newWindow: Boolean) = withContext(Dispatchers.IO) {
        GraphicsBridge.launch(graphicsHandle(), id, displayRequest(), reuseExisting, newWindow)
    }

    suspend fun openSharedFile(name: String) = withContext(Dispatchers.IO) {
        GraphicsBridge.openSharedFile(graphicsHandle(), name, displayRequest())
    }

    suspend fun windows() = withContext(Dispatchers.IO) {
        if (vm == null || !state.value.graphicsReady) emptyList() else GraphicsBridge.windows(graphicsHandle())
    }

    suspend fun openWindow(id: Long, width: Int, height: Int) = withContext(Dispatchers.IO) {
        GraphicsBridge.open(graphicsHandle(), id)
    }

    suspend fun closeWindow(id: Long) = withContext(Dispatchers.IO) {
        val handle = vm ?: return@withContext
        if (state.value.graphicsReady) GraphicsBridge.close(handle, id)
    }
    suspend fun configureAccount(account: AccountCredentials) = withContext(Dispatchers.IO) {
        lifecycle.withLock {
            check(vm == null) { "请先停止 Debian，再配置初始化账户" }
            check(configurationStore.read().accountUsername == null) { "账户已创建，请在 Debian 内使用 passwd 修改密码" }
            pendingAccount = account
        }
    }

    private fun transferAccount(handle: Any) {
        if (accountTransfer != null) return
        val account = pendingAccount ?: return
        accountTransfer = scope.launch {
            try {
                val descriptor = AvfApi.call(handle, "connectVsock", Long::class.javaPrimitiveType!! to 4052L) as ParcelFileDescriptor
                val bytes = "${account.username}\n${account.password}\n".toByteArray()
                try { ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { it.write(bytes) } }
                finally { bytes.fill(0) }
            } catch (e: Exception) {
                fail("账户配置未能交给 Guest，请停止后重新初始化：${failureMessage(e)}")
            }
        }
    }

    suspend fun storage() = withContext(Dispatchers.IO) {
        val storage = GuestImageStore(context).storage().copy(guest = lastGuestStorage)
        val handle = vm
        if (handle == null || state.value.phase != SessionPhase.READY) return@withContext storage
        try {
            val guest = GuestStorageClient.read(handle)
            lastGuestStorage = guest
            storage.copy(guest = guest, guestIsLive = true)
        } catch (e: Exception) {
            storage.copy(guestError = e.cause?.message ?: e.message ?: "Guest 存储状态暂不可用")
        }
    }

    suspend fun configure(resources: RuntimeResources) = withContext(Dispatchers.IO) {
        lifecycle.withLock {
            check(vm == null && state.value.phase in listOf(SessionPhase.STOPPED, SessionPhase.FAILED)) {
                "请先停止 Debian，再修改资源配置"
            }
            configurationStore.save(resources)
        }
    }

    fun refreshPreparation() {
        if (state.value.phase == SessionPhase.STOPPED) {
            val images = GuestImageStore(context)
            mutableState.value = state.value.copy(preparation = images.preparationStatus(), initialized = images.isInitialized(),
                username = configurationStore.read().accountUsername ?: "root")
        }
    }

    private fun updateStep(step: PreparationStep, status: StepStatus,
        phase: SessionPhase, message: String = step.title, bytes: Long = 0, total: Long = 0) {
        mutableState.value = state.value.copy(phase = phase, message = message,
            downloadedBytes = bytes, totalBytes = total,
            preparation = state.value.preparation.map { if (it.step == step) it.copy(status = status) else it })
    }

    private fun fail(message: String) {
        mutableState.value = state.value.copy(phase = SessionPhase.FAILED, message = message,
            preparation = state.value.preparation.map {
                if (it.status == StepStatus.IN_PROGRESS) it.copy(status = StepStatus.FAILED) else it
            })
    }

    suspend fun start() = withContext(Dispatchers.IO) {
        lifecycle.withLock {
            if (vm != null) return@withLock
            mutableState.value = SessionState(SessionPhase.PREPARING, "准备 Debian；首次下载约 375 MB",
                initialized = state.value.initialized)
            try {
                check(pendingAccount != null || configurationStore.read().accountUsername != null) { "请先在初始化页面设置账号和密码" }
                AvfApi.enableAccess()
                val mgr = AvfApi.manager(context)
                manager = mgr
                val previous = AvfApi.call(mgr, "get", String::class.java to vmName)
                if (previous != null) {
                    stopVm(previous)
                    AvfApi.call(mgr, "delete", String::class.java to vmName)
                }
                val resources = configurationStore.read().resources
                val images = GuestImageStore(context).prepare(resources.diskGiB) { progress ->
                    updateStep(progress.step, progress.status, SessionPhase.PREPARING,
                        progress.message, progress.bytes, progress.total)
                }
                updateStep(PreparationStep.START_GUEST, StepStatus.IN_PROGRESS, SessionPhase.STARTING,
                    "启动 Debian，首次解包可能需要一分钟")
                val custom = AvfApi.customBuilder()
                AvfApi.enableNetwork(custom)
                AvfApi.call(custom, "setName", String::class.java to vmName)
                AvfApi.call(custom, "setKernelPath", String::class.java to images.kernel.path)
                AvfApi.call(custom, "setInitrdPath", String::class.java to images.initrd.path)
                for (param in listOf("console=hvc0", "panic=0", "quiet")) {
                    AvfApi.call(custom, "addParam", String::class.java to param)
                }
                AvfApi.call(custom, "addParam", String::class.java to "alr.epoch=${System.currentTimeMillis() / 1000}")
                if (configurationStore.read().graphicsRequested) AvfApi.call(custom, "addParam", String::class.java to "alr.graphics=1")
                if (images.needsResize) AvfApi.call(custom, "addParam", String::class.java to "alr.resize=1")
                val diskType = AvfApi.type("VirtualMachineCustomImageConfig\$Disk")
                val rootDisk = diskType.getMethod("RWDisk", String::class.java).invoke(null, images.rootDisk.path)
                val archive = diskType.getMethod("RODisk", String::class.java).invoke(null, images.archiveDisk.path)
                AvfApi.call(custom, "addDisk", diskType to rootDisk)
                AvfApi.call(custom, "addDisk", diskType to archive)
                val builder = AvfApi.configBuilder(context)
                AvfApi.call(builder, "setCustomImageConfig",
                    AvfApi.type("VirtualMachineCustomImageConfig") to AvfApi.call(custom, "build"))
                AvfApi.call(builder, "setProtectedVm", Boolean::class.javaPrimitiveType!! to false)
                AvfApi.call(builder, "setMemoryBytes", Long::class.javaPrimitiveType!! to resources.memoryMiB.toLong() * 1024 * 1024)
                AvfApi.call(builder, "setDebugLevel", Int::class.javaPrimitiveType!! to 1)
                AvfApi.call(builder, "setConsoleInputDevice", String::class.java to "hvc0")
                AvfApi.call(builder, "setConnectVmConsole", Boolean::class.javaPrimitiveType!! to false)
                AvfApi.call(builder, "setVmOutputCaptured", Boolean::class.javaPrimitiveType!! to true)
                AvfApi.call(builder, "setVmConsoleInputSupported", Boolean::class.javaPrimitiveType!! to true)
                val handle = AvfApi.call(mgr, "create", String::class.java to vmName,
                    AvfApi.type("VirtualMachineConfig") to AvfApi.call(builder, "build"))!!
                vm = handle
                inputStream = AvfApi.call(handle, "getConsoleOutput") as InputStream
                outputStream = AvfApi.call(handle, "getConsoleInput") as OutputStream
                readConsole(handle, inputStream!!)
                AvfApi.call(handle, "run")
                bootTimeout = scope.launch {
                    delay(600000)
                    if (vm === handle && state.value.phase == SessionPhase.STARTING) {
                        fail("系统准备超过 10 分钟，请检查终端的下载和安装日志后停止重试")
                    }
                }
            } catch (e: Exception) {
                releaseVm()
                if (e is CancellationException) {
                    mutableState.value = state.value.copy(phase = SessionPhase.STOPPED, message = "准备已暂停，可继续",
                        preparation = state.value.preparation.map {
                            if (it.status == StepStatus.IN_PROGRESS) it.copy(status = StepStatus.PAUSED) else it
                        })
                    throw e
                }
                fail(failureMessage(e))
                throw e
            }
        }
    }

    private fun readConsole(handle: Any, input: InputStream) {
        reader = scope.launch {
            val logFile = File(context.filesDir, "debian-console.log")
            val network = GuestNetworkMonitor()
            try {
                logFile.outputStream().use { log ->
                    val buffer = ByteArray(8192)
                    var tail = ""
                    var accountRecorded = false
                    while (vm === handle) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        val bytes = buffer.copyOf(count)
                        if (log.channel.position() + count > 2 * 1024 * 1024) {
                            log.channel.truncate(0)
                            log.channel.position(0)
                        }
                        log.write(bytes)
                        log.flush()
                        output.emit(bytes)
                        network.consume(bytes)?.let { status ->
                            mutableState.value = state.value.copy(network = status)
                        }
                        tail = (tail + String(bytes, Charsets.UTF_8)).takeLast(4096)
                        if (tail.contains("ALR_ACCOUNT_WAITING")) transferAccount(handle)
                        if (!accountRecorded) Regex("ALR_ACCOUNT_READY:([a-z_][a-z0-9_-]*)").find(tail)?.let {
                            configurationStore.accountCreated(it.groupValues[1])
                            pendingAccount = null
                            accountRecorded = true
                        }
                        if (tail.contains("ALR_SYSTEM_INSTALLING") && state.value.phase == SessionPhase.STARTING) {
                            mutableState.value = state.value.copy(message = "首次下载并安装 systemd、sudo、登录组件与中文支持，请保持联网")
                        }
                        if (tail.contains("ALR_LANGUAGE_INSTALLING") && state.value.phase == SessionPhase.STARTING) {
                            mutableState.value = state.value.copy(message = "下载并配置中文语言包与字体，请保持联网")
                        }
                        if (tail.contains("ALR_SYSTEMD_READY")) mutableState.value = state.value.copy(systemd = true)
                        if (tail.contains("ALR_GRAPHICS_READY")) mutableState.value = state.value.copy(graphicsReady = true)
                        if (tail.contains("ALR_GRAPHICS_INSTALLING") && state.value.phase == SessionPhase.STARTING) {
                            mutableState.value = state.value.copy(message = "下载并安装或更新图形应用组件，请保持联网")
                        }
                        Regex("ALR_GUEST_USER:([a-z_][a-z0-9_-]*)").findAll(tail).lastOrNull()?.let {
                            mutableState.value = state.value.copy(username = it.groupValues[1])
                        }
                        if (state.value.phase == SessionPhase.STARTING && tail.contains("ALR_GUEST_READY")) {
                            GuestImageStore(context).markInitialized()
                            updateStep(PreparationStep.START_GUEST, StepStatus.COMPLETED, SessionPhase.READY, "Debian 终端已就绪")
                            mutableState.value = state.value.copy(initialized = true)
                        }
                        if (state.value.phase == SessionPhase.STARTING && tail.contains("ALR_SYSTEM_INSTALL_FAILED")) {
                            fail("安装 Debian 基础依赖失败，请检查网络后重试")
                        }
                        if (tail.contains("ALR_BOOT_FAILED")) {
                            fail("Guest 初始化失败，终端保留了恢复 shell 和日志")
                        }
                        if (tail.contains("\nALR_DISK_SYNCED\r\n")) syncAcknowledged?.complete(Unit)
                    }
                }
                if (vm === handle && state.value.phase != SessionPhase.STOPPING) {
                    fail("Guest 控制台已关闭，请停止后重试")
                }
            } catch (e: java.io.IOException) {
                if (vm === handle && state.value.phase != SessionPhase.STOPPING) {
                    fail("控制台读取失败：${e.message}")
                }
            }
        }
    }

    suspend fun send(bytes: ByteArray) = withContext(Dispatchers.IO) {
        writer.withLock {
            val stream = checkNotNull(outputStream) { "Guest 控制台尚未连接" }
            stream.write(bytes)
            stream.flush()
        }
    }

    suspend fun stop() = withContext(Dispatchers.IO) {
        lifecycle.withLock {
            if (vm == null) {
                mutableState.value = state.value.copy(phase = SessionPhase.STOPPED)
                return@withLock
            }
            val ready = state.value.phase == SessionPhase.READY
            mutableState.value = state.value.copy(phase = SessionPhase.STOPPING, message = "正在关闭 Debian 服务并卸载文件系统")
            try {
                if (state.value.systemd) {
                    val running = vm!!.javaClass.getField("STATUS_RUNNING").getInt(null)
                    if (AvfApi.call(vm!!, "getStatus") == running) {
                        val descriptor = AvfApi.call(vm!!, "connectVsock", Long::class.javaPrimitiveType!! to 4051L) as ParcelFileDescriptor
                        ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { it.write('P'.code) }
                        withTimeout(60000) {
                            while (AvfApi.call(vm!!, "getStatus") == running) delay(250)
                        }
                    }
                } else if (ready) {
                    val ack = CompletableDeferred<Unit>()
                    syncAcknowledged = ack
                    send(byteArrayOf(3))
                    delay(200)
                    send("history -a; sync; printf '\\nALR_DISK_SYNCED\\n'\r".toByteArray())
                    withTimeout(5000) { ack.await() }
                }
                releaseVm()
                mutableState.value = state.value.copy(phase = SessionPhase.STOPPED, message = "Debian 已停止",
                    network = dev.alr.runtime.GuestNetwork())
            } catch (e: Exception) {
                fail("停止失败，VM 状态未确认：${failureMessage(e)}")
                throw e
            } finally {
                syncAcknowledged = null
            }
        }
    }

    private fun stopVm(handle: Any) {
        val running = handle.javaClass.getField("STATUS_RUNNING").getInt(null)
        if (AvfApi.call(handle, "getStatus") == running) AvfApi.call(handle, "stop")
    }

    private fun releaseVm() {
        bootTimeout?.cancel()
        accountTransfer?.cancel()
        accountTransfer = null
        pendingAccount = null
        val handle = vm ?: return
        stopVm(handle)
        directoryConnection?.close()
        directoryConnection = null
        AvfApi.call(manager!!, "delete", String::class.java to vmName)
        vm = null
        inputStream?.close()
        outputStream?.close()
        reader?.cancel()
        inputStream = null
        outputStream = null
    }
}
