package dev.asl.runtime

import android.content.Context
import android.system.Os
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

internal object SoftwareTpm {
    private const val statePath = "/var/lib/asl-tpm"
    private data class Session(val process: Process, val directory: File)
    private var session: Session? = null

    private fun preferences(context: Context) =
        context.getSharedPreferences("software-tpm", Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean = preferences(context).getBoolean("enabled", false)

    @Synchronized
    fun configure(context: Context, runtime: UbuntuRuntime, enabled: Boolean) {
        if (enabled) {
            val root = File(context.filesDir, "ubuntu")
            if (!File(root, "usr/bin/swtpm").canExecute() ||
                !File(root, "usr/lib/aarch64-linux-gnu/libtss2-tcti-swtpm.so.0").isFile
            ) {
                val packages = listOf("swtpm", "libtss2-tcti-swtpm0t64")
                val (status, output) = runtime.installApplicationPackages(runtime.aptPackages.installCommand(packages))
                check(status == 0) { "软件 TPM 组件安装失败\n$output" }
            }
            start(context, runtime)
        } else {
            session?.let(::stop)
            session = null
        }
        preferences(context).edit().putBoolean("enabled", enabled).apply()
    }

    @Synchronized
    fun environment(context: Context, runtime: UbuntuRuntime): Map<String, String> {
        if (!enabled(context)) return emptyMap()
        val directory = start(context, runtime).directory
        val tcti = "swtpm:path=/run/${directory.name}/tpm.sock"
        return mapOf("TPM2TOOLS_TCTI" to tcti)
    }

    private fun start(context: Context, runtime: UbuntuRuntime): Session {
        session?.let {
            if (it.process.isAlive) return it
            it.directory.deleteRecursively()
            session = null
        }
        val root = File(context.filesDir, "ubuntu")
        val state = File(root, statePath.removePrefix("/"))
        check(state.mkdirs() || state.isDirectory) { "无法创建软件 TPM 状态目录" }
        Os.chmod(state.path, 448)
        val directory = Files.createTempDirectory(File(root, "run").toPath(), "asl-tpm-").toFile()
        Os.chmod(directory.path, 448)
        val socket = "/run/${directory.name}/tpm.sock"
        val log = File(directory, "swtpm.log")
        val process = try {
            runtime.startSoftwareTpm(statePath, socket, log)
        } catch (error: Exception) {
            directory.deleteRecursively()
            throw error
        }
        val started = Session(process, directory)
        try {
            repeat(40) {
                if (!process.isAlive) error("软件 TPM 启动失败\n${log.readText().trim()}")
                if (File(directory, "tpm.sock").exists() && File(directory, "tpm.sock.ctrl").exists()) {
                    session = started
                    return started
                }
                Thread.sleep(25)
            }
            error("软件 TPM 套接字未就绪")
        } catch (error: Exception) {
            stop(started)
            throw error
        }
    }

    private fun stop(session: Session) {
        session.process.destroy()
        if (!session.process.waitFor(2, TimeUnit.SECONDS)) {
            session.process.destroyForcibly()
            check(session.process.waitFor(2, TimeUnit.SECONDS)) { "软件 TPM 未退出" }
        }
        session.directory.deleteRecursively()
    }
}
