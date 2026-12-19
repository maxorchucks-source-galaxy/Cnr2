package com.example

import android.content.Context
import android.os.Looper
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.FlujoControlDatabase
import com.example.data.security.AppLogger
import com.example.domain.FetchHtmlResult
import com.example.domain.ImportDraftStatus
import com.example.domain.ImportedWishlistDraft
import com.example.domain.StoreWebViewPolicy
import com.example.domain.WebViewExtractedSnapshot
import com.example.domain.WishlistLinkImporter
import com.example.ui.components.MIN_FOOTER_EXTRA_PADDING_DP
import com.example.ui.components.WishlistLinkImportDialog
import com.example.ui.components.readSystemNavigationBarHeightFallbackDp
import com.example.ui.components.resolveImporterSafeInsets
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.WishlistLinkImportUiState
import kotlinx.coroutines.runBlocking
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
 * Ronda 6.2.28 (versionCode 38 / BD v11):
 * - Vía A (overlays dentro de la composición de la Activity, sin ventana Dialog):
 *   pies de Importar (paso A), Revisar (paso B) y Navegador de tienda estrictamente
 *   por encima de inset inferior (48dp + 12dp) y con respaldo navigation_bar_height + 12dp
 *   cuando el teléfono reporta inset = 0dp.
 * - Orden de botón Atrás: cierra WebView primero, luego Importador.
 * - Nin-Nin Game lectura directa: extracción desde visible (#our_price_display con NBSP),
 *   par meta (product:price:amount + currency), nunca mezclar fuentes, fallback non-JPY
 *   y registro privacy-safe de priceSource / missingPriceReason en Logdebug.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseInsetsParser628Test {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context

  @Before
  fun setup() {
    context = ApplicationProvider.getApplicationContext()
    AppLogger.initialize(context)
    AppLogger.clearLogs(context)
    AppLogger.flushForTests()
  }

  private fun sampleDraft(
    url: String = "https://www.nin-nin-game.com/en/scale-figures/12345-chun-li.html"
  ) = ImportedWishlistDraft(
    draftId = "d-chunli-1",
    originalUrl = url,
    finalUrl = url,
    normalizedUrl = url,
    status = ImportDraftStatus.READY,
    title = "Street Fighter Chun-Li 1/7 Figure",
    store = "Nin-Nin Game",
    priceText = "6188",
    currency = "JPY",
    releaseDate = "2027-03-31",
    isJpyLockedStore = true
  )

  private fun sampleSnap(url: String) = WebViewExtractedSnapshot(
    url = url,
    title = "Street Fighter Chun-Li 1/7 Figure",
    priceText = "¥6,188",
    currencyText = "JPY",
    releaseDateText = "PRE-ORDER 2027/03/31",
    hasProductContent = true
  )

  @Test
  fun t01_simulated48dpBottomInset_keepsLeerEnlacesGuardarAndCapturarBoundsStrictlyAboveInset() {
    val navBarBottom = 48.dp
    val statusBarTop = 24.dp
    val expectedFooterPadding = navBarBottom + MIN_FOOTER_EXTRA_PADDING_DP.dp
    val draft = sampleDraft()
    val snap = sampleSnap(draft.originalUrl)
    val stateHolder = mutableStateOf(
      WishlistLinkImportUiState(
        isOpen = true,
        rawUrlsText = draft.originalUrl,
        hasParsedBatch = false
      )
    )

    composeRule.setContent {
      val baseDensity = LocalDensity.current
      CompositionLocalProvider(
        LocalDensity provides Density(baseDensity.density, fontScale = 1.3f)
      ) {
        MyApplicationTheme {
          WishlistLinkImportDialog(
            state = stateHolder.value,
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
            bottomSystemInset = navBarBottom,
            topSystemInset = statusBarTop,
            webViewTestPageProbeOverride = {
              StoreWebViewPolicy.resolveProbeFromSnapshot(snap, isJpyLockedStore = true)
            },
            webViewTestSnapshotProvider = { snap to "<html></html>" }
          )
        }
      }
    }

    fun assertFooterAbove(scaffoldTag: String, buttonTags: List<String>) {
      composeRule.waitForIdle()
      shadowOf(Looper.getMainLooper()).idle()
      val scaffold = composeRule.onNodeWithTag(scaffoldTag).getUnclippedBoundsInRoot()
      val safeLimit = scaffold.bottom - expectedFooterPadding
      buttonTags.forEach { tag ->
        val node = composeRule.onNodeWithTag(tag)
        node.assertIsDisplayed().assertIsEnabled()
        val b = node.getUnclippedBoundsInRoot()
        assertTrue(
          "$tag altura < 52dp (${b.bottom - b.top})",
          (b.bottom - b.top) >= 51.5.dp
        )
        assertTrue(
          "$tag demasiado cerca o debajo de barra de navegación: bottom=${b.bottom} > safeLimit=$safeLimit (scaffoldBottom=${scaffold.bottom}, padding=$expectedFooterPadding)",
          b.bottom <= safeLimit + 1.dp
        )
        assertTrue("$tag desborda derecha: ${b.right} > ${scaffold.right}", b.right <= scaffold.right + 1.dp)
        assertTrue("$tag desborda izquierda: ${b.left} < ${scaffold.left}", b.left >= scaffold.left - 1.dp)
      }
    }

    // Paso A: Leer enlaces / Cancelar
    assertFooterAbove(
      scaffoldTag = "link_import_dialog_scaffold",
      buttonTags = listOf("link_import_footer_close_button", "start_link_fetch_button")
    )

    // Paso B: Cerrar / Guardar 1
    stateHolder.value = WishlistLinkImportUiState(
      isOpen = true,
      rawUrlsText = draft.originalUrl,
      drafts = listOf(draft),
      hasParsedBatch = true
    )
    assertFooterAbove(
      scaffoldTag = "link_import_dialog_scaffold",
      buttonTags = listOf("link_import_footer_close_button", "confirm_save_import_batch_button")
    )

    // Navegador de tienda (overlay anidado zIndex 110f): Cancelar / Capturar datos de esta página
    stateHolder.value = stateHolder.value.copy(activeWebViewDraftId = draft.draftId)
    assertFooterAbove(
      scaffoldTag = "store_webview_scaffold",
      buttonTags = listOf("store_webview_cancel_button", "store_webview_use_page_button")
    )

    AppLogger.flushForTests()
    val logs = AppLogger.readRecentLines(context, limit = 100).joinToString("\n")
    assertTrue("Log debe incluir via=A_ACTIVITY_OVERLAY", logs.contains("via=A_ACTIVITY_OVERLAY"))
    assertTrue("Log debe incluir IMPORT_STEP_A", logs.contains("screen=IMPORT_STEP_A"))
    assertTrue("Log debe incluir IMPORT_STEP_B", logs.contains("screen=IMPORT_STEP_B"))
    assertTrue("Log debe incluir STORE_WEBVIEW", logs.contains("screen=STORE_WEBVIEW"))
    assertTrue("Log debe incluir appliedBottomDp=60", logs.contains("appliedBottomDp=60"))
  }

  @Test
  fun t02_measuredZeroBottomInset_usesSystemNavigationBarHeightFallbackPlus12dp_neverZero() {
    val fallbackDp = readSystemNavigationBarHeightFallbackDp(context)
    assertTrue("Fallback de navigation_bar_height debe ser > 0dp ($fallbackDp)", fallbackDp > 0.dp)

    val resolved = resolveImporterSafeInsets(
      measuredBottomDp = 0.dp,
      fallbackNavBarHeightDp = fallbackDp
    )
    assertTrue(resolved.source.endsWith("_res_fallback"))
    assertEquals(fallbackDp, resolved.effectiveSystemBottom)
    assertEquals(fallbackDp + MIN_FOOTER_EXTRA_PADDING_DP.dp, resolved.footerBottomPadding)

    // Incluso si el recurso llegara en 0dp, el fallback nunca cae a 0dp (usa 48dp + 12dp = 60dp)
    val resolvedZeroRes = resolveImporterSafeInsets(
      measuredBottomDp = 0.dp,
      fallbackNavBarHeightDp = 0.dp
    )
    assertEquals(60.dp, resolvedZeroRes.footerBottomPadding)
    assertTrue(resolvedZeroRes.source.endsWith("_res_fallback"))

    val draft = sampleDraft()
    composeRule.setContent {
      MyApplicationTheme {
        WishlistLinkImportDialog(
          state = WishlistLinkImportUiState(
            isOpen = true,
            rawUrlsText = draft.originalUrl,
            drafts = listOf(draft),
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
          bottomSystemInset = 0.dp,
          topSystemInset = 0.dp
        )
      }
    }

    composeRule.waitForIdle()
    shadowOf(Looper.getMainLooper()).idle()
    val scaffold = composeRule.onNodeWithTag("link_import_dialog_scaffold").getUnclippedBoundsInRoot()
    val expectedPadding = fallbackDp + MIN_FOOTER_EXTRA_PADDING_DP.dp
    val safeLimit = scaffold.bottom - expectedPadding
    val saveBtn = composeRule.onNodeWithTag("confirm_save_import_batch_button")
      .assertIsDisplayed()
      .assertIsEnabled()
      .getUnclippedBoundsInRoot()
    assertTrue(
      "Con inset medido 0dp, Guardar debe respetar fallback ${expectedPadding}: bottom=${saveBtn.bottom} > safeLimit=$safeLimit",
      saveBtn.bottom <= safeLimit + 1.dp
    )

    AppLogger.flushForTests()
    val logs = AppLogger.readRecentLines(context, limit = 50).joinToString("\n")
    assertTrue("Log debe reportar res_fallback", logs.contains("res_fallback"))
    assertTrue("Log debe reportar measuredBottomDp=0", logs.contains("measuredBottomDp=0"))
    assertTrue(
      "Log debe reportar appliedBottomDp=${expectedPadding.value.toInt()}",
      logs.contains("appliedBottomDp=${expectedPadding.value.toInt()}")
    )
  }

  @Test
  fun t03_ninNinDirectChunLiJpy_extracts6188FromVisibleAndMetaPair_withoutBrowser_andLogsSource() = runBlocking {
    val url = "https://www.nin-nin-game.com/en/scale-figures/12345-chun-li.html"

    // (a) Precio visible con espacio irrompible (NBSP): ¥6\u00A0188
    val visibleHtml = """
      <html>
        <head>
          <title>Chun-Li 1/7 Scale Figure</title>
          <meta property="og:image" content="https://www.nin-nin-game.com/img/chun-li.jpg" />
        </head>
        <body>
          <div class="product_layout_top_prices">
            <span id="our_price_display">¥6&#160;188</span>
          </div>
          <h1>Chun-Li 1/7 Scale Figure</h1>
          <div>PRE-ORDER 2027/03/31</div>
        </body>
      </html>
    """.trimIndent()
    val visibleDraft = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf(url),
      defaultType = "PREORDER",
      defaultPreorderDate = "2026-12-17",
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      fetcher = { FetchHtmlResult(finalUrl = url, html = visibleHtml) },
      delayMsBetweenSameDomain = 0L
    ).single()
    assertEquals(ImportDraftStatus.READY, visibleDraft.status)
    assertEquals("6188", visibleDraft.priceText)
    assertEquals("JPY", visibleDraft.currency)
    assertEquals("2027-03-31", visibleDraft.releaseDate)

    // (b) #our_price_display vacío + par meta product:price:amount / product:price:currency
    val metaPairHtml = """
      <html>
        <head>
          <title>Chun-Li 1/7 Scale Figure</title>
          <meta property="product:price:amount" content="6188" />
          <meta property="product:price:currency" content="JPY" />
          <meta property="og:image" content="https://www.nin-nin-game.com/img/chun-li.jpg" />
        </head>
        <body>
          <div class="product_layout_top_prices">
            <span id="our_price_display"></span>
          </div>
          <h1>Chun-Li 1/7 Scale Figure</h1>
          <div>PRE-ORDER 2027/03/31</div>
        </body>
      </html>
    """.trimIndent()
    val metaDraft = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf(url),
      defaultType = "PREORDER",
      defaultPreorderDate = "2026-12-17",
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      fetcher = { FetchHtmlResult(finalUrl = url, html = metaPairHtml) },
      delayMsBetweenSameDomain = 0L
    ).single()
    assertEquals(ImportDraftStatus.READY, metaDraft.status)
    assertEquals("6188", metaDraft.priceText)
    assertEquals("JPY", metaDraft.currency)

    // (c) Nin-Nin respondiendo en USD -> NEEDS_REVIEW, precio vacío, moneda fija JPY y log non_jpy_USD
    val usdHtml = """
      <html>
        <head>
          <title>Chun-Li 1/7 Scale Figure</title>
          <meta property="product:price:amount" content="42.50" />
          <meta property="product:price:currency" content="USD" />
        </head>
        <body>
          <div class="product_layout_top_prices">
            <span id="our_price_display">$42.50</span>
          </div>
          <h1>Chun-Li 1/7 Scale Figure</h1>
          <div>PRE-ORDER 2027/03/31</div>
        </body>
      </html>
    """.trimIndent()
    val usdDraft = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf(url),
      defaultType = "PREORDER",
      defaultPreorderDate = "2026-12-17",
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      fetcher = { FetchHtmlResult(finalUrl = url, html = usdHtml) },
      delayMsBetweenSameDomain = 0L
    ).single()
    assertEquals(ImportDraftStatus.NEEDS_REVIEW, usdDraft.status)
    assertEquals("", usdDraft.priceText)
    assertEquals("JPY", usdDraft.currency)
    assertTrue(usdDraft.reviewPrice)

    // (d) No mezclar fuentes: #our_price_display con número pelado "6,188" + meta SOLO con currency="JPY" (sin amount)
    val mixedSourcesHtml = """
      <html>
        <head>
          <title>Chun-Li 1/7 Scale Figure</title>
          <meta property="product:price:currency" content="JPY" />
        </head>
        <body>
          <div class="product_layout_top_prices">
            <span id="our_price_display">6,188</span>
          </div>
          <h1>Chun-Li 1/7 Scale Figure</h1>
          <div>PRE-ORDER 2027/03/31</div>
        </body>
      </html>
    """.trimIndent()
    val mixedDraft = WishlistLinkImporter.fetchAndParseBatch(
      urls = listOf(url),
      defaultType = "PREORDER",
      defaultPreorderDate = "2026-12-17",
      existingWishlist = emptyList(),
      existingStores = emptyList(),
      fetcher = { FetchHtmlResult(finalUrl = url, html = mixedSourcesHtml) },
      delayMsBetweenSameDomain = 0L
    ).single()
    assertEquals(ImportDraftStatus.NEEDS_REVIEW, mixedDraft.status)
    assertEquals("", mixedDraft.priceText)
    assertTrue(mixedDraft.reviewPrice)

    AppLogger.flushForTests()
    val logs = AppLogger.readRecentLines(context, limit = 150).joinToString("\n")
    assertTrue("Log debe registrar priceSource=visible", logs.contains("priceSource=visible"))
    assertTrue("Log debe registrar priceSource=meta", logs.contains("priceSource=meta"))
    assertTrue("Log debe registrar reason=non_jpy_USD", logs.contains("non_jpy_USD"))
    assertTrue("Log debe registrar missingPriceReason en mezcla", logs.contains("reason="))
    assertFalse("Nunca debe registrar montos financieros (6188)", logs.contains("6188"))
    assertFalse("Nunca debe registrar montos financieros (42.50)", logs.contains("42.50"))
  }

  @Test
  fun t04_activityOverlayBackOrder_closesWebViewFirstThenImporter_andVersion628() {
    val draft = sampleDraft()
    val snap = sampleSnap(draft.originalUrl)
    val isImporterOpen = mutableStateOf(true)
    val activeWebViewId = mutableStateOf<String?>(draft.draftId)
    var backDispatcher: androidx.activity.OnBackPressedDispatcher? = null

    composeRule.setContent {
      backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
      MyApplicationTheme {
        if (isImporterOpen.value) {
          WishlistLinkImportDialog(
            state = WishlistLinkImportUiState(
              isOpen = true,
              rawUrlsText = draft.originalUrl,
              drafts = listOf(draft),
              hasParsedBatch = true,
              activeWebViewDraftId = activeWebViewId.value
            ),
            existingStores = emptyList(),
            onConvertToMxn = { amt, _ -> amt },
            onDismiss = { isImporterOpen.value = false },
            onInputChanged = {},
            onTypeChanged = {},
            onPreorderDateChanged = {},
            onStartFetch = {},
            onCancelFetch = {},
            onUpdateDraft = { _, _ -> },
            onRemoveDraft = {},
            onConfirmSave = {},
            onCloseDraftWebView = { activeWebViewId.value = null },
            bottomSystemInset = 48.dp,
            topSystemInset = 24.dp,
            webViewTestPageProbeOverride = {
              StoreWebViewPolicy.resolveProbeFromSnapshot(snap, isJpyLockedStore = true)
            },
            webViewTestSnapshotProvider = { snap to "<html></html>" }
          )
        }
      }
    }

    composeRule.waitForIdle()
    assertTrue(isImporterOpen.value)
    assertEquals(draft.draftId, activeWebViewId.value)

    // Primer Atrás: cierra WebView, deja el importador abierto
    composeRule.runOnUiThread { backDispatcher?.onBackPressed() }
    composeRule.waitForIdle()
    assertEquals(null, activeWebViewId.value)
    assertTrue("El importador debe seguir abierto tras cerrar el WebView", isImporterOpen.value)

    // Segundo Atrás: cierra el importador
    composeRule.runOnUiThread { backDispatcher?.onBackPressed() }
    composeRule.waitForIdle()
    assertFalse("El importador debe cerrarse en el segundo Atrás", isImporterOpen.value)

    // Versión exacta 6.2.28 / code 38 / BD v11 sin migración
    assertEquals("6.2.28", BuildConfig.VERSION_NAME)
    assertEquals(38, BuildConfig.VERSION_CODE)
    assertEquals(11, FlujoControlDatabase.CURRENT_VERSION)
  }
}
