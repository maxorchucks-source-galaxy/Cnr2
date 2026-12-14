package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.AccountEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.domain.FinancialEngine
import com.example.ui.components.FlujoAmoledCard
import com.example.ui.components.FlujoSafeModalDialog
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import com.example.ui.theme.VioletAccent
import com.example.viewmodel.FlujoUiState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max

private data class DayEventsBundle(
  val dateIso: String,
  val dayNumber: Int,
  val scheduledObligations: List<ObligationEntity>,
  val cutoffAccounts: List<AccountEntity>,
  val dueAccounts: List<AccountEntity>,
  val realMovements: List<MovementEntity>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(
  state: FlujoUiState,
  onConfirmObligation: (ObligationEntity) -> Unit,
  onEditObligation: (ObligationEntity) -> Unit,
  onPayDebtAccount: (AccountEntity) -> Unit,
  onNewObligationOnDate: (String) -> Unit,
  onOpenAccounts: () -> Unit = {}
) {
  val nowCal = remember { Calendar.getInstance() }
  var currentYear by remember { mutableIntStateOf(nowCal.get(Calendar.YEAR)) }
  var currentMonth by remember { mutableIntStateOf(nowCal.get(Calendar.MONTH)) } // 0..11

  var selectedDateIso by remember { mutableStateOf<String?>(null) }
  var showGoToDatePicker by remember { mutableStateOf(false) }
  var showMonthDropdown by remember { mutableStateOf(false) }
  var showYearDropdown by remember { mutableStateOf(false) }

  val monthNames = remember {
    listOf(
      "Enero", "Febrero", "Marzo", "Abril", "Mayo", "Junio",
      "Julio", "Agosto", "Septiembre", "Octubre", "Noviembre", "Diciembre"
    )
  }

  val accountMap = remember(state.accounts) { state.accounts.associateBy { it.id } }
  val activeAccounts = remember(state.accounts) { state.accounts.filter { it.status != "CANCELLED" } }

  // Build map of dayNumber (1..31) -> DayEventsBundle for the selected (currentYear, currentMonth)
  val daysInMonth = remember(currentYear, currentMonth) {
    Calendar.getInstance().apply {
      set(Calendar.YEAR, currentYear)
      set(Calendar.MONTH, currentMonth)
      set(Calendar.DAY_OF_MONTH, 1)
    }.getActualMaximum(Calendar.DAY_OF_MONTH)
  }

  val firstDayOffsetMondayFirst = remember(currentYear, currentMonth) {
    val cal = Calendar.getInstance().apply {
      set(Calendar.YEAR, currentYear)
      set(Calendar.MONTH, currentMonth)
      set(Calendar.DAY_OF_MONTH, 1)
    }
    val dow = cal.get(Calendar.DAY_OF_WEEK) // 1=Sun, 2=Mon..7=Sat
    if (dow == Calendar.SUNDAY) 6 else dow - 2
  }

  val monthEventsMap = remember(
    currentYear,
    currentMonth,
    daysInMonth,
    state.obligations,
    activeAccounts,
    state.movements
  ) {
    val map = mutableMapOf<Int, DayEventsBundle>()
    val ymPrefix = "%04d-%02d".format(Locale.US, currentYear, currentMonth + 1)

    for (d in 1..daysInMonth) {
      val dateIso = "%s-%02d".format(Locale.US, ymPrefix, d)
      val cal = Calendar.getInstance().apply {
        set(currentYear, currentMonth, d, 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
      }
      val dowZeroSun = cal.get(Calendar.DAY_OF_WEEK) - 1 // 0=Sun..6=Sat

      val matchingObs = state.obligations.filter { ob ->
        FinancialEngine.isObligationDueInPeriod(ob, dateIso, excludeAlreadyPaid = true)
      }

      val curYm = java.time.YearMonth.of(currentYear, currentMonth + 1)
      val cutoffs = activeAccounts.filter {
        it.type == "CREDIT" && it.cutoffDay != null &&
          FinancialEngine.resolveEffectiveDayOfMonth(curYm, it.cutoffDay) == d
      }
      val dues = activeAccounts.filter { acc ->
        when {
          acc.type == "CREDIT" -> d in FinancialEngine.creditCardCalendarPaymentDaysInMonth(acc, curYm)
          acc.isDebtType && acc.paymentDueDay != null -> FinancialEngine.resolveEffectiveDayOfMonth(curYm, acc.paymentDueDay) == d
          else -> false
        }
      }
      val movs = state.movements.filter { it.date == dateIso }

      map[d] = DayEventsBundle(
        dateIso = dateIso,
        dayNumber = d,
        scheduledObligations = matchingObs,
        cutoffAccounts = cutoffs,
        dueAccounts = dues,
        realMovements = movs
      )
    }
    map
  }

  val todayIso = remember { FinancialEngine.todayISO() }

  // Monthly totals summary
  val monthlyScheduledInc = remember(monthEventsMap) {
    monthEventsMap.values.sumOf { bundle ->
      bundle.scheduledObligations.filter { it.type == "INCOME" }.sumOf { it.amount }
    }
  }
  val monthlyScheduledExp = remember(monthEventsMap) {
    monthEventsMap.values.sumOf { bundle ->
      bundle.scheduledObligations.filter { it.type != "INCOME" }.sumOf { it.amount }
    }
  }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    item { Spacer(modifier = Modifier.height(4.dp)) }

    // 1. HEADER & QUICK JUMP NAVIGATION BAR
    item {
      FlujoAmoledCard(
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(14.dp)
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
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Icon(
                Icons.Default.CalendarMonth,
                contentDescription = null,
                tint = BluePrimaryDark,
                modifier = Modifier.size(22.dp)
              )
              Column {
                Text(
                  text = "Calendario Financiero",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.ExtraBold
                )
                Text(
                  text = "Toca cualquier día para ver el detalle completo sin recortes",
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }

            Button(
              onClick = { showGoToDatePicker = true },
              colors = ButtonDefaults.buttonColors(
                containerColor = BluePrimaryDark,
                contentColor = Color.White
              ),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
              modifier = Modifier
                .height(34.dp)
                .testTag("calendar_go_to_day_button")
            ) {
              Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(14.dp))
              Spacer(modifier = Modifier.width(4.dp))
              Text("Ir a día", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
          }

          // Quick jump controls: « ‹ [Month] [Year] [Hoy] › »
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
              QuickJumpButton(
                label = "«",
                contentDesc = "Año anterior",
                onClick = { currentYear -= 1 }
              )
              QuickJumpButton(
                label = "‹",
                contentDesc = "Mes anterior",
                onClick = {
                  if (currentMonth == 0) {
                    currentMonth = 11
                    currentYear -= 1
                  } else {
                    currentMonth -= 1
                  }
                }
              )
            }

            // Month & Year Dropdown Selectors
            Row(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              Box {
                Surface(
                  modifier = Modifier.clickable { showMonthDropdown = true },
                  shape = RoundedCornerShape(10.dp),
                  color = MaterialTheme.colorScheme.surfaceVariant,
                  border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                  Text(
                    text = "${monthNames[currentMonth]} ▾",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                  )
                }
                DropdownMenu(
                  expanded = showMonthDropdown,
                  onDismissRequest = { showMonthDropdown = false }
                ) {
                  monthNames.forEachIndexed { idx, mName ->
                    DropdownMenuItem(
                      text = { Text(mName) },
                      onClick = {
                        currentMonth = idx
                        showMonthDropdown = false
                      }
                    )
                  }
                }
              }

              Box {
                Surface(
                  modifier = Modifier.clickable { showYearDropdown = true },
                  shape = RoundedCornerShape(10.dp),
                  color = MaterialTheme.colorScheme.surfaceVariant,
                  border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                  Text(
                    text = "$currentYear ▾",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                  )
                }
                DropdownMenu(
                  expanded = showYearDropdown,
                  onDismissRequest = { showYearDropdown = false },
                  modifier = Modifier.heightIn(max = 320.dp)
                ) {
                  (2020..2100).forEach { yr ->
                    DropdownMenuItem(
                      text = {
                        Text(
                          text = yr.toString(),
                          fontWeight = if (yr == currentYear) FontWeight.ExtraBold else FontWeight.Normal,
                          color = if (yr == currentYear) BluePrimaryDark else MaterialTheme.colorScheme.onSurface
                        )
                      },
                      onClick = {
                        currentYear = yr
                        showYearDropdown = false
                      }
                    )
                  }
                }
              }

              QuickJumpButton(
                label = "Hoy",
                contentDesc = "Ir a hoy",
                highlight = true,
                onClick = {
                  val c = Calendar.getInstance()
                  currentYear = c.get(Calendar.YEAR)
                  currentMonth = c.get(Calendar.MONTH)
                }
              )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
              QuickJumpButton(
                label = "›",
                contentDesc = "Mes siguiente",
                onClick = {
                  if (currentMonth == 11) {
                    currentMonth = 0
                    currentYear += 1
                  } else {
                    currentMonth += 1
                  }
                }
              )
              QuickJumpButton(
                label = "»",
                contentDesc = "Año siguiente",
                onClick = { currentYear += 1 }
              )
            }
          }

          // Legend & Month summary
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            LegendDot(color = EmeraldAccent, text = "Ingreso (${FinancialEngine.money0(monthlyScheduledInc)})")
            LegendDot(color = RoseAccent, text = "Pago/MSI (${FinancialEngine.money0(monthlyScheduledExp)})")
            LegendDot(color = AmberAccent, text = "Corte TDC")
            LegendDot(color = VioletAccent, text = "Límite Pago")
          }
        }
      }
    }

    // 2. CALENDAR GRID CARD
    item {
      FlujoAmoledCard(
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(10.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          // Days of week header (Lun .. Dom)
          val weekDays = listOf("Lun", "Mar", "Mié", "Jue", "Vie", "Sáb", "Dom")
          Row(modifier = Modifier.fillMaxWidth()) {
            weekDays.forEach { wd ->
              Text(
                text = wd,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          val totalSlots = firstDayOffsetMondayFirst + daysInMonth
          val rows = (totalSlots + 6) / 7

          for (r in 0 until rows) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              for (c in 0 until 7) {
                val cellIndex = r * 7 + c
                val dayNum = cellIndex - firstDayOffsetMondayFirst + 1
                if (dayNum in 1..daysInMonth) {
                  val bundle = monthEventsMap[dayNum]
                  val isToday = bundle?.dateIso == todayIso
                  Box(modifier = Modifier.weight(1f)) {
                    CalendarDayCell(
                      dayNum = dayNum,
                      isToday = isToday,
                      bundle = bundle,
                      accountMap = accountMap,
                      onClick = {
                        bundle?.dateIso?.let { selectedDateIso = it }
                      }
                    )
                  }
                } else {
                  Spacer(modifier = Modifier.weight(1f).height(76.dp))
                }
              }
            }
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(72.dp)) }
  }

  // NATIVE DATE PICKER FOR "IR A DÍA"
  if (showGoToDatePicker) {
    val datePickerState = rememberDatePickerState(
      initialSelectedDateMillis = System.currentTimeMillis()
    )
    DatePickerDialog(
      onDismissRequest = { showGoToDatePicker = false },
      confirmButton = {
        Button(
          onClick = {
            val millis = datePickerState.selectedDateMillis
            if (millis != null) {
              val iso = FinancialEngine.epochMillisFromDatePickerToIso(millis)
              val parsed = FinancialEngine.parseIsoDateOrNull(iso)
              if (parsed != null) {
                currentYear = parsed.year
                currentMonth = parsed.monthValue - 1
                selectedDateIso = iso
              }
            }
            showGoToDatePicker = false
          }
        ) {
          Text("Ir y ver detalle")
        }
      },
      dismissButton = {
        TextButton(onClick = { showGoToDatePicker = false }) {
          Text("Cancelar")
        }
      }
    ) {
      DatePicker(state = datePickerState)
    }
  }

  // FLOATING DAILY DETAIL MODAL (SelectedDayDialog)
  selectedDateIso?.let { iso ->
    val parts = iso.split("-")
    val dNum = parts.getOrNull(2)?.toIntOrNull() ?: 1
    val bundle = monthEventsMap[dNum] ?: DayEventsBundle(
      dateIso = iso,
      dayNumber = dNum,
      scheduledObligations = emptyList(),
      cutoffAccounts = emptyList(),
      dueAccounts = emptyList(),
      realMovements = state.movements.filter { it.date == iso }
    )
    SelectedDayDialog(
      bundle = bundle,
      accountMap = accountMap,
      obligations = state.obligations,
      onDismiss = { selectedDateIso = null },
      onConfirmObligation = { ob ->
        onConfirmObligation(ob)
      },
      onEditObligation = { ob ->
        selectedDateIso = null
        onEditObligation(ob)
      },
      onPayDebtAccount = { acc ->
        selectedDateIso = null
        onPayDebtAccount(acc)
      },
      onCreateObligationOnDate = { dateStr ->
        selectedDateIso = null
        onNewObligationOnDate(dateStr)
      },
      onOpenAccounts = {
        selectedDateIso = null
        onOpenAccounts()
      }
    )
  }
}

@Composable
private fun QuickJumpButton(
  label: String,
  contentDesc: String,
  highlight: Boolean = false,
  onClick: () -> Unit
) {
  Surface(
    modifier = Modifier.clickable(onClick = onClick),
    shape = RoundedCornerShape(10.dp),
    color = if (highlight) BluePrimaryDark.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant,
    border = BorderStroke(
      1.dp,
      if (highlight) BluePrimaryDark else MaterialTheme.colorScheme.outline
    )
  ) {
    Text(
      text = label,
      color = if (highlight) BluePrimaryDark else MaterialTheme.colorScheme.onSurface,
      fontWeight = FontWeight.Bold,
      fontSize = 12.sp,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
    )
  }
}

@Composable
private fun LegendDot(color: Color, text: String) {
  Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(4.dp)
  ) {
    Box(
      modifier = Modifier
        .size(8.dp)
        .clip(CircleShape)
        .background(color)
    )
    Text(text = text, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
}

@Composable
private fun CalendarDayCell(
  dayNum: Int,
  isToday: Boolean,
  bundle: DayEventsBundle?,
  accountMap: Map<String, AccountEntity>,
  onClick: () -> Unit
) {
  val hasEvents = bundle != null && (
    bundle.scheduledObligations.isNotEmpty() ||
      bundle.cutoffAccounts.isNotEmpty() ||
      bundle.dueAccounts.isNotEmpty() ||
      bundle.realMovements.isNotEmpty()
    )

  Surface(
    modifier = Modifier
      .fillMaxWidth()
      .height(82.dp)
      .clickable(onClick = onClick)
      .testTag("calendar_day_$dayNum"),
    shape = RoundedCornerShape(10.dp),
    color = when {
      isToday -> BluePrimaryDark.copy(alpha = 0.14f)
      hasEvents -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
      else -> MaterialTheme.colorScheme.surface
    },
    border = BorderStroke(
      width = if (isToday) 1.5.dp else 1.dp,
      color = if (isToday) BluePrimaryDark else MaterialTheme.colorScheme.outline
    )
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(4.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text(
          text = dayNum.toString(),
          fontSize = 11.sp,
          fontWeight = if (isToday) FontWeight.ExtraBold else FontWeight.SemiBold,
          color = if (isToday) BluePrimaryDark else MaterialTheme.colorScheme.onSurface
        )
        if (bundle != null && bundle.realMovements.isNotEmpty()) {
          Box(
            modifier = Modifier
              .size(6.dp)
              .clip(CircleShape)
              .background(BluePrimaryDark)
          )
        }
      }

      if (bundle != null) {
        // Show up to 3 compact badges inside cell; full uncut info is in SelectedDayDialog
        val badges = mutableListOf<Pair<String, Color>>()

        bundle.scheduledObligations.forEach { ob ->
          val isInc = ob.type == "INCOME"
          val linkedName = ob.linkedAccountId?.let { accountMap[it]?.name }
          val tagLabel = if (!linkedName.isNullOrBlank() && !isInc) {
            "${ob.title} ($linkedName)"
          } else {
            ob.title
          }
          badges.add(tagLabel to (if (isInc) EmeraldAccent else RoseAccent))
        }
        bundle.cutoffAccounts.forEach { acc ->
          badges.add("Corte ${acc.name}" to AmberAccent)
        }
        bundle.dueAccounts.forEach { acc ->
          badges.add("Pago ${acc.name}" to VioletAccent)
        }

        badges.take(3).forEach { (label, tint) ->
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(4.dp))
              .background(tint.copy(alpha = 0.20f))
              .padding(horizontal = 3.dp, vertical = 1.dp)
          ) {
            Text(
              text = label,
              fontSize = 8.sp,
              lineHeight = 11.sp,
              fontWeight = FontWeight.Bold,
              color = tint,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
        }
        if (badges.size > 3) {
          Text(
            text = "+${badges.size - 3} más",
            fontSize = 8.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.Bold
          )
        }
      }
    }
  }
}

@Composable
private fun SelectedDayDialog(
  bundle: DayEventsBundle,
  accountMap: Map<String, AccountEntity>,
  obligations: List<ObligationEntity>,
  onDismiss: () -> Unit,
  onConfirmObligation: (ObligationEntity) -> Unit,
  onEditObligation: (ObligationEntity) -> Unit,
  onPayDebtAccount: (AccountEntity) -> Unit,
  onCreateObligationOnDate: (String) -> Unit,
  onOpenAccounts: () -> Unit
) {
  val totalScheduledInc = remember(bundle) {
    bundle.scheduledObligations.filter { it.type == "INCOME" && !it.isCutoffNotice }.sumOf { it.amount }
  }
  val totalScheduledExp = remember(bundle) {
    bundle.scheduledObligations.filter { it.type != "INCOME" && !it.isCutoffNotice }.sumOf { it.amount }
  }

  FlujoSafeModalDialog(
    title = "Detalle del día ${bundle.dateIso}",
    subtitle = "Vista completa sin recortes de pagos, cortes, ingresos y movimientos",
    onDismiss = onDismiss,
    bottomBar = {
      Button(
        onClick = { onCreateObligationOnDate(bundle.dateIso) },
        colors = ButtonDefaults.buttonColors(
          containerColor = BluePrimaryDark,
          contentColor = Color.White
        ),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("schedule_on_selected_day_button")
      ) {
        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = "+ Programar pago o ingreso en este día (${bundle.dateIso})",
          fontWeight = FontWeight.Bold,
          fontSize = 13.sp
        )
      }
    }
  ) {

        // a) Numeric summary of the day
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(14.dp),
            color = EmeraldAccent.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, EmeraldAccent.copy(alpha = 0.45f))
          ) {
            Column(modifier = Modifier.padding(12.dp)) {
              Text("INGRESOS PROGRAMADOS", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = EmeraldAccent)
              Text(
                text = FinancialEngine.money(totalScheduledInc),
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
                color = EmeraldAccent
              )
            }
          }

          Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(14.dp),
            color = RoseAccent.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, RoseAccent.copy(alpha = 0.45f))
          ) {
            Column(modifier = Modifier.padding(12.dp)) {
              Text("PAGOS / MSI DEL DÍA", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = RoseAccent)
              Text(
                text = FinancialEngine.money(totalScheduledExp),
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold,
                color = RoseAccent
              )
            }
          }
        }

        // b) Scheduled Obligations & Incomes for this day
        HorizontalDivider()
        Text(
          text = "Pagos Programados e Ingresos (${bundle.scheduledObligations.size})",
          fontWeight = FontWeight.Bold,
          fontSize = 14.sp
        )

        if (bundle.scheduledObligations.isEmpty()) {
          Text(
            text = "No hay pagos ni ingresos programados en esta fecha.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        } else {
          bundle.scheduledObligations.forEach { ob ->
            val isInc = ob.type == "INCOME"
            val linkedAcc = ob.linkedAccountId?.let { accountMap[it] }
            val isPaid = FinancialEngine.isObligationPaidThisPeriod(ob, linkedAccount = linkedAcc)

            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
              border = BorderStroke(
                1.dp,
                if (isPaid) EmeraldAccent.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outline
              ),
              shape = RoundedCornerShape(14.dp)
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.Top
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = ob.title,
                      fontWeight = FontWeight.ExtraBold,
                      fontSize = 14.sp
                    )
                    Text(
                      text = "${ob.category} • ${FinancialEngine.frequencyLabel(ob.frequency)}",
                      fontSize = 12.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                  }
                  if (ob.isCutoffNotice) {
                    Surface(
                      shape = RoundedCornerShape(8.dp),
                      color = AmberAccent.copy(alpha = 0.16f),
                      border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.5f))
                    ) {
                      Text(
                        text = "Aviso de corte",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = AmberAccent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                      )
                    }
                  } else {
                    Text(
                      text = (if (isInc) "+" else "-") + FinancialEngine.money(ob.amount),
                      fontWeight = FontWeight.ExtraBold,
                      fontSize = 15.sp,
                      color = if (isInc) EmeraldAccent else RoseAccent
                    )
                  }
                }

                // Status & Linked Account & MSI Progress badges
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Surface(
                    shape = RoundedCornerShape(50),
                    color = when {
                      ob.isCutoffNotice -> AmberAccent.copy(alpha = 0.2f)
                      isPaid -> EmeraldAccent.copy(alpha = 0.2f)
                      else -> AmberAccent.copy(alpha = 0.2f)
                    }
                  ) {
                    Text(
                      text = when {
                        ob.isCutoffNotice -> "Informativo (sin cobro)"
                        isPaid -> "Pagado / Confirmado"
                        else -> "Pendiente"
                      },
                      fontSize = 11.sp,
                      fontWeight = FontWeight.Bold,
                      color = when {
                        ob.isCutoffNotice -> AmberAccent
                        isPaid -> EmeraldAccent
                        else -> AmberAccent
                      },
                      modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                  }

                  if (linkedAcc != null) {
                    Surface(
                      shape = RoundedCornerShape(50),
                      color = BluePrimaryDark.copy(alpha = 0.18f)
                    ) {
                      Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                      ) {
                        Icon(
                          Icons.Default.CreditCard,
                          contentDescription = null,
                          tint = BluePrimaryDark,
                          modifier = Modifier.size(12.dp)
                        )
                        Text(
                          text = "Vinculado: ${linkedAcc.name}",
                          fontSize = 11.sp,
                          fontWeight = FontWeight.Bold,
                          color = BluePrimaryDark
                        )
                      }
                    }
                  }

                  if (ob.totalInstallments != null && ob.totalInstallments > 0) {
                    Text(
                      text = "MSI: ${ob.paidInstallments ?: 0}/${ob.totalInstallments}",
                      fontSize = 11.sp,
                      fontWeight = FontWeight.SemiBold,
                      color = VioletAccent
                    )
                  }
                }

                // Direct Action Buttons: Edit (and Confirm ONLY for non-cutoff items)
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.End,
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  OutlinedButton(
                    onClick = { onEditObligation(ob) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                  ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Editar", fontSize = 11.sp)
                  }
                  if (ob.isCutoffNotice) {
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(
                      onClick = onOpenAccounts,
                      contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                      modifier = Modifier.height(32.dp)
                    ) {
                      Text("Ver tarjeta", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                  } else if (!isPaid && linkedAcc?.type == "CREDIT") {
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                      onClick = { onPayDebtAccount(linkedAcc) },
                      colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldAccent,
                        contentColor = Color.White
                      ),
                      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                      modifier = Modifier
                        .height(32.dp)
                        .testTag("calendar_pay_card_${ob.id}")
                    ) {
                      Icon(Icons.Default.CreditCard, contentDescription = null, modifier = Modifier.size(14.dp))
                      Spacer(modifier = Modifier.width(4.dp))
                      Text(
                        text = "Pagar tarjeta",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                      )
                    }
                  } else if (!isPaid) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                      onClick = { onConfirmObligation(ob) },
                      colors = ButtonDefaults.buttonColors(
                        containerColor = if (isInc) EmeraldAccent else BluePrimaryDark,
                        contentColor = Color.White
                      ),
                      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                      modifier = Modifier.height(32.dp)
                    ) {
                      Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                      Spacer(modifier = Modifier.width(4.dp))
                      Text(
                        text = if (isInc) "Confirmar ingreso" else "Confirmar pago",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                      )
                    }
                  }
                }
              }
            }
          }
        }

        // c) Cutoff Dates & Payment Due Dates of Cards/Loans
        if (bundle.cutoffAccounts.isNotEmpty() || bundle.dueAccounts.isNotEmpty()) {
          HorizontalDivider()
          Text(
            text = "Cortes y Fechas Límite de Tarjetas / Préstamos",
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp
          )

          bundle.cutoffAccounts.forEach { acc ->
            Card(
              colors = CardDefaults.cardColors(containerColor = AmberAccent.copy(alpha = 0.12f)),
              border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.5f)),
              shape = RoundedCornerShape(12.dp)
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "Fecha de Corte: ${acc.name}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = AmberAccent
                  )
                  Text(
                    text = "Aviso de corte • Fecha límite: ${FinancialEngine.creditDueRuleSummaryLabel(acc, bundle.dateIso)} (sin cobro hoy)",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
                OutlinedButton(
                  onClick = onOpenAccounts,
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                  modifier = Modifier.height(32.dp)
                ) {
                  Text("Ver tarjeta", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
              }
            }
          }

          bundle.dueAccounts.forEach { acc ->
            Card(
              colors = CardDefaults.cardColors(containerColor = VioletAccent.copy(alpha = 0.12f)),
              border = BorderStroke(1.dp, VioletAccent.copy(alpha = 0.5f)),
              shape = RoundedCornerShape(12.dp)
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  val occupiedPesos = FinancialEngine.creditOccupiedCents(acc, obligations) / 100.0
                  val msiPesos = if (acc.type == "CREDIT") {
                    FinancialEngine.msiRemainingPrincipalCents(obligations, acc.id) / 100.0
                  } else 0.0
                  Text(
                    text = "⏰ Fecha Límite de Pago: ${acc.name}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = VioletAccent
                  )
                  Text(
                    text = if (msiPesos > 0.0) {
                      "Crédito ocupado: ${FinancialEngine.money(occupiedPesos)} (Saldo ${FinancialEngine.money0(max(0.0, acc.balance))} + MSI ${FinancialEngine.money0(msiPesos)})"
                    } else {
                      "Saldo pendiente: ${FinancialEngine.money(occupiedPesos)}"
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
                Button(
                  onClick = { onPayDebtAccount(acc) },
                  colors = ButtonDefaults.buttonColors(containerColor = VioletAccent, contentColor = Color.White),
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                  modifier = Modifier.height(32.dp)
                ) {
                  Text("Abonar", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
              }
            }
          }
        }

        // d) Real Movements registered on this date
        HorizontalDivider()
        Text(
          text = "Movimientos reales registrados en esta fecha (${bundle.realMovements.size})",
          fontWeight = FontWeight.Bold,
          fontSize = 14.sp
        )
        if (bundle.realMovements.isEmpty()) {
          Text(
            text = "Sin movimientos registrados en este día.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        } else {
          bundle.realMovements.forEach { mov ->
            val accName = accountMap[mov.accountId]?.name ?: "Cuenta"
            val isInc = mov.type == "INCOME"
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(mov.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                  Text(
                    "${mov.category} • $accName • ${FinancialEngine.movementTypeLabel(mov.type)}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
                Text(
                  text = (if (isInc) "+" else "-") + FinancialEngine.money(mov.amount),
                  fontWeight = FontWeight.Bold,
                  fontSize = 13.sp,
                  color = if (isInc) EmeraldAccent else RoseAccent
                )
              }
            }
          }
        }
  }
}
