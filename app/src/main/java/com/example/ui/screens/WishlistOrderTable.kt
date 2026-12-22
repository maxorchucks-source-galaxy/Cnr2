package com.example.ui.screens

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.WishlistEntity
import com.example.domain.FinancialEngine
import com.example.domain.WishlistThumbnailCache
import com.example.ui.components.FlujoSafeModalDialog
import com.example.ui.components.WishlistThumbnail
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import com.example.ui.theme.VioletAccent
import java.text.Normalizer
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

internal const val WISHLIST_ZOOM_MIN = 10
internal const val WISHLIST_ZOOM_MAX = 130
internal const val WISHLIST_ZOOM_STEP = 5
internal const val WISHLIST_ZOOM_DEFAULT = 100

internal fun clampWishlistZoomPercent(rawPercent: Int): Int {
  val clamped = rawPercent.coerceIn(WISHLIST_ZOOM_MIN, WISHLIST_ZOOM_MAX)
  val snapped = ((clamped + (WISHLIST_ZOOM_STEP / 2)) / WISHLIST_ZOOM_STEP) * WISHLIST_ZOOM_STEP
  return snapped.coerceIn(WISHLIST_ZOOM_MIN, WISHLIST_ZOOM_MAX)
}

internal fun stepWishlistZoomOut(currentPercent: Int): Int {
  return clampWishlistZoomPercent(currentPercent - WISHLIST_ZOOM_STEP)
}

internal fun stepWishlistZoomIn(currentPercent: Int): Int {
  return clampWishlistZoomPercent(currentPercent + WISHLIST_ZOOM_STEP)
}

internal object WishlistTableZoomPrefs {
  private const val PREFS_NAME = "flujocontrol_wishlist_ui_prefs"
  private const val KEY_ZOOM_PERCENT = "wishlist_table_zoom_percent"

  fun getZoomPercent(context: Context): Int {
    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    return clampWishlistZoomPercent(prefs.getInt(KEY_ZOOM_PERCENT, WISHLIST_ZOOM_DEFAULT))
  }

  fun setZoomPercent(context: Context, percent: Int) {
    val safe = clampWishlistZoomPercent(percent)
    context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putInt(KEY_ZOOM_PERCENT, safe)
      .apply()
  }
}

internal object WishlistTableSortPrefs {
  private const val PREFS_NAME = "flujocontrol_wishlist_ui_prefs"
  private const val KEY_SORT_MODE = "wishlist_table_sort_mode"

  private val ALLOWED_MODES = setOf(
    "NONE",
    "RELEASE_ASC",
    "RELEASE_DESC",
    "STORE_ASC",
    "STORE_DESC"
  )

  fun getSortMode(context: Context): String {
    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val raw = prefs.getString(KEY_SORT_MODE, "NONE").orEmpty()
    return if (raw in ALLOWED_MODES) raw else "NONE"
  }

  fun setSortMode(context: Context, mode: String) {
    val safe = if (mode in ALLOWED_MODES) mode else "NONE"
    context.applicationContext
      .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putString(KEY_SORT_MODE, safe)
      .apply()
  }
}

internal fun toggleWishlistDateSort(currentMode: String): String {
  return if (currentMode == "RELEASE_ASC") "RELEASE_DESC" else "RELEASE_ASC"
}

internal fun toggleWishlistStoreSort(currentMode: String): String {
  return if (currentMode == "STORE_ASC") "STORE_DESC" else "STORE_ASC"
}

internal fun normalizeStoreSortKey(rawStore: String): String {
  val normalized = Normalizer.normalize(rawStore.trim(), Normalizer.Form.NFD)
  return normalized.replace(Regex("\\p{M}+"), "").lowercase(Locale.ROOT)
}

