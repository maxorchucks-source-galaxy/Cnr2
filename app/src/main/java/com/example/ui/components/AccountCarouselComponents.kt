package com.example.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.AccountEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.domain.CreditCardStatementSummary
import com.example.domain.FinancialEngine
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import java.time.LocalDate
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val SPANISH_MONTH_NAMES = listOf(
  "Enero", "Febrero", "Marzo", "Abril", "Mayo", "Junio",
  "Julio", "Agosto", "Septiembre", "Octubre", "Noviembre", "Diciembre"
)

/**
 * Ronda 5A — Cabecera de sección en pantalla de Cuentas (título + conteo + total de la sección).
 */
@Composable
fun AccountSectionHeader(
  title: String,
  count: Int,
  totalAmountText: String,
  accentColor: Color,
  sectionKey: String
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(top = 6.dp)
      .testTag("accounts_section_header_$sectionKey"),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      modifier = Modifier
        .weight(1f)
        .padding(end = 8.dp)
    ) {
      Box(
        modifier = Modifier
          .size(width = 4.dp, height = 20.dp)
          .clip(RoundedCornerShape(4.dp))
          .background(accentColor)
      )
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.ExtraBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f, fill = false)
      )
      Surface(
        shape = RoundedCornerShape(50),
        color = accentColor.copy(alpha = 0.16f)
      ) {
        Text(
          text = "$count",
          fontSize = 11.sp,
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          softWrap = false,
          color = accentColor,
          modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
      }
    }
    Surface(
      shape = RoundedCornerShape(8.dp),
      color = accentColor.copy(alpha = 0.12f),
      border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f))
    ) {
      Text(
        text = totalAmountText,
        fontSize = 12.sp,
        fontWeight = FontWeight.ExtraBold,
        maxLines = 1,
        softWrap = false,
        color = accentColor,
        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
      )
    }
  }
}

/**
 * Ronda 5A — Indicador de puntos del carrusel horizontal con selección táctil.
 */
@Composable
fun CarouselDotIndicators(
  count: Int,
  currentIndex: Int,
  activeColor: Color,
  sectionKey: String,
  onSelectIndex: (Int) -> Unit
) {
  if (count <= 1) return
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(top = 4.dp)
      .testTag("carousel_dots_$sectionKey"),
    horizontalArrangement = Arrangement.Center,
    verticalAlignment = Alignment.CenterVertically
  ) {
    for (idx in 0 until count) {
      val selected = idx == currentIndex
      Box(
        modifier = Modifier
          .padding(horizontal = 4.dp)
          .clip(CircleShape)
          .clickable { onSelectIndex(idx) }
          .padding(vertical = 8.dp, horizontal = 4.dp)
          .testTag("carousel_dot_${sectionKey}_$idx"),
        contentAlignment = Alignment.Center
      ) {
        Box(
          modifier = Modifier
            .height(7.dp)
            .width(if (selected) 22.dp else 7.dp)
            .clip(RoundedCornerShape(50))
            .background(
              if (selected) activeColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.32f)
            )
        )
      }
    }
  }
}

private fun darkenColor(color: Color, factor: Float = 0.72f): Color = Color(
  red = (color.red * factor).coerceIn(0f, 1f),
  green = (color.green * factor).coerceIn(0f, 1f),
  blue = (color.blue * factor).coerceIn(0f, 1f),
  alpha = color.alpha
)

/**
 * Ronda 5A / Ronda 6 — Tarjeta visual de Crédito estilo banco a color completo (`account.color`).
 * Muestra: Deuda total (Saldo + MSI), Compras desde el corte, Pago mínimo, Uso de línea,
 * Disponible, Límite, Fecha de corte y Fecha límite de pago.
 */
