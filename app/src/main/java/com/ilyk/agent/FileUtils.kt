package com.ilyk.agent

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets

object FileUtils {

    fun copyToClipboard(context: Context, text: String, label: String = "ilykAgent") {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
    }

    fun formatSize(bytes: Long): String {
        return when {
            bytes < 1024 -> "${bytes}B"
            bytes < 1024 * 1024 -> String.format("%.1fKB", bytes / 1024.0)
            else -> String.format("%.1fMB", bytes / (1024.0 * 1024.0))
        }
    }

    fun saveBytesToDownloads(context: Context, filename: String, bytes: ByteArray, mimeType: String = "application/octet-stream"): String? {
        val safeName = filename.replace(Regex("[/\\\\:*?\"<>|]"), "_").ifBlank { "ilyk_export.txt" }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/ilykAgent")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw RuntimeException("无法创建下载文件")
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                Toast.makeText(context, "已保存到 Download/ilykAgent/$safeName", Toast.LENGTH_LONG).show()
                "Download/ilykAgent/$safeName"
            } else {
                val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "ilykAgent").apply { mkdirs() }
                val out = File(dir, safeName)
                FileOutputStream(out).use { it.write(bytes) }
                Toast.makeText(context, "已保存: ${out.absolutePath}", Toast.LENGTH_LONG).show()
                out.absolutePath
            }
        } catch (e: Exception) {
            Toast.makeText(context, "保存失败: ${e.message}", Toast.LENGTH_SHORT).show()
            null
        }
    }

    fun saveTextToDownloads(context: Context, filename: String, text: String, mimeType: String = "text/plain"): String? {
        return saveBytesToDownloads(context, filename, text.toByteArray(StandardCharsets.UTF_8), mimeType)
    }

    fun readUriFile(context: Context, uri: Uri): Triple<String, String, ByteArray>? {
        return try {
            var name = "file_${System.currentTimeMillis()}"
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && nameIdx >= 0) {
                    cursor.getString(nameIdx)?.let { if (it.isNotBlank()) name = it }
                }
            }
            val mime = context.contentResolver.getType(uri) ?: guessMimeFromName(name)
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            Triple(name, mime, bytes)
        } catch (_: Exception) {
            null
        }
    }

    fun toDataUrl(mime: String, bytes: ByteArray): String {
        return "data:$mime;base64,${Base64.encodeToString(bytes, Base64.NO_WRAP)}"
    }

    fun isTextLikeFile(name: String, mime: String): Boolean {
        if (mime.startsWith("text/")) return true
        return Regex("\\.(txt|md|json|csv|js|ts|py|html|htm|css|log|xml|ya?ml|sql|sh|go|rs|java|kt|c|cpp|h|vue|jsx|tsx|toml|ini|conf|gradle)$", RegexOption.IGNORE_CASE)
            .containsMatchIn(name)
    }

    fun guessMimeFromName(name: String): String {
        return when (name.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "pdf" -> "application/pdf"
            "html", "htm" -> "text/html"
            "json" -> "application/json"
            "md", "txt", "py", "js", "ts", "kt", "java", "sh", "css", "csv" -> "text/plain"
            else -> "application/octet-stream"
        }
    }

    val CODE_EXT_MAP = mapOf(
        "javascript" to "js", "js" to "js", "typescript" to "ts", "ts" to "ts",
        "python" to "py", "py" to "py", "html" to "html", "htm" to "html",
        "css" to "css", "json" to "json", "bash" to "sh", "sh" to "sh", "shell" to "sh",
        "kotlin" to "kt", "kt" to "kt", "java" to "java", "go" to "go", "rust" to "rs",
        "c" to "c", "cpp" to "cpp", "sql" to "sql", "yaml" to "yml", "yml" to "yml",
        "markdown" to "md", "md" to "md", "xml" to "xml", "svg" to "svg"
    )
}
