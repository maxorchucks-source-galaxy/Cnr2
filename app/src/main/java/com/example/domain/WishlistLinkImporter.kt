package com.example.domain

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.data.local.ObligationEntity
import com.example.data.local.WishlistEntity
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLDecoder
import java.net.UnknownHostException
import java.nio.charset.Charset
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

enum class ImportDraftStatus {
  READY,
  NEEDS_REVIEW,
  FAILED
}

enum class DuplicateResolution {
  SKIP,
  UPDATE_EXISTING
}

data class ImportedWishlistDraft(
  val draftId: String,
  val originalUrl: String,
  val finalUrl: String,
  val normalizedUrl: String,
  val status: ImportDraftStatus,
  val errorMessage: String? = null,
  val type: String = "PREORDER",
  val title: String = "",
  val store: String = "",
  val priceText: String = "",
  val currency: String = "",
  val preorderDate: String = "",
  val releaseDate: String = "",
  val releaseDateEstimated: Boolean = false,
  val releaseOriginalLabel: String? = null,
  val imageUrl: String? = null,
  val notes: String = "",
  val reviewTitle: Boolean = false,
  val reviewPrice: Boolean = false,
  val reviewCurrency: Boolean = false,
  val reviewDate: Boolean = false,
  val isDuplicate: Boolean = false,
  val duplicateExistingId: String? = null,
  val duplicateMatchSource: String? = null,
  val duplicateResolution: DuplicateResolution = DuplicateResolution.SKIP,
  val estimatedMxnText: String = "",
  val createScheduledObligation: Boolean = false
) {
  val hasReviewAlert: Boolean
    get() = reviewTitle || reviewPrice || reviewCurrency || reviewDate

  val parsedPrice: Double?
    get() = WishlistLinkImporter.parseLocalizedPrice(priceText)

  val parsedEstimatedMxn: Double?
    get() = Money.parseDecimalInput(estimatedMxnText)

  val hasSupportedCurrency: Boolean
    get() = WishlistCurrency.isValid(currency.trim().uppercase(Locale.US))

  val effectiveMxnForObligation: Double?
    get() {
      val curr = currency.trim().uppercase(Locale.US)
      val est = parsedEstimatedMxn?.takeIf { it > 0.0 }
      if (est != null) return est
      if (curr == "MXN") {
        return parsedPrice?.takeIf { it > 0.0 }
      }
      return null
    }

  val canScheduleLaunchObligation: Boolean
    get() = FinancialEnums.isValidStrictIsoDate(releaseDate.trim()) &&
      effectiveMxnForObligation != null

  val isValidToSave: Boolean
    get() = status != ImportDraftStatus.FAILED &&
      !(isDuplicate && duplicateResolution == DuplicateResolution.SKIP) &&
      title.isNotBlank() &&
      (parsedPrice ?: 0.0) > 0.0 &&
      hasSupportedCurrency
}

data class ParsedReleaseDate(
  val isoDate: String,
  val isEstimated: Boolean,
  val originalLabel: String
)

data class ParsedHtmlProduct(
  val title: String = "",
  val price: Double? = null,
  val currency: String = "",
  val store: String = "",
  val releaseDate: String = "",
  val releaseDateEstimated: Boolean = false,
  val releaseOriginalLabel: String? = null,
  val imageUrl: String? = null,
  val notes: String = "",
  val reviewTitle: Boolean = false,
  val reviewPrice: Boolean = false,
  val reviewCurrency: Boolean = false,
  val reviewDate: Boolean = false
)

data class FetchHtmlResult(
  val finalUrl: String,
  val html: String
)

data class WishlistBatchSaveSummary(
  val savedNew: Int,
  val updatedExisting: Int,
  val skipped: Int,
  val failed: Int,
  val createdObligations: Int
)

object WishlistLinkImporter {

  const val MAX_BATCH_URLS = 20
  const val MAX_HTML_BYTES = 2 * 1024 * 1024
  const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
  const val REQUEST_TIMEOUT_SECONDS = 15L
  const val SAME_DOMAIN_DELAY_MS = 2_000L

