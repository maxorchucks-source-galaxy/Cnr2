package com.example

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.WishlistEntity
import com.example.data.security.AppLogger
import com.example.domain.BackupAndAiHelper
import com.example.domain.FetchHtmlResult
import com.example.domain.ImportDraftStatus
import com.example.domain.InMemoryBatchCookieJar
import com.example.domain.InMemoryStoreCurrencyPrefs
import com.example.domain.SharedPrefsStoreCurrencyPrefs
import com.example.domain.StoreParserRules
import com.example.domain.WishlistExcelExporter
import com.example.domain.WishlistLinkImporter
import com.example.ui.screens.WishlistScreen
import com.example.ui.screens.sortWishlistItems
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.MainViewModel
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.json.JSONObject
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
 * Ronda 6.2.19 (versionCode 29 / BD v11):
 * Parsers dedicados para 7 tiendas japonesas siempre en JPY, cambio seguro a JPY con
 * cookie en memoria por lote y StoreCurrencyPrefs, filtrado de precios/fechas trampa,
 * ordenación en WishlistScreen, exportación Excel mejorada y migración Room v10 -> v11.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseTiendasJpy639Test {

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
      .edit()
      .clear()
      .commit()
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
    repeat(steps) {
      shadowOf(Looper.getMainLooper()).idle()
    }
  }

  private fun waitComposeCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
    composeRule.waitUntil(timeoutMillis = timeoutMs) {
      drainMainLoop(3)
      predicate()
    }
  }

  @Test
  fun test1_allJapaneseStoreFixtures_extractExactFieldsDatesAndStoreStatus() {
    // 1. Nin-Nin Game
    val nin = WishlistLinkImporter.parseProductHtml(
      html = readStoreFixture("nin_nin_game.html"),
      pageUrl = "https://www.nin-nin-game.com/en/gundam/1001-freedom.html"
    )
    assertEquals("Metal Build Freedom Gundam Concept 2", nin.title)
    assertEquals(12042.0, nin.price ?: 0.0, 0.001)
    assertEquals("JPY", nin.currency)
    assertEquals("Nin-Nin Game", nin.store)
    assertEquals("2027-03-31", nin.releaseDate)
    assertFalse(nin.releaseDateEstimated)
    assertTrue(nin.notes.contains("Precio lista/tachado: ¥14500"))
    assertEquals("https://www.nin-nin-game.com/img/p/freedom-mb.jpg", nin.imageUrl)
    assertTrue(nin.isJpyLockedStore)

    // 2. AmiAmi
    val ami = WishlistLinkImporter.parseProductHtml(
      html = readStoreFixture("amiami.html"),
      pageUrl = "https://www.amiami.com/eng/detail/?gcode=TOY-RBT-9932"
    )
    assertEquals("CCSTOYS Mortal Mind Evangelion Unit-01", ami.title)
    assertEquals(22000.0, ami.price ?: 0.0, 0.001)
    assertEquals("JPY", ami.currency)
    assertEquals("AmiAmi", ami.store)
    assertEquals("2027-05-01", ami.releaseDate)
    assertTrue(ami.releaseDateEstimated)
    assertEquals("May-2027", ami.releaseOriginalLabel)
    assertEquals("Available for Pre-order", ami.storeStatus)
    assertTrue(ami.notes.contains("Precio lista/tachado: ¥24800"))

    // 3. Hobby Genki (ignora Due date 31-07-2027 y usa Availability date 08/31/2027 MM/DD/YYYY)
    val genki = WishlistLinkImporter.parseProductHtml(
      html = readStoreFixture("hobby_genki.html"),
      pageUrl = "https://hobby-genki.com/en/square-enix/2200-sephiroth.html"
    )
    assertEquals("Play Arts Kai Sephiroth", genki.title)
    assertEquals(16500.0, genki.price ?: 0.0, 0.001)
    assertEquals("JPY", genki.currency)
    assertEquals("Hobby Genki", genki.store)
    assertEquals("2027-08-31", genki.releaseDate)
    assertFalse(genki.releaseDateEstimated)
    assertTrue(genki.notes.contains("Precio lista/tachado: ¥18000"))

    // 4. HLJ en JPY (expected to release in Sept. 2027, ignora Cancellation Deadline)
    val hlj = WishlistLinkImporter.parseProductHtml(
      html = readStoreFixture("hlj_jpy.html"),
      pageUrl = "https://www.hlj.com/rg-rx-78-2-ver-2-ban1234"
    )
    assertEquals("RG RX-78-2 Gundam Ver. 2.0", hlj.title)
    assertEquals(14800.0, hlj.price ?: 0.0, 0.001)
    assertEquals("JPY", hlj.currency)
    assertEquals("HLJ", hlj.store)
    assertEquals("2027-09-01", hlj.releaseDate)
    assertTrue(hlj.releaseDateEstimated)
    assertEquals("Sept. 2027", hlj.releaseOriginalLabel)
    assertEquals("Available for Pre-order", hlj.storeStatus)

    // 5. Yoyaku Now (12.800 ¥, ignora tabla Tasa de conversión estimada, Fecha 2026 / 11, Liberada al publico)
    val yoyaku = WishlistLinkImporter.parseProductHtml(
      html = readStoreFixture("yoyaku_now.html"),
      pageUrl = "https://www.yoyakunow.com/es/item/5500"
    )
    assertEquals("Hatsune Miku Symphony 1/7 Scale", yoyaku.title)
    assertEquals(12800.0, yoyaku.price ?: 0.0, 0.001)
    assertEquals("JPY", yoyaku.currency)
    assertEquals("Yoyaku Now", yoyaku.store)
    assertEquals("2026-11-01", yoyaku.releaseDate)
    assertTrue(yoyaku.releaseDateEstimated)
    assertEquals("2026 / 11", yoyaku.releaseOriginalLabel)
    assertEquals("Liberada al publico", yoyaku.storeStatus)

    // 6. Hobby Search (After Feb(Dec. 7, 2026 Pre-order start.) -> 2027-02-01 + reviewDate=true)
    val hs = WishlistLinkImporter.parseProductHtml(
      html = readStoreFixture("hobby_search.html"),
      pageUrl = "https://www.1999.co.jp/eng/11122233"
    )
    assertEquals("MGSD Wing Gundam Zero EW", hs.title)
    assertEquals(19800.0, hs.price ?: 0.0, 0.001)
    assertEquals("JPY", hs.currency)
    assertEquals("Hobby Search", hs.store)
    assertEquals("2027-02-01", hs.releaseDate)
    assertTrue(hs.releaseDateEstimated)
    assertTrue("After Feb debe requerir revisión manual", hs.reviewDate)
    assertTrue(hs.releaseOriginalLabel.orEmpty().contains("After Feb", ignoreCase = true))

    // 7. Mandarake (tienda japonesa protegida con lock JPY)
    val mandarakeHtml = """
      <html><body><main class="detail_block">
        <h1>S.H.Figuarts Vegeta</h1>
        <p>Price: ¥8,500</p>
      </main></body></html>
    """.trimIndent()
    val mand = WishlistLinkImporter.parseProductHtml(
      html = mandarakeHtml,
      pageUrl = "https://order.mandarake.co.jp/order/detailPage/item?itemCode=123456&lang=en"
    )
    assertEquals("Mandarake", mand.store)
    assertTrue(mand.isJpyLockedStore)
    assertEquals("JPY", mand.currency)
    assertEquals(8500.0, mand.price ?: 0.0, 0.001)
  }

  @Test
  fun test2_hljMxnWithoutSwitch_flagsNeedsReviewWithEmptyJpyAndBlocksSaveUntilManualJpyPrice(): Unit = runBlocking {
    val hljMxn = readStoreFixture("hlj_mxn.html")
    val drafts = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf("https://www.hlj.com/pg-unleashed-zaku-ban99"),
      defaultType = "PREORDER",
      defaultPreorderDate = "2026-12-15",
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      fetcher = { url -> FetchHtmlResult(url, hljMxn) },
      delayMsBetweenSameDomain = 0L
    )

    assertEquals(1, drafts.size)
    val d = drafts.single()
    assertEquals(ImportDraftStatus.NEEDS_REVIEW, d.status)
    assertTrue(d.isJpyLockedStore)
    assertTrue(d.reviewCurrency)
    assertTrue(d.reviewPrice)
    assertEquals("JPY", d.currency)
    assertEquals("No debe guardar el monto MXN como JPY", "", d.priceText)
    assertNull(d.parsedPrice)
    assertTrue(d.notes.contains("Precio visto en MXN: 1650.00, no es el precio en yenes"))
    assertEquals("Order Stop", d.storeStatus)
    assertFalse("NEEDS_REVIEW sin precio en JPY NO se puede guardar", d.isValidToSave)
  }

  @Test
  fun test2b_composePreviewForLockedJpyStore_hidesMxnUsdEurChipsAndDisablesSaveUntilValidJpy() {
    val hljMxn = readStoreFixture("hlj_mxn.html")
    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    vm.wishlistHtmlFetcherForTests = { url -> FetchHtmlResult(url, hljMxn) }
    vm.wishlistDelayMsBetweenSameDomainForTests = 0L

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
          onConfirmSaveImportBatch = { vm.confirmSaveWishlistImportBatch() }
        )
      }
    }

    composeRule.onNodeWithTag("open_link_importer_button").performClick()
    composeRule.onNodeWithTag("link_import_urls_input")
      .performTextInput("https://www.hlj.com/pg-unleashed-zaku-ban99")
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()

    waitComposeCondition { vm.wishlistLinkImportState.value.hasParsedBatch }
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("import_draft_currency_jpy_locked_0").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("import_draft_currency_warning_0").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("import_draft_store_status_0").performScrollTo().assertIsDisplayed()
    assertTrue(composeRule.onAllNodesWithText("MXN").fetchSemanticsNodes().none {
      it.config.toString().contains("import_draft_currency_MXN_0")
    })
    composeRule.onNodeWithTag("confirm_save_import_batch_button").assertIsNotEnabled()

    // Escribir 0 no habilita guardar
    composeRule.onNodeWithTag("import_draft_price_0").performScrollTo().performTextReplacement("0")
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("confirm_save_import_batch_button").assertIsNotEnabled()

    // Escribir precio en yenes > 0 habilita guardar
    composeRule.onNodeWithTag("import_draft_price_0").performScrollTo().performTextReplacement("18500")
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("confirm_save_import_batch_button").assertIsEnabled()
  }

  @Test
  fun test3_ninNinEurSafeSwitch_retriesOnceWithBatchCookieJarAndPersistsSanitizedRule(): Unit = runBlocking {
    val eurHtml = readStoreFixture("nin_nin_game_eur.html")
    val jpyHtml = readStoreFixture("nin_nin_game.html")

    // 3a. Seguridad de sanitizeJpySwitchQuery: rechaza tokens/sesión
    assertNull(StoreParserRules.sanitizeJpySwitchQuery("SubmitCurrency=1&id_currency=3&PHPSESSID=secret123"))
    assertNull(StoreParserRules.sanitizeJpySwitchQuery("currency=JPY&token=abc"))
    assertNull(StoreParserRules.sanitizeJpySwitchQuery("currency=USD"))
    assertEquals(
      "SubmitCurrency=1&id_currency=3",
      StoreParserRules.sanitizeJpySwitchQuery("SubmitCurrency=1&id_currency=3&utm_source=ig")
    )

    // 3b. Verificar InMemoryBatchCookieJar en memoria (guarda y reenvía dentro del lote, sin persistir ni compartir entre lotes)
    val cookieJar = InMemoryBatchCookieJar()
    val ninUrl = "https://www.nin-nin-game.com/en/gundam/1001-freedom.html".toHttpUrl()
    val parsedCookie = requireNotNull(Cookie.parse(ninUrl, "id_currency=3; Path=/; HttpOnly"))
    cookieJar.saveFromResponse(ninUrl, listOf(parsedCookie))
    assertEquals(1, cookieJar.snapshotCountForHost("www.nin-nin-game.com"))
    assertEquals("id_currency", cookieJar.loadForRequest(ninUrl).single().name)
    assertTrue(InMemoryBatchCookieJar().loadForRequest(ninUrl).isEmpty())

    // 3c. Flujo EUR -> JPY con 1 reintento seguro y persistencia en StoreCurrencyPrefs
    val requestsCount = AtomicInteger(0)
    val prefs = InMemoryStoreCurrencyPrefs()
    val drafts = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf("https://www.nin-nin-game.com/en/gundam/1001-freedom.html"),
      defaultType = "PREORDER",
      defaultPreorderDate = "2026-12-15",
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      fetcher = { target ->
        requestsCount.incrementAndGet()
        if (target.contains("id_currency=3")) {
          FetchHtmlResult(target, jpyHtml)
        } else {
          FetchHtmlResult(target, eurHtml)
        }
      },
      delayMsBetweenSameDomain = 0L,
      storeCurrencyPrefs = prefs
    )

    assertEquals(2, requestsCount.get())
    assertEquals(1, drafts.size)
    val draft = drafts.single()
    assertEquals(ImportDraftStatus.READY, draft.status)
    assertEquals("JPY", draft.currency)
    assertEquals("12042", draft.priceText)
    assertEquals("https://www.nin-nin-game.com/en/gundam/1001-freedom.html", draft.normalizedUrl)
    assertEquals("SubmitCurrency=1&id_currency=3", prefs.getPreferredJpyRule("nin-nin-game.com"))
  }

  @Test
  fun test4_noiseFilteringDepositsAndMultipleVariants_flagsNeedsReviewSafely() {
    val depositHtml = """
      <html><body><main class="item-detail">
        <h1>Resin Statue Deposit</h1>
        <p>Deposit required: ¥5,000 (down payment only)</p>
        <p>Release Date: 2027/06/15</p>
      </main></body></html>
    """.trimIndent()
    val dep = WishlistLinkImporter.parseProductHtml(depositHtml, "https://www.amiami.com/eng/detail/?gcode=DEP-1")
    assertTrue(dep.reviewPrice)
    assertTrue(dep.notes.contains("depósito/anticipo", ignoreCase = true))

    val multiVariantHtml = """
      <html><body><main class="product-detail">
        <h1>Figura Con Variantes</h1>
        <span class="variant-price">¥12,000</span>
        <span class="variant-price">¥18,500</span>
      </main></body></html>
    """.trimIndent()
    val multi = WishlistLinkImporter.parseProductHtml(multiVariantHtml, "https://www.hlj.com/multi-1")
    assertTrue(multi.reviewPrice)
    assertTrue(multi.notes.contains("Múltiples precios", ignoreCase = true))
  }

  @Test
  fun test5_numberParserAndReleaseDates_handlesJpyDotsEarlyMidLateAndAfterMonth() {
    assertEquals(12800.0, WishlistLinkImporter.parseLocalizedPrice("12.800 ¥") ?: -1.0, 0.001)
    assertEquals(12800.0, WishlistLinkImporter.parseLocalizedPrice("12,800") ?: -1.0, 0.001)
    assertEquals(1234.56, WishlistLinkImporter.parseLocalizedPrice("1,234.56") ?: -1.0, 0.001)
    assertEquals(49.99, WishlistLinkImporter.parseLocalizedPrice("49,99") ?: -1.0, 0.001)

    val lateMay = WishlistLinkImporter.parseReleaseDate("Late May 2027")!!
    assertEquals("2027-05-31", lateMay.isoDate)
    assertTrue(lateMay.isEstimated)
    assertEquals("Late May 2027", lateMay.originalLabel)

    val earlyFeb = WishlistLinkImporter.parseReleaseDate("Early Feb 2027")!!
    assertEquals("2027-02-01", earlyFeb.isoDate)
    assertTrue(earlyFeb.isEstimated)

    val midAug = WishlistLinkImporter.parseReleaseDate("Mid Aug 2027")!!
    assertEquals("2027-08-15", midAug.isoDate)
    assertTrue(midAug.isEstimated)

    val afterFeb = WishlistLinkImporter.parseReleaseDate("After Feb(Dec. 7, 2026 Pre-order start.)")!!
    assertEquals("2027-02-01", afterFeb.isoDate)
    assertTrue(afterFeb.isEstimated)
    assertTrue(afterFeb.requiresReview)
  }

  @Test
  fun test6_amiamiDuplicateAllowlistAndRoom10To11MigrationAndBackup(): Unit = runBlocking {
    val u1 = "https://www.amiami.com/eng/detail/?gcode=TOY-RBT-9932&utm_source=twitter&ct=1"
    val u2 = "https://www.amiami.com/eng/detail/?fbclid=xyz&gcode=TOY-RBT-9932"
    assertEquals(
      "https://www.amiami.com/eng/detail?gcode=TOY-RBT-9932",
      WishlistLinkImporter.normalizeWishlistUrl(u1)
    )
    assertEquals(WishlistLinkImporter.normalizeWishlistUrl(u1), WishlistLinkImporter.normalizeWishlistUrl(u2))

    val existing = WishlistEntity(
      id = "ami_1",
      type = "PREORDER",
      title = "Eva 01",
      store = "AmiAmi",
      currency = "JPY",
      price = 22000.0,
      url = u1,
      status = "PENDING"
    )
    val batch = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf(u2),
      defaultType = "PREORDER",
      defaultPreorderDate = "2026-12-15",
      existingWishlist = listOf(existing),
      existingStores = listOf("AmiAmi"),
      fetcher = { url -> FetchHtmlResult(url, readStoreFixture("amiami.html")) },
      delayMsBetweenSameDomain = 0L
    )
    assertTrue(batch.single().isDuplicate)
    assertEquals("ami_1", batch.single().duplicateExistingId)

    // Migración Room v10 -> v11
    val migDbName = "mig_10_to_11_${System.currentTimeMillis()}.db"
    context.deleteDatabase(migDbName)
    val dbFile = context.getDatabasePath(migDbName)
    dbFile.parentFile?.mkdirs()

    val v10Db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
    v10Db.execSQL("CREATE TABLE IF NOT EXISTS accounts (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, bankName TEXT NOT NULL, type TEXT NOT NULL, balance INTEGER NOT NULL, totalOriginal INTEGER, monthlyPayment INTEGER, creditLimit INTEGER, cutoffDay INTEGER, paymentDueDay INTEGER, endDate TEXT, apr INTEGER, catAnual INTEGER, color TEXT NOT NULL, imageUrl TEXT, status TEXT NOT NULL, paymentDueDaysAfterCutoff INTEGER, minimumPaymentFixedCents INTEGER)")
    v10Db.execSQL("CREATE TABLE IF NOT EXISTS account_categories (id TEXT NOT NULL PRIMARY KEY, accountId TEXT NOT NULL, name TEXT NOT NULL, type TEXT NOT NULL, icon TEXT NOT NULL)")
    v10Db.execSQL("CREATE TABLE IF NOT EXISTS movements (id TEXT NOT NULL PRIMARY KEY, date TEXT NOT NULL, type TEXT NOT NULL, amount INTEGER NOT NULL, accountId TEXT NOT NULL, toAccountId TEXT, title TEXT NOT NULL, category TEXT NOT NULL, obligationId TEXT, goalId TEXT, receipt TEXT)")
    v10Db.execSQL("CREATE TABLE IF NOT EXISTS obligations (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, type TEXT NOT NULL, category TEXT NOT NULL, amount INTEGER NOT NULL, frequency TEXT NOT NULL, dayOfMonth INTEGER, dayOfWeek INTEGER, dueDate TEXT, totalInstallments INTEGER, paidInstallments INTEGER, paymentRestriction TEXT NOT NULL, linkedAccountId TEXT, lastPaidKey TEXT, done INTEGER NOT NULL, reminderEnabled INTEGER NOT NULL, reminderDaysBefore INTEGER NOT NULL, reminderHour INTEGER NOT NULL, anchorMonth INTEGER, isCutoffNotice INTEGER NOT NULL)")
    v10Db.execSQL("CREATE TABLE IF NOT EXISTS budgets (category TEXT NOT NULL PRIMARY KEY, monthlyLimit INTEGER NOT NULL)")
    v10Db.execSQL("CREATE TABLE IF NOT EXISTS goals (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, target INTEGER NOT NULL, saved INTEGER NOT NULL, deadline TEXT NOT NULL)")
    v10Db.execSQL("CREATE TABLE IF NOT EXISTS wishlist (id TEXT NOT NULL PRIMARY KEY, type TEXT NOT NULL, title TEXT NOT NULL, store TEXT NOT NULL, preorderDate TEXT NOT NULL, releaseDate TEXT NOT NULL, currency TEXT NOT NULL, price INTEGER NOT NULL, url TEXT NOT NULL, notes TEXT NOT NULL, status TEXT NOT NULL, finalPaidAmountMxn INTEGER, imageUrl TEXT)")
    v10Db.execSQL("CREATE TABLE IF NOT EXISTS notification_logs (id TEXT NOT NULL PRIMARY KEY, obligationId TEXT, title TEXT NOT NULL, body TEXT NOT NULL, kind TEXT NOT NULL, scheduledAt INTEGER NOT NULL, sentAt INTEGER, status TEXT NOT NULL, createdAt INTEGER NOT NULL)")
    v10Db.execSQL("CREATE TABLE IF NOT EXISTS copilot_sessions (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, tokenMode TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
    v10Db.execSQL("CREATE TABLE IF NOT EXISTS copilot_messages (id TEXT NOT NULL PRIMARY KEY, sessionId TEXT NOT NULL, role TEXT NOT NULL, text TEXT NOT NULL, timestamp TEXT NOT NULL, hasImage INTEGER NOT NULL, imageCaption TEXT, estimatedTokens INTEGER NOT NULL, createdAt INTEGER NOT NULL)")
    v10Db.execSQL("CREATE TABLE IF NOT EXISTS credit_card_payment_receipts (movementId TEXT NOT NULL PRIMARY KEY, creditAccountId TEXT NOT NULL, revolvingReducedCents INTEGER NOT NULL, msiAdvancedCents INTEGER NOT NULL, obligationSnapshotsJson TEXT NOT NULL, createdAt INTEGER NOT NULL, partialMsiObligationId TEXT, partialMsiInstallmentNumber INTEGER, partialMsiAppliedCents INTEGER NOT NULL, partialMsiRemainingCents INTEGER NOT NULL, consumedPartialsJson TEXT NOT NULL)")
    v10Db.execSQL("CREATE INDEX IF NOT EXISTS index_movements_date ON movements (date)")
    v10Db.execSQL("CREATE INDEX IF NOT EXISTS index_movements_accountId ON movements (accountId)")
    v10Db.execSQL("CREATE INDEX IF NOT EXISTS index_movements_toAccountId ON movements (toAccountId)")
    v10Db.execSQL("CREATE INDEX IF NOT EXISTS index_movements_type_date ON movements (type, date)")
    v10Db.execSQL("CREATE INDEX IF NOT EXISTS index_obligations_linkedAccountId ON obligations (linkedAccountId)")
    v10Db.execSQL("CREATE INDEX IF NOT EXISTS index_obligations_done ON obligations (done)")
    v10Db.execSQL("CREATE INDEX IF NOT EXISTS index_account_categories_accountId ON account_categories (accountId)")
    v10Db.execSQL("CREATE INDEX IF NOT EXISTS index_notification_logs_status ON notification_logs (status)")
    v10Db.execSQL("CREATE INDEX IF NOT EXISTS index_notification_logs_obligationId ON notification_logs (obligationId)")
    v10Db.execSQL("CREATE INDEX IF NOT EXISTS index_notification_logs_scheduledAt ON notification_logs (scheduledAt)")
    v10Db.execSQL("CREATE INDEX IF NOT EXISTS index_copilot_sessions_updatedAt ON copilot_sessions (updatedAt)")
    v10Db.execSQL("CREATE INDEX IF NOT EXISTS index_copilot_messages_sessionId ON copilot_messages (sessionId)")
    v10Db.execSQL("CREATE INDEX IF NOT EXISTS index_copilot_messages_createdAt ON copilot_messages (createdAt)")
    v10Db.execSQL("CREATE INDEX IF NOT EXISTS index_credit_card_payment_receipts_creditAccountId ON credit_card_payment_receipts (creditAccountId)")
    v10Db.execSQL("INSERT INTO wishlist VALUES ('w_v10_1','PREORDER','Goku JPY','AmiAmi','2026-12-10','2027-05-01','JPY',950000,'https://www.amiami.com/test','Preorden vieja','PENDING',NULL,'https://img.amiami.com/a.jpg')")
    v10Db.version = 10
    v10Db.close()

    val migrated = Room.databaseBuilder(context, FlujoControlDatabase::class.java, migDbName)
      .addMigrations(FlujoControlDatabase.MIGRATION_10_11)
      .allowMainThreadQueries()
      .build()
    val migratedItem = migrated.dao().getAllWishlistList().single()
    assertEquals("Goku JPY", migratedItem.title)
    assertEquals(9500.0, migratedItem.price, 0.001)
    assertEquals("JPY", migratedItem.currency)
    assertFalse(migratedItem.releaseDateEstimated)
    assertNull(migratedItem.releaseOriginalLabel)
    assertNull(migratedItem.storeStatus)
    migrated.close()
    context.deleteDatabase(migDbName)

    // Compatibilidad de respaldo JSON 6.2.18 -> 6.2.19 y round-trip 6.2.19
    val backup6219 = BackupAndAiHelper.exportBackupJson(
      userName = "Usuario",
      accounts = emptyList(),
      accountCategories = emptyList(),
      movements = emptyList(),
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList(),
      wishlist = listOf(
        WishlistEntity(
          id = "w_yoyaku",
          type = "PREORDER",
          title = "Miku Scale",
          store = "Yoyaku Now",
          preorderDate = "2026-12-15",
          releaseDate = "2026-11-01",
          currency = "JPY",
          price = 12800.0,
          url = "https://www.yoyakunow.com/es/item/5500",
          releaseDateEstimated = true,
          releaseOriginalLabel = "2026 / 11",
          storeStatus = "Liberada al publico"
        )
      )
    )
    val parsed6219 = BackupAndAiHelper.parseBackupJson(backup6219, strictValidation = true)
    val restored = parsed6219.wishlist.single()
    assertTrue(restored.releaseDateEstimated)
    assertEquals("2026 / 11", restored.releaseOriginalLabel)
    assertEquals("Liberada al publico", restored.storeStatus)
  }

  @Test
  fun test7_storePrefsAcrossViewModels_staleRuleClearedAndWishlistSortingInUi() {
    val eurHtml = readStoreFixture("nin_nin_game_eur.html")
    val jpyHtml = readStoreFixture("nin_nin_game.html")
    val eurWithoutSwitchHtml = """
      <html><body><h1>Metal Build Freedom Gundam Concept 2</h1>
        <span itemprop="price" content="84.90">84,90 €</span>
        <meta itemprop="priceCurrency" content="EUR" />
      </body></html>
    """.trimIndent()

    // Lote 1 en MainViewModel #1 descubre y persiste la regla en SharedPreferences
    val dao = db.dao()
    val vm1 = MainViewModel(dao, context.applicationContext as Application)
    vm1.wishlistDelayMsBetweenSameDomainForTests = 0L
    vm1.wishlistHtmlFetcherForTests = { url ->
      if (url.contains("id_currency=3")) FetchHtmlResult(url, jpyHtml)
      else FetchHtmlResult(url, eurHtml)
    }
    vm1.openWishlistLinkImporter()
    vm1.updateWishlistImportInputText("https://www.nin-nin-game.com/en/gundam/1001-freedom.html")
    vm1.startWishlistLinkFetch()
    waitComposeCondition { vm1.wishlistLinkImportState.value.hasParsedBatch }
    assertEquals("12042", vm1.wishlistLinkImportState.value.drafts.single().priceText)

    val persistedPrefs = SharedPrefsStoreCurrencyPrefs(context)
    assertEquals("SubmitCurrency=1&id_currency=3", persistedPrefs.getPreferredJpyRule("nin-nin-game.com"))

    // Lote 2 en MainViewModel #2: aunque la página EUR no traiga el link, usa la regla persistida automáticamente
    val vm2 = MainViewModel(dao, context.applicationContext as Application)
    vm2.wishlistDelayMsBetweenSameDomainForTests = 0L
    vm2.wishlistHtmlFetcherForTests = { url ->
      if (url.contains("id_currency=3")) FetchHtmlResult(url, jpyHtml)
      else FetchHtmlResult(url, eurWithoutSwitchHtml)
    }
    vm2.openWishlistLinkImporter()
    vm2.updateWishlistImportInputText("https://www.nin-nin-game.com/en/gundam/1001-freedom.html")
    vm2.startWishlistLinkFetch()
    waitComposeCondition { vm2.wishlistLinkImportState.value.hasParsedBatch }
    assertEquals(ImportDraftStatus.READY, vm2.wishlistLinkImportState.value.drafts.single().status)
    assertEquals("12042", vm2.wishlistLinkImportState.value.drafts.single().priceText)

    // Lote 3: la tienda cambió el mecanismo y el parámetro guardado ya devuelve EUR -> limpia preferencia y marca NEEDS_REVIEW
    vm2.wishlistHtmlFetcherForTests = { url -> FetchHtmlResult(url, eurWithoutSwitchHtml) }
    vm2.openWishlistLinkImporter()
    vm2.updateWishlistImportInputText("https://www.nin-nin-game.com/en/gundam/1001-freedom.html")
    vm2.startWishlistLinkFetch()
    waitComposeCondition { vm2.wishlistLinkImportState.value.hasParsedBatch }
    val failedSwitchDraft = vm2.wishlistLinkImportState.value.drafts.single()
    assertEquals(ImportDraftStatus.NEEDS_REVIEW, failedSwitchDraft.status)
    assertTrue(failedSwitchDraft.reviewCurrency)
    assertEquals("", failedSwitchDraft.priceText)
    assertFalse(failedSwitchDraft.isValidToSave)
    assertNull("Regla obsoleta debe limpiarse", persistedPrefs.getPreferredJpyRule("nin-nin-game.com"))

    // Ordenación en WishlistScreen (Salida / Pedido con vacías al final)
    val unsortList = listOf(
      WishlistEntity(
        id = "s_blank",
        type = "PREORDER",
        title = "Figura Sin Fechas",
        store = "HLJ",
        preorderDate = "",
        releaseDate = "",
        currency = "JPY",
        price = 5000.0
      ),
      WishlistEntity(
        id = "s_later",
        type = "PREORDER",
        title = "Figura Nov 2027",
        store = "AmiAmi",
        preorderDate = "2026-10-01",
        releaseDate = "2027-11-01",
        currency = "JPY",
        price = 10000.0
      ),
      WishlistEntity(
        id = "s_soon",
        type = "PREORDER",
        title = "Figura Feb 2027",
        store = "Nin-Nin Game",
        preorderDate = "2026-12-01",
        releaseDate = "2027-02-15",
        currency = "JPY",
        price = 12000.0
      )
    )
    assertEquals(
      listOf("s_soon", "s_later", "s_blank"),
      sortWishlistItems(unsortList, "RELEASE_DATE").map { it.id }
    )
    assertEquals(
      listOf("s_later", "s_soon", "s_blank"),
      sortWishlistItems(unsortList, "PREORDER_DATE").map { it.id }
    )

    val sortState = FlujoUiState(wishlist = unsortList)
    composeRule.setContent {
      MyApplicationTheme {
        WishlistScreen(
          state = sortState,
          onRefreshRates = {},
          onConvertToMxn = { amt, _ -> amt * 0.132 },
          onSaveItem = {},
          onDeleteItem = {},
          onAcquireItem = { _, _, _ -> },
          onReopenItem = {}
        )
      }
    }
    composeRule.onNodeWithTag("wishlist_sort_release_date").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_item_card_s_later"))
    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_item_card_s_blank"))
    val yLaterRel = composeRule.onNodeWithTag("wishlist_item_card_s_later").fetchSemanticsNode().positionInRoot.y
    val yBlankRel = composeRule.onNodeWithTag("wishlist_item_card_s_blank").fetchSemanticsNode().positionInRoot.y
    assertTrue("Sin fecha de salida debe quedar al final", yLaterRel < yBlankRel)

    composeRule.onNodeWithTag("wishlist_sort_default").performScrollTo().performClick()
    composeRule.onNodeWithTag("wishlist_sort_preorder_date").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_item_card_s_soon"))
    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_item_card_s_blank"))
    val ySoonPre = composeRule.onNodeWithTag("wishlist_item_card_s_soon").fetchSemanticsNode().positionInRoot.y
    val yBlankPre = composeRule.onNodeWithTag("wishlist_item_card_s_blank").fetchSemanticsNode().positionInRoot.y
    assertTrue("Sin fecha de pedido debe quedar al final", ySoonPre < yBlankPre)
  }

  @Test
  fun test8_excelExportDatesJpyFormatNonMixedTotalsAndSchemas6219() {
    val items = listOf(
      WishlistEntity(
        id = "x_jpy",
        type = "PREORDER",
        title = "Miku Yoyaku",
        store = "Yoyaku Now",
        preorderDate = "2026-12-10",
        releaseDate = "2026-11-01",
        currency = "JPY",
        price = 12800.0,
        url = "https://www.yoyakunow.com/es/item/5500",
        notes = "Nota",
        status = "PENDING",
        releaseDateEstimated = true,
        releaseOriginalLabel = "2026 / 11",
        storeStatus = "Liberada al publico"
      ),
      WishlistEntity(
        id = "x_mxn",
        type = "PREORDER",
        title = "=CMD('mal')",
        store = "Amazon MX",
        preorderDate = "2026-12-12",
        releaseDate = "2027-01-15",
        currency = "MXN",
        price = 2450.0,
        url = "https://www.amazon.com.mx/dp/1",
        notes = "Local",
        status = "ACQUIRED",
        finalPaidAmountMxn = 2450.0,
        releaseDateEstimated = false,
        storeStatus = null
      ),
      WishlistEntity(
        id = "x_wish_jpy",
        type = "WISHLIST",
        title = "Freedom MB",
        store = "Nin-Nin Game",
        preorderDate = "2026-12-14",
        releaseDate = "2027-03-31",
        currency = "JPY",
        price = 12042.0,
        url = "https://www.nin-nin-game.com/en/1001-freedom.html",
        status = "PENDING",
        releaseDateEstimated = false,
        storeStatus = "Available for Pre-order"
      )
    )

    val bytes = WishlistExcelExporter.exportToBytes(
      items = items,
      exportDateIso = "2026-12-15",
      convertToMxn = { amt, curr -> if (curr == "JPY") amt * 0.14 else amt }
    )
    XSSFWorkbook(ByteArrayInputStream(bytes)).use { wb ->
      val pre = wb.getSheet("Preventas")
      assertEquals("¿Fecha estimada?", pre.getRow(1).getCell(11).stringCellValue)
      assertEquals("Estado en tienda", pre.getRow(1).getCell(12).stringCellValue)

      val r2 = pre.getRow(2)
      assertEquals(12800.0, r2.getCell(3).numericCellValue, 0.001)
      assertTrue(r2.getCell(3).cellStyle.dataFormatString.contains("¥"))
      assertEquals(CellType.NUMERIC, r2.getCell(5).cellType)
      assertEquals("2026-12-10", r2.getCell(5).localDateTimeCellValue.toLocalDate().toString())
      assertEquals(CellType.NUMERIC, r2.getCell(6).cellType)
      assertEquals("2026-11-01", r2.getCell(6).localDateTimeCellValue.toLocalDate().toString())
      assertEquals("Sí", r2.getCell(11).stringCellValue)
      assertEquals("Liberada al publico", r2.getCell(12).stringCellValue)

      val r3 = pre.getRow(3)
      assertEquals("'=CMD('mal')", r3.getCell(0).stringCellValue)
      assertEquals("No", r3.getCell(11).stringCellValue)

      val totalsMixed = pre.getRow(4)
      assertEquals("Mixta", totalsMixed.getCell(2).stringCellValue)
      assertEquals(CellType.STRING, totalsMixed.getCell(3).cellType)
      assertEquals("JPY 12,800 | MXN 2,450.00", totalsMixed.getCell(3).stringCellValue)

      val wish = wb.getSheet("Deseos")
      val wishTotals = wish.getRow(3)
      assertEquals("JPY", wishTotals.getCell(2).stringCellValue)
      assertEquals(12042.0, wishTotals.getCell(3).numericCellValue, 0.001)
      assertTrue(wishTotals.getCell(3).cellStyle.dataFormatString.contains("¥"))
    }

    assertEquals("6.2.19", BuildConfig.VERSION_NAME)
    assertEquals(29, BuildConfig.VERSION_CODE)
    assertEquals(11, FlujoControlDatabase.CURRENT_VERSION)

    listOf(10, 11).forEach { ver ->
      val schemaFile = File("schemas/com.example.data.local.FlujoControlDatabase/$ver.json")
        .takeIf { it.exists() }
        ?: File("app/schemas/com.example.data.local.FlujoControlDatabase/$ver.json")
      assertTrue("$ver.json debe existir", schemaFile.exists())
      assertTrue("$ver.json debe pesar > 10 KB (${schemaFile.length()})", schemaFile.length() > 10_240L)
      val dbObj = JSONObject(schemaFile.readText()).getJSONObject("database")
      assertEquals(ver, dbObj.getInt("version"))
      assertTrue(dbObj.getString("identityHash").isNotBlank())
    }
  }
}