@Composable
fun CreditCardVisual(
  account: AccountEntity,
  allObligations: List<ObligationEntity>,
  allMovements: List<MovementEntity> = emptyList(),
  statementSummary: CreditCardStatementSummary? = null,
  modifier: Modifier = Modifier
) {
  val brandColor = FinancialEngine.parseHexColor(account.color)
  val deeperColor = darkenColor(brandColor, 0.72f)
  val onCard = FinancialEngine.contentColorForBackground(brandColor)
  val onCardMuted = onCard.copy(alpha = 0.80f)
  val pillBg = onCard.copy(alpha = 0.16f)

  val summary = if (statementSummary != null) {
    statementSummary
  } else {
    val accountMovements = remember(account.id, allMovements) {
      allMovements.filter { it.accountId == account.id }
    }
    val accountObligations = remember(account.id, allObligations) {
      allObligations.filter { it.linkedAccountId == account.id }
    }
    remember(account, accountMovements, accountObligations) {
      FinancialEngine.computeCreditCardStatementSummary(
        account = account,
        movements = accountMovements,
        obligations = accountObligations
      )
    }
  }

  val occupiedPesos = summary.totalDebt
  val balancePesos = summary.revolvingTotal
  val msiPesos = summary.msiRemainingPrincipal
  val availablePesos = summary.availableCredit
  val limitCents = summary.creditLimitCents
  val limitPesos = limitCents / 100.0
  val displayPct = summary.displayUtilizationPct
  val purchasesPesos = summary.purchasesSinceCutoff
  val unbilledPesos = summary.unbilledRevolving
  val minPaymentPesos = summary.minimumPayment
  val noInterestPesos = summary.paymentNoInterest
  val billedRevolvingPesos = summary.billedRevolving
  val msiPeriodPesos = summary.msiPeriodCharge
  val nextCycleMsiPesos = summary.nextCycleMsiCharge
  val nextStatementPesos = summary.nextStatementEstimate
  val nextCutShort = FinancialEngine.formatShortDayMonth(summary.nextCutoffDateIso)
    .ifBlank { "día ${account.cutoffDay ?: "--"}" }

  Surface(
    modifier = modifier
      .fillMaxWidth()
      .testTag("credit_carousel_card_${account.id}"),
    shape = RoundedCornerShape(20.dp),
    shadowElevation = 4.dp,
    border = BorderStroke(1.dp, onCard.copy(alpha = 0.20f))
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .background(
          Brush.linearGradient(
            colors = listOf(brandColor, deeperColor)
          )
        )
        .padding(18.dp)
    ) {
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
      ) {
        // Fila superior: Banco + chip/ícono + CAT
        Row(
          modifier = Modifier.fillMaxWidth(),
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
                .size(34.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(pillBg),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                imageVector = Icons.Default.CreditCard,
                contentDescription = "Tarjeta de crédito",
                tint = onCard,
                modifier = Modifier.size(19.dp)
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = account.bankName.trim().ifEmpty { "Tarjeta de Crédito" },
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = onCardMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
              Text(
                text = account.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = onCard,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
          }

          if ((account.apr ?: 0.0) > 0.0) {
            Surface(
              shape = RoundedCornerShape(8.dp),
              color = pillBg
            ) {
              Text(
                text = "CAT ${account.apr}%",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = onCard,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
              )
            }
          }
        }

        // Auditoría de producción (Bloque 3.2): Estado de cuenta actual vs Próximo estado de cuenta
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
          if (summary.paymentNoInterestCents > 0L) {
            val dueDaysLeft = if (summary.currentPaymentDueDateIso.isNotBlank()) {
              FinancialEngine.daysUntil(summary.currentPaymentDueDateIso)
            } else 0
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                Text(
                  text = "Pago para no generar intereses",
                  fontSize = 11.sp,
                  fontWeight = FontWeight.SemiBold,
                  color = onCardMuted
                )
                if (dueDaysLeft < 0) {
                  val dueShort = FinancialEngine.formatShortDayMonth(summary.currentPaymentDueDateIso)
                    .ifBlank { summary.currentPaymentDueDateIso }
                  Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = RoseAccent.copy(alpha = 0.25f),
                    border = BorderStroke(1.dp, RoseAccent.copy(alpha = 0.7f))
                  ) {
                    Text(
                      text = "Atrasado ($dueShort)",
                      fontSize = 10.sp,
                      fontWeight = FontWeight.Bold,
                      color = onCard,
                      modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                  }
                }
              }
              Text(
                text = FinancialEngine.money(noInterestPesos),
                fontSize = 25.sp,
                fontWeight = FontWeight.ExtraBold,
                color = onCard,
                modifier = Modifier.testTag("credit_no_interest_payment_${account.id}")
              )
              Text(
                text = "Corte ${FinancialEngine.money(billedRevolvingPesos)} + Meses ${FinancialEngine.money(msiPeriodPesos)}",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = onCardMuted,
                modifier = Modifier.testTag("credit_no_interest_breakdown_${account.id}")
              )
            }
          } else {
            // Corte actual en $0.00 -> destaca "Corte al corriente" y el próximo estado de cuenta
            Surface(
              shape = RoundedCornerShape(8.dp),
              color = EmeraldAccent.copy(alpha = 0.24f),
              border = BorderStroke(1.dp, EmeraldAccent.copy(alpha = 0.55f))
            ) {
              Text(
                text = "Corte al corriente (${FinancialEngine.money(0.0)})",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = onCard,
                modifier = Modifier
                  .padding(horizontal = 8.dp, vertical = 3.dp)
                  .testTag("credit_no_interest_payment_${account.id}")
              )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                text = "Próximo estado de cuenta (Corte $nextCutShort)",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = onCardMuted
              )
              Text(
                text = FinancialEngine.money(nextStatementPesos),
                fontSize = 25.sp,
                fontWeight = FontWeight.ExtraBold,
                color = onCard,
                modifier = Modifier.testTag("credit_next_statement_${account.id}")
              )
              Text(
                text = "Compras post-corte ${FinancialEngine.money(unbilledPesos)} + Meses ${FinancialEngine.money(nextCycleMsiPesos)}",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = onCardMuted,
                modifier = Modifier.testTag("credit_no_interest_breakdown_${account.id}")
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text(
              text = "Deuda total: ${FinancialEngine.money(occupiedPesos)}",
              fontSize = 12.sp,
              fontWeight = FontWeight.Bold,
              color = onCard,
              modifier = Modifier.testTag("credit_occupied_amount_${account.id}")
            )
            Text(
              text = "Saldo ${FinancialEngine.money(balancePesos)} + Meses ${FinancialEngine.money(msiPesos)}",
              fontSize = 11.sp,
              fontWeight = FontWeight.Medium,
              color = onCardMuted,
              modifier = Modifier.testTag("credit_msi_breakdown_${account.id}")
            )
          }
        }

        // Cuadrícula bancaria: Pago mínimo + Próximo corte / Compras post-corte
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(12.dp),
            color = pillBg
          ) {
            Column(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
              verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
              Text(
                text = "Pago mínimo",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = onCardMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
              Text(
                text = FinancialEngine.money(minPaymentPesos),
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                color = onCard,
                maxLines = 1,
                modifier = Modifier.testTag("credit_minimum_payment_${account.id}")
              )
            }
          }

          Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(12.dp),
            color = pillBg
          ) {
            Column(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
              verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
              if (summary.paymentNoInterestCents > 0L) {
                Text(
                  text = "Próximo corte ($nextCutShort)",
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Medium,
                  color = onCardMuted,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
                Text(
                  text = FinancialEngine.money(nextStatementPesos),
                  fontSize = 14.sp,
                  fontWeight = FontWeight.ExtraBold,
                  color = onCard,
                  maxLines = 1,
                  modifier = Modifier.testTag("credit_next_statement_${account.id}")
                )
                Text(
                  text = "Post-corte ${FinancialEngine.money(purchasesPesos)}",
                  fontSize = 10.sp,
                  fontWeight = FontWeight.Medium,
                  color = onCardMuted,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.testTag("credit_purchases_since_cutoff_${account.id}")
                )
              } else {
                Text(
                  text = "Compras post-corte",
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Medium,
                  color = onCardMuted,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
                Text(
                  text = FinancialEngine.money(purchasesPesos),
                  fontSize = 14.sp,
                  fontWeight = FontWeight.ExtraBold,
                  color = onCard,
                  maxLines = 1,
                  modifier = Modifier.testTag("credit_purchases_since_cutoff_${account.id}")
                )
              }
            }
          }
        }

        // Barra "Uso de línea" con ocupación real, Disponible y % topeado a 100%
        if (limitCents > 0L) {
          val barFillColor = when {
            displayPct > 75.0 -> Color(0xFFFFB4AB)
            displayPct > 40.0 -> Color(0xFFFDE68A)
            else -> onCard
          }
          Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Text(
                text = "Uso de línea: ${displayPct.roundToInt()}% • Disponible: ${FinancialEngine.money(availablePesos)}",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = onCard,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                  .weight(1f)
                  .testTag("credit_utilization_label_${account.id}")
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = "Límite: ${FinancialEngine.money0(limitPesos)}",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = onCardMuted
              )
            }
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .height(9.dp)
                .clip(RoundedCornerShape(50))
                .background(onCard.copy(alpha = 0.24f))
            ) {
              Box(
                modifier = Modifier
                  .fillMaxWidth((displayPct / 100.0).toFloat().coerceIn(0f, 1f))
                  .height(9.dp)
                  .clip(RoundedCornerShape(50))
                  .background(barFillColor)
              )
            }
          }
        }

        // Pie de tarjeta: Corte y Fecha límite de pago
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = pillBg
          ) {
            Text(
              text = "Corte: día ${account.cutoffDay ?: "--"}",
              fontSize = 11.sp,
              fontWeight = FontWeight.SemiBold,
              color = onCard,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
          }
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = pillBg
          ) {
            Text(
              text = "Fecha límite: ${FinancialEngine.creditDueRuleSummaryLabel(account)}",
              fontSize = 11.sp,
              fontWeight = FontWeight.SemiBold,
              color = onCard,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
          }
        }
      }
    }
  }
}

