package com.example.domain

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.data.local.ObligationEntity
import com.example.data.local.WishlistEntity
import com.example.data.security.AppLogger
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLDecoder
import java.net.UnknownHostException
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.ConnectionSpec
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

enum class ImportDraftStatus {
  READY,
  NEEDS_REVIEW,
  NEEDS_BROWSER_CAPTURE,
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
  val directFetchPhaseCode: String? = null,
  val lastCapturePhaseDiagnostic: String? = null,
  val lastCaptureSummary: String? = null,
  val missingCaptureFields: List<String> = emptyList(),
  val captureRetryAttempted: Boolean = false,
  val userEditedFields: Set<String> = emptySet(),
  val type: String = "PREORDER",
  val title: String = "",
  val store: String = "",
  val priceText: String = "",
  val currency: String = "",
  val preorderDate: String = "",
  val releaseDate: String = "",
  val releaseDateEstimated: Boolean = false,
  val releaseOriginalLabel: String? = null,
  val storeStatus: String? = null,
  val isJpyLockedStore: Boolean = false,
  val imageUrl: String? = null,
  val notes: String = "",
  val reviewTitle: Boolean = false,
  val reviewPrice: Boolean = false,
  val reviewCurrency: Boolean = false,
  val reviewDate: Boolean = false,
  val reviewReason: String? = null,
  val isDuplicate: Boolean = false,
  val duplicateExistingId: String? = null,
  val duplicateMatchSource: String? = null,
  val duplicateResolution: DuplicateResolution = DuplicateResolution.SKIP,
  val estimatedMxnText: String = "",
  val createScheduledObligation: Boolean = false
) {
  val needsBrowserCapture: Boolean
    get() = status == ImportDraftStatus.NEEDS_BROWSER_CAPTURE

  val hasReviewAlert: Boolean
    get() = reviewTitle || reviewPrice || reviewCurrency || reviewDate

  val parsedPrice: Double?
    get() = WishlistLinkImporter.parseLocalizedPrice(
      raw = priceText,
      expectedCurrency = currency.trim().takeIf { it.isNotBlank() }
    )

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
    get() {
      val cleanCurr = currency.trim().uppercase(Locale.US)
      val hasValidPrice = (parsedPrice ?: 0.0) > 0.0
      val jpyRuleOk = !isJpyLockedStore || (cleanCurr == "JPY" && !reviewCurrency && hasValidPrice)
      return status != ImportDraftStatus.FAILED &&
        !(isDuplicate && duplicateResolution == DuplicateResolution.SKIP) &&
        title.isNotBlank() &&
        hasValidPrice &&
        hasSupportedCurrency &&
        jpyRuleOk
    }
}

data class ParsedReleaseDate(
  val isoDate: String,
  val isEstimated: Boolean,
  val originalLabel: String,
  val requiresReview: Boolean = false
)