internal fun sortWishlistItems(
  items: List<WishlistEntity>,
  sortMode: String
): List<WishlistEntity> {
  return when (sortMode) {
    "RELEASE_DATE", "RELEASE_ASC" -> items.sortedWith(
      compareBy<WishlistEntity> { it.releaseDate.isBlank() }
        .thenBy { it.releaseDate }
        .thenBy { normalizeStoreSortKey(it.title) }
    )
    "RELEASE_DESC" -> items.sortedWith(
      compareBy<WishlistEntity> { it.releaseDate.isBlank() }
        .thenByDescending { it.releaseDate }
        .thenBy { normalizeStoreSortKey(it.title) }
    )
    "STORE_ASC" -> items.sortedWith(
      compareBy<WishlistEntity> { it.store.isBlank() }
        .thenBy { normalizeStoreSortKey(it.store) }
        .thenBy { it.releaseDate.isBlank() }
        .thenBy { it.releaseDate }
        .thenBy { normalizeStoreSortKey(it.title) }
    )
    "STORE_DESC" -> items.sortedWith(
      compareBy<WishlistEntity> { it.store.isBlank() }
        .thenByDescending { normalizeStoreSortKey(it.store) }
        .thenBy { it.releaseDate.isBlank() }
        .thenBy { it.releaseDate }
        .thenBy { normalizeStoreSortKey(it.title) }
    )
    "PREORDER_DATE" -> items.sortedWith(
      compareBy<WishlistEntity> { it.preorderDate.isBlank() }
        .thenBy { it.preorderDate }
    )
    else -> items
  }
}

internal fun computePaymentDeadlineDisplay(
  releaseDate: String,
  releaseDateEstimated: Boolean
): String {
  val clean = releaseDate.trim()
  if (clean.isEmpty() || releaseDateEstimated) return "por confirmar"
  val parsed = runCatching { LocalDate.parse(clean) }.getOrNull() ?: return "por confirmar"
  return parsed.minusDays(15).toString()
}

internal fun formatWishlistOriginalPrice(price: Double, currency: String): String {
  val curr = currency.trim().uppercase(Locale.US).ifBlank { "MXN" }
  return when (curr) {
    "JPY" -> {
      val formatted = if (kotlin.math.abs(price - price.toLong()) < 0.001) {
        "%,d".format(Locale.US, price.toLong())
      } else {
        "%,.2f".format(Locale.US, price)
      }
      "¥$formatted"
    }
    "MXN" -> "$${"%,.2f".format(Locale.US, price)} MXN"
    "EUR" -> "€${"%,.2f".format(Locale.US, price)} EUR"
    "HKD" -> "HK\$${"%,.2f".format(Locale.US, price)}"
    else -> "$${"%,.2f".format(Locale.US, price)} $curr"
  }
}

internal data class WishlistTableColumnWidths(
  val detail: Dp,
  val product: Dp = 72.dp,
  val originalPrice: Dp = 96.dp,
  val mxnPrice: Dp = 104.dp,
  val releaseDate: Dp = 116.dp,
  val store: Dp = 104.dp
) {
  val total: Dp = detail + product + originalPrice + mxnPrice + releaseDate + store
}

internal fun computeWishlistTableColumnWidths(
  availableWidth: Dp,
  zoomPercent: Int = WISHLIST_ZOOM_DEFAULT
): WishlistTableColumnWidths {
  val scale = clampWishlistZoomPercent(zoomPercent) / 100f
  val fixedSum = 72.dp + 96.dp + 104.dp + 116.dp + 104.dp
  val detailWidth = (availableWidth - fixedSum).coerceAtLeast(224.dp)
  return WishlistTableColumnWidths(
    detail = detailWidth * scale,
    product = 72.dp * scale,
    originalPrice = 96.dp * scale,
    mxnPrice = 104.dp * scale,
    releaseDate = 116.dp * scale,
    store = 104.dp * scale
  )
}

