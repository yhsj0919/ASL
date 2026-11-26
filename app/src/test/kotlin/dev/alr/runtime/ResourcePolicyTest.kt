package dev.alr.runtime

import org.junit.Assert.*
import org.junit.Test

class ResourcePolicyTest {
    @Test fun automaticMemoryLeavesRoomForAndroidAndCapsLargeDevices() {
        for (total in listOf(1024, 2048, 4096, 8192, 16384, 32768)) {
            val value = ResourcePolicy.automatic(total, 0)
            assertTrue(value.memoryMiB in 512..minOf(total / 2, 4096))
            assertEquals(ResourceMode.AUTOMATIC, value.mode)
        }
        assertEquals(4096, ResourcePolicy.automatic(15360, 0).memoryMiB)
    }

    @Test fun automaticModeNeverShrinksExistingDisks() {
        assertEquals(32, ResourcePolicy.automatic(8192, 4).diskGiB)
        assertEquals(64, ResourcePolicy.automatic(8192, 64).diskGiB)
    }

    @Test fun expansionRespectsTheSupportedMaximum() {
        assertEquals(8, ResourcePolicy.expandedDiskGiB(4))
        assertEquals(128, ResourcePolicy.expandedDiskGiB(100))
        assertEquals(128, ResourcePolicy.expandedDiskGiB(128))
    }

    @Test fun sparseFileAllocationDoesNotDetermineGuestFreeSpace() {
        val gib = 1073741824L
        val storage = RuntimeStorage(32*gib, 30*gib, 100*gib,
            guest = GuestStorage(31*gib, 20*gib))
        assertFalse(storage.needsExpansion)
        assertTrue(storage.copy(guest = GuestStorage(31*gib, gib)).needsExpansion)
        assertFalse(storage.copy(guest = null).needsExpansion)
    }
}
