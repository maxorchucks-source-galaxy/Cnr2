package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingBag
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.AccountEntity
import com.example.data.local.WishlistEntity
import com.example.data.security.SafeUrlOpener
import com.example.domain.FinancialEngine
import com.example.domain.ImportedWishlistDraft
import com.example.domain.Money
import com.example.domain.WishlistStoreAutocomplete
import com.example.ui.components.FlujoAccountDropdownSelector
import com.example.ui.components.FlujoAmoledCard
import com.example.ui.components.FlujoDatePickerField
import com.example.ui.components.FlujoSafeModalDialog
import com.example.ui.components.WishlistLinkImportDialog
import com.example.ui.components.WishlistThumbnail
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import com.example.ui.theme.VioletAccent
import com.example.viewmodel.FlujoUiState
import com.example.viewmodel.WishlistLinkImportUiState
import java.util.Locale

internal fun sortWishlistItems(
  items: List<WishlistEntity>,
  sortMode: String
): List<WishlistEntity> {
  return when (sortMode) {
    "RELEASE_DATE" -> items.sortedWith(
      compareBy<WishlistEntity> { it.releaseDate.isBlank() }
        .thenBy { it.releaseDate }
    )
    "PREORDER_DATE" -> items.sortedWith(
      compareBy<WishlistEntity> { it.preorderDate.isBlank() }
        .thenBy { it.preorderDate }
    )
    else -> items
  }
}

private fun itemMxnFallback(item: WishlistEntity): Double = item.price

