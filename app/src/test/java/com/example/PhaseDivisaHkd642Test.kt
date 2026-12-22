package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.WishlistEntity
import com.example.data.security.AppLogger
import com.example.domain.BackupAndAiHelper
import com.example.domain.ExchangeRateRepository
import com.example.domain.FetchHtmlResult
import com.example.domain.FinancialMetrics
import com.example.domain.StoreWebViewPolicy
import com.example.domain.WebViewExtractedSnapshot
import com.example.domain.WishlistExcelExporter
import com.example.domain.WishlistLinkImporter
import com.example.ui.components.CurrencyTickerStrip
import com.example.ui.screens.CurrencyMarketScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SettingsSection
import com.example.ui.screens.WishlistScreen
import com.example.ui.screens.formatWishlistOriginalPrice
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.ExchangeRatesState
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.MainViewModel
import java.io.ByteArrayInputStream
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.apache.poi.xssf.usermodel.XSSFWorkbook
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
 * Ronda 6.2.30 (code 40, BD v11 sin migración):
 * 1. Tasa HKD con respaldo offline, actualización en vivo y conversión HK$ -> MXN.
 * 2. Importador reconoce HK$ / HKD sin confundirlo con USD ni MXN y mantiene intactas reglas JPY.
 * 3. Preventa manual en HKD muestra HK$ original y equivalente MXN en tabla, Excel y contexto Copiloto.
 * 4. Respaldo JSON v3 exporta/restaura HKD y respaldos previos sin HKD siguen restaurando.
 * 5. Banner personalizable en Ajustes -> Barra superior persiste al reiniciar; el historial muestra todas.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseDivisaHkd642Test {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var db: FlujoControlDatabase
  private val activeCollectorJobs = mutableListOf<Job>()

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    context.getSharedPreferences("flujocontrol_native_prefs", Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
    ExchangeRateRepository.customHttpClientForTests = null
    ExchangeRateRepository.customRatesUrlForTests = null
    ExchangeRateRepository.lastRefreshInvokeCountForTests = 0
    FlujoControlDatabase.resetInstanceForTests()
    AppLogger.initialize(context)
    AppLogger.clearLogs(context)
    AppLogger.flushForTests()
    db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
  }

  @After
  fun tearDown() {
    activeCollectorJobs.forEach { it.cancel() }
    activeCollectorJobs.clear()
    ExchangeRateRepository.customHttpClientForTests = null
    ExchangeRateRepository.customRatesUrlForTests = null
    db.close()
    FlujoControlDatabase.resetInstanceForTests()
  }

  private fun activateUiState(vm: MainViewModel) {
    val job = CoroutineScope(Dispatchers.Main.immediate).launch {
      vm.uiState.collect {}
    }
    activeCollectorJobs += job
  }

  private fun awaitCondition(timeoutMs: Long = 5000L, predicate: () -> Boolean): Boolean {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idle()
      if (predicate()) return true
      Thread.sleep(25L)
    }
    shadowOf(Looper.getMainLooper()).idle()
    return predicate()
  }

  @Test
  fun t01_hkdRateOfflineFallback_liveFetch_andMxnConversion() {
    assertEquals("6.2.30", BuildConfig.VERSION_NAME)
    assertEquals(40, BuildConfig.VERSION_CODE)
    assertEquals(11, FlujoControlDatabase.CURRENT_VERSION)

    // 1. Offline fallback cuando falla la red
    ExchangeRateRepository.customHttpClientForTests = OkHttpClient.Builder()
      .addInterceptor { throw IOException("offline") }
      .build()
    assertNull(ExchangeRateRepository.fetchAndPersistLiveRates(context))
    val offlineRates = ExchangeRateRepository.readCachedRates(context)
    assertEquals(2.59, offlineRates.hkdToMxn, 0.001)
    assertFalse(offlineRates.isLive)

    // 2. Actualización en vivo con HKD en la respuesta JSON
    val jsonResp = """{"result":"success","rates":{"MXN":20.0,"JPY":150.0,"EUR":0.92,"HKD":7.78}}"""
    ExchangeRateRepository.customHttpClientForTests = OkHttpClient.Builder()
      .addInterceptor { chain ->
        Response.Builder()
          .request(chain.request())
          .protocol(Protocol.HTTP_1_1)
          .code(200)
          .message("OK")
          .body(jsonResp.toResponseBody("application/json".toMediaType()))
          .build()
      }
      .build()

    val liveRates = ExchangeRateRepository.fetchAndPersistLiveRates(context)
    assertNotNull(liveRates)
    val expectedHkdToMxn = 20.0 / 7.78
    assertEquals(expectedHkdToMxn, liveRates!!.hkdToMxn, 0.001)
    assertTrue(liveRates.isLive)

    val cachedAfterLive = ExchangeRateRepository.readCachedRates(context)
    assertEquals(expectedHkdToMxn, cachedAfterLive.hkdToMxn, 0.001)

    // 3. Conversión HK$ -> MXN desde MainViewModel
    val vm = MainViewModel(db.dao(), context)
    assertEquals(1299.0 * expectedHkdToMxn, vm.convertToMxn(1299.0, "HKD"), 0.05)
  }

  @Test
  fun t02_linkImporter_parsesHkdAsHkdNotUsdOrMxn_andKeepsJapaneseJpyRules() = runBlocking {
    val samples = listOf(
      "HK\$1,299",
      "HK\$1,299.00",
      "HKD 1,299",
      "1,299 HKD",
      "\$1,299.00 HKD",
      "Precio: 1,299 HKD (envío \$20)"
    )
    samples.forEach { raw ->
      val parsed = WishlistLinkImporter.extractPriceFromVisibleText(raw)
      assertNotNull("Debe parsear: $raw", parsed)
      assertEquals("Monto incorrecto para $raw", 1299.0, parsed!!.first, 0.001)
      assertEquals("Moneda incorrecta para $raw", "HKD", parsed.second)
    }

    val hkUrl = "https://www.hktoys.example.com/p/iron-man"
    val hkHtml = """
      <!doctype html>
      <html>
        <head>
          <meta property="og:title" content="Hot Toys Iron Man HK Edition" />
        </head>
        <body>
          <main>
            <h1>Hot Toys Iron Man HK Edition</h1>
            <div class="product-price">HK${'$'}1,299.00</div>
          </main>
        </body>
      </html>
    """.trimIndent()

    val drafts = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf(hkUrl),
      defaultType = "PREORDER",
      defaultPreorderDate = "2026-12-22",
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      fetcher = { FetchHtmlResult(finalUrl = hkUrl, html = hkHtml) },
      delayMsBetweenSameDomain = 0L,
      allowBrowserCaptureFallback = false
    )
    assertEquals(1, drafts.size)
    val draft = drafts.first()
    assertEquals("HKD", draft.currency)
    assertEquals(1299.0, draft.parsedPrice ?: 0.0, 0.001)
    assertTrue("El borrador en HKD debe ser válido para guardar", draft.isValidToSave)

    val (entities, _) = WishlistLinkImporter.prepareBatchSavePayload(
      drafts = drafts,
      existingWishlist = emptyList(),
      existingStores = emptyList()
    )
    assertEquals(1, entities.size)
    assertEquals("HKD", entities.first().currency)
    assertEquals(1299.0, entities.first().price, 0.001)
    assertEquals(129_900L, entities.first().priceCents)

    // itemprop="price" con HK$ sin meta product:price:currency
    val itempropHtml = """
      <!doctype html>
      <html>
        <head><title>HK Collectible</title></head>
        <body>
          <h1>HK Collectible</h1>
          <span itemprop="price" content="1299.00">HK${'$'}1,299.00</span>
        </body>
      </html>
    """.trimIndent()
    val parsedItemprop = WishlistLinkImporter.parseProductHtml(
      html = itempropHtml,
      pageUrl = "https://www.hktoys.example.com/p/itemprop",
      existingStores = emptyList()
    )
    assertEquals("HKD", parsedItemprop.currency)
    assertEquals(1299.0, parsedItemprop.price ?: 0.0, 0.001)

    // Snapshot de WebView reconoce HK$ como HKD y no como USD
    val probe = StoreWebViewPolicy.resolveProbeFromSnapshot(
      snapshot = WebViewExtractedSnapshot(
        url = hkUrl,
        title = "Hot Toys Iron Man HK Edition",
        priceText = "HK\$1,299.00",
        hasProductContent = true
      ),
      isJpyLockedStore = false
    )
    assertEquals("HKD", probe.detectedCurrency)
    assertFalse(probe.isJpyDetected)

    // Reglas de tiendas japonesas en JPY permanecen intactas
    val hljHtml = """
      <!doctype html>
      <html>
        <head><title>HG Gundam</title></head>
        <body>
          <h1>HG Gundam</h1>
          <span itemprop="price" content="14800">¥14,800</span>
        </body>
      </html>
    """.trimIndent()
    val parsedHlj = WishlistLinkImporter.parseProductHtml(
      html = hljHtml,
      pageUrl = "https://www.hlj.com/item/TEST123",
      existingStores = emptyList()
    )
    assertEquals("JPY", parsedHlj.currency)
    assertEquals(14800.0, parsedHlj.price ?: 0.0, 0.001)
  }

  @Test
  fun t03_manualHkdPreorder_showsOriginalHkDollarAndMxnInTable_excelAndCopilotContext() {
    assertEquals("HK\$1,299.00", formatWishlistOriginalPrice(1299.0, "HKD"))

    val hkdItem = WishlistEntity(
      id = "hkd_item_1",
      type = "PREORDER",
      title = "Hot Toys Batman HK",
      store = "HK Toys",
      preorderDate = "2026-12-22",
      releaseDate = "2027-06-30",
      currency = "HKD",
      price = 1299.0,
      status = "PENDING"
    )
    val jpyItem = WishlistEntity(
      id = "jpy_item_1",
      type = "PREORDER",
      title = "Nendoroid Miku",
      store = "AmiAmi",
      preorderDate = "2026-12-22",
      releaseDate = "2027-07-31",
      currency = "JPY",
      price = 6800.0,
      status = "PENDING"
    )
    val rateMap: (Double, String) -> Double = { amt, curr ->
      when (curr.uppercase()) {
        "HKD" -> amt * 2.60
        "JPY" -> amt * 0.13
        "USD" -> amt * 20.0
        "EUR" -> amt * 21.8
        else -> amt
      }
    }

    composeRule.setContent {
      MyApplicationTheme {
        WishlistScreen(
          state = FlujoUiState(
            wishlist = listOf(hkdItem, jpyItem),
            exchangeRates = ExchangeRatesState(hkdToMxn = 2.60)
          ),
          onRefreshRates = {},
          onConvertToMxn = rateMap,
          onSaveItem = {},
          onDeleteItem = {},
          onAcquireItem = { _, _, _ -> },
          onReopenItem = {}
        )
      }
    }
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("wishlist_lazy_list")
      .performScrollToNode(hasTestTag("wishlist_table_row_hkd_item_1"))
    composeRule.onNodeWithTag("wishlist_original_price_hkd_item_1", useUnmergedTree = true)
      .assertTextContains("HK\$1,299.00")
    composeRule.onNodeWithTag("wishlist_mxn_price_hkd_item_1", useUnmergedTree = true)
      .assertTextContains("\$3,377.40 MXN")

    // El registro guardado mantiene moneda y monto originales
    assertEquals("HKD", hkdItem.currency)
    assertEquals(1299.0, hkdItem.price, 0.0001)

    // Selector de moneda manual incluye HKD
    composeRule.onNodeWithTag("new_wishlist_item_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_currency_chip_HKD").assertExists()

    // Exportación Excel mantiene columnas y formatea HKD sin mezclar totales
    val xlsxBytes = WishlistExcelExporter.exportToBytes(
      items = listOf(hkdItem, jpyItem),
      exportDateIso = "2026-12-22",
      convertToMxn = rateMap
    )
    XSSFWorkbook(ByteArrayInputStream(xlsxBytes)).use { wb ->
      val sheet = wb.getSheet(WishlistExcelExporter.SHEET_PREORDERS)
      assertNotNull(sheet)
      val nonNullSheet = sheet!!
      val headerRow = nonNullSheet.getRow(1)
      WishlistExcelExporter.HEADERS.forEachIndexed { col, expected ->
        assertEquals(expected, headerRow.getCell(col).stringCellValue)
      }
      val hkdRow = nonNullSheet.getRow(2)
      assertEquals("HKD", hkdRow.getCell(2).stringCellValue)
      assertEquals(1299.0, hkdRow.getCell(3).numericCellValue, 0.001)
      assertTrue(hkdRow.getCell(3).cellStyle.dataFormatString.contains("HK$"))
      assertEquals(3377.40, hkdRow.getCell(4).numericCellValue, 0.01)

      val totalsRow = nonNullSheet.getRow(4)
      assertEquals("Mixta", totalsRow.getCell(2).stringCellValue)
      val mixedSummary = totalsRow.getCell(3).stringCellValue
      assertTrue(mixedSummary.contains("HKD 1,299.00"))
      assertTrue(mixedSummary.contains("JPY 6,800"))
    }

    // Contexto del Copiloto IA incluye HKD en modo Completo
    val contextText = BackupAndAiHelper.buildCopilotContext(
      question = "Resumen de preventas",
      priority = "Equilibrado",
      metrics = FinancialMetrics(),
      contextMode = BackupAndAiHelper.AiContextMode.FULL,
      ctxIncludeAccountNames = true,
      ctxIncludeBalances = true,
      wishlist = listOf(hkdItem)
    )
    assertTrue(contextText.contains("HK\$1,299.00 HKD"))
  }

  @Test
  fun t04_jsonBackup_exportsAndRestoresHkd_andLegacyBackupWithoutHkdRestores() {
    val account = AccountEntity(
      id = "acc_1",
      name = "Débito",
      type = "DEBIT",
      balanceCents = 500_000L
    )
    val hkdWish = WishlistEntity(
      id = "wish_hkd",
      type = "PREORDER",
      title = "Figura HKD",
      store = "HK Store",
      preorderDate = "2026-12-22",
      releaseDate = "2027-05-01",
      currency = "HKD",
      price = 1299.0,
      status = "PENDING"
    )
    val exportedJson = BackupAndAiHelper.exportBackupJson(
      userName = "Tester",
      accounts = listOf(account),
      accountCategories = emptyList(),
      movements = emptyList(),
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList(),
      wishlist = listOf(hkdWish)
    )
    val restored = BackupAndAiHelper.parseBackupJson(exportedJson, strictValidation = true)
    assertEquals(1, restored.wishlist.size)
    assertEquals("HKD", restored.wishlist.first().currency)
    assertEquals(1299.0, restored.wishlist.first().price, 0.001)

    // Respaldo previo sin HKD sigue restaurando sin error
    val legacyJson = """
      {
        "version": 3,
        "app": "FlujoControl Pro Native",
        "userName": "Legacy",
        "accounts": [
          {"id": "a1", "name": "Banco", "type": "DEBIT", "balance": 1000.0, "status": "ACTIVE"}
        ],
        "categories": [],
        "movements": [],
        "obligations": [],
        "budgets": [],
        "goals": [],
        "wishlist": [
          {"id": "w1", "type": "PREORDER", "title": "Item USD", "currency": "USD", "price": 50.0, "status": "PENDING"},
          {"id": "w2", "type": "WISHLIST", "title": "Item JPY", "currency": "JPY", "price": 5000.0, "status": "PENDING"},
          {"id": "w3", "type": "WISHLIST", "title": "Item MXN", "currency": "MXN", "price": 800.0, "status": "PENDING"}
        ]
      }
    """.trimIndent()
    val legacyRestored = BackupAndAiHelper.parseBackupJson(legacyJson, strictValidation = true)
    assertEquals(3, legacyRestored.wishlist.size)
    assertEquals(setOf("USD", "JPY", "MXN"), legacyRestored.wishlist.map { it.currency }.toSet())
  }

  @Test
  fun t05_customizableBannerSettings_hidesCurrencyPersistsAcrossRestart_andHistoryShowsAll() {
    val vm1 = MainViewModel(db.dao(), context)
    activateUiState(vm1)
    assertTrue(awaitCondition { !vm1.uiState.value.isDbLoading })
    assertEquals(setOf("USD", "JPY", "EUR", "HKD"), vm1.uiState.value.visibleBannerCurrencies)

    var historyState by mutableStateOf<FlujoUiState?>(null)

    composeRule.setContent {
      val uiState by vm1.uiState.collectAsState()
      MyApplicationTheme {
        val currentHistoryState = historyState
        if (currentHistoryState != null) {
          CurrencyMarketScreen(
            state = currentHistoryState,
            onBack = {},
            onRefreshLiveRates = {},
            onFetchHistory = { _, _ -> }
          )
        } else {
          Column(modifier = Modifier.fillMaxSize()) {
            if (uiState.showCurrencyBar && uiState.visibleBannerCurrencies.isNotEmpty()) {
              CurrencyTickerStrip(
                rates = uiState.exchangeRates,
                visibleCurrencies = uiState.visibleBannerCurrencies,
                onRefresh = {},
                onOpenCurrencyHistory = {}
              )
            }
            SettingsScreen(
              state = uiState,
              initialSection = SettingsSection.TOP_BAR,
              onToggleTheme = {},
              onToggleTelemetryBar = { vm1.toggleTelemetryBar() },
              onToggleCurrencyBar = { vm1.toggleCurrencyBar() },
              onToggleBannerCurrency = { vm1.toggleBannerCurrency(it) },
              onSaveAiConfig = { _, _, _, _, _, _ -> },
              onTestGeminiConnection = { _, _, _, _ -> },
              onOpenCategoryManager = {},
              onTestImmediateNotification = {},
              onAlertUpcoming7Days = {},
              onScheduleNotification = { _, _, _ -> }
            )
          }
        }
      }
    }
    composeRule.waitForIdle()

    // Por defecto se ven las 4 divisas en el banner incluyendo HK$
    composeRule.onNodeWithTag("currency_ticker_item_USD", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithTag("currency_ticker_item_JPY", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithTag("currency_ticker_item_EUR", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithTag("currency_ticker_item_HKD", useUnmergedTree = true).assertExists()

    // Apagar EUR en Ajustes -> Barra superior
    composeRule.onNodeWithTag("settings_section_list_top_bar")
      .performScrollToNode(hasTestTag("toggle_banner_currency_EUR"))
    composeRule.onNodeWithTag("toggle_banner_currency_EUR").performClick()
    assertTrue(awaitCondition { "EUR" !in vm1.uiState.value.visibleBannerCurrencies })
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("currency_ticker_item_EUR", useUnmergedTree = true).assertDoesNotExist()
    composeRule.onNodeWithTag("currency_ticker_item_USD", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithTag("currency_ticker_item_JPY", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithTag("currency_ticker_item_HKD", useUnmergedTree = true).assertExists()

    // Simular reinicio de la app con nuevo ViewModel sobre las mismas preferencias
    val vm2 = MainViewModel(db.dao(), context)
    activateUiState(vm2)
    assertTrue(awaitCondition { !vm2.uiState.value.isDbLoading })
    assertEquals(setOf("USD", "JPY", "HKD"), vm2.uiState.value.visibleBannerCurrencies)

    // No permitir dejar el banner sin ninguna divisa visible
    vm2.toggleBannerCurrency("USD")
    vm2.toggleBannerCurrency("JPY")
    assertTrue(awaitCondition { vm2.uiState.value.visibleBannerCurrencies == setOf("HKD") })
    vm2.toggleBannerCurrency("HKD")
    shadowOf(Looper.getMainLooper()).idle()
    assertEquals(setOf("HKD"), vm2.uiState.value.visibleBannerCurrencies)

    // Historial de divisas sigue mostrando las 4 aunque alguna esté oculta en el banner
    composeRule.runOnUiThread {
      historyState = vm2.uiState.value
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("currency_history_card_USD").assertIsDisplayed()
    composeRule.onNodeWithTag("currency_history_card_JPY").assertIsDisplayed()
    composeRule.onNodeWithTag("currency_history_card_EUR").assertIsDisplayed()
    composeRule.onNodeWithTag("currency_history_card_HKD").assertIsDisplayed()
  }
}
