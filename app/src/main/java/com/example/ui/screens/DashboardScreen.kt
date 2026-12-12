package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.local.AccountEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.domain.AppScreen
import com.example.domain.ChartScaleFormatter
import com.example.domain.FinancialEngine
import com.example.domain.HomePrivacyAndSummaryFormatter
import com.example.ui.components.FlujoAmoledCard
import com.example.ui.components.IconMapper
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import com.example.ui.theme.VioletAccent
import com.example.viewmodel.FlujoUiState
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun DashboardScreen(
  state: FlujoUiState,
  onNavigate: (AppScreen) -> Unit,
  onOpenNewAccount: () -> Unit,
  onOpenNewMovement: () -> Unit,
  onEditMovement: (MovementEntity) -> Unit = {},
  onLoadDemo: () -> Unit,
  onConfirmObligation: (ObligationEntity) -> Unit,
  onPayDebtAccount: (AccountEntity) -> Unit,
  onToggleHideAmountsOnHome: () -> Unit = {}
) {
  val m = state.metrics
  val accMap = remember(state.accounts) { state.accounts.associateBy { it.id } }

  if (state.isDbLoading) {
    Box(
      modifier = Modifier
        .fillMaxSize()
        .testTag("dashboard_db_loading"),
      contentAlignment = Alignment.Center
    ) {
      CircularProgressIndicator()
    }
    return
  }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp)
  ) {
    item { Spacer(modifier = Modifier.height(4.dp)) }

    // 1. Welcome Banner if database is empty (only after initial Room load finishes)
    if (!state.isDbLoading && state.accounts.isEmpty() && state.movements.isEmpty()) {
      item {
        FlujoAmoledCard(
          borderColor = BluePrimaryDark.copy(alpha = 0.6f),
          cornerRadius = 18.dp,
          contentPadding = PaddingValues(18.dp)
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = BluePrimaryDark)
              Text(
                text = stringResource(R.string.dashboard_welcome_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
              )
            }
            Text(
              text = stringResource(R.string.dashboard_welcome_subtitle),
              fontSize = 13.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              Button(
                onClick = onOpenNewAccount,
                modifier = Modifier.weight(1f).testTag("welcome_new_account_btn")
              ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.dashboard_create_first_account), fontSize = 12.sp)
              }
              OutlinedButton(
                onClick = onLoadDemo,
                modifier = Modifier.weight(1f).testTag("welcome_load_demo_btn")
              ) {
                Text(stringResource(R.string.dashboard_load_demo), fontSize = 12.sp)
              }
            }
          }
        }
      }
    }

    // 2. 4 KPI Cards (Adaptive 4-column on medium/expanded, 2x2 Grid on compact + HealthGauge)
    item {
      Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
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
            Text(
              text = "Resumen financiero",
              fontSize = 13.sp,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (state.hideAmountsOnHome) {
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
              ) {
                Text(
                  text = "Montos ocultos",
                  fontSize = 10.sp,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
              }
            }
          }
          IconButton(
            onClick = onToggleHideAmountsOnHome,
            modifier = Modifier
              .size(48.dp)
              .testTag("dashboard_hide_amounts_eye_btn")
          ) {
            Icon(
              imageVector = if (state.hideAmountsOnHome) Icons.Default.VisibilityOff else Icons.Default.Visibility,
              contentDescription = if (state.hideAmountsOnHome) {
                "Mostrar cantidades en Inicio"
              } else {
                "Ocultar cantidades en Inicio"
              },
              tint = if (state.hideAmountsOnHome) {
                MaterialTheme.colorScheme.primary
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              }
            )
          }
        }

        val hidden = state.hideAmountsOnHome
        val liquidValue = HomePrivacyAndSummaryFormatter.formatHomeAmount(m.liquid, hidden, includeDecimals = true)
        val liquidSub = "Proy. 14d: ${HomePrivacyAndSummaryFormatter.formatHomeAmount(m.projectedEOM, hidden, includeDecimals = false)}"
        val debtValue = HomePrivacyAndSummaryFormatter.formatHomeAmount(m.debt, hidden, includeDecimals = true)
        val debtSub = if (hidden) {
          "TDC ${HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT} • Uso ••%"
        } else {
          "TDC ${FinancialEngine.money0(m.debtCards)} • Uso ${m.displayUtilization.roundToInt()}%"
        }
        val netMonth = m.incM - m.expM
        val flowValue = HomePrivacyAndSummaryFormatter.formatHomeAmount(netMonth, hidden, includeDecimals = true)
        val flowSub = if (hidden) {
          "${HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT} / ${HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT}"
        } else {
          "+${FinancialEngine.money0(m.incM)} / -${FinancialEngine.money0(m.expM)}"
        }
        val patrimonyText = "Patrimonio ${HomePrivacyAndSummaryFormatter.formatHomeAmount(m.netWorth, hidden, includeDecimals = false)}"

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
          val isWideKpi = maxWidth >= 600.dp
          if (isWideKpi) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
              KpiCard(
                modifier = Modifier.weight(1f),
                title = "LIQUIDEZ HOY",
                value = liquidValue,
                subtitle = liquidSub,
                accentColor = EmeraldAccent,
                icon = Icons.Default.AccountBalanceWallet,
                valueTestTag = "dashboard_kpi_liquid_value"
              )
              KpiCard(
                modifier = Modifier.weight(1f),
                title = "DEUDA TOTAL",
                value = debtValue,
                subtitle = debtSub,
                accentColor = RoseAccent,
                icon = Icons.Default.CreditCard,
                valueTestTag = "dashboard_kpi_debt_value"
              )
              KpiCard(
                modifier = Modifier.weight(1f),
                title = "FLUJO DEL MES",
                value = flowValue,
                subtitle = flowSub,
                accentColor = if (netMonth >= 0) BluePrimaryDark else AmberAccent,
                icon = Icons.Default.TrendingUp,
                valueTestTag = "dashboard_kpi_flow_value"
              )
              FlujoAmoledCard(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(12.dp)
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = "SALUD FINANCIERA",
                      fontSize = 11.sp,
                      fontWeight = FontWeight.Bold,
                      color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                      text = "${m.score}/100",
                      fontSize = 18.sp,
                      fontWeight = FontWeight.ExtraBold,
                      color = when {
                        m.score >= 75 -> EmeraldAccent
                        m.score >= 50 -> AmberAccent
                        else -> RoseAccent
                      }
                    )
                    Text(
                      text = patrimonyText,
                      fontSize = 11.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                      modifier = Modifier.testTag("dashboard_kpi_patrimony_label")
                    )
                  }
                  HealthGauge(score = m.score, modifier = Modifier.size(52.dp))
                }
              }
            }
          } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
              ) {
                // KPI 1: Liquidez disponible hoy
                KpiCard(
                  modifier = Modifier.weight(1f),
                  title = "LIQUIDEZ HOY",
                  value = liquidValue,
                  subtitle = liquidSub,
                  accentColor = EmeraldAccent,
                  icon = Icons.Default.AccountBalanceWallet,
                  valueTestTag = "dashboard_kpi_liquid_value"
                )
                // KPI 2: Deuda total
                KpiCard(
                  modifier = Modifier.weight(1f),
                  title = "DEUDA TOTAL",
                  value = debtValue,
                  subtitle = debtSub,
                  accentColor = RoseAccent,
                  icon = Icons.Default.CreditCard,
                  valueTestTag = "dashboard_kpi_debt_value"
                )
              }
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
              ) {
                // KPI 3: Flujo del mes
                KpiCard(
                  modifier = Modifier.weight(1f),
                  title = "FLUJO DEL MES",
                  value = flowValue,
                  subtitle = flowSub,
                  accentColor = if (netMonth >= 0) BluePrimaryDark else AmberAccent,
                  icon = Icons.Default.TrendingUp,
                  valueTestTag = "dashboard_kpi_flow_value"
                )
                // KPI 4: Salud Financiera con HealthGauge
                FlujoAmoledCard(
                  modifier = Modifier.weight(1f),
                  contentPadding = PaddingValues(12.dp)
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                  ) {
                    Column(modifier = Modifier.weight(1f)) {
                      Text(
                        text = "SALUD FINANCIERA",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                      )
                      Spacer(modifier = Modifier.height(4.dp))
                      Text(
                        text = "${m.score}/100",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = when {
                          m.score >= 75 -> EmeraldAccent
                          m.score >= 50 -> AmberAccent
                          else -> RoseAccent
                        }
                      )
                      Text(
                        text = patrimonyText,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("dashboard_kpi_patrimony_label")
                      )
                    }
                    HealthGauge(score = m.score, modifier = Modifier.size(52.dp))
                  }
                }
              }
            }
          }
        }
      }
    }

    // 3. Consejos para ti (Smart Financial Engine)
    item {
      FlujoAmoledCard(
        title = "Consejos inteligentes para ti"
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          state.advice.take(3).forEach { tip ->
            val toneColor = when (tip.level) {
              "danger" -> RoseAccent
              "warn" -> AmberAccent
              "good" -> EmeraldAccent
              else -> BluePrimaryDark
            }
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = toneColor.copy(alpha = 0.1f),
              border = BorderStroke(1.dp, toneColor.copy(alpha = 0.35f))
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
              ) {
                Icon(
                  imageVector = when (tip.level) {
                    "danger", "warn" -> Icons.Default.Warning
                    "good" -> Icons.Default.CheckCircle
                    else -> Icons.Default.Info
                  },
                  contentDescription = "Indicador del consejo: ${tip.title}",
                  tint = toneColor,
                  modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text(tip.title, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = toneColor)
                  Text(tip.body, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (tip.ctaScreen != null && tip.ctaText != null) {
                  TextButton(onClick = { onNavigate(tip.ctaScreen) }) {
                    Text(tip.ctaText, fontSize = 11.sp, color = toneColor, fontWeight = FontWeight.Bold)
                  }
                }
              }
            }
          }
        }
      }
    }

    // 4. Próximos 14 días (Confirmar en 1 toque / Pagar tarjeta)
    item {
      FlujoAmoledCard(
        title = "Próximos 14 días",
        headerTrailing = {
          TextButton(onClick = { onNavigate(AppScreen.OBLIGATIONS) }) {
            Text("Ver todos", fontSize = 12.sp)
          }
        }
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          if (m.overdue.isNotEmpty()) {
            Surface(
              shape = RoundedCornerShape(10.dp),
              color = RoseAccent.copy(alpha = 0.14f),
              border = BorderStroke(1.dp, RoseAccent.copy(alpha = 0.7f)),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("dashboard_overdue_banner")
            ) {
              Text(
                text = "Tienes ${m.overdue.size} pago(s) vencido(s) por confirmar",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = RoseAccent,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
              )
            }
          }
          val visibleUpcoming = remember(m.overdue, m.next14) {
            (m.overdue + m.next14.filter { it.days >= 0 }.take(5)).distinctBy { it.obligation.id }
          }
          if (visibleUpcoming.isEmpty()) {
            Text(
              text = "No tienes pagos ni ingresos pendientes para los próximos 14 días.",
              fontSize = 12.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          } else {
            visibleUpcoming.forEach { item ->
              val ob = item.obligation
              val linkedAcc = ob.linkedAccountId?.let { accMap[it] }
              val shortDue = FinancialEngine.formatShortDayMonth(item.due).ifBlank { item.due }
              val daysLabel = when {
                item.days < 0 -> "Vencido el $shortDue • Atrasado (${-item.days}d)"
                item.days == 0 -> "Vence hoy ($shortDue)"
                else -> "En ${item.days} días (${item.due})"
              }
              val badgeColor = when {
                item.days < 0 -> RoseAccent
                item.days <= 3 -> AmberAccent
                else -> MaterialTheme.colorScheme.onSurfaceVariant
              }

              Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (item.days < 0) RoseAccent.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                border = BorderStroke(1.dp, if (item.days < 0) RoseAccent.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outline)
              ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(ob.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(
                      text = daysLabel,
                      fontSize = 11.sp,
                      fontWeight = if (item.days < 0) FontWeight.Bold else FontWeight.Normal,
                      color = badgeColor
                    )
                    if (ob.isCutoffNotice && linkedAcc != null) {
                      Text(
                        text = "Solo aviso informativo • Día límite pago: ${linkedAcc.paymentDueDay ?: "-"}",
                        fontSize = 11.sp,
                        color = AmberAccent,
                        fontWeight = FontWeight.Medium
                      )
                    } else if (linkedAcc != null) {
                      Text(
                        text = "Vinculado: ${linkedAcc.name}",
                        fontSize = 11.sp,
                        color = BluePrimaryDark,
                        fontWeight = FontWeight.Medium
                      )
                    }
                  }
                  if (ob.isCutoffNotice) {
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                      Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = AmberAccent.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.55f)),
                        modifier = Modifier.testTag("dashboard_cutoff_badge_${ob.id}")
                      ) {
                        Text(
                          text = "Aviso de corte",
                          fontSize = 11.sp,
                          fontWeight = FontWeight.Bold,
                          color = AmberAccent,
                          modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                      }
                      OutlinedButton(
                        onClick = { onNavigate(AppScreen.ACCOUNTS) },
                        modifier = Modifier.height(34.dp).testTag("dashboard_view_card_${ob.id}"),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                      ) {
                        Text("Ver tarjeta", fontSize = 11.sp)
                      }
                    }
                  } else {
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                      Text(
                        text = (if (ob.type == "INCOME") "+" else "-") + FinancialEngine.money(ob.amount),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = if (ob.type == "INCOME") EmeraldAccent else MaterialTheme.colorScheme.onSurface
                      )
                      Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (linkedAcc != null && linkedAcc.type == "CREDIT") {
                          Button(
                            onClick = { onPayDebtAccount(linkedAcc) },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = Color.White),
                            modifier = Modifier
                              .height(32.dp)
                              .testTag("dashboard_pay_card_${ob.id}"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                          ) {
                            Text("Pagar tarjeta", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                          }
                        } else {
                          if (linkedAcc != null && linkedAcc.isDebtType) {
                            OutlinedButton(
                              onClick = { onPayDebtAccount(linkedAcc) },
                              modifier = Modifier
                                .height(30.dp)
                                .testTag("dashboard_abonar_debt_${ob.id}"),
                              contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                              Text("Abonar", fontSize = 11.sp)
                            }
                          }
                          Button(
                            onClick = { onConfirmObligation(ob) },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = Color.White),
                            modifier = Modifier
                              .height(30.dp)
                              .testTag("dashboard_confirm_obligation_${ob.id}"),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                          ) {
                            Text("Confirmar", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                          }
                        }
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }
    }

    // 5. ¿En qué gastas este mes? (Donut Chart en Canvas)
    item {
      FlujoAmoledCard(
        title = "¿En qué gastas este mes?"
      ) {
        val totalExp = m.byCat.sumOf { it.second }
        if (m.byCat.isEmpty() || totalExp <= 0.0) {
          Text(
            text = "Sin gastos registrados este mes.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        } else {
          val palette = listOf(BluePrimaryDark, EmeraldAccent, AmberAccent, RoseAccent, VioletAccent, CyanAccent)
          val topSlices = remember(m.byCat) {
            if (m.byCat.size <= 6) {
              m.byCat
            } else {
              val first5 = m.byCat.take(5)
              val othersSum = m.byCat.drop(5).sumOf { it.second }
              first5 + ("Otros" to othersSum)
            }
          }
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
              Canvas(modifier = Modifier.size(110.dp)) {
                val strokeWidth = 22.dp.toPx()
                var startAngle = -90f
                topSlices.forEachIndexed { idx, (_, amt) ->
                  val sweep = ((amt / totalExp) * 360.0).toFloat()
                  drawArc(
                    color = palette[idx % palette.size],
                    startAngle = startAngle,
                    sweepAngle = max(2f, sweep - 2f),
                    useCenter = false,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                  )
                  startAngle += sweep
                }
              }
              Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                topSlices.forEachIndexed { idx, (cat, amt) ->
                  val pct = ((amt / totalExp) * 100.0).roundToInt().coerceIn(0, 100)
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                      Box(
                        modifier = Modifier
                          .size(10.dp)
                          .clip(CircleShape)
                          .background(palette[idx % palette.size])
                      )
                      Text(cat, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("${FinancialEngine.money0(amt)} ($pct%)", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                  }
                }
              }
            }
            Text(
              text = "Incluye gastos ordinarios y abonos a préstamos/departamentales. Pagos a TDC se muestran en flujo de deuda (${FinancialEngine.money(m.debtPaymentsM)}) sin duplicar gastos; transferencias (${FinancialEngine.money0(m.transferM)}) y ajustes (${FinancialEngine.money0(m.adjustM)}) van por separado.",
              fontSize = 11.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }
      }
    }

    // 6. Ingresos vs gastos (6 meses) Bar Chart
    item {
      FlujoAmoledCard(
        title = "Ingresos vs gastos (6 meses)",
        headerTrailing = {
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
              Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(EmeraldAccent))
              Text("Ingresos", fontSize = 11.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
              Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(RoseAccent))
              Text("Gastos", fontSize = 11.sp)
            }
          }
        }
      ) {
        val rawMaxVal = remember(m.months6) {
          m.months6.maxOfOrNull { max(it.inc, it.exp) } ?: 0.0
        }
        val yScale = remember(rawMaxVal) {
          ChartScaleFormatter.computeNiceYAxisScale(rawMaxVal)
        }
        val yLabels = remember(yScale) { yScale.formattedLabelsDescending() }
        val gridColor = MaterialTheme.colorScheme.outlineVariant
        val chartHeight = 148.dp

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
          ) {
            Column(
              modifier = Modifier
                .height(chartHeight)
                .padding(end = 8.dp)
                .testTag("dashboard_bar_y_axis"),
              verticalArrangement = Arrangement.SpaceBetween,
              horizontalAlignment = Alignment.End
            ) {
              yLabels.forEachIndexed { idx, label ->
                Text(
                  text = label,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Medium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  textAlign = TextAlign.End,
                  maxLines = 1,
                  softWrap = false,
                  modifier = Modifier.testTag("dashboard_bar_y_label_$idx")
                )
              }
            }

            Column(modifier = Modifier.weight(1f)) {
              Canvas(
                modifier = Modifier
                  .fillMaxWidth()
                  .height(chartHeight)
                  .testTag("dashboard_bar_chart_canvas")
              ) {
                val topInset = 7.dp.toPx()
                val bottomInset = 7.dp.toPx()
                val drawableHeight = (size.height - topInset - bottomInset).coerceAtLeast(1f)
                val baselineY = size.height - bottomInset
                val intervals = yScale.intervalCount
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

                for (step in 0..intervals) {
                  val ratio = step.toFloat() / intervals.toFloat()
                  val y = baselineY - ratio * drawableHeight
                  drawLine(
                    color = if (step == 0) gridColor else gridColor.copy(alpha = 0.7f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = if (step == 0) 1.5f else 1.2f,
                    pathEffect = if (step == 0) null else dashEffect
                  )
                }

                val scaleMax = yScale.maxAxisValue.coerceAtLeast(1.0)
                val count = m.months6.size.coerceAtLeast(1)
                val groupWidth = size.width / count
                val gapPx = 2.dp.toPx()
                val barWidth = (groupWidth * 0.28f).coerceIn(4.dp.toPx(), 24.dp.toPx())

                m.months6.forEachIndexed { idx, item ->
                  val centerX = groupWidth * idx + groupWidth / 2f
                  val incH = if (item.inc > 0.0) {
                    ((item.inc / scaleMax) * drawableHeight).toFloat().coerceIn(3.dp.toPx(), drawableHeight)
                  } else {
                    0f
                  }
                  val expH = if (item.exp > 0.0) {
                    ((item.exp / scaleMax) * drawableHeight).toFloat().coerceIn(3.dp.toPx(), drawableHeight)
                  } else {
                    0f
                  }

                  if (incH > 0f) {
                    drawRoundRect(
                      color = EmeraldAccent,
                      topLeft = Offset(centerX - barWidth - gapPx / 2f, baselineY - incH),
                      size = Size(barWidth, incH),
                      cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    )
                  }
                  if (expH > 0f) {
                    drawRoundRect(
                      color = RoseAccent,
                      topLeft = Offset(centerX + gapPx / 2f, baselineY - expH),
                      size = Size(barWidth, expH),
                      cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                    )
                  }
                }
              }

              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(top = 4.dp)
              ) {
                m.months6.forEach { item ->
                  Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center
                  ) {
                    Text(
                      text = item.label.uppercase(),
                      fontSize = 11.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      fontWeight = FontWeight.Medium,
                      maxLines = 1,
                      softWrap = false
                    )
                  }
                }
              }
            }
          }
        }
      }
    }

    // 7. Últimos 6 movimientos
    item {
      FlujoAmoledCard(
        title = "Últimos movimientos",
        headerTrailing = {
          TextButton(onClick = { onNavigate(AppScreen.MOVEMENTS) }) {
            Text("Ver historial", fontSize = 12.sp)
          }
        }
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          if (state.movements.isEmpty()) {
            Text(
              text = "Aún no hay movimientos registrados.",
              fontSize = 12.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          } else {
            state.movements.take(6).forEachIndexed { idx, mov ->
              if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
              val isPositive = mov.type == "INCOME" || (mov.type == "ADJUST" && mov.amount >= 0)
              val accName = accMap[mov.accountId]?.name ?: "Cuenta"
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .clickable { onEditMovement(mov) }
                  .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
              ) {
                Row(
                  verticalAlignment = Alignment.Top,
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                  modifier = Modifier.weight(1f)
                ) {
                  Box(
                    modifier = Modifier
                      .size(34.dp)
                      .clip(CircleShape)
                      .background(
                        if (isPositive) EmeraldAccent.copy(alpha = 0.15f)
                        else RoseAccent.copy(alpha = 0.15f)
                      ),
                    contentAlignment = Alignment.Center
                  ) {
                    Icon(
                      imageVector = if (isPositive) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                      contentDescription = IconMapper.movementTypeContentDescription(mov.type),
                      tint = if (isPositive) EmeraldAccent else RoseAccent,
                      modifier = Modifier.size(16.dp)
                    )
                  }
                  Column(modifier = Modifier.weight(1f)) {
                    Text(mov.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp)
                    Text("${mov.category} • $accName • ${mov.date}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  text = (if (isPositive) "+" else "-") + FinancialEngine.money(mov.amount),
                  fontWeight = FontWeight.Bold,
                  fontSize = 13.sp,
                  color = if (isPositive) EmeraldAccent else MaterialTheme.colorScheme.onSurface
                )
              }
            }
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(72.dp)) }
  }
}

@Composable
private fun KpiCard(
  modifier: Modifier = Modifier,
  title: String,
  value: String,
  subtitle: String,
  accentColor: Color,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  valueTestTag: String? = null
) {
  FlujoAmoledCard(
    modifier = modifier,
    contentPadding = PaddingValues(12.dp)
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text(
          text = title,
          fontSize = 11.sp,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Icon(icon, contentDescription = "Icono $title", tint = accentColor, modifier = Modifier.size(16.dp))
      }
      Text(
        text = value,
        fontSize = 17.sp,
        fontWeight = FontWeight.ExtraBold,
        color = accentColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = if (valueTestTag != null) Modifier.testTag(valueTestTag) else Modifier
      )
      Text(
        text = subtitle,
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
      )
    }
  }
}

@Composable
fun HealthGauge(
  score: Int,
  modifier: Modifier = Modifier
) {
  val animatedScore by animateFloatAsState(
    targetValue = score.toFloat(),
    animationSpec = tween(durationMillis = 800),
    label = "scoreGauge"
  )
  val gaugeColor = when {
    score >= 75 -> EmeraldAccent
    score >= 50 -> AmberAccent
    else -> RoseAccent
  }
  val trackColor = MaterialTheme.colorScheme.outline

  Canvas(modifier = modifier) {
    val stroke = 6.dp.toPx()
    drawArc(
      color = trackColor,
      startAngle = 135f,
      sweepAngle = 270f,
      useCenter = false,
      style = Stroke(width = stroke, cap = StrokeCap.Round)
    )
    drawArc(
      color = gaugeColor,
      startAngle = 135f,
      sweepAngle = (animatedScore / 100f) * 270f,
      useCenter = false,
      style = Stroke(width = stroke, cap = StrokeCap.Round)
    )
  }
}