@Composable
internal fun WishlistOrderTableHeader(
  widths: WishlistTableColumnWidths,
  horizontalScrollState: ScrollState,
  sortMode: String,
  onToggleDateSort: () -> Unit,
  onToggleStoreSort: () -> Unit,
  zoomScale: Float = 1f
) {
  val headerBg = MaterialTheme.colorScheme.surfaceVariant
  val dividerColor = MaterialTheme.colorScheme.outlineVariant
  val corner = (14.dp * zoomScale).coerceAtLeast(2.dp)

  Surface(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("wishlist_table_header"),
    color = headerBg,
    shape = RoundedCornerShape(topStart = corner, topEnd = corner),
    border = BorderStroke(1.dp, dividerColor),
    tonalElevation = 2.dp
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .horizontalScroll(horizontalScrollState)
      ) {
        Row(
          modifier = Modifier
            .width(widths.total)
            .height(IntrinsicSize.Min),
          verticalAlignment = Alignment.CenterVertically
        ) {
          TableHeaderCell(
            text = "Detalle de la orden",
            width = widths.detail,
            zoomScale = zoomScale
          )
          VerticalDivider(color = dividerColor.copy(alpha = 0.6f))
          TableHeaderCell(
            text = "Producto",
            width = widths.product,
            zoomScale = zoomScale
          )
          VerticalDivider(color = dividerColor.copy(alpha = 0.6f))
          TableHeaderCell(
            text = "Precio original",
            width = widths.originalPrice,
            zoomScale = zoomScale
          )
          VerticalDivider(color = dividerColor.copy(alpha = 0.6f))
          TableHeaderCell(
            text = "Precio actual (MXN)",
            width = widths.mxnPrice,
            zoomScale = zoomScale
          )
          VerticalDivider(color = dividerColor.copy(alpha = 0.6f))
          SortableTableHeaderCell(
            text = "Fecha de pre-orden",
            width = widths.releaseDate,
            isAscActive = sortMode == "RELEASE_ASC",
            isDescActive = sortMode == "RELEASE_DESC",
            onClick = onToggleDateSort,
            arrowTagPrefix = "release",
            zoomScale = zoomScale,
            modifier = Modifier.testTag("wishlist_header_sort_release")
          )
          VerticalDivider(color = dividerColor.copy(alpha = 0.6f))
          SortableTableHeaderCell(
            text = "Tienda",
            width = widths.store,
            isAscActive = sortMode == "STORE_ASC",
            isDescActive = sortMode == "STORE_DESC",
            onClick = onToggleStoreSort,
            arrowTagPrefix = "store",
            zoomScale = zoomScale,
            modifier = Modifier.testTag("wishlist_header_sort_store")
          )
        }
      }
      HorizontalDivider(thickness = 1.dp, color = dividerColor)
    }
  }
}

@Composable
private fun TableHeaderCell(
  text: String,
  width: Dp,
  zoomScale: Float
) {
  Box(
    modifier = Modifier
      .width(width)
      .fillMaxHeight()
      .heightIn(min = (48.dp * zoomScale).coerceAtLeast(8.dp))
      .padding(
        horizontal = (10.dp * zoomScale).coerceAtLeast(1.dp),
        vertical = (10.dp * zoomScale).coerceAtLeast(1.dp)
      ),
    contentAlignment = Alignment.CenterStart
  ) {
    Text(
      text = text,
      fontSize = (12f * zoomScale).coerceAtLeast(1f).sp,
      fontWeight = FontWeight.ExtraBold,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      lineHeight = (15f * zoomScale).coerceAtLeast(1.2f).sp
    )
  }
}

