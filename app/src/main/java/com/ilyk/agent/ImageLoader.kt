package com.ilyk.agent

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

object ImageLoader {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    // In-memory cache (~24 MB) for silky smooth scrolling of chat images
    private val memCache = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    @Volatile
    private var cacheDir: File? = null

    fun init(appFilesDir: File) {
        cacheDir = File(appFilesDir, "img_cache").apply { mkdirs() }
    }

    private fun md5(s: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(s.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun getCachedSync(src: String): Bitmap? = memCache.get(src)

    suspend fun loadBytes(src: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            when {
                src.startsWith("data:") -> {
                    val b64 = src.substringAfter(",")
                    Base64.decode(b64, Base64.DEFAULT)
                }
                src.startsWith("/") -> {
                    val f = File(src)
                    if (f.exists()) f.readBytes() else null
                }
                src.startsWith("http://", true) || src.startsWith("https://", true) -> {
                    val diskFile = cacheDir?.let { File(it, "${md5(src)}.bin") }
                    if (diskFile != null && diskFile.exists() && diskFile.length() > 0) {
                        return@withContext diskFile.readBytes()
                    }
                    val req = Request.Builder()
                        .url(src)
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0.0.0 Mobile Safari/537.36")
                        .build()
                    client.newCall(req).execute().use { res ->
                        if (!res.isSuccessful) return@withContext null
                        val bytes = res.body?.bytes() ?: return@withContext null
                        if (diskFile != null && bytes.isNotEmpty()) {
                            try { diskFile.writeBytes(bytes) } catch (_: Exception) {}
                        }
                        bytes
                    }
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun loadBitmap(src: String): Bitmap? = withContext(Dispatchers.IO) {
        memCache.get(src)?.let { return@withContext it }
        val bytes = loadBytes(src) ?: return@withContext null
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext null
        memCache.put(src, bmp)
        bmp
    }

    suspend fun downloadToLocalFile(url: String, targetDir: File): String? = withContext(Dispatchers.IO) {
        val bytes = loadBytes(url) ?: return@withContext null
        targetDir.mkdirs()
        val out = File(targetDir, "gen_${System.currentTimeMillis()}_${md5(url).take(6)}.png")
        out.writeBytes(bytes)
        out.absolutePath
    }
}
