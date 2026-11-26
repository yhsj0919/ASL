package dev.alr.runtime

import org.junit.Test

class RuntimeConfigurationTest {
    private val configuration = RuntimeConfiguration(RuntimeResources(2048, 8), minimumDiskGiB = 8, maximumMemoryMiB = 4096)

    @Test(expected = IllegalArgumentException::class)
    fun shrinkingAnExistingDiskIsRejected() {
        configuration.validate(RuntimeResources(2048, 4))
    }

    @Test(expected = IllegalArgumentException::class)
    fun memoryAboveTheHostLimitIsRejected() {
        configuration.validate(RuntimeResources(8192, 8))
    }

    @Test(expected = IllegalArgumentException::class)
    fun unusablySmallMemoryIsRejected() {
        configuration.validate(RuntimeResources(128, 8))
    }

    @Test fun growingDiskAndChangingMemoryIsAllowed() {
        configuration.validate(RuntimeResources(4096, 16))
    }
}
