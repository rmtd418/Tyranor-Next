package com.tyranor.next.core.catalog

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * 远程游戏封面二级缓存（内存 LRU + `cacheDir/catalog_covers` 磁盘缓存）。
 * 位于 core 层，仅持有 `android.graphics.Bitmap`，不依赖 Compose。
 */
internal object CatalogCoverCache {
    private const val DISK_DIR_NAME = "catalog_covers"
    private const val CONNECT_TIMEOUT_MS = 5000
    private const val READ_TIMEOUT_MS = 8000
    private const val MAX_IMAGE_BYTES = 4 * 1024 * 1024
    private const val MAX_DISK_FILES = 512

    private val memoryCache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }

    fun getMemoryCached(url: String): Bitmap? =
        if (url.isBlank()) null else memoryCache.get(url)

    suspend fun loadBitmap(context: Context, url: String): Bitmap? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        memoryCache.get(url)?.let { return it }
        return withContext(Dispatchers.IO) {
            memoryCache.get(url)?.let { return@withContext it }
            val diskFile = diskFileFor(context, url)
            if (diskFile.isFile) {
                decodeBitmap(diskFile.readBytes())?.let { bmp ->
                    memoryCache.put(url, bmp)
                    return@withContext bmp
                }
                diskFile.delete()
            }
            val downloaded = downloadBytes(url) ?: return@withContext null
            val bmp = decodeBitmap(downloaded) ?: return@withContext null
            runCatching {
                diskFile.parentFile?.mkdirs()
                diskFile.writeBytes(downloaded)
                trimDiskCacheIfNeeded(diskFile.parentFile)
            }
            memoryCache.put(url, bmp)
            bmp
        }
    }

    fun trimMemory() {
        memoryCache.evictAll()
    }

    private fun decodeBitmap(bytes: ByteArray): Bitmap? = runCatching {
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }.getOrNull()

    private fun downloadBytes(url: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", "TyranorNext/1.0")
            }
            conn = connection
            if (connection.responseCode !in 200..299) return null
            connection.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    total += read
                    if (total > MAX_IMAGE_BYTES) return null
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun diskFileFor(context: Context, url: String): File {
        val dir = File(context.applicationContext.cacheDir, DISK_DIR_NAME)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(url.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(dir, "$digest.img")
    }

    private fun trimDiskCacheIfNeeded(dir: File?) {
        val files = dir?.listFiles() ?: return
        if (files.size <= MAX_DISK_FILES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_DISK_FILES)
            .forEach { it.delete() }
    }
}
