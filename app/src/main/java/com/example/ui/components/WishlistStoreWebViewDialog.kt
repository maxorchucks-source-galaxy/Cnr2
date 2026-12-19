package com.example.ui.components

import android.annotation.SuppressLint
import android.net.http.SslError
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CurrencyYen
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.example.data.security.AppLogger
import com.example.domain.JpySwitchActionResult
import com.example.domain.StoreParserRules
import com.example.domain.StoreWebViewMode
import com.example.domain.StoreWebViewPolicy
import com.example.domain.WebViewExtractedSnapshot
import com.example.domain.WebViewPageProbeResult
import com.example.domain.WishlistLinkImporter
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import java.net.URI
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Cookie
import org.json.JSONTokener

internal fun decodeEvaluateJavascriptHtml(rawJsResult: String?): String? {
  val trimmed = rawJsResult?.trim().orEmpty()
  if (trimmed.isEmpty() || trimmed == "null") return null
  val decoded = runCatching {
    when (val parsed = JSONTokener(trimmed).nextValue()) {
      is String -> parsed
      else -> null
    }
  }.getOrNull() ?: return null
  if (decoded.isBlank()) return null
  return if (decoded.length > WishlistLinkImporter.MAX_HTML_BYTES) {
    decoded.substring(0, WishlistLinkImporter.MAX_HTML_BYTES)
  } else {
    decoded
  }
}

private suspend fun WebView.evaluateJsSuspend(script: String): String? =
  suspendCancellableCoroutine { cont ->
    runCatching {
      evaluateJavascript(script) { result ->
        if (cont.isActive) cont.resume(result)
      }
    }.onFailure {
      if (cont.isActive) cont.resume(null)
    }
  }

private fun applyWebViewDisplayMode(
  webView: WebView,
  mode: StoreWebViewMode,
  defaultMobileUserAgent: String,
  viewportWidthPx: Int
) {
  webView.settings.apply {
    textZoom = 100
    useWideViewPort = true
    loadWithOverviewMode = true
    setSupportZoom(true)
    builtInZoomControls = true
    displayZoomControls = false
    userAgentString = if (mode == StoreWebViewMode.DESKTOP) {
      StoreWebViewPolicy.DESKTOP_USER_AGENT
    } else {
      defaultMobileUserAgent.ifBlank { null }
    }
  }
  if (mode == StoreWebViewMode.DESKTOP) {
    webView.setInitialScale(
      StoreWebViewPolicy.computeDesktopInitialScalePercent(viewportWidthPx)
    )
  } else {
    webView.setInitialScale(0)
  }
}

private fun expireCookiesForStoreDomain(pageUrl: String) {
  runCatching {
    val cm = CookieManager.getInstance()
    val rawHeader = cm.getCookie(pageUrl).orEmpty()
    val uri = URI(pageUrl.trim())
    val host = uri.host.orEmpty()
    val baseDomain = StoreWebViewPolicy.extractRegistrableDomain(host)
    rawHeader.split(';')
      .mapNotNull { pair ->
        val eq = pair.indexOf('=')
        if (eq > 0) pair.substring(0, eq).trim() else null
      }
      .forEach { name ->
        if (name.isNotBlank()) {
          cm.setCookie(pageUrl, "$name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/")
          if (baseDomain.isNotBlank()) {
            cm.setCookie(
              "https://$baseDomain/",
              "$name=; Domain=.$baseDomain; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/"
            )
          }
        }
      }
    cm.flush()
  }
}

private fun snapshotNeedsExtractionRetry(
  snapshot: WebViewExtractedSnapshot?,
  isJpyLockedStore: Boolean,
  draftType: String
): Boolean {
  if (snapshot == null) return true
  val probe = StoreWebViewPolicy.resolveProbeFromSnapshot(snapshot, isJpyLockedStore)
  val missingTitle = snapshot.title.isBlank()
  val missingPrice = probe.detectedPriceDisplay.isNullOrBlank()
  val missingOrWrongCurrency = isJpyLockedStore && !probe.isJpyDetected
  val missingDateForPreorder = draftType == "PREORDER" && probe.detectedDateDisplay.isNullOrBlank()
  return missingTitle || missingPrice || missingOrWrongCurrency || missingDateForPreorder
}

private fun buildMinimalHtmlFromSnapshot(snapshot: WebViewExtractedSnapshot): String {
  val escTitle = android.text.TextUtils.htmlEncode(snapshot.title)
  val escImg = android.text.TextUtils.htmlEncode(snapshot.imageUrl)
  val escPrice = android.text.TextUtils.htmlEncode(snapshot.priceText)
  val escDate = android.text.TextUtils.htmlEncode(snapshot.releaseDateText)
  return """
    <!doctype html><html><head>
    <meta property="og:title" content="$escTitle" />
    <meta property="og:image" content="$escImg" />
    </head><body>
    <h1>$escTitle</h1>
    <span id="our_price_display">$escPrice</span>
    <div class="preorder_date_box">$escDate</div>
    </body></html>
  """.trimIndent()
}

