package com.example.domain

import android.content.Context
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.nodes.Document

/**
 * Preferencias por dominio únicamente para el parámetro/regla segura de moneda JPY.
 * No guarda cookies de sesión, tokens, credenciales ni URLs completas con parámetros privados.
 */
interface StoreCurrencyPrefs {
  fun getPreferredJpyRule(domainKey: String): String?
  fun savePreferredJpyRule(domainKey: String, sanitizedRule: String)
  fun clearPreferredJpyRule(domainKey: String)
}

class InMemoryStoreCurrencyPrefs : StoreCurrencyPrefs {
  private val rules = ConcurrentHashMap<String, String>()

  override fun getPreferredJpyRule(domainKey: String): String? {
    val key = StoreParserRules.normalizeDomainKey(domainKey)
    val stored = rules[key] ?: return null
    return StoreParserRules.sanitizeJpySwitchQuery(stored)
  }

  override fun savePreferredJpyRule(domainKey: String, sanitizedRule: String) {
    val key = StoreParserRules.normalizeDomainKey(domainKey)
    val clean = StoreParserRules.sanitizeJpySwitchQuery(sanitizedRule) ?: return
    if (key.isNotBlank()) {
      rules[key] = clean
    }
  }

  override fun clearPreferredJpyRule(domainKey: String) {
    val key = StoreParserRules.normalizeDomainKey(domainKey)
    if (key.isNotBlank()) {
      rules.remove(key)
    }
  }
}

class SharedPrefsStoreCurrencyPrefs(context: Context) : StoreCurrencyPrefs {
  private val prefs = context.applicationContext
    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  override fun getPreferredJpyRule(domainKey: String): String? {
    val key = StoreParserRules.normalizeDomainKey(domainKey)
    if (key.isBlank()) return null
    val stored = prefs.getString(key, null) ?: return null
    val sanitized = StoreParserRules.sanitizeJpySwitchQuery(stored)
    if (sanitized == null) {
      prefs.edit().remove(key).apply()
    }
    return sanitized
  }

  override fun savePreferredJpyRule(domainKey: String, sanitizedRule: String) {
    val key = StoreParserRules.normalizeDomainKey(domainKey)
    val clean = StoreParserRules.sanitizeJpySwitchQuery(sanitizedRule) ?: return
    if (key.isNotBlank()) {
      prefs.edit().putString(key, clean).apply()
    }
  }

  override fun clearPreferredJpyRule(domainKey: String) {
    val key = StoreParserRules.normalizeDomainKey(domainKey)
    if (key.isNotBlank()) {
      prefs.edit().remove(key).apply()
    }
  }

  companion object {
    const val PREFS_NAME = "flujocontrol_store_currency_prefs"
  }
}

/**
 * CookieJar en memoria limitado a un único lote de importación.
 * Permite que un reintento dentro del mismo lote conserve la cookie de moneda (ej. PrestaShop)
 * sin persistir jamás cookies en disco ni compartirlas fuera del lote.
 */
class InMemoryBatchCookieJar : CookieJar {
  private val store = ConcurrentHashMap<String, List<Cookie>>()

  override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
    if (cookies.isEmpty()) return
    val hostKey = url.host.lowercase(Locale.US)
    val now = System.currentTimeMillis()
    store.compute(hostKey) { _, existing ->
      val activeExisting = existing.orEmpty().filter { it.expiresAt > now }.toMutableList()
      cookies.forEach { incoming ->
        activeExisting.removeAll {
          it.name == incoming.name && it.domain == incoming.domain && it.path == incoming.path
        }
        if (incoming.expiresAt > now) {
          activeExisting.add(incoming)
        }
      }
      activeExisting.toList()
    }
  }

  override fun loadForRequest(url: HttpUrl): List<Cookie> {
    val now = System.currentTimeMillis()
    val collected = mutableListOf<Cookie>()
    store.entries.forEach { (_, list) ->
      list.forEach { cookie ->
        if (cookie.expiresAt > now && cookie.matches(url)) {
          collected.add(cookie)
        }
      }
    }
    return collected
  }

  fun snapshotCountForHost(host: String): Int {
    val now = System.currentTimeMillis()
    return store[host.lowercase(Locale.US)].orEmpty().count { it.expiresAt > now }
  }
}

interface DomainCurrencyCookieStorage {
  fun readRawDomainJson(domainKey: String): String?
  fun writeRawDomainJson(domainKey: String, json: String)
  fun clearDomain(domainKey: String)
}

