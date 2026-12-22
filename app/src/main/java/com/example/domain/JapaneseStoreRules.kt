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

  fun clearCurrencyCookiesForUrl(rawUrl: String): Boolean {
    val domainKey = runCatching {
      val host = URI(rawUrl.trim()).host ?: return@runCatching ""
      StoreWebViewPolicy.extractRegistrableDomain(host)
    }.getOrDefault("")
    if (domainKey.isBlank()) return false
    synchronized(this) {
      storage.clearDomain(domainKey)
    }
    return true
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
    if (!trimmed.startsWith("https://", ignoreCase = true)) return null
    return trimmed.takeIf { WishlistLinkImporter.isSafeRemoteUrlSyntax(it) }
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

  const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

  const val DEFAULT_DESKTOP_TARGET_WIDTH_PX = 1280

  fun computeDesktopInitialScalePercent(
    viewportWidthPx: Int,
    targetCssWidthPx: Int = DEFAULT_DESKTOP_TARGET_WIDTH_PX
  ): Int {
    if (viewportWidthPx <= 0 || targetCssWidthPx <= 0) return 50
    return ((viewportWidthPx.toFloat() / targetCssWidthPx.toFloat()) * 100f)
      .toInt()
      .coerceIn(25, 100)
  }

  fun resolveDefaultViewMode(
    pageUrl: String,
    draftCurrency: String?,
    savedMode: StoreWebViewMode? = null
  ): StoreWebViewMode {
    if (savedMode != null) return savedMode
    return StoreWebViewMode.MOBILE
  }

  fun buildViewportOverrideScript(isDesktop: Boolean, scalePercent: Int): String {
    return if (isDesktop) {
      val initialScaleStr = "%.2f".format(Locale.US, (scalePercent.coerceIn(25, 100) / 100f))
      """
(function() {
  try {
    var head = document.head || document.getElementsByTagName('head')[0];
    if (!head) return 'no-head';
    var vp = document.querySelector('meta[name="viewport"]');
    if (!vp) {
      vp = document.createElement('meta');
      vp.setAttribute('name', 'viewport');
      head.appendChild(vp);
    }
    if (!vp.hasAttribute('data-fc-orig-viewport')) {
      vp.setAttribute('data-fc-orig-viewport', vp.getAttribute('content') || '');
    }
    vp.setAttribute('content', 'width=1280, initial-scale=' + '$initialScaleStr' + ', minimum-scale=0.25, maximum-scale=3.0, user-scalable=yes');
    if (document.documentElement) {
      document.documentElement.style.minWidth = '1280px';
      document.documentElement.style.overflowX = 'auto';
    }
    if (document.body) {
      document.body.style.minWidth = '1280px';
    }
    return 'desktop-viewport-applied';
  } catch (e) {
    return 'error';
  }
})();
      """.trimIndent()
    } else {
      """
(function() {
  try {
    var vp = document.querySelector('meta[name="viewport"]');
    if (vp) {
      var orig = vp.getAttribute('data-fc-orig-viewport');
      if (orig) {
        vp.setAttribute('content', orig);
      } else {
        vp.setAttribute('content', 'width=device-width, initial-scale=1.0');
      }
    }
    if (document.documentElement) {
      document.documentElement.style.minWidth = '';
      document.documentElement.style.overflowX = '';
    }
    if (document.body) {
      document.body.style.minWidth = '';
    }
    return 'mobile-viewport-restored';
  } catch (e) {
    return 'error';
  }
})();
      """.trimIndent()
    }
  }

  const val BUILD_JPY_SWITCH_CLICK_SCRIPT = """
(function() {
  try {
    var FORBIDDEN_RE = /(cart|checkout|buy|purchase|add[-_ ]?to[-_ ]?cart|login|signin|sign[-_ ]?in|register|pay|wishlist)/i;
    var JPY_EXACT_RE = /^(jpy|japanese yen|japanese yen \(jpy\)|¥)$/i;
    var JPY_TEXT_RE = /(japanese yen|\bjpy\b|¥)/i;
    var OTHER_CURR_RE = /(\busd\b|\bmxn\b|\beur\b|\bgbp\b|us dollar|euro)/i;

    function norm(s) {
      return (s || '').replace(/\s+/g, ' ').trim();
    }
    function isSafeElement(el) {
      if (!el) return false;
      var tag = (el.tagName || '').toUpperCase();
      var href = (el.getAttribute && el.getAttribute('href')) || '';
      var cls = (typeof el.className === 'string' ? el.className : '') || '';
      var id = el.id || '';
      var label = norm((el.getAttribute && (el.getAttribute('title') || el.getAttribute('aria-label'))) || el.textContent);
      if (FORBIDDEN_RE.test(href) || FORBIDDEN_RE.test(cls) || FORBIDDEN_RE.test(id)) return false;
      if (tag !== 'OPTION' && FORBIDDEN_RE.test(label)) return false;
      if (tag !== 'OPTION' && el.closest && el.closest('form[action*="login"], form[action*="cart"], form[action*="checkout"]')) {
        return false;
      }
      return true;
    }
    function matchesExactJpy(el) {
      if (!el) return false;
      var title = norm(el.getAttribute && el.getAttribute('title'));
      var aria = norm(el.getAttribute && el.getAttribute('aria-label'));
      var text = norm(el.textContent);
      return JPY_EXACT_RE.test(text) || JPY_EXACT_RE.test(title) || JPY_EXACT_RE.test(aria);
    }
    function matchesPrestaJpy(el) {
      if (!el) return false;
      var title = norm(el.getAttribute && el.getAttribute('title'));
      var text = norm(el.textContent);
      return title.toLowerCase() === 'japanese yen (jpy)' || JPY_EXACT_RE.test(title) || JPY_TEXT_RE.test(text) || JPY_TEXT_RE.test(title);
    }
    function isSelectedState(el) {
      if (!el) return false;
      if (el.classList && (el.classList.contains('selected') || el.classList.contains('active'))) return true;
      if (el.getAttribute && el.getAttribute('aria-current') === 'true') return true;
      var li = el.closest ? el.closest('li') : null;
      if (li && li.classList && (li.classList.contains('selected') || li.classList.contains('active'))) return true;
      return false;
    }

    // 1. PrestaShop (Nin-Nin Game, Hobby Genki, YoyakuNow)
    var prestaRoots = document.querySelectorAll('#setCurrency, #setCurrency_mobile');
    for (var i = 0; i < prestaRoots.length; i++) {
      var root = prestaRoots[i];
      var selectedItems = root.querySelectorAll('li.selected, li.selected a, .selected a');
      for (var s = 0; s < selectedItems.length; s++) {
        if (matchesPrestaJpy(selectedItems[s])) return 'already-jpy';
      }
      var exactPresta = root.querySelectorAll('a[title="Japanese Yen (JPY)"]');
      for (var j = 0; j < exactPresta.length; j++) {
        var elExact = exactPresta[j];
        if (!isSafeElement(elExact)) continue;
        if (isSelectedState(elExact)) return 'already-jpy';
        elExact.click();
        return 'clicked';
      }
      var prestaLinks = root.querySelectorAll('a[href*="SubmitCurrency"], a, button');
      for (var k = 0; k < prestaLinks.length; k++) {
        var pl = prestaLinks[k];
        if (!isSafeElement(pl)) continue;
        if (matchesPrestaJpy(pl)) {
          if (isSelectedState(pl)) return 'already-jpy';
          pl.click();
          return 'clicked';
        }
      }
    }
    var submitCurrLinks = document.querySelectorAll('a[href*="SubmitCurrency"]');
    for (var m = 0; m < submitCurrLinks.length; m++) {
      var scl = submitCurrLinks[m];
      if (!isSafeElement(scl)) continue;
      if (matchesPrestaJpy(scl)) {
        if (isSelectedState(scl)) return 'already-jpy';
        scl.click();
        return 'clicked';
      }
    }

    // 2. HLJ (.switcher-currency__button)
    var hljBtn = document.querySelector('.switcher-currency__button');
    if (hljBtn && isSafeElement(hljBtn)) {
      var btnTxt = norm(hljBtn.textContent || hljBtn.getAttribute('title') || '');
      if (JPY_TEXT_RE.test(btnTxt) && !OTHER_CURR_RE.test(btnTxt)) {
        return 'already-jpy';
      }
      var hljContainer = hljBtn.closest('.switcher-currency, [class*="switcher-currency"]') || document;
      var hljOpts = hljContainer.querySelectorAll('a, button, li, option, [role="option"]');
      for (var h = 0; h < hljOpts.length; h++) {
        var ho = hljOpts[h];
        if (ho === hljBtn || !isSafeElement(ho)) continue;
        if (matchesExactJpy(ho) || (JPY_TEXT_RE.test(norm(ho.textContent)) && !OTHER_CURR_RE.test(norm(ho.textContent)))) {
          if (isSelectedState(ho)) return 'already-jpy';
          ho.click();
          return 'clicked';
        }
      }
      hljBtn.click();
      return 'hlj-dropdown-opened';
    }

    // 3. Genérico solo dentro de contenedores de moneda
    var containers = document.querySelectorAll('[id*="currency"], [class*="currency"]');
    for (var c = 0; c < containers.length; c++) {
      var cont = containers[c];
      if (!isSafeElement(cont)) continue;
      var controls = cont.querySelectorAll('a, button, option');
      for (var x = 0; x < controls.length; x++) {
        var ctrl = controls[x];
        if (!isSafeElement(ctrl)) continue;
        if (!matchesExactJpy(ctrl)) continue;
        var ctrlTag = (ctrl.tagName || '').toUpperCase();
        if (ctrlTag === 'OPTION') {
          if (ctrl.selected) return 'already-jpy';
          ctrl.selected = true;
          var sel = ctrl.closest('select');
          if (sel) {
            sel.value = ctrl.value;
            sel.dispatchEvent(new Event('change', { bubbles: true }));
          }
          return 'clicked';
        }
        if (isSelectedState(ctrl)) return 'already-jpy';
        ctrl.click();
        return 'clicked';
      }
    }
    return 'not-found';
  } catch (e) {
    return 'not-found';
  }
})();
"""

  const val FIND_HLJ_JPY_OPTION_SCRIPT = """
(function() {
  try {
    var FORBIDDEN_RE = /(cart|checkout|buy|purchase|add[-_ ]?to[-_ ]?cart|login|signin|sign[-_ ]?in|register|pay|wishlist)/i;
    var JPY_EXACT_RE = /^(jpy|japanese yen|japanese yen \(jpy\)|¥)$/i;
    var JPY_TEXT_RE = /(japanese yen|\bjpy\b|¥)/i;
    var OTHER_CURR_RE = /(\busd\b|\bmxn\b|\beur\b|\bgbp\b|us dollar|euro)/i;

    function norm(s) { return (s || '').replace(/\s+/g, ' ').trim(); }
    function isSafe(el) {
      if (!el) return false;
      var href = (el.getAttribute && el.getAttribute('href')) || '';
      var cls = (typeof el.className === 'string' ? el.className : '') || '';
      var id = el.id || '';
      var lbl = norm(el.textContent);
      return !FORBIDDEN_RE.test(href) && !FORBIDDEN_RE.test(cls) && !FORBIDDEN_RE.test(id) && !FORBIDDEN_RE.test(lbl);
    }

    var hljBtn = document.querySelector('.switcher-currency__button');
    if (hljBtn) {
      var bt = norm(hljBtn.textContent || '');
      if (JPY_TEXT_RE.test(bt) && !OTHER_CURR_RE.test(bt)) return 'already-jpy';
    }
    var scopes = document.querySelectorAll('.switcher-currency, [class*="switcher-currency"], [id*="currency"], [class*="currency"]');
    for (var i = 0; i < scopes.length; i++) {
      var opts = scopes[i].querySelectorAll('a, button, li, [role="option"], option');
      for (var j = 0; j < opts.length; j++) {
        var o = opts[j];
        if (o === hljBtn || !isSafe(o)) continue;
        var t = norm(o.textContent);
        var title = norm(o.getAttribute && o.getAttribute('title'));
        if (JPY_EXACT_RE.test(t) || JPY_EXACT_RE.test(title) || (JPY_TEXT_RE.test(t) && !OTHER_CURR_RE.test(t))) {
          if (o.tagName && o.tagName.toUpperCase() === 'OPTION') {
            if (o.selected) return 'already-jpy';
            o.selected = true;
            var sel = o.closest('select');
            if (sel) {
              sel.value = o.value;
              sel.dispatchEvent(new Event('change', { bubbles: true }));
            }
            return 'clicked';
          }
          o.click();
          return 'clicked';
        }
      }
    }
    return 'not-found';
  } catch (e) {
    return 'not-found';
  }
})();
"""

  const val BUILD_STRUCTURED_EXTRACT_SCRIPT = """
(function() {
  try {
    function norm(s) { return (s || '').replace(/\s+/g, ' ').trim(); }
    function visibleText(el) {
      if (!el) return '';
      var st = window.getComputedStyle ? window.getComputedStyle(el) : null;
      if (st && (st.display === 'none' || st.visibility === 'hidden')) return '';
      return norm(el.innerText || el.textContent);
    }
    function pickCurrFromText(txt) {
      if (!txt) return '';
      if (/(¥|￥|\bjpy\b|\byen\b|円)/i.test(txt)) return 'JPY';
      if (/(\bhkd\b|hk\s*\$)/i.test(txt)) return 'HKD';
      if (/(\bmxn\b|mx\$)/i.test(txt)) return 'MXN';
      if (/(\busd\b|us\$)/i.test(txt)) return 'USD';
      if (/(\beur\b|€)/i.test(txt)) return 'EUR';
      if (/(\bgbp\b|£)/i.test(txt)) return 'GBP';
      if (/\$/.test(txt)) return 'USD';
      return '';
    }

    var titleSelectors = [
      'h1.product-short-desc-title',
      'h1.c-product-detail__info-title',
      'h2.item-detail__section-title',
      'h1.page-title',
      'h1.h1',
      'h1',
      '#productTitle',
      'meta[property="og:title"]'
    ];
    var titleTxt = '';
    for (var ti = 0; ti < titleSelectors.length; ti++) {
      var tEl = document.querySelector(titleSelectors[ti]);
      if (!tEl) continue;
      var tVal = norm(tEl.getAttribute && tEl.getAttribute('content') ? tEl.getAttribute('content') : (tEl.innerText || tEl.textContent));
      if (tVal) {
        titleTxt = tVal;
        break;
      }
    }
    if (!titleTxt) titleTxt = norm(document.title);

    var priceSelectors = [
      '#our_price_display',
      '.product_layout_top_prices .current-price',
      '.product-prices .current-price',
      '.current-price [itemprop="price"]',
      '.c-product-detail__info-price-element',
      '.item-detail__price_selling-price',
      '#buynow_item_price',
      '.product-info p.price',
      '.price.product-price',
      '.product-price',
      '.pdp-price',
      '#priceblock_ourprice',
      '.a-price .a-offscreen',
      '[itemprop="price"]',
      '.our_price_display'
    ];
    var priceTxt = '';
    for (var i = 0; i < priceSelectors.length; i++) {
      var candEl = document.querySelector(priceSelectors[i]);
      if (!candEl) continue;
      if (candEl.closest && candEl.closest('del, s, strike, .old-price, .regular-price')) continue;
      var vis = visibleText(candEl) || norm(candEl.textContent);
      var candVal = vis || norm(candEl.getAttribute('content'));
      if (candVal && /\d/.test(candVal)) {
        priceTxt = candVal;
        break;
      }
    }
    if (!priceTxt) {
      var fallbackPrices = document.querySelectorAll('[class*="price"]');
      for (var f = 0; f < fallbackPrices.length; f++) {
        var fp = fallbackPrices[f];
        if (fp.closest && fp.closest('del, s, strike, .old-price, .regular-price')) continue;
        var pt = visibleText(fp);
        if (/[¥￥$€]\s*\d|(?:jpy|hkd)\s*\d|\d[\d,.\s]+\s*(?:yen|jpy|usd|mxn|eur|hkd|hk\$|円)/i.test(pt) && pt.length <= 48) {
          priceTxt = pt;
          break;
        }
      }
    }

    var selectedCurr = '';
    var selPresta = document.querySelector('#setCurrency li.selected, #setCurrency_mobile li.selected');
    if (selPresta) selectedCurr = pickCurrFromText(norm(selPresta.textContent));
    if (!selectedCurr) {
      var hljBtn = document.querySelector('.switcher-currency__button');
      if (hljBtn) selectedCurr = pickCurrFromText(norm(hljBtn.textContent));
    }

    var metaAmtEl = document.querySelector('meta[property="product:price:amount"], meta[property="og:price:amount"]');
    var metaCurrEl = document.querySelector('meta[property="product:price:currency"], meta[property="og:price:currency"], meta[itemprop="priceCurrency"], [itemprop="priceCurrency"]');
    var metaPrice = metaAmtEl ? norm(metaAmtEl.getAttribute('content') || metaAmtEl.textContent) : '';
    var metaCurrency = metaCurrEl ? norm(metaCurrEl.getAttribute('content') || metaCurrEl.textContent).toUpperCase() : '';

    var currencyText = pickCurrFromText(priceTxt);
    if (!currencyText && selectedCurr) currencyText = selectedCurr;

    var releaseDateText = '';
    var dateEl = document.querySelector('.preorder_date_box .status-box-date, .preorder_date_box, .preorder-date, #availability_value');
    if (dateEl) releaseDateText = norm(dateEl.textContent);
    if (!releaseDateText) {
      var mainEl = document.querySelector('main, #center_column, #main, body');
      var mainText = norm(mainEl ? (mainEl.innerText || mainEl.textContent || '') : '');
      var preMatch = mainText.match(/PRE[\s-]*ORDER\s*[:\-]?\s*([0-9]{1,4}\s*[/\-]\s*[0-9]{1,2}(?:\s*[/\-]\s*[0-9]{2,4})?)/i) ||
        mainText.match(/(?:Release|Available)\s*Date\s*[:\-]?\s*([^\n\r|•;]{4,40})/i);
      if (preMatch) releaseDateText = norm(preMatch[1] || preMatch[0]);
    }

    var statusEl = document.querySelector('.preorder_date_box .status-box-label, .preorder_date_box, #availability, #product-availability, .item-detail__delivery');
    var storeStatusText = statusEl ? norm(statusEl.textContent).slice(0, 64) : '';
    if (!storeStatusText && /pre[\s-]*order/i.test(releaseDateText)) storeStatusText = 'Pre-order';

    var imgSelectors = [
      '#bigpic',
      '#image-block img',
      '.product-cover img',
      'img.js-qv-product-cover',
      '.images-container img',
      'img[itemprop="image"]',
      'meta[property="og:image"]',
      'meta[property="og:image:secure_url"]'
    ];
    var imageUrl = '';
    for (var im = 0; im < imgSelectors.length; im++) {
      var imgEl = document.querySelector(imgSelectors[im]);
      if (!imgEl) continue;
      var candImg = norm(
        imgEl.getAttribute('content') ||
        imgEl.getAttribute('data-full-size-image-url') ||
        imgEl.getAttribute('data-src') ||
        imgEl.getAttribute('src')
      );
      if (candImg && !/^data:image/i.test(candImg)) {
        imageUrl = candImg;
        break;
      }
    }

    // Detect storefront drawer/backdrop dark overlay blocking user (never touch captcha or cookie consent)
    var hasDarkOverlay = false;
    var vw = window.innerWidth || 360;
    var vh = window.innerHeight || 640;
    var SKIP_OVERLAY_RE = /(captcha|recaptcha|hcaptcha|turnstile|cf-challenge|cookie|consent|gdpr|onetrust)/i;
    var candidateOverlays = document.querySelectorAll('[class*="overlay"], [class*="backdrop"], [class*="drawer"], [class*="menu"], [id*="menu"], .modal.show, .modal.in, [role="dialog"]');
    for (var o = 0; o < candidateOverlays.length; o++) {
      var ov = candidateOverlays[o];
      var cs = window.getComputedStyle ? window.getComputedStyle(ov) : null;
      if (!cs || cs.display === 'none' || cs.visibility === 'hidden' || parseFloat(cs.opacity || '1') < 0.05) continue;
      if (cs.position !== 'fixed' && cs.position !== 'absolute') continue;
      var zi = parseInt(cs.zIndex || '0', 10);
      if (isNaN(zi) || zi < 5) continue;
      var rect = ov.getBoundingClientRect ? ov.getBoundingClientRect() : null;
      if (!rect || rect.width < vw * 0.45 || rect.height < vh * 0.45) continue;
      var metaStr = (ov.id || '') + ' ' + (typeof ov.className === 'string' ? ov.className : '') + ' ' + norm(ov.textContent).slice(0, 80);
      if (SKIP_OVERLAY_RE.test(metaStr)) continue;
      hasDarkOverlay = true;
      break;
    }

    return JSON.stringify({
      url: location.href || '',
      title: titleTxt,
      priceText: priceTxt,
      currencyText: currencyText,
      releaseDateText: releaseDateText,
      storeStatusText: storeStatusText,
      imageUrl: imageUrl,
      metaPrice: metaPrice,
      metaCurrency: metaCurrency,
      selectedCurrency: selectedCurr,
      hasProductContent: Boolean(titleTxt || priceTxt),
      hasDarkOverlay: hasDarkOverlay
    });
  } catch (e) {
    return JSON.stringify({
      url: '', title: '', priceText: '', currencyText: '', releaseDateText: '',
      storeStatusText: '', imageUrl: '', metaPrice: '', metaCurrency: '',
      selectedCurrency: '', hasProductContent: false, hasDarkOverlay: false
    });
  }
})();
"""

  const val BUILD_PAGE_STATUS_PROBE_SCRIPT = BUILD_STRUCTURED_EXTRACT_SCRIPT

  fun buildUsePageExtractScript(): String {
    return """
(function() {
  try {
    var snapRaw = ${BUILD_STRUCTURED_EXTRACT_SCRIPT.trim().removeSuffix(";")};
    var headHtml = document.head ? document.head.outerHTML : '';
    var prodEl = document.querySelector('#center_column, main, #main, .product-detail, #ppd, .item-detail');
    var prodHtml = prodEl ? prodEl.outerHTML : (document.body ? document.body.outerHTML : '');
    var combinedHtml = '<!doctype html><html>' + headHtml + '<body>' + prodHtml + '</body></html>';
    return JSON.stringify({
      snapshotRaw: snapRaw,
      html: combinedHtml
    });
  } catch (e) {
    return JSON.stringify({
      snapshotRaw: '',
      html: document.documentElement ? document.documentElement.outerHTML : ''
    });
  }
})();
    """.trimIndent()
  }

  const val BUILD_CLOSE_OVERLAY_SCRIPT = """
(function() {
  try {
    var FORBIDDEN_RE = /(login|signin|sign[-_ ]?in|register|cart|checkout|buy|purchase|pay|cookie|consent|gdpr|captcha)/i;
    var norm = function(s) { return (s || '').replace(/\s+/g, ' ').trim(); };
    var isSafe = function(el) {
      if (!el) return false;
      var href = (el.getAttribute && el.getAttribute('href')) || '';
      var id = el.id || '';
      var cls = (typeof el.className === 'string' ? el.className : '') || '';
      var txt = norm(el.textContent);
      return !FORBIDDEN_RE.test(href) && !FORBIDDEN_RE.test(id) && !FORBIDDEN_RE.test(cls) && !FORBIDDEN_RE.test(txt);
    };

    try {
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', code: 'Escape', keyCode: 27, bubbles: true }));
      document.dispatchEvent(new KeyboardEvent('keyup', { key: 'Escape', code: 'Escape', keyCode: 27, bubbles: true }));
    } catch (_) {}

    var closeSelectors = [
      '.close', '[data-dismiss="modal"]', '[data-bs-dismiss="modal"]',
      'button[aria-label*="close" i]', 'button[aria-label*="cerrar" i]',
      '[class*="drawer"] [class*="close"]', '[class*="menu"] [class*="close"]',
      '.mobile-menu-close', '.menu-close'
    ];
    for (var i = 0; i < closeSelectors.length; i++) {
      var els = document.querySelectorAll(closeSelectors[i]);
      for (var j = 0; j < els.length; j++) {
        var el = els[j];
        if (!isSafe(el)) continue;
        var st = window.getComputedStyle ? window.getComputedStyle(el) : null;
        if (st && (st.display === 'none' || st.visibility === 'hidden')) continue;
        el.click();
        return 'closed-button';
      }
    }

    var backdrops = document.querySelectorAll('[class*="backdrop"], [class*="overlay"]');
    for (var b = 0; b < backdrops.length; b++) {
      var bd = backdrops[b];
      if (!isSafe(bd)) continue;
      var bcs = window.getComputedStyle ? window.getComputedStyle(bd) : null;
      if (bcs && bcs.display !== 'none' && bcs.visibility !== 'hidden') {
        bd.click();
        return 'closed-backdrop';
      }
    }
    return 'escaped';
  } catch (e) {
    return 'error';
  }
})();
"""

  const val BUILD_SCROLL_TO_PRICE_SCRIPT = """
(function() {
  try {
    var selectors = [
      '#our_price_display',
      '.product_layout_top_prices .current-price',
      '.current-price [itemprop="price"]',
      '.c-product-detail__info-price-element',
      '.item-detail__price_selling-price',
      '#buynow_item_price',
      '.product-info p.price',
      '.price.product-price',
      '.product-price',
      '.pdp-price',
      '#priceblock_ourprice',
      '.a-price .a-offscreen',
      '[itemprop="price"]',
      '.our_price_display'
    ];
    var target = null;
    for (var i = 0; i < selectors.length; i++) {
      var el = document.querySelector(selectors[i]);
      if (el && /\d/.test(el.textContent || el.getAttribute('content') || '')) {
        target = el;
        break;
      }
    }
    if (!target) return 'not-found';
    target.scrollIntoView({ behavior: 'smooth', block: 'center' });
    var prevOutline = target.style.outline;
    var prevBg = target.style.backgroundColor;
    target.style.outline = '3px solid #10B981';
    target.style.backgroundColor = 'rgba(16, 185, 129, 0.16)';
    setTimeout(function() {
      target.style.outline = prevOutline;
      target.style.backgroundColor = prevBg;
    }, 1800);
    return 'scrolled';
  } catch (e) {
    return 'not-found';
  }
})();
"""

  fun decodeJsString(rawJsResult: String?): String? {
    val trimmed = rawJsResult?.trim().orEmpty()
    if (trimmed.isEmpty() || trimmed == "null") return null
    val decoded = runCatching {
      when (val parsed = org.json.JSONTokener(trimmed).nextValue()) {
        is String -> parsed
        is JSONObject -> parsed.toString()
        else -> null
      }
    }.getOrNull()
    if (decoded != null) return decoded
    return trimmed.removeSurrounding("\"").takeIf { it.isNotBlank() }
  }

  fun parseJpySwitchScriptResult(rawJsResult: String?): JpySwitchActionResult {
    return when (decodeJsString(rawJsResult)?.trim()?.lowercase(Locale.US)) {
      "clicked" -> JpySwitchActionResult.CLICKED
      "already-jpy" -> JpySwitchActionResult.ALREADY_JPY
      "hlj-dropdown-opened" -> JpySwitchActionResult.HLJ_DROPDOWN_OPENED
      else -> JpySwitchActionResult.NOT_FOUND
    }
  }

  fun parseStructuredSnapshot(rawJsResult: String?): WebViewExtractedSnapshot? {
    val decoded = decodeJsString(rawJsResult) ?: return null
    val json = runCatching { JSONObject(decoded) }.getOrNull() ?: return null
    return WebViewExtractedSnapshot(
      url = json.optString("url", "").trim(),
      title = json.optString("title", "").trim(),
      priceText = json.optString("priceText", "").trim(),
      currencyText = json.optString("currencyText", "").trim().uppercase(Locale.US),
      releaseDateText = json.optString("releaseDateText", "").trim(),
      storeStatusText = json.optString("storeStatusText", "").trim(),
      imageUrl = json.optString("imageUrl", "").trim(),
      metaPrice = json.optString("metaPrice", "").trim(),
      metaCurrency = json.optString("metaCurrency", "").trim().uppercase(Locale.US),
      selectedCurrency = json.optString("selectedCurrency", "").trim().uppercase(Locale.US),
      hasProductContent = json.optBoolean("hasProductContent", false),
      hasDarkOverlay = json.optBoolean("hasDarkOverlay", false)
    )
  }

  fun parseUsePagePayload(rawJsResult: String?): Pair<WebViewExtractedSnapshot?, String?> {
    val decoded = decodeJsString(rawJsResult) ?: return null to null
    val json = runCatching { JSONObject(decoded) }.getOrNull() ?: return null to decoded
    val snapRaw = json.optString("snapshotRaw", "").takeIf { it.isNotBlank() }
    val snap = snapRaw?.let { parseStructuredSnapshot(it) }
    val html = json.optString("html", "").takeIf { it.isNotBlank() }
    return snap to html
  }

  fun resolveProbeFromSnapshot(
    snapshot: WebViewExtractedSnapshot,
    isJpyLockedStore: Boolean
  ): WebViewPageProbeResult {
    val visCurr = WishlistLinkImporter.normalizeCurrencyCode(
      snapshot.currencyText.ifBlank { snapshot.selectedCurrency }
    )
    val visPrice = snapshot.priceText.takeIf { it.isNotBlank() }?.let { raw ->
      WishlistLinkImporter.extractPriceFromVisibleText(raw, expectedCurrency = visCurr)
        ?: WishlistLinkImporter.parseLocalizedPrice(raw, expectedCurrency = visCurr)?.let { p -> p to visCurr }
    }
    val metaCurr = WishlistLinkImporter.normalizeCurrencyCode(snapshot.metaCurrency)
    val metaPriceParsed = snapshot.metaPrice.takeIf { it.isNotBlank() }?.let { raw ->
      WishlistLinkImporter.parseLocalizedPrice(raw, expectedCurrency = metaCurr)?.let { p -> p to metaCurr }
    }

    // Regla de conflicto: visible manda sobre meta vieja; jamás mezclar monto y moneda de fuentes distintas
    val (effectivePriceDisplay, effectiveCurr) = when {
      visPrice != null -> {
        val resolvedVisCurr = visPrice.second ?: visCurr
        snapshot.priceText.ifBlank { null } to resolvedVisCurr
      }
      metaPriceParsed != null && metaCurr != null -> {
        snapshot.metaPrice.ifBlank { null } to metaCurr
      }
      else -> {
        snapshot.priceText.ifBlank { null } to (visCurr ?: metaCurr)
      }
    }

    val isJpy = effectiveCurr == "JPY" || (
      effectivePriceDisplay != null && (effectivePriceDisplay.contains('¥') || effectivePriceDisplay.contains("JPY", ignoreCase = true))
      )
    val parsedRelease = snapshot.releaseDateText.takeIf { it.isNotBlank() }?.let {
      WishlistLinkImporter.parseReleaseDate(it)
    }

    val chipText = when {
      isJpy && effectivePriceDisplay != null -> {
        val clean = if (effectivePriceDisplay.contains("JPY", ignoreCase = true)) {
          effectivePriceDisplay
        } else {
          "$effectivePriceDisplay JPY"
        }
        "Detectado: $clean"
      }
      isJpy -> "Moneda detectada: JPY"
      effectiveCurr != null && effectivePriceDisplay != null -> {
        if (isJpyLockedStore) "Detectado: $effectivePriceDisplay $effectiveCurr (no es JPY)"
        else "Detectado: $effectivePriceDisplay $effectiveCurr"
      }
      effectiveCurr != null -> {
        if (isJpyLockedStore) "Moneda detectada: $effectiveCurr (no es JPY)"
        else "Moneda detectada: $effectiveCurr"
      }
      else -> null
    }
    return WebViewPageProbeResult(
      hasProductContent = snapshot.hasProductContent || snapshot.title.isNotBlank() || effectivePriceDisplay != null,
      detectedCurrency = effectiveCurr,
      detectedPriceDisplay = effectivePriceDisplay,
      detectedDateDisplay = parsedRelease?.isoDate ?: snapshot.releaseDateText.takeIf { it.isNotBlank() },
      formattedChipText = chipText,
      isJpyDetected = isJpy,
      hasDarkOverlay = snapshot.hasDarkOverlay,
      snapshot = snapshot
    )
  }

  fun parsePageProbeResult(
    rawJsResult: String?,
    isJpyLockedStore: Boolean
  ): WebViewPageProbeResult {
    val snapshot = parseStructuredSnapshot(rawJsResult)
      ?: return WebViewPageProbeResult(false, null, null, null, null, false, false, null)
    return resolveProbeFromSnapshot(snapshot, isJpyLockedStore)
  }
  fun buildLivePhaseDiagnostic(
    directFetchPhaseCode: String?,
    isPageLoading: Boolean,
    hasMainFrameError: Boolean,
    mainFrameErrorMessage: String?,
    modeLabel: String,
    probeResult: WebViewPageProbeResult?,
    isSwitchingJpy: Boolean,
    isCapturing: Boolean,
    isJpyLockedStore: Boolean,
    usePageEnabled: Boolean
  ): String {
    val directPrefix = directFetchPhaseCode?.takeIf { it.isNotBlank() }
      ?.let { "Lectura directa falló ($it) → " }
      .orEmpty()

    return when {
      hasMainFrameError ->
        "${directPrefix}Error en navegador → ${mainFrameErrorMessage ?: "Sin conexión"} → Reintentar"
      isPageLoading && probeResult == null ->
        "${directPrefix}Cargando ($modeLabel)..."
      else -> {
        val detectedPart = formatDetectedDiagnosticSegment(probeResult)
        val readyText = when {
          isCapturing -> "Capturando datos"
          isSwitchingJpy -> "Cambiando moneda"
          probeResult?.detectedPriceDisplay == null -> "Lectura de precio pendiente"
          isJpyLockedStore && probeResult.isJpyDetected != true ->
            "Moneda sigue en ${probeResult.detectedCurrency ?: "otra divisa"}"
          usePageEnabled -> "Listo para capturar"
          else -> "Esperando datos"
        }
        "${directPrefix}Navegador listo ($modeLabel) → $detectedPart → $readyText"
      }
    }
  }

  fun buildPostCaptureDiagnostic(
    directFetchPhaseCode: String?,
    price: Double?,
    currency: String,
    releaseDate: String,
    isReady: Boolean,
    reviewReason: String?
  ): String {
    val directPrefix = directFetchPhaseCode?.takeIf { it.isNotBlank() }
      ?.let { "Lectura directa falló ($it) → " }
      .orEmpty()
    val formattedPrice = if (price != null && price > 0.0) {
      val cleanCurr = currency.trim().uppercase(Locale.US)
      if (cleanCurr == "JPY") {
        "¥${"%,d".format(Locale.US, price.toLong())} JPY"
      } else {
        "${"%.2f".format(Locale.US, price)} $cleanCurr".trim()
      }
    } else {
      null
    }
    val dateDisplay = releaseDate.trim().takeIf { it.isNotBlank() }?.replace('-', '/')
    val detectedPart = when {
      formattedPrice != null && dateDisplay != null -> "Detectado $formattedPrice · $dateDisplay"
      formattedPrice != null -> "Detectado $formattedPrice"
      dateDisplay != null -> "Detectado · $dateDisplay"
      else -> "Sin precio detectado"
    }
    val tail = if (isReady) {
      "Borrador listo"
    } else {
      val reasonShort = reviewReason?.takeIf { it.isNotBlank() } ?: "Revisar datos"
      "En revisión ($reasonShort)"
    }
    return "${directPrefix}Navegador listo → $detectedPart → $tail"
  }

  private fun formatDetectedDiagnosticSegment(probeResult: WebViewPageProbeResult?): String {
    val rawPrice = probeResult?.detectedPriceDisplay?.trim()?.takeIf { it.isNotBlank() }
    val curr = probeResult?.detectedCurrency?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotBlank() }
    val pricePart = when {
      rawPrice != null && curr != null && !rawPrice.contains(curr, ignoreCase = true) -> "$rawPrice $curr"
      rawPrice != null -> rawPrice
      curr != null -> "Moneda $curr (sin precio)"
      else -> "sin precio"
    }
    val datePart = probeResult?.detectedDateDisplay?.trim()?.takeIf { it.isNotBlank() }?.replace('-', '/')
    return if (datePart != null) {
      "Detectado $pricePart · $datePart"
    } else {
      "Detectado $pricePart"
    }
  }

  fun isProbeCompleteForAutoCapture(
    probe: WebViewPageProbeResult?,
    isJpyLockedStore: Boolean
  ): Boolean {
    if (probe == null) return false
    val title = probe.snapshot?.title?.trim().orEmpty()
    if (title.isBlank()) return false
    val curr = probe.detectedCurrency?.trim()?.uppercase(Locale.US).orEmpty()
    if (!WishlistCurrency.isValid(curr)) return false
    if (isJpyLockedStore && (curr != "JPY" || !probe.isJpyDetected)) return false
    val rawPrice = probe.detectedPriceDisplay?.trim().orEmpty()
    if (rawPrice.isBlank()) return false
    val numericPrice = WishlistLinkImporter.extractPriceFromVisibleText(rawPrice, expectedCurrency = curr)?.first
      ?: WishlistLinkImporter.parseLocalizedPrice(rawPrice, expectedCurrency = curr)
      ?: 0.0
    return numericPrice > 0.0
  }

  fun autoCaptureSignature(
    probe: WebViewPageProbeResult?,
    isJpyLockedStore: Boolean
  ): String? {
    if (!isProbeCompleteForAutoCapture(probe, isJpyLockedStore)) return null
    val p = probe!!
    val snap = p.snapshot
    return listOf(
      snap?.title?.trim().orEmpty(),
      p.detectedPriceDisplay?.trim().orEmpty(),
      p.detectedCurrency?.trim()?.uppercase(Locale.US).orEmpty(),
      p.detectedDateDisplay?.trim().orEmpty(),
      snap?.imageUrl?.trim().orEmpty()
    ).joinToString("|")
  }

  fun buildCaptureSummary(
    title: String,
    price: Double?,
    currency: String,
    releaseDate: String,
    imageUrl: String?
  ): String {
    val cleanTitle = title.trim().let {
      if (it.length > 42) it.take(41).trimEnd() + "…" else it
    }.ifBlank { "Producto" }
    val cleanCurr = currency.trim().uppercase(Locale.US)
    val parts = mutableListOf(cleanTitle)
    if (price != null && price > 0.0 && cleanCurr.isNotBlank()) {
      val priceFmt = if (cleanCurr == "JPY") {
        "¥${"%,d".format(Locale.US, price.toLong())} JPY"
      } else {
        "${"%.2f".format(Locale.US, price)} $cleanCurr"
      }
      parts.add(priceFmt)
    }
    val dateFmt = releaseDate.trim().takeIf { it.isNotBlank() }?.replace('-', '/')
    if (dateFmt != null) {
      parts.add(dateFmt)
    }
    if (!imageUrl.isNullOrBlank()) {
      parts.add("imagen ✓")
    }
    return "Capturado: ${parts.joinToString(" · ")}"
  }
}

