package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.AccountEntity
import com.example.data.local.WishlistEntity
import com.example.data.security.SafeUrlOpener
import com.example.domain.FinancialEngine
import com.example.domain.ImportedWishlistDraft
import com.example.domain.JpySwitchActionResult
import com.example.domain.Money
import com.example.domain.StoreWebViewMode
import com.example.domain.StoreWebViewPolicy
import com.example.domain.WebViewExtractedSnapshot
import com.example.domain.WebViewPageProbeResult
import com.example.domain.WishlistStoreAutocomplete
import com.example.domain.WishlistThumbnailCache
import com.example.ui.components.FlujoAccountDropdownSelector
import com.example.ui.components.FlujoAmoledCard
import com.example.ui.components.FlujoDatePickerField
import com.example.ui.components.FlujoSafeModalDialog
import com.example.ui.components.WishlistLinkImportDialog
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.VioletAccent
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.WishlistLinkImportUiState
import java.util.Locale

private fun itemMxnFallback(item: WishlistEntity): Double = item.price

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun WishlistScreen(
  state: FlujoUiState,
  onRefreshRates: () -> Unit,
  onOpenCurrencyHistory: () -> Unit = {},
  onConvertToMxn: (Double, String) -> Double,
  onSaveItem: (WishlistEntity) -> Unit,
  onDeleteItem: (String) -> Unit,
  onAcquireItem: (WishlistEntity, String?, Double) -> Unit,
  onReopenItem: (WishlistEntity) -> Unit,
  onExportExcel: () -> Unit = {},
  linkImportState: WishlistLinkImportUiState = WishlistLinkImportUiState(),
  onOpenLinkImporter: (String) -> Unit = {},
  onCloseLinkImporter: () -> Unit = {},
  onLinkImportInputChanged: (String) -> Unit = {},
  onLinkImportTypeChanged: (String) -> Unit = {},
  onLinkImportPreorderDateChanged: (String) -> Unit = {},
  onStartLinkFetch: () -> Unit = {},
  onCancelLinkFetch: () -> Unit = {},
  onUpdateImportDraft: (String, (ImportedWishlistDraft) -> ImportedWishlistDraft) -> Unit = { _, _ -> },
  onRemoveImportDraft: (String) -> Unit = {},
  onConfirmSaveImportBatch: () -> Unit = {},
  onOpenDraftWebView: (String) -> Unit = {},
  onCloseDraftWebView: () -> Unit = {},
  onUseWebViewPageHtml: (draftId: String, pageUrl: String, html: String, cookieHeader: String?) -> Unit = { _, _, _, _ -> },
  onUseWebViewPageData: (
    draftId: String,
    pageUrl: String,
    html: String,
    cookieHeader: String?,
    extractedSnapshot: WebViewExtractedSnapshot?
  ) -> Unit = { draftId, pageUrl, html, cookieHeader, _ ->
    onUseWebViewPageHtml(draftId, pageUrl, html, cookieHeader)
  },
  getStoreCurrencyCookiesForUrl: (String) -> List<okhttp3.Cookie> = { emptyList() },
  onForgetStoreCurrency: (pageUrl: String) -> Unit = {},
  resolveStoreWebViewMode: (pageUrl: String, draftCurrency: String?) -> StoreWebViewMode = { url, curr ->
    StoreWebViewPolicy.resolveDefaultViewMode(url, curr, null)
  },
  onSaveStoreWebViewMode: (pageUrl: String, mode: StoreWebViewMode) -> Unit = { _, _ -> },
  onLinkImportFallbackModeChanged: (com.example.domain.DirectFetchFallbackMode) -> Unit = {},
  onLinkImportAutoCaptureChanged: (Boolean) -> Unit = {},
  onStartBrowserQueue: () -> Unit = {},
  onOpenNextQueuedDraft: () -> Unit = {},
  onSkipQueuedDraft: (String?) -> Unit = {},
  onCancelBrowserQueue: () -> Unit = {},
  onSyncCurrencyCookies: (pageUrl: String, cookieHeader: String?) -> Unit = { _, _ -> },
  renderLinkImportOverlayInline: Boolean = true,
  linkImportBottomSystemInset: androidx.compose.ui.unit.Dp? = null,
  linkImportTopSystemInset: androidx.compose.ui.unit.Dp? = null,
  linkImportStartSystemInset: androidx.compose.ui.unit.Dp? = null,
  linkImportEndSystemInset: androidx.compose.ui.unit.Dp? = null,
  webViewTestHtmlProvider: ((ImportedWishlistDraft) -> Triple<String, String, String?>)? = null,
  webViewTestJpySwitchExecutor: ((ImportedWishlistDraft, StoreWebViewMode) -> JpySwitchActionResult)? = null,
  webViewTestPageProbeOverride: ((ImportedWishlistDraft) -> WebViewPageProbeResult)? = null,
  webViewTestSnapshotProvider: ((ImportedWishlistDraft) -> Pair<WebViewExtractedSnapshot?, String>)? = null
) {
  val context = LocalContext.current

  var activeSubTab by remember { mutableStateOf("PREORDER") } // PREORDER, WISHLIST
  var statusFilter by remember { mutableStateOf("ALL") } // ALL, PENDING, ACQUIRED
  var sortMode by remember { mutableStateOf(WishlistTableSortPrefs.getSortMode(context)) }
  var zoomPercent by remember { mutableIntStateOf(WishlistTableZoomPrefs.getZoomPercent(context)) }
  var showZoomBar by remember { mutableStateOf(false) }
  var showScreenSettingsDialog by remember { mutableStateOf(false) }
  var searchQuery by remember { mutableStateOf("") }

  var showFormDialog by remember { mutableStateOf(false) }
  var editingItem by remember { mutableStateOf<WishlistEntity?>(null) }
  var acquiringItem by remember { mutableStateOf<WishlistEntity?>(null) }

  val filteredItems = remember(state.wishlist, activeSubTab, statusFilter, sortMode, searchQuery) {
    val base = state.wishlist.filter { item ->
      val matchTab = item.type == activeSubTab
      val matchStatus = when (statusFilter) {
        "PENDING" -> item.status != "ACQUIRED"
        "ACQUIRED" -> item.status == "ACQUIRED"
        else -> true
      }
      val q = searchQuery.trim().lowercase(Locale.getDefault())
      val matchSearch = q.isBlank() ||
        item.title.lowercase(Locale.getDefault()).contains(q) ||
        item.store.lowercase(Locale.getDefault()).contains(q) ||
        item.notes.lowercase(Locale.getDefault()).contains(q)
      matchTab && matchStatus && matchSearch
    }
    sortWishlistItems(base, sortMode)
  }

  val pendingPreordersTotalMxn = remember(state.wishlist, state.exchangeRates) {
    state.wishlist
      .filter { it.type == "PREORDER" && it.status != "ACQUIRED" }
      .sumOf { runCatching { onConvertToMxn(it.price, it.currency) }.getOrDefault(itemMxnFallback(it)) }
  }

  val pendingWishlistTotalMxn = remember(state.wishlist, state.exchangeRates) {
    state.wishlist
      .filter { it.type == "WISHLIST" && it.status != "ACQUIRED" }
      .sumOf { runCatching { onConvertToMxn(it.price, it.currency) }.getOrDefault(itemMxnFallback(it)) }
  }

  val rates = state.exchangeRates
  val tableHorizontalScrollState = rememberScrollState()
  val zoomScale = zoomPercent / 100f

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val availableContentWidth = (maxWidth - 32.dp).coerceAtLeast(300.dp)
    val tableWidths = remember(availableContentWidth, zoomPercent) {
      computeWishlistTableColumnWidths(availableContentWidth, zoomPercent)
    }

    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(horizontal = 16.dp)
        .testTag("wishlist_lazy_list"),
      verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
    item { Spacer(modifier = Modifier.height(6.dp)) }

    // 1. LIVE CURRENCY MARKET BANNER
    item {
      Box(modifier = Modifier.padding(bottom = 14.dp)) {
      FlujoAmoledCard(
        borderColor = BluePrimaryDark.copy(alpha = 0.5f),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(14.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Icon(
                Icons.Default.CurrencyExchange,
                contentDescription = null,
                tint = EmeraldAccent,
                modifier = Modifier.size(20.dp)
              )
              Column {
                Text(
                  text = "Mercado de Divisas en Tiempo Real (Base MXN)",
                  fontWeight = FontWeight.ExtraBold,
                  fontSize = 13.sp
                )
                Text(
                  text = if (rates.isLoading) "Actualizando tasas..." else rates.lastUpdated,
                  fontSize = 11.sp,
                  color = if (rates.isLive) EmeraldAccent else MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }

            OutlinedButton(
              onClick = onRefreshRates,
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
              modifier = Modifier
                .height(32.dp)
                .testTag("refresh_exchange_rates_button")
            ) {
              Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Actualizar", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
          }

          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              CurrencyRateBadge(
                pair = "1 USD",
                value = "${FinancialEngine.money(rates.usdToMxn)} MXN",
                color = EmeraldAccent,
                onClick = onOpenCurrencyHistory,
                modifier = Modifier.weight(1f)
              )
              CurrencyRateBadge(
                pair = "100 JPY",
                value = "${FinancialEngine.money(rates.jpyToMxn * 100.0)} MXN",
                color = AmberAccent,
                onClick = onOpenCurrencyHistory,
                modifier = Modifier.weight(1f)
              )
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              CurrencyRateBadge(
                pair = "1 EUR",
                value = "${FinancialEngine.money(rates.eurToMxn)} MXN",
                color = VioletAccent,
                onClick = onOpenCurrencyHistory,
                modifier = Modifier.weight(1f)
              )
              CurrencyRateBadge(
                pair = "1 HK\$",
                value = "${FinancialEngine.money(rates.hkdToMxn)} MXN",
                color = CyanAccent,
                onClick = onOpenCurrencyHistory,
                modifier = Modifier.weight(1f)
              )
            }
          }

          Button(
            onClick = onOpenCurrencyHistory,
            colors = ButtonDefaults.buttonColors(
              containerColor = BluePrimaryDark,
              contentColor = Color.White
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            modifier = Modifier
              .fillMaxWidth()
              .height(38.dp)
              .testTag("open_currency_history_screen_button")
          ) {
            Icon(Icons.Default.CurrencyExchange, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = "Historial de Divisas y Google Finance (Gráficas)",
              fontSize = 12.sp,
              fontWeight = FontWeight.Bold
            )
          }
        }
      }
      }
    }

    // 2. HEADER, SUB-TABS (PREÓRDENES / LISTA DE DESEOS) & CONTROLS
    item {
      Box(
        modifier = Modifier
          .padding(bottom = 14.dp)
          .testTag("wishlist_controls_card")
      ) {
      FlujoAmoledCard(
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(14.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            FilterChip(
              selected = activeSubTab == "PREORDER",
              onClick = { activeSubTab = "PREORDER" },
              label = {
                Text(
                  "Preórdenes (${state.wishlist.count { it.type == "PREORDER" }})",
                  fontWeight = FontWeight.Bold,
                  fontSize = 12.sp
                )
              }
            )
            FilterChip(
              selected = activeSubTab == "WISHLIST",
              onClick = { activeSubTab = "WISHLIST" },
              label = {
                Text(
                  "Lista de Deseos (${state.wishlist.count { it.type == "WISHLIST" }})",
                  fontWeight = FontWeight.Bold,
                  fontSize = 12.sp
                )
              }
            )
          }

          Button(
            onClick = { onOpenLinkImporter(activeSubTab) },
            colors = ButtonDefaults.buttonColors(
              containerColor = BluePrimaryDark,
              contentColor = Color.White
            ),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("open_link_importer_button")
          ) {
            Icon(
              Icons.Default.Link,
              contentDescription = null,
              modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = "Importar desde enlace",
              fontSize = 13.sp,
              fontWeight = FontWeight.Bold
            )
          }

          FilledTonalButton(
            onClick = onExportExcel,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("export_wishlist_excel_button")
          ) {
            Icon(
              Icons.Default.Download,
              contentDescription = null,
              modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = "Exportar a Excel",
              fontSize = 13.sp,
              fontWeight = FontWeight.Bold
            )
          }

          // Summary totals in MXN
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Surface(
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
              Column(modifier = Modifier.padding(10.dp)) {
                Text("COMPROMISO PREÓRDENES", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AmberAccent)
                Text(
                  text = FinancialEngine.money(pendingPreordersTotalMxn),
                  fontSize = 15.sp,
                  fontWeight = FontWeight.ExtraBold,
                  color = AmberAccent
                )
              }
            }
            Surface(
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
              Column(modifier = Modifier.padding(10.dp)) {
                Text("TOTAL DESEOS PENDIENTES", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = VioletAccent)
                Text(
                  text = FinancialEngine.money(pendingWishlistTotalMxn),
                  fontSize = 15.sp,
                  fontWeight = FontWeight.ExtraBold,
                  color = VioletAccent
                )
              }
            }
          }

          // Search Bar & Status Filter
          OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            placeholder = { Text("Buscar por nombre, tienda o nota...", fontSize = 13.sp) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Row(
              modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              listOf(
                "ALL" to "Todos",
                "PENDING" to "Pendientes",
                "ACQUIRED" to "Comprados"
              ).forEach { (k, label) ->
                FilterChip(
                  selected = statusFilter == k,
                  onClick = { statusFilter = k },
                  label = { Text(label, fontSize = 11.sp) },
                  modifier = Modifier.testTag("wishlist_filter_chip_$k")
                )
              }
            }

            Surface(
              onClick = { showZoomBar = !showZoomBar },
              shape = RoundedCornerShape(12.dp),
              color = if (showZoomBar || zoomPercent != WISHLIST_ZOOM_DEFAULT) {
                MaterialTheme.colorScheme.primaryContainer
              } else {
                MaterialTheme.colorScheme.surfaceVariant
              },
              border = BorderStroke(
                1.dp,
                if (showZoomBar || zoomPercent != WISHLIST_ZOOM_DEFAULT) {
                  MaterialTheme.colorScheme.primary
                } else {
                  MaterialTheme.colorScheme.outlineVariant
                }
              ),
              modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("wishlist_zoom_toggle_button")
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
              ) {
                Icon(
                  imageVector = Icons.Default.ZoomIn,
                  contentDescription = "Zoom de tabla",
                  tint = if (showZoomBar || zoomPercent != WISHLIST_ZOOM_DEFAULT) {
                    MaterialTheme.colorScheme.primary
                  } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                  },
                  modifier = Modifier.size(18.dp)
                )
                Text(
                  text = "${zoomPercent}%",
                  fontSize = 11.sp,
                  fontWeight = FontWeight.ExtraBold,
                  color = if (showZoomBar || zoomPercent != WISHLIST_ZOOM_DEFAULT) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                  } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                  }
                )
              }
            }

            IconButton(
              onClick = { showScreenSettingsDialog = true },
              modifier = Modifier
                .size(48.dp)
                .testTag("wishlist_screen_settings_button")
            ) {
              Icon(
                imageVector = Icons.Default.Tune,
                contentDescription = "Ajustes y caché de imágenes",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }
        }
      }
      }
    }

    // 3. TABLA TIPO HISTORIAL DE ÓRDENES (ENCABEZADO FIJO + DESPLAZAMIENTO HORIZONTAL)
    if (filteredItems.isEmpty()) {
      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
          shape = RoundedCornerShape(16.dp)
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Icon(
              Icons.Default.ShoppingBag,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(36.dp)
            )
            Text(
              text = if (activeSubTab == "PREORDER") "Sin preórdenes en esta vista" else "Sin deseos en esta vista",
              fontWeight = FontWeight.Bold,
              fontSize = 15.sp
            )
            Text(
              text = "Registra preventas en USD, JPY, EUR, HKD o MXN y calcula automáticamente su impacto en tu liquidez.",
              fontSize = 12.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }
      }
    } else {
      if (tableWidths.total > availableContentWidth) {
        item {
          Text(
            text = "Desliza horizontalmente para ver todas las columnas • Toca Fecha o Tienda para ordenar",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 6.dp)
          )
        }
      }

      stickyHeader(key = "wishlist_table_header") {
        WishlistOrderTableHeader(
          widths = tableWidths,
          horizontalScrollState = tableHorizontalScrollState,
          sortMode = sortMode,
          onToggleDateSort = {
            val next = toggleWishlistDateSort(sortMode)
            sortMode = next
            WishlistTableSortPrefs.setSortMode(context, next)
          },
          onToggleStoreSort = {
            val next = toggleWishlistStoreSort(sortMode)
            sortMode = next
            WishlistTableSortPrefs.setSortMode(context, next)
          },
          zoomScale = zoomScale
        )
      }

      itemsIndexed(filteredItems, key = { _, item -> item.id }) { index, item ->
        WishlistOrderTableRow(
          item = item,
          widths = tableWidths,
          horizontalScrollState = tableHorizontalScrollState,
          onConvertToMxn = onConvertToMxn,
          onOpenStoreUrl = { url -> SafeUrlOpener.openSafeExternalHttps(context, url) },
          onEditItem = { target ->
            editingItem = target
            showFormDialog = true
          },
          onDeleteItem = onDeleteItem,
          onMarkAcquired = { target -> acquiringItem = target },
          onReopenItem = onReopenItem,
          isLastRow = index == filteredItems.lastIndex,
          zoomScale = zoomScale
        )
      }
    }

      item { Spacer(modifier = Modifier.height(92.dp)) }
    }

    if (showZoomBar) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .testTag("wishlist_zoom_dismiss_overlay")
          .clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null
          ) { showZoomBar = false }
      )
      WishlistZoomFloatingBar(
        zoomPercent = zoomPercent,
        onZoomChange = { next ->
          val safe = clampWishlistZoomPercent(next)
          zoomPercent = safe
          WishlistTableZoomPrefs.setZoomPercent(context, safe)
        },
        onResetZoom = {
          zoomPercent = WISHLIST_ZOOM_DEFAULT
          WishlistTableZoomPrefs.setZoomPercent(context, WISHLIST_ZOOM_DEFAULT)
        },
        modifier = Modifier
          .align(Alignment.TopEnd)
          .padding(top = 12.dp, end = 16.dp)
      )
    }

    val addButtonLabel = if (activeSubTab == "PREORDER") "Añadir preventa" else "Añadir deseo"
    ExtendedFloatingActionButton(
      onClick = {
        editingItem = null
        showFormDialog = true
      },
      containerColor = MaterialTheme.colorScheme.primary,
      contentColor = MaterialTheme.colorScheme.onPrimary,
      elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp),
      modifier = Modifier
        .align(Alignment.BottomEnd)
        .padding(end = 16.dp, bottom = 16.dp)
        .testTag("new_wishlist_item_button")
    ) {
      Icon(
        Icons.Default.Add,
        contentDescription = null,
        modifier = Modifier.size(20.dp)
      )
      Spacer(modifier = Modifier.width(8.dp))
      Text(
        text = addButtonLabel,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold
      )
    }
  }

  val availableStores = remember(state.wishlistStores, state.wishlist) {
    WishlistStoreAutocomplete.canonicalDistinctStores(
      state.wishlistStores + state.wishlist.map { it.store }
    )
  }

  if (showFormDialog) {
    WishlistFormDialog(
      initialItem = editingItem,
      defaultType = activeSubTab,
      existingStores = availableStores,
      onConvertToMxn = onConvertToMxn,
      onDismiss = { showFormDialog = false },
      onSave = { saved ->
        val oldUrl = editingItem?.imageUrl?.trim()
        val newUrl = saved.imageUrl?.trim()
        if (!oldUrl.isNullOrBlank() && oldUrl != newUrl) {
          val usedElsewhere = state.wishlist.any { it.id != saved.id && it.imageUrl?.trim() == oldUrl }
          if (!usedElsewhere) {
            WishlistThumbnailCache.invalidateUrl(context, oldUrl)
          }
        }
        onSaveItem(saved)
        showFormDialog = false
      }
    )
  }

  if (showScreenSettingsDialog) {
    WishlistScreenSettingsDialog(
      onDismiss = { showScreenSettingsDialog = false }
    )
  }

  acquiringItem?.let { target ->
    AcquireWishlistDialog(
      item = target,
      mxnAmount = onConvertToMxn(target.price, target.currency),
      accounts = state.metrics.activeAccounts.filter { it.canBeUsedForExpense },
      onDismiss = { acquiringItem = null },
      onConfirmAcquire = { accountId, finalMxn ->
        onAcquireItem(target, accountId, finalMxn)
        acquiringItem = null
      }
    )
  }

  if (renderLinkImportOverlayInline && linkImportState.isOpen) {
    WishlistLinkImportDialog(
      state = linkImportState,
      existingStores = availableStores,
      onConvertToMxn = onConvertToMxn,
      onDismiss = onCloseLinkImporter,
      onInputChanged = onLinkImportInputChanged,
      onTypeChanged = onLinkImportTypeChanged,
      onPreorderDateChanged = onLinkImportPreorderDateChanged,
      onStartFetch = onStartLinkFetch,
      onCancelFetch = onCancelLinkFetch,
      onUpdateDraft = onUpdateImportDraft,
      onRemoveDraft = onRemoveImportDraft,
      onConfirmSave = onConfirmSaveImportBatch,
      onOpenDraftWebView = onOpenDraftWebView,
      onCloseDraftWebView = onCloseDraftWebView,
      onUseWebViewPageHtml = onUseWebViewPageHtml,
      onUseWebViewPageData = onUseWebViewPageData,
      getStoreCurrencyCookiesForUrl = getStoreCurrencyCookiesForUrl,
      onForgetStoreCurrency = onForgetStoreCurrency,
      resolveStoreWebViewMode = resolveStoreWebViewMode,
      onSaveStoreWebViewMode = onSaveStoreWebViewMode,
      onFallbackModeChanged = onLinkImportFallbackModeChanged,
      onAutoCaptureChanged = onLinkImportAutoCaptureChanged,
      onStartBrowserQueue = onStartBrowserQueue,
      onOpenNextQueuedDraft = onOpenNextQueuedDraft,
      onSkipQueuedDraft = onSkipQueuedDraft,
      onCancelBrowserQueue = onCancelBrowserQueue,
      onSyncCurrencyCookies = onSyncCurrencyCookies,
      bottomSystemInset = linkImportBottomSystemInset,
      topSystemInset = linkImportTopSystemInset,
      startSystemInset = linkImportStartSystemInset,
      endSystemInset = linkImportEndSystemInset,
      webViewTestHtmlProvider = webViewTestHtmlProvider,
      webViewTestJpySwitchExecutor = webViewTestJpySwitchExecutor,
      webViewTestPageProbeOverride = webViewTestPageProbeOverride,
      webViewTestSnapshotProvider = webViewTestSnapshotProvider
    )
  }
}

