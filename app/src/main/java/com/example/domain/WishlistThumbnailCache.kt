package com.example.domain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

object WishlistThumbnailCache {

  const val CACHE_DIR_NAME = "wishlist_thumbnails"
  const val MAX_DISK_CACHE_BYTES: Long = 300L * 1024L * 1024L // 300 MB
  const val MAX_AGE_DAYS: Long = 120L
  const val MAX_AGE_MILLIS: Long = MAX_AGE_DAYS * 24L * 60L * 60L * 1000L
  const val MAX_THUMB_PX: Int = 256
  const val MAX_DOWNLOAD_BYTES: Int = 2 * 1024 * 1024
  const val MAX_CONCURRENT_DOWNLOADS: Int = 3
  private const val MAINTENANCE_INTERVAL_MS: Long = 24L * 60L * 60L * 1000L

  internal val USER_AGENT: String
    get() = "Mozilla/5.0 (Linux; Android 14; Mobile) FlujoControlPro/${BuildConfig.VERSION_NAME}"

  private val memoryCache = LruCache<String, ImageBitmap>(64)
  private val failedUrlsInSession: MutableSet<String> = ConcurrentHashMap.newKeySet()
  private val inFlightRequests = ConcurrentHashMap<String, CompletableDeferred<ImageBitmap?>>()
  private val downloadSemaphore = Semaphore(MAX_CONCURRENT_DOWNLOADS)
  private val lastMaintenanceMs = AtomicLong(0L)

  private val _cacheRevision = MutableStateFlow(0)
  val cacheRevision: StateFlow<Int> = _cacheRevision.asStateFlow()

  private val _cacheInvalidationRevision = MutableStateFlow(0)
  val cacheInvalidationRevision: StateFlow<Int> = _cacheInvalidationRevision.asStateFlow()

  private val httpClient: OkHttpClient by lazy {
    WishlistLinkImporter.createImportHttpClient(enforcePublicHosts = true)
  }

  // Ganchos internos para pruebas deterministas sin red real
  @Volatile
  internal var byteDownloaderForTests: (suspend (String) -> ByteArray?)? = null

  @Volatile
  internal var networkAvailableForTests: ((Context) -> Boolean)? = null

  @Volatile
  internal var clockForTests: (() -> Long)? = null

  private fun nowMs(): Long = clockForTests?.invoke() ?: System.currentTimeMillis()

  internal fun cacheDir(context: Context): File {
    return File(context.applicationContext.cacheDir, CACHE_DIR_NAME)
  }

