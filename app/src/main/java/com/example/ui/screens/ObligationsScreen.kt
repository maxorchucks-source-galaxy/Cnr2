package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EventRepeat
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.AccountEntity
import com.example.data.local.ObligationEntity
import com.example.domain.FinancialEngine
import com.example.ui.components.FlujoAccountDropdownSelector
import com.example.ui.components.FlujoAmoledCard
import com.example.ui.components.FlujoOptionDropdownSelector
import com.example.ui.components.FlujoProgressBar
import com.example.ui.components.IconMapper
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import com.example.viewmodel.FlujoUiState
import kotlin.math.max
import kotlin.math.min

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ObligationsScreen(
  state: FlujoUiState,
  onNewObligation: () -> Unit,
  onEditObligation: (ObligationEntity) -> Unit,
  onDeleteObligation: (String) -> Unit,
  onConfirmObligation: (ObligationEntity) -> Unit,
  onToggleReminder: (ObligationEntity) -> Unit = {},
  onOpenSettingsNotifications: () -> Unit = {},
  onOpenAccounts: () -> Unit = {},
  onPayDebtAccount: (AccountEntity) -> Unit = {}
) {
  val m = state.metrics
  val accMap = state.accounts.associateBy { it.id }

  // Filter states: "ALL", "UNLINKED", or an account ID
  var selectedAccountFilter by remember { mutableStateOf("ALL") }
  // Type filter: "ALL", "DEBT_INSTALLMENT", "EXPENSE", "INCOME"
  var selectedTypeFilter by remember { mutableStateOf("ALL") }
  // Category filter: "ALL" or category name
  var selectedCategoryFilter by remember { mutableStateOf("ALL") }

  val customCatIconMap = remember(state.accountCategories, selectedAccountFilter) {
    val map = mutableMapOf<String, String>()
    state.accountCategories.forEach { cat ->
      if (!map.containsKey(cat.name) || cat.accountId == selectedAccountFilter) {
        map[cat.name] = cat.icon
      }
    }
    map
  }

  val availableCategoryFilters = remember(state.obligations, state.accountCategories, selectedAccountFilter) {
    val fromAccount = if (selectedAccountFilter != "ALL" && selectedAccountFilter != "UNLINKED") {
      state.accountCategories.filter { it.accountId == selectedAccountFilter }.map { it.name }
    } else {
      state.accountCategories.map { it.name }
    }
    val fromObligations = state.obligations.map { it.category.trim().ifBlank { "Sin categoría" } }
    (fromAccount + fromObligations + listOf("Sin categoría")).distinct()
  }

  val filteredObligations = remember(state.obligations, selectedAccountFilter, selectedTypeFilter, selectedCategoryFilter) {
    state.obligations.filter { ob ->
      val matchAccount = when (selectedAccountFilter) {
        "ALL" -> true
        "UNLINKED" -> ob.linkedAccountId.isNullOrBlank()
        else -> ob.linkedAccountId == selectedAccountFilter
      }
      val matchType = when (selectedTypeFilter) {
        "ALL" -> true
        else -> ob.type == selectedTypeFilter
      }
      val normalizedCat = ob.category.trim().ifBlank { "Sin categoría" }
      val matchCat = selectedCategoryFilter == "ALL" || normalizedCat.equals(selectedCategoryFilter, ignoreCase = true)
      matchAccount && matchType && matchCat
    }
  }

  val totalCharges = remember(filteredObligations) {
    filteredObligations.filter { !it.done && it.type != "INCOME" }.sumOf {
      FinancialEngine.monthlyWeightedAmount(it)
    }
  }
  val totalIncome = remember(filteredObligations) {
    filteredObligations.filter { !it.done && it.type == "INCOME" }.sumOf {
      FinancialEngine.monthlyWeightedAmount(it)
    }
  }
  val totalMsiRemaining = remember(filteredObligations, state.accounts) {
    val accountMap = state.accounts.associateBy { it.id }
    val creditAccountIds = filteredObligations
      .mapNotNull { it.linkedAccountId }
      .distinct()
      .filter { accountMap[it]?.type == "CREDIT" }
    val creditMsiCents = creditAccountIds.sumOf { accId ->
      FinancialEngine.msiRemainingPrincipalCents(filteredObligations, accId)
    }
    val nonCreditMsiPesos = filteredObligations
      .filter { ob ->
        !ob.done &&
          !ob.isCutoffNotice &&
          (ob.totalInstallments ?: 0) > 0 &&
          (ob.linkedAccountId == null || accountMap[ob.linkedAccountId]?.type != "CREDIT")
      }
      .sumOf { ob ->
        val linkedAcc = ob.linkedAccountId?.let { accountMap[it] }
        if (linkedAcc != null && linkedAcc.isDebtType && linkedAcc.balance > 0.0) {
          FinancialEngine.remainingInstallments(
            totalOriginal = linkedAcc.totalOriginal ?: linkedAcc.balance,
            currentBalance = linkedAcc.balance,
            monthlyPayment = ob.amount
          ).remainingBalance
        } else {
          val totalInst = ob.totalInstallments ?: 0
          val paidInst = max(0, ob.paidInstallments ?: 0)
          max(0, totalInst - paidInst) * ob.amount
        }
      }
    (creditMsiCents.toDouble() / 100.0) + nonCreditMsiPesos
  }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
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
            text = "Pagos e ingresos programados",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
          )
          Text(
            text = "Gastos fijos, mensualidades MSI y quincenas vinculadas a tus cuentas y categorías",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        Button(
          onClick = onNewObligation,
          modifier = Modifier.testTag("add_obligation_button")
        ) {
          Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Nuevo", fontSize = 12.sp)
        }
      }
    }

    // Account, Type & Category Filters inside an encased FlujoAmoledCard with Dropdown Selectors
    if (state.obligations.isNotEmpty() || state.accounts.isNotEmpty()) {
      item {
        FlujoAmoledCard(
          title = "Filtro compacto de cuenta, tipo y categoría",
          subtitle = "Filtra por cuenta vinculada o por las categorías del Gestor de Categorías",
          contentPadding = PaddingValues(14.dp)
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val allCount = state.obligations.size
            val unlinkedCount = state.obligations.count { it.linkedAccountId.isNullOrBlank() }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              FlujoAccountDropdownSelector(
                label = "Cuenta o tarjeta vinculada",
                accounts = state.accounts,
                selectedAccountId = selectedAccountFilter,
                onSelectAccount = { selectedAccountFilter = it },
                includeAllOption = true,
                allOptionLabel = "Todas las cuentas ($allCount)",
                includeUnlinkedOption = unlinkedCount > 0,
                unlinkedOptionLabel = "Sin cuenta ($unlinkedCount)",
                countForAccount = { acc ->
                  state.obligations.count { it.linkedAccountId == acc.id }
                },
                modifier = Modifier.weight(1.2f)
              )

              val typeOptions = listOf(
                "ALL" to "Todos los tipos",
                "DEBT_INSTALLMENT" to "Deuda / MSI",
                "EXPENSE" to "Gasto fijo",
                "INCOME" to "Ingreso"
              )
              FlujoOptionDropdownSelector(
                label = "Tipo de registro",
                options = typeOptions,
                selectedKey = selectedTypeFilter,
                onSelectOption = { selectedTypeFilter = it },
                modifier = Modifier.weight(0.9f)
              )
            }

            FlujoOptionDropdownSelector(
              label = "Categoría vinculada",
              options = listOf("ALL" to "Todas las categorías (${availableCategoryFilters.size})") +
                availableCategoryFilters.map { it to it },
              selectedKey = selectedCategoryFilter,
              onSelectOption = { selectedCategoryFilter = it },
              modifier = Modifier.fillMaxWidth()
            )

            // Dynamic Summary of Filtered Obligations with full-filled surfaces
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                color = RoseAccent.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, RoseAccent.copy(alpha = 0.45f))
              ) {
                Column(modifier = Modifier.padding(10.dp)) {
                  Text("Costo mensual estimado", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  Spacer(modifier = Modifier.height(2.dp))
                  Text(
                    FinancialEngine.money(totalCharges),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = RoseAccent
                  )
                }
              }
              Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                color = AmberAccent.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.45f))
              ) {
                Column(modifier = Modifier.padding(10.dp)) {
                  Text("Saldo MSI rest.", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  Spacer(modifier = Modifier.height(2.dp))
                  Text(
                    FinancialEngine.money(totalMsiRemaining),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AmberAccent
                  )
                }
              }
              Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                color = EmeraldAccent.copy(alpha = 0.18f),
                border = BorderStroke(1.dp, EmeraldAccent.copy(alpha = 0.50f))
              ) {
                Column(modifier = Modifier.padding(10.dp)) {
                  Text("Ingresos prog.", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  Spacer(modifier = Modifier.height(2.dp))
                  Text(
                    FinancialEngine.money(totalIncome),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = EmeraldAccent
                  )
                }
              }
            }

            // Preconfigured Reminder Sync Strip
            val activeRemindersCount = state.obligations.count { !it.done && it.reminderEnabled }
            Surface(
              modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenSettingsNotifications() },
              shape = RoundedCornerShape(10.dp),
              color = AmberAccent.copy(alpha = 0.12f),
              border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.40f))
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                  modifier = Modifier.weight(1f)
                ) {
                  Icon(
                    Icons.Default.NotificationsActive,
                    contentDescription = null,
                    tint = AmberAccent,
                    modifier = Modifier.size(15.dp)
                  )
                  Text(
                    text = "Avisos preconfigurados: ${state.defaultReminderDaysBefore}d antes a las ${String.format(java.util.Locale.US, "%02d:00", state.defaultReminderHour)} ($activeRemindersCount activos)",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                  )
                }
                Text(
                  text = "Ajustes Push →",
                  fontSize = 11.sp,
                  fontWeight = FontWeight.ExtraBold,
                  color = AmberAccent
                )
              }
            }
          }
        }
      }
    }

    // Overdue banner if any
    if (m.overdue.isNotEmpty()) {
      item {
        FlujoAmoledCard(
          containerColor = RoseAccent.copy(alpha = 0.14f),
          borderColor = RoseAccent,
          contentPadding = PaddingValues(12.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Icon(Icons.Default.Warning, contentDescription = null, tint = RoseAccent)
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Tienes ${m.overdue.size} pago(s) vencido(s)",
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = RoseAccent
              )
              Text(
                text = "Confírmalos en un toque para actualizar tus saldos y calendario.",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurface
              )
            }
          }
        }
      }
    }

    if (filteredObligations.isEmpty()) {
      item {
        FlujoAmoledCard(
          contentPadding = PaddingValues(24.dp)
        ) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Icon(
              Icons.Default.EventRepeat,
              contentDescription = null,
              tint = BluePrimaryDark,
              modifier = Modifier.size(36.dp)
            )
            Text(
              text = if (state.obligations.isEmpty()) "Sin pagos programados"
              else "Sin resultados para este filtro",
              fontWeight = FontWeight.Bold
            )
            Text(
              text = if (state.obligations.isEmpty()) {
                "Programa tu renta, servicios, compras a Meses Sin Intereses (vinculadas a tus tarjetas de crédito) o tus ingresos recurrentes."
              } else {
                "No hay pagos programados ni MSI asociados al filtro seleccionado. Prueba seleccionando otra cuenta o agrega uno nuevo."
              },
              fontSize = 12.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = onNewObligation) {
              Text("Programar pago o ingreso")
            }
          }
        }
      }
    }

    items(filteredObligations, key = { it.id }) { ob ->
      val linkedAccount = ob.linkedAccountId?.let { accMap[it] }
      val due = FinancialEngine.nextUnpaidDueDateIso(ob, cardAccount = linkedAccount)
      val days = FinancialEngine.daysUntil(due)
      val paidThisPeriod = FinancialEngine.isObligationPaidThisPeriod(ob, linkedAccount = linkedAccount)
      val isCreditMsi = linkedAccount?.type == "CREDIT" && ob.totalInstallments != null
      val isOverdue = !paidThisPeriod && !ob.isCutoffNotice && !isCreditMsi && days < 0

      FlujoAmoledCard(
        borderColor = when {
          isOverdue -> RoseAccent.copy(alpha = 0.75f)
          else -> linkedAccount?.let { FinancialEngine.parseHexColor(it.color).copy(alpha = 0.45f) }
        }
      ) {
        Column(
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
          ) {
            Column(
              modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
              ) {
                Text(
                  text = ob.title,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold
                )
                Surface(
                  shape = RoundedCornerShape(6.dp),
                  color = when {
                    ob.isCutoffNotice -> AmberAccent.copy(alpha = 0.2f)
                    ob.type == "INCOME" -> EmeraldAccent.copy(alpha = 0.16f)
                    ob.type == "DEBT_INSTALLMENT" -> AmberAccent.copy(alpha = 0.16f)
                    else -> BluePrimaryDark.copy(alpha = 0.16f)
                  }
                ) {
                  Text(
                    text = when {
                      ob.isCutoffNotice -> "Aviso de corte"
                      ob.type == "INCOME" -> "Ingreso"
                      ob.type == "DEBT_INSTALLMENT" -> "Deuda / MSI"
                      else -> "Gasto fijo"
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    color = when {
                      ob.isCutoffNotice -> AmberAccent
                      ob.type == "INCOME" -> EmeraldAccent
                      ob.type == "DEBT_INSTALLMENT" -> AmberAccent
                      else -> BluePrimaryDark
                    },
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                  )
                }
              }

              val catLabel = ob.category.trim().ifBlank { "Sin categoría" }
              val catIconName = state.accountCategories.firstOrNull {
                it.name == catLabel && (ob.linkedAccountId == null || it.accountId == ob.linkedAccountId)
              }?.icon ?: customCatIconMap[catLabel]
              val catIconVec = catIconName?.let { IconMapper.getIcon(it) }
                ?: IconMapper.getCategoryDefaultIcon(catLabel)

              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
              ) {
                Icon(
                  imageVector = catIconVec,
                  contentDescription = null,
                  modifier = Modifier.size(14.dp),
                  tint = MaterialTheme.colorScheme.primary
                )
                val shortDue = FinancialEngine.formatShortDayMonth(due).ifBlank { due }
                Text(
                  text = if (isOverdue) {
                    "$catLabel • ${FinancialEngine.frequencyLabel(ob.frequency)} • Vencido el $shortDue ($due)"
                  } else {
                    "$catLabel • ${FinancialEngine.frequencyLabel(ob.frequency)} • Próximo: $due"
                  },
                  fontSize = 11.sp,
                  fontWeight = if (isOverdue) FontWeight.SemiBold else FontWeight.Normal,
                  color = if (isOverdue) RoseAccent else MaterialTheme.colorScheme.onSurfaceVariant
                )
              }

              // Show linked account badge prominently (clicking filters by that account)
              if (linkedAccount != null) {
                val brandColor = FinancialEngine.parseHexColor(linkedAccount.color)
                val readableAccent = FinancialEngine.readableAccentColor(brandColor, false)
                Surface(
                  modifier = Modifier.clickable {
                    selectedAccountFilter = if (selectedAccountFilter == linkedAccount.id) "ALL" else linkedAccount.id
                  },
                  shape = RoundedCornerShape(8.dp),
                  color = brandColor.copy(alpha = 0.20f),
                  border = BorderStroke(1.dp, readableAccent.copy(alpha = 0.65f))
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                  ) {
                    Icon(
                      Icons.Default.CreditCard,
                      contentDescription = null,
                      modifier = Modifier.size(13.dp),
                      tint = readableAccent
                    )
                    Text(
                      text = "Vinculado a: ${linkedAccount.name} (${FinancialEngine.accountTypeLabel(linkedAccount.type)})",
                      fontSize = 11.sp,
                      fontWeight = FontWeight.SemiBold,
                      color = MaterialTheme.colorScheme.onSurface
                    )
                  }
                }
              }

              // Interactive Reminder Badge (Synced with System Push Notifications)
              val remColor = if (ob.reminderEnabled) AmberAccent else MaterialTheme.colorScheme.onSurfaceVariant
              Surface(
                modifier = Modifier
                  .clickable { onToggleReminder(ob) }
                  .testTag("toggle_reminder_${ob.id}"),
                shape = RoundedCornerShape(8.dp),
                color = if (ob.reminderEnabled) AmberAccent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, remColor.copy(alpha = 0.5f))
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                  Icon(
                    imageVector = if (ob.reminderEnabled) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                    tint = remColor
                  )
                  Text(
                    text = if (ob.reminderEnabled) {
                      "${FinancialEngine.reminderBadgeLabel(ob)} (${if (ob.type == "INCOME") "Recibirás ingreso" else "Pago próximo"})"
                    } else {
                      "Sin aviso automático (Toca para activar)"
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (ob.reminderEnabled) AmberAccent else MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
              }
            }

            Column(horizontalAlignment = Alignment.End) {
              if (ob.isCutoffNotice) {
                Surface(
                  shape = RoundedCornerShape(8.dp),
                  color = AmberAccent.copy(alpha = 0.16f),
                  border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.5f))
                ) {
                  Text(
                    text = "Solo informativo",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = AmberAccent,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                  )
                }
                Spacer(modifier = Modifier.height(4.dp))
                val cutoffStatusText = when {
                  days < 0 -> "Corte fue hace ${-days}d"
                  days == 0 -> "Corte hoy"
                  else -> "Corte en $days días"
                }
                Text(cutoffStatusText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = AmberAccent)
              } else {
                Surface(
                  shape = RoundedCornerShape(8.dp),
                  color = if (ob.type == "INCOME") EmeraldAccent.copy(alpha = 0.22f) else RoseAccent.copy(alpha = 0.14f)
                ) {
                  Text(
                    text = (if (ob.type == "INCOME") "+" else "-") + FinancialEngine.money(ob.amount),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (ob.type == "INCOME") EmeraldAccent else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                  )
                }
                Spacer(modifier = Modifier.height(4.dp))
                val statusText = when {
                  paidThisPeriod -> "Cubierto este periodo"
                  isOverdue -> "Atrasado • hace ${-days}d"
                  isCreditMsi -> if (days <= 0) "En estado de cuenta" else "En $days días"
                  days == 0 -> "Vence hoy"
                  else -> "En $days días"
                }
                val statusColor = when {
                  paidThisPeriod -> EmeraldAccent
                  isOverdue -> RoseAccent
                  isCreditMsi -> BluePrimaryDark
                  days <= 3 -> AmberAccent
                  else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Text(
                  text = statusText,
                  fontSize = 11.sp,
                  fontWeight = if (isOverdue) FontWeight.Bold else FontWeight.SemiBold,
                  color = statusColor
                )
              }
            }
          }

          // MSI / Installments progress bar
          if (ob.totalInstallments != null && ob.totalInstallments > 0) {
            val paid = ob.paidInstallments ?: 0
            val pct = min(1f, max(0f, paid.toFloat() / ob.totalInstallments.toFloat()))
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                Text(
                  text = "Progreso de cuotas: $paid de ${ob.totalInstallments} pagadas",
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val remaining = max(0, ob.totalInstallments - paid) * ob.amount
                Text(
                  text = "Restante: ${FinancialEngine.money0(remaining)}",
                  fontSize = 11.sp,
                  fontWeight = FontWeight.SemiBold,
                  color = AmberAccent
                )
              }
              FlujoProgressBar(
                progress = pct,
                color = BluePrimaryDark,
                height = 8.dp
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            if (ob.isCutoffNotice) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                Surface(
                  shape = RoundedCornerShape(8.dp),
                  color = AmberAccent.copy(alpha = 0.16f),
                  border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.5f)),
                  modifier = Modifier.testTag("cutoff_notice_badge_${ob.id}")
                ) {
                  Text(
                    text = if (linkedAccount != null && (linkedAccount.paymentDueDay != null || linkedAccount.paymentDueDaysAfterCutoff != null)) {
                      "Aviso de corte • Pago ${FinancialEngine.creditDueRuleSummaryLabel(linkedAccount)}"
                    } else {
                      "Aviso de corte (no es un pago)"
                    },
                    fontSize = 11.sp,
                    color = AmberAccent,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                  )
                }
                if (linkedAccount != null) {
                  OutlinedButton(
                    onClick = onOpenAccounts,
                    modifier = Modifier.height(34.dp).testTag("view_card_cutoff_${ob.id}"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                  ) {
                    Text("Ver tarjeta", fontSize = 11.sp)
                  }
                }
              }
            } else if (linkedAccount?.type == "CREDIT") {
              // Ronda 6 (2a/2d): Sin botón "Confirmar pago" para obligaciones de tarjetas CREDIT.
              // Las MSI son informativas y el recordatorio "Pago tarjeta X" se cubre al usar "Pagar tarjeta".
              val totalCreditDebtCents = FinancialEngine.creditOccupiedCents(linkedAccount, state.obligations)
              val isMsiItem = (ob.totalInstallments ?: 0) > 0
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
              ) {
                Surface(
                  shape = RoundedCornerShape(8.dp),
                  color = if (paidThisPeriod) EmeraldAccent.copy(alpha = 0.16f) else BluePrimaryDark.copy(alpha = 0.14f),
                  border = BorderStroke(
                    1.dp,
                    if (paidThisPeriod) EmeraldAccent.copy(alpha = 0.45f) else BluePrimaryDark.copy(alpha = 0.45f)
                  ),
                  modifier = Modifier.testTag("credit_obligation_info_badge_${ob.id}")
                ) {
                  Text(
                    text = when {
                      paidThisPeriod -> "✓ Cubierto con pago de tarjeta"
                      isMsiItem -> "MSI informativo • se avanza al pagar tarjeta"
                      else -> "Solo recordatorio • paga desde la tarjeta"
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (paidThisPeriod) EmeraldAccent else BluePrimaryDark,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                  )
                }
                if (!paidThisPeriod && totalCreditDebtCents > 0L) {
                  Button(
                    onClick = { onPayDebtAccount(linkedAccount) },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = Color.White),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier
                      .height(34.dp)
                      .testTag("pay_credit_card_from_obligation_${ob.id}")
                  ) {
                    Icon(Icons.Default.CreditCard, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("Pagar tarjeta", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                  }
                }
              }
            } else if (!paidThisPeriod) {
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
              ) {
                Button(
                  onClick = { onConfirmObligation(ob) },
                  colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = Color.White),
                  modifier = Modifier
                    .height(34.dp)
                    .testTag("confirm_obligation_${ob.id}")
                ) {
                  Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(
                    text = if (linkedAccount != null) "Confirmar en ${linkedAccount.name}" else "Confirmar ahora",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                  )
                }
                if (linkedAccount != null && linkedAccount.isDebtType && linkedAccount.type != "CREDIT") {
                  OutlinedButton(
                    onClick = { onPayDebtAccount(linkedAccount) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    modifier = Modifier
                      .height(34.dp)
                      .testTag("abonar_obligation_${ob.id}")
                  ) {
                    Text("Abonar", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                  }
                }
              }
            } else {
              Text(
                text = "✓ Pagado / Aplicado este periodo",
                fontSize = 12.sp,
                color = EmeraldAccent,
                fontWeight = FontWeight.Bold
              )
            }

            Row {
              IconButton(onClick = { onEditObligation(ob) }) {
                Icon(Icons.Default.Edit, contentDescription = "Editar", modifier = Modifier.size(18.dp))
              }
              IconButton(onClick = { onDeleteObligation(ob.id) }) {
                Icon(Icons.Default.Delete, contentDescription = "Eliminar", tint = RoseAccent, modifier = Modifier.size(18.dp))
              }
            }
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(72.dp)) }
  }
}
