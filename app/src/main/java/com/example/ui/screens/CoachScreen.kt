package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EmojiObjects
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.AppScreen
import com.example.domain.FinancialEngine
import com.example.domain.Money
import com.example.ui.components.FlujoAmoledCard
import com.example.ui.components.FlujoProgressBar
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import com.example.ui.theme.VioletAccent
import com.example.viewmodel.FlujoUiState
import java.util.Locale
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

@Composable
fun CoachScreen(
  state: FlujoUiState,
  onNavigate: (AppScreen) -> Unit
) {
  val m = state.metrics
  // Fase 2 (Sección 4.4.4): Un solo puntaje oficial calculado en FinancialEngine;
  // los 5 pilares se leen directamente de m.scoreBreakdown y suman exactamente m.score.
  val sb = m.scoreBreakdown

  // Avalanche Debt Payoff Simulator State
  var extraPaymentInput by remember { mutableStateOf("1500") }
  val debtAccountsSorted = remember(m.activeAccounts) {
    m.activeAccounts
      .filter { it.isDebtType && it.balance > 0.0 }
      .sortedByDescending { it.apr ?: 0.0 }
  }

  // Compound Interest Simulator State
  var initialCapitalInput by remember { mutableStateOf(max(5000.0, m.goalsSaved).roundToInt().toString()) }
  var monthlyContribInput by remember { mutableStateOf("2500") }
  var annualRateInput by remember { mutableStateOf("11.0") }
  var yearsInput by remember { mutableStateOf("5") }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp)
  ) {
    item { Spacer(modifier = Modifier.height(4.dp)) }

    // 1. SCORE & 5 COMPONENTS BREAKDOWN CARD
    item {
      FlujoAmoledCard(
        cornerRadius = 18.dp,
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
                  .size(44.dp)
                  .clip(RoundedCornerShape(12.dp))
                  .background(BluePrimaryDark.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
              ) {
                Icon(Icons.Default.Psychology, contentDescription = "Salud financiera", tint = BluePrimaryDark, modifier = Modifier.size(26.dp))
              }
              Column {
                Text(
                  text = "Puntaje de Salud Financiera",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.ExtraBold
                )
                Text(
                  text = "Evaluación unificada en 5 pilares (suma exacta = ${m.score}/100)",
                  fontSize = 12.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }

            Surface(
              shape = RoundedCornerShape(14.dp),
              color = when {
                m.score >= 75 -> EmeraldAccent.copy(alpha = 0.16f)
                m.score >= 50 -> AmberAccent.copy(alpha = 0.16f)
                else -> RoseAccent.copy(alpha = 0.16f)
              },
              border = BorderStroke(
                1.dp,
                when {
                  m.score >= 75 -> EmeraldAccent
                  m.score >= 50 -> AmberAccent
                  else -> RoseAccent
                }
              )
            ) {
              Text(
                text = "${m.score}/100",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                color = when {
                  m.score >= 75 -> EmeraldAccent
                  m.score >= 50 -> AmberAccent
                  else -> RoseAccent
                },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
              )
            }
          }

          HorizontalDivider()

          PillarRow(
            title = "1. Tasa de Ahorro Mensual (${m.savingsRate.roundToInt()}%)",
            points = sb.pillarSavings,
            color = EmeraldAccent
          )
          val liqLabel = if (m.hasSufficientExpenseData) {
            "${"%.1f".format(Locale.US, m.emergencyMonths)} meses"
          } else {
            "Sin datos suficientes"
          }
          PillarRow(
            title = "2. Liquidez y Fondo de Emergencia ($liqLabel)",
            points = sb.pillarLiquidity,
            color = BluePrimaryDark
          )
          PillarRow(
            title = "3. Utilización de Crédito (${m.displayUtilization.roundToInt()}% usado)",
            points = sb.pillarUtilization,
            color = VioletAccent
          )
          PillarRow(
            title = "4. Puntualidad de Pagos (${m.overdue.size} vencidos)",
            points = sb.pillarPunctuality,
            color = AmberAccent
          )
          PillarRow(
            title = "5. Control de Presupuesto 50/30/20",
            points = sb.pillarBudget,
            color = CyanAccent
          )
        }
      }
    }

    // 2. PERSONALIZED ACTION PLAN
    item {
      FlujoAmoledCard(
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Text(
            text = "Plan de Acción Personalizado",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.ExtraBold
          )
          state.advice.forEach { tip ->
            val accent = when (tip.level) {
              "danger" -> RoseAccent
              "warn" -> AmberAccent
              "good" -> EmeraldAccent
              else -> BluePrimaryDark
            }
            Surface(
              shape = RoundedCornerShape(14.dp),
              color = accent.copy(alpha = 0.10f),
              border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                  Icon(
                    imageVector = if (tip.level == "good") Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                  )
                  Text(tip.title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = accent)
                }
                Text(tip.body, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                if (tip.ctaText != null && tip.ctaScreen != null) {
                  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button(
                      onClick = { onNavigate(tip.ctaScreen) },
                      colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.White),
                      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                      Text(tip.ctaText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                  }
                }
              }
            }
          }
        }
      }
    }

    // 3. DEBT PAYOFF SIMULATOR (AVALANCHE METHOD WITH REAL MONTHLY AMORTIZATION)
    item {
      val extraPay = (Money.parseDecimalInput(extraPaymentInput) ?: 0.0).coerceAtLeast(0.0)
      val avalancheSim = remember(debtAccountsSorted, extraPay) {
        FinancialEngine.simulateDebtAvalanche(debtAccountsSorted, extraPay)
      }

      FlujoAmoledCard(
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Icon(Icons.AutoMirrored.Filled.TrendingDown, contentDescription = null, tint = RoseAccent)
            Column {
              Text(
                text = "Simulador de Liquidación de Deudas (Método Avalancha)",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp
              )
              Text(
                text = "Amortización real mes a mes priorizando mayor APR/CAT",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          OutlinedTextField(
            value = extraPaymentInput,
            onValueChange = { extraPaymentInput = it },
            label = { Text("Abono mensual extra disponible ($)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
          )

          if (debtAccountsSorted.isEmpty()) {
            Text(
              text = "¡Excelente! No tienes deudas activas registradas en tarjetas ni préstamos.",
              fontSize = 12.sp,
              color = EmeraldAccent,
              fontWeight = FontWeight.SemiBold
            )
          } else {
            if (avalancheSim.neverPaysOff) {
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = RoseAccent.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, RoseAccent)
              ) {
                Text(
                  text = "Con este pago la deuda nunca se salda: aumenta el pago a más de ${FinancialEngine.money0(avalancheSim.minPaymentNeededToAmortize)}/mes (interés mensual inicial: ${FinancialEngine.money(avalancheSim.firstMonthInterest)}).",
                  fontSize = 12.sp,
                  fontWeight = FontWeight.Bold,
                  color = RoseAccent,
                  modifier = Modifier.padding(12.dp)
                )
              }
            }

            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                Column {
                  Text("TIEMPO ESTIMADO", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  Text(
                    text = if (avalancheSim.neverPaysOff) "600+ meses" else "${avalancheSim.monthsWithExtra} meses",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = BluePrimaryDark
                  )
                  Text(
                    text = "(${avalancheSim.savedMonths} meses menos vs pago mínimo)",
                    fontSize = 11.sp,
                    color = EmeraldAccent
                  )
                }
                Column(horizontalAlignment = Alignment.End) {
                  Text("INTERÉS AHORRADO REAL", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  Text(
                    text = FinancialEngine.money(avalancheSim.interestSaved),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = EmeraldAccent
                  )
                  Text(
                    text = "Interés simple: ${FinancialEngine.money0(m.interestMonthly)}/mes • TEA: ${"%.1f".format(Locale.US, m.effectiveAnnualRatePct)}%",
                    fontSize = 11.sp,
                    color = RoseAccent
                  )
                }
              }
            }

            Text("Orden de ataque sugerido (Mayor a menor tasa anual):", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            debtAccountsSorted.forEachIndexed { idx, acc ->
              val aprNominal = acc.apr ?: 0.0
              val teaEffective = FinancialEngine.effectiveAnnualRateFromNominal(aprNominal)
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (idx == 0) RoseAccent.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                border = BorderStroke(1.dp, if (idx == 0) RoseAccent else MaterialTheme.colorScheme.outline)
              ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Column {
                    Text(
                      text = "#${idx + 1} ${acc.name}",
                      fontWeight = FontWeight.Bold,
                      fontSize = 13.sp
                    )
                    Text(
                      text = if (aprNominal > 0.0) {
                        "Tasa nominal: $aprNominal% • TEA efectiva: ${"%.1f".format(Locale.US, teaEffective)}%"
                      } else {
                        "0% MSI (Sin intereses)"
                      },
                      fontSize = 11.sp,
                      color = if (idx == 0) RoseAccent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                  }
                  Text(
                    text = FinancialEngine.money(acc.balance),
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.sp,
                    color = RoseAccent
                  )
                }
              }
            }
          }
        }
      }
    }

    // 4. COMPOUND INTEREST & SAVINGS SIMULATOR
    item {
      val p0 = (Money.parseDecimalInput(initialCapitalInput) ?: 0.0).coerceAtLeast(0.0)
      val pmt = (Money.parseDecimalInput(monthlyContribInput) ?: 0.0).coerceAtLeast(0.0)
      val rAnnual = (Money.parseDecimalInput(annualRateInput) ?: 10.0).coerceIn(0.0, 50.0) / 100.0
      val yrs = (yearsInput.toIntOrNull() ?: 5).coerceIn(1, 40)
      val months = yrs * 12
      val rMonth = rAnnual / 12.0

      val finalBalance = if (rMonth > 0.0) {
        val factor = (1.0 + rMonth).pow(months.toDouble())
        p0 * factor + pmt * ((factor - 1.0) / rMonth)
      } else {
        p0 + pmt * months
      }
      val totalContributed = p0 + pmt * months
      val interestEarned = max(0.0, finalBalance - totalContributed)

      FlujoAmoledCard(
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Icon(Icons.Default.Savings, contentDescription = null, tint = EmeraldAccent)
            Column {
              Text(
                text = "Simulador de Interés Compuesto y Ahorro",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp
              )
              Text(
                text = "Proyecta el crecimiento de tu patrimonio con rendimientos constantes",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              value = initialCapitalInput,
              onValueChange = { initialCapitalInput = it },
              label = { Text("Capital inicial ($)") },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
              modifier = Modifier.weight(1f),
              singleLine = true
            )
            OutlinedTextField(
              value = monthlyContribInput,
              onValueChange = { monthlyContribInput = it },
              label = { Text("Aporte mensual ($)") },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
              modifier = Modifier.weight(1f),
              singleLine = true
            )
          }

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              value = annualRateInput,
              onValueChange = { annualRateInput = it },
              label = { Text("Tasa anual (%)") },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
              modifier = Modifier.weight(1f),
              singleLine = true
            )
            OutlinedTextField(
              value = yearsInput,
              onValueChange = { yearsInput = it },
              label = { Text("Plazo (Años)") },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              modifier = Modifier.weight(1f),
              singleLine = true
            )
          }

          Surface(
            shape = RoundedCornerShape(14.dp),
            color = EmeraldAccent.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, EmeraldAccent.copy(alpha = 0.5f))
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              Text(
                text = "PATRIMONIO PROYECTADO EN $yrs AÑOS",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = EmeraldAccent
              )
              Text(
                text = FinancialEngine.money(finalBalance),
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                color = EmeraldAccent
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                Text(
                  text = "Capital aportado: ${FinancialEngine.money0(totalContributed)}",
                  fontSize = 12.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                  text = "Rendimiento ganado: +${FinancialEngine.money0(interestEarned)}",
                  fontSize = 12.sp,
                  fontWeight = FontWeight.Bold,
                  color = EmeraldAccent
                )
              }
              Text(
                text = "Asume tasa constante, sin impuestos, comisiones ni inflación. Es una estimación, no una garantía.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }
        }
      }
    }

    // 5. GOLDEN FINANCIAL RULES
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        shape = RoundedCornerShape(18.dp)
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Icon(Icons.Default.EmojiObjects, contentDescription = null, tint = AmberAccent)
            Text(
              text = "Reglas de Oro de FlujoControl Pro",
              fontWeight = FontWeight.ExtraBold,
              fontSize = 15.sp
            )
          }

          val goldenRules = listOf(
            "Regla del 30% en TDC" to "Mantén el uso de tus tarjetas por debajo del 30% de tu línea de crédito antes de la fecha de corte.",
            "Págate a ti primero (20%)" to "Separa tu ahorro o inversión el mismo día que recibes tu ingreso, no con lo que sobre a fin de mes.",
            "Totalero siempre" to "Paga siempre el 'Pago para no generar intereses' antes de la fecha límite para que el crédito trabaje a tu favor.",
            "Colchón de 3 a 6 meses" to "Tu fondo de emergencia en cuenta líquida evita que recurras a préstamos caros ante cualquier imprevisto."
          )

          goldenRules.forEach { (title, desc) ->
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
              Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = AmberAccent)
                Text(desc, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun PillarRow(
  title: String,
  points: Int,
  color: Color
) {
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      Text(
        text = title,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
          .weight(1f)
          .padding(end = 8.dp)
      )
      Text(
        text = "$points / 20 pts",
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        color = color,
        maxLines = 1,
        softWrap = false
      )
    }
    FlujoProgressBar(
      progress = (points / 20f).coerceIn(0f, 1f),
      color = color,
      height = 9.dp
    )
  }
}
