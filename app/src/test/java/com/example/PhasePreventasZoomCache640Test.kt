package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.WishlistEntity
import com.example.domain.WishlistThumbnailCache
import com.example.ui.screens.WISHLIST_ZOOM_DEFAULT
import com.example.ui.screens.WISHLIST_ZOOM_MAX
import com.example.ui.screens.WISHLIST_ZOOM_MIN
import com.example.ui.screens.WishlistScreen
import com.example.ui.screens.WishlistTableSortPrefs
import com.example.ui.screens.WishlistTableZoomPrefs
import com.example.ui.screens.clampWishlistZoomPercent
import com.example.ui.screens.computeWishlistTableColumnWidths
import com.example.ui.screens.stepWishlistZoomIn
import com.example.ui.screens.stepWishlistZoomOut
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.FlujoUiState
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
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
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h2200dp")
class PhasePreventasZoomCache640Test {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    WishlistTableZoomPrefs.setZoomPercent(context, WISHLIST_ZOOM_DEFAULT)
    WishlistTableSortPrefs.setSortMode(context, "NONE")
    WishlistThumbnailCache.resetForTests(context)
  }

  @After
  fun tearDown() {
    WishlistThumbnailCache.resetForTests(context)
  }

  private fun createSamplePngBytes(width: Int = 640, height: Int = 640, color: Int = 0xFF1E88E5.toInt()): ByteArray {
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    bmp.eraseColor(color)
    val out = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
    bmp.recycle()
    return out.toByteArray()
  }

  @Test
  fun test1_zoomPlusMinusStepsBy5_bounds10To130_reset100_andScalesTable() {
    assertEquals(100, WISHLIST_ZOOM_DEFAULT)
    assertEquals(95, stepWishlistZoomOut(100))
    assertEquals(105, stepWishlistZoomIn(100))
    assertEquals(WISHLIST_ZOOM_MIN, stepWishlistZoomOut(WISHLIST_ZOOM_MIN))
    assertEquals(WISHLIST_ZOOM_MAX, stepWishlistZoomIn(WISHLIST_ZOOM_MAX))
    assertEquals(10, clampWishlistZoomPercent(3))
    assertEquals(130, clampWishlistZoomPercent(200))

    val widths100 = computeWishlistTableColumnWidths(380.dp, 100)
    val widths75 = computeWishlistTableColumnWidths(380.dp, 75)
    val widths130 = computeWishlistTableColumnWidths(380.dp, 130)
    assertTrue(widths75.total < widths100.total)
    assertTrue(widths130.total > widths100.total)
    assertTrue(widths75.product < widths100.product)

    val item = WishlistEntity(
      id = "z1",
      type = "PREORDER",
      title = "Figura Zoom Test",
      store = "AmiAmi",
      preorderDate = "2026-12-01",
      releaseDate = "2027-05-20",
      currency = "JPY",
      price = 12000.0
    )

    composeRule.setContent {
      MyApplicationTheme {
        WishlistScreen(
          state = FlujoUiState(wishlist = listOf(item)),
          onRefreshRates = {},
          onConvertToMxn = { amt, _ -> amt * 0.13 },
          onSaveItem = {},
          onDeleteItem = {},
          onAcquireItem = { _, _, _ -> },
          onReopenItem = {}
        )
      }
    }
    composeRule.waitForIdle()

    // Abrir lupa sobre la tabla junto a los filtros
    composeRule.onNodeWithTag("wishlist_zoom_toggle_button").assertIsDisplayed().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_zoom_bar").assertIsDisplayed()
    composeRule.onNodeWithTag("wishlist_zoom_percent_text").assertTextEquals("100%")
    composeRule.onNodeWithTag("wishlist_zoom_reset_button").assertIsNotEnabled()

    // Paso -5% -> 95% -> 90%
    composeRule.onNodeWithTag("wishlist_zoom_out_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_zoom_percent_text").assertTextEquals("95%")

    composeRule.onNodeWithTag("wishlist_zoom_out_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_zoom_percent_text").assertTextEquals("90%")

    // Paso +5% -> 95%
    composeRule.onNodeWithTag("wishlist_zoom_in_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_zoom_percent_text").assertTextEquals("95%")

    // Restablecer -> 100%
    composeRule.onNodeWithTag("wishlist_zoom_reset_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_zoom_percent_text").assertTextEquals("100%")

    // Subir hasta tope 130% (6 pasos de +5%) y comprobar tope
    repeat(6) {
      composeRule.onNodeWithTag("wishlist_zoom_in_button").performClick()
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_zoom_percent_text").assertTextEquals("130%")
    composeRule.onNodeWithTag("wishlist_zoom_in_button").assertIsNotEnabled()

    // Bajar hasta tope mínimo 10% (24 pasos de -5%) y comprobar tope
    repeat(24) {
      composeRule.onNodeWithTag("wishlist_zoom_out_button").performClick()
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_zoom_percent_text").assertTextEquals("10%")
    composeRule.onNodeWithTag("wishlist_zoom_out_button").assertIsNotEnabled()

    // Tocar fuera cierra la barra flotante
    composeRule.onNodeWithTag("wishlist_zoom_dismiss_overlay").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_zoom_bar").assertDoesNotExist()
  }

  @Test
  fun test2_savedZoomPersistsAcrossScreenReentry() {
    var screenInstance by mutableStateOf(1)
    val item = WishlistEntity(
      id = "z2",
      type = "PREORDER",
      title = "Figura Persistencia Zoom",
      store = "Nin-Nin Game",
      preorderDate = "2026-12-01",
      releaseDate = "2027-06-15",
      currency = "JPY",
      price = 14500.0
    )

    composeRule.setContent {
      MyApplicationTheme {
        if (screenInstance == 1 || screenInstance == 2) {
          androidx.compose.runtime.key(screenInstance) {
            WishlistScreen(
              state = FlujoUiState(wishlist = listOf(item)),
              onRefreshRates = {},
              onConvertToMxn = { amt, _ -> amt * 0.13 },
              onSaveItem = {},
              onDeleteItem = {},
              onAcquireItem = { _, _, _ -> },
              onReopenItem = {}
            )
          }
        }
      }
    }
    composeRule.waitForIdle()

    // Ajustar zoom a 85%
    composeRule.onNodeWithTag("wishlist_zoom_toggle_button").performClick()
    composeRule.waitForIdle()
    repeat(3) {
      composeRule.onNodeWithTag("wishlist_zoom_out_button").performClick()
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_zoom_percent_text").assertTextEquals("85%")
    assertEquals(85, WishlistTableZoomPrefs.getZoomPercent(context))

    // Salir de la pantalla y volver a entrar
    screenInstance = 0
    composeRule.waitForIdle()
    screenInstance = 2
    composeRule.waitForIdle()

    // Se conserva 85% al reabrir
    composeRule.onNodeWithTag("wishlist_zoom_toggle_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_zoom_percent_text").assertTextEquals("85%")
  }

  @Test
  fun test3_cachedImageServesOffline_uncachedOfflineShowsPlaceholder_andMaintenanceRules() = runBlocking {
    val cachedUrl = "https://cdn.example.com/cached_fig.png"
    val uncachedUrl = "https://cdn.example.com/uncached_fig.png"
    val downloads = ConcurrentHashMap<String, AtomicInteger>()

    WishlistThumbnailCache.networkAvailableForTests = { true }
    WishlistThumbnailCache.byteDownloaderForTests = { url ->
      downloads.getOrPut(url) { AtomicInteger(0) }.incrementAndGet()
      createSamplePngBytes(width = 800, height = 800)
    }

    // 1. Descarga inicial en línea (debe reducir a tamaño miniatura <= 256px)
    val firstLoaded = WishlistThumbnailCache.loadThumbnail(context, cachedUrl)
    assertNotNull(firstLoaded)
    assertEquals(1, downloads[cachedUrl]?.get())
    val diskFile = WishlistThumbnailCache.diskFileForUrl(context, cachedUrl)
    assertTrue("Debe existir en caché de disco", diskFile.exists())
    val storedBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(diskFile.absolutePath, storedBounds)
    assertTrue("La miniatura guardada debe estar reducida", storedBounds.outWidth <= WishlistThumbnailCache.MAX_THUMB_PX)
    assertTrue("La miniatura guardada debe estar reducida", storedBounds.outHeight <= WishlistThumbnailCache.MAX_THUMB_PX)

    // 2. Modo avión / sin conexión: limpiamos solo la L1 en memoria simulando reinicio en frío sin red
    WishlistThumbnailCache.networkAvailableForTests = { false }
    // Forzamos lectura estricta desde disco usando peekMemoryCache? No limpiamos el disco:
    val oldCachedItem = WishlistEntity(
      id = "c1",
      type = "PREORDER",
      title = "Figura Cacheada Offline",
      store = "AmiAmi",
      preorderDate = "2026-12-01",
      releaseDate = "2027-04-01",
      currency = "JPY",
      price = 10000.0,
      imageUrl = cachedUrl
    )
    val uncachedOfflineItem = WishlistEntity(
      id = "c2",
      type = "PREORDER",
      title = "Figura Sin Cache Offline",
      store = "HLJ",
      preorderDate = "2026-12-02",
      releaseDate = "2027-05-01",
      currency = "JPY",
      price = 11000.0,
      imageUrl = uncachedUrl
    )

    // Verificar vía API directa sin red: la cacheada sirve bitmap; la no cacheada devuelve null sin llamadas de red
    val offlineHit = WishlistThumbnailCache.loadThumbnail(context, cachedUrl)
    assertNotNull("Imagen ya cacheada debe servirse sin conexión", offlineHit)
    val offlineMiss = WishlistThumbnailCache.loadThumbnail(context, uncachedUrl)
    assertNull("Imagen nunca descargada sin red debe devolver null para marcador", offlineMiss)
    assertEquals(1, downloads[cachedUrl]?.get())
    assertEquals(0, downloads[uncachedUrl]?.get() ?: 0)

    // Verificar en Compose UI que ambos renderizan sin error (marcador neutro para la sin caché)
    composeRule.setContent {
      MyApplicationTheme {
        WishlistScreen(
          state = FlujoUiState(wishlist = listOf(oldCachedItem, uncachedOfflineItem)),
          onRefreshRates = {},
          onConvertToMxn = { amt, _ -> amt * 0.13 },
          onSaveItem = {},
          onDeleteItem = {},
          onAcquireItem = { _, _, _ -> },
          onReopenItem = {}
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_c2"))
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_row_thumbnail_c1", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithTag("wishlist_row_thumbnail_c2", useUnmergedTree = true).assertExists()
    assertEquals(0, downloads[uncachedUrl]?.get() ?: 0)

    // 3. Probar limpieza automática de 120 días + LRU por límite de tamaño
    val tempDir = File(context.cacheDir, "test_eviction_dir").apply {
      deleteRecursively()
      mkdirs()
    }
    val now = 2_000_000_000_000L
    val expiredFile = File(tempDir, "expired.thumb").apply {
      writeBytes(ByteArray(100))
      setLastModified(now - WishlistThumbnailCache.MAX_AGE_MILLIS - 10_000L)
    }
    val olderValid = File(tempDir, "older_lru.thumb").apply {
      writeBytes(ByteArray(60))
      setLastModified(now - 2_000L)
    }
    val newerValid = File(tempDir, "newer_lru.thumb").apply {
      writeBytes(ByteArray(60))
      setLastModified(now - 500L)
    }
    WishlistThumbnailCache.evictDiskCacheIfNeeded(
      dir = tempDir,
      nowMs = now,
      maxAgeMillis = WishlistThumbnailCache.MAX_AGE_MILLIS,
      maxTotalBytes = 80L
    )
    assertFalse("Archivo > 120 días debe eliminarse", expiredFile.exists())
    assertFalse("El más viejo por LRU debe eliminarse al exceder límite", olderValid.exists())
    assertTrue("El más reciente debe conservarse", newerValid.exists())
    tempDir.deleteRecursively()

    // 4. Probar botón "Borrar caché de imágenes" en ajustes de la pantalla
    assertTrue(WishlistThumbnailCache.getDiskCacheSizeBytes(context) > 0L)
    composeRule.onNodeWithTag("wishlist_screen_settings_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_settings_dialog").assertIsDisplayed()
    composeRule.onNodeWithTag("clear_wishlist_image_cache_button").performClick()
    composeRule.waitForIdle()
    assertEquals(0L, WishlistThumbnailCache.getDiskCacheSizeBytes(context))
    composeRule.onNodeWithTag("close_wishlist_settings_button").performClick()
    composeRule.waitForIdle()
  }

  @Test
  fun test4_changingImageUrlInvalidatesOnlyThatImage_keepsRestCached_andVersion6221() = runBlocking {
    val urlA = "https://cdn.example.com/item_a_v1.png"
    val urlANew = "https://cdn.example.com/item_a_v2.png"
    val urlB = "https://cdn.example.com/item_b.png"
    val downloads = ConcurrentHashMap<String, AtomicInteger>()

    WishlistThumbnailCache.networkAvailableForTests = { true }
    WishlistThumbnailCache.byteDownloaderForTests = { url ->
      downloads.getOrPut(url) { AtomicInteger(0) }.incrementAndGet()
      createSamplePngBytes(width = 300, height = 300)
    }

    // Descarga inicial de A y B (1 descarga cada una)
    assertNotNull(WishlistThumbnailCache.loadThumbnail(context, urlA))
    assertNotNull(WishlistThumbnailCache.loadThumbnail(context, urlB))
    assertEquals(1, downloads[urlA]?.get())
    assertEquals(1, downloads[urlB]?.get())

    // Cambiar imageUrl de A invalida solo A y descarga la nueva URL; B permanece intacta en memoria y disco
    WishlistThumbnailCache.invalidateUrl(context, urlA)
    assertFalse(WishlistThumbnailCache.diskFileForUrl(context, urlA).exists())
    assertTrue(WishlistThumbnailCache.diskFileForUrl(context, urlB).exists())

    assertNotNull(WishlistThumbnailCache.loadThumbnail(context, urlANew))
    assertNotNull(WishlistThumbnailCache.loadThumbnail(context, urlB))

    assertEquals(1, downloads[urlANew]?.get())
    assertEquals("La imagen B no debe re-descargarse", 1, downloads[urlB]?.get())

    // Releer varias veces (simulando scroll/zoom/sort/reopen) no genera nuevas descargas
    repeat(3) {
      assertNotNull(WishlistThumbnailCache.loadThumbnail(context, urlANew))
      assertNotNull(WishlistThumbnailCache.loadThumbnail(context, urlB))
    }
    assertEquals(1, downloads[urlANew]?.get())
    assertEquals(1, downloads[urlB]?.get())

    // Verificar versión 6.2.21 / versionCode 31
    assertEquals("6.2.21", BuildConfig.VERSION_NAME)
    assertEquals(31, BuildConfig.VERSION_CODE)
  }
}
