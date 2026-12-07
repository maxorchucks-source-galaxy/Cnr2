package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.FinancialEngine
import com.example.domain.Money
import com.example.ui.components.FlujoAmoledCard
import com.example.ui.components.FlujoProgressBar
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import com.example.viewmodel.FlujoUiState
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun BudgetScreen(
  state: FlujoUiState,
  onSaveBudget: (String, Double) -> Unit,
  onSuggestBudgets: () -> Unit
) {
  val m = state.metrics
  val catSpentMap = remember(m.byCat) {
    m.byCat.associate { FinancialEngine.normalizeCategoryKey(it.first) to it.second }
  }
  val budgetMap = remember(state.budgets) {
    state.budgets.associateBy({ FinancialEngine.normalizeCategoryKey(it.category) }, { it.monthlyLimit })
  }

  // Fase 2 (Sección 4.3.3): Sin ingreso inventado de $25,000.
  // Si incM == 0, usa el promedio de 3 meses si existe; si tampoco existe, informa al usuario.
  val baseIncome = when {
    m.incM > 0.0 -> m.incM
    m.avgMonthlyIncome3M > 0.0 -> m.avgMonthlyIncome3M
    else -> 0.0
  }
  val baseIncomeSubtitle = when {
    m.incM > 0.0 -> "Base mensual (ingresos del mes): ${FinancialEngine.money(baseIncome)}"
    m.avgMonthlyIncome3M > 0.0 -> "Sin ingresos este mes: las metas se calculan con tu promedio de 3 meses (${FinancialEngine.money(baseIncome)})"
    else -> "Introduce tu ingreso mensual para sugerir límites"
  }

  val needsKeys = remember { FinancialEngine.NEEDS_CATS.map { FinancialEngine.normalizeCategoryKey(it) }.toSet() }
  val debtKeys = remember { FinancialEngine.DEBT_CATS.map { FinancialEngine.normalizeCategoryKey(it) }.toSet() }

  val needsSpent = m.byCat
    .filter { FinancialEngine.normalizeCategoryKey(it.first) in needsKeys }
    .sumOf { it.second }
  val debtSpent = m.byCat
    .filter { FinancialEngine.normalizeCategoryKey(it.first) in debtKeys }
    .sumOf { it.second }
  val wantsSpent = max(0.0, m.expM - needsSpent - debtSpent)

  // Fase 2 (Sección 4.3.2): savingsAndDebt = savM + debtPayments + max(0, incM - expM - savM) sin duplicar savM
  val savingsAndDebt = FinancialEngine.computeSavingsAndDebtBucket(
    incM = m.incM,
    expM = m.expM,
    savM = m.savM,
    debtPayments = debtSpent
  )

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp)
  ) {
    item { Spacer(modifier = Modifier.height(4.dp)) }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Presupuesto 50/30/20",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
          )
          Text(
            text = baseIncomeSubtitle,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        Button(
          onClick = onSuggestBudgets,
          enabled = baseIncome > 0.0,
          modifier = Modifier.testTag("suggest_budgets_btn")
        ) {
          Icon(Icons.Default.AutoAwesome, contentDescription = "Sugerir límites 50/30/20", modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Sugerir límites", fontSize = 12.sp)
        }
      }
    }

    // 50/30/20 Rule Cards
    item {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        RuleBucketCard(
          title = "50% Necesidades básicas",
          subtitle = "Vivienda (25%), alimentación (12%), transporte (6%), servicios (4%), salud (3%)",
          spent = needsSpent,
          target = baseIncome * 0.50,
          color = BluePrimaryDark
        )
        RuleBucketCard(
          title = "30% Estilo de vida y gustos",
          subtitle = "Entretenimiento (12%), compras (10%), suscripciones (8%)",
          spent = wantsSpent,
          target = baseIncome * 0.30,
          color = AmberAccent
        )
        RuleBucketCard(
          title = "20% Ahorro y pago de deuda",
          subtitle = "Deudas / MSI (10%) y ahorro a metas (10%)",
          spent = savingsAndDebt,
          target = baseIncome * 0.20,
          color = EmeraldAccent,
          isSavingsBucket = true
        )
      }
    }

    item {
      Text(
        text = "Límites mensuales por categoría",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 6.dp)
      )
    }

    items(FinancialEngine.EXPENSE_CATEGORIES, key = { it }) { cat ->
      val normCat = FinancialEngine.normalizeCategoryKey(cat)
      val currentLimit = budgetMap[normCat] ?: 0.0
      val spent = catSpentMap[normCat] ?: 0.0
      var limitInput by remember(currentLimit) {
        mutableStateOf(if (currentLimit > 0.0) currentLimit.roundToInt().toString() else "")
      }

      FlujoAmoledCard(
        contentPadding = PaddingValues(14.dp)
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(cat, fontWeight = FontWeight.Bold, fontSize = 14.sp)
              Text(
                text = "Gastado este mes: ${FinancialEngine.money(spent)}",
                fontSize = 12.sp,
                color = if (currentLimit > 0 && spent > currentLimit) RoseAccent else MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              OutlinedTextField(
                value = limitInput,
                onValueChange = { limitInput = it },
                placeholder = { Text("Sin tope", fontSize = 12.sp) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.width(115.dp),
                singleLine = true
              )
              IconButton(
                onClick = {
                  val v = Money.parseDecimalInput(limitInput) ?: 0.0
                  onSaveBudget(cat, v)
                }
              ) {
                Icon(Icons.Default.Check, contentDescription = "Guardar límite de $cat", tint = EmeraldAccent)
              }
            }
          }

          if (currentLimit > 0.0) {
            val pct = min(1f, (spent / currentLimit).toFloat())
            val over = spent > currentLimit
            FlujoProgressBar(
              progress = pct,
              color = when {
                over -> RoseAccent
                pct > 0.8f -> AmberAccent
                else -> EmeraldAccent
              },
              height = 8.dp
            )
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(72.dp)) }
  }
}

@Composable
private fun RuleBucketCard(
  title: String,
  subtitle: String,
  spent: Double,
  target: Double,
  color: Color,
  isSavingsBucket: Boolean = false
) {
  val rawPct = if (target > 0) ((spent / target) * 100.0).roundToInt() else 0
  val cappedPct = rawPct.coerceIn(0, 100)
  val progress = if (target > 0) min(1f, max(0f, (spent / target).toFloat())) else 0f
  val pctLabel = when {
    target <= 0.0 -> "Sin base mensual"
    rawPct > 100 && isSavingsBucket -> "100% • Meta superada"
    rawPct > 100 -> "100% • Límite excedido"
    else -> "$cappedPct% de la meta"
  }

  FlujoAmoledCard(
    contentPadding = PaddingValues(14.dp)
  ) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
          Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
          Text(
            text = "${FinancialEngine.money0(spent)} / ${FinancialEngine.money0(target)}",
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            color = color
          )
          Text(
            text = pctLabel,
            fontSize = 11.sp,
            color = if (!isSavingsBucket && rawPct > 100) RoseAccent else MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }
      FlujoProgressBar(
        progress = progress,
        color = if (!isSavingsBucket && spent > target && target > 0.0) RoseAccent else color,
        height = 9.dp
      )
    }
  }
}