  internal fun cacheKeyForUrl(cleanUrl: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(cleanUrl.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
  }

  internal fun diskFileForUrl(context: Context, cleanUrl: String): File {
    return File(cacheDir(context), "${cacheKeyForUrl(cleanUrl)}.thumb")
  }

  fun isNetworkAvailable(context: Context): Boolean {
    networkAvailableForTests?.let { return it(context) }
    return runCatching {
      val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return@runCatching true
      val network = cm.activeNetwork ?: return@runCatching false
      val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
      caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)
  }

  fun peekMemoryCache(imageUrl: String?): ImageBitmap? {
    val clean = imageUrl?.trim()?.takeIf { it.isNotBlank() } ?: return null
    return synchronized(memoryCache) { memoryCache.get(clean) }
  }

  suspend fun loadThumbnail(
    context: Context,
    imageUrl: String?
  ): ImageBitmap? = withContext(Dispatchers.IO) {
    if (byteDownloaderForTests == null && WishlistLinkImporter.thumbnailLoaderForTests != null) {
      return@withContext WishlistLinkImporter.thumbnailLoaderForTests?.invoke(imageUrl)
    }

    val cleanUrl = imageUrl?.trim()?.takeIf { it.isNotBlank() } ?: return@withContext null
    if (!WishlistLinkImporter.isSafeRemoteUrlSyntax(cleanUrl)) return@withContext null

    // 1. Caché en memoria (L1)
    synchronized(memoryCache) { memoryCache.get(cleanUrl) }?.let { return@withContext it }

    val dir = cacheDir(context)
    val now = nowMs()
    maybeRunPeriodicMaintenance(dir, now)

    // 2. Caché en disco (L2) — funciona incluso en modo avión
    val file = diskFileForUrl(context, cleanUrl)
    readFromDiskCache(file, cleanUrl, now)?.let { return@withContext it }

    // 3. Sin caché y sin red -> marcador neutro sin reintentos ni errores
    if (!isNetworkAvailable(context)) {
      return@withContext null
    }

    // 4. Si ya falló en esta sesión, no insistir en bucle al desplazarse/ordenar/filtrar
    if (cleanUrl in failedUrlsInSession) {
      return@withContext null
    }

    // 5. Deduplicar peticiones simultáneas para la misma URL
    val newDeferred = CompletableDeferred<ImageBitmap?>()
    val existing = inFlightRequests.putIfAbsent(cleanUrl, newDeferred)
    if (existing != null) {
      return@withContext existing.await()
    }

    try {
      // Segunda verificación rápida por si otro hilo lo escribió justo antes
      synchronized(memoryCache) { memoryCache.get(cleanUrl) }?.let {
        newDeferred.complete(it)
        return@withContext it
      }
      readFromDiskCache(file, cleanUrl, nowMs())?.let {
        newDeferred.complete(it)
        return@withContext it
      }

      val loaded = downloadSemaphore.withPermit {
        if (!isNetworkAvailable(context)) {
          null
        } else {
          fetchAndPersistThumbnail(context, cleanUrl, dir, file)
        }
      }

      if (loaded == null && isNetworkAvailable(context)) {
        failedUrlsInSession.add(cleanUrl)
      }
      newDeferred.complete(loaded)
      loaded
    } catch (t: Throwable) {
      newDeferred.complete(null)
      null
    } finally {
      inFlightRequests.remove(cleanUrl, newDeferred)
    }
  }

  private fun readFromDiskCache(file: File, cleanUrl: String, now: Long): ImageBitmap? {
    if (!file.exists() || !file.isFile || file.length() <= 0L) return null
    val ageMs = now - file.lastModified()
    if (ageMs > MAX_AGE_MILLIS) {
      runCatching { file.delete() }
      _cacheRevision.value += 1
      return null
    }
    val bmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
    if (bmp == null) {
      runCatching { file.delete() }
      return null
    }
    runCatching { file.setLastModified(now) }
    val imgBmp = bmp.asImageBitmap()
    synchronized(memoryCache) { memoryCache.put(cleanUrl, imgBmp) }
    return imgBmp
  }

  private suspend fun fetchAndPersistThumbnail(
    context: Context,
    cleanUrl: String,
    dir: File,
    targetFile: File
  ): ImageBitmap? {
    val rawBytes = downloadImageBytes(cleanUrl) ?: return null
    val thumbBitmap = decodeAndScaleThumbnail(rawBytes, MAX_THUMB_PX) ?: return null
    val encodedBytes = encodeThumbnailBytes(thumbBitmap)

    if (encodedBytes.isNotEmpty()) {
      runCatching {
        if (!dir.exists()) dir.mkdirs()
        val tmpFile = File(dir, "${targetFile.name}.tmp")
        FileOutputStream(tmpFile).use { fos ->
          fos.write(encodedBytes)
          fos.flush()
        }
        if (targetFile.exists()) {
          targetFile.delete()
        }
        if (!tmpFile.renameTo(targetFile)) {
          tmpFile.copyTo(targetFile, overwrite = true)
          tmpFile.delete()
        }
        val now = nowMs()
        targetFile.setLastModified(now)
        evictDiskCacheIfNeeded(dir = dir, nowMs = now)
        _cacheRevision.value += 1
      }
    }

    val imgBmp = thumbBitmap.asImageBitmap()
    synchronized(memoryCache) { memoryCache.put(cleanUrl, imgBmp) }
    return imgBmp
  }

  private suspend fun downloadImageBytes(cleanUrl: String): ByteArray? {
    byteDownloaderForTests?.let { downloader ->
      return runCatching { downloader(cleanUrl) }.getOrNull()
    }
    if (!WishlistLinkImporter.verifyRemoteUrlSafeWithDns(cleanUrl)) {
      return null
    }
    return runCatching {
      val req = Request.Builder()
        .url(cleanUrl)
        .header("User-Agent", USER_AGENT)
        .get()
        .build()

      httpClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return@runCatching null
        val contentType = resp.header("Content-Type")?.lowercase(Locale.US).orEmpty()
        if (contentType.isNotEmpty() && !contentType.startsWith("image/")) {
          return@runCatching null
        }
        val body = resp.body ?: return@runCatching null
        readStreamUpToLimit(body.byteStream(), MAX_DOWNLOAD_BYTES)
      }
    }.getOrNull()
  }

  private fun readStreamUpToLimit(stream: java.io.InputStream, maxBytes: Int): ByteArray {
    val buffer = ByteArray(8192)
    val out = ByteArrayOutputStream()
    var total = 0
    while (true) {
      val read = stream.read(buffer)
      if (read <= 0) break
      if (total + read > maxBytes) {
        return ByteArray(0)
      }
      out.write(buffer, 0, read)
      total += read
    }
    return out.toByteArray()
  }