class InMemoryDomainCurrencyCookieStorage : DomainCurrencyCookieStorage {
  private val map = ConcurrentHashMap<String, String>()
  override fun readRawDomainJson(domainKey: String): String? = map[domainKey]
  override fun writeRawDomainJson(domainKey: String, json: String) {
    map[domainKey] = json
  }
  override fun clearDomain(domainKey: String) {
    map.remove(domainKey)
  }
}

class SharedPrefsDomainCurrencyCookieStorage(context: Context) : DomainCurrencyCookieStorage {
  private val prefs = context.applicationContext
    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  override fun readRawDomainJson(domainKey: String): String? = prefs.getString(domainKey, null)

  override fun writeRawDomainJson(domainKey: String, json: String) {
    prefs.edit().putString(domainKey, json).apply()
  }

  override fun clearDomain(domainKey: String) {
    prefs.edit().remove(domainKey).apply()
  }

  companion object {
    const val PREFS_NAME = "flujocontrol_store_currency_cookies"
  }
}

/**
 * Jarra persistente por dominio ÚNICAMENTE para cookies estrictamente de moneda/preferencia de tienda.
 * Rechaza tokens de sesión, credenciales, auth, tracking y jamás se exporta en respaldos ni se muestra en UI.
 */
class PersistentDomainCurrencyCookieJar(
  private val storage: DomainCurrencyCookieStorage
) : CookieJar {

  override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
    if (cookies.isEmpty()) return
    val domainKey = StoreWebViewPolicy.extractRegistrableDomain(url.host)
    if (domainKey.isBlank()) return

    val safeIncoming = cookies.filter { StoreParserRules.isAllowedCurrencyCookie(it.name, it.value) }
    if (safeIncoming.isEmpty()) return

    val now = System.currentTimeMillis()
    val defaultTtl = now + DEFAULT_PERSIST_TTL_MS
    synchronized(this) {
      val currentList = readCookiesForDomain(domainKey, now).toMutableList()
      safeIncoming.forEach { incoming ->
        currentList.removeAll {
          it.name.equals(incoming.name, ignoreCase = true) &&
            it.domain.equals(incoming.domain, ignoreCase = true) &&
            it.path == incoming.path
        }
        val effectiveExpiry = if (incoming.persistent) incoming.expiresAt else defaultTtl
        if (effectiveExpiry > now) {
          val normalizedCookie = Cookie.Builder()
            .name(incoming.name)
            .value(incoming.value)
            .domain(incoming.domain)
            .path(incoming.path)
            .expiresAt(effectiveExpiry)
            .apply {
              if (incoming.secure) secure()
              if (incoming.hostOnly) hostOnlyDomain(incoming.domain)
            }
            .build()
          currentList.add(normalizedCookie)
        }
      }
      writeCookiesForDomain(domainKey, currentList)
    }
  }

  override fun loadForRequest(url: HttpUrl): List<Cookie> {
    val domainKey = StoreWebViewPolicy.extractRegistrableDomain(url.host)
    if (domainKey.isBlank()) return emptyList()
    val now = System.currentTimeMillis()
    synchronized(this) {
      val active = readCookiesForDomain(domainKey, now)
      return active.filter { cookie ->
        StoreParserRules.isAllowedCurrencyCookie(cookie.name, cookie.value) && cookie.matches(url)
      }
    }
  }

  fun saveCurrencyCookiesFromWebViewHeader(pageUrl: String, cookieHeader: String?): Int {
    if (cookieHeader.isNullOrBlank()) return 0
    val httpUrl = pageUrl.trim().toHttpUrlOrNull() ?: return 0
    if (httpUrl.scheme != "https") return 0
    val hostDomain = StoreWebViewPolicy.extractRegistrableDomain(httpUrl.host)
    if (hostDomain.isBlank()) return 0

    val parsedSafeCookies = cookieHeader.split(';')
      .mapNotNull { rawPair ->
        val trimmed = rawPair.trim()
        val eqIdx = trimmed.indexOf('=')
        if (eqIdx <= 0) return@mapNotNull null
        val name = trimmed.substring(0, eqIdx).trim()
        val value = trimmed.substring(eqIdx + 1).trim()
        if (!StoreParserRules.isAllowedCurrencyCookie(name, value)) return@mapNotNull null
        Cookie.Builder()
          .name(name)
          .value(value)
          .domain(httpUrl.host)
          .path("/")
          .expiresAt(System.currentTimeMillis() + DEFAULT_PERSIST_TTL_MS)
          .secure()
          .build()
      }

    if (parsedSafeCookies.isNotEmpty()) {
      saveFromResponse(httpUrl, parsedSafeCookies)
    }
    return parsedSafeCookies.size
  }

  fun snapshotCurrencyCookiesForUrl(rawUrl: String): List<Cookie> {
    val httpUrl = rawUrl.trim().toHttpUrlOrNull() ?: return emptyList()
    return loadForRequest(httpUrl)
  }

  private fun readCookiesForDomain(domainKey: String, now: Long): List<Cookie> {
    val raw = storage.readRawDomainJson(domainKey) ?: return emptyList()
    val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
    val list = mutableListOf<Cookie>()
    var needsPrune = false
    for (i in 0 until arr.length()) {
      val obj = arr.optJSONObject(i) ?: continue
      val name = obj.optString("name", "")
      val value = obj.optString("value", "")
      val domain = obj.optString("domain", "")
      val path = obj.optString("path", "/").ifBlank { "/" }
      val expiresAt = obj.optLong("expiresAt", 0L)
      val hostOnly = obj.optBoolean("hostOnly", false)
      val secure = obj.optBoolean("secure", true)
      if (!StoreParserRules.isAllowedCurrencyCookie(name, value) ||
        domain.isBlank() ||
        expiresAt <= now
      ) {
        needsPrune = true
        continue
      }
      val built = runCatching {
        Cookie.Builder()
          .name(name)
          .value(value)
          .path(path)
          .expiresAt(expiresAt)
          .apply {
            if (hostOnly) hostOnlyDomain(domain) else domain(domain)
            if (secure) secure()
          }
          .build()
      }.getOrNull()
      if (built != null) list.add(built)
    }
    if (needsPrune) {
      writeCookiesForDomain(domainKey, list)
    }
    return list
  }

  private fun writeCookiesForDomain(domainKey: String, cookies: List<Cookie>) {
    if (cookies.isEmpty()) {
      storage.clearDomain(domainKey)
      return
    }
    val arr = JSONArray()
    cookies.forEach { cookie ->
      if (StoreParserRules.isAllowedCurrencyCookie(cookie.name, cookie.value)) {
        arr.put(
          JSONObject()
            .put("name", cookie.name)
            .put("value", cookie.value)
            .put("domain", cookie.domain)
            .put("path", cookie.path)
            .put("expiresAt", cookie.expiresAt)
            .put("hostOnly", cookie.hostOnly)
            .put("secure", cookie.secure)
        )
      }
    }
    if (arr.length() == 0) {
      storage.clearDomain(domainKey)
    } else {
      storage.writeRawDomainJson(domainKey, arr.toString())
    }
  }

  companion object {
    private const val DEFAULT_PERSIST_TTL_MS = 30L * 24L * 60L * 60L * 1000L
  }
}