/**
 * Ronda 5A — Tarjeta visual de Débito / Efectivo a color completo (`account.color`) sin barra de crédito.
 */
@Composable
fun DebitCashCardVisual(
  account: AccountEntity,
  modifier: Modifier = Modifier
) {
  val brandColor = FinancialEngine.parseHexColor(account.color)
  val deeperColor = darkenColor(brandColor, 0.74f)
  val onCard = FinancialEngine.contentColorForBackground(brandColor)
  val onCardMuted = onCard.copy(alpha = 0.80f)
  val pillBg = onCard.copy(alpha = 0.16f)
  val isCash = account.type == "CASH"

  Surface(
    modifier = modifier
      .fillMaxWidth()
      .testTag("debit_carousel_card_${account.id}"),
    shape = RoundedCornerShape(20.dp),
    shadowElevation = 4.dp,
    border = BorderStroke(1.dp, onCard.copy(alpha = 0.18f))
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .background(
          Brush.linearGradient(
            colors = listOf(brandColor, deeperColor)
          )
        )
        .padding(18.dp)
    ) {
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
          ) {
            Box(
              modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(pillBg),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                imageVector = if (isCash) Icons.Default.AccountBalanceWallet else Icons.Default.AccountBalance,
                contentDescription = if (isCash) "Efectivo" else "Cuenta de débito",
                tint = onCard,
                modifier = Modifier.size(20.dp)
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = account.bankName.trim().ifEmpty {
                  if (isCash) "Efectivo en mano" else "Cuenta bancaria"
                },
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = onCardMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
              Text(
                text = account.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = onCard,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
          }

          Surface(
            shape = RoundedCornerShape(8.dp),
            color = pillBg
          ) {
            Text(
              text = if (isCash) "Efectivo" else "Débito",
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              color = onCard,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
          }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = "Saldo disponible",
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = onCardMuted
          )
          Text(
            text = FinancialEngine.money(account.balance),
            fontSize = 26.sp,
            fontWeight = FontWeight.ExtraBold,
            color = onCard
          )
        }
      }
    }
  }
}