  internal fun decodeAndScaleThumbnail(rawBytes: ByteArray, maxSidePx: Int = MAX_THUMB_PX): Bitmap? {
    if (rawBytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxSidePx && bounds.outHeight / (sample * 2) >= maxSidePx) {
      sample *= 2
    }

    val decodeOpts = BitmapFactory.Options().apply {
      inSampleSize = sample
      inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts) ?: return null
    val maxDim = maxOf(decoded.width, decoded.height)
    if (maxDim <= maxSidePx) {
      return decoded
    }
    val ratio = maxSidePx.toFloat() / maxDim.toFloat()
    val targetW = (decoded.width * ratio).toInt().coerceAtLeast(1)
    val targetH = (decoded.height * ratio).toInt().coerceAtLeast(1)
    val scaled = Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
    if (scaled !== decoded) {
      decoded.recycle()
    }
    return scaled
  }

  private fun encodeThumbnailBytes(bitmap: Bitmap): ByteArray {
    val out = ByteArrayOutputStream()
    val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
    val quality = if (format == Bitmap.CompressFormat.JPEG) 85 else 100
    bitmap.compress(format, quality, out)
    return out.toByteArray()
  }

  private fun maybeRunPeriodicMaintenance(dir: File, now: Long) {
    val prev = lastMaintenanceMs.get()
    if (prev != 0L && (now - prev) < MAINTENANCE_INTERVAL_MS) return
    if (lastMaintenanceMs.compareAndSet(prev, now)) {
      evictDiskCacheIfNeeded(dir = dir, nowMs = now)
    }
  }

  internal fun evictDiskCacheIfNeeded(
    dir: File,
    nowMs: Long = this.nowMs(),
    maxAgeMillis: Long = MAX_AGE_MILLIS,
    maxTotalBytes: Long = MAX_DISK_CACHE_BYTES
  ) {
    if (!dir.exists() || !dir.isDirectory) return
    val files = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") } ?: return
    val surviving = mutableListOf<File>()
    var totalBytes = 0L

    for (f in files) {
      val age = nowMs - f.lastModified()
      if (age > maxAgeMillis) {
        runCatching { f.delete() }
      } else {
        surviving.add(f)
        totalBytes += f.length()
      }
    }

    if (totalBytes > maxTotalBytes) {
      // LRU: borrar primero los archivos con lastModified más antiguo
      val sortedOldestFirst = surviving.sortedBy { it.lastModified() }
      for (f in sortedOldestFirst) {
        if (totalBytes <= maxTotalBytes) break
        val size = f.length()
        if (runCatching { f.delete() }.getOrDefault(false)) {
          totalBytes = (totalBytes - size).coerceAtLeast(0L)
        }
      }
    }
  }

  fun invalidateUrl(context: Context, imageUrl: String?) {
    val cleanUrl = imageUrl?.trim()?.takeIf { it.isNotBlank() } ?: return
    synchronized(memoryCache) { memoryCache.remove(cleanUrl) }
    failedUrlsInSession.remove(cleanUrl)
    runCatching {
      val file = diskFileForUrl(context, cleanUrl)
      if (file.exists()) {
        file.delete()
      }
    }
    _cacheRevision.value += 1
    _cacheInvalidationRevision.value += 1
  }

  fun getDiskCacheSizeBytes(context: Context): Long {
    val dir = cacheDir(context)
    if (!dir.exists() || !dir.isDirectory) return 0L
    return dir.listFiles()
      ?.filter { it.isFile && !it.name.endsWith(".tmp") }
      ?.sumOf { it.length() }
      ?: 0L
  }

  fun clearCache(context: Context): Long {
    val freed = getDiskCacheSizeBytes(context)
    synchronized(memoryCache) { memoryCache.evictAll() }
    failedUrlsInSession.clear()
    inFlightRequests.clear()
    lastMaintenanceMs.set(0L)
    val dir = cacheDir(context)
    if (dir.exists() && dir.isDirectory) {
      dir.listFiles()?.forEach { file ->
        runCatching { file.delete() }
      }
    }
    _cacheRevision.value += 1
    _cacheInvalidationRevision.value += 1
    return freed
  }

  fun formatCacheSize(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    if (kb < 1024.0) {
      return String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
    }
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f MB", mb)
  }

  internal fun resetForTests(context: Context? = null) {
    synchronized(memoryCache) { memoryCache.evictAll() }
    failedUrlsInSession.clear()
    inFlightRequests.clear()
    lastMaintenanceMs.set(0L)
    byteDownloaderForTests = null
    networkAvailableForTests = null
    clockForTests = null
    context?.let { clearCache(it) }
    _cacheRevision.value += 1
    _cacheInvalidationRevision.value += 1
  }
}
