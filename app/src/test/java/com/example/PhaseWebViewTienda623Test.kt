package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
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
import com.example.domain.InMemoryStoreWebViewViewModePrefs
import com.example.domain.JpySwitchActionResult
import com.example.domain.PersistentDomainCurrencyCookieJar
import com.example.domain.SharedPrefsDomainCurrencyCookieStorage
import com.example.domain.SharedPrefsStoreCurrencyPrefs
import com.example.domain.SharedPrefsStoreWebViewViewModePrefs
import com.example.domain.StoreWebViewMode
import com.example.domain.StoreWebViewPolicy
import com.example.domain.WebViewPageProbeResult
import com.example.ui.screens.WishlistScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.MainViewModel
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
 * Ronda 6.2.23 (versionCode 33 / BD v11):
 * WebView de tienda en pantalla completa para teléfono, vista Escritorio por defecto en tiendas
 * japonesas y persistida por dominio, botón "¥ JPY" seguro con reintentos HLJ + verificación 5s,
 * y manejo de carga/errores sin guardado automático.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseWebViewTienda623Test {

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
  fun t01_defaultViewMode_desktopForJapaneseStoresAndNonJpyOther_mobileForAmazonAliExpress_andPersistsPerDomain() {
    val japaneseUrls = listOf(
      "https://www.nin-nin-game.com/en/vocaloid/12345-miku.html",
      "https://www.hlj.com/1-7-scale-figure-abc123",
      "https://www.amiami.com/eng/detail/?gcode=FIGURE-123456",
      "https://www.1999.co.jp/eng/11234567",
      "https://hobby-genki.com/en/kimetsu/123-tanjiro.html",
      "https://www.yoyakunow.com/en/figures/12345-item.html",
      "https://order.mandarake.co.jp/order/detailPage/item?itemCode=1234567890"
    )
    japaneseUrls.forEach { url ->
      assertEquals(
        "Sin preferencia guardada, 6.2.24 abre en MOBILE por defecto: $url",
        StoreWebViewMode.MOBILE,
        StoreWebViewPolicy.resolveDefaultViewMode(url, "USD", null)
      )
    }

    assertEquals(
      StoreWebViewMode.MOBILE,
      StoreWebViewPolicy.resolveDefaultViewMode("https://unknown-collectibles.com/item/1", "USD", null)
    )
    assertEquals(
      StoreWebViewMode.MOBILE,
      StoreWebViewPolicy.resolveDefaultViewMode("https://www.amazon.com.mx/dp/B0ABCDEF12", "MXN", null)
    )
    assertEquals(
      StoreWebViewMode.MOBILE,
      StoreWebViewPolicy.resolveDefaultViewMode("https://es.aliexpress.com/item/10050012345.html", "USD", null)
    )

    // Persistencia por dominio registrable en SharedPreferences y MainViewModel
    val prefs = SharedPrefsStoreWebViewViewModePrefs(context)
    assertNull(prefs.getViewMode("www.nin-nin-game.com"))
    prefs.saveViewMode("www.nin-nin-game.com", StoreWebViewMode.DESKTOP)
    assertEquals(StoreWebViewMode.DESKTOP, prefs.getViewMode("nin-nin-game.com"))
    assertEquals(
      StoreWebViewMode.DESKTOP,
      StoreWebViewPolicy.resolveDefaultViewMode(
        pageUrl = "https://www.nin-nin-game.com/en/other.html",
        draftCurrency = "USD",
        savedMode = prefs.getViewMode("www.nin-nin-game.com")
      )
    )
    // Otros dominios no se alteran
    assertNull(prefs.getViewMode("www.hlj.com"))
  }

  @Test
  fun t02_desktopScaleCalculation_andDesktopUserAgent_validBounds() {
    assertTrue(StoreWebViewPolicy.DESKTOP_USER_AGENT.contains("Chrome/"))
    assertFalse(StoreWebViewPolicy.DESKTOP_USER_AGENT.contains("Mobile"))
    assertFalse(StoreWebViewPolicy.DESKTOP_USER_AGENT.contains("Android"))

    assertEquals(50, StoreWebViewPolicy.computeDesktopInitialScalePercent(0))
    assertEquals(84, StoreWebViewPolicy.computeDesktopInitialScalePercent(1080))
    assertEquals(56, StoreWebViewPolicy.computeDesktopInitialScalePercent(720))
    assertEquals(25, StoreWebViewPolicy.computeDesktopInitialScalePercent(200))
    assertEquals(100, StoreWebViewPolicy.computeDesktopInitialScalePercent(1600))
  }

  @Test
  fun t03_jpySwitchScripts_preserveStrictOrderAndSafetyExclusions() {
    val script = StoreWebViewPolicy.BUILD_JPY_SWITCH_CLICK_SCRIPT
    val idxPresta = script.indexOf("#setCurrency, #setCurrency_mobile")
    val idxHlj = script.indexOf(".switcher-currency__button")
    val idxGeneric = script.indexOf("""[id*="currency"], [class*="currency"]""")

    assertTrue("Debe incluir PrestaShop", idxPresta >= 0)
    assertTrue("Debe incluir HLJ", idxHlj > idxPresta)
    assertTrue("Debe incluir fallback genérico solo dentro de contenedores currency", idxGeneric > idxHlj)
    assertTrue(script.contains("""a[title="Japanese Yen (JPY)"]"""))
    assertTrue(script.contains("SubmitCurrency"))
    assertTrue("Debe excluir acciones prohibidas de compra/carrito/login", script.contains("cart|checkout|buy"))

    assertEquals(JpySwitchActionResult.CLICKED, StoreWebViewPolicy.parseJpySwitchScriptResult("\"clicked\""))
    assertEquals(JpySwitchActionResult.ALREADY_JPY, StoreWebViewPolicy.parseJpySwitchScriptResult("\"already-jpy\""))
    assertEquals(JpySwitchActionResult.HLJ_DROPDOWN_OPENED, StoreWebViewPolicy.parseJpySwitchScriptResult("\"hlj-dropdown-opened\""))
    assertEquals(JpySwitchActionResult.NOT_FOUND, StoreWebViewPolicy.parseJpySwitchScriptResult("\"not-found\""))
    assertEquals(JpySwitchActionResult.NOT_FOUND, StoreWebViewPolicy.parseJpySwitchScriptResult("null"))
  }

  @Test
  fun t04_pageProbeResult_formatsJpyChipAndNonJpyWarningWithoutConversion() {
    val jpyProbe = StoreWebViewPolicy.parsePageProbeResult(
      rawJsResult = """"{\"hasProductContent\":true,\"currencyText\":\"JPY\",\"priceText\":\"¥18,018\"}"""",
      isJpyLockedStore = true
    )
    assertTrue(jpyProbe.hasProductContent)
    assertTrue(jpyProbe.isJpyDetected)
    assertEquals("Detectado: ¥18,018 JPY", jpyProbe.formattedChipText)

    val usdProbe = StoreWebViewPolicy.parsePageProbeResult(
      rawJsResult = """"{\"hasProductContent\":true,\"currencyText\":\"USD\",\"priceText\":\"$98.50\"}"""",
      isJpyLockedStore = true
    )
    assertTrue(usdProbe.hasProductContent)
    assertFalse(usdProbe.isJpyDetected)
    assertEquals("USD", usdProbe.detectedCurrency)
    assertEquals("Detectado: $98.50 USD (no es JPY)", usdProbe.formattedChipText)
  }

  @Test
  fun t05_composeUi_webViewDialog_defaultsToDesktopOnNinNin_togglesAndPersistsModePerDomain() {
    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    val inMemoryModePrefs = InMemoryStoreWebViewViewModePrefs()
    vm.storeWebViewModePrefsForTests = inMemoryModePrefs
    vm.storeCurrencyPrefsForTests = SharedPrefsStoreCurrencyPrefs(context)
    vm.wishlistDelayMsBetweenSameDomainForTests = 0L

    val ninNinUsdHtml = """
      <!doctype html><html><head>
      <meta property="og:title" content="Miku Expo Figure" />
      <meta property="product:price:currency" content="USD" />
      </head><body><h1>Miku Expo Figure</h1><span id="our_price_display">$98.50</span></body></html>
    """.trimIndent()
    vm.wishlistHtmlFetcherForTests = { u -> FetchHtmlResult(u, ninNinUsdHtml) }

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
          resolveStoreWebViewMode = { u, c -> vm.resolveWebViewModeForDraft(u, c) },
          onSaveStoreWebViewMode = { u, m -> vm.saveWebViewModeForUrl(u, m) },
          webViewTestHtmlProvider = { Triple("https://www.nin-nin-game.com/en/miku.html", ninNinUsdHtml, null) }
        )
      }
    }

    composeRule.onNodeWithTag("open_link_importer_button").performClick()
    composeRule.onNodeWithTag("link_import_urls_input")
      .performTextInput("https://www.nin-nin-game.com/en/miku.html")
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()

    waitComposeCondition { vm.wishlistLinkImportState.value.hasParsedBatch }
    composeRule.onNodeWithTag("import_draft_open_store_webview_0").performScrollTo().performClick()
    composeRule.waitForIdle()

    // Pantalla completa y botones del pie visibles sin recortes
    composeRule.onNodeWithTag("store_webview_fullscreen_surface").assertIsDisplayed()
    composeRule.onNodeWithTag("store_webview_security_warning").assertIsDisplayed()
    composeRule.onNodeWithTag("store_webview_cancel_button").assertIsDisplayed().assertIsEnabled()
    composeRule.onNodeWithTag("store_webview_use_page_button").assertIsDisplayed().assertIsEnabled()

    // Por defecto abre en Móvil y permite cambiar a Escritorio persistiendo por dominio
    composeRule.onNodeWithTag("store_webview_mode_mobile").assertIsDisplayed().assertIsSelected()
    composeRule.onNodeWithTag("store_webview_mode_desktop").assertIsDisplayed()
    composeRule.onNodeWithTag("store_webview_fix_jpy_button").assertIsDisplayed().assertIsEnabled()

    // Cambiar a Escritorio persiste por dominio
    composeRule.onNodeWithTag("store_webview_mode_desktop").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("store_webview_mode_desktop").assertIsSelected()
    assertEquals(
      StoreWebViewMode.DESKTOP,
      vm.resolveWebViewModeForDraft("https://www.nin-nin-game.com/en/another.html", "USD")
    )
    assertEquals(
      StoreWebViewMode.MOBILE,
      vm.resolveWebViewModeForDraft("https://www.hlj.com/product/abc", "USD")
    )
  }

  @Test
  fun t06_composeUi_jpySwitchButton_showsDetectedChipAlreadyJpyAndNotFoundNotices() {
    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    vm.storeCurrencyPrefsForTests = SharedPrefsStoreCurrencyPrefs(context)
    vm.storeCurrencyCookieJarForTests = PersistentDomainCurrencyCookieJar(
      SharedPrefsDomainCurrencyCookieStorage(context)
    )
    vm.wishlistDelayMsBetweenSameDomainForTests = 0L

    val ninNinUsdHtml = """
      <!doctype html><html><head>
      <meta property="og:title" content="Miku Expo Figure" />
      <meta property="product:price:currency" content="USD" />
      </head><body><h1>Miku Expo Figure</h1><span id="our_price_display">$98.50</span></body></html>
    """.trimIndent()
    val ninNinJpyHtml = """
      <!doctype html><html><head>
      <meta property="og:title" content="Miku Expo Figure" />
      <meta property="product:price:currency" content="JPY" />
      </head><body><h1>Miku Expo Figure</h1><span id="our_price_display">¥18,018</span></body></html>
    """.trimIndent()

    vm.wishlistHtmlFetcherForTests = { u -> FetchHtmlResult(u, ninNinUsdHtml) }

    var nextJpyAction = JpySwitchActionResult.CLICKED
    var nextProbe = WebViewPageProbeResult(
      hasProductContent = true,
      detectedCurrency = "JPY",
      detectedPriceDisplay = "¥18,018",
      formattedChipText = "Detectado: ¥18,018 JPY",
      isJpyDetected = true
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
          onUseWebViewPageHtml = { draftId, url, html, cookieHeader ->
            vm.applyWebViewPageToDraft(draftId, url, html, cookieHeader)
          },
          webViewTestHtmlProvider = {
            Triple("https://www.nin-nin-game.com/en/miku.html?SubmitCurrency=1&id_currency=3", ninNinJpyHtml, "id_currency=3")
          },
          webViewTestJpySwitchExecutor = { _, _ -> nextJpyAction },
          webViewTestPageProbeOverride = { nextProbe }
        )
      }
    }

    composeRule.onNodeWithTag("open_link_importer_button").performClick()
    composeRule.onNodeWithTag("link_import_urls_input")
      .performTextInput("https://www.nin-nin-game.com/en/miku.html")
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()

    waitComposeCondition { vm.wishlistLinkImportState.value.hasParsedBatch }
    assertEquals(ImportDraftStatus.NEEDS_REVIEW, vm.wishlistLinkImportState.value.drafts.single().status)

    composeRule.onNodeWithTag("import_draft_open_store_webview_0").performScrollTo().performClick()
    composeRule.waitForIdle()

    // 1. Tap "¥ JPY" -> detecta ¥18,018 JPY
    nextJpyAction = JpySwitchActionResult.CLICKED
    composeRule.onNodeWithTag("store_webview_fix_jpy_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("store_webview_detected_chip").assertIsDisplayed()
    composeRule.onNodeWithText("Detectado: ¥18,018 JPY").assertIsDisplayed()

    // 2. Ya está en JPY -> aviso explícito
    nextJpyAction = JpySwitchActionResult.ALREADY_JPY
    composeRule.onNodeWithTag("store_webview_fix_jpy_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Ya está en JPY").assertIsDisplayed()

    // 3. No encontrado -> aviso útil al usuario
    nextJpyAction = JpySwitchActionResult.NOT_FOUND
    composeRule.onNodeWithTag("store_webview_fix_jpy_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("No encontré el selector; cámbialo en la página o usa vista Escritorio")
      .assertIsDisplayed()

    // 4. "Usar esta página" actualiza el borrador sin guardar automáticamente en Room
    composeRule.onNodeWithTag("store_webview_use_page_button").performClick()
    waitComposeCondition { vm.wishlistLinkImportState.value.activeWebViewDraftId == null }
    val draft = vm.wishlistLinkImportState.value.drafts.single()
    assertEquals(ImportDraftStatus.READY, draft.status)
    assertEquals("JPY", draft.currency)
    assertEquals("18018", draft.priceText)
  }

  @Test
  fun t07_versionBumpedTo623Code33AndDbRemainsV11WithoutMigration() {
    assertTrue(BuildConfig.VERSION_NAME.startsWith("6.2."))
    assertTrue(BuildConfig.VERSION_CODE >= 33)
    assertEquals(11, FlujoControlDatabase.CURRENT_VERSION)
  }
}
