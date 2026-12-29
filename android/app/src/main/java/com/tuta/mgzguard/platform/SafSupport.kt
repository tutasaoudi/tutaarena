package com.tuta.mgzguard.platform

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import com.tuta.mgzguard.core.MgzFormat
import com.tuta.mgzguard.core.MgzHeader
import com.tuta.mgzguard.core.MgzPacker
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** A document chosen through the Storage Access Framework. */
data class SelectedFile(val uri: Uri, val name: String, val size: Long) {

    fun source(context: Context): MgzPacker.Source =
        MgzPacker.Source(name, maxOf(0L, size)) {
            context.contentResolver.openInputStream(uri)
                ?: throw IOException("cannot open $name")
        }
}

object SafSupport {

    fun describe(context: Context, uri: Uri): SelectedFile {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        var size = -1L
        val projection = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) {
                        name = cursor.getString(nameIndex) ?: name
                    }
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                        size = cursor.getLong(sizeIndex)
                    }
                }
            }
        }
        return SelectedFile(uri, name, size)
    }

    fun openDocument(context: Context, uri: Uri): InputStream =
        context.contentResolver.openInputStream(uri) ?: throw IOException("cannot read the selected file")

    fun createDocument(context: Context, uri: Uri): OutputStream {
        val resolver = context.contentResolver
        // "wt" truncates, which is what we want when overwriting a picked file.
        val truncating = runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull()
        return truncating
            ?: resolver.openOutputStream(uri, "w")
            ?: throw IOException("cannot write the selected file")
    }

    fun discard(context: Context, uri: Uri) {
        runCatching { context.contentResolver.delete(uri, null, null) }
    }

    /** Reads the first bytes only: enough to know whether a password is needed. */
    fun probe(context: Context, uri: Uri): ArchiveProbe {
        val head = ByteArray(MgzFormat.HEADER_SIZE)
        val read = runCatching {
            openDocument(context, uri).use { stream ->
                var filled = 0
                while (filled < head.size) {
                    val step = stream.read(head, filled, head.size - filled)
                    if (step < 0) break
                    filled += step
                }
                filled
            }
        }.getOrDefault(0)
        if (read >= 4 && MgzFormat.isMgz(head)) {
            return runCatching {
                val header = MgzHeader.parse(head.copyOf(read))
                ArchiveProbe(ArchiveProbe.Kind.MGZ, encrypted = header.encrypted, iterations = header.kdfIterations)
            }.getOrElse { error ->
                ArchiveProbe(ArchiveProbe.Kind.UNKNOWN, encrypted = false, iterations = 0, note = error.message ?: "bad header")
            }
        }
        if (read >= 4 && MgzFormat.isZip(head)) {
            return ArchiveProbe(ArchiveProbe.Kind.ZIP, encrypted = false, iterations = 0)
        }
        return ArchiveProbe(ArchiveProbe.Kind.UNKNOWN, encrypted = false, iterations = 0)
    }
}

data class ArchiveProbe(
    val kind: Kind,
    val encrypted: Boolean,
    val iterations: Int,
    val note: String = "",
) {
    enum class Kind { MGZ, ZIP, UNKNOWN }
}

/** Creates one document per archive entry inside a folder chosen by the user. */
class TreeSink(context: Context, treeUri: Uri) {

    private val appContext = context.applicationContext
    private val tree: DocumentFile = DocumentFile.fromTreeUri(appContext, treeUri)
        ?: throw IOException("cannot open the destination folder")

    private val created = mutableListOf<DocumentFile>()

    fun open(name: String, size: Long): OutputStream {
        val mime = mimeTypeOf(name)
        var document = tree.createFile(mime, name)
        if (document == null && mime != "application/octet-stream") {
            document = tree.createFile("application/octet-stream", name)
        }
        if (document == null) throw IOException("cannot create $name in the destination folder")
        created += document
        return appContext.contentResolver.openOutputStream(document.uri)
            ?: throw IOException("cannot write $name")
    }

    private fun mimeTypeOf(name: String): String {
        val extension = name.substringAfterLast('.', "").lowercase()
        if (extension.isEmpty()) return "application/octet-stream"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
    }
}