enum class StoreWebViewMode {
  DESKTOP,
  MOBILE
}

enum class DirectFetchFallbackMode {
  ASK_ME,
  AUTO_BROWSER,
  DIRECT_ONLY
}

interface ImportFallbackModePrefs {
  fun getFallbackMode(): DirectFetchFallbackMode
  fun saveFallbackMode(mode: DirectFetchFallbackMode)
  fun isAutoCaptureOnDetectEnabled(): Boolean = true
  fun saveAutoCaptureOnDetectEnabled(enabled: Boolean) {}
}

class InMemoryImportFallbackModePrefs : ImportFallbackModePrefs {
  @Volatile
  private var explicitMode: DirectFetchFallbackMode? = null
  @Volatile
  private var autoCaptureEnabled: Boolean = true

  override fun getFallbackMode(): DirectFetchFallbackMode {
    return explicitMode ?: if (autoCaptureEnabled) {
      DirectFetchFallbackMode.AUTO_BROWSER
    } else {
      DirectFetchFallbackMode.ASK_ME
    }
  }

  override fun saveFallbackMode(mode: DirectFetchFallbackMode) {
    this.explicitMode = mode
  }

  override fun isAutoCaptureOnDetectEnabled(): Boolean = autoCaptureEnabled
  override fun saveAutoCaptureOnDetectEnabled(enabled: Boolean) {
    this.autoCaptureEnabled = enabled
  }
}