@Composable
private fun CurrencyRateBadge(
  pair: String,
  value: String,
  color: Color,
  onClick: () -> Unit = {},
  modifier: Modifier = Modifier
) {
  Surface(
    modifier = modifier.clickable { onClick() },
    shape = RoundedCornerShape(10.dp),
    color = color.copy(alpha = 0.12f),
    border = BorderStroke(1.dp, color.copy(alpha = 0.4f))
  ) {
    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
      Text(pair, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = color)
      Text(value, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WishlistFormDialog(
  initialItem: WishlistEntity?,
  defaultType: String,
  existingStores: List<String>,
  onConvertToMxn: (Double, String) -> Double,
  onDismiss: () -> Unit,
  onSave: (WishlistEntity) -> Unit
) {
  var type by remember { mutableStateOf(initialItem?.type ?: defaultType) }
  var title by remember { mutableStateOf(initialItem?.title ?: "") }
  var store by remember { mutableStateOf(initialItem?.store ?: "") }
  var showStoreSuggestions by remember { mutableStateOf(false) }
  var currency by remember { mutableStateOf(initialItem?.currency ?: "MXN") }
  var price by remember { mutableStateOf(initialItem?.price?.toString() ?: "") }
  var preorderDate by remember { mutableStateOf(initialItem?.preorderDate ?: FinancialEngine.todayISO()) }
  var releaseDate by remember { mutableStateOf(initialItem?.releaseDate ?: "") }
  var url by remember { mutableStateOf(initialItem?.url ?: "") }
  var imageUrl by remember { mutableStateOf(initialItem?.imageUrl ?: "") }
  var notes by remember { mutableStateOf(initialItem?.notes ?: "") }

  val numericPrice = Money.parseDecimalInput(price) ?: 0.0
  val previewMxn = runCatching { onConvertToMxn(numericPrice, currency) }.getOrDefault(numericPrice)
  val storeSuggestions = remember(store, existingStores) {
    WishlistStoreAutocomplete.filterSuggestions(store, existingStores)
  }

  FlujoSafeModalDialog(
    title = if (initialItem == null) "Nueva Preorden o Deseo" else "Editar registro",
    onDismiss = onDismiss,
    bottomBar = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
      ) {
        TextButton(onClick = onDismiss) { Text("Cancelar") }
        Spacer(modifier = Modifier.width(8.dp))
        Button(
          enabled = title.isNotBlank() && numericPrice > 0.0,
          onClick = {
            val normalizedStore = WishlistStoreAutocomplete.normalizeStoreName(store, existingStores)
            val cleanRelease = releaseDate.trim()
            val releaseChangedManually = cleanRelease != (initialItem?.releaseDate ?: "")
            val keepEstimated = if (releaseChangedManually) false else (initialItem?.releaseDateEstimated ?: false)
            val keepLabel = if (releaseChangedManually) null else initialItem?.releaseOriginalLabel
            onSave(
              WishlistEntity(
                id = initialItem?.id ?: FinancialEngine.uid(),
                type = type,
                title = title.trim(),
                store = normalizedStore,
                preorderDate = preorderDate.trim(),
                releaseDate = cleanRelease,
                currency = currency,
                price = numericPrice,
                url = url.trim(),
                notes = notes.trim(),
                status = initialItem?.status ?: "PENDING",
                finalPaidAmountMxn = initialItem?.finalPaidAmountMxn,
                imageUrl = imageUrl.trim().takeIf { it.isNotBlank() },
                releaseDateEstimated = keepEstimated,
                releaseOriginalLabel = keepLabel,
                storeStatus = initialItem?.storeStatus
              )
            )
          },
          modifier = Modifier.testTag("save_wishlist_button")
        ) {
          Text("Guardar")
        }
      }
    }
  ) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      FilterChip(
        selected = type == "PREORDER",
        onClick = { type = "PREORDER" },
        label = { Text("Preorden / Preventa", fontSize = 12.sp) }
      )
      FilterChip(
        selected = type == "WISHLIST",
        onClick = { type = "WISHLIST" },
        label = { Text("Lista de Deseos", fontSize = 12.sp) }
      )
    }

    OutlinedTextField(
      value = title,
      onValueChange = { title = it },
      label = { Text("Artículo / Producto") },
      modifier = Modifier.fillMaxWidth().testTag("wishlist_title_input"),
      singleLine = true
    )

    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
      OutlinedTextField(
        value = store,
        onValueChange = { raw ->
          store = raw
          showStoreSuggestions = raw.isNotBlank()
        },
        label = { Text("Tienda / Vendedor (ej. Amazon, AmiAmi)") },
        trailingIcon = {
          if (store.isNotEmpty()) {
            IconButton(
              onClick = {
                store = ""
                showStoreSuggestions = false
              }
            ) {
              Icon(Icons.Default.Close, contentDescription = "Limpiar tienda")
            }
          }
        },
        modifier = Modifier
          .fillMaxWidth()
          .testTag("wishlist_store_input"),
        singleLine = true
      )

      if (showStoreSuggestions && storeSuggestions.isNotEmpty()) {
        Surface(
          modifier = Modifier
            .fillMaxWidth()
            .testTag("wishlist_store_suggestions_dropdown"),
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.surfaceVariant,
          tonalElevation = 4.dp,
          shadowElevation = 4.dp,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(max = 240.dp)
              .verticalScroll(rememberScrollState())
          ) {
            storeSuggestions.forEachIndexed { idx, suggestion ->
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .heightIn(min = 48.dp)
                  .clickable {
                    store = suggestion
                    showStoreSuggestions = false
                  }
                  .padding(horizontal = 12.dp, vertical = 10.dp)
                  .testTag("wishlist_store_suggestion_$idx"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
              ) {
                Icon(
                  imageVector = Icons.Default.ShoppingBag,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(18.dp)
                )
                Text(
                  text = suggestion,
                  fontSize = 14.sp,
                  fontWeight = FontWeight.Medium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  color = MaterialTheme.colorScheme.onSurface
                )
              }
              if (idx < storeSuggestions.lastIndex) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
              }
            }
          }
        }
      }
    }

    Text("Moneda de origen", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      listOf("MXN", "USD", "JPY", "EUR", "HKD").forEach { curr ->
        FilterChip(
          selected = currency == curr,
          onClick = { currency = curr },
          label = { Text(curr, fontWeight = FontWeight.Bold, fontSize = 12.sp) },
          modifier = Modifier.testTag("wishlist_currency_chip_$curr")
        )
      }
    }

    OutlinedTextField(
      value = price,
      onValueChange = { price = it },
      label = { Text("Precio en $currency") },
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
      modifier = Modifier.fillMaxWidth().testTag("wishlist_price_input"),
      singleLine = true
    )

    // Real-time MXN conversion preview
    Surface(
      shape = RoundedCornerShape(12.dp),
      color = EmeraldAccent.copy(alpha = 0.16f),
      border = BorderStroke(1.dp, EmeraldAccent.copy(alpha = 0.5f))
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text("Equivalente estimado en MXN:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(
          text = "${FinancialEngine.money(previewMxn)} MXN",
          fontSize = 14.sp,
          fontWeight = FontWeight.ExtraBold,
          color = EmeraldAccent
        )
      }
    }

    FlujoDatePickerField(
      value = preorderDate,
      label = "Fecha de reserva (YYYY-MM-DD)",
      onDateSelectedIso = { preorderDate = it },
      fieldTestTag = "wishlist_preorder_date_input"
    )
    FlujoDatePickerField(
      value = releaseDate,
      label = "Fecha de salida (opcional)",
      onDateSelectedIso = { releaseDate = it },
      fieldTestTag = "wishlist_release_date_input",
      allowClear = true
    )

    OutlinedTextField(
      value = url,
      onValueChange = { url = it },
      label = { Text("Enlace / URL de la tienda (opcional)") },
      modifier = Modifier.fillMaxWidth(),
      singleLine = true
    )

    OutlinedTextField(
      value = imageUrl,
      onValueChange = { imageUrl = it },
      label = { Text("URL de imagen del producto (opcional)") },
      modifier = Modifier.fillMaxWidth(),
      singleLine = true
    )

    OutlinedTextField(
      value = notes,
      onValueChange = { notes = it },
      label = { Text("Notas (ej. Se cobra al enviar)") },
      modifier = Modifier.fillMaxWidth()
    )
  }
}

