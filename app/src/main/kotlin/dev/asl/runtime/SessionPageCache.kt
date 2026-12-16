// Adapted from Droid-Deck/DroidDeck aeee93a, session/PageCacheTrim.kt (GPL-3.0).
package dev.asl.runtime

import android.util.Log
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal object SessionPageCache {
    private const val TAG = "ASL-PageCache"
    private const val MIN_BYTES = 8L shl 20
    private val worker = Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, TAG).apply { isDaemon = true; priority = Thread.MIN_PRIORITY }
    }
    private val processes = mutableSetOf<Process>()
    private var baseline = -1L
    private var nextScan = 0L
    private var files = emptyList<File>()

    init { System.loadLibrary("aslpagecache") }
    private external fun discard(path: ByteArray): Int

    fun watch(root: File, child: Process) {
        worker.execute {
            if (processes.add(child) && processes.size == 1) poll(root)
        }
    }

    private fun poll(root: File) {
        processes.removeAll { !it.isAlive }
        if (processes.isEmpty()) {
            files = emptyList()
            baseline = -1
            nextScan = 0
            return
        }
        try {
            val mem = File("/proc/meminfo").useLines { lines ->
                lines.filter { it.startsWith("MemFree:") || it.startsWith("Active(file):") ||
                    it.startsWith("Inactive(file):") }.associate {
                    it.substringBefore(':') to it.substringAfter(':').trim().substringBefore(' ').toLong()
                }
            }
            val kb = mem.getValue("Active(file)") + mem.getValue("Inactive(file)")
            if (baseline < 0 || kb < baseline) baseline = kb
            val now = android.os.SystemClock.elapsedRealtime()
            if (now >= nextScan) {
                files = listOf("home/asl/.cache", "var/cache/apt/archives").flatMap { relative ->
                    val dir = File(root, relative)
                    if (!dir.isDirectory || dir.canonicalFile != dir.absoluteFile) emptyList()
                    else Files.walk(dir.toPath()).use { paths ->
                        paths.iterator().asSequence().filter { Files.isRegularFile(it, NOFOLLOW_LINKS) }
                            .map { it.toFile() }.filter { it.length() >= MIN_BYTES }.toList()
                    }
                }
                nextScan = now + 120_000
                Log.d(TAG, "Watching ${files.size} private cache files")
            }
            val growth = kb - baseline
            if (growth >= 256 * 1024 || (mem.getValue("MemFree") < 1024 * 1024 && growth >= 128 * 1024)) {
                val advised = files.count { discard(it.path.toByteArray()) == 0 }
                Log.i(TAG, "File cache grew ${growth / 1024} MiB, advised $advised/${files.size}")
                baseline = kb
            }
        } catch (e: Exception) {
            Log.w(TAG, "Suspending cache monitor for this session", e)
            processes.clear()
            files = emptyList()
            baseline = -1
            nextScan = 0
            return
        }
        worker.schedule({ poll(root) }, 500, TimeUnit.MILLISECONDS)
    }
}
