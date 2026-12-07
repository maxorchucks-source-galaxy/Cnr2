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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.GoalEntity
import com.example.domain.FinancialEngine
import com.example.ui.components.FlujoAmoledCard
import com.example.ui.components.FlujoProgressBar
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import com.example.viewmodel.FlujoUiState
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun GoalsScreen(
  state: FlujoUiState,
  onNewGoal: () -> Unit,
  onEditGoal: (GoalEntity) -> Unit,
  onDeleteGoal: (String) -> Unit,
  onDepositGoal: (GoalEntity) -> Unit,
  onCreateEmergencyFund: (Double) -> Unit
) {
  val m = state.metrics
  // Fase 2 (Sección 4.4.1): Colchón de emergencia basado en el gasto promedio real (3-6 meses), no el mes parcial
  val baseMonthlyExp = if (m.avgMonthlyExpense > 0.0) m.avgMonthlyExpense else m.expM
  val idealEmergencyFund = max(15000.0, baseMonthlyExp * 3.0)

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
            text = "Metas de ahorro",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
          )
          Text(
            text = "Total ahorrado en metas: ${FinancialEngine.money(m.goalsSaved)}",
            fontSize = 12.sp,
            color = EmeraldAccent
          )
        }
        Button(
          onClick = onNewGoal,
          modifier = Modifier.testTag("add_goal_button")
        ) {
          Icon(Icons.Default.Add, contentDescription = "Nueva meta de ahorro", modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Nueva meta", fontSize = 12.sp)
        }
      }
    }

    // Emergency Fund Advisor Card
    item {
      FlujoAmoledCard(
        borderColor = BluePrimaryDark.copy(alpha = 0.6f)
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Icon(Icons.Default.Shield, contentDescription = "Fondo de emergencia", tint = BluePrimaryDark)
            Text(
              text = "Colchón de Emergencia (3 meses)",
              fontWeight = FontWeight.Bold,
              fontSize = 14.sp
            )
          }
          val coverageText = if (m.hasSufficientExpenseData) {
            "Actualmente cubres ${"%.1f".format(Locale.US, m.emergencyMonths)} meses de tu gasto promedio (${FinancialEngine.money(m.avgMonthlyExpense)}/mes). Tu meta sugerida de 3 meses es de ${FinancialEngine.money(idealEmergencyFund)}."
          } else {
            "Sin datos suficientes de gastos aún para calcular meses de cobertura. Se sugiere un colchón base inicial de ${FinancialEngine.money(idealEmergencyFund)}."
          }
          Text(
            text = coverageText,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
          OutlinedButton(
            onClick = { onCreateEmergencyFund(idealEmergencyFund) }
          ) {
            Text("Crear meta de Fondo de Emergencia (${FinancialEngine.money0(idealEmergencyFund)})", fontSize = 12.sp)
          }
        }
      }
    }

    if (state.goals.isEmpty()) {
      item {
        FlujoAmoledCard(
          contentPadding = PaddingValues(24.dp)
        ) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Icon(Icons.Default.Savings, contentDescription = "Sin metas de ahorro", tint = EmeraldAccent, modifier = Modifier.size(36.dp))
            Text("Aún no tienes metas de ahorro", fontWeight = FontWeight.Bold)
            Text(
              "Crea una meta para tu fondo de emergencia, vacaciones o enganche y realiza aportaciones desde tus cuentas de débito.",
              fontSize = 12.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = onNewGoal) {
              Text("Crear primera meta")
            }
          }
        }
      }
    }

    items(state.goals, key = { it.id }) { goal ->
      val pct = if (goal.target > 0) min(100.0, max(0.0, (goal.saved / goal.target) * 100.0)) else 0.0
      val remaining = max(0.0, goal.target - goal.saved)
      val isOverdue = FinancialEngine.isGoalOverdue(goal.deadline)
      val calendarMonthsLeft = FinancialEngine.goalMonthsRemaining(goal.deadline)

      FlujoAmoledCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(goal.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
              Text(
                text = "Fecha límite: ${goal.deadline} • Faltan ${FinancialEngine.money(remaining)}",
                fontSize = 12.sp,
                color = if (isOverdue && remaining > 0.0) RoseAccent else MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Column(horizontalAlignment = Alignment.End) {
              Text(
                text = "${pct.roundToInt()}%",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 18.sp,
                color = EmeraldAccent
              )
              Text(
                text = "${FinancialEngine.money0(goal.saved)} / ${FinancialEngine.money0(goal.target)}",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          FlujoProgressBar(
            progress = (pct / 100.0).toFloat(),
            color = EmeraldAccent,
            height = 10.dp
          )

          if (remaining > 0.0) {
            if (isOverdue) {
              Text(
                text = "Fecha vencida: te faltan ${FinancialEngine.money(remaining)}",
                fontSize = 12.sp,
                color = RoseAccent,
                fontWeight = FontWeight.Bold
              )
            } else {
              val effectiveMonths = max(1L, calendarMonthsLeft)
              val monthlyRequired = remaining / effectiveMonths.toDouble()
              Text(
                text = "Ahorro mensual requerido (${effectiveMonths} mes(es)): ${FinancialEngine.money(monthlyRequired)}/mes",
                fontSize = 12.sp,
                color = BluePrimaryDark,
                fontWeight = FontWeight.Medium
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Button(
              onClick = { onDepositGoal(goal) },
              colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = Color.White)
            ) {
              Icon(Icons.Default.Savings, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Aportar a meta", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }

            Row {
              IconButton(onClick = { onEditGoal(goal) }) {
                Icon(Icons.Default.Edit, contentDescription = "Editar meta ${goal.name}", modifier = Modifier.size(20.dp))
              }
              IconButton(onClick = { onDeleteGoal(goal.id) }) {
                Icon(Icons.Default.Delete, contentDescription = "Eliminar meta ${goal.name}", tint = RoseAccent, modifier = Modifier.size(20.dp))
              }
            }
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(72.dp)) }
  }
}
