package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.FlujoControlDatabase
import com.example.domain.DirectFetchFallbackMode
import com.example.domain.ImportDraftStatus
import com.example.domain.PersistentDomainCurrencyCookieJar
import com.example.domain.SharedPrefsDomainCurrencyCookieStorage
import com.example.domain.SharedPrefsImportFallbackModePrefs
import com.example.domain.SharedPrefsStoreCurrencyPrefs
import com.example.domain.SharedPrefsStoreWebViewViewModePrefs
import com.example.domain.StoreWebViewPolicy
import com.example.domain.WebViewExtractedSnapshot
import com.example.domain.WishlistLinkImporter
import com.example.ui.screens.WishlistScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.MainViewModel
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Ronda 6.2.25 (versionCode 35 / BD v11):
 * Capturar desde el navegador cuando la lectura directa falla (timeout / 403 / bloqueo),
 * reintento automático 1 vez, preferencia de respaldo (Preguntarme / Automático / Solo directa),
 * cola por lote con Saltar/Cancelar cola sin perder capturas previas, y filtrado de cookies de moneda.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseCapturarNavegador625Test {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var db: FlujoControlDatabase

  @Before
  fun setup() {
    context = ApplicationProvider.getApplicationContext()
    context.getSharedPreferences(SharedPrefsImportFallbackModePrefs.PREFS_NAME, Context.MODE_PRIVATE)
      .edit().clear().commit()
    context.getSharedPreferences(SharedPrefsStoreWebViewViewModePrefs.PREFS_NAME, Context.MODE_PRIVATE)
      .edit().clear().commit()
    context.getSharedPreferences(SharedPrefsStoreCurrencyPrefs.PREFS_NAME, Context.MODE_PRIVATE)
      .edit().clear().commit()
    context.getSharedPreferences(SharedPrefsDomainCurrencyCookieStorage.PREFS_NAME, Context.MODE_PRIVATE)
      .edit().clear().commit()
    db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
  }

  @After
  fun tearDown() {
    db.close()
  }

  private fun waitComposeCondition(timeoutMs: Long = 8_000L, predicate: () -> Boolean) {
    val start = System.currentTimeMillis()
    while (!predicate() && System.currentTimeMillis() - start < timeoutMs) {
      shadowOf(Looper.getMainLooper()).idle()
      Thread.sleep(35)
    }
    shadowOf(Looper.getMainLooper()).idle()
    assertTrue("Condición de UI no cumplida en ${timeoutMs}ms", predicate())
  }

  private fun http403Client(): OkHttpClient {
    return OkHttpClient.Builder()
      .addInterceptor { chain ->
        Response.Builder()
          .request(chain.request())
          .protocol(Protocol.HTTP_1_1)
          .code(403)
          .message("Forbidden")
          .body("<html><body>Blocked</body></html>".toResponseBody("text/html".toMediaType()))
          .build()
      }
      .build()
  }

  @Test
  fun t01_directFetchTimeoutAnd403_becomeNeedsBrowserCaptureWithPorCapturarAndPrimaryButton() {
    SharedPrefsImportFallbackModePrefs(context).saveFallbackMode(DirectFetchFallbackMode.ASK_ME)
    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    vm.wishlistDelayMsBetweenSameDomainForTests = 0L
    val fake403 = http403Client()

    vm.wishlistHtmlFetcherForTests = { url ->
      if (url.contains("strong-body")) {
        WishlistLinkImporter.fetchHtmlSafely(
          rawUrl = url,
          client = fake403,
          enforcePublicHosts = false
        )
      } else {
        throw SocketTimeoutException("connect timed out")
      }
    }

    composeRule.setContent {
      val mainUiState = vm.uiState.collectAsState().value
      val importState = vm.wishlistLinkImportState.collectAsState().value
      MyApplicationTheme {
        WishlistScreen(
          state = mainUiState,
          onRefreshRates = {},
          onConvertToMxn = { amt, _ -> amt },
          onSaveItem = {},
          onDeleteItem = {},
          onAcquireItem = { _, _, _ -> },
          onReopenItem = {},
          linkImportState = importState,
          onOpenLinkImporter = { vm.openWishlistLinkImporter(it) },
          onCloseLinkImporter = { vm.closeWishlistLinkImporter() },
          onLinkImportInputChanged = { vm.updateWishlistImportInputText(it) },
          onStartLinkFetch = { vm.startWishlistLinkFetch() },
          onOpenDraftWebView = { vm.openWishlistDraftWebView(it) }
        )
      }
    }

    composeRule.onNodeWithTag("open_link_importer_button").performClick()
    composeRule.onNodeWithTag("link_import_urls_input").performTextInput(
      "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html\nhttps://www.nin-nin-game.com/en/nendoroids/999-figure.html"
    )
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()

    waitComposeCondition { vm.wishlistLinkImportState.value.hasParsedBatch }
    val drafts = vm.wishlistLinkImportState.value.drafts
    assertEquals(2, drafts.size)
    assertEquals(ImportDraftStatus.NEEDS_BROWSER_CAPTURE, drafts[0].status)
    assertEquals("403", drafts[0].directFetchPhaseCode)
    assertEquals(ImportDraftStatus.NEEDS_BROWSER_CAPTURE, drafts[1].status)
    assertEquals("Timeout", drafts[1].directFetchPhaseCode)

    composeRule.onNodeWithText("Por capturar: 2").assertIsDisplayed()
    composeRule.onNodeWithText("Fallidos: 2").assertDoesNotExist()
    composeRule.onNodeWithTag("import_draft_open_store_webview_0").performScrollTo().assertIsDisplayed()
    composeRule.onAllNodesWithText("Abrir tienda y capturar")[0].assertIsDisplayed()
  }

  @Test
  fun t02_strongBodyBrowserCapture_fillsReady7608Jpy20270630_noAutoSaveAndDiagnosticChain() {
    SharedPrefsImportFallbackModePrefs(context).saveFallbackMode(DirectFetchFallbackMode.ASK_ME)
    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    vm.wishlistDelayMsBetweenSameDomainForTests = 0L
    val fake403 = http403Client()

    vm.wishlistHtmlFetcherForTests = { url ->
      WishlistLinkImporter.fetchHtmlSafely(
        rawUrl = url,
        client = fake403,
        enforcePublicHosts = false
      )
    }

    val strongBodyUrl = "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body-1-12.html"
    val strongBodySnapshot = WebViewExtractedSnapshot(
      url = strongBodyUrl,
      title = "Strong Body 1/12 Action Figure",
      priceText = "¥7,608",
      currencyText = "JPY",
      releaseDateText = "PRE-ORDER 2027/06/30",
      storeStatusText = "PRE-ORDER",
      imageUrl = "https://www.nin-nin-game.com/12345-large_default/strong-body.jpg",
      selectedCurrency = "JPY",
      hasProductContent = true,
      hasDarkOverlay = false
    )
    val strongBodyFallbackHtml = """
      <!doctype html><html><head>
      <meta property="og:title" content="Strong Body 1/12 Action Figure" />
      <meta property="og:image" content="https://www.nin-nin-game.com/12345-large_default/strong-body.jpg" />
      </head><body></body></html>
    """.trimIndent()

    composeRule.setContent {
      val mainUiState = vm.uiState.collectAsState().value
      val importState = vm.wishlistLinkImportState.collectAsState().value
      MyApplicationTheme {
        WishlistScreen(
          state = mainUiState,
          onRefreshRates = {},
          onConvertToMxn = { amt, _ -> amt },
          onSaveItem = {},
          onDeleteItem = {},
          onAcquireItem = { _, _, _ -> },
          onReopenItem = {},
          linkImportState = importState,
          onOpenLinkImporter = { vm.openWishlistLinkImporter(it) },
          onCloseLinkImporter = { vm.closeWishlistLinkImporter() },
          onLinkImportInputChanged = { vm.updateWishlistImportInputText(it) },
          onStartLinkFetch = { vm.startWishlistLinkFetch() },
          onConfirmSaveImportBatch = { vm.confirmSaveWishlistImportBatch() },
          onOpenDraftWebView = { vm.openWishlistDraftWebView(it) },
          onCloseDraftWebView = { vm.closeWishlistDraftWebView() },
          onUseWebViewPageData = { dId, pUrl, h, ch, snap ->
            vm.applyWebViewPageToDraft(dId, pUrl, h, ch, snap)
          },
          webViewTestPageProbeOverride = {
            StoreWebViewPolicy.resolveProbeFromSnapshot(strongBodySnapshot, isJpyLockedStore = true)
          },
          webViewTestSnapshotProvider = { strongBodySnapshot to strongBodyFallbackHtml }
        )
      }
    }

    composeRule.onNodeWithTag("open_link_importer_button").performClick()
    composeRule.onNodeWithTag("link_import_urls_input").performTextInput(strongBodyUrl)
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()
    waitComposeCondition { vm.wishlistLinkImportState.value.hasParsedBatch }

    composeRule.onNodeWithTag("import_draft_open_store_webview_0").performScrollTo().performClick()
    composeRule.waitForIdle()

    // Botón renombrado a "Capturar datos de esta página"
    composeRule.onNodeWithTag("store_webview_use_page_button").assertIsDisplayed().assertIsEnabled()
    composeRule.onNodeWithText("Capturar datos de esta página").assertIsDisplayed()

    composeRule.onNodeWithTag("store_webview_use_page_button").performClick()
    waitComposeCondition { vm.wishlistLinkImportState.value.activeWebViewDraftId == null }

    val draft = vm.wishlistLinkImportState.value.drafts.single()
    assertEquals(ImportDraftStatus.READY, draft.status)
    assertNull(draft.errorMessage)
    assertEquals("Strong Body 1/12 Action Figure", draft.title)
    assertEquals("7608", draft.priceText)
    assertEquals("JPY", draft.currency)
    assertEquals("2027-06-30", draft.releaseDate)
    assertEquals("https://www.nin-nin-game.com/12345-large_default/strong-body.jpg", draft.imageUrl)
    assertTrue(draft.isValidToSave)
    assertEquals(
      "Lectura directa falló (403) → Navegador listo → Detectado ¥7,608 JPY · 2027/06/30 → Borrador listo",
      draft.lastCapturePhaseDiagnostic
    )

    // Botón Guardar 1 habilitado, y Room aún vacío hasta confirmación explícita
    composeRule.onNodeWithTag("confirm_save_import_batch_button").assertIsDisplayed().assertIsEnabled()
    composeRule.onNodeWithText("Guardar 1").assertIsDisplayed()
    assertEquals(0, kotlinx.coroutines.runBlocking { dao.getAllWishlistList().size })
  }

  @Test
  fun t03_incompleteCaptureMissingDate_retriesOnceAutomatically_thenMarksNeedsReviewPreservingPartialData() {
    SharedPrefsImportFallbackModePrefs(context).saveFallbackMode(DirectFetchFallbackMode.ASK_ME)
    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    vm.wishlistDelayMsBetweenSameDomainForTests = 0L
    vm.wishlistHtmlFetcherForTests = { _ -> throw SocketTimeoutException("read timed out") }

    val productUrl = "https://www.nin-nin-game.com/en/scale-figures/strong-body-nodate.html"
    val callsCount = AtomicInteger(0)
    val incompleteSnap = WebViewExtractedSnapshot(
      url = productUrl,
      title = "Strong Body 1/12",
      priceText = "¥7,608",
      currencyText = "JPY",
      releaseDateText = "",
      hasProductContent = true
    )
    val partialHtml = "<html><head><meta property='og:title' content='Strong Body 1/12'/></head><body></body></html>"

    composeRule.setContent {
      val mainUiState = vm.uiState.collectAsState().value
      val importState = vm.wishlistLinkImportState.collectAsState().value
      MyApplicationTheme {
        WishlistScreen(
          state = mainUiState,
          onRefreshRates = {},
          onConvertToMxn = { amt, _ -> amt },
          onSaveItem = {},
          onDeleteItem = {},
          onAcquireItem = { _, _, _ -> },
          onReopenItem = {},
          linkImportState = importState,
          onOpenLinkImporter = { vm.openWishlistLinkImporter(it) },
          onCloseLinkImporter = { vm.closeWishlistLinkImporter() },
          onLinkImportInputChanged = { vm.updateWishlistImportInputText(it) },
          onStartLinkFetch = { vm.startWishlistLinkFetch() },
          onOpenDraftWebView = { vm.openWishlistDraftWebView(it) },
          onCloseDraftWebView = { vm.closeWishlistDraftWebView() },
          onUseWebViewPageData = { dId, pUrl, h, ch, snap ->
            vm.applyWebViewPageToDraft(dId, pUrl, h, ch, snap)
          },
          webViewTestSnapshotProvider = {
            callsCount.incrementAndGet()
            incompleteSnap to partialHtml
          }
        )
      }
    }

    composeRule.onNodeWithTag("open_link_importer_button").performClick()
    composeRule.onNodeWithTag("link_import_urls_input").performTextInput(productUrl)
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()
    waitComposeCondition { vm.wishlistLinkImportState.value.hasParsedBatch }

    composeRule.onNodeWithTag("import_draft_open_store_webview_0").performScrollTo().performClick()
    composeRule.onNodeWithTag("store_webview_use_page_button").performClick()
    composeRule.mainClock.advanceTimeBy(500L)
    composeRule.waitForIdle()

    waitComposeCondition { vm.wishlistLinkImportState.value.activeWebViewDraftId == null }

    // Reintento automático de extracción ejecutado (2 llamadas en total)
    assertEquals(2, callsCount.get())
    val draft = vm.wishlistLinkImportState.value.drafts.single()
    assertEquals(ImportDraftStatus.NEEDS_REVIEW, draft.status)
    assertTrue(draft.captureRetryAttempted)
    assertNull(draft.errorMessage)
    assertEquals("Strong Body 1/12", draft.title)
    assertEquals("7608", draft.priceText)
    assertEquals("JPY", draft.currency)
    assertTrue(draft.reviewDate)
    assertTrue(draft.missingCaptureFields.contains("Fecha de lanzamiento"))
    assertTrue(draft.reviewReason?.contains("Fecha de lanzamiento") == true)
  }

  @Test
  fun t04_fallbackModePreferencePersists_andAutoBrowserVsDirectOnlyWorkAsExpected() {
    val dao = db.dao()
    val vm1 = MainViewModel(dao, context.applicationContext as Application)
    vm1.wishlistDelayMsBetweenSameDomainForTests = 0L
    vm1.wishlistHtmlFetcherForTests = { _ -> throw SocketTimeoutException("timed out") }

    composeRule.setContent {
      val mainUiState = vm1.uiState.collectAsState().value
      val importState = vm1.wishlistLinkImportState.collectAsState().value
      MyApplicationTheme {
        WishlistScreen(
          state = mainUiState,
          onRefreshRates = {},
          onConvertToMxn = { amt, _ -> amt },
          onSaveItem = {},
          onDeleteItem = {},
          onAcquireItem = { _, _, _ -> },
          onReopenItem = {},
          linkImportState = importState,
          onOpenLinkImporter = { vm1.openWishlistLinkImporter(it) },
          onCloseLinkImporter = { vm1.closeWishlistLinkImporter() },
          onLinkImportInputChanged = { vm1.updateWishlistImportInputText(it) },
          onStartLinkFetch = { vm1.startWishlistLinkFetch() },
          onLinkImportFallbackModeChanged = { vm1.updateWishlistImportFallbackMode(it) },
          onCloseDraftWebView = { vm1.closeWishlistDraftWebView() },
          webViewTestSnapshotProvider = { d ->
            WebViewExtractedSnapshot(url = d.originalUrl, hasProductContent = true) to "<html></html>"
          }
        )
      }
    }

    composeRule.onNodeWithTag("open_link_importer_button").performClick()
    composeRule.onNodeWithText("Si no puede leer la tienda:").assertIsDisplayed()

    // 1. AUTO_BROWSER abre WebView automáticamente cuando falla la lectura directa
    composeRule.onNodeWithTag("fallback_mode_auto_browser").performScrollTo().performClick()
    assertEquals(
      DirectFetchFallbackMode.AUTO_BROWSER,
      SharedPrefsImportFallbackModePrefs(context).getFallbackMode()
    )
    composeRule.onNodeWithTag("link_import_urls_input")
      .performTextInput("https://www.nin-nin-game.com/en/item-auto.html")
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()

    waitComposeCondition { vm1.wishlistLinkImportState.value.hasParsedBatch }
    assertTrue(vm1.wishlistLinkImportState.value.activeWebViewDraftId != null)
    composeRule.onNodeWithTag("store_webview_fullscreen_surface").assertIsDisplayed()

    // 2. DIRECT_ONLY persiste entre instancias y nunca abre navegador automático (queda en FAILED)
    vm1.updateWishlistImportFallbackMode(DirectFetchFallbackMode.DIRECT_ONLY)
    val vm2 = MainViewModel(dao, context.applicationContext as Application)
    vm2.wishlistDelayMsBetweenSameDomainForTests = 0L
    vm2.wishlistHtmlFetcherForTests = { _ -> throw SocketTimeoutException("timed out") }
    vm2.openWishlistLinkImporter()
    assertEquals(DirectFetchFallbackMode.DIRECT_ONLY, vm2.wishlistLinkImportState.value.fallbackMode)

    vm2.updateWishlistImportInputText("https://www.nin-nin-game.com/en/item-direct.html")
    vm2.startWishlistLinkFetch()
    waitComposeCondition { vm2.wishlistLinkImportState.value.hasParsedBatch }

    val directDraft = vm2.wishlistLinkImportState.value.drafts.single()
    assertEquals(ImportDraftStatus.FAILED, directDraft.status)
    assertNull(vm2.wishlistLinkImportState.value.activeWebViewDraftId)
  }

  @Test
  fun t05_batchCaptureQueue_capturesFirstToReady_offersNextSkipCancelWithoutLosingFirst() {
    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    vm.wishlistDelayMsBetweenSameDomainForTests = 0L
    vm.wishlistHtmlFetcherForTests = { _ -> throw SocketTimeoutException("timed out") }

    val url1 = "https://www.nin-nin-game.com/en/scale-figures/item-one.html"
    val url2 = "https://www.nin-nin-game.com/en/scale-figures/item-two.html"

    composeRule.setContent {
      val mainUiState = vm.uiState.collectAsState().value
      val importState = vm.wishlistLinkImportState.collectAsState().value
      MyApplicationTheme {
        WishlistScreen(
          state = mainUiState,
          onRefreshRates = {},
          onConvertToMxn = { amt, _ -> amt },
          onSaveItem = {},
          onDeleteItem = {},
          onAcquireItem = { _, _, _ -> },
          onReopenItem = {},
          linkImportState = importState,
          onOpenLinkImporter = { vm.openWishlistLinkImporter(it) },
          onCloseLinkImporter = { vm.closeWishlistLinkImporter() },
          onLinkImportInputChanged = { vm.updateWishlistImportInputText(it) },
          onStartLinkFetch = { vm.startWishlistLinkFetch() },
          onLinkImportFallbackModeChanged = { vm.updateWishlistImportFallbackMode(it) },
          onOpenDraftWebView = { vm.openWishlistDraftWebView(it) },
          onCloseDraftWebView = { vm.closeWishlistDraftWebView() },
          onStartBrowserQueue = { vm.startPendingBrowserCaptureQueue() },
          onOpenNextQueuedDraft = { vm.openNextQueuedBrowserDraft() },
          onSkipQueuedDraft = { vm.skipQueuedBrowserDraft(it) },
          onCancelBrowserQueue = { vm.cancelBrowserCaptureQueue() },
          onUseWebViewPageData = { dId, pUrl, h, ch, snap ->
            vm.applyWebViewPageToDraft(dId, pUrl, h, ch, snap)
          },
          webViewTestSnapshotProvider = { d ->
            val title = if (d.originalUrl.contains("item-one")) "Figura Uno 1/12" else "Figura Dos 1/12"
            WebViewExtractedSnapshot(
              url = d.originalUrl,
              title = title,
              priceText = "¥7,608",
              currencyText = "JPY",
              releaseDateText = "PRE-ORDER 2027/06/30",
              hasProductContent = true
            ) to "<html><body></body></html>"
          }
        )
      }
    }

    composeRule.onNodeWithTag("open_link_importer_button").performClick()
    composeRule.onNodeWithTag("fallback_mode_auto_browser").performScrollTo().performClick()
    composeRule.onNodeWithTag("link_import_urls_input").performTextInput("$url1\n$url2")
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()

    // Se abre automáticamente el 1er enlace de la cola
    waitComposeCondition { vm.wishlistLinkImportState.value.activeWebViewDraftId != null }
    composeRule.onNodeWithTag("store_webview_queue_bar").assertIsDisplayed()
    composeRule.onNodeWithText("Cola 1 de 2").assertIsDisplayed()

    // Captura del 1ro -> pasa a READY y ofrece continuar con el 2do (Abrir siguiente / Saltar / Cancelar cola)
    composeRule.onNodeWithTag("store_webview_use_page_button").performClick()
    waitComposeCondition { vm.wishlistLinkImportState.value.activeWebViewDraftId == null }

    val afterFirst = vm.wishlistLinkImportState.value.drafts
    assertEquals(ImportDraftStatus.READY, afterFirst[0].status)
    assertEquals("Figura Uno 1/12", afterFirst[0].title)
    assertEquals(ImportDraftStatus.NEEDS_BROWSER_CAPTURE, afterFirst[1].status)

    composeRule.onNodeWithTag("browser_capture_queue_banner").assertIsDisplayed()
    composeRule.onNodeWithTag("queue_open_next_button").assertIsDisplayed()
    composeRule.onNodeWithTag("queue_skip_next_button").assertIsDisplayed()
    composeRule.onNodeWithTag("queue_cancel_button").assertIsDisplayed()

    // Cancelar cola no pierde el primero ya capturado
    composeRule.onNodeWithTag("queue_cancel_button").performClick()
    composeRule.waitForIdle()
    assertEquals(ImportDraftStatus.READY, vm.wishlistLinkImportState.value.drafts[0].status)
    assertNull(vm.wishlistLinkImportState.value.nextQueuedDraftPromptId)

    // También podemos iniciar cola pendiente o abrir el segundo con "Abrir siguiente" / botón de tarjeta
    vm.startPendingBrowserCaptureQueue()
    waitComposeCondition { vm.wishlistLinkImportState.value.activeWebViewDraftId == afterFirst[1].draftId }
    composeRule.onNodeWithTag("store_webview_use_page_button").performClick()
    waitComposeCondition { vm.wishlistLinkImportState.value.activeWebViewDraftId == null }

    val afterSecond = vm.wishlistLinkImportState.value.drafts
    assertEquals(ImportDraftStatus.READY, afterSecond[0].status)
    assertEquals(ImportDraftStatus.READY, afterSecond[1].status)
    assertEquals("Figura Dos 1/12", afterSecond[1].title)
  }

  @Test
  fun t06_invalidOrNonHttpsUrls_stayTerminalFailedWithoutCaptureButton_andCookieFilterStaysCurrencyOnly() {
    val drafts = kotlinx.coroutines.runBlocking {
      WishlistLinkImporter.fetchAndParseBatch(
        urls = listOf(
          "http://www.nin-nin-game.com/en/item.html",
          "https://127.0.0.1/private.html",
          "https://localhost/admin"
        ),
        defaultType = "PREORDER",
        defaultPreorderDate = "2026-12-16",
        existingWishlist = emptyList(),
        existingStores = emptyList(),
        fetcher = { _ -> throw SocketTimeoutException("should not connect") },
        delayMsBetweenSameDomain = 0L,
        allowBrowserCaptureFallback = true
      )
    }

    assertEquals(3, drafts.size)
    drafts.forEach { d ->
      assertEquals(ImportDraftStatus.FAILED, d.status)
      assertFalse(d.isValidToSave)
    }

    // Cookies: solo moneda permitida (nunca sesión/auth/token)
    val jar = PersistentDomainCurrencyCookieJar(SharedPrefsDomainCurrencyCookieStorage(context))
    jar.saveCurrencyCookiesFromWebViewHeader(
      "https://www.nin-nin-game.com/en/item.html",
      "id_currency=3; PHPSESSID=secret123; auth_token=tok999"
    )
    val stored = jar.snapshotCurrencyCookiesForUrl("https://www.nin-nin-game.com/en/item.html")
    assertEquals(1, stored.size)
    assertEquals("id_currency", stored.single().name)
    assertEquals("3", stored.single().value)

    // En UI, un draft FAILED por URL no-HTTPS no muestra "Abrir tienda y capturar"
    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    vm.wishlistDelayMsBetweenSameDomainForTests = 0L
    composeRule.setContent {
      val mainUiState = vm.uiState.collectAsState().value
      val importState = vm.wishlistLinkImportState.collectAsState().value
      MyApplicationTheme {
        WishlistScreen(
          state = mainUiState,
          onRefreshRates = {},
          onConvertToMxn = { amt, _ -> amt },
          onSaveItem = {},
          onDeleteItem = {},
          onAcquireItem = { _, _, _ -> },
          onReopenItem = {},
          linkImportState = importState,
          onOpenLinkImporter = { vm.openWishlistLinkImporter(it) },
          onLinkImportInputChanged = { vm.updateWishlistImportInputText(it) },
          onStartLinkFetch = { vm.startWishlistLinkFetch() }
        )
      }
    }

    composeRule.onNodeWithTag("open_link_importer_button").performClick()
    composeRule.onNodeWithTag("link_import_urls_input")
      .performTextInput("http://www.nin-nin-game.com/en/item.html")
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()
    waitComposeCondition { vm.wishlistLinkImportState.value.hasParsedBatch }

    composeRule.onNodeWithText("Fallidos: 1").assertIsDisplayed()
    composeRule.onNodeWithTag("import_draft_open_store_webview_0").assertDoesNotExist()
    composeRule.onNodeWithText("Abrir tienda y capturar").assertDoesNotExist()
  }

  @Test
  fun t07_versionBumpedTo625Code35AndDbRemainsV11WithoutMigration() {
    assertTrue(BuildConfig.VERSION_NAME.startsWith("6.2."))
    assertTrue(BuildConfig.VERSION_CODE >= 35)
    assertEquals(11, FlujoControlDatabase.CURRENT_VERSION)
  }
}