  private const val USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Mobile) FlujoControlPro/6.2.18 (Product Link Preview)"

  private val URL_EXTRACT_REGEX = Regex(
    pattern = """https?://[^\s<>"'`]+""",
    option = RegexOption.IGNORE_CASE
  )

  private val imageCache = LruCache<String, ImageBitmap>(24)

  fun extractUrlsFromText(rawText: String, maxUrls: Int = MAX_BATCH_URLS): List<String> {
    if (rawText.isBlank() || maxUrls <= 0) return emptyList()
    return URL_EXTRACT_REGEX.findAll(rawText)
      .map { cleanMatchedUrl(it.value) }
      .filter { it.isNotBlank() }
      .take(maxUrls)
      .toList()
  }

  fun extractFirstSharedUrl(sharedText: String?): String? {
    if (sharedText.isNullOrBlank()) return null
    return extractUrlsFromText(sharedText, maxUrls = 1).firstOrNull()
  }

  private fun cleanMatchedUrl(token: String): String {
    var result = token.trim()
    while (result.isNotEmpty()) {
      val last = result.last()
      val shouldTrim = when (last) {
        '.', ',', ';', ':', '!', '?', '"', '\'' -> true
        ')' -> result.count { it == '(' } < result.count { it == ')' }
        ']' -> result.count { it == '[' } < result.count { it == ']' }
        '}' -> result.count { it == '{' } < result.count { it == '}' }
        else -> false
      }
      if (shouldTrim) {
        result = result.dropLast(1)
      } else {
        break
      }
    }
    return result
  }

  /**
   * Normaliza una URL para detectar duplicados sin importar mayúsculas en dominio,
   * barra final, fragmentos # y parámetros de rastreo utm_*.
   */
  fun normalizeWishlistUrl(rawUrl: String): String {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return ""
    val uri = try {
      URI(trimmed)
    } catch (_: Exception) {
      return trimmed.substringBefore('#').trimEnd('/').lowercase(Locale.US)
    }

    val scheme = uri.scheme?.lowercase(Locale.US) ?: return trimmed.lowercase(Locale.US)
    val host = uri.host?.lowercase(Locale.US) ?: return trimmed.lowercase(Locale.US)
    val port = uri.port
    val portPart = when {
      port <= 0 -> ""
      scheme == "http" && port == 80 -> ""
      scheme == "https" && port == 443 -> ""
      else -> ":$port"
    }

    val cleanPath = (uri.rawPath ?: "")
      .trimEnd('/')
      .replace(Regex("/+"), "/")

    val rawQuery = uri.rawQuery
    val keptQuery = if (!rawQuery.isNullOrBlank()) {
      rawQuery.split('&')
        .mapNotNull { param ->
          if (param.isBlank()) return@mapNotNull null
          val rawKey = param.substringBefore('=')
          val decodedKey = runCatching {
            URLDecoder.decode(rawKey, Charsets.UTF_8.name())
          }.getOrDefault(rawKey).lowercase(Locale.US)
          if (decodedKey.startsWith("utm_")) null else param
        }
        .joinToString("&")
    } else {
      ""
    }

    val queryPart = if (keptQuery.isNotEmpty()) "?$keptQuery" else ""
    return "$scheme://$host$portPart$cleanPath$queryPart"
  }

  fun isSafeRemoteUrlSyntax(rawUrl: String): Boolean {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return false
    val lower = trimmed.lowercase(Locale.US)
    if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
    if (lower.contains("javascript:") || lower.contains("data:") || lower.contains("file:") || lower.contains("intent:")) {
      return false
    }

    val uri = try {
      URI(trimmed)
    } catch (_: Exception) {
      return false
    }

    val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
    if (scheme != "http" && scheme != "https") return false
    if (!uri.userInfo.isNullOrEmpty()) return false

    val host = uri.host?.trim()?.lowercase(Locale.US)?.trim('[', ']') ?: return false
    if (host.isEmpty()) return false
    if (uri.port != -1 && uri.port !in 1..65535) return false

    if (host == "localhost" ||
      host.endsWith(".localhost") ||
      host.endsWith(".local") ||
      host.endsWith(".internal") ||
      host == "0.0.0.0" ||
      host == "::" ||
      host == "::1" ||
      host == "metadata.google.internal"
    ) {
      return false
    }

    val looksNumericIp = isIpLiteral(host)
    if (looksNumericIp) {
      val parsed = parseLiteralInetAddress(host) ?: return false
      return isPublicIpAddress(parsed)
    }

    // Requerir dominio público con punto (evitar hosts internos sin punto)
    if (!host.contains('.') || host.startsWith('.') || host.endsWith('.')) return false
    return true
  }

  fun verifyRemoteUrlSafeWithDns(
    rawUrl: String,
    dnsLookup: (String) -> Array<InetAddress> = { host -> InetAddress.getAllByName(host) }
  ): Boolean {
    if (!isSafeRemoteUrlSyntax(rawUrl)) return false
    val host = try {
      URI(rawUrl.trim()).host?.trim()?.trim('[', ']') ?: return false
    } catch (_: Exception) {
      return false
    }
    return try {
      val addresses = dnsLookup(host)
      addresses.isNotEmpty() && addresses.all { isPublicIpAddress(it) }
    } catch (_: Exception) {
      false
    }
  }

  private fun isIpLiteral(host: String): Boolean {
    val ipv4Regex = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")
    return ipv4Regex.matches(host) || host.contains(':')
  }

  private fun parseLiteralInetAddress(host: String): InetAddress? {
    return try {
      InetAddress.getByName(host)
    } catch (_: Exception) {
      null
    }
  }

  fun isPublicIpAddress(addr: InetAddress): Boolean {
    if (addr.isAnyLocalAddress ||
      addr.isLoopbackAddress ||
      addr.isLinkLocalAddress ||
      addr.isSiteLocalAddress ||
      addr.isMulticastAddress
    ) {
      return false
    }

    val bytes = addr.address
    if (bytes.size == 4) {
      return isPublicIpv4Bytes(bytes)
    }
    if (bytes.size == 16) {
      val b0 = bytes[0].toInt() and 0xFF
      val b1 = bytes[1].toInt() and 0xFF
      // IPv6 Unique Local fc00::/7
      if ((b0 and 0xFE) == 0xFC) return false
      // IPv6 Link Local fe80::/10
      if (b0 == 0xFE && (b1 and 0xC0) == 0x80) return false
      // Unspecified :: o Loopback ::1
      val allZeroFirst15 = (0 until 15).all { bytes[it].toInt() == 0 }
      if (allZeroFirst15 && (bytes[15].toInt() == 0 || bytes[15].toInt() == 1)) return false
      // IPv4-mapped IPv6 ::ffff:a.b.c.d
      val isMappedIpv4 = (0 until 10).all { bytes[it].toInt() == 0 } &&
        (bytes[10].toInt() and 0xFF) == 0xFF &&
        (bytes[11].toInt() and 0xFF) == 0xFF
      if (isMappedIpv4) {
        return isPublicIpv4Bytes(bytes.copyOfRange(12, 16))
      }
      return true
    }
    return false
  }

  private fun isPublicIpv4Bytes(bytes: ByteArray): Boolean {
    val b0 = bytes[0].toInt() and 0xFF
    val b1 = bytes[1].toInt() and 0xFF
    val b2 = bytes[2].toInt() and 0xFF
    return when {
      b0 == 0 -> false // 0.0.0.0/8
      b0 == 10 -> false // 10.0.0.0/8
      b0 == 100 && (b1 and 0xC0) == 64 -> false // 100.64.0.0/10 CGNAT
      b0 == 127 -> false // 127.0.0.0/8 loopback
      b0 == 169 && b1 == 254 -> false // 169.254.0.0/16 link-local / cloud metadata
      b0 == 172 && b1 in 16..31 -> false // 172.16.0.0/12
      b0 == 192 && b1 == 0 && b2 == 0 -> false // 192.0.0.0/24
      b0 == 192 && b1 == 168 -> false // 192.168.0.0/16
      b0 == 198 && (b1 == 18 || b1 == 19) -> false // 198.18.0.0/15 benchmark
      b0 >= 224 -> false // Multicast / reserved 224.0.0.0/4+
      else -> true
    }
  }

  fun createImportHttpClient(
    dnsLookup: (String) -> Array<InetAddress> = { InetAddress.getAllByName(it) },
    enforcePublicHosts: Boolean = true
  ): OkHttpClient {
    return OkHttpClient.Builder()
      .connectTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
      .readTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
      .writeTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
      .callTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .retryOnConnectionFailure(false)
      .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.CLEARTEXT))
      .addNetworkInterceptor { chain ->
        val req = chain.request()
        val reqUrl = req.url.toString()
        if (enforcePublicHosts && !verifyRemoteUrlSafeWithDns(reqUrl, dnsLookup)) {
          throw SecurityUrlBlockedException("Enlace bloqueado por apuntar a una red privada o local.")
        }
        chain.proceed(req)
      }
      .build()
  }

  private class SecurityUrlBlockedException(message: String) : IOException(message)

  private class NonHtmlResponseException(message: String) : IOException(message)

  private class StoreBlockedException(message: String) : IOException(message)

  private class HttpStatusFailureException(val code: Int, message: String) : IOException(message)

  suspend fun fetchHtmlSafely(
    rawUrl: String,
    client: OkHttpClient = defaultHttpClient,
    dnsLookup: (String) -> Array<InetAddress> = { InetAddress.getAllByName(it) },
    enforcePublicHosts: Boolean = true
  ): FetchHtmlResult = withContext(Dispatchers.IO) {
    val cleanUrl = rawUrl.trim()
    if (enforcePublicHosts && !verifyRemoteUrlSafeWithDns(cleanUrl, dnsLookup)) {
      throw SecurityUrlBlockedException("Enlace no válido o no permitido (solo HTTP/HTTPS públicos).")
    }
    if (!enforcePublicHosts && !cleanUrl.lowercase(Locale.US).let { it.startsWith("http://") || it.startsWith("https://") }) {
      throw SecurityUrlBlockedException("Enlace no válido (usa http:// o https://).")
    }

    try {
      executeHtmlRequest(cleanUrl, client, enforcePublicHosts, dnsLookup)
    } catch (e: IOException) {
      // Si Android network_security_config bloqueó http:// por texto claro, reintenta una vez con https://
      val msg = e.message.orEmpty().lowercase(Locale.US)
      if (cleanUrl.startsWith("http://", ignoreCase = true) &&
        (msg.contains("cleartext") || e is java.net.UnknownServiceException)
      ) {
        val upgraded = "https://" + cleanUrl.substringAfter("://")
        if (enforcePublicHosts && !verifyRemoteUrlSafeWithDns(upgraded, dnsLookup)) {
          throw SecurityUrlBlockedException("Enlace no válido o no permitido.")
        }
        executeHtmlRequest(upgraded, client, enforcePublicHosts, dnsLookup)
      } else {
        throw e
      }
    }
  }

  private fun executeHtmlRequest(
    targetUrl: String,
    client: OkHttpClient,
    enforcePublicHosts: Boolean,
    dnsLookup: (String) -> Array<InetAddress>
  ): FetchHtmlResult {
    val request = Request.Builder()
      .url(targetUrl)
      .header("User-Agent", USER_AGENT)
      .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
      .header("Accept-Language", "es-MX,es;q=0.9,en;q=0.8,ja;q=0.7")
      .get()
      .build()

    client.newCall(request).execute().use { response ->
      val finalUrl = response.request.url.toString()
      if (enforcePublicHosts && !verifyRemoteUrlSafeWithDns(finalUrl, dnsLookup)) {
        throw SecurityUrlBlockedException("La redirección apunta a una dirección no permitida.")
      }

      val body = response.body
      val contentType = response.header("Content-Type")?.lowercase(Locale.US).orEmpty()
      val isHtmlType = contentType.isEmpty() ||
        contentType.contains("text/html") ||
        contentType.contains("application/xhtml+xml")

      val code = response.code
      if (code == 403 || code == 429) {
        throw StoreBlockedException("La tienda bloqueó la lectura ($code)")
      }
      if (code == 404 || code == 410) {
        throw HttpStatusFailureException(code, "No se encontró el producto en ese enlace ($code)")
      }
      if (!response.isSuccessful && code != 503) {
        throw HttpStatusFailureException(code, "La tienda respondió con error HTTP $code")
      }
      if (!isHtmlType) {
        throw NonHtmlResponseException("La página no contiene información legible")
      }
      if (body == null) {
        throw NonHtmlResponseException("La página no devolvió contenido legible")
      }

      val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
      val htmlBytes = readStreamUpToLimit(body.byteStream(), MAX_HTML_BYTES)
      val htmlText = String(htmlBytes, charset)

      if (htmlText.isBlank()) {
        throw NonHtmlResponseException("La página no contiene información legible")
      }

      val lowerHtml = htmlText.lowercase(Locale.US)
      val hasChallenge = lowerHtml.contains("cf-browser-verification") ||
        lowerHtml.contains("challenge-platform") ||
        lowerHtml.contains("cf-turnstile") ||
        (code == 503 && (lowerHtml.contains("captcha") || lowerHtml.contains("cloudflare") || lowerHtml.contains("attention required"))) ||
        (lowerHtml.contains("g-recaptcha") && !lowerHtml.contains("og:title") && !lowerHtml.contains("application/ld+json"))
      if (hasChallenge || code == 503) {
        throw StoreBlockedException("La tienda bloqueó la lectura")
      }

      if (contentType.isEmpty() && !lowerHtml.contains("<html") && !lowerHtml.contains("<head") && !lowerHtml.contains("<body") && !lowerHtml.contains("<title")) {
        throw NonHtmlResponseException("La página no contiene información legible")
      }

      return FetchHtmlResult(finalUrl = finalUrl, html = htmlText)
    }
  }

  private fun readStreamUpToLimit(input: java.io.InputStream, maxBytes: Int): ByteArray {
    val buffer = ByteArray(8192)
    val out = ByteArrayOutputStream()
    var total = 0
    input.use { stream ->
      while (true) {
        val read = stream.read(buffer)
        if (read == -1) break
        val remaining = maxBytes - total
        if (remaining <= 0) break
        val toWrite = minOf(read, remaining)
        out.write(buffer, 0, toWrite)
        total += toWrite
        if (total >= maxBytes) break
      }
    }
    return out.toByteArray()
  }

  private val defaultHttpClient: OkHttpClient by lazy {
    createImportHttpClient(enforcePublicHosts = true)
  }

  suspend fun fetchAndParseBatch(
    urls: List<String>,
    defaultType: String,
    defaultPreorderDate: String,
    existingWishlist: List<WishlistEntity>,
    existingStores: List<String>,
    fetcher: suspend (String) -> FetchHtmlResult = { url -> fetchHtmlSafely(url) },
    delayMsBetweenSameDomain: Long = SAME_DOMAIN_DELAY_MS,
    onProgress: (current: Int, total: Int, currentUrl: String) -> Unit = { _, _, _ -> }
  ): List<ImportedWishlistDraft> {
    val cleanUrls = urls.map { it.trim() }.filter { it.isNotEmpty() }.take(MAX_BATCH_URLS)
    if (cleanUrls.isEmpty()) return emptyList()

    val existingByNormUrl = existingWishlist
      .filter { it.url.isNotBlank() }
      .associateBy { normalizeWishlistUrl(it.url) }

    val seenInBatch = mutableMapOf<String, String>() // normalizedUrl -> draftId
    val lastHostFetchTimeMs = mutableMapOf<String, Long>()
    val drafts = mutableListOf<ImportedWishlistDraft>()

    cleanUrls.forEachIndexed { index, rawUrl ->
      currentCoroutineContext().ensureActive()
      onProgress(index + 1, cleanUrls.size, rawUrl)

      val hostKey = extractHostKey(rawUrl)
      if (hostKey.isNotEmpty() && delayMsBetweenSameDomain > 0L) {
        val lastAt = lastHostFetchTimeMs[hostKey]
        if (lastAt != null) {
          val elapsed = System.currentTimeMillis() - lastAt
          val waitMs = delayMsBetweenSameDomain - elapsed
          if (waitMs > 0L) {
            delay(waitMs)
          }
        }
      }

      val draft = try {
        val fetched = fetcher(rawUrl)
        if (hostKey.isNotEmpty()) {
          lastHostFetchTimeMs[hostKey] = System.currentTimeMillis()
        }
        val finalNorm = normalizeWishlistUrl(fetched.finalUrl)
        val parsed = parseProductHtml(
          html = fetched.html,
          pageUrl = fetched.finalUrl,
          existingStores = existingStores
        )
        val existingMatch = existingByNormUrl[finalNorm]
        val batchMatchDraftId = seenInBatch[finalNorm]
        val isDup = existingMatch != null || batchMatchDraftId != null
        val dupSource = when {
          existingMatch != null -> "Ya existe en tus registros"
          batchMatchDraftId != null -> "Repetido en este lote"
          else -> null
        }

        val priceStr = parsed.price?.let { formatExtractedPrice(it, parsed.currency) } ?: ""
        val hasAnyReview = parsed.reviewTitle || parsed.reviewPrice || parsed.reviewCurrency || parsed.reviewDate
        val status = if (hasAnyReview || parsed.title.isBlank() || parsed.price == null || parsed.currency.isBlank()) {
          ImportDraftStatus.NEEDS_REVIEW
        } else {
          ImportDraftStatus.READY
        }

        val id = FinancialEngine.uid()
        if (!isDup && finalNorm.isNotBlank()) {
          seenInBatch[finalNorm] = id
        }

        ImportedWishlistDraft(
          draftId = id,
          originalUrl = rawUrl,
          finalUrl = fetched.finalUrl,
          normalizedUrl = finalNorm,
          status = status,
          type = defaultType,
          title = parsed.title,
          store = parsed.store,
          priceText = priceStr,
          currency = parsed.currency,
          preorderDate = defaultPreorderDate,
          releaseDate = parsed.releaseDate,
          releaseDateEstimated = parsed.releaseDateEstimated,
          releaseOriginalLabel = parsed.releaseOriginalLabel,
          imageUrl = parsed.imageUrl,
          notes = parsed.notes,
          reviewTitle = parsed.reviewTitle,
          reviewPrice = parsed.reviewPrice,
          reviewCurrency = parsed.reviewCurrency,
          reviewDate = parsed.reviewDate,
          isDuplicate = isDup,
          duplicateExistingId = existingMatch?.id,
          duplicateMatchSource = dupSource,
          duplicateResolution = DuplicateResolution.SKIP
        )
      } catch (cancel: CancellationException) {
        throw cancel
      } catch (e: Throwable) {
        val friendlyReason = mapFetchErrorMessage(e)
        val norm = normalizeWishlistUrl(rawUrl)
        ImportedWishlistDraft(
          draftId = FinancialEngine.uid(),
          originalUrl = rawUrl,
          finalUrl = rawUrl,
          normalizedUrl = norm,
          status = ImportDraftStatus.FAILED,
          errorMessage = friendlyReason,
          type = defaultType,
          store = mapStoreFromUrl(rawUrl, existingStores),
          preorderDate = defaultPreorderDate
        )
      }

      drafts.add(draft)
    }

    return drafts
  }

  private fun extractHostKey(rawUrl: String): String {
    return try {
      URI(rawUrl.trim()).host?.lowercase(Locale.US)?.removePrefix("www.").orEmpty()
    } catch (_: Exception) {
      ""
    }
  }

  private fun formatExtractedPrice(price: Double, currency: String): String {
    return if (currency.equals("JPY", ignoreCase = true) && kotlin.math.abs(price - price.toLong()) < 0.001) {
      price.toLong().toString()
    } else {
      "%.2f".format(Locale.US, price)
    }
  }

  fun mapFetchErrorMessage(error: Throwable): String {
    return when (error) {
      is StoreBlockedException -> error.message ?: "La tienda bloqueó la lectura"
      is SecurityUrlBlockedException -> error.message ?: "Enlace no válido o no permitido"
      is NonHtmlResponseException -> error.message ?: "La página no contiene información legible"
      is HttpStatusFailureException -> error.message ?: "No se pudo leer la página"
      is SocketTimeoutException, is UnknownHostException, is java.net.ConnectException ->
        "No se pudo conectar con la tienda"
      else -> {
        val msg = error.message.orEmpty().lowercase(Locale.US)
        when {
          msg.contains("timeout") || msg.contains("failed to connect") -> "No se pudo conectar con la tienda"
          msg.contains("403") || msg.contains("429") || msg.contains("captcha") -> "La tienda bloqueó la lectura"
          else -> error.message?.takeIf { it.isNotBlank() } ?: "No se pudo leer este enlace"
        }
      }
    }
  }

  /**
   * Detecta duplicados comparando URL normalizada contra la lista existente y el propio lote.
   */
  fun recomputeDuplicateFlags(
    drafts: List<ImportedWishlistDraft>,
    existingWishlist: List<WishlistEntity>
  ): List<ImportedWishlistDraft> {
    val existingByNorm = existingWishlist
      .filter { it.url.isNotBlank() }
      .associateBy { normalizeWishlistUrl(it.url) }
    val seenNorms = mutableSetOf<String>()

    return drafts.map { draft ->
      val norm = normalizeWishlistUrl(draft.finalUrl.ifBlank { draft.originalUrl })
      val existingMatch = if (norm.isNotBlank()) existingByNorm[norm] else null
      val isBatchRepeat = norm.isNotBlank() && !seenNorms.add(norm)
      val isDup = existingMatch != null || isBatchRepeat
      val dupSource = when {
        existingMatch != null -> "Ya existe en tus registros"
        isBatchRepeat -> "Repetido en este lote"
        else -> null
      }
      draft.copy(
        normalizedUrl = norm,
        isDuplicate = isDup,
        duplicateExistingId = existingMatch?.id,
        duplicateMatchSource = dupSource,
        duplicateResolution = if (!isDup) DuplicateResolution.SKIP else draft.duplicateResolution
      )
    }
  }

  fun parseProductHtml(
    html: String,
    pageUrl: String,
    existingStores: List<String> = emptyList()
  ): ParsedHtmlProduct {
    val doc = Jsoup.parse(html, pageUrl)
    val host = try {
      URI(pageUrl).host?.lowercase(Locale.US).orEmpty()
    } catch (_: Exception) {
      ""
    }
    val resolvedStore = mapStoreFromUrl(pageUrl, existingStores)
    val isNinNin = host == "nin-nin-game.com" || host.endsWith(".nin-nin-game.com")

    if (isNinNin) {
      return parseNinNinProduct(doc, pageUrl, resolvedStore)
    }

    return parseGeneralProduct(doc, pageUrl, resolvedStore)
  }

  private fun parseNinNinProduct(
    doc: Document,
    pageUrl: String,
    resolvedStore: String
  ): ParsedHtmlProduct {
    val h1Title = doc.selectFirst("h1")?.text()?.trim().orEmpty()
    val ogTitle = metaContent(doc, "property", "og:title").orEmpty()
    val docTitle = doc.title().trim()
    val title = listOf(h1Title, ogTitle, docTitle).firstOrNull { it.isNotBlank() }.orEmpty()

    val metaPriceRaw = metaContent(doc, "property", "product:price:amount")
      ?: metaContent(doc, "property", "og:price:amount")
      ?: doc.selectFirst("[itemprop=price]")?.let { el ->
        el.attr("content").takeIf { it.isNotBlank() } ?: el.text()
      }
    val metaCurrencyRaw = metaContent(doc, "property", "product:price:currency")
      ?: metaContent(doc, "property", "og:price:currency")
      ?: doc.selectFirst("[itemprop=priceCurrency]")?.let { el ->
        el.attr("content").takeIf { it.isNotBlank() } ?: el.text()
      }

    var price = metaPriceRaw?.let { parseLocalizedPrice(it) }?.takeIf { it > 0.0 }
    var currency = normalizeCurrencyCode(metaCurrencyRaw).orEmpty()
    var reviewPrice = false
    var reviewCurrency = false

    if (price == null || currency.isBlank()) {
      val jsonLd = extractFromJsonLd(doc, pageUrl)
      if (price == null && jsonLd.price != null) price = jsonLd.price
      if (currency.isBlank() && jsonLd.currency.isNotBlank()) currency = jsonLd.currency
    }

    val ogImage = resolveImageUrl(
      metaContent(doc, "property", "og:image")
        ?: metaContent(doc, "property", "og:image:secure_url")
        ?: doc.selectFirst("#bigpic")?.attr("src")
        ?: doc.selectFirst("img[itemprop=image]")?.attr("src"),
      pageUrl
    )

    val parsedDate = extractNinNinReleaseDate(doc)
    val releaseDate = parsedDate?.isoDate.orEmpty()
    val releaseEstimated = parsedDate?.isEstimated ?: false
    val releaseLabel = parsedDate?.originalLabel

    val bodyText = doc.body()?.text().orEmpty()
    if (price == null && bodyText.isNotBlank()) {
      val fallbackPrice = extractPriceFromVisibleText(bodyText)
      if (fallbackPrice != null) {
        price = fallbackPrice.first
        if (currency.isBlank()) currency = fallbackPrice.second.orEmpty()
        reviewPrice = true
        if (currency.isBlank()) reviewCurrency = true
      }
    }
    if (price != null && currency.isBlank()) {
      reviewCurrency = true
    }

    val notes = buildEstimateNote(releaseEstimated, releaseLabel)

    return ParsedHtmlProduct(
      title = title,
      price = price,
      currency = currency,
      store = resolvedStore,
      releaseDate = releaseDate,
      releaseDateEstimated = releaseEstimated,
      releaseOriginalLabel = releaseLabel,
      imageUrl = ogImage,
      notes = notes,
      reviewTitle = title.isBlank(),
      reviewPrice = reviewPrice || price == null,
      reviewCurrency = reviewCurrency || currency.isBlank(),
      reviewDate = false
    )
  }

  private fun extractNinNinReleaseDate(doc: Document): ParsedReleaseDate? {
    val priorityContainers = listOf(
      "#availability",
      ".availability",
      "#availability_value",
      "#short_description_content",
      ".product-information",
      "#product_reference",
      ".pb-center-column",
      "main"
    )
    val candidateTexts = mutableListOf<String>()
    priorityContainers.forEach { selector ->
      doc.select(selector).forEach { el ->
        val txt = el.text().trim()
        if (txt.isNotBlank()) candidateTexts.add(txt)
      }
    }
    doc.body()?.text()?.takeIf { it.isNotBlank() }?.let { candidateTexts.add(it) }

    val ninPatterns = listOf(
      Regex("""PRE[\s-]*ORDER\s*[:\-]?\s*([0-9]{4}[/\-][0-9]{1,2}(?:[/\-][0-9]{1,2})?)""", RegexOption.IGNORE_CASE),
      Regex("""Release\s*Date\s*[:\-]?\s*([^\n\r|•;]{4,40})""", RegexOption.IGNORE_CASE)
    )

    for (text in candidateTexts) {
      for (pattern in ninPatterns) {
        val match = pattern.find(text)
        if (match != null) {
          val snippet = match.groupValues.getOrNull(1).orEmpty().trim()
          parseReleaseDate(snippet)?.let { return it }
        }
      }
    }
    return extractReleaseDateFromVisibleText(doc.body()?.text().orEmpty())
  }

  private fun parseGeneralProduct(
    doc: Document,
    pageUrl: String,
    resolvedStore: String
  ): ParsedHtmlProduct {
    val jsonLd = extractFromJsonLd(doc, pageUrl)

    val metaTitle = metaContent(doc, "property", "og:title")
      ?: metaContent(doc, "name", "twitter:title")
    val h1Title = doc.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotBlank() }
    val htmlTitle = doc.title().trim().takeIf { it.isNotBlank() }

    val title = jsonLd.title.takeIf { it.isNotBlank() }
      ?: metaTitle?.takeIf { it.isNotBlank() }
      ?: h1Title
      ?: htmlTitle
      ?: ""

    val metaPriceRaw = metaContent(doc, "property", "product:price:amount")
      ?: metaContent(doc, "property", "og:price:amount")
      ?: doc.selectFirst("[itemprop=price]")?.let { el ->
        el.attr("content").takeIf { it.isNotBlank() } ?: el.text()
      }
    val metaCurrencyRaw = metaContent(doc, "property", "product:price:currency")
      ?: metaContent(doc, "property", "og:price:currency")
      ?: doc.selectFirst("[itemprop=priceCurrency]")?.let { el ->
        el.attr("content").takeIf { it.isNotBlank() } ?: el.text()
      }

    var price = jsonLd.price ?: metaPriceRaw?.let { parseLocalizedPrice(it) }?.takeIf { it > 0.0 }
    var currency = jsonLd.currency.takeIf { it.isNotBlank() }
      ?: normalizeCurrencyCode(metaCurrencyRaw).orEmpty()

    val hadStructuredPrice = price != null && price > 0.0
    var priceFromFallback = false
    var currencyFromFallback = false

    val bodyText = doc.body()?.text().orEmpty()
    if (!hadStructuredPrice && bodyText.isNotBlank()) {
      val fallbackPrice = extractPriceFromVisibleText(bodyText)
      if (fallbackPrice != null) {
        price = fallbackPrice.first
        if (currency.isBlank()) {
          currency = fallbackPrice.second.orEmpty()
        }
        priceFromFallback = true
        currencyFromFallback = currency.isBlank()
      }
    }

    val image = jsonLd.imageUrl
      ?: resolveImageUrl(
        metaContent(doc, "property", "og:image")
          ?: metaContent(doc, "property", "og:image:secure_url")
          ?: metaContent(doc, "name", "twitter:image")
          ?: doc.selectFirst("link[rel=image_src]")?.attr("href"),
        pageUrl
      )

    var releaseDate = jsonLd.releaseDate
    var releaseEstimated = jsonLd.releaseDateEstimated
    var releaseLabel = jsonLd.releaseOriginalLabel
    var dateFromFallback = false

    if (releaseDate.isBlank() && bodyText.isNotBlank()) {
      val fallbackDate = extractReleaseDateFromVisibleText(bodyText)
      if (fallbackDate != null) {
        releaseDate = fallbackDate.isoDate
        releaseEstimated = fallbackDate.isEstimated
        releaseLabel = fallbackDate.originalLabel
        dateFromFallback = true
      }
    }

    val notes = buildEstimateNote(releaseEstimated, releaseLabel)

    return ParsedHtmlProduct(
      title = title,
      price = price,
      currency = currency,
      store = resolvedStore,
      releaseDate = releaseDate,
      releaseDateEstimated = releaseEstimated,
      releaseOriginalLabel = releaseLabel,
      imageUrl = image,
      notes = notes,
      reviewTitle = title.isBlank(),
      reviewPrice = priceFromFallback || price == null,
      reviewCurrency = currencyFromFallback || (price != null && currency.isBlank()),
      reviewDate = dateFromFallback
    )
  }

  private fun buildEstimateNote(isEstimated: Boolean, originalLabel: String?): String {
    if (!isEstimated || originalLabel.isNullOrBlank()) return ""
    return "Lanzamiento estimado: ${originalLabel.trim()}"
  }

  private data class JsonLdProductData(
    val title: String = "",
    val price: Double? = null,
    val currency: String = "",
    val imageUrl: String? = null,
    val releaseDate: String = "",
    val releaseDateEstimated: Boolean = false,
    val releaseOriginalLabel: String? = null
  )

  private fun extractFromJsonLd(doc: Document, baseUrl: String): JsonLdProductData {
    val scripts = doc.select("script[type=application/ld+json]")
    for (script in scripts) {
      val raw = script.data().trim().ifBlank { script.html().trim() }
      if (raw.isEmpty()) continue
      val parsed = runCatching { JSONTokener(raw).nextValue() }.getOrNull() ?: continue
      val productObj = findProductJsonObject(parsed) ?: continue

      val title = productObj.optString("name", "").trim()
      val imageUrl = extractJsonLdImage(productObj.opt("image"), baseUrl)
      val (price, currency) = extractJsonLdOfferPrice(productObj.opt("offers"))
      val rawRelease = productObj.optString("releaseDate", "").trim()
        .ifBlank { extractOfferDate(productObj.opt("offers")) }
      val parsedDate = rawRelease.takeIf { it.isNotBlank() }?.let { parseReleaseDate(it) }

      return JsonLdProductData(
        title = title,
        price = price,
        currency = currency,
        imageUrl = imageUrl,
        releaseDate = parsedDate?.isoDate.orEmpty(),
        releaseDateEstimated = parsedDate?.isEstimated ?: false,
        releaseOriginalLabel = parsedDate?.originalLabel
      )
    }
    return JsonLdProductData()
  }

  private fun findProductJsonObject(node: Any?): JSONObject? {
    when (node) {
      is JSONObject -> {
        val typeVal = node.opt("@type")
        val isProduct = when (typeVal) {
          is String -> typeVal.equals("Product", ignoreCase = true) ||
            typeVal.split(',').any { it.trim().equals("Product", ignoreCase = true) }
          is JSONArray -> (0 until typeVal.length()).any {
            typeVal.optString(it).equals("Product", ignoreCase = true)
          }
          else -> false
        }
        if (isProduct) return node

        node.optJSONArray("@graph")?.let { graph ->
          findProductJsonObject(graph)?.let { return it }
        }
        node.optJSONObject("mainEntity")?.let { mainEntity ->
          findProductJsonObject(mainEntity)?.let { return it }
        }
      }
      is JSONArray -> {
        for (i in 0 until node.length()) {
          findProductJsonObject(node.opt(i))?.let { return it }
        }
      }
    }
    return null
  }

  private fun extractJsonLdImage(imageNode: Any?, baseUrl: String): String? {
    val raw = when (imageNode) {
      is String -> imageNode
      is JSONArray -> {
        var found: String? = null
        for (i in 0 until imageNode.length()) {
          val candidate = extractJsonLdImage(imageNode.opt(i), baseUrl)
          if (!candidate.isNullOrBlank()) {
            found = candidate
            break
          }
        }
        found
      }
      is JSONObject -> imageNode.optString("url", "").ifBlank { imageNode.optString("contentUrl", "") }
      else -> null
    }
    return resolveImageUrl(raw, baseUrl)
  }

  private fun extractJsonLdOfferPrice(offersNode: Any?): Pair<Double?, String> {
    when (offersNode) {
      is JSONObject -> {
        val directCurrency = normalizeCurrencyCode(offersNode.optString("priceCurrency", ""))
        val directPrice = listOf(
          offersNode.opt("price")?.toString(),
          offersNode.opt("lowPrice")?.toString(),
          offersNode.opt("highPrice")?.toString()
        ).firstNotNullOfOrNull { raw ->
          raw?.let { parseLocalizedPrice(it) }?.takeIf { it > 0.0 }
        }
        if (directPrice != null) {
          val specCurrency = directCurrency
            ?: normalizeCurrencyCode(
              offersNode.optJSONObject("priceSpecification")?.optString("priceCurrency", "")
            )
          return directPrice to specCurrency.orEmpty()
        }
        offersNode.optJSONObject("priceSpecification")?.let { spec ->
          val specPrice = spec.opt("price")?.toString()?.let { parseLocalizedPrice(it) }?.takeIf { it > 0.0 }
          val specCurr = normalizeCurrencyCode(spec.optString("priceCurrency", "")) ?: directCurrency
          if (specPrice != null) return specPrice to specCurr.orEmpty()
        }
        offersNode.optJSONArray("offers")?.let { nested ->
          return extractJsonLdOfferPrice(nested)
        }
      }
      is JSONArray -> {
        for (i in 0 until offersNode.length()) {
          val (p, c) = extractJsonLdOfferPrice(offersNode.opt(i))
          if (p != null && p > 0.0) return p to c
        }
      }
    }
    return null to ""
  }

  private fun extractOfferDate(offersNode: Any?): String {
    return when (offersNode) {
      is JSONObject -> offersNode.optString("availabilityStarts", "")
        .ifBlank { offersNode.optString("releaseDate", "") }
      is JSONArray -> (0 until offersNode.length())
        .firstNotNullOfOrNull { idx -> extractOfferDate(offersNode.opt(idx)).takeIf { it.isNotBlank() } }
        .orEmpty()
      else -> ""
    }
  }

  private fun metaContent(doc: Document, attrName: String, attrValue: String): String? {
    return doc.selectFirst("meta[$attrName=$attrValue]")
      ?.attr("content")
      ?.trim()
      ?.takeIf { it.isNotBlank() }
  }

  private fun resolveImageUrl(rawImage: String?, baseUrl: String): String? {
    val clean = rawImage?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val resolved = try {
      URI(baseUrl).resolve(clean).toString()
    } catch (_: Exception) {
      clean
    }
    return if (isSafeRemoteUrlSyntax(resolved)) resolved else null
  }

  /**
   * Extrae precio y moneda (null si es `$` ambiguo sin país) desde texto visible cuando
   * la página no expuso JSON-LD ni meta tags de producto.
   */
  fun extractPriceFromVisibleText(visibleText: String): Pair<Double, String?>? {
    if (visibleText.isBlank()) return null

    // 1. Símbolo o prefijo delante del número
    val prefixRegex = Regex(
      """(?i)(MX\$|US\$|CA\$|AU\$|JP¥|USD|MXN|JPY|EUR|GBP|[¥€£$])\s*([0-9][0-9.,\s]{0,18}[0-9]|[0-9]+)(?:\s*(MXN|USD|JPY|EUR|GBP|円))?"""
    )
    val prefixMatch = prefixRegex.find(visibleText)
    if (prefixMatch != null) {
      val prefixSym = prefixMatch.groupValues[1]
      val numRaw = prefixMatch.groupValues[2]
      val suffixSym = prefixMatch.groupValues.getOrNull(3).orEmpty()
      val price = parseLocalizedPrice(numRaw)
      if (price != null && price > 0.0) {
        val curr = normalizeCurrencyCode(suffixSym.ifBlank { prefixSym })
        return price to curr
      }
    }

    // 2. Número seguido de moneda o símbolo japonés
    val suffixRegex = Regex(
      """(?i)([0-9][0-9.,\s]{0,18}[0-9]|[0-9]+)\s*(円|JPY|USD|MXN|EUR|GBP|US\$|MX\$)"""
    )
    val suffixMatch = suffixRegex.find(visibleText)
    if (suffixMatch != null) {
      val numRaw = suffixMatch.groupValues[1]
      val sym = suffixMatch.groupValues[2]
      val price = parseLocalizedPrice(numRaw)
      if (price != null && price > 0.0) {
        return price to normalizeCurrencyCode(sym)
      }
    }

    return null
  }

  fun extractReleaseDateFromVisibleText(visibleText: String): ParsedReleaseDate? {
    if (visibleText.isBlank()) return null
    val keywordRegex = Regex(
      """(?i)(?:release\s*date|release|lanzamiento|fecha\s+de\s+(?:salida|lanzamiento)|salida|発売日|発売|pre[\s-]*order|preventa|estimated|estimado|available|shipping|env[ií]o)\s*[:\-]?\s*([^\n\r|•;]{4,48})"""
    )
    keywordRegex.findAll(visibleText).forEach { match ->
      val snippet = match.groupValues[1].trim()
      parseReleaseDate(snippet)?.let { return it }
    }
    return null
  }

  fun normalizeCurrencyCode(raw: String?): String? {
    val clean = raw?.trim()?.uppercase(Locale.US) ?: return null
    if (clean.isEmpty() || clean == "$") return null
    return when {
      clean in setOf("JPY", "YEN", "JP¥", "¥", "円", "JPN") -> "JPY"
      clean in setOf("USD", "US$", "U.S.$", "US$ ", "DOLLAR", "DOLLARS") -> "USD"
      clean in setOf("MXN", "MX$", "MN", "M.N.", "PESOS") -> "MXN"
      clean in setOf("EUR", "€", "EURO", "EUROS") -> "EUR"
      clean in setOf("GBP", "£") -> "GBP"
      clean in setOf("CAD", "CA$", "C$") -> "CAD"
      clean in setOf("AUD", "AU$", "A$") -> "AUD"
      clean.length == 3 && clean.all { it in 'A'..'Z' } -> clean
      else -> null
    }
  }

  /**
   * Analiza importes en formatos `12,800`, `1,234.56`, `1.234,56`, `49,99` o `1299.50`.
   */
  fun parseLocalizedPrice(raw: String): Double? {
    val cleaned = raw
      .replace("\u00A0", "")
      .replace("\u202F", "")
      .replace(" ", "")
      .trim()
    val tokenMatch = Regex("""\d[\d.,]*\d|\d+""").find(cleaned) ?: return null
    val token = tokenMatch.value

    val hasComma = token.contains(',')
    val hasDot = token.contains('.')

    val normalized = when {
      hasComma && hasDot -> {
        val lastComma = token.lastIndexOf(',')
        val lastDot = token.lastIndexOf('.')
        if (lastDot > lastComma) {
          // Formato 1,234.56
          token.replace(",", "")
        } else {
          // Formato 1.234,56
          token.replace(".", "").replace(',', '.')
        }
      }
      hasComma -> {
        val commaCount = token.count { it == ',' }
        if (commaCount > 1) {
          // Formato 1,234,567
          token.replace(",", "")
        } else {
          val afterComma = token.substringAfter(',')
          val beforeComma = token.substringBefore(',')
          if (afterComma.length == 3 && beforeComma != "0") {
            // Formato miles 12,800
            token.replace(",", "")
          } else {
            // Formato decimal 49,99 o 12,5
            token.replace(',', '.')
          }
        }
      }
      hasDot -> {
        val dotCount = token.count { it == '.' }
        if (dotCount > 1) {
          token.replace(".", "")
        } else {
          token
        }
      }
      else -> token
    }

    return normalized.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
  }

  private val MONTH_MAP = mapOf(
    // Español
    "ene" to 1, "enero" to 1,
    "feb" to 2, "febrero" to 2,
    "mar" to 3, "marzo" to 3,
    "abr" to 4, "abril" to 4,
    "may" to 5, "mayo" to 5,
    "jun" to 6, "junio" to 6,
    "jul" to 7, "julio" to 7,
    "ago" to 8, "agosto" to 8,
    "sep" to 9, "sept" to 9, "septiembre" to 9, "setiembre" to 9,
    "oct" to 10, "octubre" to 10,
    "nov" to 11, "noviembre" to 11,
    "dic" to 12, "diciembre" to 12,
    // Inglés
    "jan" to 1, "january" to 1,
    "february" to 2,
    "march" to 3,
    "apr" to 4, "april" to 4,
    "june" to 6,
    "july" to 7,
    "aug" to 8, "august" to 8,
    "september" to 9,
    "october" to 10,
    "november" to 11,
    "dec" to 12, "december" to 12
  )

  fun parseReleaseDate(rawText: String): ParsedReleaseDate? {
    val text = rawText.trim()
    if (text.isEmpty()) return null

    // 1. YYYY/MM/DD or YYYY-MM-DD
    Regex("""\b((?:19|20)\d{2})[/\-](0?[1-9]|1[0-2])[/\-](0?[1-9]|[12]\d|3[01])\b""")
      .find(text)?.let { m ->
        val iso = buildValidIso(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        if (iso != null) return ParsedReleaseDate(iso, isEstimated = false, originalLabel = m.value)
      }

    // 2. Japanese YYYY年M月D日
    Regex("""((?:19|20)\d{2})\s*年\s*(0?[1-9]|1[0-2])\s*月\s*(0?[1-9]|[12]\d|3[01])\s*日""")
      .find(text)?.let { m ->
        val iso = buildValidIso(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        if (iso != null) return ParsedReleaseDate(iso, isEstimated = false, originalLabel = m.value)
      }

    // 3. Month DD, YYYY (EN) or DD de Mes de YYYY / DD Mes YYYY
    Regex("""(?i)\b([a-záéíóúñ]{3,10})\.?\s+(0?[1-9]|[12]\d|3[01])(?:st|nd|rd|th)?[,]?\s+((?:19|20)\d{2})\b""")
      .find(text)?.let { m ->
        val month = MONTH_MAP[m.groupValues[1].lowercase(Locale.US)]
        if (month != null) {
          val iso = buildValidIso(m.groupValues[3].toInt(), month, m.groupValues[2].toInt())
          if (iso != null) return ParsedReleaseDate(iso, isEstimated = false, originalLabel = m.value)
        }
      }

    Regex("""(?i)\b(0?[1-9]|[12]\d|3[01])(?:\s+de)?\s+([a-záéíóúñ]{3,10})\.?(?:\s+de)?[,]?\s+((?:19|20)\d{2})\b""")
      .find(text)?.let { m ->
        val month = MONTH_MAP[m.groupValues[2].lowercase(Locale.US)]
        if (month != null) {
          val iso = buildValidIso(m.groupValues[3].toInt(), month, m.groupValues[1].toInt())
          if (iso != null) return ParsedReleaseDate(iso, isEstimated = false, originalLabel = m.value)
        }
      }

    // 4. Japanese YYYY年M月
    Regex("""((?:19|20)\d{2})\s*年\s*(0?[1-9]|1[0-2])\s*月""")
      .find(text)?.let { m ->
        val iso = buildValidIso(m.groupValues[1].toInt(), m.groupValues[2].toInt(), 1)
        if (iso != null) return ParsedReleaseDate(iso, isEstimated = true, originalLabel = m.value)
      }

    // 5. YYYY/MM or YYYY-MM
    Regex("""\b((?:19|20)\d{2})[/\-](0?[1-9]|1[0-2])\b""")
      .find(text)?.let { m ->
        val iso = buildValidIso(m.groupValues[1].toInt(), m.groupValues[2].toInt(), 1)
        if (iso != null) return ParsedReleaseDate(iso, isEstimated = true, originalLabel = m.value)
      }

    // 6. MM/YYYY or MM-YYYY
    Regex("""\b(0?[1-9]|1[0-2])[/\-]((?:19|20)\d{2})\b""")
      .find(text)?.let { m ->
        val iso = buildValidIso(m.groupValues[2].toInt(), m.groupValues[1].toInt(), 1)
        if (iso != null) return ParsedReleaseDate(iso, isEstimated = true, originalLabel = m.value)
      }

    // 7. Quarters Q1..Q4 YYYY or YYYY Q1..Q4
    Regex("""(?i)\bQ([1-4])\s*[/\-]?\s*((?:19|20)\d{2})\b""")
      .find(text)?.let { m ->
        val quarter = m.groupValues[1].toInt()
        val year = m.groupValues[2].toInt()
        val startMonth = (quarter - 1) * 3 + 1
        val iso = buildValidIso(year, startMonth, 1)
        if (iso != null) return ParsedReleaseDate(iso, isEstimated = true, originalLabel = m.value)
      }

    Regex("""(?i)\b((?:19|20)\d{2})\s*[/\-]?\s*Q([1-4])\b""")
      .find(text)?.let { m ->
        val year = m.groupValues[1].toInt()
        val quarter = m.groupValues[2].toInt()
        val startMonth = (quarter - 1) * 3 + 1
        val iso = buildValidIso(year, startMonth, 1)
        if (iso != null) return ParsedReleaseDate(iso, isEstimated = true, originalLabel = m.value)
      }

    // 8. Month name + Year (EN/ES): Mar 2027, dic 2027, agosto de 2027
    Regex("""(?i)\b([a-záéíóúñ]{3,10})\.?(?:\s+de)?\s+((?:19|20)\d{2})\b""")
      .find(text)?.let { m ->
        val month = MONTH_MAP[m.groupValues[1].lowercase(Locale.US)]
        if (month != null) {
          val iso = buildValidIso(m.groupValues[2].toInt(), month, 1)
          if (iso != null) return ParsedReleaseDate(iso, isEstimated = true, originalLabel = m.value)
        }
      }

    return null
  }

  private fun buildValidIso(year: Int, month: Int, day: Int): String? {
    return try {
      val date = LocalDate.of(year, month, day)
      val iso = date.toString()
      if (FinancialEnums.isValidStrictIsoDate(iso)) iso else null
    } catch (_: Exception) {
      null
    }
  }

  fun mapStoreFromUrl(
    rawUrl: String,
    existingStores: List<String> = emptyList()
  ): String {
    val rawHost = try {
      URI(rawUrl.trim()).host?.lowercase(Locale.US).orEmpty()
    } catch (_: Exception) {
      ""
    }
    if (rawHost.isEmpty()) return ""
    val hostNoWww = rawHost.removePrefix("www.")
    val mapped = when {
      hostNoWww == "nin-nin-game.com" || hostNoWww.endsWith(".nin-nin-game.com") -> "Nin-Nin Game"
      hostNoWww == "amiami.com" || hostNoWww.endsWith(".amiami.com") -> "AmiAmi"
      hostNoWww == "mandarake.co.jp" || hostNoWww.endsWith(".mandarake.co.jp") -> "Mandarake"
      hostNoWww == "amazon.com" ||
        hostNoWww.startsWith("amazon.") ||
        hostNoWww.contains(".amazon.") -> "Amazon"
      else -> hostNoWww
    }
    return WishlistStoreAutocomplete.normalizeStoreName(mapped, existingStores)
  }

  fun prepareBatchSavePayload(
    drafts: List<ImportedWishlistDraft>,
    existingWishlist: List<WishlistEntity>,
    existingStores: List<String>
  ): Pair<List<WishlistEntity>, List<ObligationEntity>> {
    val existingById = existingWishlist.associateBy { it.id }
    val mutableStores = existingStores.toMutableList()
    val itemsToUpsert = mutableListOf<WishlistEntity>()
    val obligationsToInsert = mutableListOf<ObligationEntity>()

    drafts.forEach { draft ->
      if (!draft.isValidToSave) return@forEach

      val normalizedStore = WishlistStoreAutocomplete.normalizeStoreName(draft.store, mutableStores)
      if (normalizedStore.isNotBlank() && mutableStores.none { it.equals(normalizedStore, ignoreCase = true) }) {
        mutableStores.add(normalizedStore)
      }

      val cleanTitle = draft.title.trim()
      val cleanPrice = draft.parsedPrice ?: return@forEach
      val cleanCurrency = draft.currency.trim().uppercase(Locale.US)
      val cleanUrl = draft.finalUrl.ifBlank { draft.originalUrl }.trim()
      val cleanImageUrl = draft.imageUrl?.trim()?.takeIf { it.isNotBlank() && isSafeRemoteUrlSyntax(it) }
      val cleanPreorder = draft.preorderDate.trim()
      val cleanRelease = draft.releaseDate.trim()
      val cleanNotes = draft.notes.trim()

      val existing = if (draft.isDuplicate && draft.duplicateResolution == DuplicateResolution.UPDATE_EXISTING) {
        draft.duplicateExistingId?.let { existingById[it] }
      } else {
        null
      }

      val entity = if (existing != null) {
        existing.copy(
          type = draft.type,
          title = cleanTitle,
          store = normalizedStore,
          preorderDate = cleanPreorder.ifBlank { existing.preorderDate },
          releaseDate = cleanRelease.ifBlank { existing.releaseDate },
          currency = cleanCurrency,
          priceCents = cleanPrice.toCents(),
          url = cleanUrl.ifBlank { existing.url },
          notes = cleanNotes.ifBlank { existing.notes },
          imageUrl = cleanImageUrl ?: existing.imageUrl
        )
      } else {
        WishlistEntity(
          id = FinancialEngine.uid(),
          type = draft.type,
          title = cleanTitle,
          store = normalizedStore,
          preorderDate = cleanPreorder,
          releaseDate = cleanRelease,
          currency = cleanCurrency,
          price = cleanPrice,
          url = cleanUrl,
          notes = cleanNotes,
          status = "PENDING",
          imageUrl = cleanImageUrl
        )
      }
      itemsToUpsert.add(entity)

      if (draft.createScheduledObligation && draft.canScheduleLaunchObligation) {
        val mxnAmt = draft.effectiveMxnForObligation
        if (mxnAmt != null && mxnAmt > 0.0 && FinancialEnums.isValidStrictIsoDate(cleanRelease)) {
          val origPriceLabel = if (cleanCurrency != "MXN") {
            " • Orig: $cleanCurrency ${formatExtractedPrice(cleanPrice, cleanCurrency)}"
          } else {
            ""
          }
          val urlLabel = if (cleanUrl.isNotBlank()) " • $cleanUrl" else ""
          val obTitle = "${cleanTitle}$origPriceLabel$urlLabel".take(180)
          obligationsToInsert.add(
            ObligationEntity(
              id = FinancialEngine.uid(),
              title = obTitle,
              type = "EXPENSE",
              category = "Compras",
              amount = mxnAmt,
              frequency = "ONCE",
              dueDate = cleanRelease,
              paymentRestriction = "ANY",
              done = false
            )
          )
        }
      }
    }

    return itemsToUpsert to obligationsToInsert
  }

  @Volatile
  internal var thumbnailLoaderForTests: (suspend (String?) -> ImageBitmap?)? = null

  /**
   * Descarga y decodifica una miniatura de producto usando el cliente OkHttp existente,
   * validando host público y límite de bytes, con caché LRU en memoria.
   */
  suspend fun loadSafeThumbnailBitmap(
    imageUrl: String?,
    client: OkHttpClient = defaultHttpClient
  ): ImageBitmap? = withContext(Dispatchers.IO) {
    thumbnailLoaderForTests?.let { return@withContext it(imageUrl) }
    val cleanUrl = imageUrl?.trim()?.takeIf { it.isNotBlank() } ?: return@withContext null
    if (!isSafeRemoteUrlSyntax(cleanUrl)) return@withContext null

    imageCache.get(cleanUrl)?.let { return@withContext it }
    if (!verifyRemoteUrlSafeWithDns(cleanUrl)) return@withContext null

    return@withContext runCatching {
      val req = Request.Builder()
        .url(cleanUrl)
        .header("User-Agent", USER_AGENT)
        .get()
        .build()

      client.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return@runCatching null
        val contentType = resp.header("Content-Type")?.lowercase(Locale.US).orEmpty()
        if (contentType.isNotEmpty() && !contentType.startsWith("image/")) {
          return@runCatching null
        }
        val body = resp.body ?: return@runCatching null
        val bytes = readStreamUpToLimit(body.byteStream(), MAX_IMAGE_BYTES)
        if (bytes.isEmpty()) return@runCatching null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

        var sample = 1
        while (bounds.outWidth / sample > 360 || bounds.outHeight / sample > 360) {
          sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
          inSampleSize = sample
          inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return@runCatching null
        val imgBmp = bmp.asImageBitmap()
        imageCache.put(cleanUrl, imgBmp)
        imgBmp
      }
    }.getOrNull()
  }
}