class SharedPrefsImportFallbackModePrefs(context: Context) : ImportFallbackModePrefs {
  private val prefs = context.applicationContext
    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  override fun getFallbackMode(): DirectFetchFallbackMode {
    val defaultMode = if (isAutoCaptureOnDetectEnabled()) {
      DirectFetchFallbackMode.AUTO_BROWSER
    } else {
      DirectFetchFallbackMode.ASK_ME
    }
    val raw = prefs.getString(KEY_MODE, null) ?: return defaultMode
    return DirectFetchFallbackMode.entries.firstOrNull { it.name == raw }
      ?: defaultMode
  }

  override fun saveFallbackMode(mode: DirectFetchFallbackMode) {
    prefs.edit().putString(KEY_MODE, mode.name).apply()
  }

  override fun isAutoCaptureOnDetectEnabled(): Boolean =
    prefs.getBoolean(KEY_AUTO_CAPTURE, true)

  override fun saveAutoCaptureOnDetectEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_AUTO_CAPTURE, enabled).apply()
  }

  companion object {
    const val PREFS_NAME = "flujocontrol_import_fallback_prefs"
    const val KEY_MODE = "direct_fetch_fallback_mode"
    const val KEY_AUTO_CAPTURE = "auto_capture_on_detect"
  }
}

