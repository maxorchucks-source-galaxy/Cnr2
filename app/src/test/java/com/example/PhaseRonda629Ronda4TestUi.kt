package com.example

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.ui.screens.WishlistScreen
import com.example.viewmodel.FlujoUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Ronda 4 (v6.2.8 / code 18 / BD v8):
 * Prueba UI Compose (Robolectric) para el botón claro de añadir y el botón Exportar a Excel.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhaseRonda629Ronda4TestUi {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun r4_03_wishlistScreen_displaysClearAddButtonPerTabAndTriggersExcelExport() {
    var exportTriggered = false
    val uiState = FlujoUiState(
      isDbLoading = false,
      wishlist = emptyList()
    )

    composeRule.setContent {
      MaterialTheme {
        WishlistScreen(
          state = uiState,
          onRefreshRates = {},
          onConvertToMxn = { amt, _ -> amt },
          onSaveItem = {},
          onDeleteItem = {},
          onAcquireItem = { _, _, _ -> },
          onReopenItem = {},
          onExportExcel = { exportTriggered = true }
        )
      }
    }
    composeRule.waitForIdle()

    // Pestaña Preórdenes -> FAB dice "Añadir preventa"
    composeRule.onNodeWithTag("new_wishlist_item_button")
      .assertIsDisplayed()
      .assertTextContains("Añadir preventa")

    // Botón Exportar a Excel visible y funcional
    composeRule.onNodeWithTag("export_wishlist_excel_button")
      .assertIsDisplayed()
      .assertTextContains("Exportar a Excel")
      .performClick()
    composeRule.waitForIdle()
    assertTrue("Debe invocar onExportExcel al tocar Exportar a Excel", exportTriggered)

    // Cambiar a Lista de Deseos -> FAB actualiza texto a "Añadir deseo"
    composeRule.onNodeWithText("Lista de Deseos", substring = true).performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("new_wishlist_item_button")
      .assertIsDisplayed()
      .assertTextContains("Añadir deseo")

    // Al tocar el FAB abre el formulario de nueva preorden o deseo
    composeRule.onNodeWithTag("new_wishlist_item_button").performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("wishlist_title_input").assertIsDisplayed()
  }
}