object StoreWebViewPolicy {
  private val MULTI_LABEL_PUBLIC_SUFFIXES = setOf(
    "co.jp", "ne.jp", "or.jp", "ac.jp", "go.jp",
    "com.mx", "org.mx", "gob.mx", "edu.mx", "net.mx",
    "co.uk", "org.uk", "me.uk",
    "com.br", "com.ar", "com.au", "co.kr", "com.tw", "com.hk"
  )

  fun normalizeInitialWebViewUrl(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return null
    val upgraded = when {
      trimmed.startsWith("https://", ignoreCase = true) -> trimmed
      trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substringAfter("://")
      else -> return null
    }
    return upgraded.takeIf { WishlistLinkImporter.isSafeRemoteUrlSyntax(it) }
  }

  fun extractRegistrableDomain(rawHost: String?): String {
    val host = rawHost?.trim()?.lowercase(Locale.US)?.trimEnd('.').orEmpty()
    if (host.isBlank() || host.contains(':')) return ""
    val labels = host.split('.').filter { it.isNotBlank() }
    if (labels.size < 2) return host
    val lastTwo = "${labels[labels.size - 2]}.${labels.last()}"
    return if (labels.size >= 3 && lastTwo in MULTI_LABEL_PUBLIC_SUFFIXES) {
      "${labels[labels.size - 3]}.$lastTwo"
    } else {
      lastTwo
    }
  }

