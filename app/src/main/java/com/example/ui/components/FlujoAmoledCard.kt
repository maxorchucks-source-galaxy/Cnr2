package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.AccountEntity
import com.example.domain.FinancialEngine
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.LightSurfaceElevated
import com.example.ui.theme.LightSurfaceLowest
import com.example.ui.theme.SlateBackground
import com.example.ui.theme.SlateBorder
import com.example.ui.theme.SlateSurface

val AmoledBlack = SlateBackground
val AmoledCardSurface = SlateSurface
val AmoledCardBorder = SlateBorder
val LightCardSurface = LightSurfaceLowest
val LightCardBorder = LightSurfaceElevated

@Composable
fun FlujoAmoledCard(
  modifier: Modifier = Modifier,
  title: String? = null,
  subtitle: String? = null,
  headerTrailing: (@Composable () -> Unit)? = null,
  borderColor: Color? = null,
  containerColor: Color? = null,
  cornerRadius: Dp = 24.dp,
  contentPadding: PaddingValues = PaddingValues(16.dp),
  content: @Composable ColumnScope.() -> Unit
) {
  val resolvedContainer = containerColor ?: MaterialTheme.colorScheme.surface
  val resolvedBorder = borderColor ?: MaterialTheme.colorScheme.outlineVariant

  Card(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(cornerRadius),
    colors = CardDefaults.cardColors(containerColor = resolvedContainer),
    border = BorderStroke(1.dp, resolvedBorder),
    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(contentPadding)
    ) {
      if (title != null || headerTrailing != null) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column(modifier = Modifier.weight(1f)) {
            if (title != null) {
              Text(
                text = title,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                letterSpacing = 0.3.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
              )
            }
            if (subtitle != null) {
              Spacer(modifier = Modifier.height(2.dp))
              Text(
                text = subtitle,
                fontSize = 11.sp,
                lineHeight = 15.sp,
                letterSpacing = 0.3.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }
          if (headerTrailing != null) {
            Spacer(modifier = Modifier.width(8.dp))
            headerTrailing()
          }
        }
        Spacer(modifier = Modifier.height(10.dp))
      }
      content()
    }
  }
}

/**
 * Barra de progreso sólida que rellena al 100% su contenedor sin dejar rayas delgadas ni cortes.
 */
@Composable
fun FlujoProgressBar(
  progress: Float,
  color: Color = MaterialTheme.colorScheme.primary,
  modifier: Modifier = Modifier,
  height: Dp = 10.dp,
  trackColor: Color = MaterialTheme.colorScheme.surfaceVariant
) {
  val clamped = progress.coerceIn(0f, 1f)
  Box(
    modifier = modifier
      .fillMaxWidth()
      .height(height)
      .clip(RoundedCornerShape(50))
      .background(trackColor)
  ) {
    if (clamped > 0f) {
      Box(
        modifier = Modifier
          .fillMaxHeight()
          .fillMaxWidth(clamped.coerceAtLeast(0.04f))
          .clip(RoundedCornerShape(50))
          .background(color)
      )
    }
  }
}

/**
 * Contenedor modal seguro que respeta la barra de notificaciones superior,
 * la barra de navegación inferior y el teclado, manteniendo los botones de acción
 * fijos y con margen holgado para que nunca queden al ras de la pantalla.
 */
