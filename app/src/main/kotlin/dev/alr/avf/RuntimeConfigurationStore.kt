package dev.alr.avf

import android.app.ActivityManager
import android.content.Context
import dev.alr.images.GuestImageStore
import dev.alr.runtime.RuntimeConfiguration
import dev.alr.runtime.RuntimeResources
import dev.alr.runtime.ResourceMode
import dev.alr.runtime.ResourcePolicy

internal class RuntimeConfigurationStore(private val context: Context) {
    private val preferences = context.getSharedPreferences("runtime-resources", Context.MODE_PRIVATE)

    fun read(): RuntimeConfiguration {
        val diskGiB = GuestImageStore(context).diskSizeGiB()
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        val limitMiB = minOf(8192, (memory.totalMem / 1048576 / 2).toInt()).coerceAtLeast(512)
        val automatic = ResourcePolicy.automatic((memory.totalMem / 1048576).toInt(),
            maxOf(diskGiB, preferences.getInt("diskGiB", 0)))
        // Previous versions always saved manual values; upgrades preserve those choices.
        val mode = if (preferences.contains("mode")) ResourceMode.valueOf(preferences.getString("mode", null)!!)
            else if (preferences.contains("memoryMiB") || diskGiB > 0) ResourceMode.MANUAL else ResourceMode.AUTOMATIC
        val resources = if (mode == ResourceMode.AUTOMATIC) automatic else RuntimeResources(
            memoryMiB = preferences.getInt("memoryMiB", minOf(1024, limitMiB)),
            diskGiB = maxOf(diskGiB, preferences.getInt("diskGiB", maxOf(2, diskGiB))), mode = mode)
        return RuntimeConfiguration(resources, maxOf(2, diskGiB), limitMiB, automatic,
            preferences.getString("accountUsername", null), preferences.getBoolean("graphicsRequested", false),
            dev.alr.runtime.DisplaySettings(preferences.getInt("displayScalePercent", 100)))
    }

    fun saveDisplay(settings: dev.alr.runtime.DisplaySettings) {
        check(preferences.edit().putInt("displayScalePercent", settings.scalePercent).commit()) { "显示配置未能保存" }
    }

    fun enableGraphics() {
        check(preferences.edit().putBoolean("graphicsRequested", true).commit()) { "图形组件配置未能保存" }
    }

    fun accountCreated(username: String) {
        check(preferences.edit().putString("accountUsername", username).commit()) { "账户状态未能保存" }
    }

    fun save(resources: RuntimeResources) {
        read().validate(resources)
        check(preferences.edit().putInt("memoryMiB", resources.memoryMiB)
            .putInt("diskGiB", resources.diskGiB).putString("mode", resources.mode.name).commit()) { "资源配置未能保存" }
    }
}
