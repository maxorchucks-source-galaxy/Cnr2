package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.FlujoControlDatabase
import com.example.domain.FetchHtmlResult
import com.example.domain.ImportDraftStatus
import com.example.domain.ImportedWishlistDraft
import com.example.domain.PersistentDomainCurrencyCookieJar
import com.example.domain.SharedPrefsDomainCurrencyCookieStorage
import com.example.domain.SharedPrefsStoreCurrencyPrefs
import com.example.domain.SharedPrefsStoreWebViewViewModePrefs
import com.example.domain.StoreWebViewMode
import com.example.domain.StoreWebViewPolicy
import com.example.domain.WebViewExtractedSnapshot
import com.example.domain.WebViewPageProbeResult
import com.example.domain.WishlistLinkImporter
import com.example.ui.screens.WishlistScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.MainViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Ronda 6.2.24 (versionCode 34 / BD v11):
 * Extracción estructurada unificada (visible DOM manda sobre meta vieja), fecha PRE-ORDER DD/MM/AAAA,
 * vista Escritorio con viewport 1280 px real y Móvil por defecto, detección de capa oscura,
 * diagnóstico por fases y pie fijo sin recortes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseWebViewTienda624Test {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var db: FlujoControlDatabase

  @Before
  fun setup() {
    context = ApplicationProvider.getApplicationContext()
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

  @Test
  fun t01_ninNin_staleUsdMetaWithVisibleOurPriceJpyAndPreorderDate_resolvesReady6699Jpy20270831() {
    val ninNinHtmlWithStaleUsdMeta = """
      <!doctype html>
      <html>
      <head>
        <title>Nendoroid 3224 - Nin-Nin Game</title>
        <meta property="og:title" content="Nendoroid 3224 Test" />
        <meta property="product:price:amount" content="42.99" />
        <meta property="product:price:currency" content="USD" />
      </head>
      <body>
        <main id="center_column">
          <h1 class="product-short-desc-title">Nendoroid 3224 Test</h1>
          <div id="our_price_display" content="42.99">¥6,699</div>
          <div class="preorder_date_box">
            <span class="status-box-label">PRE-ORDER</span>
            <span class="status-box-date">31/08/2027</span>
          </div>
        </main>
      </body>
      </html>
    """.trimIndent()

    val draftInitial = ImportedWishlistDraft(
      draftId = "d-3224",
      originalUrl = "https://www.nin-nin-game.com/en/nendoroids/3224.html",
      finalUrl = "https://www.nin-nin-game.com/en/nendoroids/3224.html",
      normalizedUrl = "https://www.nin-nin-game.com/en/nendoroids/3224.html",
      status = ImportDraftStatus.NEEDS_REVIEW,
      isJpyLockedStore = true,
      currency = "JPY"
    )

    val updated = WishlistLinkImporter.applyWebViewHtmlToDraft(
      existingDraft = draftInitial,
      pageUrl = "https://www.nin-nin-game.com/en/nendoroids/3224.html",
      html = ninNinHtmlWithStaleUsdMeta,
      existingWishlist = emptyList(),
      existingStores = emptyList()
    )

    assertEquals(ImportDraftStatus.READY, updated.status)
    assertEquals("JPY", updated.currency)
    assertEquals("6699", updated.priceText)
    assertEquals("2027-08-31", updated.releaseDate)
    assertFalse(updated.reviewPrice)
    assertFalse(updated.reviewCurrency)
    assertTrue(updated.isValidToSave)
  }

  @Test
  fun t02_ninNin_visibleUsdWithStaleJpyMeta_staysInReviewWithEmptyPriceAndClearReason() {
    val ninNinHtmlVisibleUsdStaleJpyMeta = """
      <!doctype html>
      <html>
      <head>
        <meta property="og:title" content="Nendoroid 3224 Test" />
        <meta property="product:price:amount" content="6699" />
        <meta property="product:price:currency" content="JPY" />
      </head>
      <body>
        <main id="center_column">
          <h1 class="product-short-desc-title">Nendoroid 3224 Test</h1>
          <div id="our_price_display" content="6699">$42.99 USD</div>
        </main>
      </body>
      </html>
    """.trimIndent()

    val draftInitial = ImportedWishlistDraft(
      draftId = "d-usd",
      originalUrl = "https://www.nin-nin-game.com/en/nendoroids/3224.html",
      finalUrl = "https://www.nin-nin-game.com/en/nendoroids/3224.html",
      normalizedUrl = "https://www.nin-nin-game.com/en/nendoroids/3224.html",
      status = ImportDraftStatus.NEEDS_REVIEW,
      isJpyLockedStore = true,
      currency = "JPY"
    )

    val updated = WishlistLinkImporter.applyWebViewHtmlToDraft(
      existingDraft = draftInitial,
      pageUrl = "https://www.nin-nin-game.com/en/nendoroids/3224.html",
      html = ninNinHtmlVisibleUsdStaleJpyMeta,
      existingWishlist = emptyList(),
      existingStores = emptyList()
    )

    assertEquals(ImportDraftStatus.NEEDS_REVIEW, updated.status)
    assertEquals("", updated.priceText)
    assertEquals("JPY", updated.currency)
    assertTrue(updated.reviewPrice)
    assertTrue(updated.reviewCurrency)
    assertTrue(updated.reviewReason?.contains("USD") == true)
    assertFalse(updated.isValidToSave)
  }

  @Test
  fun t03_chipAndDraftUseSameUnifiedExtraction_viaStructuredSnapshot() {
    val snapshot = WebViewExtractedSnapshot(
      url = "https://www.nin-nin-game.com/en/nendoroids/3224.html",
      title = "Nendoroid 3224",
      priceText = "¥6,699",
      currencyText = "JPY",
      releaseDateText = "PRE-ORDER 31/08/2027",
      storeStatusText = "PRE-ORDER",
      imageUrl = "https://www.nin-nin-game.com/img/3224.jpg",
      metaPrice = "42.99",
      metaCurrency = "USD",
      selectedCurrency = "JPY",
      hasProductContent = true,
      hasDarkOverlay = false
    )

    val probe = StoreWebViewPolicy.resolveProbeFromSnapshot(snapshot, isJpyLockedStore = true)
    assertTrue(probe.isJpyDetected)
    assertEquals("JPY", probe.detectedCurrency)
    assertEquals("¥6,699", probe.detectedPriceDisplay)
    assertEquals("Detectado: ¥6,699 JPY", probe.formattedChipText)

    // Incluso si el respaldo HTML aún trae meta vieja o le falta bloque, el snapshot y el chip transfieren exactamente 6699 JPY
    val staleMinimalHtml = """
      <!doctype html><html><head>
      <meta property="og:title" content="Nendoroid 3224" />
      <meta property="product:price:amount" content="42.99" />
      <meta property="product:price:currency" content="USD" />
      </head><body></body></html>
    """.trimIndent()

    val draftInitial = ImportedWishlistDraft(
      draftId = "d-snap",
      originalUrl = "https://www.nin-nin-game.com/en/nendoroids/3224.html",
      finalUrl = "https://www.nin-nin-game.com/en/nendoroids/3224.html",
      normalizedUrl = "https://www.nin-nin-game.com/en/nendoroids/3224.html",
      status = ImportDraftStatus.NEEDS_REVIEW,
      isJpyLockedStore = true,
      currency = "JPY"
    )

    val updated = WishlistLinkImporter.applyWebViewHtmlToDraft(
      existingDraft = draftInitial,
      pageUrl = snapshot.url,
      html = staleMinimalHtml,
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      extractedSnapshot = snapshot
    )

    assertEquals(ImportDraftStatus.READY, updated.status)
    assertEquals("6699", updated.priceText)
    assertEquals("JPY", updated.currency)
    assertEquals("2027-08-31", updated.releaseDate)
  }

  @Test
  fun t04_desktopModeForcesWidth1280AndMobileRestoresOriginalViewport() {
    assertEquals(
      StoreWebViewMode.MOBILE,
      StoreWebViewPolicy.resolveDefaultViewMode("https://www.nin-nin-game.com/en/nendoroids/3224.html", "USD", null)
    )
    val desktopJs = StoreWebViewPolicy.buildViewportOverrideScript(isDesktop = true, scalePercent = 50)
    assertTrue(desktopJs.contains("width=1280"))
    assertTrue(desktopJs.contains("initial-scale="))
    assertTrue(desktopJs.contains("data-fc-orig-viewport"))
    assertTrue(desktopJs.contains("minWidth = '1280px'"))

    val mobileJs = StoreWebViewPolicy.buildViewportOverrideScript(isDesktop = false, scalePercent = 0)
    assertTrue(mobileJs.contains("data-fc-orig-viewport"))
    assertTrue(mobileJs.contains("width=device-width, initial-scale=1.0"))
    assertTrue(mobileJs.contains("minWidth = ''"))
  }

  @Test
  fun t05_composeUi_darkOverlayDetected_showsCloseMenuButton_fullFooterAndPhaseDiagnostics() {
    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    vm.storeCurrencyPrefsForTests = SharedPrefsStoreCurrencyPrefs(context)
    vm.wishlistDelayMsBetweenSameDomainForTests = 0L

    val ninUsdHtml = """
      <!doctype html><html><head><meta property="og:title" content="Nendoroid 3224" /></head>
      <body><h1>Nendoroid 3224</h1><span id="our_price_display">$42.99 USD</span></body></html>
    """.trimIndent()
    vm.wishlistHtmlFetcherForTests = { u -> FetchHtmlResult(u, ninUsdHtml) }

    val jpySnapshot = WebViewExtractedSnapshot(
      url = "https://www.nin-nin-game.com/en/nendoroids/3224.html",
      title = "Nendoroid 3224",
      priceText = "¥6,699",
      currencyText = "JPY",
      releaseDateText = "31/08/2027",
      storeStatusText = "PRE-ORDER",
      metaPrice = "42.99",
      metaCurrency = "USD",
      selectedCurrency = "JPY",
      hasProductContent = true,
      hasDarkOverlay = true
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
          webViewTestHtmlProvider = { Triple(jpySnapshot.url, ninUsdHtml, "id_currency=3") },
          webViewTestPageProbeOverride = {
            StoreWebViewPolicy.resolveProbeFromSnapshot(jpySnapshot, isJpyLockedStore = true)
          },
          webViewTestSnapshotProvider = { jpySnapshot to ninUsdHtml }
        )
      }
    }

    composeRule.onNodeWithTag("open_link_importer_button").performClick()
    composeRule.onNodeWithTag("link_import_urls_input")
      .performTextInput("https://www.nin-nin-game.com/en/nendoroids/3224.html")
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()

    waitComposeCondition { vm.wishlistLinkImportState.value.hasParsedBatch }
    composeRule.onNodeWithTag("import_draft_open_store_webview_0").performScrollTo().performClick()
    composeRule.waitForIdle()

    // Pantalla completa, botones del pie completos y visibles, diagnóstico de fases y botón de capa oscura
    composeRule.onNodeWithTag("store_webview_fullscreen_surface").assertIsDisplayed()
    composeRule.onNodeWithTag("store_webview_close_overlay_button").assertIsDisplayed()
    composeRule.onNodeWithText("Cerrar menú de la tienda").assertIsDisplayed()
    composeRule.onNodeWithTag("store_webview_phase_diagnostic").assertIsDisplayed()
    composeRule.onNodeWithTag("store_webview_detected_chip").assertIsDisplayed()
    composeRule.onNodeWithText("Detectado: ¥6,699 JPY").assertIsDisplayed()
    composeRule.onNodeWithTag("store_webview_cancel_button").assertIsDisplayed().assertIsEnabled()
    composeRule.onNodeWithTag("store_webview_use_page_button").assertIsDisplayed().assertIsEnabled()

    // Al tocar "Usar esta página", el chip y el borrador reflejan exactamente 6699 JPY y 2027-08-31 sin guardar en Room
    composeRule.onNodeWithTag("store_webview_use_page_button").performClick()
    waitComposeCondition { vm.wishlistLinkImportState.value.activeWebViewDraftId == null }
    val draft = vm.wishlistLinkImportState.value.drafts.single()
    assertEquals(ImportDraftStatus.READY, draft.status)
    assertEquals("6699", draft.priceText)
    assertEquals("JPY", draft.currency)
    assertEquals("2027-08-31", draft.releaseDate)
  }

  @Test
  fun t06_forgetStoreCurrency_clearsOnlyTargetDomainAndPreservesOthers() {
    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    val jar = PersistentDomainCurrencyCookieJar(SharedPrefsDomainCurrencyCookieStorage(context))
    val prefs = SharedPrefsStoreCurrencyPrefs(context)
    vm.storeCurrencyCookieJarForTests = jar
    vm.storeCurrencyPrefsForTests = prefs

    jar.saveCurrencyCookiesFromWebViewHeader("https://www.nin-nin-game.com/en/item.html", "id_currency=3")
    jar.saveCurrencyCookiesFromWebViewHeader("https://www.hlj.com/item", "hlj_currency=JPY")
    prefs.savePreferredJpyRule("nin-nin-game.com", "SubmitCurrency=1&id_currency=3")
    prefs.savePreferredJpyRule("hlj.com", "currency=JPY")

    vm.forgetStoreCurrencyForUrl("https://www.nin-nin-game.com/en/item.html")

    assertTrue(jar.snapshotCurrencyCookiesForUrl("https://www.nin-nin-game.com/en/item.html").isEmpty())
    assertEquals(null, prefs.getPreferredJpyRule("nin-nin-game.com"))
    assertEquals(1, jar.snapshotCurrencyCookiesForUrl("https://www.hlj.com/item").size)
    assertEquals("currency=JPY", prefs.getPreferredJpyRule("hlj.com"))
  }

  @Test
  fun t07_versionBumpedTo624Code34AndDbRemainsV11WithoutMigration() {
    assertTrue(BuildConfig.VERSION_NAME.startsWith("6.2."))
    assertTrue(BuildConfig.VERSION_CODE >= 34)
    assertEquals(11, FlujoControlDatabase.CURRENT_VERSION)
  }
}
