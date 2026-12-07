package com.Two.assistant.media

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class AttachmentItem(
    val id: String = UUID.randomUUID().toString(),
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val localFilePath: String,
    val createdAt: Long = System.currentTimeMillis()
)

object AttachmentStore {
    private val activeAttachments = mutableListOf<AttachmentItem>()

    fun getAttachmentsDir(context: Context): File {
        val dir = File(context.filesDir, "attachments")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    suspend fun saveUri(context: Context, uri: Uri, originalName: String? = null): AttachmentItem = withContext(Dispatchers.IO) {
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        val ext = when {
            mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
            mime.contains("png") -> "png"
            mime.contains("pdf") -> "pdf"
            mime.contains("webp") -> "webp"
            mime.contains("video") -> "mp4"
            else -> "bin"
        }

        val id = UUID.randomUUID().toString()
        val destFile = File(getAttachmentsDir(context), "$id.$ext")

        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(destFile).use { output ->
                input.copyTo(output)
            }
        }

        val item = AttachmentItem(
            id = id,
            fileName = originalName ?: "attachment_$id.$ext",
            mimeType = mime,
            sizeBytes = destFile.length(),
            localFilePath = destFile.absolutePath
        )
        synchronized(activeAttachments) {
            activeAttachments.add(0, item)
        }
        item
    }

    fun getAllAttachments(): List<AttachmentItem> {
        synchronized(activeAttachments) {
            return activeAttachments.toList()
        }
    }

    fun getUriForFile(context: Context, file: File): Uri {
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    fun clearAll(context: Context) {
        val dir = getAttachmentsDir(context)
        dir.listFiles()?.forEach { it.delete() }
        synchronized(activeAttachments) {
            activeAttachments.clear()
        }
    }
}
