package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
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
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AccountEntity
import com.example.data.local.FlujoControlDatabase
import com.example.data.local.MovementEntity
import com.example.data.local.WishlistEntity
import com.example.data.security.AppLogger
import com.example.domain.AppScreen
import com.example.domain.BackupAndAiHelper
import com.example.domain.DuplicateResolution
import com.example.domain.FetchHtmlResult
import com.example.domain.FinancialEngine
import com.example.domain.ImportDraftStatus
import com.example.domain.WishlistExcelExporter
import com.example.domain.WishlistLinkImporter
import com.example.ui.screens.WishlistScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.MainViewModel
import java.io.ByteArrayInputStream
import java.io.File
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * Importar preventas/deseos desde enlace (6.2.18 / versionCode 28 / BD v10).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseImportarEnlaces638Test {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var db: FlujoControlDatabase

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    AppLogger.initialize(context)
    WishlistLinkImporter.thumbnailLoaderForTests = { null }
    db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
  }

  @After
  fun tearDown() {
    WishlistLinkImporter.thumbnailLoaderForTests = null
    db.close()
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

  private suspend fun waitUntil(timeoutMs: Long = 3_000L, predicate: suspend () -> Boolean) {
    val start = System.currentTimeMillis()
    while (System.currentTimeMillis() - start < timeoutMs) {
      drainMainLoop(3)
      if (predicate()) return
      delay(25)
    }
  }

  @Test
  fun test1_ninNinGameHtmlExtraction_parsesExactTitlePriceCurrencyImageAndEstimatedRelease() {
    val html = """
      <!doctype html>
      <html lang="en">
      <head>
        <meta property="og:title" content="Metal Build Gundam Exia Ignored OG" />
        <meta property="product:price:amount" content="24,800" />
        <meta property="product:price:currency" content="JPY" />
        <meta property="og:image" content="/images/p/exia-metal-build.jpg" />
      </head>
      <body>
        <main>
          <h1>Metal Build Gundam Exia Repair IV (Limited Edition)</h1>
          <div id="availability_value">PRE-ORDER 2027/03</div>
        </main>
      </body>
      </html>
    """.trimIndent()

    val parsed = WishlistLinkImporter.parseProductHtml(
      html = html,
      pageUrl = "https://www.nin-nin-game.com/en/gundam/99999-metal-build-exia.html",
      existingStores = emptyList()
    )

    assertEquals("Metal Build Gundam Exia Repair IV (Limited Edition)", parsed.title)
    assertEquals(24800.0, parsed.price ?: 0.0, 0.001)
    assertEquals("JPY", parsed.currency)
    assertEquals("Nin-Nin Game", parsed.store)
    assertEquals("https://www.nin-nin-game.com/images/p/exia-metal-build.jpg", parsed.imageUrl)
    assertEquals("2027-03-01", parsed.releaseDate)
    assertTrue("Solo año/mes debe marcar fecha estimada", parsed.releaseDateEstimated)
    assertEquals("Lanzamiento estimado: 2027/03", parsed.notes)
    assertFalse(parsed.reviewTitle)
    assertFalse(parsed.reviewPrice)
    assertFalse(parsed.reviewCurrency)
  }

  @Test
  fun test2_generalJsonLdAndOpenGraph_preservesOriginalCurrencyWithoutMxnConversion() {
    val html = """
      <!doctype html>
      <html>
      <head>
        <meta property="og:title" content="OG Fallback Title" />
        <meta property="og:image" content="https://img.amiami.com/catalog/product/figure_fallback.jpg" />
        <script type="application/ld+json">
          {
            "@context": "https://schema.org",
            "@graph": [
              {
                "@type": "WebPage",
                "name": "Store Page"
              },
              {
                "@type": "Product",
                "name": "Nendoroid Racing Miku 2027 Ver.",
                "image": ["https://img.amiami.com/catalog/product/miku2027.jpg"],
                "releaseDate": "2027-11-20",
                "offers": {
                  "@type": "Offer",
                  "price": "189.99",
                  "priceCurrency": "USD"
                }
              }
            ]
          }
        </script>
      </head>
      <body><h1>Fallback H1</h1></body>
      </html>
    """.trimIndent()

    val parsed = WishlistLinkImporter.parseProductHtml(
      html = html,
      pageUrl = "https://www.amiami.com/eng/detail/?gcode=FIGURE-123456",
      existingStores = listOf("Amiami")
    )

    assertEquals("Nendoroid Racing Miku 2027 Ver.", parsed.title)
    assertEquals(189.99, parsed.price ?: 0.0, 0.001)
    assertEquals("USD", parsed.currency)
    assertEquals("Amiami", parsed.store)
    assertEquals("https://img.amiami.com/catalog/product/miku2027.jpg", parsed.imageUrl)
    assertEquals("2027-11-20", parsed.releaseDate)
    assertFalse("Fecha exacta YYYY-MM-DD no debe marcarse estimada", parsed.releaseDateEstimated)
    assertEquals("", parsed.notes)
  }

  @Test
  fun test3_localizedNumbersAndInternationalDates_parsesAllFormatsCorrectly() {
    assertEquals(12800.0, WishlistLinkImporter.parseLocalizedPrice("12,800") ?: -1.0, 0.001)
    assertEquals(1234.56, WishlistLinkImporter.parseLocalizedPrice("1,234.56") ?: -1.0, 0.001)
    assertEquals(1234.56, WishlistLinkImporter.parseLocalizedPrice("1.234,56") ?: -1.0, 0.001)
    assertEquals(49.99, WishlistLinkImporter.parseLocalizedPrice("49,99") ?: -1.0, 0.001)

    val jpExact = WishlistLinkImporter.parseReleaseDate("発売日: 2027年5月15日")!!
    assertEquals("2027-05-15", jpExact.isoDate)
    assertFalse(jpExact.isEstimated)

    val jpMonth = WishlistLinkImporter.parseReleaseDate("2027年5月予定")!!
    assertEquals("2027-05-01", jpMonth.isoDate)
    assertTrue(jpMonth.isEstimated)

    val esMonth = WishlistLinkImporter.parseReleaseDate("Lanzamiento dic 2027")!!
    assertEquals("2027-12-01", esMonth.isoDate)
    assertTrue(esMonth.isEstimated)

    val quarter = WishlistLinkImporter.parseReleaseDate("Estimated Q3 2027")!!
    assertEquals("2027-07-01", quarter.isoDate)
    assertTrue(quarter.isEstimated)

    val esExact = WishlistLinkImporter.parseReleaseDate("15 de octubre de 2027")!!
    assertEquals("2027-10-15", esExact.isoDate)
    assertFalse(esExact.isEstimated)
  }

  @Test
  fun test4_visibleTextFallback_flagsReviewAlertsAndLeavesBareDollarAmbiguous(): Unit = runBlocking {
    val bareDollarHtml = """
      <!doctype html>
      <html>
      <head><title>Figura Misteriosa</title></head>
      <body>
        <h1>Figura Misteriosa Edición Especial</h1>
        <p>Precio aproximado: $499.00</p>
        <p>Lanzamiento: Q4 2027</p>
      </body>
      </html>
    """.trimIndent()

    val drafts = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf("https://tienda-ejemplo.com/p/figura"),
      defaultType = "PREORDER",
      defaultPreorderDate = "2026-12-14",
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      fetcher = { url -> FetchHtmlResult(url, bareDollarHtml) },
      delayMsBetweenSameDomain = 0L
    )

    assertEquals(1, drafts.size)
    val draft = drafts.single()
    assertEquals(ImportDraftStatus.NEEDS_REVIEW, draft.status)
    assertTrue("Debe marcar alerta de precio desde texto visible", draft.reviewPrice)
    assertTrue("Debe marcar alerta de moneda por $ ambiguo", draft.reviewCurrency)
    assertTrue("Debe marcar alerta de fecha desde texto visible", draft.reviewDate)
    assertEquals("El $ sin país debe dejar moneda vacía", "", draft.currency)
    assertEquals(499.0, draft.parsedPrice ?: 0.0, 0.001)
    assertEquals("2027-10-01", draft.releaseDate)
    assertTrue(draft.releaseDateEstimated)
    assertFalse("No debe permitir guardar sin elegir moneda MXN/USD/JPY/EUR", draft.isValidToSave)
  }

  @Test
  fun test4b_composeReviewBadgeAndCurrencySelectionEnablesSave() {
    val bareDollarHtml = """
      <!doctype html>
      <html>
      <head><title>Figura Texto</title></head>
      <body>
        <h1>Figura Texto</h1>
        <p>Precio: $499.00</p>
      </body>
      </html>
    """.trimIndent()

    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    vm.wishlistHtmlFetcherForTests = { url -> FetchHtmlResult(url, bareDollarHtml) }
    vm.wishlistDelayMsBetweenSameDomainForTests = 0L

    composeRule.setContent {
      val mainUiState = vm.uiState.collectAsState().value
      val importState = vm.wishlistLinkImportState.collectAsState().value
      MyApplicationTheme {
        WishlistScreen(
          state = mainUiState,
          onRefreshRates = {},
          onConvertToMxn = { amt, _ -> amt * 20.0 },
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
      .performTextInput("https://tienda-ejemplo.com/p/figura")
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()

    waitComposeCondition { vm.wishlistLinkImportState.value.hasParsedBatch }
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("import_draft_review_badge_0").assertIsDisplayed()
    composeRule.onNodeWithTag("import_draft_currency_warning_0").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("confirm_save_import_batch_button").assertIsNotEnabled()

    // Nada guardado en Room antes de confirmar
    assertTrue(runBlocking { dao.getAllWishlistList().isEmpty() })

    composeRule.onNodeWithTag("import_draft_currency_USD_0").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("confirm_save_import_batch_button").assertIsEnabled()
  }

  @Test
  fun test5_urlSecuritySsrfAndNormalization_blocksUnsafeAndNormalizesTracking() {
    val blockedUrls = listOf(
      "file:///etc/passwd",
      "javascript:alert(1)",
      "http://localhost/item",
      "https://127.0.0.1/admin",
      "http://10.0.0.5/internal",
      "http://169.254.169.254/latest/meta-data/",
      "https://192.168.1.50/router",
      "http://172.16.0.1/panel",
      "https://[::1]/secret",
      "https://user:pass@nin-nin-game.com/item"
    )
    blockedUrls.forEach { url ->
      assertFalse("URL insegura debe rechazarse: $url", WishlistLinkImporter.isSafeRemoteUrlSyntax(url))
    }

    assertTrue(WishlistLinkImporter.isSafeRemoteUrlSyntax("https://www.nin-nin-game.com/en/123-item.html"))

    // DNS que resuelve a IP privada debe bloquearse
    assertFalse(
      WishlistLinkImporter.verifyRemoteUrlSafeWithDns("https://evil-rebind.example.com/item") {
        arrayOf(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
      }
    )
    assertFalse(
      WishlistLinkImporter.verifyRemoteUrlSafeWithDns("https://metadata-rebind.example.com/item") {
        arrayOf(InetAddress.getByAddress(byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte())))
      }
    )
    // DNS público pasa
    assertTrue(
      WishlistLinkImporter.verifyRemoteUrlSafeWithDns("https://www.amiami.com/eng/detail/") {
        arrayOf(InetAddress.getByAddress(byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34)))
      }
    )

    // Normalización y límite máximo 20
    assertEquals(
      "https://www.tienda.com/item?id=9",
      WishlistLinkImporter.normalizeWishlistUrl("HTTPS://WWW.Tienda.com/item/?utm_source=ig&id=9&utm_medium=social/#top")
    )

    val twentyFive = (1..25).joinToString("\n") { "https://example.com/item/$it" }
    val extracted = WishlistLinkImporter.extractUrlsFromText(twentyFive)
    assertEquals(20, extracted.size)
  }

  @Test
  fun test6_duplicateDetectionAndLaunchObligation_updatesOrSkipsWithoutTouchingBalances() {
    val dao = db.dao()
    val debit = AccountEntity(
      id = "acc_deb_6",
      name = "Nómina BBVA",
      type = "DEBIT",
      balanceCents = 1_500_000L, // $15,000.00
      status = "ACTIVE"
    )
    val existingWish = WishlistEntity(
      id = "wish_dup_1",
      type = "PREORDER",
      title = "Figura Antigua",
      store = "Nin-Nin Game",
      preorderDate = "2026-12-01",
      releaseDate = "2027-02-01",
      currency = "JPY",
      price = 10000.0,
      url = "https://www.nin-nin-game.com/en/figures/100-old.html?utm_source=x",
      notes = "Viejo",
      status = "PENDING"
    )
    runBlocking {
      dao.upsertAccount(debit)
      dao.upsertWishlistItem(existingWish)
    }

    val vm = MainViewModel(dao, context.applicationContext as Application)
    val dupHtml = """
      <html><head>
        <meta property="product:price:amount" content="12000" />
        <meta property="product:price:currency" content="JPY" />
        <meta property="og:image" content="https://www.nin-nin-game.com/img/new.jpg" />
      </head><body>
        <h1>Figura Actualizada</h1>
        <div>PRE-ORDER 2027/06</div>
      </body></html>
    """.trimIndent()
    val newHtml = """
      <html><head>
        <meta property="product:price:amount" content="150.00" />
        <meta property="product:price:currency" content="USD" />
      </head><body>
        <h1>Estatua Nueva</h1>
        <div>Release Date: 2027-08-15</div>
      </body></html>
    """.trimIndent()

    vm.wishlistDelayMsBetweenSameDomainForTests = 0L
    vm.wishlistHtmlFetcherForTests = { url ->
      when {
        url.contains("100-old") -> FetchHtmlResult("https://www.nin-nin-game.com/en/figures/100-old.html", dupHtml)
        else -> FetchHtmlResult("https://www.bigbadtoystore.com/Product/VariationDetails/NEW-1", newHtml)
      }
    }

    composeRule.setContent {
      val mainUiState = vm.uiState.collectAsState().value
      val importState = vm.wishlistLinkImportState.collectAsState().value
      MyApplicationTheme {
        WishlistScreen(
          state = mainUiState,
          onRefreshRates = {},
          onConvertToMxn = { amt, curr -> if (curr == "USD") amt * 20.0 else amt * 0.13 },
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
    composeRule.onNodeWithTag("link_import_urls_input").performTextInput(
      "https://www.nin-nin-game.com/en/figures/100-old.html\n" +
        "https://www.bigbadtoystore.com/Product/VariationDetails/NEW-1\n" +
        "https://www.bigbadtoystore.com/Product/VariationDetails/NEW-1/"
    )
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()
    waitComposeCondition { vm.wishlistLinkImportState.value.hasParsedBatch }
    composeRule.waitForIdle()

    // Draft 0 es duplicado de BD ("Ya existe"), Draft 1 es nuevo, Draft 2 es repetido en el lote ("Ya existe")
    composeRule.onNodeWithTag("import_draft_duplicate_badge_0").assertIsDisplayed()
    // Por defecto SKIP -> solo Draft 1 válido -> "Guardar 1"
    composeRule.onNodeWithText("Guardar 1").assertIsDisplayed()

    // Cambiar Draft 0 a "Actualizar datos"
    composeRule.onNodeWithTag("import_draft_dup_update_0").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithText("Guardar 2").assertIsDisplayed()

    // En Draft 1 (USD 150, lanzamiento 2027-08-15), capturar estimado MXN 3000 y activar obligación programada
    val draft1Id = vm.wishlistLinkImportState.value.drafts[1].draftId
    vm.updateWishlistImportDraft(draft1Id) {
      it.copy(estimatedMxnText = "3000.00", createScheduledObligation = true)
    }
    composeRule.waitForIdle()

    var summarySaved: Int? = null
    var summaryUpdated: Int? = null
    var summarySkipped: Int? = null
    var summaryObligations: Int? = null
    vm.confirmSaveWishlistImportBatch { s ->
      summarySaved = s.savedNew
      summaryUpdated = s.updatedExisting
      summarySkipped = s.skipped
      summaryObligations = s.createdObligations
    }
    waitComposeCondition { summarySaved != null }

    assertEquals(1, summarySaved)
    assertEquals(1, summaryUpdated)
    assertEquals(1, summarySkipped)
    assertEquals(1, summaryObligations)

    runBlocking {
      val allWish = dao.getAllWishlistList()
      assertEquals(2, allWish.size)
      val updatedOld = allWish.first { it.id == "wish_dup_1" }
      assertEquals("Figura Actualizada", updatedOld.title)
      assertEquals(12000.0, updatedOld.price, 0.001)
      assertEquals("https://www.nin-nin-game.com/img/new.jpg", updatedOld.imageUrl)

      val obs = dao.getAllObligationsList()
      assertEquals(1, obs.size)
      val launchOb = obs.single()
      assertEquals("ONCE", launchOb.frequency)
      assertEquals("EXPENSE", launchOb.type)
      assertEquals("2027-08-15", launchOb.dueDate)
      assertEquals(300_000L, launchOb.amountCents)
      assertFalse(launchOb.done)

      // Saldos y movimientos intactos
      assertEquals(1_500_000L, dao.getAccountById(debit.id)!!.balanceCents)
      assertTrue(dao.getAllMovementsList().isEmpty())
    }
  }

  @Test
  fun test7_perItemErrorResilienceAndCancellation_doesNotAbortBatchAndRespectsCancel() {
    // 7a. Test fetchHtmlSafely with synthetic OkHttp responses (403, PDF, valid HTML)
    val fakeClient = OkHttpClient.Builder()
      .addInterceptor(Interceptor { chain ->
        val url = chain.request().url.toString()
        when {
          url.contains("blocked403") -> Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(403)
            .message("Forbidden")
            .body("Access denied".toResponseBody("text/html".toMediaType()))
            .build()
          url.contains("pdffile") -> Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body("%PDF-1.4".toResponseBody("application/pdf".toMediaType()))
            .build()
          else -> Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(
              "<html><head><meta property='product:price:amount' content='50'/><meta property='product:price:currency' content='USD'/></head><body><h1>Item OK</h1></body></html>"
                .toResponseBody("text/html".toMediaType())
            )
            .build()
        }
      })
      .build()

    val drafts = runBlocking {
      WishlistLinkImporter.fetchAndParseBatch(
        urls = listOf(
          "https://shop1.example.com/ok1",
          "https://shop2.example.com/blocked403",
          "https://shop3.example.com/pdffile",
          "https://shop4.example.com/timeout"
        ),
        defaultType = "PREORDER",
        defaultPreorderDate = "2026-12-14",
        existingWishlist = emptyList(),
        existingStores = emptyList(),
        fetcher = { url ->
          if (url.contains("timeout")) throw SocketTimeoutException("Read timed out")
          WishlistLinkImporter.fetchHtmlSafely(
            rawUrl = url,
            client = fakeClient,
            enforcePublicHosts = false
          )
        },
        delayMsBetweenSameDomain = 0L
      )
    }

    assertEquals(4, drafts.size)
    assertEquals(ImportDraftStatus.READY, drafts[0].status)
    assertEquals(ImportDraftStatus.NEEDS_BROWSER_CAPTURE, drafts[1].status)
    assertTrue(drafts[1].errorMessage!!.contains("bloqueó", ignoreCase = true))
    assertEquals(ImportDraftStatus.NEEDS_BROWSER_CAPTURE, drafts[2].status)
    assertTrue(drafts[2].errorMessage!!.contains("información legible", ignoreCase = true))
    assertEquals(ImportDraftStatus.NEEDS_BROWSER_CAPTURE, drafts[3].status)
    assertTrue(drafts[3].errorMessage!!.contains("conectar", ignoreCase = true))

    // 7b. Cancelación a mitad del lote en MainViewModel detiene la lectura
    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    val startedSecond = CompletableDeferred<Unit>()
    val calls = AtomicInteger(0)
    vm.wishlistDelayMsBetweenSameDomainForTests = 0L
    vm.wishlistHtmlFetcherForTests = { url ->
      val idx = calls.incrementAndGet()
      if (idx == 1) {
        FetchHtmlResult(url, "<html><body><h1>Uno</h1><p>USD 10</p></body></html>")
      } else {
        startedSecond.complete(Unit)
        delay(10_000L)
        FetchHtmlResult(url, "<html><body><h1>Dos</h1></body></html>")
      }
    }

    vm.openWishlistLinkImporter()
    vm.updateWishlistImportInputText("https://a.com/1\nhttps://b.com/2\nhttps://c.com/3")
    vm.startWishlistLinkFetch()
    waitComposeCondition { startedSecond.isCompleted }
    vm.cancelWishlistLinkFetch()
    waitComposeCondition { !vm.wishlistLinkImportState.value.isFetching }

    assertFalse(vm.wishlistLinkImportState.value.isFetching)
    assertFalse(vm.wishlistLinkImportState.value.hasParsedBatch)
    assertEquals(2, calls.get())
    assertTrue(runBlocking { dao.getAllWishlistList().isEmpty() })
  }

  @Test
  fun test8_excelExport_includesImageUrlAndNeutralizesFormulaInjection() {
    val maliciousItem = WishlistEntity(
      id = "w_xls_1",
      type = "PREORDER",
      title = "=CMD('calc')",
      store = "+MaliciousStore",
      preorderDate = "2026-12-14",
      releaseDate = "2027-04-01",
      currency = "USD",
      price = 99.50,
      url = "https://www.amiami.com/eng/detail/?gcode=TEST-1",
      notes = "-SUM(A1:A2)",
      status = "PENDING",
      imageUrl = "https://img.amiami.com/test/pic.jpg"
    )

    val bytes = WishlistExcelExporter.exportToBytes(
      items = listOf(maliciousItem),
      exportDateIso = "2026-12-14",
      convertToMxn = { amt, _ -> amt * 20.0 }
    )
    assertTrue(bytes.isNotEmpty())

    XSSFWorkbook(ByteArrayInputStream(bytes)).use { wb ->
      val sheet = wb.getSheet("Preventas")
      assertNotNull(sheet)
      val headerRow = sheet.getRow(1)
      assertEquals("Imagen (URL)", headerRow.getCell(10).stringCellValue)

      val dataRow = sheet.getRow(2)
      val titleCell = dataRow.getCell(0)
      assertEquals(CellType.STRING, titleCell.cellType)
      assertEquals("'=CMD('calc')", titleCell.stringCellValue)

      val storeCell = dataRow.getCell(1)
      assertEquals(CellType.STRING, storeCell.cellType)
      assertEquals("'+MaliciousStore", storeCell.stringCellValue)

      assertEquals(CellType.NUMERIC, dataRow.getCell(5).cellType)
      assertEquals("2026-12-14", dataRow.getCell(5).localDateTimeCellValue.toLocalDate().toString())
      assertEquals("https://www.amiami.com/eng/detail/?gcode=TEST-1", dataRow.getCell(8).stringCellValue)

      val notesCell = dataRow.getCell(9)
      assertEquals(CellType.STRING, notesCell.cellType)
      assertEquals("'-SUM(A1:A2)", notesCell.stringCellValue)

      assertEquals("https://img.amiami.com/test/pic.jpg", dataRow.getCell(10).stringCellValue)
    }
  }

  @Test
  fun test9_actionSendShareIntent_withUrlOpensImporterAndWithoutUrlShowsToast() {
    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    composeRule.setContent {
      vm.uiState.collectAsState().value
    }
    composeRule.waitForIdle()

    // 9a. Con URL en el texto compartido: navega a WISHLIST y abre importador prellenado sin guardar nada
    val opened = vm.openWishlistLinkImporterFromSharedText(
      "Checa esta figura increíble https://www.nin-nin-game.com/en/12345-miku.html está en preventa!"
    )
    assertTrue(opened)
    waitComposeCondition { vm.uiState.value.currentScreen == AppScreen.WISHLIST }
    assertEquals(AppScreen.WISHLIST, vm.uiState.value.currentScreen)
    assertTrue(vm.wishlistLinkImportState.value.isOpen)
    assertEquals(
      "https://www.nin-nin-game.com/en/12345-miku.html",
      vm.wishlistLinkImportState.value.rawUrlsText
    )
    assertTrue(runBlocking { dao.getAllWishlistList().isEmpty() })

    vm.closeWishlistLinkImporter()
    vm.navigateTo(AppScreen.DASHBOARD)
    waitComposeCondition { vm.uiState.value.currentScreen == AppScreen.DASHBOARD }

    // 9b. Sin URL: NO abre importador y avisa por Toast
    val rejected = vm.openWishlistLinkImporterFromSharedText("Hola te mando este texto sin link")
    assertFalse(rejected)
    assertFalse(vm.wishlistLinkImportState.value.isOpen)
    waitComposeCondition {
      vm.uiState.value.toastMessage.orEmpty().contains("No se encontró ningún enlace", ignoreCase = true)
    }
    assertEquals(AppScreen.DASHBOARD, vm.uiState.value.currentScreen)

    // 9c. Verificar intent-filter ACTION_SEND text/plain en AndroidManifest y recepción en MainActivity
    val manifestFile = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml"))
      .first { it.exists() }
    val manifestXml = manifestFile.readText(Charsets.UTF_8)
    assertTrue(manifestXml.contains("android.intent.action.SEND"))
    assertTrue(manifestXml.contains("text/plain"))
    assertTrue(manifestXml.contains("singleTop"))

    val shareIntent = Intent(Intent.ACTION_SEND).apply {
      type = "text/plain"
      putExtra(Intent.EXTRA_TEXT, "Preventa https://www.amiami.com/eng/detail/?gcode=FIG-999")
    }
    val controller = Robolectric.buildActivity(MainActivity::class.java, shareIntent).create()
    try {
      drainMainLoop(15)
      val activity = controller.get()
      assertEquals(
        "Preventa https://www.amiami.com/eng/detail/?gcode=FIG-999",
        activity.intent?.getStringExtra(Intent.EXTRA_TEXT)
      )
    } finally {
      controller.destroy()
      drainMainLoop(10)
    }
  }

  @Test
  fun test10_roomMigration9To10_backupCompatibilityAndVersion6218(): Unit = runBlocking {
    val migDbName = "mig_9_to_10_${System.currentTimeMillis()}.db"
    context.deleteDatabase(migDbName)
    val dbFile = context.getDatabasePath(migDbName)
    dbFile.parentFile?.mkdirs()

    val v9Db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
    v9Db.execSQL("CREATE TABLE IF NOT EXISTS accounts (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, bankName TEXT NOT NULL, type TEXT NOT NULL, balance INTEGER NOT NULL, totalOriginal INTEGER, monthlyPayment INTEGER, creditLimit INTEGER, cutoffDay INTEGER, paymentDueDay INTEGER, endDate TEXT, apr INTEGER, catAnual INTEGER, color TEXT NOT NULL, imageUrl TEXT, status TEXT NOT NULL, paymentDueDaysAfterCutoff INTEGER, minimumPaymentFixedCents INTEGER)")
    v9Db.execSQL("CREATE TABLE IF NOT EXISTS account_categories (id TEXT NOT NULL PRIMARY KEY, accountId TEXT NOT NULL, name TEXT NOT NULL, type TEXT NOT NULL, icon TEXT NOT NULL)")
    v9Db.execSQL("CREATE TABLE IF NOT EXISTS movements (id TEXT NOT NULL PRIMARY KEY, date TEXT NOT NULL, type TEXT NOT NULL, amount INTEGER NOT NULL, accountId TEXT NOT NULL, toAccountId TEXT, title TEXT NOT NULL, category TEXT NOT NULL, obligationId TEXT, goalId TEXT, receipt TEXT)")
    v9Db.execSQL("CREATE TABLE IF NOT EXISTS obligations (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, type TEXT NOT NULL, category TEXT NOT NULL, amount INTEGER NOT NULL, frequency TEXT NOT NULL, dayOfMonth INTEGER, dayOfWeek INTEGER, dueDate TEXT, totalInstallments INTEGER, paidInstallments INTEGER, paymentRestriction TEXT NOT NULL, linkedAccountId TEXT, lastPaidKey TEXT, done INTEGER NOT NULL, reminderEnabled INTEGER NOT NULL, reminderDaysBefore INTEGER NOT NULL, reminderHour INTEGER NOT NULL, anchorMonth INTEGER, isCutoffNotice INTEGER NOT NULL)")
    v9Db.execSQL("CREATE TABLE IF NOT EXISTS budgets (category TEXT NOT NULL PRIMARY KEY, monthlyLimit INTEGER NOT NULL)")
    v9Db.execSQL("CREATE TABLE IF NOT EXISTS goals (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, target INTEGER NOT NULL, saved INTEGER NOT NULL, deadline TEXT NOT NULL)")
    v9Db.execSQL("CREATE TABLE IF NOT EXISTS wishlist (id TEXT NOT NULL PRIMARY KEY, type TEXT NOT NULL, title TEXT NOT NULL, store TEXT NOT NULL, preorderDate TEXT NOT NULL, releaseDate TEXT NOT NULL, currency TEXT NOT NULL, price INTEGER NOT NULL, url TEXT NOT NULL, notes TEXT NOT NULL, status TEXT NOT NULL, finalPaidAmountMxn INTEGER)")
    v9Db.execSQL("CREATE TABLE IF NOT EXISTS notification_logs (id TEXT NOT NULL PRIMARY KEY, obligationId TEXT, title TEXT NOT NULL, body TEXT NOT NULL, kind TEXT NOT NULL, scheduledAt INTEGER NOT NULL, sentAt INTEGER, status TEXT NOT NULL, createdAt INTEGER NOT NULL)")
    v9Db.execSQL("CREATE TABLE IF NOT EXISTS copilot_sessions (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, tokenMode TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
    v9Db.execSQL("CREATE TABLE IF NOT EXISTS copilot_messages (id TEXT NOT NULL PRIMARY KEY, sessionId TEXT NOT NULL, role TEXT NOT NULL, text TEXT NOT NULL, timestamp TEXT NOT NULL, hasImage INTEGER NOT NULL, imageCaption TEXT, estimatedTokens INTEGER NOT NULL, createdAt INTEGER NOT NULL)")
    v9Db.execSQL("CREATE TABLE IF NOT EXISTS credit_card_payment_receipts (movementId TEXT NOT NULL PRIMARY KEY, creditAccountId TEXT NOT NULL, revolvingReducedCents INTEGER NOT NULL, msiAdvancedCents INTEGER NOT NULL, obligationSnapshotsJson TEXT NOT NULL, createdAt INTEGER NOT NULL, partialMsiObligationId TEXT, partialMsiInstallmentNumber INTEGER, partialMsiAppliedCents INTEGER NOT NULL, partialMsiRemainingCents INTEGER NOT NULL, consumedPartialsJson TEXT NOT NULL)")

    v9Db.execSQL("CREATE INDEX IF NOT EXISTS index_movements_date ON movements (date)")
    v9Db.execSQL("CREATE INDEX IF NOT EXISTS index_movements_accountId ON movements (accountId)")
    v9Db.execSQL("CREATE INDEX IF NOT EXISTS index_movements_toAccountId ON movements (toAccountId)")
    v9Db.execSQL("CREATE INDEX IF NOT EXISTS index_movements_type_date ON movements (type, date)")
    v9Db.execSQL("CREATE INDEX IF NOT EXISTS index_obligations_linkedAccountId ON obligations (linkedAccountId)")
    v9Db.execSQL("CREATE INDEX IF NOT EXISTS index_obligations_done ON obligations (done)")
    v9Db.execSQL("CREATE INDEX IF NOT EXISTS index_account_categories_accountId ON account_categories (accountId)")
    v9Db.execSQL("CREATE INDEX IF NOT EXISTS index_notification_logs_status ON notification_logs (status)")
    v9Db.execSQL("CREATE INDEX IF NOT EXISTS index_notification_logs_obligationId ON notification_logs (obligationId)")
    v9Db.execSQL("CREATE INDEX IF NOT EXISTS index_notification_logs_scheduledAt ON notification_logs (scheduledAt)")
    v9Db.execSQL("CREATE INDEX IF NOT EXISTS index_copilot_sessions_updatedAt ON copilot_sessions (updatedAt)")
    v9Db.execSQL("CREATE INDEX IF NOT EXISTS index_copilot_messages_sessionId ON copilot_messages (sessionId)")
    v9Db.execSQL("CREATE INDEX IF NOT EXISTS index_copilot_messages_createdAt ON copilot_messages (createdAt)")
    v9Db.execSQL("CREATE INDEX IF NOT EXISTS index_credit_card_payment_receipts_creditAccountId ON credit_card_payment_receipts (creditAccountId)")

    v9Db.execSQL("INSERT INTO accounts VALUES ('acc_v9_1','Stori','Stori','CREDIT',250000,NULL,NULL,1000000,12,5,NULL,4000,NULL,'#10B981',NULL,'ACTIVE',NULL,10000)")
    v9Db.execSQL("INSERT INTO wishlist VALUES ('w_v9_1','PREORDER','Goku SHFiguarts','AmiAmi','2026-12-10','2027-05-01','JPY',950000,'https://www.amiami.com/test','Preorden vieja','PENDING',NULL)")
    v9Db.version = 9
    v9Db.close()

    val migrated = Room.databaseBuilder(context, FlujoControlDatabase::class.java, migDbName)
      .addMigrations(
        FlujoControlDatabase.MIGRATION_1_2,
        FlujoControlDatabase.MIGRATION_2_3,
        FlujoControlDatabase.MIGRATION_3_4,
        FlujoControlDatabase.MIGRATION_4_5,
        FlujoControlDatabase.MIGRATION_5_6,
        FlujoControlDatabase.MIGRATION_6_7,
        FlujoControlDatabase.MIGRATION_7_8,
        FlujoControlDatabase.MIGRATION_8_9,
        FlujoControlDatabase.MIGRATION_9_10,
        FlujoControlDatabase.MIGRATION_10_11
      )
      .allowMainThreadQueries()
      .build()

    val migDao = migrated.dao()
    val w = migDao.getAllWishlistList().first { it.id == "w_v9_1" }
    assertEquals("Goku SHFiguarts", w.title)
    assertNull("imageUrl previo debe migrar como null", w.imageUrl)
    assertEquals(2500_00L, migDao.getAccountById("acc_v9_1")!!.balanceCents)

    migrated.close()
    context.deleteDatabase(migDbName)

    // Compatibilidad de respaldo JSON con 6.2.17 (sin imageUrl) y con imageUrl en 6.2.18
    val legacyJson = """
      {
        "schema_version": 3,
        "user_name": "Usuario",
        "accounts": [],
        "account_categories": [],
        "movements": [],
        "obligations": [],
        "budgets": [],
        "goals": [],
        "wishlist": [
          {
            "id": "w_leg",
            "type": "PREORDER",
            "title": "Figura 6217",
            "store": "AmiAmi",
            "preorderDate": "2026-12-01",
            "releaseDate": "2027-01-01",
            "currency": "JPY",
            "price": 8000.0,
            "url": "https://www.amiami.com/old",
            "notes": "",
            "status": "PENDING"
          }
        ]
      }
    """.trimIndent()
    val parsedLegacy = BackupAndAiHelper.parseBackupJson(legacyJson, strictValidation = true)
    assertNull(parsedLegacy.wishlist.single().imageUrl)

    val modernJson = BackupAndAiHelper.exportBackupJson(
      userName = "Usuario",
      accounts = emptyList(),
      accountCategories = emptyList(),
      movements = emptyList(),
      obligations = emptyList(),
      budgets = emptyList(),
      goals = emptyList(),
      wishlist = listOf(
        WishlistEntity(
          id = "w_img",
          type = "PREORDER",
          title = "Con Imagen",
          store = "Nin-Nin Game",
          currency = "USD",
          price = 89.0,
          url = "https://www.nin-nin-game.com/p/1",
          imageUrl = "https://www.nin-nin-game.com/img/1.jpg"
        )
      )
    )
    val parsedModern = BackupAndAiHelper.parseBackupJson(modernJson, strictValidation = true)
    assertEquals("https://www.nin-nin-game.com/img/1.jpg", parsedModern.wishlist.single().imageUrl)

    assertTrue(BuildConfig.VERSION_NAME.startsWith("6.2."))
    assertTrue(BuildConfig.VERSION_CODE >= 29)
    assertEquals(11, FlujoControlDatabase.CURRENT_VERSION)

    val schemaFile = listOf("11.json", "10.json")
      .flatMap { name ->
        listOf(
          File("schemas/com.example.data.local.FlujoControlDatabase/$name"),
          File("app/schemas/com.example.data.local.FlujoControlDatabase/$name")
        )
      }
      .firstOrNull { it.exists() }
    assertNotNull("Schema exported json (11.json/10.json) debe existir", schemaFile)
    val validSchema = schemaFile!!
    assertTrue("Schema json debe pesar > 10 KB (actual=${validSchema.length()})", validSchema.length() > 10_240L)
    val dbObj = JSONObject(validSchema.readText()).getJSONObject("database")
    assertTrue(dbObj.getInt("version") >= 10)
    assertTrue(dbObj.getString("identityHash").isNotBlank())
  }
}
