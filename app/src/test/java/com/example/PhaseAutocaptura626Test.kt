package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.FlujoControlDatabase
import com.example.domain.DirectFetchFallbackMode
import com.example.domain.FinancialEngine
import com.example.domain.ImportDraftStatus
import com.example.domain.ImportedWishlistDraft
import com.example.domain.SharedPrefsDomainCurrencyCookieStorage
import com.example.domain.SharedPrefsImportFallbackModePrefs
import com.example.domain.SharedPrefsStoreCurrencyPrefs
import com.example.domain.SharedPrefsStoreWebViewViewModePrefs
import com.example.domain.StoreWebViewPolicy
import com.example.domain.WebViewExtractedSnapshot
import com.example.domain.WishlistLinkImporter
import com.example.ui.components.WishlistLinkImportDialog
import com.example.ui.components.WishlistStoreWebViewDialog
import com.example.ui.screens.WishlistScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.MainViewModel
import com.example.viewmodel.WishlistLinkImportUiState
import java.net.SocketTimeoutException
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
 * Ronda 6.2.26 (versionCode 36 / BD v11):
 * Autocaptura al detectar datos completos (estables + espera cancelable de 2s),
 * ventanas y controles sin desbordes ni botones cortados en pantalla chica y texto grande,
 * llenado de todos los campos vacíos sin sobrescribir ediciones del usuario, y cola por lote.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseAutocaptura626Test {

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
      composeRule.mainClock.advanceTimeBy(50L)
      Thread.sleep(25)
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
  fun t01_autoCaptureStableDetection_shows2sCancelBanner_cancelsPerDraftAndCapturesNextWithoutAutoSave() {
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

    val url1 = "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body-1-12.html"
    val url2 = "https://www.nin-nin-game.com/en/scale-figures/67890-other-figure.html"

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
          onLinkImportAutoCaptureChanged = { vm.updateWishlistImportAutoCapture(it) },
          onConfirmSaveImportBatch = { vm.confirmSaveWishlistImportBatch() },
          onOpenDraftWebView = { vm.openWishlistDraftWebView(it) },
          onCloseDraftWebView = { vm.closeWishlistDraftWebView() },
          onUseWebViewPageData = { dId, pUrl, h, ch, snap ->
            vm.applyWebViewPageToDraft(dId, pUrl, h, ch, snap)
          },
          webViewTestPageProbeOverride = { draft ->
            val snap = if (draft.originalUrl.contains("strong-body")) {
              WebViewExtractedSnapshot(
                url = draft.originalUrl,
                title = "Strong Body 1/12 Action Figure",
                priceText = "¥7,608",
                currencyText = "JPY",
                releaseDateText = "PRE-ORDER 2027/06/30",
                storeStatusText = "PRE-ORDER",
                imageUrl = "https://www.nin-nin-game.com/12345-large_default/strong-body.jpg",
                selectedCurrency = "JPY",
                hasProductContent = true
              )
            } else {
              WebViewExtractedSnapshot(
                url = draft.originalUrl,
                title = "Other Figure 1/12",
                priceText = "¥9,200",
                currencyText = "JPY",
                releaseDateText = "PRE-ORDER 2027/09/30",
                storeStatusText = "PRE-ORDER",
                imageUrl = "https://www.nin-nin-game.com/67890-large_default/other.jpg",
                selectedCurrency = "JPY",
                hasProductContent = true
              )
            }
            StoreWebViewPolicy.resolveProbeFromSnapshot(snap, isJpyLockedStore = true)
          }
        )
      }
    }

    composeRule.onNodeWithTag("open_link_importer_button").performClick()

    // Opción persistente activada por defecto
    composeRule.onNodeWithTag("auto_capture_on_detect_switch")
      .performScrollTo()
      .assertIsDisplayed()
      .assertIsOn()

    // Verificar persistencia cuando se apaga y se vuelve a encender
    composeRule.onNodeWithTag("auto_capture_on_detect_switch").performClick()
    assertFalse(SharedPrefsImportFallbackModePrefs(context).isAutoCaptureOnDetectEnabled())
    val vmReloaded = MainViewModel(dao, context.applicationContext as Application)
    vmReloaded.openWishlistLinkImporter()
    assertFalse(vmReloaded.wishlistLinkImportState.value.autoCaptureOnDetect)

    composeRule.onNodeWithTag("auto_capture_on_detect_switch").performClick()
    composeRule.onNodeWithTag("auto_capture_on_detect_switch").assertIsOn()
    assertTrue(SharedPrefsImportFallbackModePrefs(context).isAutoCaptureOnDetectEnabled())

    composeRule.onNodeWithTag("link_import_urls_input")
      .performScrollTo()
      .performTextInput("$url1\n$url2")
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()
    waitComposeCondition { vm.wishlistLinkImportState.value.hasParsedBatch }

    // Abrir enlace 1 -> debe iniciar banner "Datos detectados, capturando…" tras lectura estable
    composeRule.onNodeWithTag("import_draft_open_store_webview_0").performScrollTo().performClick()
    composeRule.mainClock.advanceTimeBy(650L)
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("store_webview_autocapture_banner").assertIsDisplayed()
    composeRule.onNodeWithTag("store_webview_autocapture_cancel_button").assertIsDisplayed()

    // Tocar Cancelar durante la cuenta regresiva detiene la autocaptura solo para este enlace
    composeRule.onNodeWithTag("store_webview_autocapture_cancel_button").performClick()
    composeRule.mainClock.advanceTimeBy(2_600L)
    composeRule.waitForIdle()
    assertTrue(vm.wishlistLinkImportState.value.activeWebViewDraftId != null)
    composeRule.onNodeWithTag("store_webview_autocapture_banner").assertDoesNotExist()
    assertEquals(ImportDraftStatus.NEEDS_BROWSER_CAPTURE, vm.wishlistLinkImportState.value.drafts[0].status)

    // Cerrar navegador sin capturar y abrir enlace 2 -> autocaptura debe seguir activa
    composeRule.onNodeWithTag("store_webview_cancel_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("link_import_drafts_list")
      .performScrollToIndex(1)
    composeRule.onNodeWithTag("import_draft_open_store_webview_1").performScrollTo().performClick()

    composeRule.mainClock.advanceTimeBy(650L)
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("store_webview_autocapture_banner").assertIsDisplayed()

    // Avanzar los 2s sin cancelar -> captura automáticamente, cierra WebView y llena borrador
    composeRule.mainClock.advanceTimeBy(2_500L)
    waitComposeCondition { vm.wishlistLinkImportState.value.activeWebViewDraftId == null }

    val draft2 = vm.wishlistLinkImportState.value.drafts[1]
    assertEquals(ImportDraftStatus.READY, draft2.status)
    assertNull(draft2.errorMessage)
    assertEquals("Other Figure 1/12", draft2.title)
    assertEquals("9200", draft2.priceText)
    assertEquals("JPY", draft2.currency)
    assertEquals("2027-09-30", draft2.releaseDate)
    assertEquals("https://www.nin-nin-game.com/67890-large_default/other.jpg", draft2.imageUrl)
    composeRule.onNodeWithText("Listos: 1").assertIsDisplayed()
    composeRule.onNodeWithText("Guardar 1").assertIsDisplayed()
    // Jamás auto-guarda en BD sin confirmación explícita
    assertEquals(0, kotlinx.coroutines.runBlocking { dao.getAllWishlistList().size })
  }

  @Test
  fun t02_autoCaptureWithoutReleaseDate_capturesAnywayAndLeavesOnlyDateInReview() {
    SharedPrefsImportFallbackModePrefs(context).saveFallbackMode(DirectFetchFallbackMode.ASK_ME)
    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    vm.wishlistDelayMsBetweenSameDomainForTests = 0L
    vm.wishlistHtmlFetcherForTests = { _ -> throw SocketTimeoutException("timed out") }

    val noDateUrl = "https://www.nin-nin-game.com/en/scale-figures/777-strong-body-sin-fecha.html"
    val snapNoDate = WebViewExtractedSnapshot(
      url = noDateUrl,
      title = "Strong Body 1/12 Sin Fecha",
      priceText = "¥7,608",
      currencyText = "JPY",
      releaseDateText = "",
      imageUrl = "https://www.nin-nin-game.com/777-large_default/strong-body.jpg",
      selectedCurrency = "JPY",
      hasProductContent = true
    )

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
          webViewTestPageProbeOverride = {
            StoreWebViewPolicy.resolveProbeFromSnapshot(snapNoDate, isJpyLockedStore = true)
          }
        )
      }
    }

    composeRule.onNodeWithTag("open_link_importer_button").performClick()
    composeRule.onNodeWithTag("link_import_urls_input").performTextInput(noDateUrl)
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()
    waitComposeCondition { vm.wishlistLinkImportState.value.hasParsedBatch }

    composeRule.onNodeWithTag("import_draft_open_store_webview_0").performScrollTo().performClick()
    composeRule.mainClock.advanceTimeBy(3_200L)
    waitComposeCondition { vm.wishlistLinkImportState.value.activeWebViewDraftId == null }

    val draft = vm.wishlistLinkImportState.value.drafts.single()
    assertEquals(ImportDraftStatus.NEEDS_REVIEW, draft.status)
    assertEquals("Strong Body 1/12 Sin Fecha", draft.title)
    assertEquals("7608", draft.priceText)
    assertEquals("JPY", draft.currency)
    assertEquals("https://www.nin-nin-game.com/777-large_default/strong-body.jpg", draft.imageUrl)
    assertFalse(draft.reviewTitle)
    assertFalse(draft.reviewPrice)
    assertFalse(draft.reviewCurrency)
    assertTrue(draft.reviewDate)
    assertEquals(listOf("Fecha de lanzamiento"), draft.missingCaptureFields)
    assertEquals(0, kotlinx.coroutines.runBlocking { dao.getAllWishlistList().size })
  }

  @Test
  fun t03_nonJpyCurrencyOnJapaneseStore_neverAutoCapturesAndKeepsYenButtonVisible() {
    SharedPrefsImportFallbackModePrefs(context).saveFallbackMode(DirectFetchFallbackMode.ASK_ME)
    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    vm.wishlistDelayMsBetweenSameDomainForTests = 0L
    vm.wishlistHtmlFetcherForTests = { _ -> throw SocketTimeoutException("timed out") }

    val usdUrl = "https://www.nin-nin-game.com/en/scale-figures/888-strong-body-usd.html"
    val usdSnap = WebViewExtractedSnapshot(
      url = usdUrl,
      title = "Strong Body 1/12",
      priceText = "$52.99",
      currencyText = "USD",
      selectedCurrency = "USD",
      hasProductContent = true
    )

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
          onStartLinkFetch = { vm.startWishlistLinkFetch() },
          onOpenDraftWebView = { vm.openWishlistDraftWebView(it) },
          onUseWebViewPageData = { dId, pUrl, h, ch, snap ->
            vm.applyWebViewPageToDraft(dId, pUrl, h, ch, snap)
          },
          webViewTestPageProbeOverride = {
            StoreWebViewPolicy.resolveProbeFromSnapshot(usdSnap, isJpyLockedStore = true)
          }
        )
      }
    }

    composeRule.onNodeWithTag("open_link_importer_button").performClick()
    composeRule.onNodeWithTag("link_import_urls_input").performTextInput(usdUrl)
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()
    waitComposeCondition { vm.wishlistLinkImportState.value.hasParsedBatch }

    composeRule.onNodeWithTag("import_draft_open_store_webview_0").performScrollTo().performClick()
    composeRule.mainClock.advanceTimeBy(4_000L)
    composeRule.waitForIdle()

    // Sigue en el navegador sin autocapturar y con botón ¥ JPY disponible
    assertTrue(vm.wishlistLinkImportState.value.activeWebViewDraftId != null)
    composeRule.onNodeWithTag("store_webview_autocapture_banner").assertDoesNotExist()
    composeRule.onNodeWithTag("store_webview_fix_jpy_button").assertIsDisplayed().assertIsEnabled()
    composeRule.onNodeWithTag("store_webview_detected_chip").assertIsDisplayed()
    composeRule.onNodeWithText("Detectado: $52.99 USD (no es JPY)").assertIsDisplayed()
  }

  @Test
  fun t04_capturePreservesUserEditedFieldsAndFillsAllEmptyFieldsWithSummary() {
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

    val rawUrl = "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html?utm_source=test"
    val cleanUrl = "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html"
    val snap = WebViewExtractedSnapshot(
      url = cleanUrl,
      title = "Strong Body 1/12 Action Figure (Web)",
      priceText = "¥7,608",
      currencyText = "JPY",
      releaseDateText = "PRE-ORDER 2027/06/30",
      storeStatusText = "PRE-ORDER",
      imageUrl = "https://www.nin-nin-game.com/12345-large_default/strong-body.jpg",
      selectedCurrency = "JPY",
      hasProductContent = true
    )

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
          onUpdateImportDraft = { id, tr -> vm.updateWishlistImportDraft(id, tr) },
          onOpenDraftWebView = { vm.openWishlistDraftWebView(it) },
          onCloseDraftWebView = { vm.closeWishlistDraftWebView() },
          onUseWebViewPageData = { dId, pUrl, h, ch, s ->
            vm.applyWebViewPageToDraft(dId, pUrl, h, ch, s)
          },
          webViewTestPageProbeOverride = {
            StoreWebViewPolicy.resolveProbeFromSnapshot(snap, isJpyLockedStore = true)
          }
        )
      }
    }

    composeRule.onNodeWithTag("open_link_importer_button").performClick()
    composeRule.onNodeWithTag("link_import_urls_input").performTextInput(rawUrl)
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()
    waitComposeCondition { vm.wishlistLinkImportState.value.hasParsedBatch }

    val draftId = vm.wishlistLinkImportState.value.drafts.single().draftId
    // Simulamos campos vacíos (ej. fecha pre-orden borrada) y edición manual en título y notas
    vm.updateWishlistImportDraft(draftId) { it.copy(preorderDate = "", store = "") }

    composeRule.onNodeWithTag("import_draft_title_0").performScrollTo().performTextClearance()
    composeRule.onNodeWithTag("import_draft_title_0").performTextInput("Strong Body Edición Especial")
    composeRule.onNodeWithTag("import_draft_notes_0").performScrollTo().performTextInput("Nota manual del usuario")

    // Abrir tienda y esperar autocaptura completa
    composeRule.onNodeWithTag("import_draft_open_store_webview_0").performScrollTo().performClick()
    composeRule.mainClock.advanceTimeBy(3_200L)
    waitComposeCondition { vm.wishlistLinkImportState.value.activeWebViewDraftId == null }

    val merged = vm.wishlistLinkImportState.value.drafts.single()
    assertEquals(ImportDraftStatus.READY, merged.status)
    assertNull(merged.errorMessage)
    // Conserva los campos editados por el usuario
    assertEquals("Strong Body Edición Especial", merged.title)
    assertEquals("Nota manual del usuario", merged.notes)
    // Rellena todos los demás campos vacíos
    assertEquals("Nin-Nin Game", merged.store)
    assertEquals("7608", merged.priceText)
    assertEquals("JPY", merged.currency)
    assertEquals("2027-06-30", merged.releaseDate)
    assertEquals(FinancialEngine.todayISO(), merged.preorderDate)
    assertEquals(cleanUrl, merged.finalUrl)
    assertEquals("https://www.nin-nin-game.com/12345-large_default/strong-body.jpg", merged.imageUrl)
    assertEquals("PRE-ORDER", merged.storeStatus)

    // Resumen breve de captura visible en la tarjeta + Listos: 1 + Guardar 1
    composeRule.onNodeWithTag("import_draft_capture_summary_0").performScrollTo().assertIsDisplayed()
    assertTrue(merged.lastCaptureSummary?.contains("¥7,608 JPY") == true)
    assertTrue(merged.lastCaptureSummary?.contains("2027/06/30") == true)
    assertTrue(merged.lastCaptureSummary?.contains("imagen ✓") == true)
    composeRule.onNodeWithText("Listos: 1").assertIsDisplayed()
    composeRule.onNodeWithText("Guardar 1").assertIsDisplayed()

    // Caso adicional: si notas no fue editado, registra la nota de lectura desde navegador
    val uneditedDraft = ImportedWishlistDraft(
      draftId = "d-note",
      originalUrl = cleanUrl,
      finalUrl = cleanUrl,
      normalizedUrl = cleanUrl,
      status = ImportDraftStatus.NEEDS_BROWSER_CAPTURE,
      directFetchPhaseCode = "Timeout",
      store = "Nin-Nin Game",
      isJpyLockedStore = true
    )
    val autoMerged = WishlistLinkImporter.applyWebViewHtmlToDraft(
      existingDraft = uneditedDraft,
      pageUrl = cleanUrl,
      html = "<html></html>",
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      extractedSnapshot = snap
    )
    assertTrue(autoMerged.notes.contains("Capturado desde navegador; lectura directa falló"))
  }

  @Test
  fun t05_compactPhoneLargeFontLayout_allButtonsAndControlsReachableNoOverflow_batchNextAndVersion() {
    val snapOverlay = WebViewExtractedSnapshot(
      url = "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html",
      title = "Strong Body 1/12 Action Figure Edición Larga Para Probar Texto Grande",
      priceText = "¥7,608",
      currencyText = "JPY",
      releaseDateText = "PRE-ORDER 2027/06/30",
      hasProductContent = true,
      hasDarkOverlay = true
    )

    // 1. Verificar WebView Dialog en pantalla angosta (360dp) con fontScale = 1.3f
    val activeScreen = androidx.compose.runtime.mutableStateOf("WEBVIEW")
    composeRule.setContent {
      val baseDensity = LocalDensity.current
      CompositionLocalProvider(
        LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
      ) {
        MyApplicationTheme {
          if (activeScreen.value == "WEBVIEW") {
            WishlistStoreWebViewDialog(
              initialUrl = "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html",
              draftTitle = "Strong Body 1/12",
              draftId = "d-geo",
              autoCaptureOnDetect = false,
              testPageProbeOverride = {
                StoreWebViewPolicy.resolveProbeFromSnapshot(snapOverlay, isJpyLockedStore = true)
              },
              testSnapshotProvider = { snapOverlay to "<html></html>" },
              onDismiss = {},
              onUsePageData = { _, _, _, _ -> }
            )
          } else {
            WishlistLinkImportDialog(
              state = WishlistLinkImportUiState(
                isOpen = true,
                rawUrlsText = "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html",
                drafts = listOf(
                  ImportedWishlistDraft(
                    draftId = "d-1",
                    originalUrl = "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html",
                    finalUrl = "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html",
                    normalizedUrl = "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html",
                    status = ImportDraftStatus.READY,
                    title = "Strong Body 1/12",
                    store = "Nin-Nin Game",
                    priceText = "7608",
                    currency = "JPY",
                    releaseDate = "2027-06-30",
                    isJpyLockedStore = true
                  )
                ),
                hasParsedBatch = true
              ),
              existingStores = emptyList(),
              onConvertToMxn = { amt, _ -> amt },
              onDismiss = {},
              onInputChanged = {},
              onTypeChanged = {},
              onPreorderDateChanged = {},
              onStartFetch = {},
              onCancelFetch = {},
              onUpdateDraft = { _, _ -> },
              onRemoveDraft = {},
              onConfirmSave = {}
            )
          }
        }
      }
    }

    composeRule.waitForIdle()
    val scaffoldBounds = composeRule.onNodeWithTag("store_webview_scaffold").getUnclippedBoundsInRoot()
    val minFooterDp = 52.dp

    // Controles del navegador no deben salirse por la derecha en 360dp con fontScale 1.3
    listOf(
      "store_webview_mode_mobile",
      "store_webview_mode_desktop",
      "store_webview_fix_jpy_button",
      "store_webview_jump_to_price_button",
      "store_webview_close_overlay_button"
    ).forEach { tag ->
      composeRule.onNodeWithTag(tag).assertIsDisplayed()
      val b = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()
      assertTrue("$tag se salió a la derecha: ${b.right} > ${scaffoldBounds.right}", b.right <= scaffoldBounds.right + 1.dp)
      assertTrue("$tag se salió a la izquierda: ${b.left} < ${scaffoldBounds.left}", b.left >= scaffoldBounds.left - 1.dp)
    }

    // Botones del footer del navegador alcanzan >= 52dp y caben completamente dentro del Scaffold
    listOf("store_webview_cancel_button", "store_webview_use_page_button").forEach { tag ->
      val node = composeRule.onNodeWithTag(tag)
      node.assertIsDisplayed().assertIsEnabled()
      val b = node.getUnclippedBoundsInRoot()
      assertTrue("$tag altura < 52dp (${b.bottom - b.top})", (b.bottom - b.top) >= minFooterDp - 0.5.dp)
      assertTrue("$tag cortado abajo: ${b.bottom} > ${scaffoldBounds.bottom}", b.bottom <= scaffoldBounds.bottom + 1.dp)
      assertTrue("$tag cortado derecha: ${b.right} > ${scaffoldBounds.right}", b.right <= scaffoldBounds.right + 1.dp)
    }

    // 2. Verificar Link Import Dialog footer con fontScale = 1.3f
    activeScreen.value = "IMPORT_FORM"
    composeRule.waitForIdle()
    val importScaffold = composeRule.onNodeWithTag("link_import_dialog_scaffold").getUnclippedBoundsInRoot()
    listOf("link_import_footer_close_button", "confirm_save_import_batch_button").forEach { tag ->
      val node = composeRule.onNodeWithTag(tag)
      node.assertIsDisplayed().assertIsEnabled()
      val b = node.getUnclippedBoundsInRoot()
      assertTrue("$tag altura < 52dp (${b.bottom - b.top})", (b.bottom - b.top) >= minFooterDp - 0.5.dp)
      assertTrue("$tag cortado abajo: ${b.bottom} > ${importScaffold.bottom}", b.bottom <= importScaffold.bottom + 1.dp)
      assertTrue("$tag cortado derecha: ${b.right} > ${importScaffold.right}", b.right <= importScaffold.right + 1.dp)
    }

    // 3. Verificar cola por lote ("Capturar siguiente") no abre automáticamente el siguiente enlace
    val queueVm = MainViewModel(db.dao(), context.applicationContext as Application)
    queueVm.wishlistDelayMsBetweenSameDomainForTests = 0L
    queueVm.wishlistHtmlFetcherForTests = { _ -> throw SocketTimeoutException("timed out") }
    queueVm.openWishlistLinkImporter()
    queueVm.updateWishlistImportFallbackMode(com.example.domain.DirectFetchFallbackMode.AUTO_BROWSER)
    queueVm.updateWishlistImportInputText(
      "https://www.nin-nin-game.com/en/scale-figures/item-one.html\nhttps://www.nin-nin-game.com/en/scale-figures/item-two.html"
    )
    queueVm.startWishlistLinkFetch()
    waitComposeCondition { queueVm.wishlistLinkImportState.value.activeWebViewDraftId != null }
    val firstId = queueVm.wishlistLinkImportState.value.activeWebViewDraftId!!
    queueVm.applyWebViewPageToDraft(
      draftId = firstId,
      pageUrl = "https://www.nin-nin-game.com/en/scale-figures/item-one.html",
      rawHtml = "<html></html>",
      cookieHeader = null,
      extractedSnapshot = snapOverlay
    )
    assertNull(queueVm.wishlistLinkImportState.value.activeWebViewDraftId)
    assertTrue(queueVm.wishlistLinkImportState.value.nextQueuedDraftPromptId != null)
    queueVm.openNextQueuedBrowserDraft()
    assertTrue(queueVm.wishlistLinkImportState.value.activeWebViewDraftId != null)

    // 4. Versión >= 6.2.26 / code >= 36 / BD v11 intacta
    assertTrue(BuildConfig.VERSION_NAME.startsWith("6.2."))
    assertTrue(BuildConfig.VERSION_CODE >= 36)
    assertEquals(11, FlujoControlDatabase.CURRENT_VERSION)
  }
}
