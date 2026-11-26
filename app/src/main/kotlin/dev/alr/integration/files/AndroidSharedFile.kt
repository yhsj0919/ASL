package dev.alr.integration.files

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun copySharedFile(context: Context, source: Uri, tree: Uri?): String =
    withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        fun displayName(uri: Uri) = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }

        val name = displayName(source)?.substringAfterLast('/')?.filterNot(Char::isISOControl)
            ?.take(60)?.takeIf { it.isNotBlank() } ?: "文件"
        val copyName = "ASL-" + UUID.randomUUID().toString().take(8) + "-" + name
        val input = resolver.openInputStream(source) ?: error("无法读取分享的文件")
        input.use {
            if (tree == null) {
                check(Environment.isExternalStorageManager()) { "请先授权访问全部目录" }
                val file = File(Environment.getExternalStorageDirectory(), copyName)
                check(file.createNewFile()) { "无法创建文件副本" }
                try {
                    file.outputStream().use { output -> input.copyTo(output) }
                    file.name
                } catch (error: Exception) {
                    file.delete()
                    throw error
                }
            } else {
                val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                val file = DocumentsContract.createDocument(resolver, root,
                    resolver.getType(source) ?: "application/octet-stream", copyName) ?: error("无法创建文件副本")
                try {
                    val output = resolver.openOutputStream(file) ?: error("无法写入文件副本")
                    output.use { input.copyTo(it) }
                    displayName(file) ?: copyName
                } catch (error: Exception) {
                    DocumentsContract.deleteDocument(resolver, file)
                    throw error
                }
            }
        }
    }