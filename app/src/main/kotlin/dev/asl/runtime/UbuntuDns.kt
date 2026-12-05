package dev.asl.runtime

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.system.Os
import android.util.Log
import java.io.File

internal object UbuntuDns {
    private var watching = false

    @Synchronized fun watch(context: Context) {
        if (watching) return
        val app = context.applicationContext
        val manager = app.getSystemService(ConnectivityManager::class.java)
        manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                if (network == manager.activeNetwork) write(File(app.filesDir, "ubuntu"), properties)
            }
        })
        watching = true
    }

    fun refresh(context: Context, system: File) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val network = manager.activeNetwork ?: return
        manager.getLinkProperties(network)?.let { write(system, it) }
    }

    private fun write(system: File, properties: LinkProperties) {
        val servers = properties.dnsServers.mapNotNull { it.hostAddress }.distinct().take(3)
        val directory = File(system, "etc")
        if (servers.isEmpty() || !directory.isDirectory) return
        val destination = File(directory, "resolv.conf")
        try {
            val current = if (destination.isFile) destination.readText() else ""
            val content = buildString {
                for (server in servers) appendLine("nameserver $server")
                current.lineSequence().filter {
                    it.isNotBlank() && it.trimStart().split(Regex("\\s+"), limit = 2).first() != "nameserver"
                }.forEach { appendLine(it) }
            }
            if (current == content) return
            val pending = File.createTempFile(".asl-resolv-", ".conf", directory)
            try {
                pending.writeText(content)
                Os.rename(pending.path, destination.path)
            } finally {
                pending.delete()
            }
        } catch (error: Exception) {
            Log.w("ASL", "Could not update Ubuntu DNS", error)
        }
    }
}
