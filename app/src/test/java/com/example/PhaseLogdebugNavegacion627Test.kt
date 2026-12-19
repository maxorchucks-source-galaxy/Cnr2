package com.example

import android.app.Application
import android.content.Context
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.FlujoControlDatabase
import com.example.data.security.AppLogger
import com.example.domain.DirectFetchFallbackMode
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
import java.net.ConnectException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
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
 * Ronda 6.2.27 (versionCode 37 / BD v11):
 * - Lectura directa con hasta 2 reintentos seguros, separación DNS/conexión/403/bloqueo privado
 *   y registro completo en Logdebug sin IPs ni query params.
 * - Footer de diálogos (Importar, Revisar, Navegador de tienda) estrictamente por encima
 *   de la barra de navegación simulada (56dp) en pantalla chica (360dp) con fontScale 1.3x.
 * - AppLogger completo (sesión, dispositivo, red, CrashRecovery, sanitización estricta, exportación).
 * - Flujo por defecto AUTO_BROWSER + autocaptura Strong Body sin auto-guardado.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseLogdebugNavegacion627Test {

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
    AppLogger.initialize(context)
    AppLogger.clearLogs(context)
    AppLogger.flushForTests()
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

  @Test
  fun t01_dnsAndConnectionErrors_retryUpTo2Times_reportExactReasonAndLogSanitizedDetails() = runBlocking {
    val secretUrl = "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html?token=supersecret&session=abc999"

    // 1. Fallo DNS (UnknownHostException): reintenta 2 veces (3 intentos en total)
    val dnsAttempts = AtomicInteger(0)
    var dnsThrown: Throwable? = null
    try {
      WishlistLinkImporter.fetchHtmlSafely(
        rawUrl = secretUrl,
        dnsLookup = {
          dnsAttempts.incrementAndGet()
          throw UnknownHostException("Unable to resolve host www.nin-nin-game.com")
        },
        enforcePublicHosts = true,
        maxRetries = 2,
        retryBackoffMs = 0L
      )
    } catch (t: Throwable) {
      dnsThrown = t
    }
    assertNotNull(dnsThrown)
    assertEquals("DNS debe ejecutar 1 intento inicial + 2 reintentos", 3, dnsAttempts.get())
    val (dnsMsg, dnsCode) = WishlistLinkImporter.mapFetchErrorWithPhaseCode(dnsThrown!!)
    assertEquals("DNS", dnsCode)
    assertTrue(dnsMsg.contains("DNS", ignoreCase = true))
    assertFalse(dnsMsg.contains("página detenida", ignoreCase = true))

    // 2. Conexión rechazada (ConnectException): reintenta 2 veces (3 intentos en total)
    val connAttempts = AtomicInteger(0)
    val connectRefusedClient = OkHttpClient.Builder()
      .addInterceptor {
        connAttempts.incrementAndGet()
        throw ConnectException("Failed to connect to www.nin-nin-game.com/203.0.113.10:443")
      }
      .build()
    var connThrown: Throwable? = null
    try {
      WishlistLinkImporter.fetchHtmlSafely(
        rawUrl = secretUrl,
        client = connectRefusedClient,
        enforcePublicHosts = false,
        maxRetries = 2,
        retryBackoffMs = 0L
      )
    } catch (t: Throwable) {
      connThrown = t
    }
    assertNotNull(connThrown)
    assertEquals("ConnectException debe ejecutar 3 intentos totales", 3, connAttempts.get())
    val (connMsg, connCode) = WishlistLinkImporter.mapFetchErrorWithPhaseCode(connThrown!!)
    assertEquals("Conexión rechazada", connCode)
    assertTrue(connMsg.contains("Conexión rechazada", ignoreCase = true))
    assertFalse(connMsg.contains("página detenida", ignoreCase = true))

    // 3. Validación DNS rechaza IP privada -> SIN reintentos, motivo explícito (no "Sin conexión") y sin IP en log
    val privateDnsAttempts = AtomicInteger(0)
    val privateDrafts = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf("https://evil.example.com/product?secret=private123"),
      defaultType = "PREORDER",
      defaultPreorderDate = "2026-12-16",
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      fetcher = { u ->
        WishlistLinkImporter.fetchHtmlSafely(
          rawUrl = u,
          dnsLookup = {
            privateDnsAttempts.incrementAndGet()
            arrayOf(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
          },
          enforcePublicHosts = true,
          maxRetries = 2,
          retryBackoffMs = 0L
        )
      },
      delayMsBetweenSameDomain = 0L
    )
    assertEquals(1, privateDnsAttempts.get())
    assertEquals(ImportDraftStatus.FAILED, privateDrafts.single().status)
    assertEquals("Bloqueo DNS", privateDrafts.single().directFetchPhaseCode)
    assertTrue(privateDrafts.single().errorMessage.orEmpty().contains("red privada", ignoreCase = true))
    assertFalse(privateDrafts.single().errorMessage.orEmpty().contains("Sin conexión", ignoreCase = true))

    // 4. Recuperación automática en el reintento 2 tras fallo DNS transitorio en el intento 1
    val transientDnsAttempts = AtomicInteger(0)
    val okClient = OkHttpClient.Builder()
      .addInterceptor { chain ->
        Response.Builder()
          .request(chain.request())
          .protocol(Protocol.HTTP_1_1)
          .code(200)
          .message("OK")
          .header("Content-Type", "text/html; charset=utf-8")
          .body("<html><head><title>Recovered</title></head><body>OK</body></html>".toResponseBody("text/html".toMediaType()))
          .build()
      }
      .build()
    val recovered = WishlistLinkImporter.fetchHtmlSafely(
      rawUrl = "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html",
      client = okClient,
      dnsLookup = {
        if (transientDnsAttempts.incrementAndGet() == 1) {
          throw UnknownHostException("temporary dns glitch")
        }
        arrayOf(InetAddress.getByAddress(byteArrayOf(93, 184.toByte(), 216.toByte(), 34)))
      },
      enforcePublicHosts = true,
      maxRetries = 2,
      retryBackoffMs = 0L
    )
    assertEquals(2, transientDnsAttempts.get())
    assertTrue(recovered.html.contains("Recovered"))

    // Verificar Logdebug: registra intentos, fases, excepciones y NUNCA query params ni IP privada
    AppLogger.flushForTests()
    val logBlob = AppLogger.readRecentLines(context, limit = 200).joinToString("\n")
    assertTrue(logBlob.contains("dns_unresolved"))
    assertTrue(logBlob.contains("ConnectException"))
    assertTrue(logBlob.contains("dns_private_blocked"))
    assertTrue(logBlob.contains("https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html"))
    assertFalse("No debe registrar query params secretos", logBlob.contains("supersecret"))
    assertFalse("No debe registrar session query param", logBlob.contains("abc999"))
    assertFalse("No debe registrar IP privada", logBlob.contains("127.0.0.1"))
  }

  @Test
  fun t02_http403_reportsBlocked403NotNoConnection_zeroConnectionRetriesAndLogsHttp403() = runBlocking {
    val callCounter = AtomicInteger(0)
    val client403 = OkHttpClient.Builder()
      .addInterceptor { chain ->
        callCounter.incrementAndGet()
        Response.Builder()
          .request(chain.request())
          .protocol(Protocol.HTTP_1_1)
          .code(403)
          .message("Forbidden")
          .body("<html><body>Access Denied</body></html>".toResponseBody("text/html".toMediaType()))
          .build()
      }
      .build()

    val drafts = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf("https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html?ref=share"),
      defaultType = "PREORDER",
      defaultPreorderDate = "2026-12-16",
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      fetcher = { url ->
        WishlistLinkImporter.fetchHtmlSafely(
          rawUrl = url,
          client = client403,
          enforcePublicHosts = false,
          maxRetries = 2,
          retryBackoffMs = 0L
        )
      },
      delayMsBetweenSameDomain = 0L,
      allowBrowserCaptureFallback = true
    )

    assertEquals("HTTP 403 no debe reintentarse como error de red", 1, callCounter.get())
    val draft = drafts.single()
    assertEquals(ImportDraftStatus.NEEDS_BROWSER_CAPTURE, draft.status)
    assertEquals("403", draft.directFetchPhaseCode)
    assertEquals("La tienda bloqueó la lectura (403)", draft.errorMessage)
    assertFalse(draft.errorMessage.orEmpty().contains("Sin conexión", ignoreCase = true))
    assertFalse(draft.errorMessage.orEmpty().contains("página detenida", ignoreCase = true))

    AppLogger.flushForTests()
    val logs = AppLogger.readRecentLines(context, limit = 100).joinToString("\n")
    assertTrue(logs.contains("http=403"))
    assertTrue(logs.contains("retryable=false"))
    assertFalse(logs.contains("ref=share"))
  }

  @Test
  fun t03_simulatedNavigationBarInsets_keepFooterButtonsStrictlyAboveNavBarInAllImportDialogs() {
    val simulatedNavBarBottom = 56.dp
    val simulatedStatusBarTop = 28.dp
    val activeDialog = mutableStateOf("IMPORT_STEP_A")

    val sampleDraft = ImportedWishlistDraft(
      draftId = "d-safe-1",
      originalUrl = "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html",
      finalUrl = "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html",
      normalizedUrl = "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html",
      status = ImportDraftStatus.READY,
      title = "Strong Body 1/12 Action Figure",
      store = "Nin-Nin Game",
      priceText = "7608",
      currency = "JPY",
      releaseDate = "2027-06-30",
      isJpyLockedStore = true
    )
    val sampleSnap = WebViewExtractedSnapshot(
      url = sampleDraft.originalUrl,
      title = sampleDraft.title,
      priceText = "¥7,608",
      currencyText = "JPY",
      releaseDateText = "PRE-ORDER 2027/06/30",
      hasProductContent = true
    )

    composeRule.setContent {
      val baseDensity = LocalDensity.current
      CompositionLocalProvider(
        LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
      ) {
        MyApplicationTheme {
          when (activeDialog.value) {
            "IMPORT_STEP_A" -> WishlistLinkImportDialog(
              state = WishlistLinkImportUiState(
                isOpen = true,
                rawUrlsText = sampleDraft.originalUrl,
                hasParsedBatch = false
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
              onConfirmSave = {},
              bottomSystemInset = simulatedNavBarBottom,
              topSystemInset = simulatedStatusBarTop
            )
            "IMPORT_STEP_B" -> WishlistLinkImportDialog(
              state = WishlistLinkImportUiState(
                isOpen = true,
                rawUrlsText = sampleDraft.originalUrl,
                drafts = listOf(sampleDraft),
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
              onConfirmSave = {},
              bottomSystemInset = simulatedNavBarBottom,
              topSystemInset = simulatedStatusBarTop
            )
            else -> WishlistStoreWebViewDialog(
              initialUrl = sampleDraft.originalUrl,
              draftTitle = sampleDraft.title,
              draftId = sampleDraft.draftId,
              autoCaptureOnDetect = false,
              bottomSystemInset = simulatedNavBarBottom,
              topSystemInset = simulatedStatusBarTop,
              testPageProbeOverride = {
                StoreWebViewPolicy.resolveProbeFromSnapshot(sampleSnap, isJpyLockedStore = true)
              },
              testSnapshotProvider = { sampleSnap to "<html></html>" },
              onDismiss = {},
              onUsePageData = { _, _, _, _ -> }
            )
          }
        }
      }
    }

    fun assertFooterAboveSimulatedNavBar(scaffoldTag: String, buttonTags: List<String>) {
      composeRule.waitForIdle()
      val scaffoldBounds = composeRule.onNodeWithTag(scaffoldTag).getUnclippedBoundsInRoot()
      val safeBottomLimit = scaffoldBounds.bottom - simulatedNavBarBottom
      buttonTags.forEach { tag ->
        val node = composeRule.onNodeWithTag(tag)
        node.assertIsDisplayed().assertIsEnabled()
        val b = node.getUnclippedBoundsInRoot()
        assertTrue(
          "$tag altura < 52dp (${b.bottom - b.top})",
          (b.bottom - b.top) >= 51.5.dp
        )
        assertTrue(
          "$tag invade barra de navegación simulada: bottom=${b.bottom} > safeBottomLimit=$safeBottomLimit (scaffoldBottom=${scaffoldBounds.bottom}, navBar=$simulatedNavBarBottom)",
          b.bottom <= safeBottomLimit + 1.dp
        )
        assertTrue("$tag desborda derecha: ${b.right} > ${scaffoldBounds.right}", b.right <= scaffoldBounds.right + 1.dp)
        assertTrue("$tag desborda izquierda: ${b.left} < ${scaffoldBounds.left}", b.left >= scaffoldBounds.left - 1.dp)
      }
    }

    // 1. Paso A: Importar desde enlace (Cancelar / Leer enlaces)
    assertFooterAboveSimulatedNavBar(
      scaffoldTag = "link_import_dialog_scaffold",
      buttonTags = listOf("link_import_footer_close_button", "start_link_fetch_button")
    )

    // 2. Paso B: Revisar enlaces (Cerrar / Guardar 1)
    activeDialog.value = "IMPORT_STEP_B"
    assertFooterAboveSimulatedNavBar(
      scaffoldTag = "link_import_dialog_scaffold",
      buttonTags = listOf("link_import_footer_close_button", "confirm_save_import_batch_button")
    )

    // 3. Navegador de tienda (Cancelar / Capturar datos de esta página)
    activeDialog.value = "WEBVIEW"
    assertFooterAboveSimulatedNavBar(
      scaffoldTag = "store_webview_scaffold",
      buttonTags = listOf("store_webview_cancel_button", "store_webview_use_page_button")
    )
  }

  @Test
  fun t04_appLogger_recordsSessionDeviceCrashRecoveryNetworkAndSanitizesSensitiveDataAndExports() {
    // Simular cierre inesperado en sesión anterior
    context.getSharedPreferences("flujocontrol_native_prefs", Context.MODE_PRIVATE)
      .edit()
      .putBoolean("pref_app_log_last_session_clean_exit", false)
      .putString("pref_app_log_last_session_id", "prev99")
      .commit()

    AppLogger.logAppAndDeviceStartup(
      context = context,
      versionName = BuildConfig.VERSION_NAME,
      versionCode = BuildConfig.VERSION_CODE,
      forceForTests = true
    )

    // Sanitización estricta de URLs, cookies, tokens, contraseñas y montos financieros
    val safeUrl = AppLogger.sanitizeUrlForLog(
      "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html?id_currency=3&token=abc123#price"
    )
    assertEquals("https://www.nin-nin-game.com/en/scale-figures/12345-strong-body.html", safeUrl)

    val sanitizedMsg = AppLogger.sanitizeMessage(
      "http=403 ms=145 Cookie: id_currency=3; PHPSESSID=xyz987 password=MiClaveSecreta token=tok_999 precio ¥7,608 o $1,250.50 y 500 MXN"
    )
    assertTrue(sanitizedMsg.contains("http=403"))
    assertTrue(sanitizedMsg.contains("ms=145"))
    assertFalse(sanitizedMsg.contains("xyz987"))
    assertFalse(sanitizedMsg.contains("MiClaveSecreta"))
    assertFalse(sanitizedMsg.contains("tok_999"))
    assertFalse(sanitizedMsg.contains("7,608"))
    assertFalse(sanitizedMsg.contains("1,250.50"))
    assertFalse(sanitizedMsg.contains("500 MXN"))

    // Verificar describeNetworkState sin IP ni ubicación
    val noNetDesc = AppLogger.describeNetworkState(caps = null, linkProps = null)
    assertTrue(noNetDesc.contains("transport=NONE"))
    assertTrue(noNetDesc.contains("vpn=false"))
    AppLogger.i("Network", "state(test): $noNetDesc")

    // Registrar un mensaje con datos sensibles y confirmar que sale sanitizado en archivo
    AppLogger.i("TestPrivacy", "Cookie: PHPSESSID=super_cookie_val monto=¥7,608 url=https://store.jp/p/1?auth=secret77")
    AppLogger.flushForTests()

    val lines = AppLogger.readRecentLines(context, limit = 50)
    val blob = lines.joinToString("\n")
    assertTrue("Cada línea debe llevar sid=${AppLogger.sessionId}", blob.contains("[sid=${AppLogger.sessionId}]"))
    assertTrue(blob.contains("[Startup]"))
    assertTrue(blob.contains("app=${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE})"))
    assertTrue(blob.contains("fontScale="))
    assertTrue(blob.contains("navMode="))
    assertTrue(blob.contains("[CrashRecovery]"))
    assertTrue(blob.contains("prev99"))
    assertFalse(blob.contains("super_cookie_val"))
    assertFalse(blob.contains("secret77"))
    assertFalse(blob.contains("7,608"))

    // Exportación a archivo .txt + Intent de compartir
    val exportFile = AppLogger.prepareLogFileForExport(context)
    assertNotNull(exportFile)
    assertTrue(exportFile!!.exists() && exportFile.length() > 0L)
    val exportedText = exportFile.readText(Charsets.UTF_8)
    assertTrue(exportedText.contains("[Startup]"))
    assertFalse(exportedText.contains("super_cookie_val"))

    val shareIntent = AppLogger.createShareLogIntent(context)
    assertNotNull(shareIntent)
    assertEquals("text/plain", shareIntent!!.type)
  }

  @Test
  fun t05_defaultAutoBrowserFlow_strongBodyEndToEnd_respectsExplicitAskMeAndVersion627() {
    // 1. Por defecto con autocaptura activa, el modo de respaldo es AUTO_BROWSER
    val prefs = SharedPrefsImportFallbackModePrefs(context)
    assertTrue(prefs.isAutoCaptureOnDetectEnabled())
    assertEquals(DirectFetchFallbackMode.AUTO_BROWSER, prefs.getFallbackMode())

    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)
    vm.wishlistDelayMsBetweenSameDomainForTests = 0L
    val client403 = OkHttpClient.Builder()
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
    vm.wishlistHtmlFetcherForTests = { url ->
      WishlistLinkImporter.fetchHtmlSafely(
        rawUrl = url,
        client = client403,
        enforcePublicHosts = false,
        maxRetries = 2,
        retryBackoffMs = 0L
      )
    }

    val strongBodyUrl = "https://www.nin-nin-game.com/en/scale-figures/12345-strong-body-1-12.html"
    val strongBodySnap = WebViewExtractedSnapshot(
      url = strongBodyUrl,
      title = "Strong Body 1/12 Action Figure",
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
          onConfirmSaveImportBatch = { vm.confirmSaveWishlistImportBatch() },
          onOpenDraftWebView = { vm.openWishlistDraftWebView(it) },
          onCloseDraftWebView = { vm.closeWishlistDraftWebView() },
          onUseWebViewPageData = { dId, pUrl, h, ch, snap ->
            vm.applyWebViewPageToDraft(dId, pUrl, h, ch, snap)
          },
          webViewTestPageProbeOverride = {
            StoreWebViewPolicy.resolveProbeFromSnapshot(strongBodySnap, isJpyLockedStore = true)
          }
        )
      }
    }

    // Flujo sin toques extra: pegar -> Leer enlaces -> falla 403 -> abre navegador solo -> autocaptura -> Listos: 1 / Guardar 1
    composeRule.onNodeWithTag("open_link_importer_button").performClick()
    composeRule.onNodeWithTag("link_import_urls_input").performTextInput(strongBodyUrl)
    composeRule.onNodeWithTag("start_link_fetch_button").performClick()

    waitComposeCondition { vm.wishlistLinkImportState.value.activeWebViewDraftId != null }
    composeRule.mainClock.advanceTimeBy(3_200L)
    waitComposeCondition { vm.wishlistLinkImportState.value.activeWebViewDraftId == null }

    val draft = vm.wishlistLinkImportState.value.drafts.single()
    assertEquals(ImportDraftStatus.READY, draft.status)
    assertNull(draft.errorMessage)
    assertEquals("7608", draft.priceText)
    assertEquals("JPY", draft.currency)
    assertEquals("2027-06-30", draft.releaseDate)
    composeRule.onNodeWithText("Listos: 1").assertIsDisplayed()
    composeRule.onNodeWithText("Guardar 1").assertIsDisplayed()
    // Jamás auto-guarda en BD
    assertEquals(0, runBlocking { dao.getAllWishlistList().size })

    // 2. Si el usuario elige explícitamente "Preguntarme", se respeta y persiste
    vm.updateWishlistImportFallbackMode(DirectFetchFallbackMode.ASK_ME)
    assertEquals(DirectFetchFallbackMode.ASK_ME, prefs.getFallbackMode())

    // 3. Versión >= 6.2.27 / code >= 37 / BD v11 sin migración
    assertTrue(BuildConfig.VERSION_NAME.startsWith("6.2."))
    assertTrue(BuildConfig.VERSION_CODE >= 37)
    assertEquals(11, FlujoControlDatabase.CURRENT_VERSION)
  }
}
