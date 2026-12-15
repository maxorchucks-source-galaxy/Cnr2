package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.WishlistEntity
import com.example.ui.screens.WishlistScreen
import com.example.ui.screens.WishlistTableSortPrefs
import com.example.ui.screens.computePaymentDeadlineDisplay
import com.example.ui.screens.formatWishlistOriginalPrice
import com.example.ui.screens.sortWishlistItems
import com.example.ui.screens.toggleWishlistDateSort
import com.example.ui.screens.toggleWishlistStoreSort
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.ExchangeRatesState
import com.example.viewmodel.FlujoUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h2400dp")
class PhasePreventasTabla639Test {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context

  @Before
  fun resetSortPrefs() {
    context = ApplicationProvider.getApplicationContext()
    WishlistTableSortPrefs.setSortMode(context, "NONE")
  }

  @Test
  fun test1_paymentDeadline_isFifteenDaysBeforeRelease_andPorConfirmarWhenEmptyOrEstimated() {
    // 2027-04-30 -> 2027-04-15
    assertEquals("2027-04-15", computePaymentDeadlineDisplay("2027-04-30", releaseDateEstimated = false))
    // Sin fecha -> por confirmar
    assertEquals("por confirmar", computePaymentDeadlineDisplay("", releaseDateEstimated = false))
    // Estimada -> por confirmar (no inventar fecha límite)
    assertEquals("por confirmar", computePaymentDeadlineDisplay("2027-04-30", releaseDateEstimated = true))

    val items = listOf(
      WishlistEntity(
        id = "p_exact",
        type = "PREORDER",
        title = "Figura Fecha Exacta",
        store = "Nin-Nin Game",
        preorderDate = "2026-12-01",
        releaseDate = "2027-04-30",
        currency = "JPY",
        price = 13013.0,
        releaseDateEstimated = false
      ),
      WishlistEntity(
        id = "p_est",
        type = "PREORDER",
        title = "Figura Fecha Estimada",
        store = "AmiAmi",
        preorderDate = "2026-12-02",
        releaseDate = "2027-05-01",
        currency = "JPY",
        price = 10000.0,
        releaseDateEstimated = true
      ),
      WishlistEntity(
        id = "p_blank",
        type = "PREORDER",
        title = "Figura Sin Fecha",
        store = "HLJ",
        preorderDate = "2026-12-03",
        releaseDate = "",
        currency = "JPY",
        price = 8000.0,
        releaseDateEstimated = false
      )
    )

    composeRule.setContent {
      MyApplicationTheme {
        WishlistScreen(
          state = FlujoUiState(wishlist = items),
          onRefreshRates = {},
          onConvertToMxn = { amt, curr -> if (curr == "JPY") amt * 0.12275 else amt },
          onSaveItem = {},
          onDeleteItem = {},
          onAcquireItem = { _, _, _ -> },
          onReopenItem = {}
        )
      }
    }
    composeRule.waitForIdle()

    // Desplazar hasta la tabla para verificar el stickyHeader y sus 6 columnas en orden
    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_p_exact"))
    composeRule.onNodeWithTag("wishlist_table_header").assertIsDisplayed()
    composeRule.onNodeWithText("Detalle de la orden").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Producto").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Precio original").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Precio actual (MXN)").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Fecha de pre-orden").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithText("Tienda").performScrollTo().assertIsDisplayed()

    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_p_exact"))
    composeRule.onNodeWithTag("wishlist_payment_deadline_p_exact", useUnmergedTree = true)
      .assertTextContains("Fecha límite de pago: 2027-04-15")

    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_p_est"))
    composeRule.onNodeWithTag("wishlist_payment_deadline_p_est", useUnmergedTree = true)
      .assertTextContains("Fecha límite de pago: por confirmar")

    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_p_blank"))
    composeRule.onNodeWithTag("wishlist_payment_deadline_p_blank", useUnmergedTree = true)
      .assertTextContains("Fecha límite de pago: por confirmar")
  }

  @Test
  fun test2_sortByReleaseDate_ascAndDesc_keepsBlankDatesLast_andPersistsAcrossScreenReentry() {
    val items = listOf(
      WishlistEntity(
        id = "d_blank",
        type = "PREORDER",
        title = "Sin Fecha",
        store = "HLJ",
        preorderDate = "2026-11-01",
        releaseDate = "",
        currency = "JPY",
        price = 5000.0
      ),
      WishlistEntity(
        id = "d_late",
        type = "PREORDER",
        title = "Salida Tardía",
        store = "AmiAmi",
        preorderDate = "2026-11-02",
        releaseDate = "2027-11-20",
        currency = "JPY",
        price = 12000.0
      ),
      WishlistEntity(
        id = "d_early",
        type = "PREORDER",
        title = "Salida Temprana",
        store = "Nin-Nin Game",
        preorderDate = "2026-11-03",
        releaseDate = "2027-02-10",
        currency = "JPY",
        price = 14000.0
      )
    )

    assertEquals(listOf("d_early", "d_late", "d_blank"), sortWishlistItems(items, "RELEASE_ASC").map { it.id })
    assertEquals(listOf("d_late", "d_early", "d_blank"), sortWishlistItems(items, "RELEASE_DESC").map { it.id })
    assertEquals("RELEASE_ASC", toggleWishlistDateSort("NONE"))
    assertEquals("RELEASE_DESC", toggleWishlistDateSort("RELEASE_ASC"))
    assertEquals("RELEASE_ASC", toggleWishlistDateSort("RELEASE_DESC"))

    var showWishlist by mutableStateOf(true)
    composeRule.setContent {
      MyApplicationTheme {
        if (showWishlist) {
          WishlistScreen(
            state = FlujoUiState(wishlist = items),
            onRefreshRates = {},
            onConvertToMxn = { amt, _ -> amt * 0.13 },
            onSaveItem = {},
            onDeleteItem = {},
            onAcquireItem = { _, _, _ -> },
            onReopenItem = {}
          )
        } else {
          androidx.compose.material3.Text("Otra pantalla")
        }
      }
    }
    composeRule.waitForIdle()

    // Scroll para hacer visible el stickyHeader de la tabla, primer toque -> RELEASE_ASC
    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_d_blank"))
    composeRule.onNodeWithTag("wishlist_header_sort_release").performScrollTo().performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("wishlist_sort_release_asc_active", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithTag("wishlist_sort_store_asc_idle", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithTag("wishlist_sort_store_desc_idle", useUnmergedTree = true).assertExists()

    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_d_early"))
    val yEarlyAsc = composeRule.onNodeWithTag("wishlist_table_row_d_early").fetchSemanticsNode().positionInRoot.y
    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_d_late"))
    val yLateAsc = composeRule.onNodeWithTag("wishlist_table_row_d_late").fetchSemanticsNode().positionInRoot.y
    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_d_blank"))
    val yBlankAsc = composeRule.onNodeWithTag("wishlist_table_row_d_blank").fetchSemanticsNode().positionInRoot.y
    assertTrue("Asc: temprana antes que tardía", yEarlyAsc < yLateAsc)
    assertTrue("Asc: sin fecha al final", yLateAsc < yBlankAsc)

    // Segundo toque -> RELEASE_DESC, sin fecha sigue al final
    composeRule.onNodeWithTag("wishlist_header_sort_release").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_sort_release_desc_active", useUnmergedTree = true).assertExists()

    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_d_late"))
    val yLateDesc = composeRule.onNodeWithTag("wishlist_table_row_d_late").fetchSemanticsNode().positionInRoot.y
    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_d_early"))
    val yEarlyDesc = composeRule.onNodeWithTag("wishlist_table_row_d_early").fetchSemanticsNode().positionInRoot.y
    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_d_blank"))
    val yBlankDesc = composeRule.onNodeWithTag("wishlist_table_row_d_blank").fetchSemanticsNode().positionInRoot.y
    assertTrue("Desc: tardía antes que temprana", yLateDesc < yEarlyDesc)
    assertTrue("Desc: sin fecha al final", yEarlyDesc < yBlankDesc)

    // Salir de WishlistScreen y volver -> orden elegido (RELEASE_DESC) se conserva
    assertEquals("RELEASE_DESC", WishlistTableSortPrefs.getSortMode(context))
    showWishlist = false
    composeRule.waitForIdle()
    showWishlist = true
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_d_late"))
    composeRule.onNodeWithTag("wishlist_sort_release_desc_active", useUnmergedTree = true).assertExists()
  }

  @Test
  fun test3_sortByStore_caseAndAccentInsensitive_tieBreaksByReleaseDate() {
    val items = listOf(
      WishlistEntity(
        id = "st_ami_late",
        type = "PREORDER",
        title = "AmiAmi Late",
        store = "ÁmiAmi",
        preorderDate = "2026-10-01",
        releaseDate = "2027-08-01",
        currency = "JPY",
        price = 10000.0
      ),
      WishlistEntity(
        id = "st_nin",
        type = "PREORDER",
        title = "Nin-Nin",
        store = "Nin-Nin Game",
        preorderDate = "2026-10-02",
        releaseDate = "2027-04-30",
        currency = "JPY",
        price = 13013.0
      ),
      WishlistEntity(
        id = "st_ami_blank",
        type = "PREORDER",
        title = "AmiAmi Blank",
        store = "AmiAmi",
        preorderDate = "2026-10-03",
        releaseDate = "",
        currency = "JPY",
        price = 9000.0
      ),
      WishlistEntity(
        id = "st_ami_soon",
        type = "PREORDER",
        title = "AmiAmi Soon",
        store = "amiami",
        preorderDate = "2026-10-04",
        releaseDate = "2027-03-15",
        currency = "JPY",
        price = 11000.0
      ),
      WishlistEntity(
        id = "st_genki",
        type = "PREORDER",
        title = "Hobby Genki",
        store = "Hobby Genki",
        preorderDate = "2026-10-05",
        releaseDate = "2027-05-01",
        currency = "JPY",
        price = 15000.0
      )
    )

    assertEquals(
      listOf("st_ami_soon", "st_ami_late", "st_ami_blank", "st_genki", "st_nin"),
      sortWishlistItems(items, "STORE_ASC").map { it.id }
    )
    assertEquals(
      listOf("st_nin", "st_genki", "st_ami_soon", "st_ami_late", "st_ami_blank"),
      sortWishlistItems(items, "STORE_DESC").map { it.id }
    )
    assertEquals("STORE_ASC", toggleWishlistStoreSort("RELEASE_ASC"))
    assertEquals("STORE_DESC", toggleWishlistStoreSort("STORE_ASC"))

    composeRule.setContent {
      MyApplicationTheme {
        WishlistScreen(
          state = FlujoUiState(wishlist = items),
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

    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_st_nin"))
    composeRule.onNodeWithTag("wishlist_header_sort_store").performScrollTo().performClick()
    composeRule.waitForIdle()

    composeRule.onNodeWithTag("wishlist_sort_store_asc_active", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithTag("wishlist_sort_release_asc_idle", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithTag("wishlist_sort_release_desc_idle", useUnmergedTree = true).assertExists()

    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_st_nin"))
    composeRule.waitForIdle()
    val yAmiSoon = composeRule.onNodeWithTag("wishlist_table_row_st_ami_soon").fetchSemanticsNode().positionInRoot.y
    val yAmiLate = composeRule.onNodeWithTag("wishlist_table_row_st_ami_late").fetchSemanticsNode().positionInRoot.y
    val yAmiBlank = composeRule.onNodeWithTag("wishlist_table_row_st_ami_blank").fetchSemanticsNode().positionInRoot.y
    val yGenki = composeRule.onNodeWithTag("wishlist_table_row_st_genki").fetchSemanticsNode().positionInRoot.y
    val yNin = composeRule.onNodeWithTag("wishlist_table_row_st_nin").fetchSemanticsNode().positionInRoot.y
    assertTrue("Dentro de AmiAmi debe desempatar por fecha", yAmiSoon < yAmiLate)
    assertTrue("AmiAmi con fecha antes que AmiAmi sin fecha", yAmiLate < yAmiBlank)
    assertTrue("AmiAmi antes que Hobby Genki", yAmiBlank < yGenki)
    assertTrue("Hobby Genki antes que Nin-Nin en orden ascendente", yGenki < yNin)
  }

  @Test
  fun test4_originalPricePreserved_mxnIsVisualOnly_actionsFiltersAndVersion6220() {
    assertEquals("¥13,013", formatWishlistOriginalPrice(13013.0, "JPY"))
    assertEquals("$49.99 USD", formatWishlistOriginalPrice(49.99, "USD"))
    assertEquals("$1,597.40 MXN", formatWishlistOriginalPrice(1597.40, "MXN"))

    val jpyEntity = WishlistEntity(
      id = "jpy_item",
      type = "PREORDER",
      title = "Metal Build Freedom",
      store = "Nin-Nin Game",
      preorderDate = "2026-12-01",
      releaseDate = "2027-04-30",
      currency = "JPY",
      price = 13013.0,
      url = "https://www.nin-nin-game.com/en/item/1",
      status = "PENDING"
    )
    val mxnEntity = WishlistEntity(
      id = "mxn_item",
      type = "PREORDER",
      title = "Figura Nacional",
      store = "Amazon MX",
      preorderDate = "2026-11-10",
      releaseDate = "2027-01-20",
      currency = "MXN",
      price = 1597.40,
      status = "ACQUIRED"
    )

    var deletedId: String? = null
    val state = FlujoUiState(
      wishlist = listOf(jpyEntity, mxnEntity),
      exchangeRates = ExchangeRatesState(usdToMxn = 20.0, jpyToMxn = 0.1227548221)
    )

    composeRule.setContent {
      MyApplicationTheme {
        WishlistScreen(
          state = state,
          onRefreshRates = {},
          onConvertToMxn = { amt, curr ->
            when (curr) {
              "JPY" -> amt * 0.1227548221
              "USD" -> amt * 20.0
              else -> amt
            }
          },
          onSaveItem = {},
          onDeleteItem = { deletedId = it },
          onAcquireItem = { _, _, _ -> },
          onReopenItem = {}
        )
      }
    }
    composeRule.waitForIdle()

    // Verificar precio original guardado vs conversión visual MXN y miniatura neutra cuando imageUrl == null
    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_jpy_item"))
    composeRule.onNodeWithTag("wishlist_row_thumbnail_jpy_item", useUnmergedTree = true).assertExists()
    composeRule.onNodeWithTag("wishlist_original_price_jpy_item", useUnmergedTree = true).assertTextContains("¥13,013")
    composeRule.onNodeWithTag("wishlist_mxn_price_jpy_item", useUnmergedTree = true).assertTextContains("$1,597.41 MXN")

    // El modelo guardado NO fue mutado ni convertido a MXN
    assertEquals("JPY", jpyEntity.currency)
    assertEquals(13013.0, jpyEntity.price, 0.0001)

    // Para moneda MXN, mismo monto
    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_mxn_item"))
    composeRule.onNodeWithTag("wishlist_original_price_mxn_item", useUnmergedTree = true).assertTextContains("$1,597.40 MXN")
    composeRule.onNodeWithTag("wishlist_mxn_price_mxn_item", useUnmergedTree = true).assertTextContains("$1,597.40 MXN")

    // Filtros Todos / Pendientes / Comprados conservados
    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_filter_chip_ACQUIRED"))
    composeRule.onNodeWithTag("wishlist_filter_chip_ACQUIRED").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_table_row_mxn_item").assertExists()
    composeRule.onNodeWithTag("wishlist_table_row_jpy_item").assertDoesNotExist()

    composeRule.onNodeWithTag("wishlist_filter_chip_PENDING").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_table_row_jpy_item").assertExists()
    composeRule.onNodeWithTag("wishlist_table_row_mxn_item").assertDoesNotExist()

    // Acción eliminar funciona desde la fila
    composeRule.onNodeWithTag("wishlist_lazy_list").performScrollToNode(hasTestTag("wishlist_table_row_jpy_item"))
    composeRule.onNodeWithTag("wishlist_action_delete_jpy_item", useUnmergedTree = true).performScrollTo().performClick()
    composeRule.waitForIdle()
    assertEquals("jpy_item", deletedId)

    // Versión 6.2.20 / code 30
    assertEquals("6.2.20", BuildConfig.VERSION_NAME)
    assertEquals(30, BuildConfig.VERSION_CODE)
  }
}
