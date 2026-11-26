package dev.alr.avf

import org.junit.Assert.*
import org.junit.Test

class GuestNetworkMonitorTest {
    @Test fun statusCanArriveAcrossConsoleChunks() {
        val monitor = GuestNetworkMonitor()
        assertNull(monitor.consume("ALR_NETWORK_RE".toByteArray()))
        assertEquals("10.0.0.2", monitor.consume("ADY:10.0.0.2\r\n".toByteArray())?.address)
    }

    @Test fun echoedShellCommandsDoNotChangeStatus() {
        val monitor = GuestNetworkMonitor()
        assertNull(monitor.consume("root@alr:~# echo ALR_NETWORK_READY:10.0.0.2\n".toByteArray()))
    }

    @Test fun leaseLossClearsAddressAndRenewalRestoresIt() {
        val monitor = GuestNetworkMonitor()
        assertEquals("10.0.0.2", monitor.consume("ALR_NETWORK_READY:10.0.0.2\n".toByteArray())?.address)
        assertNull(monitor.consume("ALR_NETWORK_FAILED\n".toByteArray())?.address)
        assertEquals("10.0.0.3", monitor.consume("ALR_NETWORK_CONFIGURING\nALR_NETWORK_READY:10.0.0.3\n".toByteArray())?.address)
    }
}