/**
 * Ronda 5A — Tarjeta estilo "Tienda / Mall" para Crédito Departamental (`DEPARTMENTAL_CREDIT` / `CREDIT_DEPT`).
 * Estética diferenciada de tarjeta bancaria: encabezado de tienda con ícono de establecimiento,
 * crédito usado/disponible (o liquidado/original) y lista compacta de MSI activas con barra pagadas/total.
 */
@Composable
fun DepartmentalStoreCardVisual(
  account: AccountEntity,
  activeMsiObligations: List<ObligationEntity>,
  modifier: Modifier = Modifier
) {
  val brandColor = FinancialEngine.parseHexColor(account.color)
  val onBrand = FinancialEngine.contentColorForBackground(brandColor)
  val readableBrand = FinancialEngine.readableAccentColor(brandColor, false)

  val usedPesos = max(0.0, account.balance)
  val limitPesos = max(0.0, account.creditLimit ?: 0.0)
  val totalOriginalPesos = max(0.0, account.totalOriginal ?: 0.0)
  val msiList = activeMsiObligations.filter {
    !it.done && !it.isCutoffNotice && (it.totalInstallments ?: 0) > 0
  }

  FlujoAmoledCard(
    modifier = modifier
      .fillMaxWidth()
      .testTag("departmental_carousel_card_${account.id}"),
    cornerRadius = 20.dp,
    borderColor = readableBrand.copy(alpha = 0.65f),
    contentPadding = PaddingValues(0.dp)
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      // Marquesina superior estilo establecimiento / tienda departamental
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .background(
            Brush.horizontalGradient(
              colors = listOf(brandColor, darkenColor(brandColor, 0.80f))
            )
          )
          .padding(horizontal = 16.dp, vertical = 14.dp)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
          ) {
            Box(
              modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(onBrand.copy(alpha = 0.18f)),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                imageVector = Icons.Default.Storefront,
                contentDescription = "Tienda departamental",
                tint = onBrand,
                modifier = Modifier.size(22.dp)
              )
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = account.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = onBrand,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
              val subtitle = buildString {
                val bank = account.bankName.trim()
                if (bank.isNotEmpty() && !bank.equals(account.name.trim(), ignoreCase = true)) {
                  append(bank)
                  append(" • ")
                }
                append("Crédito departamental")
              }
              Text(
                text = subtitle,
                fontSize = 11.sp,
                color = onBrand.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
          }

          Surface(
            shape = RoundedCornerShape(8.dp),
            color = onBrand.copy(alpha = 0.18f)
          ) {
            Text(
              text = "TIENDA",
              fontSize = 10.sp,
              fontWeight = FontWeight.ExtraBold,
              letterSpacing = 0.8.sp,
              color = onBrand,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
            )
          }
        }
      }

      // Cuerpo con métricas de crédito usado/disponible + MSI activas compactas
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(12.dp),
            color = RoseAccent.copy(alpha = 0.12f)
          ) {
            Column(modifier = Modifier.padding(10.dp)) {
              Text(
                text = "Crédito usado",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
              Text(
                text = FinancialEngine.money(usedPesos),
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (usedPesos > 0.0) RoseAccent else EmeraldAccent
              )
            }
          }

          if (limitPesos > 0.0) {
            val avail = max(0.0, limitPesos - usedPesos)
            Surface(
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(12.dp),
              color = EmeraldAccent.copy(alpha = 0.12f)
            ) {
              Column(modifier = Modifier.padding(10.dp)) {
                Text(
                  text = "Disponible",
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                  text = FinancialEngine.money(avail),
                  fontSize = 16.sp,
                  fontWeight = FontWeight.ExtraBold,
                  color = EmeraldAccent
                )
              }
            }
          } else if (totalOriginalPesos > 0.0) {
            val paidAmt = max(0.0, totalOriginalPesos - usedPesos)
            val paidPct = min(100.0, max(0.0, (paidAmt / totalOriginalPesos) * 100.0))
            Surface(
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(12.dp),
              color = EmeraldAccent.copy(alpha = 0.12f)
            ) {
              Column(modifier = Modifier.padding(10.dp)) {
                Text(
                  text = "Liquidado (${paidPct.roundToInt()}%)",
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                  text = FinancialEngine.money(paidAmt),
                  fontSize = 16.sp,
                  fontWeight = FontWeight.ExtraBold,
                  color = EmeraldAccent
                )
              }
            }
          }
        }

        if (limitPesos > 0.0) {
          val usedPct = min(100.0, max(0.0, (usedPesos / limitPesos) * 100.0))
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Text(
                text = "Uso en tienda: ${usedPct.roundToInt()}%",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
              Text(
                text = "Límite: ${FinancialEngine.money0(limitPesos)}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            FlujoProgressBar(
              progress = (usedPct / 100.0).toFloat(),
              color = brandColor,
              height = 8.dp
            )
          }
        } else if (totalOriginalPesos > 0.0) {
          val paidAmt = max(0.0, totalOriginalPesos - usedPesos)
          val paidPct = min(100.0, max(0.0, (paidAmt / totalOriginalPesos) * 100.0))
          FlujoProgressBar(
            progress = (paidPct / 100.0).toFloat(),
            color = EmeraldAccent,
            height = 8.dp
          )
        }

        // Lista compacta de MSI activas en la tienda con progreso (pagadas/total)
        if (msiList.isNotEmpty()) {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Text(
                text = "Compras a MSI activas (${msiList.size})",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = readableBrand
              )
              msiList.take(3).forEach { ob ->
                val totalInst = ob.totalInstallments ?: 1
                val paidInst = max(0, ob.paidInstallments ?: 0)
                val progress = min(1f, max(0f, paidInst.toFloat() / totalInst.toFloat()))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Text(
                      text = ob.title,
                      fontSize = 11.5.sp,
                      fontWeight = FontWeight.SemiBold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                      text = "$paidInst/$totalInst • ${FinancialEngine.money0(ob.amount)}/mes",
                      fontSize = 11.sp,
                      fontWeight = FontWeight.Bold,
                      color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                  }
                  FlujoProgressBar(
                    progress = progress,
                    color = brandColor,
                    height = 5.dp
                  )
                }
              }
              if (msiList.size > 3) {
                Text(
                  text = "+${msiList.size - 3} compras MSI más en el detalle inferior",
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }
          }
        } else {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
          ) {
            Text(
              text = "Día de pago: ${account.paymentDueDay ?: "--"}",
              fontSize = 11.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if ((account.monthlyPayment ?: 0.0) > 0.0) {
              Text(
                text = "Cuota: ${FinancialEngine.money0(account.monthlyPayment ?: 0.0)}/mes",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = readableBrand
              )
            }
          }
        }
      }
    }
  }
}

