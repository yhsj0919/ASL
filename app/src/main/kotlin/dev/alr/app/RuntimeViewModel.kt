package dev.alr.app

import android.app.Activity
import android.app.Application
import android.widget.Toast
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.alr.runtime.RuntimeBackend
import dev.alr.runtime.RuntimeReport
import dev.alr.runtime.RuntimeConfiguration
import dev.alr.runtime.RuntimeResources
import dev.alr.runtime.RuntimeStorage
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import dev.alr.runtime.SessionPhase
import kotlinx.coroutines.launch
import android.content.Intent

data class RuntimeUiState(
    val applications: List<dev.alr.runtime.LinuxApplication> = emptyList(),
    val report: RuntimeReport? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val configuration: RuntimeConfiguration? = null,
    val notice: String? = null,
    val storage: RuntimeStorage? = null,
)

class RuntimeViewModel(application: Application) : AndroidViewModel(application) {
    private val backend: RuntimeBackend = (application as AlrApplication).runtime
    private val mutableState = MutableStateFlow(RuntimeUiState())
    val state = mutableState.asStateFlow()
    val session = backend.session
    val terminal = (application as AlrApplication).terminal

    fun start() {
        val context = getApplication<Application>()
        context.startForegroundService(Intent(context, RuntimeService::class.java).setAction(RuntimeService.ACTION_START))
    }

    fun stop() {
        val context = getApplication<Application>()
        context.startService(Intent(context, RuntimeService::class.java).setAction(RuntimeService.ACTION_STOP))
    }

    fun installGraphics() {
        val context = getApplication<Application>()
        context.startForegroundService(Intent(context, RuntimeService::class.java).setAction(RuntimeService.ACTION_INSTALL_GRAPHICS))
    }

    init {
        refresh()
        viewModelScope.launch {
            while (isActive) {
                val storage = backend.storage()
                mutableState.value = mutableState.value.copy(storage = storage)
                delay(5000)
            }
        }
        viewModelScope.launch {
            session.map { it.phase }.distinctUntilChanged().drop(1).collect { phase ->
                if (phase == SessionPhase.READY || phase == SessionPhase.STOPPED) {
                    perform { mutableState.value = mutableState.value.copy(configuration = backend.configuration()) }
                }
            }
        }
    }

    fun refresh() = perform {
        mutableState.value = mutableState.value.copy(report = backend.inspect(), configuration = backend.configuration())
    }

    fun loadApplications() = perform {
        val applications = backend.applications()
        (getApplication<Application>() as AlrApplication).windows.updateCatalog(applications)
        mutableState.value = mutableState.value.copy(applications = applications)
    }

    fun launchApplication(activity: Activity, id: String) = perform {
        val existing = backend.launchApplication(id, reuseExisting = true)
        if (existing != null) {
            val window = backend.windows().firstOrNull { it.id == existing }
                ?: error("Linux 窗口已经关闭")
            (getApplication<Application>() as AlrApplication).windows.open(activity, window)
        }
    }

    fun launchNewWindow(id: String) = perform {
        val windows = (getApplication<Application>() as AlrApplication).windows.state
        fun isApplicationWindow(window: dev.alr.runtime.LinuxWindow) =
            window.desktopId == id && window.parentId == null && !window.popup && !window.dialog && !window.modal

        val existingIds = backend.windows().filter(::isApplicationWindow).map { it.id }.toSet()
        backend.launchApplication(id, newWindow = true)
        val opened = withTimeoutOrNull(10_000) {
            windows.first { list -> list.any { isApplicationWindow(it) && it.id !in existingIds } }
        }
        if (opened == null && session.value.graphicsReady) {
            val existingWindowRemains = windows.value.any { isApplicationWindow(it) && it.id in existingIds }
            val message = if (existingWindowRemains) "此应用不支持通过此入口多开，已保留原窗口"
                else "应用未打开新窗口"
            mutableState.value = mutableState.value.copy(notice = message)
            Toast.makeText(getApplication<Application>(), message, Toast.LENGTH_LONG).show()
        }
    }
    fun saveResources(resources: RuntimeResources) = perform {
        backend.configure(resources)
        mutableState.value = mutableState.value.copy(configuration = backend.configuration(), notice = "配置已保存，下次启动生效")
    }

    fun saveDisplay(settings: dev.alr.runtime.DisplaySettings) = perform {
        backend.configureDisplay(settings)
        mutableState.value = mutableState.value.copy(configuration = backend.configuration(), notice = "显示配置已保存，重新打开应用窗口后生效")
    }

    fun initialize(resources: RuntimeResources, account: dev.alr.runtime.AccountCredentials? = null) {
        perform {
            if (session.value.phase == SessionPhase.FAILED) backend.stop()
            backend.configure(resources)
            if (account != null) backend.configureAccount(account)
            mutableState.value = mutableState.value.copy(configuration = backend.configuration())
            start()
        }
    }

    private fun perform(action: suspend () -> Unit) {
        if (mutableState.value.busy) return
        mutableState.value = mutableState.value.copy(busy = true, error = null, notice = null)
        viewModelScope.launch {
            try {
                action()
                val state = mutableState.value
                Log.i("ALR", "checks=${state.report?.checks}")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                mutableState.value = mutableState.value.copy(error = e.message ?: e.javaClass.simpleName)
                Log.e("ALR", "Runtime operation failed", e)
            } finally {
                mutableState.value = mutableState.value.copy(busy = false)
            }
        }
    }
}