@Composable
fun FlujoSafeModalDialog(
  title: String,
  subtitle: String? = null,
  onDismiss: () -> Unit,
  dimAmount: Float? = null,
  dismissEnabled: Boolean = true,
  footer: (@Composable RowScope.() -> Unit)? = null,
  bottomBar: (@Composable () -> Unit)? = null,
  content: @Composable ColumnScope.() -> Unit
) {
  Dialog(
    onDismissRequest = { if (dismissEnabled) onDismiss() },
    properties = DialogProperties(
      usePlatformDefaultWidth = false,
      decorFitsSystemWindows = false,
      dismissOnBackPress = dismissEnabled,
      dismissOnClickOutside = dismissEnabled
    )
  ) {
    if (dimAmount != null) {
      val dialogView = LocalView.current
      SideEffect {
        val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
        if (dialogWindow != null) {
          dialogWindow.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
          if (dimAmount <= 0f) {
            dialogWindow.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            dialogWindow.setDimAmount(0f)
          } else {
            dialogWindow.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            dialogWindow.setDimAmount(dimAmount)
          }
        }
      }
    }
    Box(
      modifier = Modifier
        .fillMaxSize()
        .pointerInput(onDismiss, dismissEnabled) {
          if (dismissEnabled) {
            detectTapGestures(onTap = { onDismiss() })
          }
        }
        .systemBarsPadding()
        .imePadding()
        .padding(horizontal = 16.dp, vertical = 24.dp),
      contentAlignment = Alignment.Center
    ) {
      Surface(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(max = 600.dp)
          .pointerInput(Unit) {
            detectTapGestures(onTap = {})
          },
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 6.dp
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
          // Fixed Header
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.3.sp
              )
              if (!subtitle.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                  text = subtitle,
                  fontSize = 11.sp,
                  lineHeight = 15.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }
            IconButton(
              onClick = { if (dismissEnabled) onDismiss() },
              enabled = dismissEnabled,
              modifier = Modifier.size(34.dp)
            ) {
              Icon(Icons.Default.Close, contentDescription = "Cerrar")
            }
          }

          HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))

          // Scrollable Body
          Column(
            modifier = Modifier
              .weight(1f, fill = false)
              .fillMaxWidth()
              .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
          ) {
            content()
            Spacer(modifier = Modifier.height(4.dp))
          }

          // Fixed Bottom Footer / BottomBar with Safe Spacing
          if (footer != null || bottomBar != null) {
            HorizontalDivider(modifier = Modifier.padding(top = 10.dp, bottom = 10.dp))
            if (footer != null) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
                content = footer
              )
            }
            if (bottomBar != null) {
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(bottom = 4.dp)
              ) {
                bottomBar()
              }
            }
          }
        }
      }
    }
  }
}

/**
 * Selector desplegable encuadrado de Cuentas (ideal para cuando hay muchas cuentas).
 */