enum class JpySwitchActionResult {
  CLICKED,
  ALREADY_JPY,
  HLJ_DROPDOWN_OPENED,
  NOT_FOUND
}

data class WebViewExtractedSnapshot(
  val url: String = "",
  val title: String = "",
  val priceText: String = "",
  val currencyText: String = "",
  val releaseDateText: String = "",
  val storeStatusText: String = "",
  val imageUrl: String = "",
  val metaPrice: String = "",
  val metaCurrency: String = "",
  val selectedCurrency: String = "",
  val hasProductContent: Boolean = false,
  val hasDarkOverlay: Boolean = false,
  val captureRetryAttempted: Boolean = false
)

data class WebViewPageProbeResult(
  val hasProductContent: Boolean,
  val detectedCurrency: String?,
  val detectedPriceDisplay: String?,
  val detectedDateDisplay: String? = null,
  val formattedChipText: String?,
  val isJpyDetected: Boolean,
  val hasDarkOverlay: Boolean = false,
  val snapshot: WebViewExtractedSnapshot? = null
)

interface StoreWebViewViewModePrefs {
  fun getViewMode(domainKey: String): StoreWebViewMode?
  fun saveViewMode(domainKey: String, mode: StoreWebViewMode)
  fun clearViewMode(domainKey: String)
}

