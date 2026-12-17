package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.WishlistEntity
import com.example.data.security.AppLogger
import com.example.domain.BackupAndAiHelper
import com.example.domain.DuplicateResolution
import com.example.domain.FetchHtmlResult
import com.example.domain.FinancialEngine
import com.example.domain.ImportDraftStatus
import com.example.domain.PersistentDomainCurrencyCookieJar
import com.example.domain.SharedPrefsDomainCurrencyCookieStorage
import com.example.domain.SharedPrefsStoreCurrencyPrefs
import com.example.domain.StoreWebViewPolicy
import com.example.domain.WishlistLinkImporter
import com.example.ui.screens.WishlistScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.MainViewModel
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
 * Ronda 6.2.22 (versionCode 32 / BD v11):
 * Entrenamiento con estructuras reales MHT de 8 tiendas, CookieJar persistente por dominio
 * solo para cookies de moneda, WebView integrado seguro con "Abrir tienda" / "Usar esta página",
 * claridad de preorderDate vs releaseDate y 0 guardado automático.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseImportadorMht622Test {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var db: FlujoControlDatabase

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    AppLogger.initialize(context)
    WishlistLinkImporter.thumbnailLoaderForTests = { null }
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
    WishlistLinkImporter.thumbnailLoaderForTests = null
    db.close()
  }

  private fun readStoreFixture(fileName: String): String {
    val stream = requireNotNull(
      javaClass.classLoader?.getResourceAsStream("stores/$fileName")
    ) { "No se encontró el fixture stores/$fileName" }
    return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
  }

  private fun drainMainLoop(steps: Int = 15) {
    repeat(steps) { shadowOf(Looper.getMainLooper()).idle() }
  }

  private fun waitComposeCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
    composeRule.waitUntil(timeoutMillis = timeoutMs) {
      drainMainLoop(3)
      predicate()
    }
  }

  @Test
  fun t01_sixJapaneseMhtFixtures_extractExactJpyAndIgnoreTrapNoise(): Unit = runBlocking {
    val fixtures = mapOf(
      "https://www.1999.co.jp/eng/11111111" to readStoreFixture("mht_hobby_search.html"),
      "https://www.nin-nin-game.com/en/vocaloid/12345-miku.html" to readStoreFixture("mht_nin_nin_game.html"),
      "https://www.hlj.com/hguc-rx-78-2-ban99999" to readStoreFixture("mht_hlj.html"),
      "https://www.amiami.com/eng/detail/?gcode=FIGURE-123456" to readStoreFixture("mht_amiami.html"),
      "https://hobby-genki.com/en/kimetsu/123-tanjiro.html" to readStoreFixture("mht_hobby_genki.html"),
      "https://www.yoyakunow.com/es/marvel/185-spiderman.html" to readStoreFixture("mht_yoyaku_now.html")
    )

    val drafts = WishlistLinkImporter.fetchAndParseBatch(
      urls = fixtures.keys.toList(),
      defaultType = "PREORDER",
      defaultPreorderDate = "2026-12-15",
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      fetcher = { u -> FetchHtmlResult(u, fixtures.getValue(u)) },
      delayMsBetweenSameDomain = 0L
    )

    assertEquals(6, drafts.size)

    // 1. Hobby Search (1999.co.jp)
    val hs = drafts[0]
    assertEquals(ImportDraftStatus.READY, hs.status)
    assertEquals("Hobby Search", hs.store)
    assertEquals("S.H.Figuarts Son Goku (DAIMA) [Bonus]", hs.title)
    assertEquals("JPY", hs.currency)
    assertEquals("7920", hs.priceText)
    assertEquals("2027-07-31", hs.releaseDate)
    assertTrue(hs.releaseDateEstimated)
    assertEquals("Available for Pre-order", hs.storeStatus)

    // 2. Nin-Nin Game
    val nin = drafts[1]
    assertEquals(ImportDraftStatus.READY, nin.status)
    assertEquals("Nin-Nin Game", nin.store)
    assertEquals("Nendoroid Hatsune Miku 100th Adventure Ver.", nin.title)
    assertEquals("JPY", nin.currency)
    assertEquals("14850", nin.priceText)
    assertEquals("2027-06-30", nin.releaseDate)
    assertEquals("Available for Pre-order", nin.storeStatus)

    // 3. HLJ (ignores site logo & recently viewed ¥9,900; strips "| HLJ.com")
    val hlj = drafts[2]
    assertEquals(ImportDraftStatus.READY, hlj.status)
    assertEquals("HLJ", hlj.store)
    assertEquals("HGUC RX-78-2 Gundam Revive", hlj.title)
    assertEquals("JPY", hlj.currency)
    assertEquals("1100", hlj.priceText)
    assertEquals("2027-06-01", hlj.releaseDate)
    assertEquals("https://www.hlj.com/productimages/ban/ban99999_0.jpg", hlj.imageUrl)
    assertEquals("In Stock", hlj.storeStatus)

    // 4. AmiAmi (ignores 22,000 struck, 16%OFF, 119.50 USD, 185 pts)
    val amiami = drafts[3]
    assertEquals(ImportDraftStatus.READY, amiami.status)
    assertEquals("AmiAmi", amiami.store)
    assertEquals("1/7 Scale AmiAmi Demo Figure", amiami.title)
    assertEquals("JPY", amiami.currency)
    assertEquals("18480", amiami.priceText)
    assertEquals("2027-11-01", amiami.releaseDate)
    assertEquals("Pre-order", amiami.storeStatus)

    // 5. Hobby Genki (ignores pretax & Due date 08/10/2027)
    val genki = drafts[4]
    assertEquals(ImportDraftStatus.READY, genki.status)
    assertEquals("Hobby Genki", genki.store)
    assertEquals("Figuarts ZERO Tanjiro Kamado", genki.title)
    assertEquals("JPY", genki.currency)
    assertEquals("11800", genki.priceText)
    assertEquals("2027-08-31", genki.releaseDate)
    assertEquals("Available for Pre-order", genki.storeStatus)

    // 6. Yoyaku Now (ignores conversion rate table USD/MXN)
    val yoyaku = drafts[5]
    assertEquals(ImportDraftStatus.READY, yoyaku.status)
    assertEquals("Yoyaku Now", yoyaku.store)
    assertEquals("MAFEX Spider-Man No. 185", yoyaku.title)
    assertEquals("JPY", yoyaku.currency)
    assertEquals("10780", yoyaku.priceText)
    assertEquals("2027-05-20", yoyaku.releaseDate)
    assertEquals("Reserva Disponible", yoyaku.storeStatus)

    // Reglas adicionales verificadas de MHT: Hobby Search "After Feb(Dec. 7, 2026 Pre-order start.)" y HLJ "June Release"
    val hsAfterHtml = """
      <html><body><main id="masterBody"><div class="c-product-detail">
        <h1 class="c-product-detail__info-title">Revoltech Test</h1>
        <span class="c-product-detail__info-price-element">9,800 yen</span>
        <span id="masterBody_salesDate">After Feb(Dec. 7, 2026 Pre-order start.)</span>
      </div></main></body></html>
    """.trimIndent()
    val hsAfter = WishlistLinkImporter.parseProductHtml(hsAfterHtml, "https://www.1999.co.jp/eng/10999")
    assertEquals("2027-02-01", hsAfter.releaseDate)
    assertTrue(hsAfter.releaseDateEstimated)
    assertTrue(hsAfter.reviewDate)

    val hljJuneHtml = """
      <html><head><title>Model Kit X | HLJ.com</title></head>
      <body><main><div class="product-info">
        <p id="buynow_item_price">¥4,200</p>
        <div class="details">Release Date: June Release</div>
      </div></main></body></html>
    """.trimIndent()
    val hljJune = WishlistLinkImporter.parseProductHtml(hljJuneHtml, "https://www.hlj.com/kit-x")
    assertEquals("Model Kit X", hljJune.title)
    assertEquals("06", hljJune.releaseDate.substring(5, 7))
    assertTrue(hljJune.releaseDateEstimated)
    assertTrue(hljJune.reviewDate)
  }

  @Test
  fun t02_japaneseStoreNonJpyResponse_clearsPriceNeverConvertsAndShowsOpenStoreButton(): Unit = runBlocking {
    val hljMxnHtml = readStoreFixture("mht_hlj.html")
      .replace("""<meta property="product:price:currency" content="JPY">""", """<meta property="product:price:currency" content="MXN">""")
      .replace("¥1,100", "MX$249.00")

    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    vm.wishlistHtmlFetcherForTests = { u -> FetchHtmlResult(u, hljMxnHtml) }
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
          onCloseLinkImporter = { vm.closeWishlistLinkImporter() },
          onLinkImportInputChanged = { vm.updateWishlistImportInputText(it) },
          onLinkImportTypeChanged = { vm.updateWishlistImportTargetType(it) },
          onLinkImportPreorderDateChanged = { vm.updateWishlistImportPreorderDate(it) },
          onStartLinkFetch = { vm.startWishlistLinkFetch() },
          onCancelLinkFetch = { vm.cancelWishlistLinkFetch() },
          onUpdateImportDraft = { id, fn -> vm.updateWishlistImportDraft(id, fn) },
          onRemoveImportDraft = { vm.removeWishlistImportDraft(it) },
          onConfirmSaveImportBatch = { vm.confirmSaveWishlistImportBatch() },
          onOpenDraftWebView = { vm.openWishlistDraftWebView(it) },
          onCloseDraftWebView = { vm.closeWishlistDraftWebView() },
          onUseWebViewPageHtml = { dId, pUrl, h, ch -> vm.applyWebViewPageToDraft(dId, pUrl, h, ch) }
        )
      }
    }

    composeRule.onNodeWithTag("open_link_importer_button").performClick()
    composeRule.onNodeWithTag("link_import_urls_input")
      .performTextInput("https://www.hlj.com/hguc-rx-78-2-ban99999")
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()

    waitComposeCondition { vm.wishlistLinkImportState.value.hasParsedBatch }
    composeRule.waitForIdle()

    val draft = vm.wishlistLinkImportState.value.drafts.single()
    assertEquals(ImportDraftStatus.NEEDS_REVIEW, draft.status)
    assertEquals("JPY", draft.currency)
    assertEquals("", draft.priceText)
    assertNull(draft.parsedPrice)
    assertTrue(draft.reviewPrice)
    assertTrue(draft.reviewCurrency)
    assertFalse(draft.isValidToSave)
    assertTrue(draft.notes.contains("Precio visto en MXN"))

    composeRule.onNodeWithTag("import_draft_open_store_webview_0").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("confirm_save_import_batch_button").assertIsNotEnabled()
  }

  @Test
  fun t03_persistentDomainCurrencyCookieJar_persistsAcrossInstancesRejectsSessionAndNotInBackup() {
    val storage = SharedPrefsDomainCurrencyCookieStorage(context)
    val jar1 = PersistentDomainCurrencyCookieJar(storage)

    val ninUrl = "https://www.nin-nin-game.com/en/vocaloid/12345-miku.html".toHttpUrl()

    // 1) Simular cabeceras reales Set-Cookie de respuesta HTTP con cookie de moneda + cookies sensibles
    val responseHeaders = okhttp3.Headers.Builder()
      .add("Set-Cookie", "id_currency=3; Path=/; Secure")
      .add("Set-Cookie", "PHPSESSID=secret_session_xyz; Path=/; Secure; HttpOnly")
      .add("Set-Cookie", "auth_token=jwt_abc_123; Path=/; Secure")
      .add("Set-Cookie", "prestashop-a1b2=opaque; Path=/")
      .build()
    val parsedFromHttp = Cookie.parseAll(ninUrl, responseHeaders)
    jar1.saveFromResponse(ninUrl, parsedFromHttp)

    // WebView cookie header también filtra y guarda solo cookies permitidas de moneda
    val savedCount = jar1.saveCurrencyCookiesFromWebViewHeader(
      pageUrl = "https://www.hlj.com/product/abc",
      cookieHeader = "hlj_currency=JPY; PHPSESSID=bad999; session_id=evil; user_email=a@b.com"
    )
    assertEquals(1, savedCount)

    // 2) Nueva instancia leyendo del mismo SharedPrefs (simula siguiente lote / reinicio de app)
    val jar2 = PersistentDomainCurrencyCookieJar(SharedPrefsDomainCurrencyCookieStorage(context))
    val ninCookies = jar2.snapshotCurrencyCookiesForUrl("https://www.nin-nin-game.com/en/other.html")
    assertEquals(listOf("id_currency" to "3"), ninCookies.map { it.name to it.value })

    val hljCookies = jar2.snapshotCurrencyCookiesForUrl("https://www.hlj.com/other")
    assertEquals(listOf("hlj_currency" to "JPY"), hljCookies.map { it.name to it.value })

    // Verificar que al preparar petición de segundo lote solo se envía id_currency=3 y JAMÁS PHPSESSID/auth_token
    val loadedForSecondBatch = jar2.loadForRequest(ninUrl)
    val outgoingCookieHeader = loadedForSecondBatch.joinToString("; ") { "${it.name}=${it.value}" }
    assertTrue(outgoingCookieHeader.contains("id_currency=3"))
    assertFalse(outgoingCookieHeader.contains("PHPSESSID"))
    assertFalse(outgoingCookieHeader.contains("auth_token"))
    assertFalse(outgoingCookieHeader.contains("prestashop-"))

    // 3) Respaldo JSON jamás incluye cookies ni preferencias por tienda
    val backupJson = BackupAndAiHelper.exportBackupJson(
      userName = "Usuario",
      accounts = emptyList(),
      accountCategories = emptyList(),
      movements = emptyList(),
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList(),
      wishlist = emptyList()
    )
    assertFalse(backupJson.contains("id_currency"))
    assertFalse(backupJson.contains("hlj_currency"))
    assertFalse(backupJson.contains("flujocontrol_store_currency"))
  }

  @Test
  fun t04_amazonMxMht_extractsMxnIgnoresStruckDeliveryPersonalAndNormalizesDuplicates(): Unit = runBlocking {
    val amazonHtml = readStoreFixture("mht_amazon_mx.html")
    val existing = listOf(
      WishlistEntity(
        id = "amz_existing",
        type = "PREORDER",
        title = "Nintendo Switch Pro Controller",
        store = "Amazon MX",
        currency = "MXN",
        price = 1899.0,
        url = "https://www.amazon.com.mx/Pro-Controller-Nintendo/gp/product/B0DEMO1234?ref=ppx_yo"
      )
    )

    val drafts = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf("https://www.amazon.com.mx/dp/B0DEMO1234/ref=sr_1_1?qid=1700000"),
      defaultType = "PREORDER",
      defaultPreorderDate = "2026-12-15",
      existingWishlist = existing,
      existingStores = emptyList(),
      fetcher = { u -> FetchHtmlResult(u, amazonHtml) },
      delayMsBetweenSameDomain = 0L
    )

    assertEquals(1, drafts.size)
    val d = drafts.single()
    assertEquals("Amazon MX", d.store)
    assertEquals("Nintendo Switch Pro Controller Edición Especial", d.title)
    assertEquals("MXN", d.currency)
    assertEquals("1899.00", d.priceText)
    assertEquals("2027-03-15", d.releaseDate)
    assertEquals("https://m.media-amazon.com/images/I/71demoProduct._AC_SL1500_.jpg", d.imageUrl)
    assertFalse("No debe tomar el precio de carrusel ni tachado como activo", d.reviewPrice)
    assertFalse("No debe contener CP ni nombre personal en notas", d.notes.contains("99999"))
    assertTrue(d.notes.contains("2299.00"))
    assertEquals("https://www.amazon.com.mx/dp/B0DEMO1234", d.normalizedUrl)
    assertTrue("gp/product y dp con mismo ASIN deben marcar duplicado", d.isDuplicate)
    assertEquals("amz_existing", d.duplicateExistingId)

    // Amazon MX producto normal sin fecha de lanzamiento: no confunde "Entrega gratis" con lanzamiento
    val noPreorderHtml = """
      <html><body><main><div id="dp-container">
        <span id="productTitle">Figura PVC Estándar</span>
        <div id="corePrice_feature_div"><span class="a-price"><span class="a-offscreen">$799.00</span></span></div>
        <div id="deliveryBlockMessage">Entrega gratis el 28 de diciembre de 2026</div>
      </div></main></body></html>
    """.trimIndent()
    val parsedStd = WishlistLinkImporter.parseProductHtml(noPreorderHtml, "https://www.amazon.com.mx/dp/B0STANDARD")
    assertEquals("MXN", parsedStd.currency)
    assertEquals(799.0, parsedStd.price ?: 0.0, 0.001)
    assertEquals("", parsedStd.releaseDate)
  }

  @Test
  fun t05_aliExpressMht_extractsCurrentPriceVariantsReviewAndHandlesLoginOrBlock(): Unit = runBlocking {
    val aliHtml = readStoreFixture("mht_aliexpress.html")
    val okDrafts = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf("https://es.aliexpress.com/item/100500999999.html"),
      defaultType = "WISHLIST",
      defaultPreorderDate = "2026-12-15",
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      fetcher = { u -> FetchHtmlResult(u, aliHtml) },
      delayMsBetweenSameDomain = 0L
    )
    assertEquals(1, okDrafts.size)
    val ok = okDrafts.single()
    assertEquals(ImportDraftStatus.READY, ok.status)
    assertEquals("AliExpress", ok.store)
    assertEquals("MXN", ok.currency)
    assertEquals("645.50", ok.priceText)
    assertEquals("", ok.releaseDate)
    assertTrue(ok.notes.contains("1120.00"))

    // Variantes con múltiples precios -> NEEDS_REVIEW
    val variantHtml = """
      <html><body><main><div class="pdp-body">
        <h1 data-pl="product-title">Base Giratoria LED</h1>
        <span class="price-default--current--a1">MX$210.00 - MX$450.00</span>
      </div></main></body></html>
    """.trimIndent()
    val variantDrafts = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf("https://es.aliexpress.com/item/100500111111.html"),
      defaultType = "WISHLIST",
      defaultPreorderDate = "2026-12-15",
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      fetcher = { u -> FetchHtmlResult(u, variantHtml) },
      delayMsBetweenSameDomain = 0L
    )
    assertEquals(ImportDraftStatus.NEEDS_REVIEW, variantDrafts.single().status)
    assertTrue(variantDrafts.single().reviewPrice)

    // Login / bloqueo HTML -> NEEDS_REVIEW editable sin romper lote
    val loginHtml = "<html><body><form name=\"login\">Sign in to continue</form></body></html>"
    val mixedDrafts = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf(
        "https://es.aliexpress.com/item/100500222222.html",
        "https://es.aliexpress.com/item/100500333333.html"
      ),
      defaultType = "WISHLIST",
      defaultPreorderDate = "2026-12-15",
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      fetcher = { u ->
        if (u.contains("222222")) FetchHtmlResult("https://login.aliexpress.com/", loginHtml)
        else throw IOException("La tienda bloqueó la lectura (HTTP 403)")
      },
      delayMsBetweenSameDomain = 0L
    )
    assertEquals(2, mixedDrafts.size)
    assertEquals(ImportDraftStatus.NEEDS_BROWSER_CAPTURE, mixedDrafts[0].status)
    assertEquals("AliExpress", mixedDrafts[0].store)
    assertEquals(ImportDraftStatus.NEEDS_BROWSER_CAPTURE, mixedDrafts[1].status)
    assertEquals("AliExpress", mixedDrafts[1].store)
  }

  @Test
  fun t06_unknownStoreGeneralParser_worksNormallyAndThroughWebViewUpdate(): Unit = runBlocking {
    val unknownHtml = """
      <html><head>
        <meta property="og:title" content="Estatua Resin Indie 1/6">
        <meta property="product:price:amount" content="3490.00">
        <meta property="product:price:currency" content="MXN">
        <meta property="og:image" content="https://shop.desconocida.mx/img/resin.jpg">
        <script type="application/ld+json">
          {
            "@context": "https://schema.org",
            "@type": "Product",
            "name": "Estatua Resin Indie 1/6",
            "releaseDate": "2027-09-15"
          }
        </script>
      </head><body><main>
        <h1>Estatua Resin Indie 1/6</h1>
      </main></body></html>
    """.trimIndent()

    val drafts = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf("https://shop.desconocida.mx/p/resin"),
      defaultType = "PREORDER",
      defaultPreorderDate = "2026-12-15",
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      fetcher = { u -> FetchHtmlResult(u, unknownHtml) },
      delayMsBetweenSameDomain = 0L
    )
    assertEquals(1, drafts.size)
    val initial = drafts.single()
    assertEquals(ImportDraftStatus.READY, initial.status)
    assertEquals("shop.desconocida.mx", initial.store)
    assertEquals("MXN", initial.currency)
    assertEquals("3490.00", initial.priceText)

    val updatedViaWebView = WishlistLinkImporter.applyWebViewHtmlToDraft(
      existingDraft = initial,
      pageUrl = "https://shop.desconocida.mx/p/resin?variant=deluxe",
      html = unknownHtml.replace("3490.00", "4190.00"),
      existingWishlist = emptyList(),
      existingStores = emptyList()
    )
    assertEquals(ImportDraftStatus.READY, updatedViaWebView.status)
    assertEquals("4190.00", updatedViaWebView.priceText)
  }

  @Test
  fun t07_webViewDomainWhitelist_blocksHttpFileJavascriptThirdPartyAndPrivateHosts() {
    val rootHlj = "https://www.hlj.com/hguc-rx-78-2"
    assertTrue(StoreWebViewPolicy.isSameRegistrableDomainHttps("https://shop.hlj.com/checkout-currency", rootHlj))
    assertTrue(StoreWebViewPolicy.isSameRegistrableDomainHttps("https://hlj.com/product/1", rootHlj))

    val rootHs = "https://www.1999.co.jp/eng/11111111"
    assertTrue(StoreWebViewPolicy.isSameRegistrableDomainHttps("https://www.1999.co.jp/eng/11111111?curr=JPY", rootHs))
    assertFalse(StoreWebViewPolicy.isSameRegistrableDomainHttps("https://evil.co.jp/phish", rootHs))

    val rootAli = "https://es.aliexpress.com/item/100500999999.html"
    assertTrue(StoreWebViewPolicy.isSameRegistrableDomainHttps("https://www.aliexpress.com/item/100500999999.html", rootAli))

    // Esquemas peligrosos, dominios similares y privados bloqueados
    assertFalse(StoreWebViewPolicy.isSameRegistrableDomainHttps("http://www.hlj.com/hguc-rx-78-2", rootHlj))
    assertFalse(StoreWebViewPolicy.isSameRegistrableDomainHttps("file:///etc/hosts", rootHlj))
    assertFalse(StoreWebViewPolicy.isSameRegistrableDomainHttps("javascript:alert(1)", rootHlj))
    assertFalse(StoreWebViewPolicy.isSameRegistrableDomainHttps("https://hlj.com.evil.com/steal", rootHlj))
    assertFalse(StoreWebViewPolicy.isSameRegistrableDomainHttps("https://127.0.0.1/admin", rootHlj))
    assertFalse(StoreWebViewPolicy.isSameRegistrableDomainHttps("https://localhost/admin", rootHlj))
    assertFalse(StoreWebViewPolicy.isSameRegistrableDomainHttps("https://accounts.google.com/", rootHlj))
  }

  @Test
  fun t08_inAppWebViewFlow_updatesPreviewSavesCurrencyCookieNeverAutoSavesAndRespectsJpyRule() {
    val ninJpyHtml = readStoreFixture("mht_nin_nin_game.html")
    val ninUsdHtml = ninJpyHtml
      .replace("""<meta property="product:price:currency" content="JPY">""", """<meta property="product:price:currency" content="USD">""")
      .replace("""<meta property="product:price:amount" content="14850">""", """<meta property="product:price:amount" content="98.50">""")
      .replace("""content="JPY">JPY""", """content="USD">USD""")
      .replace("¥14,850", "$98.50 USD")

    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    val cookieJar = PersistentDomainCurrencyCookieJar(SharedPrefsDomainCurrencyCookieStorage(context))
    vm.storeCurrencyCookieJarForTests = cookieJar
    vm.wishlistHtmlFetcherForTests = { u -> FetchHtmlResult(u, ninUsdHtml) }
    vm.wishlistDelayMsBetweenSameDomainForTests = 0L

    var webViewReturnMode = "JPY" // luego probaremos non-JPY

    composeRule.setContent {
      val mainUiState = vm.uiState.collectAsState().value
      val importState = vm.wishlistLinkImportState.collectAsState().value
      MyApplicationTheme {
        WishlistScreen(
          state = mainUiState,
          onRefreshRates = {},
          onConvertToMxn = { amt, _ -> amt * 0.132 },
          onSaveItem = {},
          onDeleteItem = {},
          onAcquireItem = { _, _, _ -> },
          onReopenItem = {},
          linkImportState = importState,
          onOpenLinkImporter = { vm.openWishlistLinkImporter(it) },
          onCloseLinkImporter = { vm.closeWishlistLinkImporter() },
          onLinkImportInputChanged = { vm.updateWishlistImportInputText(it) },
          onLinkImportTypeChanged = { vm.updateWishlistImportTargetType(it) },
          onLinkImportPreorderDateChanged = { vm.updateWishlistImportPreorderDate(it) },
          onStartLinkFetch = { vm.startWishlistLinkFetch() },
          onCancelLinkFetch = { vm.cancelWishlistLinkFetch() },
          onUpdateImportDraft = { id, fn -> vm.updateWishlistImportDraft(id, fn) },
          onRemoveImportDraft = { vm.removeWishlistImportDraft(it) },
          onConfirmSaveImportBatch = { vm.confirmSaveWishlistImportBatch() },
          onOpenDraftWebView = { vm.openWishlistDraftWebView(it) },
          onCloseDraftWebView = { vm.closeWishlistDraftWebView() },
          onUseWebViewPageHtml = { dId, pUrl, h, ch -> vm.applyWebViewPageToDraft(dId, pUrl, h, ch) },
          getStoreCurrencyCookiesForUrl = { vm.getStoreCurrencyCookiesForUrl(it) },
          webViewTestHtmlProvider = { draft ->
            val targetUrl = draft.finalUrl.ifBlank { draft.originalUrl }
            if (webViewReturnMode == "JPY") {
              Triple(
                targetUrl,
                ninJpyHtml,
                "id_currency=3; PHPSESSID=must_ignore_session"
              )
            } else {
              Triple(targetUrl, ninUsdHtml, "id_currency=2")
            }
          }
        )
      }
    }

    composeRule.onNodeWithTag("open_link_importer_button").performClick()
    composeRule.onNodeWithTag("link_import_urls_input")
      .performTextInput("https://www.nin-nin-game.com/en/vocaloid/12345-miku.html")
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()

    waitComposeCondition { vm.wishlistLinkImportState.value.hasParsedBatch }
    assertEquals(ImportDraftStatus.NEEDS_REVIEW, vm.wishlistLinkImportState.value.drafts.single().status)

    // Abrir WebView -> verificar aviso de seguridad
    composeRule.onNodeWithTag("import_draft_open_store_webview_0").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("store_webview_security_warning").assertIsDisplayed()
    composeRule.onNodeWithText("Solo fija la moneda o la variante; no inicies sesión ni pagues aquí").assertIsDisplayed()

    // Caso A: WebView regresa HTML con JPY -> actualiza a READY y guarda id_currency=3 (sin PHPSESSID), SIN guardar en Room todavía
    composeRule.onNodeWithTag("store_webview_use_page_button").performClick()
    waitComposeCondition { vm.wishlistLinkImportState.value.activeWebViewDraftId == null }
    composeRule.waitForIdle()

    val updated = vm.wishlistLinkImportState.value.drafts.single()
    assertEquals(ImportDraftStatus.READY, updated.status)
    assertEquals("JPY", updated.currency)
    assertEquals("14850", updated.priceText)
    assertTrue("No debe guardar automáticamente tras usar WebView", runBlocking { dao.getAllWishlistList() }.isEmpty())

    val persistedCookies = cookieJar.snapshotCurrencyCookiesForUrl("https://www.nin-nin-game.com/en/other.html")
    assertEquals(listOf("id_currency" to "3"), persistedCookies.map { it.name to it.value })

    // Caso B: si WebView devuelve moneda no-JPY en tienda japonesa, vuelve a limpiar precio y marcar NEEDS_REVIEW
    webViewReturnMode = "USD"
    vm.openWishlistDraftWebView(updated.draftId)
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("store_webview_use_page_button").performClick()
    waitComposeCondition { vm.wishlistLinkImportState.value.activeWebViewDraftId == null }
    val reverted = vm.wishlistLinkImportState.value.drafts.single()
    assertEquals(ImportDraftStatus.NEEDS_REVIEW, reverted.status)
    assertEquals("", reverted.priceText)
    assertEquals("JPY", reverted.currency)
    assertTrue("Aún sin confirmar Guardar N, la BD debe seguir vacía", runBlocking { dao.getAllWishlistList() }.isEmpty())

    // Caso C: volver a JPY y confirmar Guardar 1 -> ahora sí guarda 1 registro en Room
    webViewReturnMode = "JPY"
    vm.openWishlistDraftWebView(reverted.draftId)
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("store_webview_use_page_button").performClick()
    waitComposeCondition { vm.wishlistLinkImportState.value.drafts.single().status == ImportDraftStatus.READY }
    composeRule.onNodeWithTag("confirm_save_import_batch_button").assertIsEnabled().performClick()
    waitComposeCondition { !vm.wishlistLinkImportState.value.isOpen }

    val savedList = runBlocking { dao.getAllWishlistList() }
    assertEquals(1, savedList.size)
    assertEquals("JPY", savedList.single().currency)
    assertEquals(14850.0, savedList.single().price, 0.001)
  }

  @Test
  fun t09_preorderDateDefaultsTodayDistinctFromReleaseDateAndStoreStatusSeparateFromUserStatus(): Unit = runBlocking {
    val genkiHtml = readStoreFixture("mht_hobby_genki.html")
    val todayIso = FinancialEngine.todayISO()

    val drafts = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf("https://hobby-genki.com/en/kimetsu/123-tanjiro.html"),
      defaultType = "PREORDER",
      defaultPreorderDate = todayIso,
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      fetcher = { u -> FetchHtmlResult(u, genkiHtml) },
      delayMsBetweenSameDomain = 0L
    )

    val draft = drafts.single()
    assertEquals(todayIso, draft.preorderDate)
    assertEquals("2027-08-31", draft.releaseDate)
    assertEquals("Available for Pre-order", draft.storeStatus)

    val (entities, _) = WishlistLinkImporter.prepareBatchSavePayload(
      drafts = drafts,
      existingWishlist = emptyList(),
      existingStores = emptyList()
    )
    val saved = entities.single()
    assertEquals("PENDING", saved.status) // Estado del usuario sigue PENDING
    assertEquals("Available for Pre-order", saved.storeStatus)
    assertEquals(todayIso, saved.preorderDate)
    assertEquals("2027-08-31", saved.releaseDate)

    // UI muestra etiqueta aclarada de Fecha de pre-orden en paso A
    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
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
          onCloseLinkImporter = { vm.closeWishlistLinkImporter() }
        )
      }
    }
    composeRule.onNodeWithTag("open_link_importer_button").performClick()
    composeRule.onNodeWithText("Fecha de pre-orden (tu registro, hoy por defecto)").assertIsDisplayed()
  }

  @Test
  fun t10_offlineFallback_keepsDraftEditableWithoutCrashAndShowsOpenStore(): Unit = runBlocking {
    val drafts = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf("https://www.amiami.com/eng/detail/?gcode=FIGURE-123456"),
      defaultType = "PREORDER",
      defaultPreorderDate = "2026-12-15",
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      fetcher = { _ -> throw SocketTimeoutException("connect timed out") },
      delayMsBetweenSameDomain = 0L
    )

    assertEquals(1, drafts.size)
    val d = drafts.single()
    assertEquals(ImportDraftStatus.NEEDS_BROWSER_CAPTURE, d.status)
    assertTrue(d.errorMessage.orEmpty().contains("conectar", ignoreCase = true))
    assertEquals("Timeout", d.directFetchPhaseCode)
    assertEquals("AmiAmi", d.store)
    assertNotNull(StoreWebViewPolicy.normalizeInitialWebViewUrl(d.finalUrl))
  }

  @Test
  fun t11_versionBumpedAndDbRemainsV11WithoutMigration() {
    assertTrue(BuildConfig.VERSION_NAME.startsWith("6.2."))
    assertTrue(BuildConfig.VERSION_CODE >= 32)
    assertEquals(11, FlujoControlDatabase.CURRENT_VERSION)
  }
}
