package dev.asl

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.asl.files.AssociationRow
import org.json.JSONException
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private const val repository = "https://github.com/yhsj0919/ASL"
private val versionPattern = Regex("v?([0-9]+)\\.([0-9]+)\\.([0-9]+)")

internal sealed interface UpdateCheck {
    data object Checking : UpdateCheck
    data object Current : UpdateCheck
    data object Unavailable : UpdateCheck
    data class Available(val tag: String, val apk: String?) : UpdateCheck
}

private fun versionParts(version: String): List<Int>? {
    val fields = versionPattern.matchEntire(version)?.groupValues?.drop(1) ?: return null
    return fields.map { it.toIntOrNull() ?: return null }
}

internal fun checkForAslUpdate(installed: String): UpdateCheck {
    val current = versionParts(installed) ?: return UpdateCheck.Unavailable
    val connection = URL("https://api.github.com/repos/yhsj0919/ASL/releases/latest")
        .openConnection() as HttpURLConnection
    return try {
        connection.connectTimeout = 6000
        connection.readTimeout = 6000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "ASL/$installed")
        if (connection.responseCode != 200) return UpdateCheck.Unavailable
        val release = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        val tag = release.getString("tag_name")
        val latest = versionParts(tag) ?: return UpdateCheck.Unavailable
        val difference = latest.indices.firstOrNull { latest[it] != current[it] }
        if (difference == null || latest[difference] < current[difference]) return UpdateCheck.Current
        val assets = release.optJSONArray("assets")
        val file = "ASL-v${latest.joinToString(".")}.apk"
        val expected = "$repository/releases/download/$tag/$file"
        val apk = (0 until (assets?.length() ?: 0)).any { index ->
            val asset = assets?.optJSONObject(index)
            asset?.optString("name") == file && asset.optString("state") == "uploaded" &&
                asset.optString("browser_download_url") == expected
        }
        UpdateCheck.Available(tag, expected.takeIf { apk })
    } catch (_: IOException) {
        UpdateCheck.Unavailable
    } catch (_: JSONException) {
        UpdateCheck.Unavailable
    } finally {
        connection.disconnect()
    }
}

@Composable
internal fun AboutSettings(version: String, update: UpdateCheck, recheck: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    fun open(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "找不到可打开链接的浏览器", Toast.LENGTH_SHORT).show()
        }
    }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("当前版本 $version")
                Text(when (update) {
                    UpdateCheck.Checking -> "正在检查更新"
                    UpdateCheck.Current -> "暂无更新"
                    UpdateCheck.Unavailable -> "暂时无法检查更新"
                    is UpdateCheck.Available -> "发现新版本 ${update.tag}"
                })
                Button(onClick = recheck, enabled = update != UpdateCheck.Checking) { Text("检查更新") }
                if (update is UpdateCheck.Available) {
                    Button(onClick = { open(update.apk ?: "$repository/releases/tag/${update.tag}") }) {
                        Text(if (update.apk == null) "查看发行版" else "下载更新")
                    }
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column {
                val notesTag = (update as? UpdateCheck.Available)?.tag ?: "v$version"
                AssociationRow("查看更新内容", notesTag) { open("$repository/releases/tag/$notesTag") }
                AssociationRow("GitHub 项目", "›") { open(repository) }
                AssociationRow("发行版本", "›") { open("$repository/releases") }
            }
        }
    }
}