/**
 * Ronda 5A — Tarjeta visual para Préstamos (`LOAN`) en su carrusel.
 */
@Composable
fun LoanCardVisual(
  account: AccountEntity,
  modifier: Modifier = Modifier
) {
  val brandColor = FinancialEngine.parseHexColor(account.color)
  val onBrand = FinancialEngine.contentColorForBackground(brandColor)
  val readableBrand = FinancialEngine.readableAccentColor(brandColor, false)
  val debtPesos = max(0.0, account.balance)
  val origPesos = max(0.0, account.totalOriginal ?: 0.0)

  FlujoAmoledCard(
    modifier = modifier
      .fillMaxWidth()
      .testTag("loan_carousel_card_${account.id}"),
    cornerRadius = 20.dp,
    borderColor = readableBrand.copy(alpha = 0.55f),
    contentPadding = PaddingValues(16.dp)
  ) {
    Column(
      modifier = Modifier.fillMaxWidth(),
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          modifier = Modifier.weight(1f)
        ) {
          Box(
            modifier = Modifier
              .size(38.dp)
              .clip(RoundedCornerShape(10.dp))
              .background(brandColor),
            contentAlignment = Alignment.Center
          ) {
            Icon(
              imageVector = Icons.Default.Payments,
              contentDescription = "Préstamo",
              tint = onBrand,
              modifier = Modifier.size(20.dp)
            )
          }
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = account.name,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.ExtraBold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            Text(
              text = account.bankName.trim().ifEmpty { "Préstamo personal" },
              fontSize = 11.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
        }
        Column(horizontalAlignment = Alignment.End) {
          Text(
            text = "Saldo pendiente",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
          Text(
            text = FinancialEngine.money(debtPesos),
            fontSize = 17.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (debtPesos > 0.0) RoseAccent else EmeraldAccent
          )
        }
      }

      if (origPesos > 0.0) {
        val paidAmt = max(0.0, origPesos - debtPesos)
        val paidPct = min(100.0, max(0.0, (paidAmt / origPesos) * 100.0))
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
          ) {
            Text(
              text = "Liquidado: ${paidPct.roundToInt()}% (${FinancialEngine.money0(paidAmt)})",
              fontSize = 11.sp,
              fontWeight = FontWeight.SemiBold,
              color = EmeraldAccent
            )
            Text(
              text = "Original: ${FinancialEngine.money0(origPesos)}",
              fontSize = 11.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
          FlujoProgressBar(
            progress = (paidPct / 100.0).toFloat(),
            color = EmeraldAccent,
            height = 9.dp
          )
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text(
          text = "Cuota: ${FinancialEngine.money0(account.monthlyPayment ?: 0.0)} • Pago día ${account.paymentDueDay ?: "--"}",
          fontSize = 11.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!account.endDate.isNullOrBlank()) {
          Text(
            text = "Fin est.: ${account.endDate}",
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = AmberAccent
          )
        }
      }
    }
  }
}

/**
 * Ronda 5A — Historial de movimientos de la cuenta seleccionada (`dao.getMovementsForAccount`)
 * con filtro "Todo" + navegación ‹ Mes › + selector de año y total del periodo filtrado.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountMovementHistorySection(
  account: AccountEntity,
  movementsRevisionKey: Int,
  loadAccountMovements: suspend (String) -> List<MovementEntity>,
  modifier: Modifier = Modifier
) {
  val today = remember { LocalDate.now() }
  var showAll by rememberSaveable(account.id) { mutableStateOf(false) }
  var selectedYear by rememberSaveable(account.id) { mutableIntStateOf(today.year) }
  var selectedMonth by rememberSaveable(account.id) { mutableIntStateOf(today.monthValue) } // 1..12
  var yearMenuExpanded by remember { mutableStateOf(false) }
  var expandedList by remember(account.id, showAll, selectedYear, selectedMonth) { mutableStateOf(false) }

  var accountMovements by remember(account.id) { mutableStateOf<List<MovementEntity>>(emptyList()) }
  var isLoading by remember(account.id) { mutableStateOf(true) }

  LaunchedEffect(account.id, movementsRevisionKey) {
    isLoading = true
    accountMovements = loadAccountMovements(account.id)
    isLoading = false
  }

  val availableYears = remember(accountMovements, today.year, selectedYear) {
    val years = accountMovements
      .mapNotNull { it.date.take(4).toIntOrNull() }
      .toMutableSet()
    years.add(today.year)
    years.add(selectedYear)
    years.sortedDescending()
  }

  val targetYm = remember(selectedYear, selectedMonth) {
    "%04d-%02d".format(Locale.US, selectedYear, selectedMonth)
  }

  val filteredMovements = remember(accountMovements, showAll, targetYm) {
    if (showAll) {
      accountMovements
    } else {
      accountMovements.filter { it.date.startsWith(targetYm) }
    }
  }

  // Total del periodo filtrado (en centavos exactos)
  val periodSummary = remember(filteredMovements, account.id) {
    var inflowCents = 0L
    var outflowCents = 0L
    for (mov in filteredMovements) {
      when (mov.type) {
        "INCOME", "CREDIT_PAYMENT" -> {
          // Para cuenta origen en CREDIT_PAYMENT es salida; para cuenta destino (tarjeta) es abono
          if (mov.type == "CREDIT_PAYMENT") {
            if (mov.toAccountId == account.id) inflowCents += mov.amountCents
            else outflowCents += mov.amountCents
          } else {
            inflowCents += mov.amountCents
          }
        }
        "TRANSFER" -> {
          if (mov.toAccountId == account.id) inflowCents += mov.amountCents
          else outflowCents += mov.amountCents
        }
        "ADJUST" -> {
          if (mov.amountCents >= 0L) inflowCents += mov.amountCents
          else outflowCents += -mov.amountCents
        }
        else -> {
          outflowCents += mov.amountCents
        }
      }
    }
    Triple(inflowCents, outflowCents, inflowCents - outflowCents)
  }

  val (inflowCents, outflowCents, netCents) = periodSummary
  val periodLabel = if (showAll) {
    "Todo el historial"
  } else {
    "${SPANISH_MONTH_NAMES[(selectedMonth - 1).coerceIn(0, 11)]} $selectedYear"
  }

  Surface(
    modifier = modifier
      .fillMaxWidth()
      .animateContentSize()
      .testTag("account_history_section_${account.id}"),
    shape = RoundedCornerShape(14.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      // Cabecera de historial
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          Icon(
            imageVector = Icons.Default.History,
            contentDescription = null,
            tint = BluePrimaryDark,
            modifier = Modifier.size(16.dp)
          )
          Text(
            text = "Historial de movimientos (${filteredMovements.size})",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
          )
        }

        // Chip "Todo"
        Surface(
          shape = RoundedCornerShape(50),
          color = if (showAll) BluePrimaryDark else MaterialTheme.colorScheme.surface,
          border = BorderStroke(
            1.dp,
            if (showAll) BluePrimaryDark else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
          ),
          modifier = Modifier
            .heightIn(min = 34.dp)
            .clip(RoundedCornerShape(50))
            .clickable { showAll = !showAll }
            .testTag("history_filter_all_${account.id}")
        ) {
          Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
          ) {
            Text(
              text = "Todo",
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              color = if (showAll) Color.White else MaterialTheme.colorScheme.onSurface
            )
          }
        }
      }

      // Controles ‹ Mes › + Selector de Año
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
          IconButton(
            onClick = {
              showAll = false
              if (selectedMonth == 1) {
                selectedMonth = 12
                selectedYear -= 1
              } else {
                selectedMonth -= 1
              }
            },
            modifier = Modifier
              .size(40.dp)
              .testTag("history_prev_month_${account.id}")
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
              contentDescription = "Mes anterior"
            )
          }

          Surface(
            shape = RoundedCornerShape(10.dp),
            color = if (!showAll) BluePrimaryDark.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
            modifier = Modifier
              .clip(RoundedCornerShape(10.dp))
              .clickable { showAll = false }
          ) {
            Text(
              text = SPANISH_MONTH_NAMES[(selectedMonth - 1).coerceIn(0, 11)],
              fontSize = 12.sp,
              fontWeight = FontWeight.Bold,
              color = if (!showAll) BluePrimaryDark else MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
          }

          IconButton(
            onClick = {
              showAll = false
              if (selectedMonth == 12) {
                selectedMonth = 1
                selectedYear += 1
              } else {
                selectedMonth += 1
              }
            },
            modifier = Modifier
              .size(40.dp)
              .testTag("history_next_month_${account.id}")
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
              contentDescription = "Mes siguiente"
            )
          }
        }

        // Selector de Año
        Box {
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
            modifier = Modifier
              .heightIn(min = 36.dp)
              .clip(RoundedCornerShape(10.dp))
              .clickable { yearMenuExpanded = true }
              .testTag("history_year_selector_${account.id}")
          ) {
            Row(
              modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
              Text(
                text = "$selectedYear",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
              )
              Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = "Seleccionar año",
                modifier = Modifier.size(18.dp)
              )
            }
          }
          DropdownMenu(
            expanded = yearMenuExpanded,
            onDismissRequest = { yearMenuExpanded = false }
          ) {
            availableYears.forEach { yr ->
              DropdownMenuItem(
                text = {
                  Text(
                    text = "$yr",
                    fontWeight = if (yr == selectedYear) FontWeight.ExtraBold else FontWeight.Normal
                  )
                },
                onClick = {
                  selectedYear = yr
                  showAll = false
                  yearMenuExpanded = false
                }
              )
            }
          }
        }
      }

      // Resumen total del periodo filtrado
      Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Total del periodo • $periodLabel",
              fontSize = 11.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(10.dp),
              verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
              if (inflowCents > 0L) {
                Text(
                  text = "+${FinancialEngine.money(inflowCents / 100.0)}",
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold,
                  color = EmeraldAccent
                )
              }
              if (outflowCents > 0L) {
                Text(
                  text = "-${FinancialEngine.money(outflowCents / 100.0)}",
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold,
                  color = RoseAccent
                )
              }
              if (inflowCents == 0L && outflowCents == 0L) {
                Text(
                  text = "$0.00",
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }
          }
          Text(
            text = (if (netCents >= 0L) "+" else "-") + FinancialEngine.money(kotlin.math.abs(netCents) / 100.0),
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (netCents >= 0L) EmeraldAccent else RoseAccent,
            modifier = Modifier.testTag("history_period_total_${account.id}")
          )
        }
      }

      // Lista de movimientos
      if (isLoading) {
        Text(
          text = "Cargando movimientos...",
          fontSize = 11.5.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      } else if (filteredMovements.isEmpty()) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Icon(
            imageVector = Icons.Default.ReceiptLong,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
          )
          Text(
            text = "Sin movimientos registrados en $periodLabel.",
            fontSize = 11.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      } else {
        val visibleItems = if (expandedList) filteredMovements else filteredMovements.take(6)
        visibleItems.forEachIndexed { idx, mov ->
          if (idx > 0) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
          }
          val isPositiveForAccount = when (mov.type) {
            "INCOME" -> true
            "CREDIT_PAYMENT", "TRANSFER" -> mov.toAccountId == account.id
            "ADJUST" -> mov.amountCents >= 0L
            else -> false
          }
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(
              modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
            ) {
              Text(
                text = mov.title.ifBlank { mov.category },
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
              Text(
                text = "${mov.date} • ${mov.category} • ${FinancialEngine.movementTypeLabel(mov.type)}",
                fontSize = 10.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
            Text(
              text = (if (isPositiveForAccount) "+" else "-") +
                FinancialEngine.money(kotlin.math.abs(mov.amountCents) / 100.0),
              fontSize = 12.sp,
              fontWeight = FontWeight.Bold,
              color = if (isPositiveForAccount) EmeraldAccent else RoseAccent
            )
          }
        }
        if (filteredMovements.size > 6) {
          TextButton(
            onClick = { expandedList = !expandedList },
            modifier = Modifier.align(Alignment.CenterHorizontally)
          ) {
            Text(
              text = if (expandedList) "Mostrar menos" else "Ver todos (${filteredMovements.size})",
              fontSize = 12.sp,
              fontWeight = FontWeight.Bold
            )
          }
        }
      }
    }
  }
}