@Composable
fun FlujoAccountDropdownSelector(
  label: String,
  accounts: List<AccountEntity>,
  selectedAccountId: String?,
  onSelectAccount: (String) -> Unit,
  modifier: Modifier = Modifier,
  includeAllOption: Boolean = false,
  allOptionLabel: String = "Todas las cuentas",
  includeUnlinkedOption: Boolean = false,
  unlinkedOptionLabel: String = "Sin cuenta vinculada",
  countForAccount: ((AccountEntity) -> Int?)? = null,
  countBadgeProvider: ((String) -> Int?)? = null
) {
  var expanded by remember { mutableStateOf(false) }
  val normalizedId = selectedAccountId ?: if (includeAllOption) "ALL" else ""
  val selectedAcc = remember(accounts, normalizedId) {
    accounts.find { it.id == normalizedId }
  }

  val displayTitle = when {
    includeAllOption && normalizedId == "ALL" -> allOptionLabel
    includeUnlinkedOption && (normalizedId == "UNLINKED" || normalizedId.isBlank()) -> unlinkedOptionLabel
    selectedAcc != null -> {
      val badgeVal = countForAccount?.invoke(selectedAcc) ?: countBadgeProvider?.invoke(selectedAcc.id)
      val extra = badgeVal?.let { " ($it)" }
        ?: " • ${FinancialEngine.money0(selectedAcc.balance)}"
      "${selectedAcc.name} (${FinancialEngine.accountTypeLabel(selectedAcc.type)})$extra"
    }
    else -> "Seleccionar cuenta"
  }

  val dotColor = when {
    selectedAcc != null -> FinancialEngine.parseHexColor(selectedAcc.color)
    includeAllOption && normalizedId == "ALL" -> MaterialTheme.colorScheme.primary
    else -> MaterialTheme.colorScheme.outline
  }

  Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    if (label.isNotBlank()) {
      Text(
        text = label,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.3.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }
    Box {
      Surface(
        modifier = Modifier
          .fillMaxWidth()
          .clickable { expanded = true },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.65f))
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 11.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
          ) {
            Box(
              modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(dotColor)
            )
            Text(
              text = displayTitle,
              fontSize = 13.sp,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              color = MaterialTheme.colorScheme.onSurface
            )
          }
          Icon(
            imageVector = Icons.Default.ArrowDropDown,
            contentDescription = "Abrir lista de cuentas",
            tint = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }

      DropdownMenu(
        expanded = expanded,
        onDismissRequest = { expanded = false },
        modifier = Modifier
          .fillMaxWidth(0.86f)
          .heightIn(max = 320.dp)
      ) {
        if (includeAllOption) {
          DropdownMenuItem(
            text = {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                Box(
                  modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(BluePrimaryDark)
                )
                Text(
                  text = allOptionLabel,
                  fontWeight = if (normalizedId == "ALL") FontWeight.ExtraBold else FontWeight.Medium,
                  fontSize = 13.sp
                )
              }
            },
            trailingIcon = {
              if (normalizedId == "ALL") {
                Icon(Icons.Default.Check, contentDescription = null, tint = EmeraldAccent, modifier = Modifier.size(16.dp))
              }
            },
            onClick = {
              onSelectAccount("ALL")
              expanded = false
            }
          )
        }

        if (includeUnlinkedOption) {
          val unlinkedKey = if (includeAllOption) "UNLINKED" else ""
          val isSelected = normalizedId == unlinkedKey || (!includeAllOption && normalizedId.isBlank())
          DropdownMenuItem(
            text = {
              Text(
                text = unlinkedOptionLabel,
                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                fontSize = 13.sp
              )
            },
            trailingIcon = {
              if (isSelected) {
                Icon(Icons.Default.Check, contentDescription = null, tint = EmeraldAccent, modifier = Modifier.size(16.dp))
              }
            },
            onClick = {
              onSelectAccount(unlinkedKey)
              expanded = false
            }
          )
        }

        accounts.forEach { acc ->
          val accColor = FinancialEngine.parseHexColor(acc.color)
          val isSelected = normalizedId == acc.id
          val badgeCount = countForAccount?.invoke(acc) ?: countBadgeProvider?.invoke(acc.id)
          val countSuffix = badgeCount?.let { " ($it)" } ?: ""
          DropdownMenuItem(
            text = {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
              ) {
                Box(
                  modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(accColor)
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "${acc.name}$countSuffix",
                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                  )
                  Text(
                    text = "${FinancialEngine.accountTypeLabel(acc.type)} • ${FinancialEngine.money(acc.balance)}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
              }
            },
            trailingIcon = {
              if (isSelected) {
                Icon(Icons.Default.Check, contentDescription = null, tint = EmeraldAccent, modifier = Modifier.size(16.dp))
              }
            },
            onClick = {
              onSelectAccount(acc.id)
              expanded = false
            }
          )
        }
      }
    }
  }
}

/**
 * Selector desplegable compacto para opciones de filtro o tipos.
 */
@Composable
fun FlujoOptionDropdownSelector(
  label: String,
  options: List<Pair<String, String>>,
  selectedKey: String,
  onSelectKey: ((String) -> Unit)? = null,
  onSelectOption: ((String) -> Unit)? = null,
  modifier: Modifier = Modifier
) {
  var expanded by remember { mutableStateOf(false) }
  val currentLabel = options.find { it.first == selectedKey }?.second ?: options.firstOrNull()?.second ?: ""

  Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    if (label.isNotBlank()) {
      Text(
        text = label,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.3.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }
    Box {
      Surface(
        modifier = Modifier
          .fillMaxWidth()
          .clickable { expanded = true },
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 11.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Text(
            text = currentLabel,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
          )
          Icon(
            imageVector = Icons.Default.ArrowDropDown,
            contentDescription = "Abrir opciones",
            tint = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }

      DropdownMenu(
        expanded = expanded,
        onDismissRequest = { expanded = false },
        modifier = Modifier.heightIn(max = 320.dp)
      ) {
        options.forEach { (key, text) ->
          val isSelected = key == selectedKey
          DropdownMenuItem(
            text = {
              Text(
                text = text,
                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                fontSize = 13.sp
              )
            },
            trailingIcon = {
              if (isSelected) {
                Icon(Icons.Default.Check, contentDescription = null, tint = EmeraldAccent, modifier = Modifier.size(16.dp))
              }
            },
            onClick = {
              onSelectKey?.invoke(key)
              onSelectOption?.invoke(key)
              expanded = false
            }
          )
        }
      }
    }
  }
}