  fun isSameRegistrableDomainHttps(candidateUrl: String, rootUrl: String): Boolean {
    if (!WishlistLinkImporter.isSafeRemoteUrlSyntax(candidateUrl)) return false
    if (!WishlistLinkImporter.isSafeRemoteUrlSyntax(rootUrl)) return false
    val candidateUri = runCatching { URI(candidateUrl.trim()) }.getOrNull() ?: return false
    val rootUri = runCatching { URI(rootUrl.trim()) }.getOrNull() ?: return false
    if (!candidateUri.scheme.equals("https", ignoreCase = true)) return false
    val candidateHost = candidateUri.host?.lowercase(Locale.US)?.trimEnd('.') ?: return false
    val rootHost = rootUri.host?.lowercase(Locale.US)?.trimEnd('.') ?: return false

    val candidateBase = extractRegistrableDomain(candidateHost)
    val rootBase = extractRegistrableDomain(rootHost)
    if (candidateBase.isBlank() || rootBase.isBlank() || candidateBase != rootBase) return false

    return (candidateHost == candidateBase || candidateHost.endsWith(".$candidateBase")) &&
      (rootHost == rootBase || rootHost.endsWith(".$rootBase"))
  }
}

data class StoreRule(
  val domain: String,
  val displayName: String,
  val forceJpy: Boolean = true,
  val defaultCurrencyIfAmbiguous: String? = null,
  val allowedQueryParams: Set<String> = emptySet(),
  val preferMonthDayOrder: Boolean = false,
  val isVerifiedFixturePending: Boolean = false,
  val productContainerSelectors: List<String> = listOf("main", "body")
)

object StoreParserRules {

  private val ALLOWED_CURRENCY_PARAM_KEYS = setOf(
    "submitcurrency",
    "id_currency",
    "currency",
    "curr"
  )

  private val ALLOWED_CURRENCY_COOKIE_EXACT = setOf(
    "id_currency",
    "currency",
    "currency_code",
    "selected_currency",
    "preferred_currency",
    "display_currency",
    "site_currency",
    "curr",
    "hlj_currency",
    "amiami_currency",
    "hs_currency",
    "yoyaku_currency",
    "intl-currency",
    "x-currency",
    "lc-acbmx"
  )

  private val SAFE_COOKIE_VALUE_REGEX = Regex("^[A-Za-z0-9_.-]{1,32}$")

  private val FORBIDDEN_SECRET_PARAM_FRAGMENTS = listOf(
    "sid",
    "phpsessid",
    "jsessionid",
    "aspsessionid",
    "session",
    "sess",
    "token",
    "auth",
    "jwt",
    "csrf",
    "xsrf",
    "cookie",
    "key",
    "signature",
    "secret",
    "pass",
    "email",
    "user",
    "account",
    "login",
    "cart",
    "checkout",
    "order",
    "prestashop-",
    "track"
  )

  private val SAFE_CURRENCY_PARAM_VALUE_REGEX = Regex("^[A-Za-z0-9_-]{1,12}$")