@OptIn(ExperimentalLayoutApi::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WishlistStoreWebViewDialog(
  initialUrl: String,
  draftTitle: String,
  draftId: String = "",
  draftCurrency: String? = null,
  draftType: String = "PREORDER",
  directFetchPhaseCode: String? = null,
  autoCaptureOnDetect: Boolean = true,
  autoCaptureStabilityDelayMs: Long = 500L,
  autoCaptureCountdownMs: Long = 2_000L,
  queuePosition: Int = 0,
  queueTotal: Int = 0,
  onSkipQueueItem: (() -> Unit)? = null,
  onCancelQueue: (() -> Unit)? = null,
  onSyncCurrencyCookies: (pageUrl: String, cookieHeader: String?) -> Unit = { _, _ -> },
  initialViewMode: StoreWebViewMode = StoreWebViewPolicy.resolveDefaultViewMode(
    pageUrl = initialUrl,
    draftCurrency = draftCurrency,
    savedMode = null
  ),
  onViewModeChanged: (pageUrl: String, newMode: StoreWebViewMode) -> Unit = { _, _ -> },
  onForgetStoreCurrency: (pageUrl: String) -> Unit = {},
  initialCurrencyCookies: List<Cookie> = emptyList(),
  bottomSystemInset: Dp? = null,
  topSystemInset: Dp? = null,
  startSystemInset: Dp? = null,
  endSystemInset: Dp? = null,
  testHtmlProvider: (() -> Triple<String, String, String?>)? = null,
  testJpySwitchExecutor: ((currentMode: StoreWebViewMode) -> JpySwitchActionResult)? = null,
  testPageProbeOverride: (() -> WebViewPageProbeResult)? = null,
  testSnapshotProvider: (() -> Pair<WebViewExtractedSnapshot?, String>)? = null,
  onDismiss: () -> Unit,
  onUsePageHtml: (finalUrl: String, html: String, cookieHeader: String?) -> Unit = { _, _, _ -> },
  onUsePageData: (
    finalUrl: String,
    html: String,
    cookieHeader: String?,
    extractedSnapshot: WebViewExtractedSnapshot?
  ) -> Unit = { finalUrl, html, cookieHeader, _ ->
    onUsePageHtml(finalUrl, html, cookieHeader)
  }
) {
  val coroutineScope = rememberCoroutineScope()
  val clipboardManager = LocalClipboardManager.current
  val normalizedRootUrl = remember(initialUrl) {
    StoreWebViewPolicy.normalizeInitialWebViewUrl(initialUrl)
  }
  val isJpyLockedStore = remember(initialUrl) {
    StoreParserRules.findRuleForUrl(initialUrl)?.forceJpy == true
  }

  var currentUrl by remember(normalizedRootUrl) {
    mutableStateOf(normalizedRootUrl ?: initialUrl)
  }
  var viewMode by remember(normalizedRootUrl, initialViewMode) {
    mutableStateOf(initialViewMode)
  }
  var pageProgress by remember { mutableIntStateOf(0) }
  var isPageLoading by remember(normalizedRootUrl) {
    mutableStateOf(normalizedRootUrl != null && testHtmlProvider == null)
  }
  var loadAttemptToken by remember { mutableIntStateOf(0) }
  var loadTimedOut by remember { mutableStateOf(false) }
  var hasProductContent by remember(normalizedRootUrl) {
    mutableStateOf(testHtmlProvider != null)
  }
  var isExtractingHtml by remember { mutableStateOf(false) }
  var isSwitchingJpy by remember { mutableStateOf(false) }
  var navNotice by remember { mutableStateOf<String?>(null) }
  var switchFeedback by remember { mutableStateOf<String?>(null) }
  var probeResult by remember { mutableStateOf<WebViewPageProbeResult?>(null) }
  var hasDarkOverlay by remember { mutableStateOf(false) }
  var hasMainFrameError by remember { mutableStateOf(false) }
  var mainFrameErrorMessage by remember { mutableStateOf<String?>(null) }
  var canWebViewGoBack by remember { mutableStateOf(false) }
  var canWebViewGoForward by remember { mutableStateOf(false) }
  var showOverflowMenu by remember { mutableStateOf(false) }
  var defaultMobileUserAgent by remember { mutableStateOf("") }
  var webViewRef by remember { mutableStateOf<WebView?>(null) }
  var autoCaptureCancelledForDraft by remember(draftId, normalizedRootUrl) { mutableStateOf(false) }
  var isAutoCaptureCountdownActive by remember(draftId, normalizedRootUrl) { mutableStateOf(false) }
  var autoCaptureRemainingSeconds by remember(draftId, normalizedRootUrl) { mutableIntStateOf(2) }
  var pageLoadStartMs by remember { mutableLongStateOf(0L) }
  var consoleLogCount by remember(draftId, normalizedRootUrl) { mutableIntStateOf(0) }
  var lastLoggedProgressMilestone by remember(draftId, normalizedRootUrl) { mutableIntStateOf(0) }

  LaunchedEffect(normalizedRootUrl, draftId) {
    AppLogger.i(
      "StoreWebView",
      "open url=${AppLogger.sanitizeUrlForLog(normalizedRootUrl ?: initialUrl)} mode=$viewMode autoCapture=$autoCaptureOnDetect prevPhase=${directFetchPhaseCode ?: "NONE"}"
    )
  }

  val domainLabel = remember(currentUrl) {
    runCatching {
      URI(currentUrl.trim()).host?.removePrefix("www.")
    }.getOrNull().orEmpty().ifBlank { currentUrl }
  }

  suspend fun performPageCapture(isAutoTriggered: Boolean) {
    if (isExtractingHtml || normalizedRootUrl == null || hasMainFrameError) return
    val captureStartMs = System.currentTimeMillis()
    isAutoCaptureCountdownActive = false
    if (testSnapshotProvider != null) {
      isExtractingHtml = true
      navNotice = null
      try {
        var (snap, html) = testSnapshotProvider.invoke()
        if (!isAutoTriggered && snapshotNeedsExtractionRetry(snap, isJpyLockedStore, draftType)) {
          delay(120L)
          val (snap2, html2) = testSnapshotProvider.invoke()
          if (html2.isNotBlank()) html = html2
          snap = (snap2 ?: snap)?.copy(captureRetryAttempted = true)
        }
        val targetUrl = snap?.url?.takeIf { it.isNotBlank() } ?: currentUrl
        val ms = System.currentTimeMillis() - captureStartMs
        AppLogger.i(
          "StoreWebView",
          "capture_done auto=$isAutoTriggered url=${AppLogger.sanitizeUrlForLog(targetUrl)} ms=$ms curr=${snap?.currencyText?.ifBlank { "-" } ?: "-"} hasTitle=${!snap?.title.isNullOrBlank()} hasDate=${!snap?.releaseDateText.isNullOrBlank()} hasImg=${!snap?.imageUrl.isNullOrBlank()}"
        )
        onUsePageData(targetUrl, html, null, snap)
      } finally {
        isExtractingHtml = false
      }
      return
    }
    if (testHtmlProvider != null) {
      val (finalUrl, html, cookieHeader) = testHtmlProvider.invoke()
      val ms = System.currentTimeMillis() - captureStartMs
      AppLogger.i(
        "StoreWebView",
        "capture_done auto=$isAutoTriggered url=${AppLogger.sanitizeUrlForLog(finalUrl)} ms=$ms htmlBytes=${html.length}"
      )
      onUsePageData(finalUrl, html, cookieHeader, probeResult?.snapshot)
      return
    }
    val overrideSnap = probeResult?.snapshot
    if (testPageProbeOverride != null && overrideSnap != null) {
      val targetUrl = overrideSnap.url.takeIf { it.isNotBlank() } ?: currentUrl
      val ms = System.currentTimeMillis() - captureStartMs
      AppLogger.i(
        "StoreWebView",
        "capture_done auto=$isAutoTriggered url=${AppLogger.sanitizeUrlForLog(targetUrl)} ms=$ms curr=${overrideSnap.currencyText.ifBlank { "-" }} hasTitle=${overrideSnap.title.isNotBlank()} hasDate=${overrideSnap.releaseDateText.isNotBlank()}"
      )
      onUsePageData(targetUrl, buildMinimalHtmlFromSnapshot(overrideSnap), null, overrideSnap)
      return
    }
    val view = webViewRef ?: return
    val rootUrl = normalizedRootUrl
    isExtractingHtml = true
    navNotice = null
    try {
      runCatching { CookieManager.getInstance().flush() }
      val rawResult1 = view.evaluateJsSuspend(StoreWebViewPolicy.buildUsePageExtractScript())
      val (snap1, html1) = StoreWebViewPolicy.parseUsePagePayload(rawResult1)
      var finalSnap = snap1
      var finalHtml = html1
      if (finalHtml.isNullOrBlank() || (!isAutoTriggered && snapshotNeedsExtractionRetry(finalSnap, isJpyLockedStore, draftType))) {
        delay(650L)
        val rawResult2 = view.evaluateJsSuspend(StoreWebViewPolicy.buildUsePageExtractScript())
        val (snap2, html2) = StoreWebViewPolicy.parseUsePagePayload(rawResult2)
        if (!html2.isNullOrBlank()) {
          finalHtml = html2
        }
        if (snap2 != null) {
          finalSnap = snap2.copy(captureRetryAttempted = true)
        } else if (finalSnap != null) {
          finalSnap = finalSnap.copy(captureRetryAttempted = true)
        }
      }
      val activeUrl = view.url?.takeIf {
        StoreWebViewPolicy.isSameRegistrableDomainHttps(it, rootUrl)
      } ?: finalSnap?.url?.takeIf {
        StoreWebViewPolicy.isSameRegistrableDomainHttps(it, rootUrl)
      } ?: currentUrl
      if (finalHtml.isNullOrBlank()) {
        AppLogger.w("StoreWebView", "capture_empty_html auto=$isAutoTriggered url=${AppLogger.sanitizeUrlForLog(activeUrl)}")
        navNotice = "Espera a que cargue la página antes de leerla."
      } else {
        val cappedHtml = if (finalHtml.length > WishlistLinkImporter.MAX_HTML_BYTES) {
          finalHtml.substring(0, WishlistLinkImporter.MAX_HTML_BYTES)
        } else {
          finalHtml
        }
        val cookieHeader = runCatching {
          val cm = CookieManager.getInstance()
          cm.flush()
          cm.getCookie(activeUrl)
        }.getOrNull()
        val ms = System.currentTimeMillis() - captureStartMs
        AppLogger.i(
          "StoreWebView",
          "capture_done auto=$isAutoTriggered url=${AppLogger.sanitizeUrlForLog(activeUrl)} ms=$ms htmlBytes=${cappedHtml.length} curr=${finalSnap?.currencyText?.ifBlank { "-" } ?: "-"} hasTitle=${!finalSnap?.title.isNullOrBlank()} hasDate=${!finalSnap?.releaseDateText.isNullOrBlank()} hasImg=${!finalSnap?.imageUrl.isNullOrBlank()}"
        )
        onSyncCurrencyCookies(activeUrl, cookieHeader)
        onUsePageData(activeUrl, cappedHtml, cookieHeader, finalSnap)
      }
    } finally {
      isExtractingHtml = false
    }
  }

  LaunchedEffect(testPageProbeOverride) {
    if (testPageProbeOverride != null) {
      val overrideProbe = testPageProbeOverride.invoke()
      probeResult = overrideProbe
      hasDarkOverlay = overrideProbe.hasDarkOverlay
      if (overrideProbe.hasProductContent) {
        hasProductContent = true
      }
    }
  }

  LaunchedEffect(
    draftId,
    normalizedRootUrl,
    autoCaptureOnDetect,
    autoCaptureCancelledForDraft,
    isPageLoading,
    hasMainFrameError,
    isSwitchingJpy,
    testPageProbeOverride
  ) {
    if (!autoCaptureOnDetect ||
      autoCaptureCancelledForDraft ||
      normalizedRootUrl == null ||
      hasMainFrameError ||
      isSwitchingJpy
    ) {
      isAutoCaptureCountdownActive = false
      return@LaunchedEffect
    }
    val canPollLiveWebView = (testHtmlProvider == null && testSnapshotProvider == null && testPageProbeOverride == null)
    val canPollTestOverride = (testPageProbeOverride != null)
    if (!canPollLiveWebView && !canPollTestOverride) {
      return@LaunchedEffect
    }

    var lastSig = StoreWebViewPolicy.autoCaptureSignature(probeResult, isJpyLockedStore)
    var stableStreak = if (lastSig != null) 1 else 0

    while (true) {
      if (isExtractingHtml || hasMainFrameError || autoCaptureCancelledForDraft || !autoCaptureOnDetect) {
        isAutoCaptureCountdownActive = false
        break
      }
      delay(autoCaptureStabilityDelayMs)
      if (isExtractingHtml || hasMainFrameError || autoCaptureCancelledForDraft || !autoCaptureOnDetect) {
        isAutoCaptureCountdownActive = false
        break
      }

      val latestProbe: WebViewPageProbeResult? = if (canPollTestOverride) {
        testPageProbeOverride?.invoke()?.also { p ->
          probeResult = p
          hasDarkOverlay = p.hasDarkOverlay
          if (p.hasProductContent) hasProductContent = true
        }
      } else {
        val wv = webViewRef
        if (wv != null && !isPageLoading) {
          val raw = wv.evaluateJsSuspend(StoreWebViewPolicy.BUILD_STRUCTURED_EXTRACT_SCRIPT)
          StoreWebViewPolicy.parsePageProbeResult(raw, isJpyLockedStore).also { p ->
            probeResult = p
            hasDarkOverlay = p.hasDarkOverlay
            if (p.hasProductContent) {
              hasProductContent = true
              loadTimedOut = false
            }
          }
        } else {
          probeResult
        }
      }

      val currentSig = StoreWebViewPolicy.autoCaptureSignature(latestProbe, isJpyLockedStore)
      if (currentSig != null) {
        if (currentSig == lastSig) {
          stableStreak++
        } else {
          lastSig = currentSig
          stableStreak = 1
        }
      } else {
        lastSig = null
        stableStreak = 0
        isAutoCaptureCountdownActive = false
      }

      if (stableStreak >= 2 && !isExtractingHtml) {
        isAutoCaptureCountdownActive = true
        AppLogger.i(
          "StoreWebView",
          "autocapture_countdown_start url=${AppLogger.sanitizeUrlForLog(currentUrl)} curr=${latestProbe?.detectedCurrency ?: "-"}"
        )
        val initialSecs = ((autoCaptureCountdownMs + 999L) / 1000L).toInt().coerceAtLeast(1)
        autoCaptureRemainingSeconds = initialSecs
        val stepMs = 200L
        var elapsedMs = 0L
        while (elapsedMs < autoCaptureCountdownMs &&
          !autoCaptureCancelledForDraft &&
          autoCaptureOnDetect &&
          !hasMainFrameError &&
          !isExtractingHtml
        ) {
          delay(stepMs)
          elapsedMs += stepMs
          val rem = ((autoCaptureCountdownMs - elapsedMs + 999L) / 1000L).toInt().coerceAtLeast(0)
          autoCaptureRemainingSeconds = rem
        }
        isAutoCaptureCountdownActive = false
        if (!autoCaptureCancelledForDraft &&
          autoCaptureOnDetect &&
          !hasMainFrameError &&
          !isExtractingHtml &&
          StoreWebViewPolicy.autoCaptureSignature(probeResult, isJpyLockedStore) != null
        ) {
          performPageCapture(isAutoTriggered = true)
          break
        }
      }
    }
  }

  LaunchedEffect(isPageLoading, loadAttemptToken, normalizedRootUrl) {
    if (isPageLoading && testHtmlProvider == null && normalizedRootUrl != null) {
      delay(8_000L)
      if (isPageLoading && !hasProductContent && !hasMainFrameError) {
        loadTimedOut = true
        if (navNotice == null) {
          navNotice = "La página tardó en cargar; revisa que se vea el precio"
        }
      }
    }
  }

  DisposableEffect(Unit) {
    onDispose {
      runCatching {
        val cm = CookieManager.getInstance()
        cm.flush()
        val syncTarget = webViewRef?.url?.takeIf {
          normalizedRootUrl != null && StoreWebViewPolicy.isSameRegistrableDomainHttps(it, normalizedRootUrl)
        } ?: currentUrl
        val rawCookies = cm.getCookie(syncTarget)
        if (!rawCookies.isNullOrBlank()) {
          onSyncCurrencyCookies(syncTarget, rawCookies)
        }
      }
      runCatching {
        webViewRef?.apply {
          stopLoading()
          loadUrl("about:blank")
          clearHistory()
          destroy()
        }
      }
      webViewRef = null
    }
  }

  val closeStoreOverlay: () -> Unit = {
    val wv = webViewRef
    if (wv != null) {
      coroutineScope.launch {
        wv.evaluateJsSuspend(StoreWebViewPolicy.BUILD_CLOSE_OVERLAY_SCRIPT)
        delay(220L)
        val reProbeRaw = wv.evaluateJsSuspend(StoreWebViewPolicy.BUILD_STRUCTURED_EXTRACT_SCRIPT)
        val reParsed = StoreWebViewPolicy.parsePageProbeResult(reProbeRaw, isJpyLockedStore)
        probeResult = reParsed
        hasDarkOverlay = reParsed.hasDarkOverlay
      }
    } else {
      hasDarkOverlay = false
    }
  }

  val handleBackNavigation: () -> Unit = {
    val wv = webViewRef
    when {
      hasDarkOverlay -> closeStoreOverlay()
      wv != null && wv.canGoBack() -> wv.goBack()
      else -> onDismiss()
    }
  }

  val reloadCurrentPage: () -> Unit = {
    hasMainFrameError = false
    mainFrameErrorMessage = null
    navNotice = null
    loadTimedOut = false
    hasDarkOverlay = false
    hasProductContent = testHtmlProvider != null
    isPageLoading = normalizedRootUrl != null && testHtmlProvider == null
    loadAttemptToken++
    val wv = webViewRef
    if (wv != null) {
      val target = wv.url?.takeIf {
        normalizedRootUrl != null && StoreWebViewPolicy.isSameRegistrableDomainHttps(it, normalizedRootUrl)
      } ?: currentUrl
      runCatching { CookieManager.getInstance().flush() }
      wv.loadUrl(target)
    }
  }

  val forgetCurrencyAndReload: () -> Unit = {
    showOverflowMenu = false
    expireCookiesForStoreDomain(currentUrl)
    onForgetStoreCurrency(currentUrl)
    probeResult = null
    switchFeedback = null
    navNotice = "Moneda de esta tienda olvidada; recargando..."
    reloadCurrentPage()
  }

  val triggerJpySwitch: () -> Unit = {
    if (!isSwitchingJpy && !isExtractingHtml && normalizedRootUrl != null && !hasMainFrameError) {
      if (testJpySwitchExecutor != null) {
        val action = testJpySwitchExecutor.invoke(viewMode)
        when (action) {
          JpySwitchActionResult.ALREADY_JPY -> {
            switchFeedback = "Ya está en JPY"
            if (testPageProbeOverride != null) {
              val p = testPageProbeOverride.invoke()
              probeResult = p
              hasDarkOverlay = p.hasDarkOverlay
            }
          }
          JpySwitchActionResult.NOT_FOUND -> {
            switchFeedback = "No encontré el selector; cámbialo en la página o usa vista Escritorio"
          }
          JpySwitchActionResult.CLICKED,
          JpySwitchActionResult.HLJ_DROPDOWN_OPENED -> {
            switchFeedback = null
            if (testPageProbeOverride != null) {
              val p = testPageProbeOverride.invoke()
              probeResult = p
              hasDarkOverlay = p.hasDarkOverlay
            }
          }
        }
      } else {
        val wv = webViewRef
        if (wv != null) {
          coroutineScope.launch {
            isSwitchingJpy = true
            switchFeedback = "Buscando selector de JPY..."
            try {
              var result = StoreWebViewPolicy.parseJpySwitchScriptResult(
                wv.evaluateJsSuspend(StoreWebViewPolicy.BUILD_JPY_SWITCH_CLICK_SCRIPT)
              )
              if (result == JpySwitchActionResult.HLJ_DROPDOWN_OPENED) {
                var resolved = JpySwitchActionResult.NOT_FOUND
                for (attempt in 0 until 3) {
                  delay(650L)
                  val attemptRes = StoreWebViewPolicy.parseJpySwitchScriptResult(
                    wv.evaluateJsSuspend(StoreWebViewPolicy.FIND_HLJ_JPY_OPTION_SCRIPT)
                  )
                  if (attemptRes == JpySwitchActionResult.CLICKED ||
                    attemptRes == JpySwitchActionResult.ALREADY_JPY
                  ) {
                    resolved = attemptRes
                    break
                  }
                }
                result = resolved
              }

              when (result) {
                JpySwitchActionResult.ALREADY_JPY -> {
                  switchFeedback = "Ya está en JPY"
                  val probeRaw = wv.evaluateJsSuspend(StoreWebViewPolicy.BUILD_STRUCTURED_EXTRACT_SCRIPT)
                  val parsed = StoreWebViewPolicy.parsePageProbeResult(probeRaw, isJpyLockedStore)
                  probeResult = parsed
                  hasDarkOverlay = parsed.hasDarkOverlay
                }
                JpySwitchActionResult.NOT_FOUND -> {
                  switchFeedback = "No encontré el selector; cámbialo en la página o usa vista Escritorio"
                }
                JpySwitchActionResult.CLICKED,
                JpySwitchActionResult.HLJ_DROPDOWN_OPENED -> {
                  switchFeedback = "Cambiando a JPY..."
                  runCatching { CookieManager.getInstance().flush() }
                  var latestProbe: WebViewPageProbeResult? = null
                  for (poll in 0 until 10) {
                    delay(500L)
                    val probeRaw = wv.evaluateJsSuspend(StoreWebViewPolicy.BUILD_STRUCTURED_EXTRACT_SCRIPT)
                    val parsedProbe = StoreWebViewPolicy.parsePageProbeResult(probeRaw, isJpyLockedStore)
                    latestProbe = parsedProbe
                    probeResult = parsedProbe
                    hasDarkOverlay = parsedProbe.hasDarkOverlay
                    if (parsedProbe.hasProductContent) {
                      hasProductContent = true
                    }
                    if (parsedProbe.isJpyDetected) {
                      runCatching { CookieManager.getInstance().flush() }
                      break
                    }
                  }
                  switchFeedback = if (latestProbe?.isJpyDetected == true) {
                    null
                  } else {
                    "Revisa en la página que el precio ya aparezca en ¥ JPY"
                  }
                }
              }
            } finally {
              isSwitchingJpy = false
            }
          }
        }
      }
    }
  }

  val modeLabel = if (viewMode == StoreWebViewMode.DESKTOP) "Escritorio" else "Móvil"
  val usePageEnabled = normalizedRootUrl != null &&
    !isExtractingHtml &&
    !hasMainFrameError &&
    (testHtmlProvider != null || testSnapshotProvider != null || hasProductContent || loadTimedOut)

  val phaseDiagnosticLine = remember(
    directFetchPhaseCode,
    isPageLoading,
    hasMainFrameError,
    mainFrameErrorMessage,
    modeLabel,
    probeResult,
    isSwitchingJpy,
    isExtractingHtml,
    isJpyLockedStore,
    usePageEnabled
  ) {
    StoreWebViewPolicy.buildLivePhaseDiagnostic(
      directFetchPhaseCode = directFetchPhaseCode,
      isPageLoading = isPageLoading,
      hasMainFrameError = hasMainFrameError,
      mainFrameErrorMessage = mainFrameErrorMessage,
      modeLabel = modeLabel,
      probeResult = probeResult,
      isSwitchingJpy = isSwitchingJpy,
      isCapturing = isExtractingHtml,
      isJpyLockedStore = isJpyLockedStore,
      usePageEnabled = usePageEnabled
    )
  }

  val safeInsets = rememberActivityImporterSafeInsets(
    explicitBottomSystemInset = bottomSystemInset,
    explicitTopSystemInset = topSystemInset,
    explicitStartSystemInset = startSystemInset,
    explicitEndSystemInset = endSystemInset,
    viaLabel = "A_ACTIVITY_OVERLAY"
  )
  val safeStart = safeInsets.start
  val safeEnd = safeInsets.end
  val safeTop = safeInsets.top
  val footerBottomPadding = safeInsets.footerBottomPadding

  LaunchedEffect(normalizedRootUrl, draftId, safeInsets.footerBottomPadding.value.toInt(), safeInsets.source) {
    AppLogger.i(
      "ImportInsets",
      "screen=STORE_WEBVIEW via=A_ACTIVITY_OVERLAY insetSource=${safeInsets.source} measuredBottomDp=${safeInsets.measuredBottom.value.toInt()} fallbackResDp=${safeInsets.fallbackBottom.value.toInt()} appliedBottomDp=${safeInsets.footerBottomPadding.value.toInt()} topDp=${safeInsets.top.value.toInt()}"
    )
  }

  BackHandler(enabled = true, onBack = handleBackNavigation)

  Box(
    modifier = Modifier
      .fillMaxSize()
      .zIndex(110f)
      .testTag("store_webview_overlay_root")
  ) {
    // Scrim separado para consumir toques al fondo sin fusionar la semántica de los hijos.
    Box(
      modifier = Modifier
        .matchParentSize()
        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f))
        .pointerInput(Unit) { detectTapGestures {} }
    )
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
      val isCompactPhone = maxWidth < 840.dp
      val density = LocalDensity.current
      val viewportWidthPx = remember(maxWidth, density) {
        with(density) { maxWidth.roundToPx() }
      }

      val switchViewMode: (StoreWebViewMode) -> Unit = { nextMode ->
        if (viewMode != nextMode) {
          viewMode = nextMode
          AppLogger.i("StoreWebView", "mode_switch mode=$nextMode url=${AppLogger.sanitizeUrlForLog(currentUrl)}")
          onViewModeChanged(currentUrl, nextMode)
          hasMainFrameError = false
          mainFrameErrorMessage = null
          navNotice = null
          switchFeedback = null
          hasDarkOverlay = false
          loadTimedOut = false
          val wv = webViewRef
          if (wv != null && normalizedRootUrl != null) {
            hasProductContent = false
            isPageLoading = true
            loadAttemptToken++
            runCatching { CookieManager.getInstance().flush() }
            applyWebViewDisplayMode(wv, nextMode, defaultMobileUserAgent, viewportWidthPx)
            val reloadTarget = wv.url?.takeIf {
              StoreWebViewPolicy.isSameRegistrableDomainHttps(it, normalizedRootUrl)
            } ?: currentUrl
            wv.loadUrl(reloadTarget)
          }
        }
      }

      Box(
        modifier = Modifier
          .fillMaxSize()
          .then(
            if (isCompactPhone) Modifier
            else Modifier.padding(
              start = safeStart,
              top = safeTop,
              end = safeEnd,
              bottom = footerBottomPadding
            ).padding(16.dp)
          ),
        contentAlignment = Alignment.Center
      ) {
        Surface(
          modifier = if (isCompactPhone) {
            Modifier
              .fillMaxSize()
              .testTag("store_webview_fullscreen_surface")
          } else {
            Modifier
              .fillMaxWidth()
              .widthIn(max = 960.dp)
              .fillMaxHeight(0.94f)
              .testTag("store_webview_fullscreen_surface")
          },
          shape = if (isCompactPhone) RoundedCornerShape(0.dp) else RoundedCornerShape(20.dp),
          color = MaterialTheme.colorScheme.surface,
          border = if (isCompactPhone) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          tonalElevation = if (isCompactPhone) 0.dp else 6.dp
        ) {
          Scaffold(
            modifier = Modifier
              .fillMaxSize()
              .testTag("store_webview_scaffold"),
            containerColor = MaterialTheme.colorScheme.surface,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .then(
                    if (isCompactPhone) {
                      Modifier.padding(start = safeStart, end = safeEnd, top = safeTop)
                    } else {
                      Modifier
                    }
                  )
                  .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
              ) {
                // 1. Compact Header with domain, back/forward, reload, settings, close
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 2.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                  Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = "Conexión segura HTTPS",
                    tint = EmeraldAccent,
                    modifier = Modifier.size(16.dp)
                  )
                  Column(
                    modifier = Modifier
                      .weight(1f)
                      .padding(start = 4.dp)
                  ) {
                    Text(
                      text = draftTitle.ifBlank { "Vista de tienda" },
                      style = MaterialTheme.typography.titleSmall,
                      fontWeight = FontWeight.ExtraBold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis
                    )
                    Text(
                      text = domainLabel,
                      fontSize = 10.5.sp,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                  }
                  IconButton(
                    onClick = { webViewRef?.takeIf { it.canGoBack() }?.goBack() },
                    enabled = canWebViewGoBack,
                    modifier = Modifier
                      .size(48.dp)
                      .testTag("store_webview_back_button")
                  ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Atrás en la tienda")
                  }
                  IconButton(
                    onClick = { webViewRef?.takeIf { it.canGoForward() }?.goForward() },
                    enabled = canWebViewGoForward,
                    modifier = Modifier
                      .size(48.dp)
                      .testTag("store_webview_forward_button")
                  ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Adelante en la tienda")
                  }
                  IconButton(
                    onClick = reloadCurrentPage,
                    enabled = normalizedRootUrl != null && (webViewRef != null || testHtmlProvider != null),
                    modifier = Modifier
                      .size(48.dp)
                      .testTag("store_webview_reload_button")
                  ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Recargar página")
                  }
                  Box {
                    IconButton(
                      onClick = { showOverflowMenu = true },
                      modifier = Modifier
                        .size(48.dp)
                        .testTag("store_webview_more_button")
                    ) {
                      Icon(Icons.Default.MoreVert, contentDescription = "Opciones de tienda")
                    }
                    DropdownMenu(
                      expanded = showOverflowMenu,
                      onDismissRequest = { showOverflowMenu = false }
                    ) {
                      DropdownMenuItem(
                        text = { Text("Olvidar moneda de esta tienda") },
                        onClick = forgetCurrencyAndReload,
                        modifier = Modifier.testTag("store_webview_forget_currency_button")
                      )
                    }
                  }
                  IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                      .size(48.dp)
                      .testTag("store_webview_close_button")
                  ) {
                    Icon(Icons.Default.Close, contentDescription = "Cerrar navegador de tienda")
                  }
                }

                // 2. 1-line Security Banner + Optional Batch Queue Strip
                Surface(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .testTag("store_webview_security_warning"),
                  shape = RoundedCornerShape(8.dp),
                  color = AmberAccent.copy(alpha = 0.14f),
                  border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.45f))
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Icon(
                      imageVector = Icons.Default.Shield,
                      contentDescription = "Aviso de seguridad",
                      tint = AmberAccent,
                      modifier = Modifier.size(14.dp)
                    )
                    Text(
                      text = "Solo fija la moneda o la variante; no inicies sesión ni pagues aquí",
                      fontSize = 11.sp,
                      fontWeight = FontWeight.Bold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      color = MaterialTheme.colorScheme.onSurface
                    )
                  }
                }

                if (queueTotal > 1 && queuePosition > 0) {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(horizontal = 8.dp)
                      .testTag("store_webview_queue_bar"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Text(
                      text = "Cola $queuePosition de $queueTotal",
                      fontSize = 11.sp,
                      fontWeight = FontWeight.ExtraBold,
                      color = BluePrimaryDark,
                      modifier = Modifier.weight(1f)
                    )
                    if (onSkipQueueItem != null) {
                      TextButton(
                        onClick = onSkipQueueItem,
                        enabled = !isExtractingHtml,
                        modifier = Modifier
                          .heightIn(min = 48.dp)
                          .testTag("store_webview_skip_queue_button")
                      ) {
                        Text("Saltar", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                      }
                    }
                    if (onCancelQueue != null) {
                      TextButton(
                        onClick = onCancelQueue,
                        enabled = !isExtractingHtml,
                        modifier = Modifier
                          .heightIn(min = 48.dp)
                          .testTag("store_webview_cancel_queue_button")
                      ) {
                        Text("Cancelar cola", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = RoseAccent)
                      }
                    }
                  }
                }

                // 3. Controls FlowRow (wraps cleanly without horizontal clipping or hidden scroll)
                FlowRow(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .testTag("store_webview_controls_flow"),
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                  verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                  FilterChip(
                    selected = viewMode == StoreWebViewMode.MOBILE,
                    onClick = { switchViewMode(StoreWebViewMode.MOBILE) },
                    label = { Text("Móvil", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) },
                    leadingIcon = {
                      Icon(
                        imageVector = Icons.Default.Smartphone,
                        contentDescription = "Vista móvil",
                        modifier = Modifier.size(16.dp)
                      )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                      selectedContainerColor = BluePrimaryDark.copy(alpha = 0.18f),
                      selectedLabelColor = BluePrimaryDark,
                      selectedLeadingIconColor = BluePrimaryDark
                    ),
                    modifier = Modifier
                      .heightIn(min = 48.dp)
                      .testTag("store_webview_mode_mobile")
                  )

                  FilterChip(
                    selected = viewMode == StoreWebViewMode.DESKTOP,
                    onClick = { switchViewMode(StoreWebViewMode.DESKTOP) },
                    label = { Text("Escritorio", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) },
                    leadingIcon = {
                      Icon(
                        imageVector = Icons.Default.Computer,
                        contentDescription = "Vista escritorio",
                        modifier = Modifier.size(16.dp)
                      )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                      selectedContainerColor = BluePrimaryDark.copy(alpha = 0.18f),
                      selectedLabelColor = BluePrimaryDark,
                      selectedLeadingIconColor = BluePrimaryDark
                    ),
                    modifier = Modifier
                      .heightIn(min = 48.dp)
                      .testTag("store_webview_mode_desktop")
                  )

                  FilledTonalButton(
                    onClick = triggerJpySwitch,
                    enabled = normalizedRootUrl != null && !isSwitchingJpy && !isExtractingHtml && !hasMainFrameError,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                      .heightIn(min = 48.dp)
                      .testTag("store_webview_fix_jpy_button")
                  ) {
                    if (isSwitchingJpy) {
                      CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                    } else {
                      Icon(
                        imageVector = Icons.Default.CurrencyYen,
                        contentDescription = "Cambiar tienda a JPY",
                        modifier = Modifier.size(15.dp)
                      )
                    }
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("¥ JPY", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, maxLines = 1)
                  }

                  OutlinedButton(
                    onClick = {
                      webViewRef?.evaluateJavascript(StoreWebViewPolicy.BUILD_SCROLL_TO_PRICE_SCRIPT) { raw ->
                        if (StoreWebViewPolicy.decodeJsString(raw) == "not-found") {
                          navNotice = "No encontré el bloque de precio en esta pantalla"
                        }
                      }
                    },
                    enabled = normalizedRootUrl != null && !hasMainFrameError && (webViewRef != null || testHtmlProvider != null),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                      .heightIn(min = 48.dp)
                      .testTag("store_webview_jump_to_price_button")
                  ) {
                    Icon(
                      imageVector = Icons.Default.CenterFocusStrong,
                      contentDescription = "Ir al precio",
                      modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text("Ir al precio", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                  }

                  if (hasDarkOverlay) {
                    Button(
                      onClick = closeStoreOverlay,
                      colors = ButtonDefaults.buttonColors(
                        containerColor = AmberAccent,
                        contentColor = Color.Black
                      ),
                      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                      modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("store_webview_close_overlay_button")
                    ) {
                      Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Cerrar menú de la tienda",
                        modifier = Modifier.size(15.dp)
                      )
                      Spacer(modifier = Modifier.size(4.dp))
                      Text("Cerrar menú de la tienda", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                  }

                  if (viewMode == StoreWebViewMode.DESKTOP && webViewRef != null) {
                    IconButton(
                      onClick = { webViewRef?.zoomOut() },
                      modifier = Modifier
                        .size(48.dp)
                        .testTag("store_webview_zoom_out_button")
                    ) {
                      Icon(Icons.Default.ZoomOut, contentDescription = "Alejar vista")
                    }
                    IconButton(
                      onClick = { webViewRef?.zoomIn() },
                      modifier = Modifier
                        .size(48.dp)
                        .testTag("store_webview_zoom_in_button")
                    ) {
                      Icon(Icons.Default.ZoomIn, contentDescription = "Acercar vista")
                    }
                  }
                }

                // 4a. Detected Price Chip in its own dedicated row
                val chipText = probeResult?.formattedChipText
                if (!chipText.isNullOrBlank()) {
                  val isOkJpy = probeResult?.isJpyDetected == true
                  val chipColor = if (isOkJpy) EmeraldAccent else AmberAccent
                  Surface(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(horizontal = 8.dp)
                      .testTag("store_webview_detected_chip"),
                    shape = RoundedCornerShape(8.dp),
                    color = chipColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, chipColor.copy(alpha = 0.45f))
                  ) {
                    Text(
                      text = chipText,
                      fontSize = 11.5.sp,
                      fontWeight = FontWeight.Bold,
                      color = chipColor,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                  }
                }

                // 4b. Copiable Phase Diagnostic Bar in its own dedicated row
                Surface(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .minimumInteractiveComponentSize()
                    .clickable {
                      clipboardManager.setText(AnnotatedString(phaseDiagnosticLine))
                      navNotice = "Diagnóstico copiado"
                    }
                    .testTag("store_webview_phase_diagnostic"),
                  shape = RoundedCornerShape(6.dp),
                  color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Text(
                      text = phaseDiagnosticLine,
                      fontSize = 10.5.sp,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.weight(1f)
                    )
                    Icon(
                      imageVector = Icons.Default.ContentCopy,
                      contentDescription = "Copiar diagnóstico",
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.size(13.dp)
                    )
                  }
                }

                // 4c. Auto-capture 2-second cancelable countdown banner
                if (isAutoCaptureCountdownActive) {
                  Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = EmeraldAccent.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, EmeraldAccent.copy(alpha = 0.55f)),
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(horizontal = 8.dp)
                      .testTag("store_webview_autocapture_banner")
                  ) {
                    Row(
                      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                      horizontalArrangement = Arrangement.spacedBy(8.dp),
                      verticalAlignment = Alignment.CenterVertically
                    ) {
                      CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = EmeraldAccent
                      )
                      Text(
                        text = "Datos detectados, capturando… (${autoCaptureRemainingSeconds}s)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldAccent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                      )
                      OutlinedButton(
                        onClick = {
                          autoCaptureCancelledForDraft = true
                          isAutoCaptureCountdownActive = false
                          AppLogger.i("StoreWebView", "autocapture_cancelled url=${AppLogger.sanitizeUrlForLog(currentUrl)}")
                          navNotice = "Autocaptura cancelada para este enlace. Usa \"Capturar datos de esta página\" cuando quieras."
                        },
                        modifier = Modifier
                          .heightIn(min = 48.dp)
                          .testTag("store_webview_autocapture_cancel_button")
                      ) {
                        Text("Cancelar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                      }
                    }
                  }
                }

                val combinedNotice = switchFeedback ?: navNotice
                if (!combinedNotice.isNullOrBlank()) {
                  Text(
                    text = combinedNotice,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = when (combinedNotice) {
                      "Ya está en JPY", "Diagnóstico copiado" -> EmeraldAccent
                      else -> RoseAccent
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(horizontal = 8.dp)
                      .testTag("store_webview_notice")
                  )
                }

                if (isPageLoading) {
                  LinearProgressIndicator(
                    progress = { (pageProgress / 100f).coerceIn(0.05f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                  )
                }
              }
            },
            bottomBar = {
              Surface(
                tonalElevation = 4.dp,
                shadowElevation = 8.dp,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.testTag("store_webview_bottom_bar")
              ) {
                Column(
                  modifier = Modifier
                    .fillMaxWidth()
                    .then(
                      if (isCompactPhone) {
                        Modifier.padding(
                          start = safeStart + 12.dp,
                          end = safeEnd + 12.dp,
                          top = 10.dp,
                          bottom = footerBottomPadding
                        )
                      } else {
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                      }
                    )
                ) {
                  HorizontalDivider(modifier = Modifier.padding(bottom = 10.dp))
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    OutlinedButton(
                      onClick = onDismiss,
                      enabled = !isExtractingHtml,
                      modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .testTag("store_webview_cancel_button")
                    ) {
                      Text(
                        text = "Cancelar",
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                      )
                    }

                    Button(
                      onClick = {
                        coroutineScope.launch {
                          performPageCapture(isAutoTriggered = false)
                        }
                      },
                      enabled = usePageEnabled,
                      colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldAccent,
                        contentColor = Color.White
                      ),
                      modifier = Modifier
                        .weight(1.45f)
                        .heightIn(min = 52.dp)
                        .testTag("store_webview_use_page_button")
                    ) {
                      if (isExtractingHtml) {
                        CircularProgressIndicator(
                          modifier = Modifier.size(18.dp),
                          strokeWidth = 2.dp,
                          color = Color.White
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                      }
                      Text(
                        text = "Capturar datos de esta página",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp,
                        lineHeight = 15.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                      )
                    }
                  }
                }
              }
            }
          ) { innerPadding ->
            // 5. Maximized WebView Area
            Box(
              modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
            ) {
              when {
                normalizedRootUrl == null -> {
                  Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                      text = "Por seguridad solo se permiten páginas HTTPS válidas.",
                      color = RoseAccent,
                      fontWeight = FontWeight.SemiBold,
                      fontSize = 13.sp,
                      modifier = Modifier.padding(16.dp)
                    )
                  }
                }
                hasMainFrameError -> {
                  Column(
                    modifier = Modifier
                      .fillMaxSize()
                      .padding(20.dp)
                      .testTag("store_webview_error_panel"),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                  ) {
                    Icon(
                      imageVector = Icons.Default.ErrorOutline,
                      contentDescription = "Error al cargar página",
                      tint = RoseAccent,
                      modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                      text = mainFrameErrorMessage ?: "No se pudo cargar la página de la tienda.",
                      fontSize = 13.sp,
                      fontWeight = FontWeight.SemiBold,
                      color = RoseAccent
                    )
                    Spacer(modifier = Modifier.size(12.dp))
                    Button(
                      onClick = reloadCurrentPage,
                      modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("store_webview_retry_button")
                    ) {
                      Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Reintentar",
                        modifier = Modifier.size(18.dp)
                      )
                      Spacer(modifier = Modifier.size(6.dp))
                      Text("Reintentar", fontWeight = FontWeight.Bold)
                    }
                  }
                }
                testHtmlProvider != null || testSnapshotProvider != null -> {
                  Box(
                    modifier = Modifier
                      .fillMaxSize()
                      .padding(16.dp),
                    contentAlignment = Alignment.Center
                  ) {
                    Text(
                      text = "Vista de tienda lista (${normalizedRootUrl}) [$modeLabel]. Toca \"Capturar datos de esta página\" para actualizar el borrador.",
                      fontSize = 13.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                  }
                }
                else -> {
                  AndroidView(
                    modifier = Modifier
                      .fillMaxSize()
                      .testTag("store_webview_android_view"),
                    factory = { ctx ->
                      WebView(ctx).apply {
                        setLayerType(View.LAYER_TYPE_HARDWARE, null)
                        overScrollMode = View.OVER_SCROLL_NEVER

                        runCatching {
                          val cm = CookieManager.getInstance()
                          cm.setAcceptCookie(true)
                          cm.setAcceptThirdPartyCookies(this, false)
                          initialCurrencyCookies.forEach { cookie ->
                            val attr = "${cookie.name}=${cookie.value}; Path=${cookie.path}; Secure"
                            cm.setCookie(normalizedRootUrl, attr)
                          }
                          cm.flush()
                        }

                        settings.apply {
                          javaScriptEnabled = true
                          domStorageEnabled = true
                          allowFileAccess = false
                          allowContentAccess = false
                          @Suppress("DEPRECATION")
                          allowFileAccessFromFileURLs = false
                          @Suppress("DEPRECATION")
                          allowUniversalAccessFromFileURLs = false
                          mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                          setSupportMultipleWindows(false)
                          javaScriptCanOpenWindowsAutomatically = false
                          saveFormData = false
                          @Suppress("DEPRECATION")
                          savePassword = false
                        }

                        if (defaultMobileUserAgent.isBlank()) {
                          defaultMobileUserAgent = settings.userAgentString.orEmpty()
                        }
                        applyWebViewDisplayMode(
                          webView = this,
                          mode = viewMode,
                          defaultMobileUserAgent = defaultMobileUserAgent,
                          viewportWidthPx = viewportWidthPx
                        )

                        setDownloadListener { _, _, _, _, _ ->
                          navNotice = "Descargas bloqueadas en la vista de tienda por seguridad."
                        }

                        webChromeClient = object : WebChromeClient() {
                          override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            pageProgress = newProgress
                            val milestone = when {
                              newProgress >= 100 -> 100
                              newProgress >= 75 -> 75
                              newProgress >= 50 -> 50
                              newProgress >= 25 -> 25
                              else -> 0
                            }
                            if (milestone > lastLoggedProgressMilestone) {
                              lastLoggedProgressMilestone = milestone
                              AppLogger.d("StoreWebView", "progress=$milestone%")
                            }
                            if (newProgress >= 100) {
                              isPageLoading = false
                            }
                          }

                          override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                            if (consoleMessage != null && consoleLogCount < 20) {
                              consoleLogCount++
                              val lvl = consoleMessage.messageLevel()
                              val safeText = AppLogger.sanitizeMessage(consoleMessage.message().orEmpty()).take(140)
                              when (lvl) {
                                ConsoleMessage.MessageLevel.ERROR ->
                                  AppLogger.w("StoreWebViewJS", "console[ERR] line=${consoleMessage.lineNumber()} msg=$safeText")
                                ConsoleMessage.MessageLevel.WARNING ->
                                  AppLogger.d("StoreWebViewJS", "console[WARN] line=${consoleMessage.lineNumber()} msg=$safeText")
                                else ->
                                  AppLogger.d("StoreWebViewJS", "console[${lvl?.name ?: "LOG"}] msg=$safeText")
                              }
                            }
                            return super.onConsoleMessage(consoleMessage)
                          }

                          override fun onCreateWindow(
                            view: WebView?,
                            isDialog: Boolean,
                            isUserGesture: Boolean,
                            resultMsg: android.os.Message?
                          ): Boolean {
                            AppLogger.w("StoreWebView", "popup_blocked url=${AppLogger.sanitizeUrlForLog(currentUrl)}")
                            navNotice = "Se bloqueó una ventana emergente por seguridad."
                            return false
                          }
                        }

                        webViewClient = object : WebViewClient() {
                          override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                          ): Boolean {
                            val candidate = request?.url?.toString().orEmpty()
                            val allowed = StoreWebViewPolicy.isSameRegistrableDomainHttps(
                              candidateUrl = candidate,
                              rootUrl = normalizedRootUrl
                            )
                            return if (allowed) {
                              navNotice = null
                              false
                            } else {
                              AppLogger.w("StoreWebView", "nav_blocked url=${AppLogger.sanitizeUrlForLog(candidate)}")
                              navNotice = "Navegación bloqueada fuera del dominio de la tienda."
                              true
                            }
                          }

                          override fun onPageStarted(
                            view: WebView?,
                            url: String?,
                            favicon: android.graphics.Bitmap?
                          ) {
                            pageLoadStartMs = System.currentTimeMillis()
                            lastLoggedProgressMilestone = 0
                            isPageLoading = true
                            hasMainFrameError = false
                            mainFrameErrorMessage = null
                            hasDarkOverlay = false
                            canWebViewGoBack = view?.canGoBack() == true
                            canWebViewGoForward = view?.canGoForward() == true
                            if (!url.isNullOrBlank()) {
                              currentUrl = url
                            }
                            AppLogger.i(
                              "StoreWebView",
                              "page_start url=${AppLogger.sanitizeUrlForLog(url ?: currentUrl)} mode=$viewMode"
                            )
                          }

                          override fun onPageFinished(view: WebView?, url: String?) {
                            isPageLoading = false
                            val loadMs = if (pageLoadStartMs > 0L) {
                              (System.currentTimeMillis() - pageLoadStartMs).coerceAtLeast(0L)
                            } else {
                              0L
                            }
                            AppLogger.i(
                              "StoreWebView",
                              "page_finish url=${AppLogger.sanitizeUrlForLog(url ?: currentUrl)} ms=$loadMs mode=$viewMode"
                            )
                            runCatching {
                              val cm = CookieManager.getInstance()
                              cm.flush()
                              val cookieTarget = url?.takeIf { it.isNotBlank() } ?: currentUrl
                              val rawCookies = cm.getCookie(cookieTarget)
                              if (!rawCookies.isNullOrBlank()) {
                                onSyncCurrencyCookies(cookieTarget, rawCookies)
                              }
                            }
                            canWebViewGoBack = view?.canGoBack() == true
                            canWebViewGoForward = view?.canGoForward() == true
                            if (!url.isNullOrBlank()) {
                              currentUrl = url
                            }
                            if (view != null) {
                              val scalePct = StoreWebViewPolicy.computeDesktopInitialScalePercent(viewportWidthPx)
                              view.evaluateJavascript(
                                StoreWebViewPolicy.buildViewportOverrideScript(
                                  isDesktop = (viewMode == StoreWebViewMode.DESKTOP),
                                  scalePercent = scalePct
                                ),
                                null
                              )
                              view.evaluateJavascript(
                                StoreWebViewPolicy.BUILD_STRUCTURED_EXTRACT_SCRIPT
                              ) { rawProbe ->
                                val parsed = StoreWebViewPolicy.parsePageProbeResult(
                                  rawProbe,
                                  isJpyLockedStore
                                )
                                probeResult = parsed
                                hasDarkOverlay = parsed.hasDarkOverlay
                                if (parsed.hasProductContent) {
                                  hasProductContent = true
                                  loadTimedOut = false
                                }
                                AppLogger.d(
                                  "StoreWebView",
                                  "probe_finish curr=${parsed.detectedCurrency ?: "-"} hasContent=${parsed.hasProductContent} overlay=${parsed.hasDarkOverlay}"
                                )
                              }
                            }
                          }

                          override fun doUpdateVisitedHistory(
                            view: WebView?,
                            url: String?,
                            isReload: Boolean
                          ) {
                            canWebViewGoBack = view?.canGoBack() == true
                            canWebViewGoForward = view?.canGoForward() == true
                          }

                          override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?
                          ) {
                            if (request?.isForMainFrame == true) {
                              isPageLoading = false
                              hasMainFrameError = true
                              val errCode = error?.errorCode ?: -1
                              val desc = error?.description?.toString()?.takeIf { it.isNotBlank() }
                              AppLogger.e(
                                "StoreWebView",
                                "main_frame_error code=$errCode desc=${AppLogger.sanitizeMessage(desc ?: "sin detalle")} url=${AppLogger.sanitizeUrlForLog(request.url?.toString() ?: currentUrl)}"
                              )
                              mainFrameErrorMessage = if (desc != null) {
                                "No se pudo cargar la página ($desc)."
                              } else {
                                "No se pudo conectar con la tienda."
                              }
                            }
                          }

                          override fun onReceivedSslError(
                            view: WebView?,
                            handler: SslErrorHandler?,
                            error: SslError?
                          ) {
                            handler?.cancel()
                            isPageLoading = false
                            hasMainFrameError = true
                            AppLogger.e(
                              "StoreWebView",
                              "ssl_error primary=${error?.primaryError ?: -1} url=${AppLogger.sanitizeUrlForLog(error?.url ?: currentUrl)}"
                            )
                            mainFrameErrorMessage = "Conexión bloqueada por certificado SSL no válido."
                          }
                        }

                        webViewRef = this
                        loadUrl(normalizedRootUrl)
                      }
                    }
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}