data class ParsedHtmlProduct(
  val title: String = "",
  val price: Double? = null,
  val currency: String = "",
  val store: String = "",
  val releaseDate: String = "",
  val releaseDateEstimated: Boolean = false,
  val releaseOriginalLabel: String? = null,
  val storeStatus: String? = null,
  val isJpyLockedStore: Boolean = false,
  val imageUrl: String? = null,
  val notes: String = "",
  val reviewTitle: Boolean = false,
  val reviewPrice: Boolean = false,
  val reviewCurrency: Boolean = false,
  val reviewDate: Boolean = false,
  val reviewReason: String? = null,
  val priceSource: String = "ninguna",
  val missingPriceReason: String? = null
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
  const val CONNECT_TIMEOUT_SECONDS = 12L
  const val READ_TIMEOUT_SECONDS = 20L
  const val WRITE_TIMEOUT_SECONDS = 15L
  const val CALL_TIMEOUT_SECONDS = 35L
  const val DEFAULT_DIRECT_RETRIES = 2
  const val DEFAULT_RETRY_BACKOFF_MS = 400L
  const val SAME_DOMAIN_DELAY_MS = 2_000L

  internal const val USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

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
   * Normaliza una URL para detectar duplicados usando allowlist de parámetros por tienda
   * cuando aplica (p. ej. `gcode`/`scode` en AmiAmi) o eliminando `utm_*` en otras tiendas.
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

    var cleanPath = (uri.rawPath ?: "")
      .trimEnd('/')
      .replace(Regex("/+"), "/")

    val storeRule = StoreParserRules.findRuleForHost(host)
    if (storeRule?.domain == "amazon.com.mx") {
      val asinMatch = Regex("""/(?:dp|gp/product)/([A-Za-z0-9]{10})(?:/|$)""", RegexOption.IGNORE_CASE)
        .find(cleanPath)
      if (asinMatch != null) {
        cleanPath = "/dp/${asinMatch.groupValues[1].uppercase(Locale.US)}"
      }
    }

    val rawQuery = uri.rawQuery
    val keptQuery = if (!rawQuery.isNullOrBlank()) {
      val filteredParams = rawQuery.split('&')
        .mapNotNull { param ->
          if (param.isBlank()) return@mapNotNull null
          val rawKey = param.substringBefore('=')
          val decodedKey = runCatching {
            URLDecoder.decode(rawKey, Charsets.UTF_8.name())
          }.getOrDefault(rawKey).lowercase(Locale.US)
          if (storeRule != null) {
            if (decodedKey in storeRule.allowedQueryParams) {
              decodedKey to param
            } else {
              null
            }
          } else {
            if (decodedKey.startsWith("utm_")) null else (decodedKey to param)
          }
        }
      if (storeRule != null) {
        filteredParams.sortedBy { it.first }.joinToString("&") { it.second }
      } else {
        filteredParams.joinToString("&") { it.second }
      }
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

    if (!host.contains('.') || host.startsWith('.') || host.endsWith('.')) return false
    return true
  }

  fun verifyRemoteUrlSafeWithDns(
    rawUrl: String,
    dnsLookup: (String) -> Array<InetAddress> = { host -> InetAddress.getAllByName(host) }
  ): Boolean {
    return try {
      resolveAndVerifyPublicDns(rawUrl, dnsLookup, logOutcome = false) > 0
    } catch (_: Exception) {
      false
    }
  }

  /**
   * Valida sintaxis HTTPS pública y resolución DNS diferenciando claramente:
   * - Error de sintaxis / no HTTPS / host local → SecurityUrlBlockedException (no reintentable)
   * - Fallo DNS (UnknownHostException / sin direcciones) → DnsResolutionException (reintentable)
   * - IP privada/loopback/local devuelta por DNS → SecurityUrlBlockedException con motivo explícito (no reintentable)
   * Jamás registra direcciones IP en el log, únicamente si resolvió y la cantidad de direcciones.
   */
  private fun resolveAndVerifyPublicDns(
    rawUrl: String,
    dnsLookup: (String) -> Array<InetAddress>,
    logOutcome: Boolean = true
  ): Int {
    val safeLogUrl = AppLogger.sanitizeUrlForLog(rawUrl)
    if (!isSafeRemoteUrlSyntax(rawUrl)) {
      if (logOutcome) {
        AppLogger.w("ImportDirect", "dns_syntax_blocked url=$safeLogUrl")
      }
      throw SecurityUrlBlockedException("Enlace inválido o no permitido (solo HTTPS público).")
    }
    val host = try {
      URI(rawUrl.trim()).host?.trim()?.trim('[', ']')
    } catch (_: Exception) {
      null
    }
    if (host.isNullOrBlank()) {
      throw SecurityUrlBlockedException("Enlace inválido o sin dominio válido.")
    }
    val addresses = try {
      dnsLookup(host)
    } catch (uhe: UnknownHostException) {
      if (logOutcome) {
        AppLogger.w("ImportDirect", "dns_unresolved url=$safeLogUrl err=UnknownHostException")
      }
      throw DnsResolutionException("DNS no pudo resolver el dominio de la tienda", uhe)
    } catch (e: Exception) {
      if (logOutcome) {
        AppLogger.w("ImportDirect", "dns_error url=$safeLogUrl err=${e.javaClass.simpleName}")
      }
      throw DnsResolutionException("Error al resolver DNS del dominio de la tienda", e)
    }

    if (addresses.isEmpty()) {
      if (logOutcome) {
        AppLogger.w("ImportDirect", "dns_empty url=$safeLogUrl addrs=0")
      }
      throw DnsResolutionException("DNS no devolvió direcciones para el dominio de la tienda")
    }
    if (!addresses.all { isPublicIpAddress(it) }) {
      if (logOutcome) {
        AppLogger.w("ImportDirect", "dns_private_blocked url=$safeLogUrl addrs=${addresses.size}")
      }
      throw SecurityUrlBlockedException("Enlace bloqueado por seguridad: el dominio resolvió a una red privada o local.")
    }
    if (logOutcome) {
      AppLogger.i("ImportDirect", "dns_ok url=$safeLogUrl resolved=true addrs=${addresses.size}")
    }
    return addresses.size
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
      if ((b0 and 0xFE) == 0xFC) return false
      if (b0 == 0xFE && (b1 and 0xC0) == 0x80) return false
      val allZeroFirst15 = (0 until 15).all { bytes[it].toInt() == 0 }
      if (allZeroFirst15 && (bytes[15].toInt() == 0 || bytes[15].toInt() == 1)) return false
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
      b0 == 0 -> false
      b0 == 10 -> false
      b0 == 100 && (b1 and 0xC0) == 64 -> false
      b0 == 127 -> false
      b0 == 169 && b1 == 254 -> false
      b0 == 172 && b1 in 16..31 -> false
      b0 == 192 && b1 == 0 && b2 == 0 -> false
      b0 == 192 && b1 == 168 -> false
      b0 == 198 && (b1 == 18 || b1 == 19) -> false
      b0 >= 224 -> false
      else -> true
    }
  }

  fun createImportHttpClient(
    dnsLookup: (String) -> Array<InetAddress> = { InetAddress.getAllByName(it) },
    enforcePublicHosts: Boolean = true,
    cookieJar: CookieJar = CookieJar.NO_COOKIES,
    retryOnConnectionFailure: Boolean = false,
    connectTimeoutSeconds: Long = CONNECT_TIMEOUT_SECONDS,
    readTimeoutSeconds: Long = READ_TIMEOUT_SECONDS,
    writeTimeoutSeconds: Long = WRITE_TIMEOUT_SECONDS,
    callTimeoutSeconds: Long = CALL_TIMEOUT_SECONDS
  ): OkHttpClient {
    return OkHttpClient.Builder()
      .connectTimeout(connectTimeoutSeconds, TimeUnit.SECONDS)
      .readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
      .writeTimeout(writeTimeoutSeconds, TimeUnit.SECONDS)
      .callTimeout(maxOf(callTimeoutSeconds, connectTimeoutSeconds + 10L), TimeUnit.SECONDS)
      .followRedirects(true)
      .followSslRedirects(true)
      .retryOnConnectionFailure(retryOnConnectionFailure)
      .cookieJar(cookieJar)
      .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.CLEARTEXT))
      .addNetworkInterceptor { chain ->
        val req = chain.request()
        val reqUrl = req.url.toString()
        if (enforcePublicHosts) {
          resolveAndVerifyPublicDns(reqUrl, dnsLookup, logOutcome = false)
        }
        chain.proceed(req)
      }
      .build()
  }

  private class SecurityUrlBlockedException(message: String) : IOException(message)

  internal class DnsResolutionException(message: String, cause: Throwable? = null) : IOException(message, cause)

  private class NonHtmlResponseException(message: String) : IOException(message)

  private class StoreBlockedException(message: String) : IOException(message)

  private class HttpStatusFailureException(val code: Int, message: String) : IOException(message)

  internal fun isRetryableDirectFetchError(error: Throwable): Boolean {
    return when (error) {
      is SecurityUrlBlockedException,
      is StoreBlockedException,
      is HttpStatusFailureException,
      is NonHtmlResponseException,
      is SSLException -> false
      is DnsResolutionException,
      is UnknownHostException,
      is ConnectException,
      is SocketTimeoutException -> true
      is IOException -> true
      else -> false
    }
  }

  suspend fun fetchHtmlSafely(
    rawUrl: String,
    client: OkHttpClient = defaultHttpClient,
    dnsLookup: (String) -> Array<InetAddress> = { InetAddress.getAllByName(it) },
    enforcePublicHosts: Boolean = true,
    maxRetries: Int = DEFAULT_DIRECT_RETRIES,
    retryBackoffMs: Long = DEFAULT_RETRY_BACKOFF_MS,
    cookieJarForRetry: CookieJar? = null
  ): FetchHtmlResult = withContext(Dispatchers.IO) {
    val cleanUrl = rawUrl.trim()
    val safeUrl = AppLogger.sanitizeUrlForLog(cleanUrl)
    if (!cleanUrl.startsWith("https://", ignoreCase = true)) {
      AppLogger.w("ImportDirect", "url_rejected_non_https url=$safeUrl")
      throw SecurityUrlBlockedException("Enlace inválido o no HTTPS (solo se permiten enlaces https://).")
    }
    if (!isSafeRemoteUrlSyntax(cleanUrl)) {
      AppLogger.w("ImportDirect", "url_rejected_syntax url=$safeUrl")
      throw SecurityUrlBlockedException("Enlace no válido o no permitido (solo HTTPS público).")
    }

    val boundedRetries = maxRetries.coerceIn(0, 2)
    var lastError: Throwable? = null

    for (attempt in 0..boundedRetries) {
      currentCoroutineContext().ensureActive()
      val attemptNum = attempt + 1
      val totalAttempts = boundedRetries + 1
      val isRetryAttempt = attempt > 0
      val attemptStartMs = System.currentTimeMillis()
      AppLogger.i(
        "ImportDirect",
        "fetch_attempt=$attemptNum/$totalAttempts url=$safeUrl retryMode=$isRetryAttempt"
      )

      val attemptClient = if (!isRetryAttempt) {
        client
      } else {
        client.newBuilder()
          .retryOnConnectionFailure(true)
          .connectTimeout(15L, TimeUnit.SECONDS)
          .readTimeout(25L, TimeUnit.SECONDS)
          .writeTimeout(15L, TimeUnit.SECONDS)
          .callTimeout(45L, TimeUnit.SECONDS)
          .apply {
            if (cookieJarForRetry != null) {
              cookieJar(cookieJarForRetry)
            }
          }
          .build()
      }

      try {
        if (enforcePublicHosts) {
          resolveAndVerifyPublicDns(cleanUrl, dnsLookup, logOutcome = true)
        }
        return@withContext executeHtmlRequest(
          targetUrl = cleanUrl,
          client = attemptClient,
          enforcePublicHosts = enforcePublicHosts,
          dnsLookup = dnsLookup,
          attemptNum = attemptNum,
          attemptStartMs = attemptStartMs
        )
      } catch (cancel: CancellationException) {
        throw cancel
      } catch (e: Throwable) {
        lastError = e
        val elapsedMs = System.currentTimeMillis() - attemptStartMs
        val retryable = isRetryableDirectFetchError(e)
        val (_, phaseCode) = mapFetchErrorWithPhaseCode(e)
        AppLogger.w(
          "ImportDirect",
          "fetch_error attempt=$attemptNum/$totalAttempts url=$safeUrl phase=$phaseCode ms=$elapsedMs retryable=$retryable err=${e.javaClass.simpleName}",
          e
        )
        if (!retryable || attempt >= boundedRetries) {
          throw e
        }
        val waitMs = retryBackoffMs * attemptNum
        if (waitMs > 0L) {
          delay(waitMs)
        }
      }
    }

    throw (lastError ?: IOException("No se pudo conectar con la tienda"))
  }

  private fun executeHtmlRequest(
    targetUrl: String,
    client: OkHttpClient,
    enforcePublicHosts: Boolean,
    dnsLookup: (String) -> Array<InetAddress>,
    attemptNum: Int,
    attemptStartMs: Long
  ): FetchHtmlResult {
    val request = Request.Builder()
      .url(targetUrl)
      .header("User-Agent", USER_AGENT)
      .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
      .header("Accept-Language", "es-MX,es;q=0.9,en-US;q=0.8,en;q=0.7,ja;q=0.6")
      .header("Upgrade-Insecure-Requests", "1")
      .get()
      .build()

    client.newCall(request).execute().use { response ->
      val finalUrl = response.request.url.toString()
      val safeFinalUrl = AppLogger.sanitizeUrlForLog(finalUrl)
      if (!finalUrl.startsWith("https://", ignoreCase = true)) {
        AppLogger.w("ImportDirect", "redirect_blocked_non_https attempt=$attemptNum url=$safeFinalUrl")
        throw SecurityUrlBlockedException("La redirección apunta a una dirección no HTTPS o no permitida.")
      }
      if (enforcePublicHosts && !finalUrl.equals(targetUrl, ignoreCase = true)) {
        resolveAndVerifyPublicDns(finalUrl, dnsLookup, logOutcome = false)
      }

      val body = response.body
      val contentType = response.header("Content-Type")?.lowercase(Locale.US).orEmpty()
      val isHtmlType = contentType.isEmpty() ||
        contentType.contains("text/html") ||
        contentType.contains("application/xhtml+xml")

      val code = response.code
      val elapsedMs = System.currentTimeMillis() - attemptStartMs
      if (code == 403 || code == 429) {
        AppLogger.w("ImportDirect", "http_blocked attempt=$attemptNum http=$code url=$safeFinalUrl ms=$elapsedMs")
        throw StoreBlockedException("La tienda bloqueó la lectura ($code)")
      }
      if (code == 404 || code == 410) {
        AppLogger.w("ImportDirect", "http_not_found attempt=$attemptNum http=$code url=$safeFinalUrl ms=$elapsedMs")
        throw HttpStatusFailureException(code, "No se encontró el producto en ese enlace ($code)")
      }
      if (!response.isSuccessful && code != 503) {
        AppLogger.w("ImportDirect", "http_error attempt=$attemptNum http=$code url=$safeFinalUrl ms=$elapsedMs")
        throw HttpStatusFailureException(code, "La tienda respondió con error HTTP $code")
      }
      if (!isHtmlType) {
        AppLogger.w("ImportDirect", "non_html_content_type attempt=$attemptNum http=$code type=${contentType.take(40)} url=$safeFinalUrl ms=$elapsedMs")
        throw NonHtmlResponseException("La tienda devolvió una respuesta no HTML (sin información legible)")
      }
      if (body == null) {
        AppLogger.w("ImportDirect", "empty_body attempt=$attemptNum http=$code url=$safeFinalUrl ms=$elapsedMs")
        throw NonHtmlResponseException("La tienda devolvió una respuesta no HTML o vacía (sin información legible)")
      }

      val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
      val htmlBytes = readStreamUpToLimit(body.byteStream(), MAX_HTML_BYTES)
      val htmlText = String(htmlBytes, charset)
      val totalMs = System.currentTimeMillis() - attemptStartMs

      if (htmlText.isBlank()) {
        AppLogger.w("ImportDirect", "blank_html attempt=$attemptNum http=$code bytes=${htmlBytes.size} url=$safeFinalUrl ms=$totalMs")
        throw NonHtmlResponseException("La tienda devolvió una respuesta no HTML o vacía (sin información legible)")
      }

      val lowerHtml = htmlText.lowercase(Locale.US)
      val hasChallenge = lowerHtml.contains("cf-browser-verification") ||
        lowerHtml.contains("challenge-platform") ||
        lowerHtml.contains("cf-turnstile") ||
        (code == 503 && (lowerHtml.contains("captcha") || lowerHtml.contains("cloudflare") || lowerHtml.contains("attention required"))) ||
        (lowerHtml.contains("g-recaptcha") && !lowerHtml.contains("og:title") && !lowerHtml.contains("application/ld+json"))
      if (hasChallenge || code == 503) {
        AppLogger.w(
          "ImportDirect",
          "store_challenge attempt=$attemptNum http=$code bytes=${htmlBytes.size} challenge=$hasChallenge url=$safeFinalUrl ms=$totalMs"
        )
        throw StoreBlockedException(
          if (code == 503) "La tienda bloqueó la lectura (503)" else "La tienda bloqueó la lectura (captcha/anti-bot)"
        )
      }

      if (contentType.isEmpty() && !lowerHtml.contains("<html") && !lowerHtml.contains("<head") && !lowerHtml.contains("<body") && !lowerHtml.contains("<title")) {
        AppLogger.w("ImportDirect", "non_html_payload attempt=$attemptNum http=$code bytes=${htmlBytes.size} url=$safeFinalUrl ms=$totalMs")
        throw NonHtmlResponseException("La tienda devolvió una respuesta no HTML (sin información legible)")
      }

      AppLogger.i(
        "ImportDirect",
        "fetch_ok attempt=$attemptNum http=$code bytes=${htmlBytes.size} url=$safeFinalUrl ms=$totalMs"
      )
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
    createImportHttpClient(enforcePublicHosts = true, cookieJar = CookieJar.NO_COOKIES)
  }

  suspend fun fetchAndParseBatch(
    urls: List<String>,
    defaultType: String,
    defaultPreorderDate: String,
    existingWishlist: List<WishlistEntity>,
    existingStores: List<String>,
    fetcher: (suspend (String) -> FetchHtmlResult)? = null,
    delayMsBetweenSameDomain: Long = SAME_DOMAIN_DELAY_MS,
    onProgress: (current: Int, total: Int, currentUrl: String) -> Unit = { _, _, _ -> },
    storeCurrencyPrefs: StoreCurrencyPrefs? = null,
    cookieJar: CookieJar? = null,
    allowBrowserCaptureFallback: Boolean = true,
    maxDirectRetries: Int = DEFAULT_DIRECT_RETRIES,
    retryBackoffMs: Long = DEFAULT_RETRY_BACKOFF_MS
  ): List<ImportedWishlistDraft> {
    val cleanUrls = urls.map { it.trim() }.filter { it.isNotEmpty() }.take(MAX_BATCH_URLS)
    if (cleanUrls.isEmpty()) return emptyList()

    val effectiveRetryBackoffMs = if (delayMsBetweenSameDomain == 0L) 0L else retryBackoffMs
    val batchCookieJar = if (fetcher == null) (cookieJar ?: InMemoryBatchCookieJar()) else null
    val batchClient = if (fetcher == null) {
      createImportHttpClient(
        enforcePublicHosts = true,
        cookieJar = batchCookieJar!!,
        retryOnConnectionFailure = false
      )
    } else {
      null
    }
    val activeFetcher: suspend (String) -> FetchHtmlResult = if (fetcher == null) {
      { targetUrl ->
        fetchHtmlSafely(
          rawUrl = targetUrl,
          client = batchClient!!,
          maxRetries = maxDirectRetries,
          retryBackoffMs = effectiveRetryBackoffMs,
          cookieJarForRetry = batchCookieJar
        )
      }
    } else {
      { targetUrl ->
        val safeTarget = AppLogger.sanitizeUrlForLog(targetUrl)
        val boundedRetries = maxDirectRetries.coerceIn(0, 2)
        var lastErr: Throwable? = null
        var result: FetchHtmlResult? = null
        for (attempt in 0..boundedRetries) {
          currentCoroutineContext().ensureActive()
          val startMs = System.currentTimeMillis()
          AppLogger.i("ImportDirect", "batch_fetch_attempt=${attempt + 1}/${boundedRetries + 1} url=$safeTarget")
          try {
            result = fetcher(targetUrl)
            val elapsedMs = System.currentTimeMillis() - startMs
            AppLogger.i(
              "ImportDirect",
              "batch_fetch_ok attempt=${attempt + 1} url=$safeTarget bytes=${result.html.length} ms=$elapsedMs"
            )
            break
          } catch (cancel: CancellationException) {
            throw cancel
          } catch (e: Throwable) {
            lastErr = e
            val elapsedMs = System.currentTimeMillis() - startMs
            val retryable = isRetryableDirectFetchError(e)
            val (_, code) = mapFetchErrorWithPhaseCode(e)
            AppLogger.w(
              "ImportDirect",
              "batch_fetch_fail attempt=${attempt + 1}/${boundedRetries + 1} url=$safeTarget phase=$code ms=$elapsedMs retryable=$retryable err=${e.javaClass.simpleName}",
              e
            )
            if (!retryable || attempt >= boundedRetries) {
              throw e
            }
            val waitMs = effectiveRetryBackoffMs * (attempt + 1)
            if (waitMs > 0L) delay(waitMs)
          }
        }
        result ?: throw (lastErr ?: IOException("No se pudo conectar con la tienda"))
      }
    }

    AppLogger.i("ImportBatch", "start count=${cleanUrls.size} type=$defaultType fallbackBrowser=$allowBrowserCaptureFallback")

    val existingByNormUrl = existingWishlist
      .filter { it.url.isNotBlank() }
      .associateBy { normalizeWishlistUrl(it.url) }

    val seenInBatch = mutableMapOf<String, String>()
    val lastHostFetchTimeMs = mutableMapOf<String, Long>()
    val drafts = mutableListOf<ImportedWishlistDraft>()

    cleanUrls.forEachIndexed { index, rawUrl ->
      currentCoroutineContext().ensureActive()
      onProgress(index + 1, cleanUrls.size, rawUrl)

      val hostKey = extractHostKey(rawUrl)
      waitSameDomainDelayIfNeeded(hostKey, lastHostFetchTimeMs, delayMsBetweenSameDomain)

      val draft = try {
        if (!rawUrl.startsWith("https://", ignoreCase = true) || !isSafeRemoteUrlSyntax(rawUrl)) {
          throw SecurityUrlBlockedException("Enlace inválido o no HTTPS (solo se permiten enlaces https://).")
        }
        val fetched = activeFetcher(rawUrl)
        val fetchedHostKey = extractHostKey(fetched.finalUrl).ifBlank { hostKey }
        if (fetchedHostKey.isNotEmpty()) {
          lastHostFetchTimeMs[fetchedHostKey] = System.currentTimeMillis()
        }

        val rule = StoreParserRules.findRuleForUrl(fetched.finalUrl)
          ?: StoreParserRules.findRuleForUrl(rawUrl)
        val doc = Jsoup.parse(fetched.html, fetched.finalUrl)
        var parsed = parseProductDocument(
          doc = doc,
          pageUrl = fetched.finalUrl,
          existingStores = existingStores,
          rule = rule
        )
        var loggedPriceSource = parsed.priceSource
        var loggedMissingPriceReason = parsed.missingPriceReason
        AppLogger.i(
          "ImportParse",
          "store=${rule?.domain ?: "general"} url=${AppLogger.sanitizeUrlForLog(fetched.finalUrl)} priceSource=${parsed.priceSource} hasPrice=${parsed.price != null} curr=${parsed.currency.ifBlank { "-" }} reason=${parsed.missingPriceReason ?: "-"}"
        )
        if (parsed.title.isBlank() && parsed.price == null && parsed.releaseDate.isBlank()) {
          throw NonHtmlResponseException("La página no contiene información legible")
        }
        val displayFinalUrl = fetched.finalUrl

        // Si es una de las 7 tiendas JPY y devolvió otra moneda, intentar a lo sumo 1 cambio seguro a JPY
        if (rule?.forceJpy == true && !parsed.currency.equals("JPY", ignoreCase = true)) {
          val initialCurrency = parsed.currency.trim().uppercase(Locale.US)
          val initialPrice = parsed.price
          val initialSource = parsed.priceSource
          val savedRule = storeCurrencyPrefs?.getPreferredJpyRule(fetchedHostKey)
          val candidatePair = if (savedRule != null) {
            StoreParserRules.applyJpyRuleToUrl(fetched.finalUrl, savedRule)
              ?.let { it to savedRule }
              ?.let { Triple(it.first, it.second, true) }
          } else {
            StoreParserRules.findSafeJpySwitchRuleAndUrl(doc, fetched.finalUrl)
              ?.let { Triple(it.first, it.second, false) }
          }

          var resolvedFromRetry: ParsedHtmlProduct? = null
          if (candidatePair != null) {
            val (switchUrl, sanitizedRule, usedSavedPref) = candidatePair
            val retryHost = extractHostKey(switchUrl).ifBlank { fetchedHostKey }
            waitSameDomainDelayIfNeeded(retryHost, lastHostFetchTimeMs, delayMsBetweenSameDomain)
            val retryResult = try {
              activeFetcher(switchUrl)
            } catch (cancel: CancellationException) {
              throw cancel
            } catch (_: Throwable) {
              null
            }
            if (retryHost.isNotEmpty()) {
              lastHostFetchTimeMs[retryHost] = System.currentTimeMillis()
            }

            if (retryResult != null) {
              val retryDoc = Jsoup.parse(retryResult.html, retryResult.finalUrl)
              val retryParsed = parseProductDocument(
                doc = retryDoc,
                pageUrl = retryResult.finalUrl,
                existingStores = existingStores,
                rule = rule
              )
              AppLogger.i(
                "ImportParse",
                "retry store=${rule.domain} url=${AppLogger.sanitizeUrlForLog(retryResult.finalUrl)} priceSource=${retryParsed.priceSource} hasPrice=${retryParsed.price != null} curr=${retryParsed.currency.ifBlank { "-" }} reason=${retryParsed.missingPriceReason ?: "-"}"
              )
              val sameProduct = isSameProductAfterSwitch(
                originalUrl = fetched.finalUrl,
                originalTitle = parsed.title,
                retriedUrl = retryResult.finalUrl,
                retriedTitle = retryParsed.title
              )
              if (sameProduct &&
                retryParsed.currency.equals("JPY", ignoreCase = true) &&
                (retryParsed.price ?: 0.0) > 0.0
              ) {
                storeCurrencyPrefs?.savePreferredJpyRule(fetchedHostKey, sanitizedRule)
                resolvedFromRetry = retryParsed
              } else if (usedSavedPref) {
                storeCurrencyPrefs?.clearPreferredJpyRule(fetchedHostKey)
              }
            } else if (usedSavedPref) {
              storeCurrencyPrefs?.clearPreferredJpyRule(fetchedHostKey)
            }
          }

          if (resolvedFromRetry != null) {
            parsed = resolvedFromRetry
            loggedPriceSource = resolvedFromRetry.priceSource
            loggedMissingPriceReason = resolvedFromRetry.missingPriceReason
          } else {
            val clearReason = if (initialCurrency.isNotBlank() && initialCurrency != "JPY") {
              "non_jpy_$initialCurrency"
            } else {
              parsed.missingPriceReason ?: "missing_currency"
            }
            AppLogger.w(
              "ImportParse",
              "cleared store=${rule.domain} url=${AppLogger.sanitizeUrlForLog(displayFinalUrl)} initialPriceSource=$initialSource reason=$clearReason"
            )
            parsed = enforceNonJpyFallbackReview(
              parsed = parsed,
              seenPrice = initialPrice,
              seenCurrency = initialCurrency
            ).copy(
              priceSource = initialSource,
              missingPriceReason = clearReason
            )
            loggedPriceSource = initialSource
            loggedMissingPriceReason = clearReason
          }
        } else if (rule?.forceJpy == true && parsed.currency.isBlank()) {
          val reason = parsed.missingPriceReason ?: "no_price_or_currency"
          parsed = parsed.copy(
            price = null,
            currency = "JPY",
            reviewPrice = true,
            reviewCurrency = true,
            missingPriceReason = reason
          )
          loggedMissingPriceReason = reason
        }

        val finalNorm = normalizeWishlistUrl(displayFinalUrl)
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

        AppLogger.i(
          "ImportParse",
          "final store=${rule?.domain ?: "general"} url=${AppLogger.sanitizeUrlForLog(displayFinalUrl)} priceSource=$loggedPriceSource hasPrice=${parsed.price != null} curr=${parsed.currency.ifBlank { "-" }} status=$status reason=${loggedMissingPriceReason ?: "-"}"
        )

        ImportedWishlistDraft(
          draftId = id,
          originalUrl = rawUrl,
          finalUrl = displayFinalUrl,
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
          storeStatus = parsed.storeStatus,
          isJpyLockedStore = rule?.forceJpy == true,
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
        val (friendlyReason, phaseCode) = mapFetchErrorWithPhaseCode(e)
        val norm = normalizeWishlistUrl(rawUrl)
        val rule = StoreParserRules.findRuleForUrl(rawUrl)
        val existingMatch = if (norm.isNotBlank()) existingByNormUrl[norm] else null
        val batchMatchDraftId = if (norm.isNotBlank()) seenInBatch[norm] else null
        val isDup = existingMatch != null || batchMatchDraftId != null
        val dupSource = when {
          existingMatch != null -> "Ya existe en tus registros"
          batchMatchDraftId != null -> "Repetido en este lote"
          else -> null
        }
        val id = FinancialEngine.uid()
        if (!isDup && norm.isNotBlank()) {
          seenInBatch[norm] = id
        }

        val canFallbackToBrowser = allowBrowserCaptureFallback &&
          e !is SecurityUrlBlockedException &&
          StoreWebViewPolicy.normalizeInitialWebViewUrl(rawUrl) != null

        if (canFallbackToBrowser) {
          val lockedJpy = rule?.forceJpy == true
          ImportedWishlistDraft(
            draftId = id,
            originalUrl = rawUrl,
            finalUrl = rawUrl,
            normalizedUrl = norm,
            status = ImportDraftStatus.NEEDS_BROWSER_CAPTURE,
            errorMessage = friendlyReason,
            directFetchPhaseCode = phaseCode,
            lastCapturePhaseDiagnostic = "Lectura directa falló ($phaseCode) → Listo para abrir navegador",
            type = defaultType,
            store = mapStoreFromUrl(rawUrl, existingStores),
            currency = if (lockedJpy) "JPY" else "",
            priceText = "",
            preorderDate = defaultPreorderDate,
            releaseDate = "",
            isJpyLockedStore = lockedJpy,
            reviewTitle = true,
            reviewPrice = true,
            reviewCurrency = lockedJpy,
            reviewReason = friendlyReason,
            isDuplicate = isDup,
            duplicateExistingId = existingMatch?.id,
            duplicateMatchSource = dupSource,
            duplicateResolution = DuplicateResolution.SKIP
          )
        } else {
          ImportedWishlistDraft(
            draftId = id,
            originalUrl = rawUrl,
            finalUrl = rawUrl,
            normalizedUrl = norm,
            status = ImportDraftStatus.FAILED,
            errorMessage = friendlyReason,
            directFetchPhaseCode = phaseCode,
            lastCapturePhaseDiagnostic = "Lectura directa falló ($phaseCode)",
            type = defaultType,
            store = mapStoreFromUrl(rawUrl, existingStores),
            isJpyLockedStore = rule?.forceJpy == true,
            preorderDate = defaultPreorderDate,
            isDuplicate = isDup,
            duplicateExistingId = existingMatch?.id,
            duplicateMatchSource = dupSource,
            duplicateResolution = DuplicateResolution.SKIP
          )
        }
      }

      val filledFields = buildList {
        if (draft.title.isNotBlank()) add("title")
        if (draft.store.isNotBlank()) add("store")
        if (draft.priceText.isNotBlank()) add("price")
        if (draft.currency.isNotBlank()) add("currency")
        if (draft.releaseDate.isNotBlank()) add("releaseDate")
        if (!draft.imageUrl.isNullOrBlank()) add("image")
      }
      AppLogger.i(
        "ImportBatch",
        "item=${index + 1}/${cleanUrls.size} url=${AppLogger.sanitizeUrlForLog(rawUrl)} status=${draft.status} phase=${draft.directFetchPhaseCode ?: "OK"} curr=${draft.currency.ifBlank { "-" }} fields=[${filledFields.joinToString(",")}] dup=${draft.isDuplicate}"
      )
      drafts.add(draft)
    }

    AppLogger.i(
      "ImportBatch",
      "done total=${drafts.size} ready=${drafts.count { it.status == ImportDraftStatus.READY }} review=${drafts.count { it.status == ImportDraftStatus.NEEDS_REVIEW }} browser=${drafts.count { it.status == ImportDraftStatus.NEEDS_BROWSER_CAPTURE }} failed=${drafts.count { it.status == ImportDraftStatus.FAILED }}"
    )
    return drafts
  }

  /**
   * Re-analiza el HTML y/o el snapshot estructurado del DOM visible obtenido desde el WebView integrado,
   * garantizando que lo detectado en el chip y lo pasado al borrador provengan de la misma extracción.
   */
  fun applyWebViewHtmlToDraft(
    existingDraft: ImportedWishlistDraft,
    pageUrl: String,
    html: String,
    existingWishlist: List<WishlistEntity>,
    existingStores: List<String>,
    extractedSnapshot: WebViewExtractedSnapshot? = null
  ): ImportedWishlistDraft {
    val effectiveUrl = pageUrl.trim().ifBlank {
      extractedSnapshot?.url?.trim()?.takeIf { it.isNotBlank() }
        ?: existingDraft.finalUrl.ifBlank { existingDraft.originalUrl }
    }
    val rule = StoreParserRules.findRuleForUrl(effectiveUrl)
      ?: StoreParserRules.findRuleForUrl(existingDraft.originalUrl)
    val doc = Jsoup.parse(html, effectiveUrl)
    var parsed = parseProductDocument(
      doc = doc,
      pageUrl = effectiveUrl,
      existingStores = existingStores,
      rule = rule
    )

    if (extractedSnapshot != null) {
      val snapProbe = StoreWebViewPolicy.resolveProbeFromSnapshot(
        snapshot = extractedSnapshot,
        isJpyLockedStore = rule?.forceJpy == true
      )
      val snapCurr = snapProbe.detectedCurrency?.trim()?.uppercase(Locale.US).orEmpty()
      val snapPrice = snapProbe.detectedPriceDisplay?.let { raw ->
        extractPriceFromVisibleText(raw, expectedCurrency = snapCurr.ifBlank { null })?.first
          ?: parseLocalizedPrice(raw, expectedCurrency = snapCurr.ifBlank { null })
      }?.takeIf { it > 0.0 }

      if (parsed.title.isBlank() && extractedSnapshot.title.isNotBlank()) {
        parsed = parsed.copy(title = extractedSnapshot.title, reviewTitle = false)
      }
      if (snapPrice != null && snapCurr.isNotBlank()) {
        parsed = parsed.copy(
          price = snapPrice,
          currency = snapCurr,
          reviewPrice = false,
          reviewCurrency = false
        )
      }
      if (parsed.releaseDate.isBlank() && extractedSnapshot.releaseDateText.isNotBlank()) {
        parseReleaseDate(
          extractedSnapshot.releaseDateText,
          preferMonthDayOrder = rule?.preferMonthDayOrder == true
        )?.let { rel ->
          parsed = parsed.copy(
            releaseDate = rel.isoDate,
            releaseDateEstimated = rel.isEstimated,
            releaseOriginalLabel = rel.originalLabel,
            reviewDate = rel.requiresReview
          )
        }
      }
      if (parsed.imageUrl.isNullOrBlank() && extractedSnapshot.imageUrl.isNotBlank()) {
        resolveImageUrl(extractedSnapshot.imageUrl, effectiveUrl)?.let { img ->
          parsed = parsed.copy(imageUrl = img)
        }
      }
      if (parsed.storeStatus.isNullOrBlank() && extractedSnapshot.storeStatusText.isNotBlank()) {
        val status = extractStoreStatus(extractedSnapshot.storeStatusText, allowSimplePreorder = true)
          ?: extractedSnapshot.storeStatusText.trim().takeIf { it.length <= 48 }
        if (!status.isNullOrBlank()) {
          parsed = parsed.copy(storeStatus = status)
        }
      }
    }

    if (rule?.forceJpy == true && !parsed.currency.equals("JPY", ignoreCase = true)) {
      parsed = enforceNonJpyFallbackReview(
        parsed = parsed,
        seenPrice = parsed.price,
        seenCurrency = parsed.currency.trim().uppercase(Locale.US)
      )
    } else if (rule?.forceJpy == true && parsed.currency.isBlank()) {
      parsed = parsed.copy(
        price = null,
        currency = "JPY",
        reviewPrice = true,
        reviewCurrency = true,
        reviewReason = if (extractedSnapshot?.priceText?.contains("¥") == true) {
          "La página se ve en ${extractedSnapshot.priceText} pero no pude leer el bloque del precio"
        } else {
          "No se pudo leer el precio en yenes (JPY)"
        }
      )
    } else if (parsed.price == null) {
      val reason = when {
        extractedSnapshot?.priceText?.isNotBlank() == true ->
          "La página se ve en ${extractedSnapshot.priceText} pero no pude leer el bloque del precio"
        rule?.forceJpy == true -> "Falta leer el precio en JPY"
        else -> "Falta el precio del producto"
      }
      parsed = parsed.copy(reviewReason = parsed.reviewReason ?: reason)
    } else if (parsed.reviewDate && parsed.reviewReason.isNullOrBlank()) {
      parsed = parsed.copy(reviewReason = "Falta confirmar la fecha de lanzamiento")
    }

    val edited = existingDraft.userEditedFields
    val keepManualTitle = "title" in edited && existingDraft.title.isNotBlank()
    val mergedTitle = if (keepManualTitle) {
      existingDraft.title
    } else {
      parsed.title.ifBlank { existingDraft.title }
    }

    val keepManualStore = "store" in edited && existingDraft.store.isNotBlank()
    val mergedStore = if (keepManualStore) {
      existingDraft.store
    } else {
      parsed.store.ifBlank { existingDraft.store }
    }

    val keepManualCurrency = "currency" in edited && existingDraft.currency.isNotBlank() && rule?.forceJpy != true
    val mergedCurrency = when {
      rule?.forceJpy == true -> "JPY"
      keepManualCurrency -> existingDraft.currency.trim().uppercase(Locale.US)
      else -> parsed.currency.ifBlank { existingDraft.currency }.trim().uppercase(Locale.US)
    }

    val manualNumericPrice = existingDraft.parsedPrice?.takeIf { it > 0.0 }
    val keepManualPrice = "price" in edited &&
      existingDraft.priceText.isNotBlank() &&
      manualNumericPrice != null &&
      !existingDraft.reviewPrice
    val mergedPrice = if (keepManualPrice) {
      manualNumericPrice
    } else {
      parsed.price
    }
    val mergedPriceText = if (keepManualPrice) {
      existingDraft.priceText
    } else {
      mergedPrice?.let { formatExtractedPrice(it, mergedCurrency) } ?: ""
    }

    val keepManualReleaseDate = "releaseDate" in edited && existingDraft.releaseDate.isNotBlank()
    val mergedReleaseDate = if (keepManualReleaseDate) {
      existingDraft.releaseDate
    } else {
      parsed.releaseDate.ifBlank { existingDraft.releaseDate }
    }
    val mergedReleaseDateEstimated = if (keepManualReleaseDate) {
      existingDraft.releaseDateEstimated
    } else {
      parsed.releaseDateEstimated
    }
    val mergedReleaseOriginalLabel = if (keepManualReleaseDate) {
      existingDraft.releaseOriginalLabel
    } else {
      parsed.releaseOriginalLabel
    }

    val keepManualPreorderDate = "preorderDate" in edited && existingDraft.preorderDate.isNotBlank()
    val mergedPreorderDate = if (keepManualPreorderDate) {
      existingDraft.preorderDate
    } else {
      existingDraft.preorderDate.trim().ifBlank { FinancialEngine.todayISO() }
    }

    val keepManualUrl = "url" in edited && existingDraft.finalUrl.isNotBlank()
    val normalizedTargetUrl = normalizeWishlistUrl(effectiveUrl).ifBlank { effectiveUrl }
    val mergedUrl = if (keepManualUrl) existingDraft.finalUrl else normalizedTargetUrl

    val keepManualImage = "imageUrl" in edited && !existingDraft.imageUrl.isNullOrBlank()
    val mergedImageUrl = if (keepManualImage) {
      existingDraft.imageUrl
    } else {
      parsed.imageUrl?.takeIf { it.isNotBlank() } ?: existingDraft.imageUrl
    }

    val keepManualNotes = "notes" in edited && existingDraft.notes.isNotBlank()
    val mergedNotes = if (keepManualNotes) {
      existingDraft.notes
    } else {
      val baseNote = if (!existingDraft.directFetchPhaseCode.isNullOrBlank() ||
        existingDraft.status == ImportDraftStatus.NEEDS_BROWSER_CAPTURE
      ) {
        appendNote(parsed.notes, "Capturado desde navegador; lectura directa falló")
      } else {
        parsed.notes
      }
      baseNote
    }

    val missingFields = mutableListOf<String>()
    if (mergedTitle.isBlank()) missingFields.add("Título")
    if (mergedPrice == null || mergedPrice <= 0.0) missingFields.add("Precio")
    if (mergedCurrency.isBlank() || !WishlistCurrency.isValid(mergedCurrency)) {
      if ("Moneda" !in missingFields) missingFields.add("Moneda")
    }
    val enforceReleaseDateForPreorder = existingDraft.type == "PREORDER" && (
      extractedSnapshot != null ||
        existingDraft.status == ImportDraftStatus.NEEDS_BROWSER_CAPTURE ||
        existingDraft.captureRetryAttempted ||
        extractedSnapshot?.captureRetryAttempted == true
      )
    val baseReviewDate = if (keepManualReleaseDate) false else parsed.reviewDate
    val effectiveReviewDate = baseReviewDate ||
      (enforceReleaseDateForPreorder && mergedReleaseDate.isBlank())
    if (enforceReleaseDateForPreorder && mergedReleaseDate.isBlank()) {
      missingFields.add("Fecha de lanzamiento")
    }

    val mergedReviewReason = if (parsed.reviewReason.isNullOrBlank() && missingFields.isNotEmpty()) {
      "Faltó capturar: ${missingFields.joinToString(", ")}. Se conservaron los demás datos."
    } else if (missingFields.isEmpty() && !keepManualPrice && parsed.price != null) {
      null
    } else {
      parsed.reviewReason
    }

    val finalNorm = normalizeWishlistUrl(mergedUrl)
    val existingByNormUrl = existingWishlist
      .filter { it.url.isNotBlank() }
      .associateBy { normalizeWishlistUrl(it.url) }
    val existingMatch = if (finalNorm.isNotBlank()) existingByNormUrl[finalNorm] else null
    val isDup = existingMatch != null
    val dupSource = if (existingMatch != null) "Ya existe en tus registros" else null

    val effectiveReviewTitle = mergedTitle.isBlank()
    val effectiveReviewPrice = if (keepManualPrice) false else (parsed.reviewPrice || mergedPrice == null)
    val effectiveReviewCurrency = if (keepManualCurrency) false else (parsed.reviewCurrency || mergedCurrency.isBlank())

    val hasAnyReview = effectiveReviewTitle ||
      effectiveReviewPrice ||
      effectiveReviewCurrency ||
      effectiveReviewDate ||
      missingFields.isNotEmpty()
    val status = if (hasAnyReview || mergedTitle.isBlank() || mergedPrice == null || mergedCurrency.isBlank()) {
      ImportDraftStatus.NEEDS_REVIEW
    } else {
      ImportDraftStatus.READY
    }

    val phaseDiagnostic = StoreWebViewPolicy.buildPostCaptureDiagnostic(
      directFetchPhaseCode = existingDraft.directFetchPhaseCode,
      price = mergedPrice,
      currency = mergedCurrency,
      releaseDate = mergedReleaseDate,
      isReady = (status == ImportDraftStatus.READY),
      reviewReason = mergedReviewReason
    )

    val captureSummary = StoreWebViewPolicy.buildCaptureSummary(
      title = mergedTitle,
      price = mergedPrice,
      currency = mergedCurrency,
      releaseDate = mergedReleaseDate,
      imageUrl = mergedImageUrl
    )

    val resultDraft = existingDraft.copy(
      finalUrl = mergedUrl,
      normalizedUrl = finalNorm,
      status = status,
      errorMessage = null,
      lastCapturePhaseDiagnostic = phaseDiagnostic,
      lastCaptureSummary = captureSummary,
      missingCaptureFields = missingFields,
      captureRetryAttempted = existingDraft.captureRetryAttempted || (extractedSnapshot?.captureRetryAttempted == true),
      title = mergedTitle,
      store = mergedStore,
      priceText = mergedPriceText,
      currency = mergedCurrency,
      preorderDate = mergedPreorderDate,
      releaseDate = mergedReleaseDate,
      releaseDateEstimated = mergedReleaseDateEstimated,
      releaseOriginalLabel = mergedReleaseOriginalLabel,
      storeStatus = parsed.storeStatus ?: existingDraft.storeStatus,
      isJpyLockedStore = rule?.forceJpy == true,
      imageUrl = mergedImageUrl,
      notes = mergedNotes,
      reviewTitle = effectiveReviewTitle,
      reviewPrice = effectiveReviewPrice,
      reviewCurrency = effectiveReviewCurrency,
      reviewDate = effectiveReviewDate,
      reviewReason = mergedReviewReason,
      isDuplicate = isDup,
      duplicateExistingId = existingMatch?.id,
      duplicateMatchSource = dupSource
    )

    val filledFieldNames = buildList {
      if (resultDraft.title.isNotBlank()) add("title")
      if (resultDraft.store.isNotBlank()) add("store")
      if (resultDraft.priceText.isNotBlank()) add("price")
      if (resultDraft.currency.isNotBlank()) add("currency")
      if (resultDraft.releaseDate.isNotBlank()) add("releaseDate")
      if (resultDraft.preorderDate.isNotBlank()) add("preorderDate")
      if (!resultDraft.imageUrl.isNullOrBlank()) add("image")
    }
    AppLogger.i(
      "ImportCapture",
      "applied url=${AppLogger.sanitizeUrlForLog(effectiveUrl)} status=${resultDraft.status} curr=${resultDraft.currency.ifBlank { "-" }} fields=[${filledFieldNames.joinToString(",")}] missing=[${missingFields.joinToString(",")}]"
    )
    return resultDraft
  }

  private suspend fun waitSameDomainDelayIfNeeded(
    hostKey: String,
    lastHostFetchTimeMs: Map<String, Long>,
    delayMsBetweenSameDomain: Long
  ) {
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
  }

  private fun isSameProductAfterSwitch(
    originalUrl: String,
    originalTitle: String,
    retriedUrl: String,
    retriedTitle: String
  ): Boolean {
    val normOrig = normalizeWishlistUrl(originalUrl)
    val normRetry = normalizeWishlistUrl(retriedUrl)
    if (normOrig.isNotBlank() && normOrig == normRetry) return true

    val origHost = extractHostKey(originalUrl)
    val retryHost = extractHostKey(retriedUrl)
    if (origHost.isNotBlank() && origHost != retryHost) return false

    val cleanOrigTitle = originalTitle.trim().lowercase(Locale.US)
    val cleanRetryTitle = retriedTitle.trim().lowercase(Locale.US)
    if (cleanOrigTitle.isNotBlank() && cleanRetryTitle.isNotBlank()) {
      if (cleanOrigTitle == cleanRetryTitle ||
        cleanOrigTitle.contains(cleanRetryTitle) ||
        cleanRetryTitle.contains(cleanOrigTitle)
      ) {
        return true
      }
    }
    val origPath = runCatching { URI(originalUrl).rawPath?.trimEnd('/').orEmpty() }.getOrDefault("")
    val retryPath = runCatching { URI(retriedUrl).rawPath?.trimEnd('/').orEmpty() }.getOrDefault("")
    return origPath.isNotBlank() && origPath == retryPath
  }

  private fun enforceNonJpyFallbackReview(
    parsed: ParsedHtmlProduct,
    seenPrice: Double?,
    seenCurrency: String
  ): ParsedHtmlProduct {
    val cleanCurr = seenCurrency.ifBlank { "otra moneda" }
    val reason = if (seenPrice != null && seenPrice > 0.0 && seenCurrency.isNotBlank() && seenCurrency != "JPY") {
      "La tienda sigue en $cleanCurr (${formatExtractedPrice(seenPrice, cleanCurr)})"
    } else if (seenCurrency.isNotBlank() && seenCurrency != "JPY") {
      "La tienda sigue en $cleanCurr"
    } else {
      "La tienda no mostró el precio en yenes (JPY)"
    }
    val warning = if (seenPrice != null && seenPrice > 0.0 && seenCurrency.isNotBlank() && seenCurrency != "JPY") {
      "Precio visto en $seenCurrency: ${formatExtractedPrice(seenPrice, seenCurrency)}, no es el precio en yenes."
    } else {
      "La tienda no mostró el precio en yenes (JPY). Captúralo manualmente en JPY."
    }
    val mergedNotes = appendNote(parsed.notes, warning)
    return parsed.copy(
      price = null,
      currency = "JPY",
      notes = mergedNotes,
      reviewPrice = true,
      reviewCurrency = true,
      reviewReason = reason
    )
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

  fun mapFetchErrorWithPhaseCode(error: Throwable): Pair<String, String> {
    return when (error) {
      is StoreBlockedException -> {
        val msg = error.message ?: "La tienda bloqueó la lectura"
        val code = when {
          msg.contains("403") -> "403"
          msg.contains("429") -> "429"
          msg.contains("503") -> "503"
          else -> "Bloqueo"
        }
        msg to code
      }
      is SecurityUrlBlockedException -> {
        val msg = error.message ?: "Enlace inválido o no HTTPS"
        val code = if (msg.contains("privada", ignoreCase = true) || msg.contains("local", ignoreCase = true)) {
          "Bloqueo DNS"
        } else {
          "Enlace no HTTPS / inválido"
        }
        msg to code
      }
      is DnsResolutionException, is UnknownHostException ->
        "DNS no pudo resolver el dominio de la tienda" to "DNS"
      is ConnectException ->
        "Conexión rechazada por la tienda" to "Conexión rechazada"
      is SocketTimeoutException ->
        "Tiempo de espera agotado al conectar con la tienda" to "Timeout"
      is SSLException ->
        "Error de seguridad TLS/SSL con la tienda" to "Error TLS"
      is NonHtmlResponseException ->
        (error.message ?: "La tienda devolvió una respuesta no HTML") to "No HTML"
      is HttpStatusFailureException -> {
        val msg = error.message ?: "La tienda respondió con error HTTP ${error.code}"
        msg to "HTTP ${error.code}"
      }
      else -> {
        val msg = error.message.orEmpty().lowercase(Locale.US)
        when {
          msg.contains("timeout") || msg.contains("timed out") ->
            "Tiempo de espera agotado al conectar con la tienda" to "Timeout"
          msg.contains("unable to resolve host") || msg.contains("no address associated") ->
            "DNS no pudo resolver el dominio de la tienda" to "DNS"
          msg.contains("failed to connect") || msg.contains("connection refused") ->
            "Conexión rechazada por la tienda" to "Conexión rechazada"
          msg.contains("ssl") || msg.contains("tls") || msg.contains("handshake") || msg.contains("cert") ->
            "Error de seguridad TLS/SSL con la tienda" to "Error TLS"
          msg.contains("403") -> "La tienda bloqueó la lectura (403)" to "403"
          msg.contains("429") -> "La tienda bloqueó la lectura (429)" to "429"
          msg.contains("503") -> "La tienda bloqueó la lectura (503)" to "503"
          msg.contains("captcha") || msg.contains("cloudflare") ->
            "La tienda bloqueó la lectura (captcha/anti-bot)" to "Bloqueo"
          else ->
            (error.message?.takeIf { it.isNotBlank() } ?: "No se pudo leer este enlace") to "Error de lectura"
        }
      }
    }
  }

  fun mapFetchErrorMessage(error: Throwable): String = mapFetchErrorWithPhaseCode(error).first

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
    val rule = StoreParserRules.findRuleForUrl(pageUrl)
    return parseProductDocument(
      doc = doc,
      pageUrl = pageUrl,
      existingStores = existingStores,
      rule = rule
    )
  }

  private fun parseProductDocument(
    doc: Document,
    pageUrl: String,
    existingStores: List<String>,
    rule: StoreRule?
  ): ParsedHtmlProduct {
    val resolvedStore = mapStoreFromUrl(pageUrl, existingStores)
    return when (rule?.domain) {
      "nin-nin-game.com" -> parseNinNinProduct(doc, pageUrl, resolvedStore, rule)
      "amiami.com",
      "mandarake.co.jp",
      "1999.co.jp",
      "hobby-genki.com",
      "hlj.com",
      "yoyakunow.com" -> parseJapaneseStoreProduct(doc, pageUrl, resolvedStore, rule)
      "amazon.com.mx" -> parseAmazonMxProduct(doc, pageUrl, resolvedStore, rule)
      "aliexpress.com" -> parseAliExpressProduct(doc, pageUrl, resolvedStore, rule)
      else -> parseGeneralProduct(doc, pageUrl, resolvedStore)
    }
  }

  private data class CleanedProductBlock(
    val container: Element,
    val cleanedText: String,
    val rawTextBeforeNoiseRemoval: String,
    val struckPriceNote: String?,
    val storeStatus: String?,
    val hasDepositWarning: Boolean,
    val hasVariantMultiPrice: Boolean
  )

  private fun selectPrimaryProductContainer(doc: Document, rule: StoreRule?): Element {
    return rule?.productContainerSelectors
      ?.firstNotNullOfOrNull { sel -> doc.selectFirst(sel) }
      ?: doc.selectFirst("main, #main, #center_column, .product-detail")
      ?: doc.body()
      ?: doc
  }

  private fun inspectAndCleanProductBlock(
    doc: Document,
    rule: StoreRule?
  ): CleanedProductBlock {
    val container = selectPrimaryProductContainer(doc, rule)

    val clone = container.clone()
    val rawText = clone.text().trim()
    clone.select("script, style, noscript, template").remove()

    // 0. Excluir productos relacionados, vistos recientemente, plantillas, carruseles y bloques personales
    clone.select(
      listOf(
        ".recently-viewed",
        "[class*=recently-viewed]",
        "[class*=recently_viewed]",
        ".recommended-products",
        ".related-products",
        "[class*=related-product]",
        "[class*=more-to-love]",
        "#sims-consolidated",
        "#rhf",
        ".a-carousel-container",
        "#anonCarousel1",
        "#nav-global-location-slot",
        "#contextualIngressPt",
        "#nav-link-accountList",
        ".c-slider",
        ".c-card__price",
        ".c-card__price-usd",
        ".c-product-detail__info-price-usd",
        ".item-detail__price_discount-save",
        ".item-detail__currency",
        ".item-detail__point",
        ".btn-cart-template"
      ).joinToString(", ")
    ).remove()

    // 1. Extraer y eliminar tablas de tasa de conversión estimada (ej. Yoyaku Now)
    clone.select("table, div, section").forEach { el ->
      val txt = el.text()
      if (txt.contains("Tasa de conversión estimada", ignoreCase = true) ||
        txt.contains("Estimated conversion rate", ignoreCase = true) ||
        txt.contains("Exchange Rate Table", ignoreCase = true)
      ) {
        val isOwnWrapper = el.children().none { child ->
          child.text().contains("Tasa de conversión estimada", ignoreCase = true) ||
            child.text().contains("Estimated conversion rate", ignoreCase = true)
        }
        if (isOwnWrapper || el.tagName().equals("table", ignoreCase = true)) {
          el.remove()
        }
      }
    }

    // 2. Extraer y eliminar precios tachados / de lista
    val struckNoteParts = mutableListOf<String>()
    val expectedCurr = when {
      rule?.forceJpy == true -> "JPY"
      rule?.defaultCurrencyIfAmbiguous != null -> rule.defaultCurrencyIfAmbiguous
      else -> null
    }
    clone.select(
      listOf(
        "del",
        "s",
        "strike",
        ".old-price",
        ".regular-price",
        ".list-price",
        ".was-price",
        ".item-detail__price_discount-price",
        ".a-text-price",
        ".a-price[data-a-strike=true]",
        "[class*=price-default--original--]",
        "[class*=price--originalText--]",
        "[style*=line-through]"
      ).joinToString(", ")
    ).forEach { el ->
      val txt = el.text().trim()
      if (txt.isNotBlank()) {
        val parsedStruck = extractPriceFromVisibleText(txt, expectedCurrency = expectedCurr)
          ?: if (expectedCurr != null && txt.contains("$")) {
            parseLocalizedPrice(txt, expectedCurrency = expectedCurr)?.let { it to expectedCurr }
          } else null
        if (parsedStruck != null && parsedStruck.first > 0.0) {
          val currLabel = parsedStruck.second ?: expectedCurr.orEmpty()
          val formatted = if (currLabel == "JPY") {
            "¥${formatExtractedPrice(parsedStruck.first, "JPY")}"
          } else {
            "${currLabel.ifBlank { "" }} ${formatExtractedPrice(parsedStruck.first, currLabel)}".trim()
          }
          if (formatted.isNotBlank() && formatted !in struckNoteParts) {
            struckNoteParts.add(formatted)
          }
        }
      }
      el.remove()
    }
    val struckPriceNote = struckNoteParts.firstOrNull()?.let { "Precio lista/tachado: $it" }

    // 3. Detectar estado en tienda (sin pisar fecha de salida ni estado usuario)
    val storeStatus = extractStoreStatusForRule(clone, rule)

    // 4. Texto limpio sin bloques irrelevantes de puntos/ahorro/equivalentes
    val cleanedText = stripNonProductPriceNoise(clone.text())
    val lowerClean = cleanedText.lowercase(Locale.US)
    val hasDepositWarning = lowerClean.contains("deposit") ||
      lowerClean.contains("down payment") ||
      lowerClean.contains("pago inicial") ||
      lowerClean.contains("anticipo")

    val hasVariantMultiPrice = detectMultipleActivePrices(clone, expectedCurr)

    return CleanedProductBlock(
      container = clone,
      cleanedText = cleanedText,
      rawTextBeforeNoiseRemoval = rawText,
      struckPriceNote = struckPriceNote,
      storeStatus = storeStatus,
      hasDepositWarning = hasDepositWarning,
      hasVariantMultiPrice = hasVariantMultiPrice
    )
  }

  private fun detectMultipleActivePrices(block: Element, expectedCurrency: String?): Boolean {
    val activePriceSelectors = listOf(
      "[itemprop=price]",
      ".product-price",
      ".price",
      ".current-price",
      ".selling_price",
      ".item-detail__price_selling-price",
      ".item-detail__price",
      ".variant-price",
      "[class*=price-default--current--]",
      "[class*=price--currentPriceText--]"
    )
    val distinctPrices = mutableSetOf<Long>()
    activePriceSelectors.forEach { sel ->
      block.select(sel).forEach { el ->
        val rawStr = el.attr("content").ifBlank { el.text() }
        val cleanElText = stripNonProductPriceNoise(rawStr)
        if (Regex("""\d[\d.,]*\s*[\-–~]\s*(?:MX\$|US\$|HK\$|\$|¥)?\s*\d[\d.,]*""").containsMatchIn(cleanElText)) {
          return true
        }
        val parsed = parseLocalizedPrice(cleanElText, expectedCurrency)
        if (parsed != null && parsed > 0.0) {
          distinctPrices.add(parsed.toCents())
        }
      }
    }
    return distinctPrices.size > 1
  }

  private fun stripNonProductPriceNoise(rawText: String): String {
    var txt = rawText
    txt = txt.replace(
      Regex("""\((?:about|approx\.?|appx\.?|aprox\.?|around|est\.?)\s+[^)]{1,45}\)""", RegexOption.IGNORE_CASE),
      " "
    )
    txt = txt.replace(
      Regex("""(?i)Points?\s+Acquired[^.\n]{0,40}"""),
      " "
    )
    txt = txt.replace(
      Regex("""(?i)\b\d[\d.,]*\s*(?:pts?|points?|puntos)\b"""),
      " "
    )
    txt = txt.replace(
      Regex("""(?i)\b(?:you\s+save|save|ahorra|discount|off)\s*[:\-]?\s*(?:HK\$|[¥€£$]|\d[\d.,]*\s*(?:JPY|USD|EUR|MXN|HKD|%|円))[^.\n]{0,30}"""),
      " "
    )
    txt = txt.replace(
      Regex("""(?i)\(?\s*tax\s+included\s*\)?"""),
      " "
    )
    return txt.replace(Regex("""\s{2,}"""), " ").trim()
  }

  private fun stripTrapDatePhrases(rawText: String): String {
    var txt = rawText
    val trapDateValuePart =
      """(?:(?:early|mid|late)\s+)?(?:[a-záéíóúñ]{3,10}\.?\s+\d{1,2}(?:st|nd|rd|th)?,?\s+(?:19|20)\d{2}|[a-záéíóúñ]{3,10}\.?(?:\s+de)?[\s\-]+(?:19|20)\d{2}|\d{1,4}\s*[/\-]\s*\d{1,2}(?:\s*[/\-]\s*\d{1,4})?)"""
    val stopSafeFragment =
      """(?:(?!(?:release\s*date|expected\s+to\s+release|availability\s*date|fecha\s+de\s+(?:salida|lanzamiento))\b)[^\n\r|•;.]){0,35}"""

    // Eliminar frases trampa (Due date / Cancellation Deadline / Order Stop / Entrega gratis / cancelled until)
    txt = txt.replace(
      Regex("""(?i)\b(?:due\s*date|buy\s*now\s*pay\s*later|pay\s*later|cancellation\s*deadline|deadline|order\s*stop|fecha\s*l[ií]mite|entrega\s+gratis|llega\s+el|arrives)\s*[:\-]?\s*(?:$trapDateValuePart|$stopSafeFragment)"""),
      " "
    )
    txt = txt.replace(
      Regex("""(?i)(?:\borders?\s+cannot\s+be\s+)?\bcancelled\s+until\s+(?:$trapDateValuePart|$stopSafeFragment)"""),
      " "
    )
    // Si aparece "(Dec. 7, 2026 Pre-order start.)" sin el prefijo "After ...", evitar capturar Pre-order start como fecha de salida
    txt = txt.replace(
      Regex("""(?i)(?<!After\s[A-Za-z]{3,10}\s?)\(\s*[^)]{0,45}pre[\s-]*order\s*start[^)]*\)"""),
      " "
    )
    return txt.replace(Regex("""\s{2,}"""), " ").trim()
  }

  private fun extractStoreStatusForRule(container: Element, rule: StoreRule?): String? {
    when (rule?.domain) {
      "yoyakunow.com" -> {
        val explicit = container.selectFirst("#product-availability, .product-availability, .status")
          ?.text()?.trim()?.takeIf { it.isNotBlank() }
        if (explicit != null) {
          extractStoreStatus(explicit, allowSimplePreorder = true)?.let { return it }
          val cleaned = explicit.replace(Regex("""(?i)^Estado(?:\s+de\s+la\s+Reserva)?\s*[:\-]\s*"""), "").trim()
          if (cleaned.isNotBlank() && cleaned.length <= 45) return cleaned
        }
        Regex("""(?i)Estado(?:\s+de\s+la\s+Reserva)?\s*[:\-]\s*([^\n\r|•]{3,40})""")
          .find(container.text())
          ?.let { m ->
            val raw = m.groupValues[1].trim()
            extractStoreStatus(raw, allowSimplePreorder = true)?.let { return it }
            if (raw.isNotBlank() && raw.length <= 40) return raw
          }
      }
      "amiami.com" -> {
        val delivery = container.selectFirst(".item-detail__delivery")?.text()?.trim().orEmpty()
        if (delivery.isNotBlank()) {
          extractStoreStatus(delivery, allowSimplePreorder = true)?.let { return it }
        }
      }
      "amazon.com.mx" -> {
        val avail = container.selectFirst("#availability, #preorder-availability-message")?.text()?.trim().orEmpty()
        if (avail.isNotBlank()) {
          extractStoreStatus(avail, allowSimplePreorder = true)?.let { return it }
        }
      }
    }
    return extractStoreStatus(container.text(), allowSimplePreorder = false)
  }

  private fun extractStoreStatus(text: String, allowSimplePreorder: Boolean = false): String? {
    if (text.isBlank()) return null
    val cleanForStatus = text.replace(
      Regex("""(?i)pre[\s-]*order\s*start"""),
      " "
    )
    val statusPatterns = mutableListOf(
      Regex("""(?i)\b(Liberada\s+al\s+p[uú]blico)\b"""),
      Regex("""(?i)\b(Reserva\s+Disponible)\b"""),
      Regex("""(?i)\b(Available\s+for\s+Pre[\s-]*order)\b"""),
      Regex("""(?i)\b(Pre[\s-]*order\s+Closed)\b"""),
      Regex("""(?i)\b(Reservations?\s+Closed)\b"""),
      Regex("""(?i)\b(Order\s+Stop)\b"""),
      Regex("""(?i)\b(Order\s+Closed)\b"""),
      Regex("""(?i)\b(In\s+Stock)\b"""),
      Regex("""(?i)\b(Backordered?)\b"""),
      Regex("""(?i)\b(Sold\s+Out)\b"""),
      Regex("""(?i)\b(Temporalmente\s+agotado)\b"""),
      Regex("""(?i)\b(No\s+disponible\s+por\s+el\s+momento)\b"""),
      Regex("""(?i)\b(Agotado)\b""")
    )
    if (allowSimplePreorder) {
      statusPatterns.add(Regex("""(?i)\b(Pre[\s-]*order|Pre[\s-]*venta|Disponible)\b"""))
    }
    for (pattern in statusPatterns) {
      val match = pattern.find(cleanForStatus)
      if (match != null) {
        return match.groupValues[1].trim()
      }
    }
    return null
  }

  private fun parseNinNinProduct(
    doc: Document,
    pageUrl: String,
    resolvedStore: String,
    rule: StoreRule
  ): ParsedHtmlProduct {
    val block = inspectAndCleanProductBlock(doc, rule)
    val containerTitle = block.container.selectFirst("h1.product-short-desc-title, h1")?.text()?.trim().orEmpty()
    val h1Title = doc.selectFirst("h1.product-short-desc-title, h1")?.text()?.trim().orEmpty()
    val ogTitle = metaContent(doc, "property", "og:title").orEmpty()
    val docTitle = doc.title().trim()
    val title = listOf(containerTitle, h1Title, ogTitle, docTitle).firstOrNull { it.isNotBlank() }.orEmpty()

    // 1. Prioridad absoluta al bloque visible del DOM (texto visible antes que atributo content o meta vieja).
    // Nunca mezclar monto de una fuente con moneda de otra.
    val specificVisibleSelectors = listOf(
      "#our_price_display",
      ".product_layout_top_prices .current-price",
      ".product_layout_top_prices .current-price-value",
      ".product-prices .current-price",
      ".product-prices .current-price-value",
      ".our_price_display",
      ".current-price-value"
    )
    val scopedVisibleSelectors = listOf(
      ".current-price [itemprop=price]",
      ".current-price",
      "[itemprop=price]"
    )
    val selectedCurrencyLabel = doc.selectFirst("#setCurrency li.selected, #setCurrency_mobile li.selected")
      ?.text()?.let { selTxt ->
        when {
          selTxt.contains("JPY", ignoreCase = true) || selTxt.contains("¥") || selTxt.contains("yen", ignoreCase = true) -> "JPY"
          selTxt.contains("USD", ignoreCase = true) || selTxt.contains("US$", ignoreCase = true) -> "USD"
          selTxt.contains("MXN", ignoreCase = true) || selTxt.contains("MX$", ignoreCase = true) -> "MXN"
          selTxt.contains("EUR", ignoreCase = true) || selTxt.contains("€") -> "EUR"
          else -> null
        }
      }

    var sawAnyVisibleSelector = false
    var domVisiblePair: Pair<Double, String?>? = null

    fun inspectVisibleElement(el: Element): Pair<Double, String?>? {
      sawAnyVisibleSelector = true
      val siblingCurr = readImmediateSiblingCurrency(el)
      val localExpectedCurr = siblingCurr ?: selectedCurrencyLabel
      val visText = el.text().trim()
      if (visText.isNotBlank()) {
        val parsedVis = extractPriceFromVisibleText(visText, expectedCurrency = localExpectedCurr)
        if (parsedVis != null && parsedVis.first > 0.0) {
          return parsedVis.first to (parsedVis.second ?: localExpectedCurr)
        }
        val numericOnly = parseLocalizedPrice(visText, expectedCurrency = localExpectedCurr)?.takeIf { it > 0.0 }
        if (numericOnly != null) {
          return numericOnly to localExpectedCurr
        }
      }
      val contentAttr = el.attr("content").trim()
      if (contentAttr.isNotBlank()) {
        val parsedAttr = extractPriceFromVisibleText(contentAttr, expectedCurrency = localExpectedCurr)
        if (parsedAttr != null && parsedAttr.first > 0.0) {
          return parsedAttr.first to (parsedAttr.second ?: localExpectedCurr)
        }
        val numericAttr = parseLocalizedPrice(contentAttr, expectedCurrency = localExpectedCurr)?.takeIf { it > 0.0 }
        if (numericAttr != null) {
          return numericAttr to localExpectedCurr
        }
      }
      return null
    }

    for (sel in specificVisibleSelectors) {
      val matchesInBlock = block.container.select(sel)
      for (el in matchesInBlock) {
        val found = inspectVisibleElement(el)
        if (found != null) {
          domVisiblePair = found
          break
        }
      }
      if (domVisiblePair != null && !domVisiblePair.second.isNullOrBlank()) break
      if (matchesInBlock.isEmpty()) {
        for (el in doc.select(sel)) {
          val found = inspectVisibleElement(el)
          if (found != null) {
            domVisiblePair = found
            break
          }
        }
        if (domVisiblePair != null && !domVisiblePair.second.isNullOrBlank()) break
      }
    }
    if (domVisiblePair == null || domVisiblePair.second.isNullOrBlank()) {
      for (sel in scopedVisibleSelectors) {
        for (el in block.container.select(sel)) {
          val found = inspectVisibleElement(el)
          if (found != null) {
            if (domVisiblePair == null || (!found.second.isNullOrBlank() && domVisiblePair.second.isNullOrBlank())) {
              domVisiblePair = found
            }
            if (!found.second.isNullOrBlank()) break
          }
        }
        if (domVisiblePair != null && !domVisiblePair.second.isNullOrBlank()) break
      }
    }

    // 2. Meta y JSON-LD siempre como pares completos de la misma fuente (jamás mezclar)
    val productMetaCurr = normalizeCurrencyCode(
      metaContentAnyAttr(doc, "product:price:currency")
    )
    val productMetaPrice = metaContentAnyAttr(doc, "product:price:amount")
      ?.let { parseLocalizedPrice(it, productMetaCurr) }
      ?.takeIf { it > 0.0 }

    val ogMetaCurr = normalizeCurrencyCode(
      metaContentAnyAttr(doc, "og:price:currency")
    )
    val ogMetaPrice = metaContentAnyAttr(doc, "og:price:amount")
      ?.let { parseLocalizedPrice(it, ogMetaCurr) }
      ?.takeIf { it > 0.0 }

    val metaPair: Pair<Double, String>? = when {
      productMetaPrice != null && metaCurrValid(productMetaCurr) -> productMetaPrice to productMetaCurr.orEmpty()
      ogMetaPrice != null && metaCurrValid(ogMetaCurr) -> ogMetaPrice to ogMetaCurr.orEmpty()
      else -> null
    }
    val hasPartialMetaWithoutCurrency =
      (productMetaPrice != null && productMetaCurr.isNullOrBlank()) ||
        (ogMetaPrice != null && ogMetaCurr.isNullOrBlank())

    val jsonLd = extractFromJsonLd(doc, pageUrl)

    var currency = ""
    var price: Double? = null
    var priceSource = "ninguna"
    var missingPriceReason: String? = null
    var reviewPrice = false
    var reviewCurrency = false

    // Regla ante conflicto: visible DOM (con moneda) > meta (par) > JSON-LD (par)
    when {
      domVisiblePair != null && !domVisiblePair.second.isNullOrBlank() -> {
        price = domVisiblePair.first
        currency = domVisiblePair.second.orEmpty()
        priceSource = "visible"
      }
      metaPair != null -> {
        price = metaPair.first
        currency = metaPair.second
        priceSource = "meta"
      }
      jsonLd.price != null && jsonLd.price > 0.0 && jsonLd.currency.isNotBlank() -> {
        price = jsonLd.price
        currency = jsonLd.currency
        priceSource = "jsonld"
      }
      domVisiblePair != null -> {
        price = domVisiblePair.first
        priceSource = "visible"
        missingPriceReason = "visible_ambiguous_currency"
      }
    }

    val ogImage = resolveImageUrl(
      metaContent(doc, "property", "og:image")
        ?: metaContent(doc, "property", "og:image:secure_url")
        ?: block.container.selectFirst("#bigpic")?.attr("src")
        ?: block.container.selectFirst("img[itemprop=image]")?.attr("src"),
      pageUrl
    )

    val parsedDate = extractNinNinReleaseDate(doc, block.cleanedText)
    val releaseDate = parsedDate?.isoDate.orEmpty()
    val releaseEstimated = parsedDate?.isEstimated ?: false
    val releaseLabel = parsedDate?.originalLabel
    val reviewDate = parsedDate?.requiresReview ?: false

    if ((price == null || currency.isBlank()) && block.cleanedText.isNotBlank()) {
      val fallbackPrice = extractPriceFromVisibleText(block.cleanedText, expectedCurrency = "JPY")
      if (fallbackPrice != null && !fallbackPrice.second.isNullOrBlank()) {
        if (price == null) {
          price = fallbackPrice.first
          currency = fallbackPrice.second.orEmpty()
          priceSource = "texto"
          missingPriceReason = null
        } else if (currency.isBlank()) {
          // No mezclar monto de un selector visible ambiguo con moneda del texto libre
          missingPriceReason = "visible_ambiguous_currency"
        }
        reviewPrice = false
      }
    }
    if (price != null && currency.isBlank()) {
      reviewCurrency = true
      if (missingPriceReason == null) {
        missingPriceReason = "missing_currency"
      }
    }
    if (price == null && missingPriceReason == null) {
      missingPriceReason = when {
        hasPartialMetaWithoutCurrency -> "meta_missing_currency"
        jsonLd.price != null && jsonLd.currency.isBlank() -> "jsonld_missing_currency"
        sawAnyVisibleSelector -> "visible_selector_empty_or_unparseable"
        else -> "no_price_found"
      }
    }

    var notes = buildEstimateNote(releaseEstimated, releaseLabel)
    block.struckPriceNote?.let { notes = appendNote(notes, it) }
    if (block.hasDepositWarning) {
      reviewPrice = true
      notes = appendNote(notes, "Contiene depósito/anticipo: verifica que el precio sea el total.")
    }
    if (block.hasVariantMultiPrice) {
      reviewPrice = true
      notes = appendNote(notes, "Múltiples precios/variantes detectados: verifica el precio elegido.")
    }

    return ParsedHtmlProduct(
      title = title,
      price = price,
      currency = currency,
      store = resolvedStore,
      releaseDate = releaseDate,
      releaseDateEstimated = releaseEstimated,
      releaseOriginalLabel = releaseLabel,
      storeStatus = block.storeStatus,
      isJpyLockedStore = true,
      imageUrl = ogImage,
      notes = notes,
      reviewTitle = title.isBlank(),
      reviewPrice = reviewPrice || price == null,
      reviewCurrency = reviewCurrency || currency.isBlank(),
      reviewDate = reviewDate,
      priceSource = priceSource,
      missingPriceReason = missingPriceReason
    )
  }

  private fun readImmediateSiblingCurrency(el: Element): String? {
    val parent = el.parent() ?: return null
    val currEl = parent.selectFirst("[itemprop=priceCurrency]") ?: return null
    val rawCurr = currEl.attr("content").takeIf { it.isNotBlank() } ?: currEl.text()
    return normalizeCurrencyCode(rawCurr)
  }

  private fun metaContentAnyAttr(doc: Document, key: String): String? {
    return metaContent(doc, "property", key) ?: metaContent(doc, "name", key)
  }

  private fun metaCurrValid(curr: String?): Boolean = !curr.isNullOrBlank()

  private fun extractNinNinReleaseDate(doc: Document, cleanedBlockText: String): ParsedReleaseDate? {
    val priorityContainers = listOf(
      ".preorder_date_box .status-box-date",
      ".preorder_date_box",
      ".product_layout_top_prices",
      "#availability",
      ".availability",
      "#availability_value",
      ".preorder-date",
      ".pb-center-column h1 + div",
      "#short_description_content",
      ".product-information",
      "#product_reference",
      ".pb-center-column",
      "#center_column",
      "main"
    )
    val candidateTexts = mutableListOf<String>()
    priorityContainers.forEach { selector ->
      doc.select(selector).forEach { el ->
        val txt = stripTrapDatePhrases(el.text().trim())
        if (txt.isNotBlank()) candidateTexts.add(txt)
      }
    }
    val cleanedNoTrap = stripTrapDatePhrases(cleanedBlockText)
    if (cleanedNoTrap.isNotBlank()) candidateTexts.add(cleanedNoTrap)

    // Prioridad 1 en Nin-Nin: fecha directa en .preorder_date_box .status-box-date o etiqueta PRE-ORDER (DD/MM/AAAA o AAAA/MM/DD)
    doc.selectFirst(".preorder_date_box .status-box-date")?.text()?.trim()?.let { statusDate ->
      parseReleaseDate(statusDate, preferMonthDayOrder = false)?.let { return it }
    }
    val preOrderRegex = Regex(
      """PRE[\s-]*ORDER\s*[:\-]?\s*([0-9]{1,4}\s*[/\-]\s*[0-9]{1,2}(?:\s*[/\-]\s*[0-9]{2,4})?)""",
      RegexOption.IGNORE_CASE
    )
    for (text in candidateTexts) {
      val match = preOrderRegex.find(text)
      if (match != null) {
        val snippet = match.groupValues.getOrNull(1).orEmpty().trim()
        parseReleaseDate(snippet, preferMonthDayOrder = false)?.let { return it }
      }
    }

    // Prioridad 2: Release Date en detalles
    val releaseDateRegex = Regex(
      """Release\s*Date\s*[:\-]?\s*([^\n\r|•;]{4,40})""",
      RegexOption.IGNORE_CASE
    )
    for (text in candidateTexts) {
      val match = releaseDateRegex.find(text)
      if (match != null) {
        val snippet = match.groupValues.getOrNull(1).orEmpty().trim()
        parseReleaseDate(snippet, preferMonthDayOrder = false)?.let { return it }
      }
    }

    return extractReleaseDateFromVisibleText(cleanedNoTrap, preferMonthDayOrder = false)
  }

  private fun cleanStoreDocumentTitle(rawTitle: String, rule: StoreRule?): String {
    var result = rawTitle.trim()
    if (rule?.domain == "hlj.com") {
      result = result
        .replace(Regex("""\s*\|\s*HLJ\.com.*$""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s*[-–|]\s*HobbyLink Japan.*$""", RegexOption.IGNORE_CASE), "")
        .trim()
    }
    return result
  }

  private fun extractStoreSpecificTitle(doc: Document, container: Element, rule: StoreRule): String? {
    val selectors = when (rule.domain) {
      "1999.co.jp" -> listOf("h1.c-product-detail__info-title")
      "amiami.com" -> listOf("h2.item-detail__section-title")
      "hlj.com" -> listOf("h1.page-title")
      "hobby-genki.com" -> listOf("h1.h1")
      "yoyakunow.com" -> listOf("h1.h1")
      else -> emptyList()
    }
    return selectors.firstNotNullOfOrNull { sel ->
      container.selectFirst(sel)?.text()?.trim()?.takeIf { it.isNotBlank() }
    }
  }

  private fun extractStoreSpecificActivePrice(
    doc: Document,
    container: Element,
    rule: StoreRule
  ): Pair<Double, String?>? {
    val defaultExpected = if (rule.forceJpy) "JPY" else rule.defaultCurrencyIfAmbiguous
    return when (rule.domain) {
      "1999.co.jp" -> {
        val el = container.selectFirst(".c-product-detail__info-price-element")
        val raw = el?.text()?.trim()?.ifBlank { el.attr("content") }
        raw?.let {
          extractPriceFromVisibleText(it, expectedCurrency = "JPY")
            ?: parseLocalizedPrice(it, expectedCurrency = "JPY")?.let { p -> p to "JPY" }
        }
      }
      "amiami.com" -> {
        val el = container.selectFirst(".item-detail__price_selling-price")
        val raw = el?.let { stripNonProductPriceNoise(it.text().trim().ifBlank { it.attr("content") }) }
        raw?.let {
          extractPriceFromVisibleText(it, expectedCurrency = "JPY")
            ?: parseLocalizedPrice(it, expectedCurrency = "JPY")?.let { p -> p to "JPY" }
        }
      }
      "hlj.com" -> {
        val el = container.selectFirst("#buynow_item_price, .product-info p.price, p.price, .price-box [itemprop=price], [itemprop=price]")
        val raw = el?.let { stripNonProductPriceNoise(it.text().trim().ifBlank { it.attr("content") }) }
        val currencyMeta = metaContent(doc, "property", "product:price:currency")
          ?: container.selectFirst("[itemprop=priceCurrency]")?.let { c ->
            c.text().trim().ifBlank { c.attr("content") }
          }
        val currCode = normalizeCurrencyCode(currencyMeta)
        if (!raw.isNullOrBlank()) {
          val fromText = extractPriceFromVisibleText(raw, expectedCurrency = null)
          if (fromText != null && fromText.second != null) {
            fromText.first to fromText.second
          } else {
            parseLocalizedPrice(raw, expectedCurrency = currCode ?: defaultExpected)?.let { p -> p to currCode }
          }
        } else null
      }
      "hobby-genki.com" -> {
        val el = container.selectFirst(".current-price [itemprop=price], .current-price, [itemprop=price]")
        val raw = el?.text()?.trim()?.ifBlank { el.attr("content") }
        val domFound = raw?.let {
          extractPriceFromVisibleText(it, expectedCurrency = null)
            ?: parseLocalizedPrice(it, expectedCurrency = defaultExpected)?.let { p ->
              val c = if (it.contains("¥") || it.contains("￥")) "JPY" else null
              p to c
            }
        }
        if (domFound != null && !domFound.second.isNullOrBlank()) return domFound
        val metaAmt = metaContent(doc, "property", "product:price:amount")
        val metaCurr = normalizeCurrencyCode(metaContent(doc, "property", "product:price:currency"))
        val pMeta = metaAmt?.let { parseLocalizedPrice(it, metaCurr) }?.takeIf { it > 0.0 }
        if (pMeta != null && metaCurr != null) pMeta to metaCurr else domFound
      }
      "yoyakunow.com" -> {
        val el = container.selectFirst(".product-price .current-price, [itemprop=price]")
        val raw = el?.text()?.trim()?.ifBlank { el.attr("content") }
        val fromEl = raw?.let {
          extractPriceFromVisibleText(it, expectedCurrency = null)
            ?: parseLocalizedPrice(it, expectedCurrency = defaultExpected)?.let { p ->
              val c = if (it.contains("¥") || it.contains("￥")) "JPY" else null
              p to c
            }
        }
        if (fromEl != null && !fromEl.second.isNullOrBlank()) return fromEl
        val metaAmt = metaContent(doc, "property", "product:price:amount")
        val metaCurr = normalizeCurrencyCode(metaContent(doc, "property", "product:price:currency"))
        val pMeta = metaAmt?.let { parseLocalizedPrice(it, metaCurr) }?.takeIf { it > 0.0 }
        if (pMeta != null && metaCurr != null) pMeta to metaCurr else fromEl
      }
      else -> null
    }
  }

  private fun extractStoreSpecificImage(
    doc: Document,
    container: Element,
    pageUrl: String,
    rule: StoreRule,
    jsonLdImageUrl: String?
  ): String? {
    if (rule.domain == "hlj.com") {
      val productImg = container.select("img[src], img[data-src]")
        .mapNotNull { img ->
          val cand = img.attr("data-src").ifBlank { img.attr("src") }
          resolveImageUrl(cand, pageUrl)
        }
        .firstOrNull { url ->
          val lower = url.lowercase(Locale.US)
          (lower.contains("/productimages/") || lower.contains("/productthumbs/") || lower.contains("/media/catalog/product/")) &&
            !lower.contains("logo")
        }
      if (productImg != null) return productImg
      val ogCandidate = resolveImageUrl(
        metaContent(doc, "property", "og:image")
          ?: metaContent(doc, "property", "og:image:secure_url"),
        pageUrl
      )?.takeUnless { it.contains("logo", ignoreCase = true) }
      return ogCandidate ?: jsonLdImageUrl?.takeUnless { it.contains("logo", ignoreCase = true) }
    }

    return jsonLdImageUrl
      ?: resolveImageUrl(
        metaContent(doc, "property", "og:image")
          ?: metaContent(doc, "property", "og:image:secure_url")
          ?: metaContent(doc, "name", "twitter:image")
          ?: container.selectFirst("#bigpic")?.attr("src")
          ?: container.selectFirst("img[itemprop=image]")?.attr("src")
          ?: doc.selectFirst("link[rel=image_src]")?.attr("href"),
        pageUrl
      )
  }

  private fun parseJapaneseStoreProduct(
    doc: Document,
    pageUrl: String,
    resolvedStore: String,
    rule: StoreRule
  ): ParsedHtmlProduct {
    val jsonLd = extractFromJsonLd(doc, pageUrl)
    val block = inspectAndCleanProductBlock(doc, rule)

    val containerTitle = extractStoreSpecificTitle(doc, block.container, rule)
    val metaTitle = metaContent(doc, "property", "og:title")
      ?: metaContent(doc, "name", "twitter:title")
    val h1Title = doc.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotBlank() }
    val htmlTitle = cleanStoreDocumentTitle(doc.title(), rule).takeIf { it.isNotBlank() }

    val title = containerTitle
      ?: jsonLd.title.takeIf { it.isNotBlank() }
      ?: h1Title
      ?: metaTitle?.takeIf { it.isNotBlank() }
      ?: htmlTitle
      ?: ""

    val domActivePrice = extractStoreSpecificActivePrice(doc, block.container, rule)
    val metaPriceRaw = metaContent(doc, "property", "product:price:amount")
      ?: metaContent(doc, "property", "og:price:amount")
      ?: block.container.selectFirst("[itemprop=price]")?.let { el ->
        el.attr("content").takeIf { it.isNotBlank() } ?: el.text()
      }
    val metaCurrencyRaw = metaContent(doc, "property", "product:price:currency")
      ?: metaContent(doc, "property", "og:price:currency")
      ?: block.container.selectFirst("[itemprop=priceCurrency]")?.let { el ->
        el.attr("content").takeIf { it.isNotBlank() } ?: el.text()
      }

    var currency = domActivePrice?.second?.takeIf { it.isNotBlank() }
      ?: jsonLd.currency.takeIf { it.isNotBlank() }
      ?: normalizeCurrencyCode(metaCurrencyRaw).orEmpty()

    var price = domActivePrice?.first?.takeIf { it > 0.0 }
      ?: jsonLd.price
      ?: metaPriceRaw?.let {
        parseLocalizedPrice(it, expectedCurrency = currency.ifBlank { if (rule.forceJpy) "JPY" else null })
      }?.takeIf { it > 0.0 }

    var reviewPrice = false
    var reviewCurrency = false

    val hasConversionTable = block.rawTextBeforeNoiseRemoval.contains("Tasa de conversión estimada", ignoreCase = true)
    if ((price == null || currency.isBlank() || (hasConversionTable && currency.isBlank())) &&
      block.cleanedText.isNotBlank()
    ) {
      val fallbackPrice = extractPriceFromVisibleText(
        block.cleanedText,
        expectedCurrency = currency.ifBlank { if (rule.forceJpy) "JPY" else null }
      )
      if (fallbackPrice != null) {
        if (price == null) price = fallbackPrice.first
        if (currency.isBlank()) currency = fallbackPrice.second.orEmpty()
        if (rule.isVerifiedFixturePending) {
          reviewPrice = true
        }
        if (currency.isBlank()) reviewCurrency = true
      }
    }

    val image = extractStoreSpecificImage(doc, block.container, pageUrl, rule, jsonLd.imageUrl)

    val storeDate = extractStoreSpecificReleaseDate(block.container, block.cleanedText, rule)
    var releaseDate = ""
    var releaseEstimated = false
    var releaseLabel: String? = null
    var reviewDate = false

    if (storeDate != null) {
      releaseDate = storeDate.isoDate
      releaseEstimated = storeDate.isEstimated
      releaseLabel = storeDate.originalLabel
      reviewDate = storeDate.requiresReview
    } else if (jsonLd.releaseDate.isNotBlank()) {
      releaseDate = jsonLd.releaseDate
      releaseEstimated = jsonLd.releaseDateEstimated
      releaseLabel = jsonLd.releaseOriginalLabel
    } else {
      val cleanedNoTrap = stripTrapDatePhrases(block.cleanedText)
      val fallbackDate = extractReleaseDateFromVisibleText(
        cleanedNoTrap,
        preferMonthDayOrder = rule.preferMonthDayOrder
      )
      if (fallbackDate != null) {
        releaseDate = fallbackDate.isoDate
        releaseEstimated = fallbackDate.isEstimated
        releaseLabel = fallbackDate.originalLabel
        reviewDate = fallbackDate.requiresReview || rule.isVerifiedFixturePending
      }
    }

    var notes = buildEstimateNote(releaseEstimated, releaseLabel)
    block.struckPriceNote?.let { notes = appendNote(notes, it) }
    if (block.hasDepositWarning) {
      reviewPrice = true
      notes = appendNote(notes, "Contiene depósito/anticipo: verifica que el precio sea el total.")
    }
    if (block.hasVariantMultiPrice) {
      reviewPrice = true
      notes = appendNote(notes, "Múltiples precios/variantes detectados: verifica el precio elegido.")
    }
    if (reviewDate && releaseLabel != null && releaseLabel.contains("after", ignoreCase = true)) {
      notes = appendNote(notes, "Fecha estimada ambigua ($releaseLabel): confirma el mes/año de lanzamiento.")
    }

    return ParsedHtmlProduct(
      title = title,
      price = price,
      currency = currency,
      store = resolvedStore,
      releaseDate = releaseDate,
      releaseDateEstimated = releaseEstimated,
      releaseOriginalLabel = releaseLabel,
      storeStatus = block.storeStatus,
      isJpyLockedStore = rule.forceJpy,
      imageUrl = image,
      notes = notes,
      reviewTitle = title.isBlank(),
      reviewPrice = reviewPrice || price == null,
      reviewCurrency = reviewCurrency || (price != null && currency.isBlank()),
      reviewDate = reviewDate
    )
  }

  private fun parseAmazonMxProduct(
    doc: Document,
    pageUrl: String,
    resolvedStore: String,
    rule: StoreRule
  ): ParsedHtmlProduct {
    val jsonLd = extractFromJsonLd(doc, pageUrl)
    val block = inspectAndCleanProductBlock(doc, rule)
    val c = block.container

    val title = c.selectFirst("#productTitle, h1#title, h1")?.text()?.trim()?.takeIf { it.isNotBlank() }
      ?: jsonLd.title.takeIf { it.isNotBlank() }
      ?: metaContent(doc, "property", "og:title")?.takeIf { it.isNotBlank() }
      ?: doc.title().replace(Regex("""\s*[:|]\s*Amazon\.com\.mx.*$""", RegexOption.IGNORE_CASE), "").trim()

    val priceSelectors = listOf(
      "#corePrice_feature_div .a-price:not([data-a-strike=true]) .a-offscreen",
      "#corePriceDisplay_desktop_feature_div .a-price:not([data-a-strike=true]) .a-offscreen",
      ".apexPriceToPay .a-offscreen",
      "#priceblock_ourprice",
      "#priceblock_dealprice",
      "#tp_price_block_total_price_ww .a-offscreen"
    )
    var rawPriceText = priceSelectors.firstNotNullOfOrNull { sel ->
      c.selectFirst(sel)?.text()?.trim()?.takeIf { it.isNotBlank() }
    }
    if (rawPriceText == null) {
      val whole = c.selectFirst("#corePrice_feature_div .a-price-whole, #corePriceDisplay_desktop_feature_div .a-price-whole")
        ?.text()?.replace(Regex("""[^\d]"""), "")
      val frac = c.selectFirst("#corePrice_feature_div .a-price-fraction, #corePriceDisplay_desktop_feature_div .a-price-fraction")
        ?.text()?.replace(Regex("""[^\d]"""), "")
      if (!whole.isNullOrBlank()) {
        rawPriceText = if (!frac.isNullOrBlank()) "$$whole.$frac" else "$$whole"
      }
    }

    var currency = jsonLd.currency.takeIf { it.isNotBlank() }.orEmpty()
    var price = rawPriceText?.let {
      val parsedVis = extractPriceFromVisibleText(it, expectedCurrency = "MXN")
      if (parsedVis != null) {
        if (currency.isBlank()) currency = parsedVis.second ?: "MXN"
        parsedVis.first
      } else {
        parseLocalizedPrice(it, expectedCurrency = "MXN")?.also {
          if (currency.isBlank()) currency = "MXN"
        }
      }
    } ?: jsonLd.price

    var reviewPrice = false
    if (price == null) {
      val fb = extractPriceFromVisibleText(block.cleanedText, expectedCurrency = "MXN")
      if (fb != null) {
        price = fb.first
        if (currency.isBlank()) currency = fb.second ?: "MXN"
        reviewPrice = true
      }
    }
    if (price != null && currency.isBlank()) {
      currency = "MXN"
    }

    val image = resolveImageUrl(
      c.selectFirst("#landingImage")?.let { img ->
        img.attr("data-old-hires").ifBlank { img.attr("src") }
      } ?: c.selectFirst("#imgBlkFront")?.attr("src")
        ?: jsonLd.imageUrl
        ?: metaContent(doc, "property", "og:image"),
      pageUrl
    )

    val preorderText = listOfNotNull(
      c.selectFirst("#preorder-availability-message")?.text(),
      c.selectFirst("#availability")?.text(),
      c.selectFirst("#detailBullets_feature_div, #productDetails_detailBullets_sections1")?.text()
    ).joinToString("\n")
    val cleanedPreorderText = stripTrapDatePhrases(preorderText)
    val explicitReleaseMatch = Regex(
      """(?i)(?:fecha\s+de\s+lanzamiento|saldr[aá]\s+a\s+la\s+venta\s+el|disponible\s+el|release\s*date)\s*[:\-]?\s*([^\n\r|•;.]{4,45})"""
    ).find(cleanedPreorderText)
    val parsedRelease = explicitReleaseMatch?.let { parseReleaseDate(it.groupValues[1].trim(), preferMonthDayOrder = false) }
      ?: jsonLd.releaseDate.takeIf { it.isNotBlank() }?.let {
        ParsedReleaseDate(it, jsonLd.releaseDateEstimated, jsonLd.releaseOriginalLabel ?: it)
      }

    var notes = buildEstimateNote(parsedRelease?.isEstimated ?: false, parsedRelease?.originalLabel)
    block.struckPriceNote?.let { notes = appendNote(notes, it) }

    return ParsedHtmlProduct(
      title = title,
      price = price,
      currency = currency,
      store = resolvedStore,
      releaseDate = parsedRelease?.isoDate.orEmpty(),
      releaseDateEstimated = parsedRelease?.isEstimated ?: false,
      releaseOriginalLabel = parsedRelease?.originalLabel,
      storeStatus = block.storeStatus,
      isJpyLockedStore = false,
      imageUrl = image,
      notes = notes,
      reviewTitle = title.isBlank(),
      reviewPrice = reviewPrice || price == null,
      reviewCurrency = price != null && currency.isBlank(),
      reviewDate = parsedRelease?.requiresReview ?: false
    )
  }

  private fun parseAliExpressProduct(
    doc: Document,
    pageUrl: String,
    resolvedStore: String,
    rule: StoreRule
  ): ParsedHtmlProduct {
    val block = inspectAndCleanProductBlock(doc, rule)
    val c = block.container
    val lowerUrl = pageUrl.lowercase(Locale.US)
    val bodyLower = doc.body()?.text().orEmpty().lowercase(Locale.US)

    val titleCandidate = c.selectFirst("h1[data-pl=product-title], h1")?.text()?.trim()?.takeIf { it.isNotBlank() }
      ?: metaContent(doc, "property", "og:title")?.takeIf { it.isNotBlank() }
      ?: ""

    val isLoginOrBlocked = lowerUrl.contains("login.aliexpress") ||
      doc.selectFirst("form[name=login], #login-form, #x5secdata") != null ||
      (titleCandidate.isBlank() && (
        bodyLower.contains("sign in to") ||
          bodyLower.contains("iniciar sesión") ||
          bodyLower.contains("slide to verify") ||
          bodyLower.contains("desliza para verificar")
        ))

    if (isLoginOrBlocked) {
      return ParsedHtmlProduct(
        title = "",
        price = null,
        currency = "MXN",
        store = resolvedStore,
        releaseDate = "",
        releaseDateEstimated = false,
        releaseOriginalLabel = null,
        storeStatus = null,
        isJpyLockedStore = false,
        imageUrl = null,
        notes = "La tienda solicitó iniciar sesión o bloqueó la lectura. Usa 'Abrir tienda' o captura los datos manualmente.",
        reviewTitle = true,
        reviewPrice = true,
        reviewCurrency = false,
        reviewDate = false
      )
    }

    val currentPriceNodes = c.select(
      "[class*=price-default--current--], [class*=price--currentPriceText--], [class*=product-price-value]"
    )
    val extractedPrices = mutableListOf<Pair<Double, String?>>()
    var hasRangeSyntax = false
    currentPriceNodes.forEach { el ->
      val txt = el.text().trim()
      if (txt.isNotBlank()) {
        if (Regex("""\d[\d.,]*\s*[\-–~]\s*(?:MX\$|US\$|HK\$|\$|€|¥)?\s*\d[\d.,]*""").containsMatchIn(txt)) {
          hasRangeSyntax = true
        }
        val parsedVis = extractPriceFromVisibleText(txt, expectedCurrency = "MXN")
        if (parsedVis != null && parsedVis.first > 0.0) {
          extractedPrices.add(parsedVis)
        } else {
          parseLocalizedPrice(txt, expectedCurrency = "MXN")?.takeIf { it > 0.0 }?.let { p ->
            val inferred = when {
              txt.contains("HK$", true) || txt.contains("HKD", true) -> "HKD"
              txt.contains("US$", true) -> "USD"
              else -> "MXN"
            }
            extractedPrices.add(p to inferred)
          }
        }
      }
    }

    var price: Double? = extractedPrices.firstOrNull()?.first
    var currency = extractedPrices.firstOrNull()?.second.orEmpty()
    val distinctActive = extractedPrices.map { it.first.toCents() }.toSet().size > 1
    var reviewPrice = hasRangeSyntax || distinctActive || block.hasVariantMultiPrice

    if (price == null) {
      val metaAmt = metaContent(doc, "property", "product:price:amount")
      val metaCurr = normalizeCurrencyCode(metaContent(doc, "property", "product:price:currency"))
      if (metaAmt != null) {
        price = parseLocalizedPrice(metaAmt, metaCurr ?: "MXN")
        if (currency.isBlank()) currency = metaCurr ?: ""
      }
    }
    if (price == null) {
      val jsonLd = extractFromJsonLd(doc, pageUrl)
      if (jsonLd.price != null) {
        price = jsonLd.price
        if (currency.isBlank()) currency = jsonLd.currency
      }
    }
    if (price != null && currency.isBlank()) {
      currency = "MXN"
    }
    if (currency.isBlank()) {
      currency = "MXN"
    }

    val image = resolveImageUrl(
      metaContent(doc, "property", "og:image")
        ?: c.selectFirst("img[class*=magnifier--image--], .pdp-info-left img, img")?.attr("src"),
      pageUrl
    )

    var notes = ""
    block.struckPriceNote?.let { notes = appendNote(notes, it) }
    if (reviewPrice) {
      notes = appendNote(notes, "Múltiples precios por variante detectados: elige la variante en 'Abrir tienda' o verifica el precio.")
    }

    return ParsedHtmlProduct(
      title = titleCandidate,
      price = price,
      currency = currency,
      store = resolvedStore,
      releaseDate = "",
      releaseDateEstimated = false,
      releaseOriginalLabel = null,
      storeStatus = block.storeStatus,
      isJpyLockedStore = false,
      imageUrl = image,
      notes = notes,
      reviewTitle = titleCandidate.isBlank(),
      reviewPrice = reviewPrice || price == null,
      reviewCurrency = false,
      reviewDate = false
    )
  }

  private fun extractStoreSpecificReleaseDate(
    container: Element,
    cleanedText: String,
    rule: StoreRule
  ): ParsedReleaseDate? {
    val noTrap = stripTrapDatePhrases(cleanedText)

    return when (rule.domain) {
      "hobby-genki.com" -> {
        container.select(".product-availability-date, [itemprop=availabilityStarts], .availability-date, #availability_date_value")
          .forEach { el ->
            parseReleaseDate(stripTrapDatePhrases(el.text()), preferMonthDayOrder = true)?.let { return it }
          }
        val availRegex = Regex(
          """(?i)Availability\s*date\s*[:\-]?\s*([^\n\r|•;]{4,40})"""
        )
        availRegex.find(noTrap)?.let { m ->
          parseReleaseDate(m.groupValues[1].trim(), preferMonthDayOrder = true)?.let { return it }
        }
        extractReleaseDateFromVisibleText(noTrap, preferMonthDayOrder = true)
      }

      "1999.co.jp" -> {
        container.selectFirst("#masterBody_salesDate")?.text()?.trim()?.let { rawSales ->
          parseReleaseDate(rawSales, preferMonthDayOrder = false)?.let { return it }
        }
        val releaseBlockRegex = Regex(
          """(?i)(?:Release|Sales)\s*Date\s*[:\-]?\s*([^\n\r|•;]{4,75})"""
        )
        releaseBlockRegex.find(cleanedText)?.let { m ->
          parseReleaseDate(m.groupValues[1].trim(), preferMonthDayOrder = false)?.let { return it }
        }
        parseReleaseDate(cleanedText, preferMonthDayOrder = false)
          ?.takeIf { it.requiresReview }
          ?.let { return it }
        extractReleaseDateFromVisibleText(noTrap, preferMonthDayOrder = false)
      }

      "amiami.com" -> {
        container.selectFirst(".item-detail__delivery")?.text()?.trim()?.let { deliveryTxt ->
          val cleanedDeliv = stripTrapDatePhrases(deliveryTxt)
          val relMatch = Regex("""(?i)Release\s*Date\s*[:\-]?\s*([^\n\r|•;)]{3,40})""").find(cleanedDeliv)
          if (relMatch != null) {
            parseReleaseDate(relMatch.groupValues[1].trim(), preferMonthDayOrder = false)?.let { return it }
          }
          parseReleaseDate(cleanedDeliv, preferMonthDayOrder = false)?.let { return it }
        }
        val releaseRegex = Regex(
          """(?i)Release\s*Date\s*[:\-]?\s*([^\n\r|•;)]{3,40})"""
        )
        releaseRegex.find(noTrap)?.let { m ->
          parseReleaseDate(m.groupValues[1].trim(), preferMonthDayOrder = false)?.let { return it }
        }
        extractReleaseDateFromVisibleText(noTrap, preferMonthDayOrder = false)
      }

      "hlj.com" -> {
        val detailsScope = container.select(".product-details, .details")
          .joinToString("\n") { it.text() }
          .ifBlank { noTrap }
          .let { stripTrapDatePhrases(it) }
        val hljSpecificRegex = Regex(
          """(?i)(?:Release\s*Date|expected\s+to\s+release\s+in)\s*[:\-]?\s*([^\n\r|•;]{4,45})"""
        )
        hljSpecificRegex.find(detailsScope)?.let { m ->
          parseReleaseDate(m.groupValues[1].trim(), preferMonthDayOrder = false)?.let { return it }
        }
        extractReleaseDateFromVisibleText(detailsScope, preferMonthDayOrder = false)
      }

      "yoyakunow.com" -> {
        container.select(".font-es-preorden").forEach { el ->
          parseReleaseDate(stripTrapDatePhrases(el.text()), preferMonthDayOrder = false)?.let { return it }
        }
        val yoyakuDateRegex = Regex(
          """(?i)Fecha\s+de\s+lanzamiento\s*[:\-]?\s*([^\n\r|•;]{4,45})"""
        )
        yoyakuDateRegex.find(noTrap)?.let { m ->
          parseReleaseDate(m.groupValues[1].trim(), preferMonthDayOrder = false)?.let { return it }
        }
        extractReleaseDateFromVisibleText(noTrap, preferMonthDayOrder = false)
      }

      else -> extractReleaseDateFromVisibleText(noTrap, preferMonthDayOrder = rule.preferMonthDayOrder)
    }
  }

  private fun parseGeneralProduct(
    doc: Document,
    pageUrl: String,
    resolvedStore: String
  ): ParsedHtmlProduct {
    val jsonLd = extractFromJsonLd(doc, pageUrl)
    val block = inspectAndCleanProductBlock(doc, null)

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

    var currency = jsonLd.currency.takeIf { it.isNotBlank() }
      ?: normalizeCurrencyCode(metaCurrencyRaw).orEmpty()
    if (currency.isBlank()) {
      currency = metaPriceRaw?.let { extractPriceFromVisibleText(it)?.second }.orEmpty()
    }
    if (currency.isBlank()) {
      currency = doc.selectFirst("[itemprop=price]")?.text()?.let { extractPriceFromVisibleText(it)?.second }.orEmpty()
    }
    var price = jsonLd.price ?: metaPriceRaw?.let { parseLocalizedPrice(it, currency.ifBlank { null }) }?.takeIf { it > 0.0 }

    val hadStructuredPrice = price != null && price > 0.0
    var priceFromFallback = false
    var currencyFromFallback = false

    if ((!hadStructuredPrice || currency.isBlank()) && block.cleanedText.isNotBlank()) {
      val fallbackPrice = extractPriceFromVisibleText(block.cleanedText)
      if (fallbackPrice != null) {
        if (!hadStructuredPrice) {
          price = fallbackPrice.first
          priceFromFallback = true
        }
        if (currency.isBlank()) {
          currency = fallbackPrice.second.orEmpty()
        }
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

    val noTrap = stripTrapDatePhrases(block.cleanedText)
    if (releaseDate.isBlank() && noTrap.isNotBlank()) {
      val fallbackDate = extractReleaseDateFromVisibleText(noTrap)
      if (fallbackDate != null) {
        releaseDate = fallbackDate.isoDate
        releaseEstimated = fallbackDate.isEstimated
        releaseLabel = fallbackDate.originalLabel
        dateFromFallback = true
      }
    }

    var notes = buildEstimateNote(releaseEstimated, releaseLabel)
    block.struckPriceNote?.let { notes = appendNote(notes, it) }

    return ParsedHtmlProduct(
      title = title,
      price = price,
      currency = currency,
      store = resolvedStore,
      releaseDate = releaseDate,
      releaseDateEstimated = releaseEstimated,
      releaseOriginalLabel = releaseLabel,
      storeStatus = block.storeStatus,
      isJpyLockedStore = false,
      imageUrl = image,
      notes = notes,
      reviewTitle = title.isBlank(),
      reviewPrice = priceFromFallback || price == null,
      reviewCurrency = currencyFromFallback || (price != null && currency.isBlank()),
      reviewDate = dateFromFallback
    )
  }

  private fun appendNote(existing: String, addition: String): String {
    val cleanAdd = addition.trim()
    if (cleanAdd.isBlank()) return existing.trim()
    val cleanExisting = existing.trim()
    if (cleanExisting.isBlank()) return cleanAdd
    if (cleanExisting.contains(cleanAdd, ignoreCase = true)) return cleanExisting
    return "$cleanExisting • $cleanAdd"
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
          raw?.let { parseLocalizedPrice(it, directCurrency) }?.takeIf { it > 0.0 }
        }
        if (directPrice != null) {
          val specCurrency = directCurrency
            ?: normalizeCurrencyCode(
              offersNode.optJSONObject("priceSpecification")?.optString("priceCurrency", "")
            )
          return directPrice to specCurrency.orEmpty()
        }
        offersNode.optJSONObject("priceSpecification")?.let { spec ->
          val specCurr = normalizeCurrencyCode(spec.optString("priceCurrency", "")) ?: directCurrency
          val specPrice = spec.opt("price")?.toString()?.let { parseLocalizedPrice(it, specCurr) }?.takeIf { it > 0.0 }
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

  @JvmOverloads
  fun extractPriceFromVisibleText(
    visibleText: String,
    expectedCurrency: String? = null
  ): Pair<Double, String?>? {
    if (visibleText.isBlank()) return null

    var ambiguousFallback: Pair<Double, String?>? = null

    // 1. Símbolo o prefijo delante del número (soporta separador de miles con espacio / NBSP ej. ¥6 188 y HK$1,299)
    val prefixRegex = Regex(
      """(?i)(HKD[ \u00A0\u202F]*\$|HK[ \u00A0\u202F]*\$|MX\$|US\$|CA\$|AU\$|JP¥|HKD|USD|MXN|JPY|EUR|GBP|[¥￥€£$])[ \u00A0\u202F]*([0-9]{1,3}(?:[ \u00A0\u202F][0-9]{3})+|[0-9][0-9.,]{0,18}[0-9]|[0-9]+)(?:[ \u00A0\u202F]*(HKD|HK\$|MXN|USD|JPY|EUR|GBP|円))?"""
    )
    prefixRegex.findAll(visibleText).forEach { prefixMatch ->
      val prefixSym = prefixMatch.groupValues[1]
      val numRaw = prefixMatch.groupValues[2]
      val suffixSym = prefixMatch.groupValues.getOrNull(3).orEmpty()
      val curr = normalizeCurrencyCode(suffixSym.ifBlank { prefixSym })
      val price = parseLocalizedPrice(numRaw, curr ?: expectedCurrency)
      if (price != null && price > 0.0) {
        if (curr != null) {
          return price to curr
        } else if (ambiguousFallback == null) {
          ambiguousFallback = price to null
        }
      }
    }

    // 2. Número seguido de moneda o símbolo (soporta separador de miles con espacio / NBSP ej. 6 188 ¥, 1,299 HKD)
    val suffixRegex = Regex(
      """(?i)([0-9]{1,3}(?:[ \u00A0\u202F][0-9]{3})+|[0-9][0-9.,]{0,18}[0-9]|[0-9]+)[ \u00A0\u202F]*(円|JPY|yen\b|HKD\b|HK\$|USD\b|MXN\b|EUR\b|GBP\b|US\$|MX\$|[¥￥])"""
    )
    suffixRegex.findAll(visibleText).forEach { suffixMatch ->
      val numRaw = suffixMatch.groupValues[1]
      val sym = suffixMatch.groupValues[2]
      val curr = normalizeCurrencyCode(sym)
      val price = parseLocalizedPrice(numRaw, curr ?: expectedCurrency)
      if (price != null && price > 0.0) {
        return price to curr
      }
    }

    return ambiguousFallback
  }

  @JvmOverloads
  fun extractReleaseDateFromVisibleText(
    visibleText: String,
    preferMonthDayOrder: Boolean = false
  ): ParsedReleaseDate? {
    if (visibleText.isBlank()) return null
    val keywordRegex = Regex(
      """(?i)(?:release\s*date|release|lanzamiento|fecha\s+de\s+(?:salida|lanzamiento)|availability\s*date|salida|発売日|発売|pre[\s-]*order|preventa|estimated|estimado|available|shipping|env[ií]o)\s*[:\-]?\s*([^\n\r|•;]{4,60})"""
    )
    keywordRegex.findAll(visibleText).forEach { match ->
      val snippet = match.groupValues[1].trim()
      parseReleaseDate(snippet, preferMonthDayOrder = preferMonthDayOrder)?.let { return it }
    }
    return null
  }

  fun normalizeCurrencyCode(raw: String?): String? {
    val clean = raw
      ?.replace('\u00A0', ' ')
      ?.replace('\u202F', ' ')
      ?.trim()
      ?.uppercase(Locale.US)
      ?: return null
    if (clean.isEmpty() || clean == "$") return null
    val compact = clean.replace(" ", "")
    return when {
      clean in setOf("JPY", "YEN", "JP¥", "¥", "￥", "円", "JPN") -> "JPY"
      compact in setOf("HKD", "HK$", "H.K.$", "HKD$", "HKDOLLAR", "HONGKONGDOLLAR", "HONGKONGDOLLARS") -> "HKD"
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
   * Analiza importes en formatos `12,800`, `12.800 ¥` (en contexto JPY), `1,234.56`,
   * `1.234,56`, `49,99` o `1299.50`.
   */
  @JvmOverloads
  fun parseLocalizedPrice(raw: String, expectedCurrency: String? = null): Double? {
    val isJpyContext = expectedCurrency.equals("JPY", ignoreCase = true) ||
      raw.contains('¥') ||
      raw.contains('￥') ||
      raw.contains('円') ||
      raw.contains("JPY", ignoreCase = true)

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
          token.replace(",", "")
        } else {
          token.replace(".", "").replace(',', '.')
        }
      }
      hasComma -> {
        val commaCount = token.count { it == ',' }
        if (commaCount > 1) {
          token.replace(",", "")
        } else {
          val afterComma = token.substringAfter(',')
          val beforeComma = token.substringBefore(',')
          if (afterComma.length == 3 && beforeComma != "0") {
            token.replace(",", "")
          } else {
            token.replace(',', '.')
          }
        }
      }
      hasDot -> {
        val dotCount = token.count { it == '.' }
        if (dotCount > 1) {
          token.replace(".", "")
        } else {
          val afterDot = token.substringAfter('.')
          val beforeDot = token.substringBefore('.')
          if (isJpyContext && afterDot.length == 3 && beforeDot != "0") {
            token.replace(".", "")
          } else {
            token
          }
        }
      }
      else -> token
    }

    return normalized.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
  }

  private val MONTH_MAP = mapOf(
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

  @JvmOverloads
  fun parseReleaseDate(
    rawText: String,
    preferMonthDayOrder: Boolean = false
  ): ParsedReleaseDate? {
    val text = rawText.trim()
    if (text.isEmpty()) return null

    // 0. Hobby Search: "After Feb(Dec. 7, 2026 Pre-order start.)" -> no tomar diciembre, proponer Feb siguiente y marcar revisión
    Regex(
      """(?i)\bAfter\s+([a-záéíóúñ]{3,10})\.?\s*\(\s*([^)]*?(?:pre[\s-]*order\s*start|start)[^)]*)\)"""
    ).find(text)?.let { m ->
      val targetMonth = MONTH_MAP[m.groupValues[1].lowercase(Locale.US)]
      if (targetMonth != null) {
        val refIso = parseReleaseDate(m.groupValues[2], preferMonthDayOrder = false)?.isoDate
        val refDate = refIso?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now()
        val candidateYear = if (targetMonth <= refDate.monthValue) refDate.year + 1 else refDate.year
        val iso = buildValidIso(candidateYear, targetMonth, 1)
        if (iso != null) {
          return ParsedReleaseDate(
            isoDate = iso,
            isEstimated = true,
            originalLabel = m.value.trim(),
            requiresReview = true
          )
        }
      }
    }

    // 1. YYYY/MM/DD or YYYY-MM-DD (con espacios opcionales alrededor de /)
    Regex("""\b((?:19|20)\d{2})\s*[/\-]\s*(0?[1-9]|1[0-2])\s*[/\-]\s*(0?[1-9]|[12]\d|3[01])\b""")
      .find(text)?.let { m ->
        val iso = buildValidIso(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        if (iso != null) return ParsedReleaseDate(iso, isEstimated = false, originalLabel = m.value.trim())
      }

    // 2. MM/DD/YYYY o DD/MM/YYYY (ej. Hobby Genki 08/31/2027)
    Regex("""\b(0?[1-9]|[12]\d|3[01])[/\-](0?[1-9]|[12]\d|3[01])[/\-]((?:19|20)\d{2})\b""")
      .find(text)?.let { m ->
        val p1 = m.groupValues[1].toInt()
        val p2 = m.groupValues[2].toInt()
        val year = m.groupValues[3].toInt()
        val (month, day) = when {
          p2 > 12 -> p1 to p2
          p1 > 12 -> p2 to p1
          preferMonthDayOrder -> p1 to p2
          else -> p2 to p1
        }
        val iso = buildValidIso(year, month, day)
        if (iso != null) return ParsedReleaseDate(iso, isEstimated = false, originalLabel = m.value.trim())
      }

    // 3. Japanese YYYY年M月D日
    Regex("""((?:19|20)\d{2})\s*年\s*(0?[1-9]|1[0-2])\s*月\s*(0?[1-9]|[12]\d|3[01])\s*日""")
      .find(text)?.let { m ->
        val iso = buildValidIso(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
        if (iso != null) return ParsedReleaseDate(iso, isEstimated = false, originalLabel = m.value.trim())
      }

    // 4. Month DD, YYYY (EN) or DD de Mes de YYYY / DD Mes YYYY
    Regex("""(?i)\b([a-záéíóúñ]{3,10})\.?\s+(0?[1-9]|[12]\d|3[01])(?:st|nd|rd|th)?[,]?\s+((?:19|20)\d{2})\b""")
      .find(text)?.let { m ->
        val month = MONTH_MAP[m.groupValues[1].lowercase(Locale.US)]
        if (month != null) {
          val iso = buildValidIso(m.groupValues[3].toInt(), month, m.groupValues[2].toInt())
          if (iso != null) return ParsedReleaseDate(iso, isEstimated = false, originalLabel = m.value.trim())
        }
      }

    Regex("""(?i)\b(0?[1-9]|[12]\d|3[01])(?:\s+de)?\s+([a-záéíóúñ]{3,10})\.?(?:\s+de)?[,]?\s+((?:19|20)\d{2})\b""")
      .find(text)?.let { m ->
        val month = MONTH_MAP[m.groupValues[2].lowercase(Locale.US)]
        if (month != null) {
          val iso = buildValidIso(m.groupValues[3].toInt(), month, m.groupValues[1].toInt())
          if (iso != null) return ParsedReleaseDate(iso, isEstimated = false, originalLabel = m.value.trim())
        }
      }

    // 5. Early / Mid / Late Month Year (ej. Late May 2027, Late Jul, 2027)
    Regex("""(?i)\b(early|mid|late)\s+([a-záéíóúñ]{3,10})\.?,?[\s\-]+((?:19|20)\d{2})\b""")
      .find(text)?.let { m ->
        val modifier = m.groupValues[1].lowercase(Locale.US)
        val month = MONTH_MAP[m.groupValues[2].lowercase(Locale.US)]
        val year = m.groupValues[3].toInt()
        if (month != null) {
          val day = when (modifier) {
            "mid" -> 15
            "late" -> runCatching { LocalDate.of(year, month, 1).lengthOfMonth() }.getOrDefault(28)
            else -> 1
          }
          val iso = buildValidIso(year, month, day)
          if (iso != null) return ParsedReleaseDate(iso, isEstimated = true, originalLabel = m.value.trim())
        }
      }

    // 6. Japanese YYYY年M月
    Regex("""((?:19|20)\d{2})\s*年\s*(0?[1-9]|1[0-2])\s*月""")
      .find(text)?.let { m ->
        val iso = buildValidIso(m.groupValues[1].toInt(), m.groupValues[2].toInt(), 1)
        if (iso != null) return ParsedReleaseDate(iso, isEstimated = true, originalLabel = m.value.trim())
      }

    // 7. YYYY / MM or YYYY-MM (incluye espacios como "2026 / 11")
    Regex("""\b((?:19|20)\d{2})\s*[/\-]\s*(0?[1-9]|1[0-2])\b""")
      .find(text)?.let { m ->
        val iso = buildValidIso(m.groupValues[1].toInt(), m.groupValues[2].toInt(), 1)
        if (iso != null) return ParsedReleaseDate(iso, isEstimated = true, originalLabel = m.value.trim())
      }

    // 8. MM/YYYY or MM-YYYY
    Regex("""\b(0?[1-9]|1[0-2])\s*[/\-]\s*((?:19|20)\d{2})\b""")
      .find(text)?.let { m ->
        val iso = buildValidIso(m.groupValues[2].toInt(), m.groupValues[1].toInt(), 1)
        if (iso != null) return ParsedReleaseDate(iso, isEstimated = true, originalLabel = m.value.trim())
      }

    // 9. Quarters Q1..Q4 YYYY or YYYY Q1..Q4
    Regex("""(?i)\bQ([1-4])\s*[/\-]?\s*((?:19|20)\d{2})\b""")
      .find(text)?.let { m ->
        val quarter = m.groupValues[1].toInt()
        val year = m.groupValues[2].toInt()
        val startMonth = (quarter - 1) * 3 + 1
        val iso = buildValidIso(year, startMonth, 1)
        if (iso != null) return ParsedReleaseDate(iso, isEstimated = true, originalLabel = m.value.trim())
      }

    Regex("""(?i)\b((?:19|20)\d{2})\s*[/\-]?\s*Q([1-4])\b""")
      .find(text)?.let { m ->
        val year = m.groupValues[1].toInt()
        val quarter = m.groupValues[2].toInt()
        val startMonth = (quarter - 1) * 3 + 1
        val iso = buildValidIso(year, startMonth, 1)
        if (iso != null) return ParsedReleaseDate(iso, isEstimated = true, originalLabel = m.value.trim())
      }

    // 10. Month name + Year (EN/ES): May-2027, Sept. 2027, dic 2027, agosto de 2027, Jul, 2027
    Regex("""(?i)\b([a-záéíóúñ]{3,10})\.?,?(?:\s+de)?[\s\-]+((?:19|20)\d{2})\b""")
      .find(text)?.let { m ->
        val month = MONTH_MAP[m.groupValues[1].lowercase(Locale.US)]
        if (month != null) {
          val iso = buildValidIso(m.groupValues[2].toInt(), month, 1)
          if (iso != null) return ParsedReleaseDate(iso, isEstimated = true, originalLabel = m.value.trim())
        }
      }

    // 11. Month + "Release" sin año (ej. HLJ "June Release"): proponer próxima ocurrencia del mes con revisión
    Regex("""(?i)\b([a-záéíóúñ]{3,10})\.?\s+Release\b""")
      .find(text)?.let { m ->
        val month = MONTH_MAP[m.groupValues[1].lowercase(Locale.US)]
        if (month != null) {
          val today = LocalDate.now()
          val year = if (month < today.monthValue) today.year + 1 else today.year
          val iso = buildValidIso(year, month, 1)
          if (iso != null) {
            return ParsedReleaseDate(
              isoDate = iso,
              isEstimated = true,
              originalLabel = m.value.trim(),
              requiresReview = true
            )
          }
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
    val storeRule = StoreParserRules.findRuleForHost(hostNoWww)
    val mapped = when {
      storeRule != null -> storeRule.displayName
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
      val cleanStoreStatus = draft.storeStatus?.trim()?.takeIf { it.isNotBlank() }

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
          imageUrl = cleanImageUrl ?: existing.imageUrl,
          releaseDateEstimated = if (cleanRelease.isNotBlank()) draft.releaseDateEstimated else existing.releaseDateEstimated,
          releaseOriginalLabel = if (cleanRelease.isNotBlank()) draft.releaseOriginalLabel else existing.releaseOriginalLabel,
          storeStatus = cleanStoreStatus ?: existing.storeStatus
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
          imageUrl = cleanImageUrl,
          releaseDateEstimated = draft.releaseDateEstimated,
          releaseOriginalLabel = draft.releaseOriginalLabel,
          storeStatus = cleanStoreStatus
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