@Composable
private fun SortableTableHeaderCell(
  text: String,
  width: Dp,
  isAscActive: Boolean,
  isDescActive: Boolean,
  onClick: () -> Unit,
  arrowTagPrefix: String,
  zoomScale: Float,
  modifier: Modifier = Modifier
) {
  val active = isAscActive || isDescActive
  val stateDesc = when {
    isAscActive -> "Orden ascendente"
    isDescActive -> "Orden descendente"
    else -> "Sin orden activo"
  }
  val activeTint = MaterialTheme.colorScheme.primary
  val inactiveTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
  val bgHighlight = if (active) activeTint.copy(alpha = 0.10f) else Color.Transparent

  Row(
    modifier = modifier
      .width(width)
      .fillMaxHeight()
      .heightIn(min = (48.dp * zoomScale).coerceAtLeast(8.dp))
      .background(bgHighlight)
      .clickable(onClick = onClick)
      .semantics { stateDescription = stateDesc }
      .padding(
        horizontal = (8.dp * zoomScale).coerceAtLeast(1.dp),
        vertical = (8.dp * zoomScale).coerceAtLeast(1.dp)
      ),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween
  ) {
    Text(
      text = text,
      fontSize = (12f * zoomScale).coerceAtLeast(1f).sp,
      fontWeight = FontWeight.ExtraBold,
      color = if (active) activeTint else MaterialTheme.colorScheme.onSurfaceVariant,
      lineHeight = (15f * zoomScale).coerceAtLeast(1.2f).sp,
      modifier = Modifier.weight(1f)
    )
    Spacer(modifier = Modifier.width((4.dp * zoomScale).coerceAtLeast(1.dp)))
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy((-2f * zoomScale).dp)
    ) {
      Text(
        text = "▲",
        fontSize = (10f * zoomScale).coerceAtLeast(1f).sp,
        fontWeight = if (isAscActive) FontWeight.Black else FontWeight.Normal,
        color = if (isAscActive) activeTint else inactiveTint,
        modifier = Modifier.testTag("wishlist_sort_${arrowTagPrefix}_asc_${if (isAscActive) "active" else "idle"}")
      )
      Text(
        text = "▼",
        fontSize = (10f * zoomScale).coerceAtLeast(1f).sp,
        fontWeight = if (isDescActive) FontWeight.Black else FontWeight.Normal,
        color = if (isDescActive) activeTint else inactiveTint,
        modifier = Modifier.testTag("wishlist_sort_${arrowTagPrefix}_desc_${if (isDescActive) "active" else "idle"}")
      )
    }
  }
}

