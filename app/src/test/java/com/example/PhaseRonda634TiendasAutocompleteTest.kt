package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import com.example.domain.WishlistExcelExporter
import com.example.domain.WishlistStoreAutocomplete
import com.example.ui.screens.WishlistScreen
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.MainViewModel
import java.io.ByteArrayInputStream
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Ronda 7 (v6.2.14 / versionCode 24, BD v8):
 * Verifica autocompletado de tiendas en Preventas y Deseos:
 * 1. Consulta DAO DISTINCT sin vacías y ordenada alfabéticamente.
 * 2. Autocompletado case-insensitive (prefijo o subcadena, máx 8, orden alfabético).
 * 3. Normalización al guardar (crear y editar) conservando ortografía existente y recortando nuevas.
 * 4. Exportación a Excel consistente con la tienda exacta sin haber modificado WishlistExcelExporter.
 * 5. Flujo Compose UI completo y metadatos v6.2.14 / BD v8 sin migración ni tabla extra.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xhdpi")
class PhaseRonda634TiendasAutocompleteTest {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var db: FlujoControlDatabase

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    AppLogger.initialize(context)
    db = Room.inMemoryDatabaseBuilder(context, FlujoControlDatabase::class.java)
      .allowMainThreadQueries()
      .build()
  }

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun r7_01_daoDistinctWishlistStores_returnsUniqueNonEmptySortedStores() = runBlocking {
    val dao = db.dao()
    dao.upsertWishlistItems(
      listOf(
        WishlistEntity(id = "w1", type = "PREORDER", title = "Figura A", store = "Mandarake", price = 1500.0),
        WishlistEntity(id = "w2", type = "PREORDER", title = "Figura B", store = "Amiami", price = 2100.0),
        WishlistEntity(id = "w3", type = "WISHLIST", title = "Figura C", store = "Amiami", price = 950.0),
        WishlistEntity(id = "w4", type = "WISHLIST", title = "Figura D", store = "", price = 500.0),
        WishlistEntity(id = "w5", type = "PREORDER", title = "Figura E", store = "   ", price = 800.0),
        WishlistEntity(id = "w6", type = "PREORDER", title = "Figura F", store = "Amazon", price = 1200.0)
      )
    )

    val list = dao.getDistinctWishlistStoresList()
    val flowList = dao.getDistinctWishlistStoresFlow().first()

    assertEquals(listOf("Amazon", "Amiami", "Mandarake"), list)
    assertEquals(list, flowList)
  }

  @Test
  fun r7_02_autocompleteFiltering_caseInsensitivePrefixAndSubstringMax8Sorted() {
    val stores = listOf(
      "Amazon",
      "Amiami",
      "Mandarake",
      "Mercado Libre",
      "HobbyLink Japan",
      "Solaris Japan",
      "PlayAsia",
      "Tokyo Otaku Mode",
      "Good Smile Shop",
      "CDJapan",
      "BigBadToyStore",
      "Entertainment Earth"
    )

    // "amia" -> solo "Amiami", NO "Amazon"
    val amiaMatches = WishlistStoreAutocomplete.filterSuggestions("amia", stores)
    assertEquals(listOf("Amiami"), amiaMatches)
    assertFalse(amiaMatches.contains("Amazon"))

    // "am" -> ambas ("Amazon", "Amiami") ordenadas
    val amMatches = WishlistStoreAutocomplete.filterSuggestions("am", stores)
    assertEquals(listOf("Amazon", "Amiami"), amMatches)

    // Coincidencia dentro del nombre sin importar mayúsculas ("libre" -> "Mercado Libre")
    assertEquals(listOf("Mercado Libre"), WishlistStoreAutocomplete.filterSuggestions("libre", stores))

    // Límite máximo 8 ordenadas alfabéticamente cuando coinciden > 8 ("a" aparece en 10 tiendas)
    val manyStores = listOf(
      "Tienda Z a", "Tienda B a", "Tienda J a", "Tienda A a", "Tienda E a",
      "Tienda H a", "Tienda D a", "Tienda G a", "Tienda C a", "Tienda F a"
    )
    val capped = WishlistStoreAutocomplete.filterSuggestions("a", manyStores)
    assertEquals(8, capped.size)
    assertEquals(
      listOf("Tienda A a", "Tienda B a", "Tienda C a", "Tienda D a", "Tienda E a", "Tienda F a", "Tienda G a", "Tienda H a"),
      capped
    )
    assertTrue(WishlistStoreAutocomplete.filterSuggestions("   ", stores).isEmpty())
  }

  @Test
  fun r7_03_normalizationOnSaveCreateAndEdit_preservesExistingCasingAndTrimsNew() = runBlocking {
    val existing = listOf("Amiami", "Amazon")
    assertEquals("Amiami", WishlistStoreAutocomplete.normalizeStoreName("amiami", existing))
    assertEquals("Amiami", WishlistStoreAutocomplete.normalizeStoreName("  AMIAMI  ", existing))
    assertEquals("Mandarake", WishlistStoreAutocomplete.normalizeStoreName("  Mandarake  ", existing))
    assertEquals("Solaris Japan", WishlistStoreAutocomplete.normalizeStoreName("Solaris Japan", existing))

    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)

    // 1) Crear primera preventa en "Amiami"
    vm.saveWishlistItem(
      WishlistEntity(id = "vm1", type = "PREORDER", title = "Nendoroid 1", store = "Amiami", price = 1100.0)
    )
    waitMainLoopUntil { dao.getAllWishlistList().any { it.id == "vm1" } }

    // 2) Crear segunda preventa escribiendo "  amiami " -> debe quedar "Amiami"
    vm.saveWishlistItem(
      WishlistEntity(id = "vm2", type = "PREORDER", title = "Scale Figure", store = "  amiami ", price = 3500.0)
    )
    waitMainLoopUntil { dao.getAllWishlistList().any { it.id == "vm2" } }

    // 3) Crear tienda nueva con espacios -> queda recortada tal cual se escribió
    vm.saveWishlistItem(
      WishlistEntity(id = "vm3", type = "WISHLIST", title = "Artbook", store = "  Mandarake  ", price = 900.0)
    )
    waitMainLoopUntil { dao.getAllWishlistList().any { it.id == "vm3" } }

    // 4) Editar item 3 escribiendo "MANDARAKE" -> normaliza a la existente "Mandarake"
    val item3 = dao.getAllWishlistList().first { it.id == "vm3" }
    vm.saveWishlistItem(item3.copy(store = "MANDARAKE"))
    waitMainLoopUntil {
      dao.getAllWishlistList().firstOrNull { it.id == "vm3" }?.title == "Artbook" &&
        dao.getAllWishlistList().firstOrNull { it.id == "vm3" }?.store == "Mandarake"
    }

    val allItems = dao.getAllWishlistList().associateBy { it.id }
    assertEquals("Amiami", allItems.getValue("vm1").store)
    assertEquals("Amiami", allItems.getValue("vm2").store)
    assertEquals("Mandarake", allItems.getValue("vm3").store)
    assertEquals(listOf("Amiami", "Mandarake"), dao.getDistinctWishlistStoresList())
  }

  @Test
  fun r7_04_excelExport_outputsExactConsistentStoreNameWithoutTouchingExporter() = runBlocking {
    val dao = db.dao()
    val vm = MainViewModel(dao, context.applicationContext as Application)

    vm.saveWishlistItem(
      WishlistEntity(id = "ex1", type = "PREORDER", title = "Figma Link", store = "Amiami", price = 1800.0)
    )
    waitMainLoopUntil { dao.getAllWishlistList().any { it.id == "ex1" } }

    vm.saveWishlistItem(
      WishlistEntity(id = "ex2", type = "PREORDER", title = "Figma Zelda", store = "amiami", price = 1950.0)
    )
    waitMainLoopUntil { dao.getAllWishlistList().any { it.id == "ex2" } }

    val bytes = WishlistExcelExporter.exportToBytes(
      items = dao.getAllWishlistList(),
      exportDateIso = "2026-12-12",
      convertToMxn = { amt, _ -> amt }
    )
    XSSFWorkbook(ByteArrayInputStream(bytes)).use { wb ->
      val sheet = wb.getSheet(WishlistExcelExporter.SHEET_PREORDERS)
      val storeRow1 = sheet.getRow(2).getCell(1).stringCellValue
      val storeRow2 = sheet.getRow(3).getCell(1).stringCellValue
      assertEquals("Amiami", storeRow1)
      assertEquals("Amiami", storeRow2)
    }
  }

  @Test
  fun r7_05_uiAutocompleteDropdownSelectsExactStore_savesNormalized_andVersion24Db8() {
    var savedItem: WishlistEntity? = null
    val state = FlujoUiState(
      wishlist = listOf(
        WishlistEntity(id = "seed1", type = "PREORDER", title = "Previo", store = "Amiami", price = 1000.0),
        WishlistEntity(id = "seed2", type = "PREORDER", title = "Previo 2", store = "Amazon", price = 800.0)
      ),
      wishlistStores = listOf("Amazon", "Amiami")
    )

    composeRule.setContent {
      MaterialTheme {
        WishlistScreen(
          state = state,
          onRefreshRates = {},
          onConvertToMxn = { amt, _ -> amt },
          onSaveItem = { savedItem = it },
          onDeleteItem = {},
          onAcquireItem = { _, _, _ -> },
          onReopenItem = {}
        )
      }
    }
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("new_wishlist_item_button").performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("wishlist_title_input").performScrollTo().performTextInput("Figura Prueba")
    composeRule.onNodeWithTag("wishlist_store_input").performScrollTo().performTextInput("amia")
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("wishlist_store_suggestions_dropdown").assertIsDisplayed()
    composeRule.onNodeWithTag("wishlist_store_suggestion_0")
      .assertIsDisplayed()
      .assertTextEquals("Amiami")
    assertTrue(
      "No debe sugerir Amazon cuando se escribe 'amia'",
      composeRule.onAllNodesWithText("Amazon").fetchSemanticsNodes().none {
        it.config.toString().contains("wishlist_store_suggestion")
      }
    )

    composeRule.onNodeWithTag("wishlist_store_suggestion_0").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_store_input").assertTextContains("Amiami")

    composeRule.onNodeWithTag("wishlist_price_input").performScrollTo().performTextInput("2200")
    composeRule.onNodeWithTag("save_wishlist_button").performClick()
    composeRule.waitForIdle()

    assertEquals("Amiami", savedItem?.store)
    assertTrue(BuildConfig.VERSION_CODE >= 29)
    assertEquals("6.2.19", BuildConfig.VERSION_NAME)
    assertEquals(11, FlujoControlDatabase.CURRENT_VERSION)
  }

  private suspend fun waitMainLoopUntil(condition: suspend () -> Boolean) {
    repeat(40) {
      Shadows.shadowOf(Looper.getMainLooper()).idle()
      if (condition()) return
      delay(40)
    }
    Shadows.shadowOf(Looper.getMainLooper()).idle()
  }
}