@Composable
private fun AcquireWishlistDialog(
  item: WishlistEntity,
  mxnAmount: Double,
  accounts: List<AccountEntity>,
  onDismiss: () -> Unit,
  onConfirmAcquire: (String?, Double) -> Unit
) {
  var selectedAccountId by remember { mutableStateOf(accounts.firstOrNull { !it.isDebtType }?.id ?: "UNLINKED") }
  var customMxn by remember { mutableStateOf("%.2f".format(Locale.US, mxnAmount)) }

  FlujoSafeModalDialog(
    title = "Confirmar compra: ${item.title}",
    subtitle = "Selecciona la cuenta para descontar el gasto en MXN o solo márcalo como comprado",
    onDismiss = onDismiss,
    bottomBar = {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = onDismiss) { Text("Cancelar") }
        Spacer(modifier = Modifier.width(8.dp))
        Button(
          onClick = {
            val amt = Money.parseDecimalInput(customMxn) ?: mxnAmount
            val targetAccId = if (selectedAccountId == "UNLINKED") null else selectedAccountId
            onConfirmAcquire(targetAccId, amt)
          }
        ) {
          Text("Confirmar compra")
        }
      }
    }
  ) {
    OutlinedTextField(
      value = customMxn,
      onValueChange = { customMxn = it },
      label = { Text("Monto final pagado en MXN ($)") },
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
      modifier = Modifier.fillMaxWidth(),
      singleLine = true
    )

    FlujoAccountDropdownSelector(
      label = "Cuenta de pago (débito, efectivo o TDC)",
      accounts = accounts,
      selectedAccountId = selectedAccountId,
      onSelectAccount = { selectedAccountId = it },
      includeUnlinkedOption = true,
      unlinkedOptionLabel = "Solo marcar como comprado (sin afectar saldos)"
    )
  }
}