@Composable
internal fun WishlistOrderTableRow(
  item: WishlistEntity,
  widths: WishlistTableColumnWidths,
  horizontalScrollState: ScrollState,
  onConvertToMxn: (Double, String) -> Double,
  onOpenStoreUrl: (String) -> Unit,
  onEditItem: (WishlistEntity) -> Unit,
  onDeleteItem: (String) -> Unit,
  onMarkAcquired: (WishlistEntity) -> Unit,
  onReopenItem: (WishlistEntity) -> Unit,
  isLastRow: Boolean,
  zoomScale: Float = 1f
) {
  val isAcquired = item.status == "ACQUIRED"
  val convertedMxn = remember(item.price, item.currency, onConvertToMxn) {
    if (item.currency.equals("MXN", ignoreCase = true)) {
      item.price
    } else {
      runCatching { onConvertToMxn(item.price, item.currency) }.getOrDefault(item.price)
    }
  }
  val originalPriceDisplay = remember(item.price, item.currency) {
    formatWishlistOriginalPrice(item.price, item.currency)
  }
  val mxnPriceDisplay = "${FinancialEngine.money(convertedMxn)} MXN"
  val preorderDateDisplay = item.preorderDate.takeIf { it.isNotBlank() } ?: "—"
  val deadlineDisplay = remember(item.releaseDate, item.releaseDateEstimated) {
    computePaymentDeadlineDisplay(item.releaseDate, item.releaseDateEstimated)
  }
  val deadlineDays = remember(deadlineDisplay) {
    if (deadlineDisplay != "por confirmar") FinancialEngine.daysUntil(deadlineDisplay) else null
  }
  val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
  var showRowMenu by remember { mutableStateOf(false) }

  val cellPadH = (8.dp * zoomScale).coerceAtLeast(1.dp)
  val detailPadH = (10.dp * zoomScale).coerceAtLeast(1.dp)
  val cellPadV = (10.dp * zoomScale).coerceAtLeast(1.dp)
  val corner = (14.dp * zoomScale).coerceAtLeast(2.dp)
  val actionButtonSize = (48.dp * zoomScale).coerceAtLeast(6.dp)
  val actionIconSize = (18.dp * zoomScale).coerceAtLeast(4.dp)
  val thumbSize = (54.dp * zoomScale).coerceAtLeast(6.dp)

  Surface(
    modifier = Modifier
      .fillMaxWidth()
      .testTag("wishlist_table_row_${item.id}"),
    color = if (isAcquired) {
      EmeraldAccent.copy(alpha = 0.05f)
    } else {
      MaterialTheme.colorScheme.surface
    },
    shape = if (isLastRow) RoundedCornerShape(bottomStart = corner, bottomEnd = corner) else RoundedCornerShape(0.dp),
    border = BorderStroke(0.8.dp, dividerColor)
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      Box(modifier = Modifier.fillMaxWidth()) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(horizontalScrollState)
        ) {
          Row(
            modifier = Modifier
              .width(widths.total)
              .height(IntrinsicSize.Min)
              .clickable { showRowMenu = true }
              .testTag("wishlist_item_card_${item.id}"),
            verticalAlignment = Alignment.Top
          ) {
            // 1. Detalle de la orden
            Column(
              modifier = Modifier
                .width(widths.detail)
                .padding(horizontal = detailPadH, vertical = cellPadV),
              verticalArrangement = Arrangement.spacedBy((4.dp * zoomScale).coerceAtLeast(0.5.dp))
            ) {
              Text(
                text = item.title,
                fontSize = (13f * zoomScale).coerceAtLeast(1f).sp,
                fontWeight = FontWeight.Bold,
                lineHeight = (17f * zoomScale).coerceAtLeast(1.2f).sp,
                color = MaterialTheme.colorScheme.onSurface
              )

              Text(
                text = if (isAcquired) "Estado: Comprado" else "Estado: Pendiente",
                fontSize = (11f * zoomScale).coerceAtLeast(1f).sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = (14f * zoomScale).coerceAtLeast(1.2f).sp,
                color = if (isAcquired) EmeraldAccent else AmberAccent
              )

              if (!item.storeStatus.isNullOrBlank()) {
                Surface(
                  shape = RoundedCornerShape((6.dp * zoomScale).coerceAtLeast(1.dp)),
                  color = VioletAccent.copy(alpha = 0.14f),
                  modifier = Modifier.testTag("wishlist_store_status_${item.id}")
                ) {
                  Text(
                    text = item.storeStatus!!,
                    fontSize = (11f * zoomScale).coerceAtLeast(1f).sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = (14f * zoomScale).coerceAtLeast(1.2f).sp,
                    color = VioletAccent,
                    modifier = Modifier.padding(
                      horizontal = (6.dp * zoomScale).coerceAtLeast(1.dp),
                      vertical = (2.dp * zoomScale).coerceAtLeast(0.5.dp)
                    )
                  )
                }
              }

              Text(
                text = "Fecha de pre-orden: $preorderDateDisplay",
                fontSize = (11f * zoomScale).coerceAtLeast(1f).sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = (14f * zoomScale).coerceAtLeast(1.2f).sp
              )

              Text(
                text = "Fecha límite de pago: $deadlineDisplay",
                fontSize = (11f * zoomScale).coerceAtLeast(1f).sp,
                fontWeight = if (deadlineDays != null && deadlineDays in 0..14 && !isAcquired) FontWeight.Bold else FontWeight.Medium,
                color = when {
                  deadlineDays != null && deadlineDays in 0..14 && !isAcquired -> RoseAccent
                  deadlineDisplay == "por confirmar" -> MaterialTheme.colorScheme.onSurfaceVariant
                  else -> BluePrimaryDark
                },
                lineHeight = (14f * zoomScale).coerceAtLeast(1.2f).sp,
                modifier = Modifier.testTag("wishlist_payment_deadline_${item.id}")
              )

              if (isAcquired && item.finalPaidAmountMxn != null) {
                Text(
                  text = "Pagado final: ${FinancialEngine.money(item.finalPaidAmountMxn!!)} MXN",
                  fontSize = (11f * zoomScale).coerceAtLeast(1f).sp,
                  lineHeight = (14f * zoomScale).coerceAtLeast(1.2f).sp,
                  color = EmeraldAccent
                )
              }

              if (item.notes.isNotBlank()) {
                Text(
                  text = item.notes,
                  fontSize = (11f * zoomScale).coerceAtLeast(1f).sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                  lineHeight = (14f * zoomScale).coerceAtLeast(1.2f).sp
                )
              }

              // Acciones compactas proporcionales al zoom
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(top = (2.dp * zoomScale).coerceAtLeast(0.5.dp)),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                if (item.url.isNotBlank()) {
                  Box(
                    modifier = Modifier
                      .size(actionButtonSize)
                      .clip(CircleShape)
                      .clickable { onOpenStoreUrl(item.url) }
                      .testTag("wishlist_action_open_${item.id}"),
                    contentAlignment = Alignment.Center
                  ) {
                    Icon(
                      imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                      contentDescription = "Abrir tienda",
                      tint = BluePrimaryDark,
                      modifier = Modifier.size(actionIconSize)
                    )
                  }
                }

                Box(
                  modifier = Modifier
                    .size(actionButtonSize)
                    .clip(CircleShape)
                    .clickable { onEditItem(item) }
                    .testTag("wishlist_action_edit_${item.id}"),
                  contentAlignment = Alignment.Center
                ) {
                  Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = "Editar",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(actionIconSize)
                  )
                }

                Box(
                  modifier = Modifier
                    .size(actionButtonSize)
                    .clip(CircleShape)
                    .clickable {
                      if (isAcquired) onReopenItem(item) else onMarkAcquired(item)
                    }
                    .testTag("wishlist_action_toggle_status_${item.id}"),
                  contentAlignment = Alignment.Center
                ) {
                  Icon(
                    imageVector = if (isAcquired) Icons.Default.Replay else Icons.Default.CheckCircle,
                    contentDescription = if (isAcquired) "Marcar pendiente" else "Marcar comprado",
                    tint = if (isAcquired) AmberAccent else EmeraldAccent,
                    modifier = Modifier.size(actionIconSize)
                  )
                }

                Box(
                  modifier = Modifier
                    .size(actionButtonSize)
                    .clip(CircleShape)
                    .clickable { onDeleteItem(item.id) }
                    .testTag("wishlist_action_delete_${item.id}"),
                  contentAlignment = Alignment.Center
                ) {
                  Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Eliminar",
                    tint = RoseAccent,
                    modifier = Modifier.size(actionIconSize)
                  )
                }
              }
            }

            VerticalDivider(color = dividerColor.copy(alpha = 0.45f))

            // 2. Producto (imagen cuadrada o marcador neutro)
            Box(
              modifier = Modifier
                .width(widths.product)
                .padding(horizontal = cellPadH, vertical = cellPadV),
              contentAlignment = Alignment.TopCenter
            ) {
              WishlistThumbnail(
                imageUrl = item.imageUrl,
                contentDescription = item.title,
                size = thumbSize,
                modifier = Modifier.testTag("wishlist_row_thumbnail_${item.id}")
              )
            }

            VerticalDivider(color = dividerColor.copy(alpha = 0.45f))

            // 3. Precio original
            Box(
              modifier = Modifier
                .width(widths.originalPrice)
                .padding(horizontal = cellPadH, vertical = cellPadV),
              contentAlignment = Alignment.TopStart
            ) {
              Text(
                text = originalPriceDisplay,
                fontSize = (12f * zoomScale).coerceAtLeast(1f).sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                lineHeight = (16f * zoomScale).coerceAtLeast(1.2f).sp,
                modifier = Modifier.testTag("wishlist_original_price_${item.id}")
              )
            }

            VerticalDivider(color = dividerColor.copy(alpha = 0.45f))

            // 4. Precio actual (MXN)
            Box(
              modifier = Modifier
                .width(widths.mxnPrice)
                .padding(horizontal = cellPadH, vertical = cellPadV),
              contentAlignment = Alignment.TopStart
            ) {
              Text(
                text = mxnPriceDisplay,
                fontSize = (12f * zoomScale).coerceAtLeast(1f).sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (isAcquired) EmeraldAccent else AmberAccent,
                lineHeight = (16f * zoomScale).coerceAtLeast(1.2f).sp,
                modifier = Modifier.testTag("wishlist_mxn_price_${item.id}")
              )
            }

            VerticalDivider(color = dividerColor.copy(alpha = 0.45f))

            // 5. Fecha de pre-orden (lanzamiento releaseDate)
            Column(
              modifier = Modifier
                .width(widths.releaseDate)
                .padding(horizontal = cellPadH, vertical = cellPadV),
              verticalArrangement = Arrangement.spacedBy((4.dp * zoomScale).coerceAtLeast(0.5.dp))
            ) {
              Text(
                text = item.releaseDate.takeIf { it.isNotBlank() } ?: "Sin fecha",
                fontSize = (12f * zoomScale).coerceAtLeast(1f).sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                lineHeight = (16f * zoomScale).coerceAtLeast(1.2f).sp,
                modifier = Modifier.testTag("wishlist_release_date_${item.id}")
              )
              if (item.releaseDateEstimated) {
                Surface(
                  shape = RoundedCornerShape((6.dp * zoomScale).coerceAtLeast(1.dp)),
                  color = MaterialTheme.colorScheme.secondaryContainer,
                  modifier = Modifier.testTag("wishlist_estimated_date_${item.id}")
                ) {
                  Text(
                    text = item.releaseOriginalLabel?.takeIf { it.isNotBlank() }
                      ?.let { "Est. $it" }
                      ?: "Estimada",
                    fontSize = (11f * zoomScale).coerceAtLeast(1f).sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = (14f * zoomScale).coerceAtLeast(1.2f).sp,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(
                      horizontal = (6.dp * zoomScale).coerceAtLeast(1.dp),
                      vertical = (2.dp * zoomScale).coerceAtLeast(0.5.dp)
                    )
                  )
                }
              }
            }

            VerticalDivider(color = dividerColor.copy(alpha = 0.45f))

            // 6. Tienda
            Box(
              modifier = Modifier
                .width(widths.store)
                .padding(horizontal = cellPadH, vertical = cellPadV),
              contentAlignment = Alignment.TopStart
            ) {
              Text(
                text = item.store.ifBlank { "Tienda general" },
                fontSize = (12f * zoomScale).coerceAtLeast(1f).sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                lineHeight = (16f * zoomScale).coerceAtLeast(1.2f).sp,
                modifier = Modifier.testTag("wishlist_store_cell_${item.id}")
              )
            }
          }
        }

        // Menú contextual al tocar cualquier fila
        DropdownMenu(
          expanded = showRowMenu,
          onDismissRequest = { showRowMenu = false }
        ) {
          if (item.url.isNotBlank()) {
            DropdownMenuItem(
              text = { Text("Abrir enlace en tienda") },
              leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
              onClick = {
                showRowMenu = false
                onOpenStoreUrl(item.url)
              }
            )
          }
          DropdownMenuItem(
            text = { Text("Editar") },
            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
            onClick = {
              showRowMenu = false
              onEditItem(item)
            }
          )
          DropdownMenuItem(
            text = { Text(if (isAcquired) "Marcar pendiente" else "Marcar comprado") },
            leadingIcon = {
              Icon(
                if (isAcquired) Icons.Default.Replay else Icons.Default.CheckCircle,
                contentDescription = null
              )
            },
            onClick = {
              showRowMenu = false
              if (isAcquired) onReopenItem(item) else onMarkAcquired(item)
            }
          )
          DropdownMenuItem(
            text = { Text("Eliminar", color = RoseAccent) },
            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = RoseAccent) },
            onClick = {
              showRowMenu = false
              onDeleteItem(item.id)
            }
          )
        }
      }
      if (!isLastRow) {
        HorizontalDivider(thickness = 0.6.dp, color = dividerColor)
      }
    }
  }
}

