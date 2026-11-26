package dev.alr.integration.files

import android.content.ContentResolver
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.system.ErrnoException
import android.system.Os
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/** 9P2000.L view of an Android directory grant. Paths are resolved through the provider. */
class AndroidDirectoryServer(private val resolver: ContentResolver, private val tree: Uri?,
    private val writable: Boolean) {
    private data class Entry(val id: String, val name: String, val directory: Boolean, val size: Long)
    private data class Fid(val entry: Entry, val parent: Entry? = null)
    private class Failure(val errno: Int) : Exception()
    private val storage = if (tree == null) {
        check(Environment.isExternalStorageManager()) { "请先授权访问所有文件" }
        Environment.getExternalStorageDirectory().canonicalFile
    } else null
    private val root = Entry(storage?.path ?: DocumentsContract.getTreeDocumentId(checkNotNull(tree)), "/", true, 0)
    private val fids = mutableMapOf<Int, Fid>()
    private val ids = mutableMapOf<String, Long>()
    private var msize = 65536

    private fun uri(entry: Entry) = DocumentsContract.buildDocumentUriUsingTree(checkNotNull(tree), entry.id)
    private fun file(path: String): File {
        if (!Environment.isExternalStorageManager()) throw Failure(13)
        val base = checkNotNull(storage)
        val target = File(path).canonicalFile
        if (target.path != path || (target != base && !target.path.startsWith(base.path + "/"))) throw Failure(13)
        return target
    }
    private fun entry(file: File) = Entry(file.path, file.name, file.isDirectory, file.length())
    private fun open(entry: Entry, write: Boolean): ParcelFileDescriptor {
        if (storage != null) return ParcelFileDescriptor.open(file(entry.id),
            if (write) ParcelFileDescriptor.MODE_READ_WRITE else ParcelFileDescriptor.MODE_READ_ONLY)
        return resolver.openFileDescriptor(uri(entry), if (write) "rw" else "r") ?: throw Failure(5)
    }
    private fun children(entry: Entry): List<Entry> {
        if (!entry.directory) throw Failure(20)
        if (storage != null) return file(entry.id).listFiles()?.mapNotNull { child ->
            if (child.canonicalPath == child.path && child.canRead() && (child.isDirectory || child.isFile)) entry(child)
            else null
        } ?: throw Failure(13)
        val target = DocumentsContract.buildChildDocumentsUriUsingTree(tree, entry.id)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
        return resolver.query(target, columns, null, null, null)?.use { rows ->
            buildList {
                while (rows.moveToNext()) add(Entry(rows.getString(0), rows.getString(1),
                    rows.getString(2) == Document.MIME_TYPE_DIR, rows.getLong(3)))
            }
        } ?: throw Failure(5)
    }

    private fun name(value: String): String {
        if (value.isEmpty() || value == "." || value == ".." || '/' in value || '\u0000' in value) throw Failure(22)
        return value
    }

    private fun requireWrite() { if (!writable) throw Failure(30) }
    private fun fid(id: Int) = fids[id] ?: throw Failure(9)
    private fun buffer(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
    private fun ByteBuffer.string(): String = ByteArray(short.toInt() and 65535).also { get(it) }.decodeToString()
    private fun ByteBuffer.string(value: String) {
        val bytes = value.encodeToByteArray()
        putShort(bytes.size.toShort())
        put(bytes)
    }
    private fun ByteBuffer.qid(entry: Entry) {
        put(if (entry.directory) 0x80.toByte() else 0)
        putInt(0)
        putLong(ids.getOrPut(entry.id) { ids.size.toLong() + 1 })
    }

    fun serve(input: InputStream, output: OutputStream) {
        while (true) {
            val header = input.readNBytes(7)
            if (header.size == 1 && header[0] == 'E'.code.toByte()) error("Debian 无法挂载 9P 目录")
            if (header.isEmpty()) return
            if (header.size != 7) throw EOFException()
            val request = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val size = request.int
            require(size in 7..msize) { "Invalid 9P frame size" }
            val type = request.get().toInt() and 255
            val tag = request.short
            val body = input.readNBytes(size - 7)
            if (body.size != size - 7) throw EOFException()
            val payload = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
            val reply = buffer(msize)
            reply.position(7)
            var response = type + 1
            try {
                handle(type, payload, reply)
            } catch (e: Exception) {
                val errno = when (e) {
                    is Failure -> e.errno
                    is ErrnoException -> e.errno
                    is SecurityException -> 13
                    is java.io.FileNotFoundException -> 2
                    is java.nio.BufferUnderflowException, is IllegalArgumentException -> 22
                    is java.io.IOException, is UnsupportedOperationException -> 5
                    else -> throw e
                }
                response = 7
                reply.position(7)
                reply.putInt(errno)
            }
            val length = reply.position()
            reply.putInt(0, length)
            reply.put(4, response.toByte())
            reply.putShort(5, tag)
            output.write(reply.array(), 0, length)
            output.flush()
        }
    }

    private fun handle(type: Int, input: ByteBuffer, out: ByteBuffer) {
        when (type) {
            100 -> {
                val requested = input.int
                val version = input.string()
                require(requested >= 256)
                msize = minOf(requested, 65536)
                fids.clear()
                out.putInt(msize)
                out.string(if (version == "9P2000.L") version else "unknown")
            }
            104 -> { fids[input.int] = Fid(root); out.qid(root) }
            8 -> {
                out.putInt(0x01021997).putInt(4096)
                repeat(6) { out.putLong(0) }
                out.putInt(255)
            }
            108, 50 -> Unit // Flush and fsync. Operations are processed serially; writes close their descriptor.
            110 -> {
                var current = fid(input.int)
                val target = input.int
                val count = input.short.toInt() and 65535
                require(count <= 16)
                val walked = mutableListOf<Entry>()
                for (index in 0 until count) {
                    val segment = input.string()
                    val entry = when (segment) {
                        "." -> current.entry
                        ".." -> throw Failure(2)
                        else -> children(current.entry).firstOrNull { it.name == name(segment) }
                    } ?: break
                    if (segment != ".") current = Fid(entry, current.entry)
                    walked.add(entry)
                }
                if (count > 0 && walked.isEmpty()) throw Failure(2)
                if (walked.size == count) fids[target] = current
                out.putShort(walked.size.toShort())
                walked.forEach { out.qid(it) }
            }
            12 -> {
                val entry = fid(input.int).entry
                val flags = input.int
                if (flags and 3 != 0 || flags and 512 != 0) requireWrite()
                if (flags and 512 != 0) resize(entry, 0)
                out.qid(entry)
                out.putInt(0)
            }
            14 -> {
                requireWrite()
                val id = input.int
                val parent = fid(id).entry
                val fileName = name(input.string())
                if (children(parent).any { it.name == fileName }) throw Failure(17)
                val created = create(parent, fileName, "application/octet-stream")
                fids[id] = Fid(created, parent)
                out.qid(created)
                out.putInt(0)
            }
            24 -> {
                val entry = fid(input.int).entry
                val size = if (entry.directory) 0 else if (storage != null) file(entry.id).length()
                else resolver.query(uri(entry), arrayOf(Document.COLUMN_SIZE),
                    null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else throw Failure(2) } ?: throw Failure(5)
                out.putLong(0x7ff)
                out.qid(entry)
                out.putInt(if (entry.directory) { if (writable) 16895 else 16749 } else { if (writable) 33206 else 33060 })
                out.putInt(0).putInt(0)
                out.putLong(1).putLong(0).putLong(size).putLong(4096).putLong((size + 511) / 512)
                repeat(10) { out.putLong(0) }
            }
            26 -> {
                requireWrite()
                val entry = fid(input.int).entry
                val valid = input.int
                input.position(input.position() + 12)
                val size = input.long
                if (valid and 8 != 0) resize(entry, size)
            }
            40 -> {
                val entry = fid(input.int).entry
                val offset = input.long
                require(offset in 0..Int.MAX_VALUE.toLong())
                val count = input.int.coerceIn(0, msize - 11)
                val start = out.position()
                out.putInt(0)
                val entries = children(entry).sortedBy { it.name }
                for (index in offset.toInt() until entries.size) {
                    val child = entries[index]
                    if (24 + child.name.encodeToByteArray().size > count - (out.position() - start - 4)) break
                    out.qid(child)
                    out.putLong(index.toLong() + 1)
                    out.put(if (child.directory) 4 else 8)
                    out.string(child.name)
                }
                out.putInt(start, out.position() - start - 4)
            }
            116, 118 -> {
                val entry = fid(input.int).entry
                val offset = input.long
                val count = input.int
                require(offset >= 0 && count in 0..msize - 11)
                if (type == 118) requireWrite()
                val bytes = ByteArray(count)
                val fd = open(entry, type == 118)
                fd.use {
                    if (type == 118) {
                        input.get(bytes)
                        out.putInt(Os.pwrite(it.fileDescriptor, bytes, 0, count, offset))
                    } else {
                        val read = Os.pread(it.fileDescriptor, bytes, 0, count, offset)
                        out.putInt(read)
                        out.put(bytes, 0, read)
                    }
                }
            }
            120 -> fids.remove(input.int)
            72 -> {
                requireWrite()
                val parent = fid(input.int).entry
                out.qid(create(parent, name(input.string()), Document.MIME_TYPE_DIR))
            }
            74 -> {
                requireWrite()
                val source = fid(input.int).entry
                val oldName = name(input.string())
                val destination = fid(input.int).entry
                val newName = name(input.string())
                if (source.id != destination.id) throw Failure(18)
                val siblings = children(source)
                val child = siblings.firstOrNull { it.name == oldName } ?: throw Failure(2)
                if (newName == oldName) return
                val existing = siblings.firstOrNull { it.name == newName }
                if (storage != null) {
                    Os.rename(file(child.id).path, file(File(destination.id, newName).path).path)
                } else if (existing == null) {
                    rename(uri(child), newName)
                } else {
                    if (child.directory || existing.directory) throw Failure(17)
                    replace(child, existing)
                }
            }
            76 -> {
                requireWrite()
                val parent = fid(input.int).entry
                val fileName = name(input.string())
                val child = children(parent).firstOrNull { it.name == fileName } ?: throw Failure(2)
                if (child.directory && children(child).isNotEmpty()) throw Failure(39)
                val deleted = if (storage != null) file(child.id).delete()
                    else DocumentsContract.deleteDocument(resolver, uri(child))
                if (!deleted) throw Failure(5)
            }
            else -> throw Failure(95)
        }
    }

    private fun create(parent: Entry, name: String, mime: String): Entry {
        if (storage != null) {
            val target = file(File(parent.id, name).path)
            val created = if (mime == Document.MIME_TYPE_DIR) target.mkdir() else target.createNewFile()
            if (!created) throw Failure(if (target.exists()) 17 else 5)
            return entry(target)
        }
        val created = DocumentsContract.createDocument(resolver, uri(parent), mime, name) ?: throw Failure(5)
        return Entry(DocumentsContract.getDocumentId(created), name, mime == Document.MIME_TYPE_DIR, 0)
    }

    private fun rename(document: Uri, name: String): Uri =
        DocumentsContract.renameDocument(resolver, document, name) ?: throw Failure(5)

    private fun replace(source: Entry, destination: Entry) {
        // SAF has no atomic replace. Keep the original under a backup name until the new file is in place.
        val backup = rename(uri(destination), ".alr-backup-${UUID.randomUUID()}")
        try {
            rename(uri(source), destination.name)
        } catch (failure: Exception) {
            try {
                rename(backup, destination.name)
            } catch (restore: Exception) {
                failure.addSuppressed(restore)
                android.util.Log.w("ALR", "Original retained under the backup name", restore)
            }
            throw failure
        }
        try {
            DocumentsContract.deleteDocument(resolver, backup)
        } catch (failure: Exception) {
            android.util.Log.w("ALR", "Could not remove directory save backup", failure)
        }
    }

    private fun resize(entry: Entry, size: Long) {
        require(size >= 0)
        open(entry, true).use { Os.ftruncate(it.fileDescriptor, size) }
    }
}