  val rulesList: List<StoreRule> = listOf(
    StoreRule(
      domain = "nin-nin-game.com",
      displayName = "Nin-Nin Game",
      forceJpy = true,
      allowedQueryParams = emptySet(),
      preferMonthDayOrder = false,
      isVerifiedFixturePending = false,
      productContainerSelectors = listOf(
        "#center_column",
        ".primary_block",
        ".pb-center-column",
        ".product-container",
        "main"
      )
    ),
    StoreRule(
      domain = "amiami.com",
      displayName = "AmiAmi",
      forceJpy = true,
      allowedQueryParams = setOf("gcode", "scode"),
      preferMonthDayOrder = false,
      isVerifiedFixturePending = false,
      productContainerSelectors = listOf(
        ".item-detail",
        "#item_detail",
        ".product-detail",
        "main"
      )
    ),
    StoreRule(
      domain = "mandarake.co.jp",
      displayName = "Mandarake",
      forceJpy = true,
      allowedQueryParams = setOf("itemcode", "lang"),
      preferMonthDayOrder = false,
      isVerifiedFixturePending = true,
      productContainerSelectors = listOf(
        ".detail_block",
        ".item_detail",
        "#item_detail",
        "main"
      )
    ),
    StoreRule(
      domain = "1999.co.jp",
      displayName = "Hobby Search",
      forceJpy = true,
      allowedQueryParams = setOf("itcd"),
      preferMonthDayOrder = false,
      isVerifiedFixturePending = false,
      productContainerSelectors = listOf(
        "#masterBody",
        ".c-product-detail",
        ".detail_area",
        ".product-detail",
        "main"
      )
    ),
    StoreRule(
      domain = "hobby-genki.com",
      displayName = "Hobby Genki",
      forceJpy = true,
      allowedQueryParams = emptySet(),
      preferMonthDayOrder = true,
      isVerifiedFixturePending = false,
      productContainerSelectors = listOf(
        "#main",
        ".product-container",
        ".product-information",
        "main"
      )
    ),
    StoreRule(
      domain = "hlj.com",
      displayName = "HLJ",
      forceJpy = true,
      allowedQueryParams = emptySet(),
      preferMonthDayOrder = false,
      isVerifiedFixturePending = false,
      productContainerSelectors = listOf(
        ".product-info",
        ".product-detail",
        ".pdp-main",
        "#product-detail",
        "main"
      )
    ),
    StoreRule(
      domain = "yoyakunow.com",
      displayName = "Yoyaku Now",
      forceJpy = true,
      allowedQueryParams = setOf("id", "product"),
      preferMonthDayOrder = false,
      isVerifiedFixturePending = false,
      productContainerSelectors = listOf(
        ".product-details",
        ".product-info",
        ".product-detail",
        "main"
      )
    ),
    StoreRule(
      domain = "amazon.com.mx",
      displayName = "Amazon MX",
      forceJpy = false,
      defaultCurrencyIfAmbiguous = "MXN",
      allowedQueryParams = emptySet(),
      preferMonthDayOrder = false,
      isVerifiedFixturePending = false,
      productContainerSelectors = listOf(
        "#dp-container",
        "#ppd",
        "#centerCol",
        "#dp",
        "main"
      )
    ),
    StoreRule(
      domain = "aliexpress.com",
      displayName = "AliExpress",
      forceJpy = false,
      defaultCurrencyIfAmbiguous = "MXN",
      allowedQueryParams = emptySet(),
      preferMonthDayOrder = false,
      isVerifiedFixturePending = false,
      productContainerSelectors = listOf(
        ".pdp-body",
        ".pdp-info-right",
        "#root",
        "main"
      )
    )
  )

  val rulesByDomain: Map<String, StoreRule> = rulesList.associateBy { it.domain }

  fun isAllowedCurrencyCookie(rawName: String?, rawValue: String?): Boolean {
    val name = rawName?.trim().orEmpty()
    val value = rawValue?.trim().orEmpty()
    if (name.isEmpty() || value.isEmpty()) return false
    if (!SAFE_COOKIE_VALUE_REGEX.matches(value)) return false

    val lower = name.lowercase(Locale.US)
    if (FORBIDDEN_SECRET_PARAM_FRAGMENTS.any { frag -> lower.contains(frag) }) {
      return false
    }
    return lower in ALLOWED_CURRENCY_COOKIE_EXACT || lower.endsWith("_currency")
  }

  fun normalizeDomainKey(rawHostOrDomain: String): String {
    return rawHostOrDomain.trim().lowercase(Locale.US).removePrefix("www.")
  }

  fun findRuleForHost(rawHost: String?): StoreRule? {
    val hostNoWww = normalizeDomainKey(rawHost.orEmpty())
    if (hostNoWww.isBlank()) return null
    return rulesList.firstOrNull { rule ->
      hostNoWww == rule.domain || hostNoWww.endsWith(".${rule.domain}")
    }
  }

  fun findRuleForUrl(rawUrl: String): StoreRule? {
    val host = try {
      URI(rawUrl.trim()).host
    } catch (_: Exception) {
      null
    }
    return findRuleForHost(host)
  }