@Composable
internal fun WishlistZoomFloatingBar(
  zoomPercent: Int,
  onZoomChange: (Int) -> Unit,
  onResetZoom: () -> Unit,
  modifier: Modifier = Modifier
) {
  Surface(
    modifier = modifier
      .width(320.dp)
      .pointerInput(Unit) {
        detectTapGestures { /* Evita cerrar la barra al tocar dentro sin fusionar semántica */ }
      }
      .testTag("wishlist_zoom_bar"),
    shape = RoundedCornerShape(18.dp),
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    tonalElevation = 8.dp,
    shadowElevation = 8.dp
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          Icon(
            imageVector = Icons.Default.ZoomIn,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
          )
          Text(
            text = "Zoom de tabla",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
          )
        }

        TextButton(
          onClick = onResetZoom,
          enabled = zoomPercent != WISHLIST_ZOOM_DEFAULT,
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("wishlist_zoom_reset_button")
        ) {
          Text("Restablecer", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        FilledTonalIconButton(
          onClick = { onZoomChange(stepWishlistZoomOut(zoomPercent)) },
          enabled = zoomPercent > WISHLIST_ZOOM_MIN,
          modifier = Modifier
            .size(48.dp)
            .testTag("wishlist_zoom_out_button")
        ) {
          Icon(Icons.Default.Remove, contentDescription = "Reducir zoom")
        }

        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.primaryContainer,
          modifier = Modifier.weight(1f)
        ) {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center
          ) {
            Text(
              text = "${zoomPercent}%",
              fontSize = 15.sp,
              fontWeight = FontWeight.ExtraBold,
              color = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.testTag("wishlist_zoom_percent_text")
            )
          }
        }

        FilledTonalIconButton(
          onClick = { onZoomChange(stepWishlistZoomIn(zoomPercent)) },
          enabled = zoomPercent < WISHLIST_ZOOM_MAX,
          modifier = Modifier
            .size(48.dp)
            .testTag("wishlist_zoom_in_button")
        ) {
          Icon(Icons.Default.Add, contentDescription = "Ampliar zoom")
        }
      }

      Slider(
        value = zoomPercent.toFloat(),
        onValueChange = { value ->
          onZoomChange(clampWishlistZoomPercent(value.roundToInt()))
        },
        valueRange = WISHLIST_ZOOM_MIN.toFloat()..WISHLIST_ZOOM_MAX.toFloat(),
        steps = ((WISHLIST_ZOOM_MAX - WISHLIST_ZOOM_MIN) / WISHLIST_ZOOM_STEP) - 1,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("wishlist_zoom_slider")
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        Text(
          text = "10%",
          fontSize = 11.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
          text = "100%",
          fontSize = 11.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
          text = "130%",
          fontSize = 11.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    }
  }
}

