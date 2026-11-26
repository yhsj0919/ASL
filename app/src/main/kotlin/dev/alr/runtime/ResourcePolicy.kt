package dev.alr.runtime

/** Stable limits based on device capacity, rather than momentary free RAM. */
object ResourcePolicy {
    fun automatic(totalMemoryMiB: Int, existingDiskGiB: Int): RuntimeResources {
        val maximum = (totalMemoryMiB / 2).coerceIn(512, 8192)
        val memory = (totalMemoryMiB / 3 / 1024 * 1024).coerceIn(512, minOf(4096, maximum))
        return RuntimeResources(memory, maxOf(32, existingDiskGiB), ResourceMode.AUTOMATIC)
    }

    fun expandedDiskGiB(currentGiB: Int): Int = minOf(128, maxOf(8, currentGiB * 2))
}