  /**
   * Valida y filtra parámetros de consulta estrictamente seguros para cambio de moneda a JPY.
   * Rechaza cualquier parámetro con apariencia de sesión/token o fuera de la lista blanca.
   */
  fun sanitizeJpySwitchQuery(rawQuery: String?): String? {
    val trimmed = rawQuery?.trim()?.trimStart('?')?.takeIf { it.isNotBlank() } ?: return null
    val keptPairs = mutableListOf<Pair<String, String>>()
    var hasCurrencySelector = false

    val parts = trimmed.split('&')
    for (part in parts) {
      if (part.isBlank()) continue
      val eqIdx = part.indexOf('=')
      if (eqIdx <= 0) continue
      val rawKey = part.substring(0, eqIdx)
      val rawVal = part.substring(eqIdx + 1)
      val key = runCatching { URLDecoder.decode(rawKey, Charsets.UTF_8.name()) }
        .getOrDefault(rawKey)
        .trim()
      val value = runCatching { URLDecoder.decode(rawVal, Charsets.UTF_8.name()) }
        .getOrDefault(rawVal)
        .trim()
      val keyLower = key.lowercase(Locale.US)

      if (FORBIDDEN_SECRET_PARAM_FRAGMENTS.any { frag -> keyLower.contains(frag) }) {
        return null
      }
      if (keyLower in ALLOWED_CURRENCY_PARAM_KEYS) {
        if (!SAFE_CURRENCY_PARAM_VALUE_REGEX.matches(value)) return null
        if (keyLower in setOf("id_currency", "currency", "curr")) {
          if ((keyLower == "currency" || keyLower == "curr") && !value.equals("JPY", ignoreCase = true)) {
            return null
          }
          hasCurrencySelector = true
        }
        if (keyLower == "submitcurrency" && value != "1") {
          return null
        }
        keptPairs.add(key to value)
      }
    }

    if (!hasCurrencySelector || keptPairs.isEmpty()) return null
    return keptPairs.joinToString("&") { (k, v) ->
      "${URLEncoder.encode(k, Charsets.UTF_8.name())}=${URLEncoder.encode(v, Charsets.UTF_8.name())}"
    }
  }

  /**
   * Aplica una regla de moneda JPY guardada sobre la URL de producto asegurando el mismo host
   * y sintaxis HTTPS/HTTP pública.
   */
  fun applyJpyRuleToUrl(productUrl: String, savedRuleQuery: String): String? {
    val sanitizedRule = sanitizeJpySwitchQuery(savedRuleQuery) ?: return null
    if (!WishlistLinkImporter.isSafeRemoteUrlSyntax(productUrl)) return null

    val uri = try {
      URI(productUrl.trim())
    } catch (_: Exception) {
      return null
    }
    val host = uri.host ?: return null
    val scheme = if (uri.scheme.equals("https", ignoreCase = true) || uri.scheme.equals("http", ignoreCase = true)) {
      "https"
    } else {
      return null
    }
    val portPart = when {
      uri.port <= 0 || uri.port == 443 || uri.port == 80 -> ""
      else -> ":${uri.port}"
    }
    val path = uri.rawPath.orEmpty().ifBlank { "/" }

    val ruleParams = sanitizedRule.split('&').mapNotNull {
      val idx = it.indexOf('=')
      if (idx <= 0) null else it.substring(0, idx) to it.substring(idx + 1)
    }
    val ruleKeysLower = ruleParams.map { it.first.lowercase(Locale.US) }.toSet()

    val existingParams = uri.rawQuery.orEmpty()
      .split('&')
      .filter { it.isNotBlank() }
      .filter { param ->
        val rawK = param.substringBefore('=')
        val decodedK = runCatching { URLDecoder.decode(rawK, Charsets.UTF_8.name()) }
          .getOrDefault(rawK)
          .lowercase(Locale.US)
        decodedK !in ruleKeysLower
      }

    val mergedQuery = (existingParams + ruleParams.map { "${it.first}=${it.second}" })
      .joinToString("&")

    val candidate = "$scheme://$host$portPart$path?$mergedQuery"
    return candidate.takeIf { WishlistLinkImporter.isSafeRemoteUrlSyntax(it) }
  }