@Composable
internal fun WishlistScreenSettingsDialog(
  onDismiss: () -> Unit
) {
  val context = LocalContext.current
  val cacheRevision by WishlistThumbnailCache.cacheRevision.collectAsState()
  val cacheBytes = remember(cacheRevision) {
    WishlistThumbnailCache.getDiskCacheSizeBytes(context)
  }
  val cacheSizeFormatted = remember(cacheBytes) {
    WishlistThumbnailCache.formatCacheSize(cacheBytes)
  }
  var clearedFeedback by remember { mutableStateOf<String?>(null) }

  FlujoSafeModalDialog(
    title = "Ajustes de Preventas y deseos",
    subtitle = "Caché local de miniaturas",
    onDismiss = onDismiss,
    footer = {
      Button(
        onClick = onDismiss,
        modifier = Modifier
          .heightIn(min = 48.dp)
          .testTag("close_wishlist_settings_button")
      ) {
        Text("Cerrar", fontWeight = FontWeight.Bold)
      }
    }
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .testTag("wishlist_settings_dialog"),
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(14.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Text(
            text = "Caché de imágenes",
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
          )
          Text(
            text = "Espacio ocupado en disco: $cacheSizeFormatted",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.testTag("wishlist_image_cache_size_text")
          )
          Text(
            text = "Las miniaturas se guardan reducidas en el almacenamiento interno para verse sin conexión (límite 300 MB, limpieza automática cada 120 días).",
            fontSize = 11.sp,
            lineHeight = 15.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )

          clearedFeedback?.let { feedback ->
            Text(
              text = feedback,
              fontSize = 11.5.sp,
              fontWeight = FontWeight.SemiBold,
              color = EmeraldAccent,
              modifier = Modifier.testTag("wishlist_image_cache_cleared_feedback")
            )
          }

          OutlinedButton(
            onClick = {
              val freed = WishlistThumbnailCache.clearCache(context)
              clearedFeedback = "Caché liberado (${WishlistThumbnailCache.formatCacheSize(freed)})"
            },
            colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseAccent),
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("clear_wishlist_image_cache_button")
          ) {
            Icon(
              imageVector = Icons.Default.DeleteSweep,
              contentDescription = null,
              modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = "Borrar caché de imágenes",
              fontSize = 13.sp,
              fontWeight = FontWeight.Bold
            )
          }
        }
      }
    }
  }
}