class InMemoryStoreWebViewViewModePrefs : StoreWebViewViewModePrefs {
  private val modes = ConcurrentHashMap<String, StoreWebViewMode>()

  override fun getViewMode(domainKey: String): StoreWebViewMode? {
    val base = StoreWebViewPolicy.extractRegistrableDomain(domainKey)
    return if (base.isBlank()) null else modes[base]
  }

  override fun saveViewMode(domainKey: String, mode: StoreWebViewMode) {
    val base = StoreWebViewPolicy.extractRegistrableDomain(domainKey)
    if (base.isNotBlank()) modes[base] = mode
  }

  override fun clearViewMode(domainKey: String) {
    val base = StoreWebViewPolicy.extractRegistrableDomain(domainKey)
    if (base.isNotBlank()) modes.remove(base)
  }
}

class SharedPrefsStoreWebViewViewModePrefs(context: Context) : StoreWebViewViewModePrefs {
  private val prefs = context.applicationContext
    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  override fun getViewMode(domainKey: String): StoreWebViewMode? {
    val base = StoreWebViewPolicy.extractRegistrableDomain(domainKey)
    if (base.isBlank()) return null
    val raw = prefs.getString(base, null) ?: return null
    return StoreWebViewMode.entries.firstOrNull { it.name == raw }
  }

  override fun saveViewMode(domainKey: String, mode: StoreWebViewMode) {
    val base = StoreWebViewPolicy.extractRegistrableDomain(domainKey)
    if (base.isNotBlank()) {
      prefs.edit().putString(base, mode.name).apply()
    }
  }

  override fun clearViewMode(domainKey: String) {
    val base = StoreWebViewPolicy.extractRegistrableDomain(domainKey)
    if (base.isNotBlank()) {
      prefs.edit().remove(base).apply()
    }
  }

  companion object {
    const val PREFS_NAME = "flujocontrol_store_webview_mode_prefs"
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
