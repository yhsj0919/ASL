package dev.asl.audio

import android.content.Context
import android.util.Log
import kotlinx.coroutines.*
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream
import java.io.File
import java.util.concurrent.TimeUnit

internal object LinuxAudioOutput {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var configuration: Pair<Boolean, Boolean>? = null
    private var process: Process? = null
    private var recovery: Job? = null

    fun socket(context: Context) = File(context.filesDir, "ubuntu/run/asl-audio/pulse")
    private fun settings(context: Context) = context.getSharedPreferences("audio_output", Context.MODE_PRIVATE)
    fun enabled(context: Context) = settings(context).getBoolean("enabled", false)

    fun setEnabled(context: Context, enabled: Boolean) {
        settings(context).edit().putBoolean("enabled", enabled).apply()
        applySettings(context)
    }

    fun ensureRunning(context: Context) {
        context.contentResolver.call(
            android.net.Uri.parse("content://${context.packageName}.audio"), "ensureRunning", null, null,
        )
    }

    // DroidDeck 0.8.0 PulseAudioComponent (GPL-3.0), adapted to ASL's child process.
    private val retryMs = longArrayOf(250, 1_000, 2_000, 4_000)

    fun applySettings(context: Context) {
        val app = context.applicationContext
        scope.launch {
            val desired = enabled(app) to LinuxMicrophone.enabled(app)
            if (desired == configuration && recovery?.isActive == true) return@launch
            recovery?.cancel()
            process?.let {
                it.destroy()
                if (!it.waitFor(2, TimeUnit.SECONDS)) it.destroyForcibly().waitFor()
            }
            process = null
            socket(app).delete()
            configuration = desired
            if (!desired.first && !desired.second) return@launch
            if (!File(app.filesDir, "ubuntu/usr/bin/bash").isFile) return@launch
            recovery = scope.launch { supervise(app, desired.first, desired.second) }
        }
    }

    private suspend fun supervise(app: Context, output: Boolean, input: Boolean) {
        var failures = 0
        var standard = false
        while (currentCoroutineContext().isActive) {
            try {
                configureAlsa(app)
                val child = start(app, output, input, standard)
                process = child
                val began = android.os.SystemClock.elapsedRealtime()
                // Wait outside the serial dispatcher so a settings change can stop this child.
                val healthy = withContext(Dispatchers.IO) {
                    !child.waitFor(5, TimeUnit.SECONDS) && socket(app).exists()
                }
                val status = withContext(Dispatchers.IO) { child.waitFor() }
                currentCoroutineContext().ensureActive()
                process = null
                val elapsed = android.os.SystemClock.elapsedRealtime() - began
                Log.w("ASL", "PulseAudio exited status=$status standard=$standard elapsedMs=$elapsed")
                if (healthy) {
                    failures = 0
                    continue
                }
            } catch (e: java.io.IOException) {
                Log.e("ASL", "PulseAudio launch failed", e)
            }
            if (failures >= retryMs.size) {
                Log.e("ASL", "Audio startup retries exhausted, waiting for next session or settings change")
                return
            }
            standard = output
            delay(retryMs[failures++])
        }
    }


    private fun configureAlsa(context: Context) {
        val directory = File(context.filesDir, "ubuntu/etc/alsa/conf.d")
        val example = File(directory, "99-pulseaudio-default.conf.example")
        val target = File(directory, "99-asl-pulse.conf")
        if (example.isFile && !target.exists()) {
            try {
                example.copyTo(target)
            } catch (error: java.io.IOException) {
                Log.w("ASL", "Could not set the Ubuntu ALSA output", error)
            }
        }
    }

    private fun start(context: Context, output: Boolean, input: Boolean, standard: Boolean): Process {
        val home = File(context.filesDir, "pulse-output").apply { mkdirs() }
        val modules = File(home, "modules")
        val marker = File(home, "pulse-17.0-asl1")
        val selected = setOf("module-native-protocol-unix.so", "libprotocol-native.so",
            "module-aaudio-classic-sink.so", "module-pipe-source.so")
        if (!marker.isFile || selected.any { !File(modules, it).isFile }) {
            marker.delete()
            val pending = selected.toMutableSet()
            modules.mkdirs()
            context.assets.open("runtime/pulseaudio.tzst").use { archive ->
                TarArchiveInputStream(ZstdCompressorInputStream(archive.buffered())).use { tar ->
                    while (true) {
                        val entry = tar.nextEntry ?: break
                        val name = entry.name.substringAfterLast('/')
                        if (entry.isFile && pending.remove(name)) File(modules, name).outputStream().use { tar.copyTo(it) }
                    }
                }
            }
            if (pending.isNotEmpty()) throw java.io.IOException("PulseAudio component incomplete")
            File(home, "droiddeck-c6169cba-pipe-source").delete()
            marker.writeText("")
        }
        val socket = socket(context)
        socket.parentFile.mkdirs()
        socket.delete()
        // Keep client volume changes separate from Android's media volume.
        val daemonConfig = File(home, ".config/pulse/daemon.conf")
        daemonConfig.parentFile.mkdirs()
        daemonConfig.writeText("flat-volumes = no\n")
        val config = File(home, "default.pa")
        LinuxMicrophone.pipe(context).delete()
        config.writeText(buildList {
            add("load-module module-native-protocol-unix auth-anonymous=1 auth-cookie-enabled=0 socket=${socket.path}")
            if (output) {
                val mode = if (standard) " performance_mode=0" else ""
                add("load-module module-aaudio-classic-sink sink_name=ASL$mode")
                add("set-default-sink ASL")
                add("set-sink-volume ASL 65536")
            }
            if (input) {
                add("load-module module-pipe-source source_name=asl_microphone file=${LinuxMicrophone.pipe(context).path} format=s16le rate=48000 channels=1")
                add("set-default-source asl_microphone")
            }
        }.joinToString("\n", postfix = "\n"))
        val native = context.applicationInfo.nativeLibraryDir
        return ProcessBuilder("/system/bin/linker64", "$native/libpulseaudio.so",
            "--disable-shm=true", "--fail=true", "-n", "--file=${config.path}",
            "--daemonize=false", "--use-pid-file=false", "--exit-idle-time=-1",
            "--dl-search-path=${modules.path}", "--log-level=info")
            .directory(home).redirectErrorStream(true).redirectOutput(File(home, "pulse.log"))
            .also {
                it.environment()["LD_LIBRARY_PATH"] = "$native:${modules.path}"
                it.environment()["HOME"] = home.path
                it.environment()["TMPDIR"] = home.path
            }.start()
    }
}
