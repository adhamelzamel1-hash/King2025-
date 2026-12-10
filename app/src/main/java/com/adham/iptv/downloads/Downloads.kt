package com.adham.iptv.downloads

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.adham.iptv.data.DState
import com.adham.iptv.data.DownloadDb
import com.adham.iptv.data.DownloadTask
import com.adham.iptv.data.Prefs
import java.io.File
import java.io.IOException

object Downloads {

    data class EnqueueResult(val added: Boolean, val message: String)
    data class StoredFile(val path: String, val size: Long)

    fun dir(context: Context): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
        return File(base, "downloads").apply { mkdirs() }
    }

    private fun fileName(title: String, key: String, ext: String): String {
        val safe = title.replace(Regex("[^\\p{L}\\p{N} _.-]"), "_").take(70).ifEmpty { "video" }
        return "${safe}_$key.${ext.ifEmpty { "mp4" }}"
    }

    fun isContentPath(path: String): Boolean = path.startsWith("content://")

    fun toUri(path: String): Uri =
        if (isContentPath(path)) Uri.parse(path) else Uri.fromFile(File(path))

    fun externalUri(context: Context, path: String): Uri =
        if (isContentPath(path)) {
            Uri.parse(path)
        } else {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(path))
        }

    fun openLocation(context: Context, path: String): Boolean {
        if (!isContentPath(path)) return false
        return runCatching {
            val documentUri = Uri.parse(path)
            val segments = documentUri.pathSegments
            val treeIndex = segments.indexOf("tree")
            if (treeIndex < 0 || treeIndex + 1 >= segments.size) return@runCatching false
            val treeId = segments[treeIndex + 1]
            val treeUri = DocumentsContract.buildTreeDocumentUri(documentUri.authority, treeId)
            val folderId = DocumentsContract.getTreeDocumentId(treeUri)
            val folderUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, folderId)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(folderUri, DocumentsContract.Document.MIME_TYPE_DIR)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun mimeType(path: String): String {
        val extension = path.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "video/*"
    }

    fun selectedFolder(context: Context): Uri? {
        val raw = Prefs(context).downloadFolder ?: return null
        val uri = Uri.parse(raw)
        val allowed = context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isWritePermission
        }
        return uri.takeIf { allowed }
    }

    fun folderLabel(context: Context): String {
        val savedFolder = Prefs(context).downloadFolder ?: return "داخلي — downloads"
        val folder = selectedFolder(context) ?: return "المجلد المحفوظ غير متاح"
        val documentId = runCatching { DocumentsContract.getTreeDocumentId(folder) }.getOrNull()
        val name = documentId?.let {
            val documentUri = DocumentsContract.buildDocumentUriUsingTree(folder, it)
            context.contentResolver.query(
                documentUri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }
        return name ?: documentId?.replace(':', '/') ?: "مجلد مخصص"
    }

    fun storagePath(context: Context): String {
        val folder = selectedFolder(context) ?: return dir(context).path
        val documentId = runCatching { DocumentsContract.getTreeDocumentId(folder) }.getOrNull()
        val volume = documentId?.substringBefore(':').orEmpty()
        val root = when {
            volume.equals("primary", ignoreCase = true) -> Environment.getExternalStorageDirectory()
            volume.isNotEmpty() -> context.getExternalFilesDirs(null).firstOrNull {
                it?.absolutePath?.contains("/$volume/", ignoreCase = true) == true
            } ?: File("/storage/$volume").takeIf { it.exists() }

            else -> null
        }
        return root?.path ?: context.getExternalFilesDir(null)?.path ?: context.filesDir.path
    }

    fun exists(context: Context, path: String): Boolean {
        if (!isContentPath(path)) return File(path).exists()
        return runCatching {
            context.contentResolver.query(
                Uri.parse(path),
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { it.moveToFirst() } == true
        }.getOrDefault(false)
    }

    fun isWritable(context: Context, path: String): Boolean {
        if (!isContentPath(path)) return true
        return runCatching {
            context.contentResolver.openOutputStream(Uri.parse(path), "wt")?.close()
            true
        }.getOrDefault(false)
    }

    private fun stagingDir(context: Context): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
        return File(base, "download_parts").apply { mkdirs() }
    }

    fun partFile(context: Context, task: DownloadTask): File =
        if (isContentPath(task.path)) {
            File(stagingDir(context), "${task.id}.part")
        } else {
            File(task.path + ".part")
        }

    private fun createTarget(context: Context, folder: Uri, name: String): String? {
        val mime = MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(name.substringAfterLast('.', ""))
            ?: "video/*"
        val documentId = DocumentsContract.getTreeDocumentId(folder)
        val parent = DocumentsContract.buildDocumentUriUsingTree(folder, documentId)
        return DocumentsContract.createDocument(context.contentResolver, parent, mime, name)?.toString()
    }

    fun enqueue(
        context: Context,
        key: String,
        title: String,
        url: String,
        ext: String,
        image: String,
        kind: String
    ): EnqueueResult {
        val db = DownloadDb(context)
        val existing = db.findByKey(key)
        if (existing != null) {
            return if (existing.state == DState.COMPLETED) {
                EnqueueResult(false, "تم تحميله بالفعل")
            } else {
                EnqueueResult(false, "موجود بالفعل في قائمة التحميل")
            }
        }

        val savedFolder = Prefs(context).downloadFolder
        val folder = selectedFolder(context)
        if (!savedFolder.isNullOrBlank() && folder == null) {
            return EnqueueResult(false, "صلاحية مجلد التحميل غير متاحة، اختر المجلد مرة أخرى")
        }

        val stat = android.os.StatFs(storagePath(context))
        if (stat.availableBytes < 500L * 1024 * 1024) {
            return EnqueueResult(false, "المساحة المتبقية على جهازك غير كافية للتحميل")
        }

        val name = fileName(title, key, ext)
        val path = if (folder != null) {
            runCatching { createTarget(context, folder, name) }.getOrNull()
                ?: return EnqueueResult(false, "تعذر إنشاء ملف في المجلد المختار")
        } else {
            File(dir(context), name).absolutePath
        }

        db.insert(key, title, url, ext, image, kind, path)
        DownloadService.start(context)
        return EnqueueResult(true, "تمت الإضافة إلى التحميلات")
    }

    fun storeCompleted(context: Context, task: DownloadTask, source: File, total: Long): StoredFile {
        if (!isContentPath(task.path)) {
            val destination = File(task.path)
            if (destination.exists()) destination.delete()
            if (!source.renameTo(destination)) {
                source.copyTo(destination, overwrite = true)
                source.delete()
            }
            val size = destination.length()
            return StoredFile(destination.absolutePath, size)
        }

        val target = Uri.parse(task.path)
        val copied = context.contentResolver.openOutputStream(target, "wt")?.use { output ->
            source.inputStream().buffered().use { it.copyTo(output) }
        } ?: throw IOException("تعذر فتح ملف التحميل في المجلد المختار")
        val reportedSize = context.contentResolver.query(
            target,
            arrayOf(OpenableColumns.SIZE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else 0L
        } ?: 0L
        source.delete()
        return StoredFile(task.path, reportedSize.takeIf { it > 0 } ?: copied)
    }

    fun pause(context: Context, task: DownloadTask) {
        DownloadDb(context).setState(task.id, DState.PAUSED, "")
        DownloadService.start(context)
    }

    fun resume(context: Context, task: DownloadTask) {
        DownloadDb(context).setState(task.id, DState.QUEUED, "")
        DownloadService.start(context)
    }

    fun delete(context: Context, task: DownloadTask) {
        if (isContentPath(task.path)) {
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(task.path)) }
            partFile(context, task).delete()
        } else {
            File(task.path).delete()
            File(task.path + ".part").delete()
        }
        DownloadDb(context).delete(task.id)
        com.adham.iptv.data.PlaybackTracker.clearPosition(context, task.key)
        com.adham.iptv.data.PlaybackTracker.clearPosition(context, task.path)
        DownloadService.start(context)
    }

    fun pauseAll(context: Context) {
        DownloadDb(context).pauseAll()
        DownloadService.start(context)
    }
}