@OptIn(ExperimentalLayoutApi::class)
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
  onConfirmSaveImportBatch: () -> Unit = {}
) {
  val context = LocalContext.current

  var activeSubTab by remember { mutableStateOf("PREORDER") } // PREORDER, WISHLIST
  var statusFilter by remember { mutableStateOf("ALL") } // ALL, PENDING, ACQUIRED
  var sortMode by remember { mutableStateOf("NONE") } // NONE, RELEASE_DATE, PREORDER_DATE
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

  Box(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(horizontal = 16.dp)
        .testTag("wishlist_lazy_list"),
      verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
    item { Spacer(modifier = Modifier.height(4.dp)) }

    // 1. LIVE CURRENCY MARKET BANNER
    item {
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
            CurrencyRateBadge(
              pair = "1 EUR",
              value = "${FinancialEngine.money(rates.eurToMxn)} MXN",
              color = VioletAccent,
              onClick = onOpenCurrencyHistory,
              modifier = Modifier.weight(1f)
            )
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

    // 2. HEADER, SUB-TABS (PREÓRDENES / LISTA DE DESEOS) & ADD BUTTON
    item {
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
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            listOf(
              "ALL" to "Todos",
              "PENDING" to "Pendientes",
              "ACQUIRED" to "Comprados"
            ).forEach { (k, label) ->
              FilterChip(
                selected = statusFilter == k,
                onClick = { statusFilter = k },
                label = { Text(label, fontSize = 11.sp) }
              )
            }
          }

          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text(
              text = "Orden:",
              fontSize = 11.sp,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FilterChip(
              selected = sortMode == "NONE",
              onClick = { sortMode = "NONE" },
              label = { Text("Reciente", fontSize = 11.sp) },
              modifier = Modifier.testTag("wishlist_sort_default")
            )
            FilterChip(
              selected = sortMode == "RELEASE_DATE",
              onClick = { sortMode = "RELEASE_DATE" },
              label = { Text("Por fecha de salida", fontSize = 11.sp) },
              modifier = Modifier.testTag("wishlist_sort_release_date")
            )
            FilterChip(
              selected = sortMode == "PREORDER_DATE",
              onClick = { sortMode = "PREORDER_DATE" },
              label = { Text("Por fecha de pedido", fontSize = 11.sp) },
              modifier = Modifier.testTag("wishlist_sort_preorder_date")
            )
          }
        }
      }
    }

    // 3. ITEMS LIST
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
              text = "Registra preventas en USD, JPY, EUR o MXN y calcula automáticamente su impacto en tu liquidez.",
              fontSize = 12.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }
      }
    } else {
      items(filteredItems, key = { it.id }) { item ->
        val isAcquired = item.status == "ACQUIRED"
        val mxnCost = if (isAcquired && item.finalPaidAmountMxn != null) {
          item.finalPaidAmountMxn ?: runCatching { onConvertToMxn(item.price, item.currency) }.getOrDefault(item.price)
        } else {
          runCatching { onConvertToMxn(item.price, item.currency) }.getOrDefault(item.price)
        }
        val daysToRelease = remember(item.releaseDate) {
          if (item.releaseDate.isNotBlank()) FinancialEngine.daysUntil(item.releaseDate) else null
        }

        FlujoAmoledCard(
          borderColor = if (isAcquired) EmeraldAccent.copy(alpha = 0.5f) else null,
          cornerRadius = 16.dp,
          contentPadding = PaddingValues(14.dp)
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .testTag("wishlist_item_card_${item.id}"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              verticalAlignment = Alignment.Top
            ) {
              if (!item.imageUrl.isNullOrBlank()) {
                WishlistThumbnail(
                  imageUrl = item.imageUrl,
                  contentDescription = item.title,
                  size = 56.dp
                )
              }

              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = item.title,
                  fontWeight = FontWeight.ExtraBold,
                  fontSize = 15.sp
                )
                Text(
                  text = item.store.ifBlank { "Tienda general" },
                  fontSize = 12.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }

              Column(horizontalAlignment = Alignment.End) {
                Text(
                  text = "${FinancialEngine.money(mxnCost)} MXN",
                  fontWeight = FontWeight.ExtraBold,
                  fontSize = 15.sp,
                  color = if (isAcquired) EmeraldAccent else AmberAccent
                )
                if (item.currency != "MXN") {
                  val formattedOriginal = if (
                    item.currency.equals("JPY", ignoreCase = true) &&
                    kotlin.math.abs(item.price - item.price.toLong()) < 0.001
                  ) {
                    "¥${"%,d".format(Locale.US, item.price.toLong())}"
                  } else {
                    "${item.currency} ${"%.2f".format(Locale.US, item.price)}"
                  }
                  Text(
                    text = "Original: $formattedOriginal",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
              }
            }

            // Dates & Release Countdown Badges
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              Surface(
                shape = RoundedCornerShape(50),
                color = if (isAcquired) EmeraldAccent.copy(alpha = 0.18f) else AmberAccent.copy(alpha = 0.18f)
              ) {
                Text(
                  text = if (isAcquired) "Comprado" else "Pendiente",
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold,
                  color = if (isAcquired) EmeraldAccent else AmberAccent,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
              }

              if (!item.storeStatus.isNullOrBlank()) {
                Surface(
                  shape = RoundedCornerShape(50),
                  color = VioletAccent.copy(alpha = 0.16f),
                  modifier = Modifier.testTag("wishlist_store_status_${item.id}")
                ) {
                  Text(
                    text = item.storeStatus!!,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = VioletAccent,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                  )
                }
              }

              if (item.preorderDate.isNotBlank()) {
                Text(
                  text = "Reserva: ${item.preorderDate}",
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }

              if (item.releaseDate.isNotBlank()) {
                val releaseBadgeText = when {
                  isAcquired -> "Salida: ${item.releaseDate}"
                  daysToRelease != null && daysToRelease < 0 -> "Lanzado hace ${-daysToRelease}d (${item.releaseDate})"
                  daysToRelease == 0 -> "¡Sale HOY! (${item.releaseDate})"
                  daysToRelease != null -> "Faltan ${daysToRelease}d (${item.releaseDate})"
                  else -> "Salida: ${item.releaseDate}"
                }
                val releaseColor = when {
                  daysToRelease != null && daysToRelease in 0..14 && !isAcquired -> RoseAccent
                  else -> BluePrimaryDark
                }
                Surface(
                  shape = RoundedCornerShape(50),
                  color = releaseColor.copy(alpha = 0.16f)
                ) {
                  Text(
                    text = releaseBadgeText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = releaseColor,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                  )
                }
              }

              if (item.releaseDateEstimated) {
                val estText = item.releaseOriginalLabel?.takeIf { it.isNotBlank() }
                  ?.let { "Estimada ($it)" }
                  ?: "Fecha estimada"
                Surface(
                  shape = RoundedCornerShape(50),
                  color = MaterialTheme.colorScheme.secondaryContainer,
                  modifier = Modifier.testTag("wishlist_estimated_date_${item.id}")
                ) {
                  Text(
                    text = estText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                  )
                }
              }
            }

            if (item.notes.isNotBlank()) {
              Text(
                text = item.notes,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

            // Actions Row: Store Link, Edit, Delete, Mark as Purchased
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (item.url.isNotBlank()) {
                  OutlinedButton(
                    onClick = {
                      SafeUrlOpener.openSafeExternalHttps(context, item.url)
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                  ) {
                    Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Tienda", fontSize = 11.sp)
                  }
                }

                IconButton(
                  onClick = {
                    editingItem = item
                    showFormDialog = true
                  },
                  modifier = Modifier.size(48.dp)
                ) {
                  Icon(Icons.Default.Edit, contentDescription = "Editar", modifier = Modifier.size(20.dp))
                }

                IconButton(
                  onClick = { onDeleteItem(item.id) },
                  modifier = Modifier.size(48.dp)
                ) {
                  Icon(
                    Icons.Default.Delete,
                    contentDescription = "Eliminar",
                    tint = RoseAccent,
                    modifier = Modifier.size(20.dp)
                  )
                }
              }

              if (!isAcquired) {
                Button(
                  onClick = { acquiringItem = item },
                  colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldAccent,
                    contentColor = Color.White
                  ),
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                  modifier = Modifier.height(32.dp)
                ) {
                  Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                  Spacer(modifier = Modifier.width(4.dp))
                  Text("Comprado", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
              } else {
                OutlinedButton(
                  onClick = { onReopenItem(item) },
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                  modifier = Modifier.height(32.dp)
                ) {
                  Text("Marcar pendiente", fontSize = 11.sp)
                }
              }
            }
          }
        }
      }
    }

      item { Spacer(modifier = Modifier.height(92.dp)) }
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
        onSaveItem(saved)
        showFormDialog = false
      }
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

  if (linkImportState.isOpen) {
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
      onConfirmSave = onConfirmSaveImportBatch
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
      listOf("MXN", "USD", "JPY", "EUR").forEach { curr ->
        FilterChip(
          selected = currency == curr,
          onClick = { currency = curr },
          label = { Text(curr, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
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