  /**
   * Busca únicamente un enlace o formulario GET explícito en el HTML del mismo dominio para
   * cambiar la moneda a JPY. Nunca inventa `id_currency` ni parámetros no presentes en el HTML.
   */
  fun findSafeJpySwitchRuleAndUrl(doc: Document, pageUrl: String): Pair<String, String>? {
    val pageHost = extractComparableHost(pageUrl) ?: return null

    // 1. Buscar enlaces <a> explícitos del mismo host hacia moneda JPY / Yen / ¥
    for (link in doc.select("a[href]")) {
      val href = link.attr("href").trim()
      if (href.isEmpty() || href.startsWith("#") || href.startsWith("javascript:", ignoreCase = true)) {
        continue
      }
      val resolved = try {
        URI(pageUrl).resolve(href).toString()
      } catch (_: Exception) {
        continue
      }
      if (!WishlistLinkImporter.isSafeRemoteUrlSyntax(resolved)) continue
      val resolvedHost = extractComparableHost(resolved) ?: continue
      if (resolvedHost != pageHost) continue

      val lowerResolvedPath = (try { URI(resolved).path } catch (_: Exception) { "" }).orEmpty().lowercase(Locale.US)
      if (lowerResolvedPath.contains("cart") ||
        lowerResolvedPath.contains("checkout") ||
        lowerResolvedPath.contains("login") ||
        lowerResolvedPath.contains("signin")
      ) {
        continue
      }

      val labelBlob = listOf(
        link.text(),
        link.attr("title"),
        link.attr("aria-label"),
        link.attr("data-currency"),
        link.attr("data-iso-code")
      ).joinToString(" ").trim()

      val rawQuery = try {
        URI(resolved).rawQuery
      } catch (_: Exception) {
        null
      }
      val sanitizedQuery = sanitizeJpySwitchQuery(rawQuery) ?: continue

      val mentionsJpy = containsJpyIndicator(labelBlob) ||
        sanitizedQuery.contains("currency=JPY", ignoreCase = true) ||
        sanitizedQuery.contains("curr=JPY", ignoreCase = true)

      if (mentionsJpy) {
        val targetProductUrl = applyJpyRuleToUrl(pageUrl, sanitizedQuery) ?: continue
        return targetProductUrl to sanitizedQuery
      }
    }

    // 2. Buscar formulario GET solo de moneda (sin campos ocultos de sesión ni acciones de carrito/login)
    for (form in doc.select("form")) {
      val method = form.attr("method").trim().lowercase(Locale.US).ifEmpty { "get" }
      if (method != "get") continue
      val actionRaw = form.attr("action").trim()
      val resolvedAction = if (actionRaw.isBlank()) {
        pageUrl
      } else {
        try {
          URI(pageUrl).resolve(actionRaw).toString()
        } catch (_: Exception) {
          continue
        }
      }
      if (!WishlistLinkImporter.isSafeRemoteUrlSyntax(resolvedAction)) continue
      if (extractComparableHost(resolvedAction) != pageHost) continue

      val queryParts = mutableListOf<String>()
      var unsafeFieldFound = false

      for (input in form.select("input[name]")) {
        val name = input.attr("name").trim()
        val lowerName = name.lowercase(Locale.US)
        if (FORBIDDEN_SECRET_PARAM_FRAGMENTS.any { lowerName.contains(it) }) {
          unsafeFieldFound = true
          break
        }
        if (lowerName in ALLOWED_CURRENCY_PARAM_KEYS) {
          val value = input.attr("value").trim()
          if (value.isNotBlank()) {
            queryParts.add("$name=$value")
          }
        }
      }
      if (unsafeFieldFound) continue

      for (select in form.select("select[name]")) {
        val name = select.attr("name").trim()
        val lowerName = name.lowercase(Locale.US)
        if (lowerName !in ALLOWED_CURRENCY_PARAM_KEYS) continue
        val jpyOption = select.select("option").firstOrNull { opt ->
          containsJpyIndicator(opt.text()) ||
            opt.attr("value").equals("JPY", ignoreCase = true) ||
            containsJpyIndicator(opt.attr("title"))
        } ?: continue
        val optVal = jpyOption.attr("value").trim()
        if (optVal.isNotBlank()) {
          queryParts.add("$name=$optVal")
        }
      }

      val sanitizedQuery = sanitizeJpySwitchQuery(queryParts.joinToString("&")) ?: continue
      val targetProductUrl = applyJpyRuleToUrl(pageUrl, sanitizedQuery) ?: continue
      return targetProductUrl to sanitizedQuery
    }

    return null
  }

  private fun containsJpyIndicator(text: String): Boolean {
    if (text.isBlank()) return false
    val upper = text.uppercase(Locale.US)
    return upper.contains("JPY") ||
      upper.contains("YEN") ||
      text.contains("¥") ||
      text.contains("￥") ||
      text.contains("円")
  }

  private fun extractComparableHost(rawUrl: String): String? {
    val host = try {
      URI(rawUrl.trim()).host?.lowercase(Locale.US)?.removePrefix("www.")
    } catch (_: Exception) {
      null
    }
    return host?.takeIf { it.isNotBlank() }
  }
}
