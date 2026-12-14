package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.rememberDatePickerState
import com.example.data.local.AccountCategoryEntity
import com.example.data.local.AccountEntity
import com.example.data.local.CreditCardPaymentReceiptEntity
import com.example.data.local.GoalEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.domain.Cents
import com.example.domain.FinancialEngine
import com.example.domain.Money
import com.example.domain.formatMxn
import com.example.domain.toCents
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AccountFormDialog(
  initialAccount: AccountEntity?,
  accountCategories: List<AccountCategoryEntity>,
  onDismiss: () -> Unit,
  onSave: (AccountEntity, Boolean, Boolean, String, Boolean) -> Unit,
  onAddCategory: (String, String, String, String) -> Unit,
  onDeleteCategory: (String) -> Unit
) {
  val isNew = initialAccount == null
  val accountId = remember { initialAccount?.id ?: FinancialEngine.uid() }

  var name by remember { mutableStateOf(initialAccount?.name ?: "") }
  var bankName by remember { mutableStateOf(initialAccount?.bankName ?: "BBVA") }
  var type by remember { mutableStateOf(initialAccount?.type ?: "DEBIT") }
  var balance by remember { mutableStateOf(initialAccount?.balance?.toString() ?: "0") }
  var creditLimit by remember { mutableStateOf(initialAccount?.creditLimit?.toString() ?: "20000") }
  var cutoffDay by remember { mutableStateOf(initialAccount?.cutoffDay?.toString() ?: "15") }
  val initialDueRuleMode = if (
    initialAccount?.type == "CREDIT" &&
    initialAccount.paymentDueDaysAfterCutoff != null &&
    initialAccount.paymentDueDaysAfterCutoff in 1..31
  ) {
    "AFTER_CUTOFF"
  } else {
    "FIXED_DAY"
  }
  var dueDateRuleMode by remember { mutableStateOf(initialDueRuleMode) }
  var paymentDueDay by remember { mutableStateOf(initialAccount?.paymentDueDay?.toString() ?: "5") }
  var paymentDueDaysAfterCutoff by remember {
    mutableStateOf(initialAccount?.paymentDueDaysAfterCutoff?.toString() ?: "13")
  }
  var minimumPaymentFixed by remember {
    mutableStateOf(
      initialAccount?.minimumPaymentFixed?.let { v ->
        if (v % 1.0 == 0.0) v.toLong().toString() else String.format(Locale.US, "%.2f", v)
      } ?: ""
    )
  }
  var totalOriginal by remember { mutableStateOf(initialAccount?.totalOriginal?.toString() ?: "15000") }
  var monthlyPayment by remember {
    mutableStateOf(
      initialAccount?.monthlyPayment?.toString()
        ?: if (initialAccount?.type == "CREDIT") "" else "1250"
    )
  }
  var endDate by remember { mutableStateOf(initialAccount?.endDate ?: "") }
  var apr by remember { mutableStateOf(initialAccount?.apr?.toString() ?: "0") }
  var color by remember { mutableStateOf(initialAccount?.color ?: "#2563EB") }
  var showCustomColorPanel by remember { mutableStateOf(false) }
  var showFineRgbSliders by remember { mutableStateOf(false) }

  // Checkbox & category for auto-creating/updating scheduled payment on CREDIT, LOAN and DEPARTMENTAL_CREDIT
  var autoSyncObligation by remember(type) {
    mutableStateOf(type in listOf("CREDIT", "LOAN", "DEPARTMENTAL_CREDIT"))
  }
  var autoSyncCutoffReminder by remember(type) {
    mutableStateOf(false)
  }
  val myCats = remember(accountCategories, accountId) {
    accountCategories.filter { it.accountId == accountId }
  }
  val defaultLoanCat = if (type == "DEPARTMENTAL_CREDIT") "Crédito departamental" else "Deudas / MSI"
  var syncObligationCategory by remember(myCats, type) {
    mutableStateOf(myCats.firstOrNull()?.name ?: defaultLoanCat)
  }

  val initialParsedColor = remember(color) { FinancialEngine.parseHexColor(color) }
  val initialHsv = remember(color) { FinancialEngine.colorToHsv(initialParsedColor) }
  var selectedHue by remember { mutableFloatStateOf(initialHsv[0]) }
  var redSlider by remember(color) { mutableFloatStateOf((initialParsedColor.red * 255f).coerceIn(0f, 255f)) }
  var greenSlider by remember(color) { mutableFloatStateOf((initialParsedColor.green * 255f).coerceIn(0f, 255f)) }
  var blueSlider by remember(color) { mutableFloatStateOf((initialParsedColor.blue * 255f).coerceIn(0f, 255f)) }
  var hexInput by remember(color) { mutableStateOf(color.uppercase(Locale.US)) }

  fun applyHexColor(newHex: String, updateHue: Boolean = true) {
    val cleanHex = newHex.uppercase(Locale.US)
    color = cleanHex
    hexInput = cleanHex
    val parsed = FinancialEngine.parseHexColor(cleanHex)
    redSlider = (parsed.red * 255f).coerceIn(0f, 255f)
    greenSlider = (parsed.green * 255f).coerceIn(0f, 255f)
    blueSlider = (parsed.blue * 255f).coerceIn(0f, 255f)
    if (updateHue) {
      selectedHue = FinancialEngine.colorToHsv(parsed)[0]
    }
  }

  fun updateColorFromSliders(r: Float, g: Float, b: Float) {
    val hex = "#%02X%02X%02X".format(
      Locale.US,
      r.roundToInt().coerceIn(0, 255),
      g.roundToInt().coerceIn(0, 255),
      b.roundToInt().coerceIn(0, 255)
    )
    applyHexColor(hex, updateHue = true)
  }

  var newCatName by remember { mutableStateOf("") }
  var newCatType by remember { mutableStateOf("EXPENSE") }
  var newCatIcon by remember { mutableStateOf("Tag") }

  val colorOptions = listOf(
    "#2563EB", "#10B981", "#8B5CF6", "#EC4899", "#F59E0B", "#EF4444",
    "#06B6D4", "#14B8A6", "#6366F1", "#D946EF", "#F97316", "#84CC16",
    "#0EA5E9", "#E11D48", "#A855F7", "#22C55E", "#EAB308", "#FFEE53",
    "#0F172A", "#64748B"
  )

  val types = listOf(
    "DEBIT" to "Débito / Nómina",
    "CASH" to "Efectivo",
    "CREDIT" to "Tarjeta Crédito",
    "LOAN" to "Préstamo Personal",
    "DEPARTMENTAL_CREDIT" to "Crédito Departamental"
  )

  FlujoSafeModalDialog(
    title = if (isNew) "Nueva cuenta o préstamo" else "Editar cuenta",
    subtitle = when (type) {
      "DEPARTMENTAL_CREDIT" -> "Crédito fijo de tienda: se puede vincular automáticamente con Pagos Programados"
      "CREDIT" -> "Tarjeta de crédito: permite programar recordatorios de fecha límite de pago y corte"
      else -> "Configura los datos, categorías y color distintivo de tu cuenta"
    },
    onDismiss = onDismiss,
    footer = {
      TextButton(onClick = onDismiss) {
        Text("Cancelar")
      }
      Spacer(modifier = Modifier.width(8.dp))
      Button(
        onClick = {
          val parsedCutoffDay = if (type == "CREDIT") cutoffDay.toIntOrNull()?.coerceIn(1, 31) else null
          val parsedFixedDueDay = when {
            type == "CREDIT" && dueDateRuleMode == "FIXED_DAY" ->
              paymentDueDay.toIntOrNull()?.coerceIn(1, 31)
            type in listOf("LOAN", "DEPARTMENTAL_CREDIT") ->
              paymentDueDay.toIntOrNull()?.coerceIn(1, 31)
            else -> null
          }
          val parsedAfterCutoffDays = if (type == "CREDIT" && dueDateRuleMode == "AFTER_CUTOFF") {
            paymentDueDaysAfterCutoff.toIntOrNull()?.coerceIn(1, 31)
          } else {
            null
          }
          val parsedMinimumFixed = if (type == "CREDIT") {
            Money.parseDecimalInput(minimumPaymentFixed)?.takeIf { it >= 0.0 }
          } else {
            null
          }
          val entity = AccountEntity(
            id = accountId,
            name = name.ifBlank { "$bankName ${FinancialEngine.accountTypeLabel(type)}" },
            bankName = bankName,
            type = type,
            balance = Money.parseDecimalInput(balance) ?: 0.0,
            totalOriginal = if (type in listOf("LOAN", "DEPARTMENTAL_CREDIT")) Money.parseDecimalInput(totalOriginal) else null,
            monthlyPayment = if (type in listOf("CREDIT", "LOAN", "DEPARTMENTAL_CREDIT")) Money.parseDecimalInput(monthlyPayment) else null,
            creditLimit = if (type == "CREDIT") Money.parseDecimalInput(creditLimit) else null,
            cutoffDay = parsedCutoffDay,
            paymentDueDay = parsedFixedDueDay,
            paymentDueDaysAfterCutoff = parsedAfterCutoffDays,
            minimumPaymentFixed = parsedMinimumFixed,
            endDate = endDate.takeIf { it.isNotBlank() && FinancialEngine.isValidIsoDate(it) },
            apr = if (type in listOf("CREDIT", "LOAN", "DEPARTMENTAL_CREDIT")) Money.parseDecimalInput(apr)?.coerceIn(0.0, 200.0) else null,
            color = color,
            status = initialAccount?.status ?: "ACTIVE"
          )
          val isDebtSyncType = type in listOf("CREDIT", "LOAN", "DEPARTMENTAL_CREDIT")
          val shouldAutoSync = isDebtSyncType && autoSyncObligation
          val shouldSyncCutoff = (type == "CREDIT") && autoSyncCutoffReminder
          onSave(entity, isNew, shouldAutoSync, syncObligationCategory, shouldSyncCutoff)
          onDismiss()
        },
        colors = ButtonDefaults.buttonColors(containerColor = BluePrimaryDark, contentColor = Color.White),
        modifier = Modifier.testTag("save_account_button")
      ) {
        Text("Guardar cuenta", fontWeight = FontWeight.Bold)
      }
    }
  ) {
    Text("Tipo de cuenta", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      types.forEach { (key, label) ->
        FilterChip(
          selected = type == key,
          onClick = {
            val prevType = type
            type = key
            if (key == "CREDIT" && prevType != "CREDIT" && initialAccount == null) {
              monthlyPayment = ""
            } else if (key in listOf("LOAN", "DEPARTMENTAL_CREDIT") && monthlyPayment.isBlank()) {
              monthlyPayment = "1250"
            }
          },
          label = { Text(label, fontSize = 12.sp) }
        )
      }
    }

    if (type == "DEPARTMENTAL_CREDIT") {
      Surface(
        shape = RoundedCornerShape(10.dp),
        color = AmberAccent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.45f))
      ) {
        Text(
          text = "Nota: El Crédito Departamental representa un artículo o saldo fijo adquirido a crédito. Solo aparecerá en este apartado de Cuentas y cuando registres un abono para liquidarlo.",
          fontSize = 11.sp,
          lineHeight = 15.sp,
          color = AmberAccent,
          modifier = Modifier.padding(10.dp)
        )
      }
    }

    OutlinedTextField(
      value = name,
      onValueChange = { name = it },
      label = { Text("Nombre (ej. Nómina BBVA, Tarjeta Nu, Liverpool)") },
      modifier = Modifier.fillMaxWidth().testTag("account_name_input"),
      singleLine = true
    )

    var bankMenuExpanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
      expanded = bankMenuExpanded,
      onExpandedChange = { bankMenuExpanded = !bankMenuExpanded }
    ) {
      OutlinedTextField(
        value = bankName,
        onValueChange = { bankName = it },
        label = { Text("Banco / Institución") },
        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = bankMenuExpanded) },
        modifier = Modifier
          .menuAnchor(MenuAnchorType.PrimaryEditable)
          .fillMaxWidth(),
        singleLine = true
      )
      ExposedDropdownMenu(
        expanded = bankMenuExpanded,
        onDismissRequest = { bankMenuExpanded = false }
      ) {
        FinancialEngine.BANK_PRESETS.forEach { preset ->
          DropdownMenuItem(
            text = { Text(preset) },
            onClick = {
              bankName = preset
              bankMenuExpanded = false
            }
          )
        }
      }
    }

    val balanceLabel = when (type) {
      "CREDIT" -> "Deuda actual usada ($)"
      "LOAN", "DEPARTMENTAL_CREDIT" -> "Saldo pendiente por pagar ($)"
      else -> "Saldo disponible actual ($)"
    }

    OutlinedTextField(
      value = balance,
      onValueChange = { balance = it },
      label = { Text(balanceLabel) },
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
      modifier = Modifier.fillMaxWidth().testTag("account_balance_input"),
      singleLine = true
    )

    if (type == "CREDIT") {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = creditLimit,
          onValueChange = { creditLimit = it },
          label = { Text("Límite crédito ($)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          modifier = Modifier.weight(1f),
          singleLine = true
        )
        OutlinedTextField(
          value = apr,
          onValueChange = { apr = it },
          label = { Text("CAT / Tasa anual %") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          modifier = Modifier.weight(1f),
          singleLine = true
        )
      }
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = cutoffDay,
          onValueChange = { cutoffDay = it },
          label = { Text("Día de corte (1-31)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier.weight(1f).testTag("credit_cutoff_day_input"),
          singleLine = true
        )
        if (dueDateRuleMode == "FIXED_DAY") {
          OutlinedTextField(
            value = paymentDueDay,
            onValueChange = { paymentDueDay = it },
            label = { Text("Día límite pago (1-31)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f).testTag("credit_payment_due_day_input"),
            singleLine = true
          )
        } else {
          OutlinedTextField(
            value = paymentDueDaysAfterCutoff,
            onValueChange = { paymentDueDaysAfterCutoff = it },
            label = { Text("Días después del corte") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f).testTag("credit_payment_due_days_after_cutoff_input"),
            singleLine = true
          )
        }
      }
      Text(
        text = "Regla de fecha límite de pago",
        fontSize = 11.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        FilterChip(
          selected = dueDateRuleMode == "FIXED_DAY",
          onClick = { dueDateRuleMode = "FIXED_DAY" },
          label = { Text("Día fijo", fontSize = 12.sp) },
          modifier = Modifier.testTag("credit_due_rule_fixed_chip")
        )
        FilterChip(
          selected = dueDateRuleMode == "AFTER_CUTOFF",
          onClick = { dueDateRuleMode = "AFTER_CUTOFF" },
          label = { Text("Días después del corte", fontSize = 12.sp) },
          modifier = Modifier.testTag("credit_due_rule_after_cutoff_chip")
        )
      }
      val previewTodayIso = remember { FinancialEngine.todayISO() }
      val previewCutoffInt = cutoffDay.toIntOrNull()?.coerceIn(1, 31)
      val previewFixedInt = if (dueDateRuleMode == "FIXED_DAY") paymentDueDay.toIntOrNull()?.coerceIn(1, 31) else null
      val previewAfterInt = if (dueDateRuleMode == "AFTER_CUTOFF") paymentDueDaysAfterCutoff.toIntOrNull()?.coerceIn(1, 31) else null
      if (previewCutoffInt != null && (previewFixedInt != null || previewAfterInt != null)) {
        val lastCut = FinancialEngine.lastCutoffDate(previewCutoffInt, previewTodayIso)
        val effectiveDue = FinancialEngine.effectiveDueDateFromCutoffDate(
          cutoffDate = lastCut,
          paymentDueDay = previewFixedInt,
          paymentDueDaysAfterCutoff = previewAfterInt
        )
        val cutShort = FinancialEngine.formatShortDayMonth(lastCut.toString())
        val dueShort = FinancialEngine.formatShortDayMonth(effectiveDue.toString())
        Text(
          text = "Corte $cutShort → límite $dueShort",
          fontSize = 11.5.sp,
          fontWeight = FontWeight.SemiBold,
          color = BluePrimaryDark,
          modifier = Modifier.testTag("credit_effective_due_helper_text")
        )
      }
      OutlinedTextField(
        value = minimumPaymentFixed,
        onValueChange = { minimumPaymentFixed = it },
        label = { Text("Pago mínimo fijo ($) (opcional, vacío = porcentaje)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth().testTag("credit_minimum_payment_fixed_input"),
        singleLine = true
      )
      OutlinedTextField(
        value = monthlyPayment,
        onValueChange = { monthlyPayment = it },
        label = { Text("Pago mensual fijo ($) (opcional, vacío = pago sin intereses)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth().testTag("credit_monthly_payment_input"),
        singleLine = true
      )
      FlujoDatePickerField(
        value = endDate,
        label = "Posible fecha del fin del crédito (opcional)",
        onDateSelectedIso = { endDate = it },
        fieldTestTag = "credit_end_date_input",
        allowClear = true
      )
    }

    if (type == "LOAN" || type == "DEPARTMENTAL_CREDIT") {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = totalOriginal,
          onValueChange = { totalOriginal = it },
          label = { Text("Monto original ($)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          modifier = Modifier.weight(1f),
          singleLine = true
        )
        OutlinedTextField(
          value = monthlyPayment,
          onValueChange = { monthlyPayment = it },
          label = { Text("Abono mensual ($)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          modifier = Modifier.weight(1f),
          singleLine = true
        )
      }
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = paymentDueDay,
          onValueChange = { paymentDueDay = it },
          label = { Text("Día de pago (1-31)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier.weight(1f),
          singleLine = true
        )
        OutlinedTextField(
          value = apr,
          onValueChange = { apr = it },
          label = { Text("Tasa anual %") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          modifier = Modifier.weight(1f),
          singleLine = true
        )
      }
      FlujoDatePickerField(
        value = endDate,
        label = "Posible fecha del fin del crédito (opcional)",
        onDateSelectedIso = { endDate = it },
        fieldTestTag = "account_end_date_input",
        allowClear = true
      )
    }

    if (type in listOf("CREDIT", "LOAN", "DEPARTMENTAL_CREDIT")) {
      // Checkbox to auto-create / update linked scheduled payment in Obligations
      val syncCatOptions = remember(myCats, accountCategories, type) {
        val own = myCats.map { it.name }
        val other = accountCategories.filter { it.type == "EXPENSE" }.map { it.name }
        (own + listOf(defaultLoanCat) + other + listOf("Sin categoría")).distinct()
      }
      LaunchedEffect(myCats) {
        if (myCats.isNotEmpty() && syncObligationCategory == defaultLoanCat) {
          syncObligationCategory = myCats.first().name
        }
      }

      val fixedMonthlyVal = Money.parseDecimalInput(monthlyPayment)?.takeIf { it > 0.0 }
      val previewPaymentSubtitle = if (type == "CREDIT") {
        val amtDesc = if (fixedMonthlyVal != null) {
          "Monto mensual fijo: $${monthlyPayment}"
        } else {
          "Usa el pago para no generar intereses calculado"
        }
        val dueDesc = if (dueDateRuleMode == "AFTER_CUTOFF") {
          "Fecha límite: ${paymentDueDaysAfterCutoff.ifBlank { "13" }} días después del corte"
        } else {
          "Día límite de pago: ${paymentDueDay.ifBlank { "5" }} de cada mes"
        }
        "$amtDesc • $dueDesc" +
          if (endDate.isNotBlank()) " (Fin: $endDate)" else ""
      } else {
        "Vincula automáticamente la cuota de $${monthlyPayment.ifBlank { "0" }} el día ${paymentDueDay.ifBlank { "15" }} de cada mes" +
          if (endDate.isNotBlank()) " (Fin: $endDate)" else ""
      }

      Surface(
        shape = RoundedCornerShape(12.dp),
        color = BluePrimaryDark.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, BluePrimaryDark.copy(alpha = 0.45f))
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clickable { autoSyncObligation = !autoSyncObligation }
              .testTag("auto_sync_obligation_checkbox_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            androidx.compose.material3.Checkbox(
              checked = autoSyncObligation,
              onCheckedChange = { autoSyncObligation = it }
            )
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = if (type == "CREDIT") {
                  "Auto-crear / actualizar pago programado (Fecha límite de pago)"
                } else {
                  "Auto-crear / actualizar en Pagos Programados"
                },
                fontWeight = FontWeight.ExtraBold,
                fontSize = 12.sp,
                color = BluePrimaryDark
              )
              Text(
                text = previewPaymentSubtitle,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          if (type == "CREDIT") {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .clickable { autoSyncCutoffReminder = !autoSyncCutoffReminder }
                .testTag("auto_sync_cutoff_checkbox_row"),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              androidx.compose.material3.Checkbox(
                checked = autoSyncCutoffReminder,
                onCheckedChange = { autoSyncCutoffReminder = it }
              )
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "Agregar también recordatorio para la Fecha de Corte (día ${cutoffDay.ifBlank { "15" }})",
                  fontWeight = FontWeight.Bold,
                  fontSize = 12.sp,
                  color = AmberAccent
                )
                Text(
                  text = "Te enviará notificación push anticipada del corte mensual de tu tarjeta",
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }
          }

          if (autoSyncObligation || (type == "CREDIT" && autoSyncCutoffReminder)) {
            FlujoOptionDropdownSelector(
              label = "Categoría para el pago programado:",
              options = syncCatOptions.map { it to it },
              selectedKey = syncObligationCategory,
              onSelectKey = { syncObligationCategory = it }
            )
          }
        }
      }
    }

    // EXTENDED PALETTE + VISUAL HEX COLOR GENERATOR
    val activeBrandColor = FinancialEngine.parseHexColor(color)
    val onActiveBrandColor = FinancialEngine.contentColorForBackground(activeBrandColor)
    val readableActiveColor = FinancialEngine.readableAccentColor(activeBrandColor, false)

    Surface(
      shape = RoundedCornerShape(14.dp),
      color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
      border = BorderStroke(1.dp, readableActiveColor.copy(alpha = 0.65f))
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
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
                .size(26.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(activeBrandColor)
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(7.dp)),
              contentAlignment = Alignment.Center
            ) {
              Icon(
                Icons.Default.Check,
                contentDescription = null,
                tint = onActiveBrandColor,
                modifier = Modifier.size(14.dp)
              )
            }
            Column {
              Text("Color distintivo de la cuenta", fontSize = 12.sp, fontWeight = FontWeight.Bold)
              Text(
                text = "${color.uppercase(Locale.US)} • ${if (activeBrandColor.luminance() > 0.50f) "Texto oscuro auto." else "Texto claro auto."}",
                fontSize = 11.sp,
                color = readableActiveColor,
                fontWeight = FontWeight.Bold
              )
            }
          }

          OutlinedButton(
            onClick = { showCustomColorPanel = !showCustomColorPanel },
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.height(32.dp)
          ) {
            Icon(Icons.Default.Palette, contentDescription = null, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(
              text = if (showCustomColorPanel) "Ocultar generador" else "Generador Hex",
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              softWrap = false
            )
          }
        }

        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          colorOptions.forEach { c ->
            val parsed = FinancialEngine.parseHexColor(c)
            val isSelected = color.equals(c, ignoreCase = true)
            val onSwatch = FinancialEngine.contentColorForBackground(parsed)
            Box(
              modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(parsed)
                .border(
                  width = if (isSelected) 2.5.dp else 1.dp,
                  color = if (isSelected) onSwatch else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                  shape = CircleShape
                )
                .clickable {
                  applyHexColor(c, updateHue = true)
                },
              contentAlignment = Alignment.Center
            ) {
              if (isSelected) {
                Icon(Icons.Default.Check, contentDescription = null, tint = onSwatch, modifier = Modifier.size(15.dp))
              }
            }
          }
        }

        if (showCustomColorPanel) {
          HorizontalDivider()

          // Live Full Color Preview Banner with Automatic Smart Contrast
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .clip(RoundedCornerShape(10.dp))
              .background(activeBrandColor)
              .border(1.dp, onActiveBrandColor.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
              .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
          ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
              Text(
                text = "${name.ifBlank { bankName }} • Vista previa (${color.uppercase(Locale.US)})",
                color = onActiveBrandColor,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 12.sp
              )
              Text(
                text = if (activeBrandColor.luminance() > 0.50f) {
                  "Contraste inteligente: Texto oscuro sobre fondo claro"
                } else {
                  "Contraste inteligente: Texto blanco sobre fondo intenso"
                },
                color = onActiveBrandColor.copy(alpha = 0.85f),
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp
              )
            }
          }

          // 1. Touch-Interactive Hue Spectrum Bar (0° - 360°)
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Text(
                text = "1. Desliza por el espectro de color",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
              Text(
                text = "Matiz ${selectedHue.roundToInt()}°",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = readableActiveColor
              )
            }

            val rainbowColors = remember {
              com.example.ui.theme.HueSpectrumColors
            }

            Box(
              modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .clip(RoundedCornerShape(50))
                .background(Brush.horizontalGradient(rainbowColors))
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(50)),
              contentAlignment = Alignment.Center
            ) {
              Slider(
                value = selectedHue,
                onValueChange = { newHue ->
                  selectedHue = newHue
                  val newHex = FinancialEngine.hsvToHex(newHue, 0.85f, 0.92f)
                  applyHexColor(newHex, updateHue = false)
                },
                valueRange = 0f..360f,
                colors = SliderDefaults.colors(
                  thumbColor = Color.White,
                  activeTrackColor = Color.Transparent,
                  inactiveTrackColor = Color.Transparent
                ),
                modifier = Modifier.fillMaxWidth()
              )
            }
          }

          // 2. 12-Shade Tone Grid for the Selected Hue
          val hueShades = remember(selectedHue.roundToInt()) {
            FinancialEngine.generateShadesForHue(selectedHue)
          }
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
              text = "2. Elige el tono exacto (claro, vibrante u oscuro)",
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              hueShades.forEach { shadeHex ->
                val shadeColor = FinancialEngine.parseHexColor(shadeHex)
                val onShade = FinancialEngine.contentColorForBackground(shadeColor)
                val isShadeSelected = color.equals(shadeHex, ignoreCase = true)
                Surface(
                  modifier = Modifier
                    .height(32.dp)
                    .clickable {
                      applyHexColor(shadeHex, updateHue = false)
                    },
                  shape = RoundedCornerShape(8.dp),
                  color = shadeColor,
                  border = BorderStroke(
                    width = if (isShadeSelected) 2.dp else 1.dp,
                    color = if (isShadeSelected) onShade else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                  )
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                  ) {
                    if (isShadeSelected) {
                      Icon(
                        Icons.Default.Check,
                        contentDescription = null,
                        tint = onShade,
                        modifier = Modifier.size(12.dp)
                      )
                    }
                    Text(
                      text = shadeHex,
                      fontSize = 11.sp,
                      fontWeight = FontWeight.Bold,
                      color = onShade,
                      maxLines = 1,
                      softWrap = false
                    )
                  }
                }
              }
            }
          }

          // 3. Random Color Generator + Direct Hex Input
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            OutlinedTextField(
              value = hexInput,
              onValueChange = { raw ->
                val cleaned = if (raw.startsWith("#")) raw.take(7) else "#${raw.take(6)}"
                hexInput = cleaned.uppercase(Locale.US)
                if (cleaned.length == 7) {
                  applyHexColor(cleaned, updateHue = true)
                }
              },
              label = { Text("Código Hex (#RRGGBB)") },
              modifier = Modifier.weight(1f),
              singleLine = true
            )

            OutlinedButton(
              onClick = {
                val randomHex = FinancialEngine.randomVibrantHex()
                applyHexColor(randomHex, updateHue = true)
              },
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
              modifier = Modifier.padding(top = 6.dp)
            ) {
              Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = "Aleatorio",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
              )
            }
          }

          // Optional Fine RGB Sliders Toggle
          TextButton(
            onClick = { showFineRgbSliders = !showFineRgbSliders },
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
          ) {
            Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = if (showFineRgbSliders) "Ocultar ajuste fino RGB" else "Mostrar ajuste fino RGB (opcional)",
              fontSize = 11.sp,
              fontWeight = FontWeight.SemiBold
            )
          }

          if (showFineRgbSliders) {
            // Red Slider
            Column {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                Text("Rojo (R)", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = RoseAccent)
                Text("${redSlider.roundToInt()}", fontSize = 11.sp, fontWeight = FontWeight.Bold)
              }
              Slider(
                value = redSlider,
                onValueChange = {
                  redSlider = it
                  updateColorFromSliders(redSlider, greenSlider, blueSlider)
                },
                valueRange = 0f..255f,
                colors = SliderDefaults.colors(thumbColor = RoseAccent, activeTrackColor = RoseAccent)
              )
            }

            // Green Slider
            Column {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                Text("Verde (G)", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = EmeraldAccent)
                Text("${greenSlider.roundToInt()}", fontSize = 11.sp, fontWeight = FontWeight.Bold)
              }
              Slider(
                value = greenSlider,
                onValueChange = {
                  greenSlider = it
                  updateColorFromSliders(redSlider, greenSlider, blueSlider)
                },
                valueRange = 0f..255f,
                colors = SliderDefaults.colors(thumbColor = EmeraldAccent, activeTrackColor = EmeraldAccent)
              )
            }

            // Blue Slider
            Column {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                Text("Azul (B)", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = BluePrimaryDark)
                Text("${blueSlider.roundToInt()}", fontSize = 11.sp, fontWeight = FontWeight.Bold)
              }
              Slider(
                value = blueSlider,
                onValueChange = {
                  blueSlider = it
                  updateColorFromSliders(redSlider, greenSlider, blueSlider)
                },
                valueRange = 0f..255f,
                colors = SliderDefaults.colors(thumbColor = BluePrimaryDark, activeTrackColor = BluePrimaryDark)
              )
            }
          }
        }
      }
    }

    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
    Text(
      "Categorías personalizadas de esta cuenta",
      fontWeight = FontWeight.SemiBold,
      fontSize = 13.sp
    )
    Text(
      text = "Selecciona categorías ya creadas en el Gestor de Categorías o crea una nueva para esta cuenta:",
      fontSize = 11.sp,
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    if (myCats.isNotEmpty()) {
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        myCats.forEach { cat ->
          Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              Icon(
                imageVector = IconMapper.getIcon(cat.icon),
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = if (cat.type == "INCOME") EmeraldAccent else BluePrimaryDark
              )
              Text(cat.name, fontSize = 11.sp)
              Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "Eliminar categoría",
                modifier = Modifier
                  .size(14.dp)
                  .clickable { onDeleteCategory(cat.id) }
              )
            }
          }
        }
      }
    }

    // Dropdown to select existing categories already created in the Category Manager
    val existingManagerCats = remember(accountCategories, myCats) {
      val currentNames = myCats.map { it.name.lowercase(Locale.US) }.toSet()
      val uniqueFromManager = accountCategories
        .distinctBy { "${it.name.lowercase(Locale.US)}_${it.type}" }
        .filter { it.name.lowercase(Locale.US) !in currentNames }
      uniqueFromManager
    }

    if (existingManagerCats.isNotEmpty()) {
      var existingCatMenuExpanded by remember { mutableStateOf(false) }
      ExposedDropdownMenuBox(
        expanded = existingCatMenuExpanded,
        onExpandedChange = { existingCatMenuExpanded = !existingCatMenuExpanded }
      ) {
        OutlinedTextField(
          value = "",
          onValueChange = {},
          readOnly = true,
          placeholder = {
            Text(
              "Elegir categoría existente del Gestor (${existingManagerCats.size} disponibles)…",
              fontSize = 12.sp
            )
          },
          label = { Text("Vincular categoría ya creada en el Gestor") },
          trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = existingCatMenuExpanded) },
          modifier = Modifier
            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
            .fillMaxWidth()
            .testTag("pick_existing_manager_category"),
          singleLine = true
        )
        ExposedDropdownMenu(
          expanded = existingCatMenuExpanded,
          onDismissRequest = { existingCatMenuExpanded = false }
        ) {
          existingManagerCats.forEach { existingCat ->
            DropdownMenuItem(
              leadingIcon = {
                Icon(
                  imageVector = IconMapper.getIcon(existingCat.icon),
                  contentDescription = null,
                  tint = if (existingCat.type == "INCOME") EmeraldAccent else BluePrimaryDark,
                  modifier = Modifier.size(18.dp)
                )
              },
              text = {
                Text(
                  text = "${existingCat.name} (${if (existingCat.type == "INCOME") "Ingreso" else "Gasto"})",
                  fontSize = 13.sp,
                  fontWeight = FontWeight.SemiBold
                )
              },
              onClick = {
                onAddCategory(accountId, existingCat.name, existingCat.type, existingCat.icon)
                syncObligationCategory = existingCat.name
                existingCatMenuExpanded = false
              }
            )
          }
        }
      }
    }

    // Create new custom category input (preserved)
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      OutlinedTextField(
        value = newCatName,
        onValueChange = { newCatName = it },
        label = { Text("Crear nueva categoría") },
        modifier = Modifier.weight(1f),
        singleLine = true
      )
      FilterChip(
        selected = newCatType == "INCOME",
        onClick = { newCatType = if (newCatType == "EXPENSE") "INCOME" else "EXPENSE" },
        label = { Text(if (newCatType == "INCOME") "Ingreso" else "Gasto", fontSize = 11.sp) }
      )
      IconButton(
        onClick = {
          if (newCatName.isNotBlank()) {
            val trimmed = newCatName.trim()
            onAddCategory(accountId, trimmed, newCatType, newCatIcon)
            syncObligationCategory = trimmed
            newCatName = ""
          }
        }
      ) {
        Icon(Icons.Default.Add, contentDescription = "Agregar categoría")
      }
    }
  }
}

@Composable
fun PayCardDialog(
  debtAccount: AccountEntity,
  liquidAccounts: List<AccountEntity>,
  accountCategories: List<AccountCategoryEntity> = emptyList(),
  obligations: List<ObligationEntity> = emptyList(),
  movements: List<MovementEntity> = emptyList(),
  onDismiss: () -> Unit,
  onPay: (String, String, Double, String, String) -> Unit,
  onPayWithMsiSelection: ((String, String, Double, String, String, Set<String>?) -> Unit)? = null,
  pendingPartialReceipts: List<CreditCardPaymentReceiptEntity> = emptyList()
) {
  val isCreditCard = debtAccount.type == "CREDIT"
  var fromId by remember { mutableStateOf(liquidAccounts.firstOrNull()?.id ?: "") }
  var date by remember { mutableStateOf(FinancialEngine.todayISO()) }

  val (pendingPartialTotalCents, pendingPartialByObId) = remember(debtAccount.id, pendingPartialReceipts) {
    FinancialEngine.computePendingPartialMapForAccount(
      pendingPartialReceipts.filter { it.creditAccountId == debtAccount.id }
    )
  }

  val statementSummary = remember(debtAccount, movements, obligations, date, pendingPartialTotalCents, pendingPartialByObId) {
    if (isCreditCard) {
      FinancialEngine.computeCreditCardStatementSummary(
        account = debtAccount,
        movements = movements,
        obligations = obligations,
        referenceDateIso = date,
        unconsumedPartialMsiCents = pendingPartialTotalCents,
        partialByObligationId = pendingPartialByObId
      )
    } else null
  }

  val eligibleMsiForCycle = statementSummary?.eligibleMsiObligations ?: emptyList()
  var selectedMsiIds by remember(debtAccount.id, eligibleMsiForCycle.map { it.id }) {
    mutableStateOf(eligibleMsiForCycle.map { it.id }.toSet())
  }

  val totalDebtCents = if (isCreditCard && statementSummary != null) {
    statementSummary.totalDebtCents
  } else {
    max(0L, debtAccount.balanceCents)
  }
  val billedRevolvingCents = statementSummary?.billedRevolvingCents ?: 0L
  val unbilledRevolvingCents = statementSummary?.unbilledRevolvingCents ?: 0L
  val effectiveMsiCents = eligibleMsiForCycle
    .filter { it.id in selectedMsiIds }
    .sumOf { ob ->
      max(0L, max(0L, ob.amountCents) - max(0L, pendingPartialByObId[ob.id] ?: 0L))
    }
  val noInterestCents = if (isCreditCard && statementSummary != null) {
    min(totalDebtCents, billedRevolvingCents + effectiveMsiCents)
  } else 0L
  val minPaymentCents = if (isCreditCard && statementSummary != null) {
    FinancialEngine.creditMinimumPaymentCents(
      totalDebtCents = noInterestCents,
      revolvingBalanceCents = billedRevolvingCents,
      msiPeriodChargeCents = effectiveMsiCents,
      minimumPaymentFixedCents = debtAccount.minimumPaymentFixedCents
    )
  } else 0L

  val totalDebtPesos = totalDebtCents / 100.0
  val noInterestPesos = noInterestCents / 100.0
  val minPaymentPesos = minPaymentCents / 100.0
  val unbilledPesos = unbilledRevolvingCents / 100.0

  val initialAmountText = remember(debtAccount.id, isCreditCard, noInterestCents, unbilledRevolvingCents, totalDebtCents) {
    val suggested = if (isCreditCard) {
      when {
        noInterestCents > 0L -> noInterestPesos
        unbilledRevolvingCents > 0L -> unbilledPesos
        else -> totalDebtPesos
      }
    } else {
      debtAccount.monthlyPayment ?: debtAccount.balance
    }
    String.format(Locale.US, "%.2f", max(0.0, suggested))
  }
  var amount by remember(debtAccount.id) { mutableStateOf(initialAmountText) }

  val defaultDebtCat = if (debtAccount.isDepartmentalCredit) "Crédito departamental" else "Deudas / MSI"
  val categoryOptions = remember(fromId, debtAccount.id, accountCategories, defaultDebtCat) {
    val fromCats = accountCategories
      .filter { (it.accountId == fromId || it.accountId == debtAccount.id) && it.type == "EXPENSE" }
      .map { it.name }
    (listOf(defaultDebtCat, "Transferencia") + fromCats + listOf("Sin categoría")).distinct()
  }
  var selectedCategory by remember(defaultDebtCat) { mutableStateOf(defaultDebtCat) }

  LaunchedEffect(categoryOptions) {
    if (selectedCategory !in categoryOptions && categoryOptions.isNotEmpty()) {
      selectedCategory = categoryOptions.first()
    }
  }

  val parsedAmt = Money.parseDecimalInput(amount) ?: 0.0
  val parsedCents = parsedAmt.toCents()
  val exceedsTotalDebt = isCreditCard && parsedCents > totalDebtCents
  val overDebtErrorText = if (exceedsTotalDebt) {
    "El pago supera tu deuda total de ${totalDebtCents.formatMxn()}"
  } else null

  val statementDueDaysLeft = if (isCreditCard && statementSummary != null && statementSummary.currentPaymentDueDateIso.isNotBlank()) {
    FinancialEngine.daysUntil(statementSummary.currentPaymentDueDateIso)
  } else 0
  val isCycleOverdue = isCreditCard && statementSummary != null && noInterestCents > 0L && statementDueDaysLeft < 0
  val cycleDueShortLabel = if (isCreditCard && statementSummary != null) {
    FinancialEngine.formatShortDayMonth(statementSummary.currentPaymentDueDateIso)
      .ifBlank { statementSummary.currentPaymentDueDateIso }
  } else ""

  val dialogTitle = if (isCreditCard) "Pagar tarjeta ${debtAccount.name}" else "Abonar a ${debtAccount.name}"
  val dialogSubtitle = if (isCreditCard && statementSummary != null) {
    if (noInterestCents > 0L) {
      val overdueNote = if (isCycleOverdue) " • Ciclo vencido el $cycleDueShortLabel" else ""
      "Sin intereses: ${FinancialEngine.money(noInterestPesos)} (Corte ${FinancialEngine.money(statementSummary.billedRevolving)} + Meses ${FinancialEngine.money(effectiveMsiCents / 100.0)}) • Deuda total: ${FinancialEngine.money(totalDebtPesos)}$overdueNote"
    } else {
      val nextCutLabel = FinancialEngine.formatShortDayMonth(statementSummary.nextCutoffDateIso)
      "Corte actual al corriente ($0.00) • Próximo corte ($nextCutLabel): ${FinancialEngine.money(statementSummary.nextStatementEstimate)} • Deuda total: ${FinancialEngine.money(totalDebtPesos)}"
    }
  } else {
    "Deuda actual: ${FinancialEngine.money(debtAccount.balance)} (${FinancialEngine.accountTypeLabel(debtAccount.type)})"
  }

  FlujoSafeModalDialog(
    title = dialogTitle,
    subtitle = dialogSubtitle,
    onDismiss = onDismiss,
    footer = {
      TextButton(onClick = onDismiss) { Text("Cancelar") }
      Spacer(modifier = Modifier.width(8.dp))
      Button(
        enabled = liquidAccounts.isNotEmpty() && parsedCents > 0L,
        colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = Color.White),
        modifier = Modifier
          .heightIn(min = 48.dp)
          .testTag("pay_card_confirm_button"),
        onClick = {
          val cents = (Money.parseDecimalInput(amount) ?: 0.0).toCents()
          if (isCreditCard && cents > totalDebtCents) {
            return@Button
          }
          val amt = cents / 100.0
          if (cents > 0L && fromId.isNotBlank()) {
            val msiSelectionArg = if (isCreditCard && eligibleMsiForCycle.isNotEmpty()) selectedMsiIds else null
            if (onPayWithMsiSelection != null) {
              onPayWithMsiSelection(fromId, debtAccount.id, amt, date, selectedCategory, msiSelectionArg)
            } else {
              onPay(fromId, debtAccount.id, amt, date, selectedCategory)
            }
            onDismiss()
          }
        }
      ) {
        Text(
          text = if (isCreditCard) "Pagar tarjeta" else "Confirmar abono",
          fontWeight = FontWeight.Bold
        )
      }
    }
  ) {
    if (liquidAccounts.isEmpty()) {
      Text(
        text = "Necesitas al menos una cuenta de Débito o Efectivo activa para realizar el pago.",
        color = AmberAccent,
        fontSize = 13.sp
      )
    } else {
      FlujoAccountDropdownSelector(
        label = "Pagar desde cuenta líquida (Débito / Efectivo):",
        accounts = liquidAccounts,
        selectedAccountId = fromId,
        onSelectAccount = { fromId = it }
      )

      if (isCycleOverdue) {
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = RoseAccent.copy(alpha = 0.14f),
          border = BorderStroke(1.dp, RoseAccent),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("pay_card_overdue_cycle_banner")
        ) {
          Text(
            text = "Ciclo atrasado: venció el $cycleDueShortLabel (hace ${-statementDueDaysLeft}d). Puedes pagarlo ahora.",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = RoseAccent,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
          )
        }
      }

      if (isCreditCard && statementSummary != null) {
        if (noInterestCents > 0L) {
          Button(
            onClick = { amount = String.format(Locale.US, "%.2f", noInterestPesos) },
            colors = ButtonDefaults.buttonColors(containerColor = BluePrimaryDark, contentColor = Color.White),
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("pay_card_quick_no_interest")
          ) {
            Text(
              text = "Sin intereses (${FinancialEngine.money(noInterestPesos)})",
              fontSize = 12.5.sp,
              fontWeight = FontWeight.Bold,
              maxLines = 1
            )
          }
        } else if (unbilledRevolvingCents > 0L) {
          Button(
            onClick = { amount = String.format(Locale.US, "%.2f", unbilledPesos) },
            colors = ButtonDefaults.buttonColors(containerColor = BluePrimaryDark, contentColor = Color.White),
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("pay_card_quick_unbilled")
          ) {
            Text(
              text = "Adelantar post-corte (${FinancialEngine.money(unbilledPesos)})",
              fontSize = 12.5.sp,
              fontWeight = FontWeight.Bold,
              maxLines = 1
            )
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          if (minPaymentCents > 0L) {
            OutlinedButton(
              onClick = { amount = String.format(Locale.US, "%.2f", minPaymentPesos) },
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("pay_card_quick_min")
            ) {
              Text("Mínimo (${FinancialEngine.money(minPaymentPesos)})", fontSize = 11.sp, maxLines = 1)
            }
          }
          OutlinedButton(
            onClick = { amount = String.format(Locale.US, "%.2f", totalDebtPesos) },
            modifier = Modifier
              .weight(1f)
              .heightIn(min = 48.dp)
              .testTag("pay_card_quick_total")
          ) {
            Text("Deuda total (${FinancialEngine.money(totalDebtPesos)})", fontSize = 11.sp, maxLines = 1)
          }
        }
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
          ) {
            Text(
              text = "Pago para no generar intereses: ${FinancialEngine.money(noInterestPesos)}",
              fontSize = 11.5.sp,
              fontWeight = FontWeight.SemiBold,
              color = MaterialTheme.colorScheme.onSurface
            )
            Text(
              text = "Pago mínimo: ${FinancialEngine.money(minPaymentPesos)} • Deuda total: ${FinancialEngine.money(totalDebtPesos)}",
              fontSize = 11.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (pendingPartialTotalCents > 0L) {
              Text(
                text = "Abono parcial acumulado aplicado a MSI: ${pendingPartialTotalCents.formatMxn()}",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = EmeraldAccent
              )
            }
          }
        }
        if (statementSummary.unbilledRevolvingCents > 0L) {
          Text(
            text = "Saldo post-corte (próximo estado de cuenta): ${FinancialEngine.money(statementSummary.unbilledRevolving)} • Puedes adelantarlo libremente sin intereses.",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        if (eligibleMsiForCycle.isNotEmpty()) {
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = BluePrimaryDark.copy(alpha = 0.10f),
            border = BorderStroke(1.dp, BluePrimaryDark.copy(alpha = 0.35f))
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              Text(
                text = "Cuotas a meses que avanzarán (+1) con este pago:",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
              )
              eligibleMsiForCycle.forEach { ob ->
                val checked = ob.id in selectedMsiIds
                val nextNum = max(0, ob.paidInstallments ?: 0) + 1
                val totalInst = ob.totalInstallments ?: 1
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                      val updated = if (checked) selectedMsiIds - ob.id else selectedMsiIds + ob.id
                      selectedMsiIds = updated
                      val updatedMsi = eligibleMsiForCycle
                        .filter { it.id in updated }
                        .sumOf { max(0L, it.amountCents) }
                      val updatedNoInt = min(totalDebtCents, billedRevolvingCents + updatedMsi)
                      if (updatedNoInt > 0L) {
                        amount = String.format(Locale.US, "%.2f", updatedNoInt / 100.0)
                      }
                    }
                    .padding(vertical = 2.dp),
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Checkbox(
                    checked = checked,
                    onCheckedChange = { isNowChecked ->
                      val updated = if (isNowChecked) selectedMsiIds + ob.id else selectedMsiIds - ob.id
                      selectedMsiIds = updated
                      val updatedMsi = eligibleMsiForCycle
                        .filter { it.id in updated }
                        .sumOf { max(0L, it.amountCents) }
                      val updatedNoInt = min(totalDebtCents, billedRevolvingCents + updatedMsi)
                      if (updatedNoInt > 0L) {
                        amount = String.format(Locale.US, "%.2f", updatedNoInt / 100.0)
                      }
                    },
                    modifier = Modifier.testTag("pay_card_msi_checkbox_${ob.id}")
                  )
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = "${ob.title} (cuota $nextNum/$totalInst)",
                      fontSize = 11.5.sp,
                      fontWeight = FontWeight.SemiBold,
                      color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                      text = FinancialEngine.money(ob.amount),
                      fontSize = 11.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                  }
                }
              }
              Text(
                text = "Desmarca una compra a meses si aún no corresponde a este estado de cuenta.",
                fontSize = 10.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }
        }
      } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          if ((debtAccount.monthlyPayment ?: 0.0) > 0.0) {
            OutlinedButton(
              onClick = { amount = debtAccount.monthlyPayment.toString() },
              modifier = Modifier.weight(1f)
            ) {
              Text("Cuota (${FinancialEngine.money0(debtAccount.monthlyPayment ?: 0.0)})", fontSize = 11.sp)
            }
          }
          OutlinedButton(
            onClick = { amount = debtAccount.balance.toString() },
            modifier = Modifier.weight(1f)
          ) {
            Text("Liquidar total", fontSize = 11.sp)
          }
        }
      }

      OutlinedTextField(
        value = amount,
        onValueChange = { amount = it },
        label = { Text(if (isCreditCard) "Monto a pagar ($)" else "Monto a abonar ($)") },
        isError = exceedsTotalDebt,
        supportingText = if (overDebtErrorText != null) {
          {
            Text(
              text = overDebtErrorText,
              color = RoseAccent,
              fontSize = 11.5.sp,
              fontWeight = FontWeight.SemiBold,
              modifier = Modifier.testTag("pay_card_error_text")
            )
          }
        } else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("pay_card_amount_input"),
        singleLine = true
      )

      FlujoOptionDropdownSelector(
        label = "Categoría de la cuenta (o Sin categoría):",
        options = categoryOptions.map { it to it },
        selectedKey = selectedCategory,
        onSelectKey = { selectedCategory = it }
      )

      FlujoDatePickerField(
        value = date,
        label = "Fecha de pago (YYYY-MM-DD)",
        onDateSelectedIso = { date = it },
        fieldTestTag = "pay_card_date_input"
      )
    }
  }
}

@Composable
fun AdjustBalanceDialog(
  account: AccountEntity,
  onDismiss: () -> Unit,
  onAdjust: (AccountEntity, Double) -> Unit
) {
  var realBalance by remember { mutableStateOf(account.balance.toString()) }

  FlujoSafeModalDialog(
    title = "Conciliar saldo: ${account.name}",
    subtitle = "Saldo registrado actualmente: ${FinancialEngine.money(account.balance)}",
    onDismiss = onDismiss,
    footer = {
      TextButton(onClick = onDismiss) { Text("Cancelar") }
      Spacer(modifier = Modifier.width(8.dp))
      Button(
        onClick = {
          val target = Money.parseDecimalInput(realBalance) ?: account.balance
          onAdjust(account, target)
          onDismiss()
        }
      ) {
        Text("Guardar ajuste", fontWeight = FontWeight.Bold)
      }
    }
  ) {
    OutlinedTextField(
      value = realBalance,
      onValueChange = { realBalance = it },
      label = { Text(if (account.isDebtType) "Deuda real actual ($)" else "Saldo real disponible ($)") },
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
      modifier = Modifier.fillMaxWidth(),
      singleLine = true
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ObligationFormDialog(
  initialObligation: ObligationEntity?,
  accounts: List<AccountEntity>,
  accountCategories: List<AccountCategoryEntity> = emptyList(),
  initialDate: String? = null,
  defaultReminderDaysBefore: Int = 1,
  defaultReminderHour: Int = 9,
  onAddCategory: ((accountId: String, name: String, type: String, icon: String) -> Unit)? = null,
  onDismiss: () -> Unit,
  onSave: (ObligationEntity) -> Unit,
  onSaveWithDeferral: ((ObligationEntity, Cents) -> Unit)? = null
) {
  val isNew = initialObligation == null
  val parsedInitialDayOfMonth = remember(initialDate) {
    initialDate?.split("-")?.getOrNull(2)?.toIntOrNull()?.coerceIn(1, 31)
  }
  val parsedInitialDayOfWeek = remember(initialDate) {
    if (!initialDate.isNullOrBlank()) {
      FinancialEngine.isoDateToDayOfWeekZeroBased(initialDate)
    } else null
  }

  var title by remember { mutableStateOf(initialObligation?.title ?: "") }
  var type by remember { mutableStateOf(initialObligation?.type ?: "EXPENSE") }
  var amount by remember { mutableStateOf(initialObligation?.amount?.toString() ?: "") }
  var category by remember {
    mutableStateOf(
      initialObligation?.category?.ifBlank { "Sin categoría" } ?: "Servicios"
    )
  }
  var frequency by remember { mutableStateOf(initialObligation?.frequency ?: "MONTHLY") }
  var dayOfMonth by remember {
    mutableStateOf((initialObligation?.dayOfMonth ?: parsedInitialDayOfMonth ?: 15).toString())
  }
  var dayOfWeek by remember {
    mutableStateOf((initialObligation?.dayOfWeek ?: parsedInitialDayOfWeek ?: 1).toString())
  }
  var dueDate by remember {
    mutableStateOf(
      if (isNew) {
        initialDate ?: FinancialEngine.todayISO()
      } else {
        initialObligation?.dueDate ?: ""
      }
    )
  }
  var totalInstallments by remember { mutableStateOf(initialObligation?.totalInstallments?.toString() ?: "") }
  var paidInstallments by remember { mutableStateOf(initialObligation?.paidInstallments?.toString() ?: "0") }
  var paymentRestriction by remember {
    mutableStateOf(initialObligation?.paymentRestriction ?: "ANY")
  }
  var linkedAccountId by remember {
    mutableStateOf(initialObligation?.linkedAccountId ?: "")
  }
  var reminderEnabled by remember {
    mutableStateOf(initialObligation?.reminderEnabled ?: true)
  }
  var reminderDaysBefore by remember {
    mutableStateOf((initialObligation?.reminderDaysBefore ?: defaultReminderDaysBefore).coerceIn(0, 14))
  }
  var reminderHour by remember {
    mutableStateOf((initialObligation?.reminderHour ?: defaultReminderHour).coerceIn(0, 23))
  }
  var quickNewCatName by remember { mutableStateOf("") }
  var showQuickAddCat by remember { mutableStateOf(false) }

  // Bloque 1.1: Modo de captura ("TOTAL" por defecto en planes nuevos >= 2 cuotas vs "MONTHLY")
  var installmentCaptureMode by remember {
    mutableStateOf(if (isNew) "TOTAL" else "MONTHLY")
  }
  // Bloque 1.1: Modalidad informativa ("MSI" vs "FIXED_INTEREST")
  var installmentModality by remember {
    mutableStateOf("MSI")
  }
  // Bloque 1.2: Diferir compra que ya estaba en el saldo revolvente de una tarjeta CREDIT
  var deferExistingPurchase by remember { mutableStateOf(false) }
  var deferOriginalAmount by remember { mutableStateOf("") }

  val activeAccounts = remember(accounts) { accounts.filter { it.status != "CANCELLED" } }
  val debtAccounts = remember(activeAccounts) { activeAccounts.filter { it.isDebtType } }
  val liquidAccounts = remember(activeAccounts) { activeAccounts.filter { it.canBeUsedForIncome } }
  val expenseAccounts = remember(activeAccounts) { activeAccounts.filter { it.canBeUsedForExpense } }

  val linkedAccount = remember(activeAccounts, linkedAccountId) {
    activeAccounts.find { it.id == linkedAccountId }
  }
  val parsedTotalInst = totalInstallments.toIntOrNull()?.takeIf { it > 0 }
  val isMultiInstallmentPlan = type == "DEBT_INSTALLMENT" && (parsedTotalInst ?: 0) >= 2
  val isCreditCardPlan = type == "DEBT_INSTALLMENT" && linkedAccount?.type == "CREDIT" && (parsedTotalInst ?: 0) >= 1

  // Bloque 1.1: Cálculos en vivo con BigDecimal HALF_EVEN (en centavos exactos)
  val rawInputCents: Cents = (Money.parseDecimalInput(amount) ?: 0.0).toCents()
  val planSplit = remember(rawInputCents, parsedTotalInst, isMultiInstallmentPlan, installmentCaptureMode) {
    val count = parsedTotalInst ?: 1
    if (isMultiInstallmentPlan && installmentCaptureMode == "TOTAL" && rawInputCents > 0L) {
      FinancialEngine.splitInstallmentPlanTotal(rawInputCents, count)
    } else if (isMultiInstallmentPlan && rawInputCents > 0L) {
      FinancialEngine.splitInstallmentPlanTotal(rawInputCents * count.toLong(), count)
    } else null
  }
  val resolvedMonthlyAmountCents: Cents = when {
    isMultiInstallmentPlan && installmentCaptureMode == "TOTAL" -> planSplit?.monthlyBaseCents ?: 0L
    else -> rawInputCents
  }
  val resolvedTotalPlanCents: Cents = when {
    isMultiInstallmentPlan && installmentCaptureMode == "TOTAL" -> rawInputCents
    isMultiInstallmentPlan -> rawInputCents * (parsedTotalInst ?: 1).toLong()
    else -> rawInputCents
  }

  // Bloque 2.1: Ciclos disponibles cuando la obligación es plan a meses en tarjeta CREDIT
  val referencePurchaseIso = remember(initialDate) {
    initialDate?.takeIf { FinancialEngine.isValidIsoDate(it) } ?: FinancialEngine.todayISO()
  }
  val currentCycleDueIso = remember(linkedAccount, referencePurchaseIso) {
    if (linkedAccount?.type == "CREDIT") {
      FinancialEngine.statementCycleDueDate(
        account = linkedAccount,
        referenceDateIso = referencePurchaseIso
      ).toString()
    } else null
  }
  val nextCycleDueIso = remember(linkedAccount, referencePurchaseIso) {
    if (linkedAccount?.type == "CREDIT") {
      FinancialEngine.nextStatementCycleDueDate(
        account = linkedAccount,
        referenceDateIso = referencePurchaseIso
      ).toString()
    } else null
  }

  // Al elegir tarjeta CREDIT en un plan nuevo, prellenar automáticamente dayOfMonth = regla efectiva y primer vencimiento (dueDate)
  LaunchedEffect(linkedAccount?.id, type, isNew) {
    if (isNew && type == "DEBT_INSTALLMENT" && linkedAccount?.type == "CREDIT") {
      val preferredDueDay = FinancialEngine.effectiveCardPaymentDueDay(linkedAccount, referencePurchaseIso)
        ?: linkedAccount.cutoffDay ?: 15
      dayOfMonth = preferredDueDay.toString()
      dueDate = FinancialEngine.defaultFirstInstallmentDueDateForCard(linkedAccount, referencePurchaseIso)
    }
  }

  // Sincronizar siempre el día de pago mensual con la fecha límite efectiva cuando la obligación está vinculada a una TDC
  LaunchedEffect(
    linkedAccount?.id,
    linkedAccount?.paymentDueDay,
    linkedAccount?.paymentDueDaysAfterCutoff,
    linkedAccount?.cutoffDay,
    initialObligation?.isCutoffNotice
  ) {
    val cardPayDay = if (linkedAccount?.type == "CREDIT") {
      FinancialEngine.effectiveCardPaymentDueDay(linkedAccount, referencePurchaseIso)
    } else null
    if (linkedAccount?.type == "CREDIT" && cardPayDay != null && cardPayDay in 1..31 && initialObligation?.isCutoffNotice != true) {
      dayOfMonth = cardPayDay.toString()
    }
  }

  // Reiniciar diferimiento si el usuario cambia de tarjeta
  LaunchedEffect(linkedAccount?.id) {
    deferExistingPurchase = false
    deferOriginalAmount = ""
  }

  // Sincronizar sugerencia del monto original a diferir cuando se activa el switch
  LaunchedEffect(deferExistingPurchase, resolvedTotalPlanCents, linkedAccount?.balanceCents) {
    if (deferExistingPurchase && deferOriginalAmount.isBlank() && linkedAccount != null && resolvedTotalPlanCents > 0L) {
      val suggestedDefer = min(resolvedTotalPlanCents, max(0L, linkedAccount.balanceCents))
      if (suggestedDefer > 0L) {
        deferOriginalAmount = String.format(Locale.US, "%.2f", suggestedDefer / 100.0)
      }
    }
  }

  // Dynamically compute categories from Gestor de Categorías por Cuenta + "Sin categoría"
  val dynamicCatOptions = remember(linkedAccountId, type, accountCategories, initialObligation?.category) {
    val targetCatType = if (type == "INCOME") "INCOME" else "EXPENSE"
    val customCats = if (linkedAccountId.isNotBlank()) {
      accountCategories
        .filter { it.accountId == linkedAccountId && it.type == targetCatType }
        .map { it.name }
    } else {
      accountCategories
        .filter { it.type == targetCatType }
        .map { it.name }
        .distinct()
    }
    val baseCats = if (customCats.isNotEmpty()) {
      customCats
    } else {
      if (type == "INCOME") FinancialEngine.INCOME_CATEGORIES else FinancialEngine.EXPENSE_CATEGORIES
    }
    val extraDebtPresets = if (type == "DEBT_INSTALLMENT") listOf("Deudas / MSI", "Crédito departamental") else emptyList()
    val existingCat = initialObligation?.category?.takeIf { it.isNotBlank() }
    val merged = buildList {
      if (existingCat != null) add(existingCat)
      addAll(extraDebtPresets)
      addAll(baseCats)
      add("Sin categoría")
    }.distinct()
    merged
  }

  LaunchedEffect(type) {
    if (isNew) {
      when (type) {
        "DEBT_INSTALLMENT" -> {
          if (linkedAccountId.isBlank() && debtAccounts.isNotEmpty()) {
            linkedAccountId = debtAccounts.first().id
          }
          category = if ("Deudas / MSI" in dynamicCatOptions) "Deudas / MSI" else dynamicCatOptions.firstOrNull() ?: "Sin categoría"
        }
        "INCOME" -> {
          if (linkedAccountId.isNotBlank() && liquidAccounts.none { it.id == linkedAccountId }) {
            linkedAccountId = ""
          }
          category = dynamicCatOptions.firstOrNull { it != "Sin categoría" } ?: "Sin categoría"
        }
        "EXPENSE" -> {
          if (linkedAccountId.isNotBlank() && expenseAccounts.none { it.id == linkedAccountId }) {
            linkedAccountId = ""
          }
          if (category == "Sueldo" || category !in dynamicCatOptions) {
            category = dynamicCatOptions.firstOrNull { it != "Sin categoría" } ?: "Sin categoría"
          }
        }
      }
    }
  }

  LaunchedEffect(dynamicCatOptions) {
    if (category !in dynamicCatOptions && dynamicCatOptions.isNotEmpty()) {
      category = dynamicCatOptions.first()
    }
  }

  FlujoSafeModalDialog(
    title = if (isNew) "Nuevo pago o ingreso programado" else "Editar pago programado",
    subtitle = "Vinculado con las categorías de tu cuenta en el Gestor de Categorías",
    onDismiss = onDismiss,
    footer = {
      TextButton(onClick = onDismiss) { Text("Cancelar") }
      Spacer(modifier = Modifier.width(8.dp))
      Button(
        enabled = resolvedMonthlyAmountCents > 0L,
        onClick = {
          val cleanCategory = category.ifBlank { "Sin categoría" }
          val normalizedFirstDueDate = when {
            frequency == "ONCE" -> dueDate.trim().takeIf { FinancialEngine.isValidIsoDate(it) } ?: FinancialEngine.todayISO()
            isCreditCardPlan && isNew -> dueDate.trim().takeIf { FinancialEngine.isValidIsoDate(it) }
              ?: linkedAccount?.let { FinancialEngine.defaultFirstInstallmentDueDateForCard(it, referencePurchaseIso) }
            isCreditCardPlan -> dueDate.trim().takeIf { FinancialEngine.isValidIsoDate(it) }
            else -> initialObligation?.dueDate
          }
          val effectiveCreditDueDay = if (linkedAccount?.type == "CREDIT") {
            FinancialEngine.effectiveCardPaymentDueDay(
              linkedAccount,
              normalizedFirstDueDate ?: referencePurchaseIso
            )
          } else null
          val isCreditCardDayFixed = linkedAccount?.type == "CREDIT" &&
            effectiveCreditDueDay != null &&
            initialObligation?.isCutoffNotice != true
          val resolvedDayOfMonth = if (frequency in listOf("MONTHLY", "BIMONTHLY")) {
            if (isCreditCardDayFixed) {
              effectiveCreditDueDay!!.coerceIn(1, 31)
            } else {
              val fromFirstDue = if (isCreditCardPlan) FinancialEngine.parseIsoDateOrNull(normalizedFirstDueDate)?.dayOfMonth else null
              (dayOfMonth.toIntOrNull() ?: fromFirstDue ?: effectiveCreditDueDay ?: 15).coerceIn(1, 31)
            }
          } else null

          val entity = ObligationEntity(
            id = initialObligation?.id ?: FinancialEngine.uid(),
            title = title.ifBlank { cleanCategory },
            type = type,
            category = cleanCategory,
            amountCents = resolvedMonthlyAmountCents,
            frequency = frequency,
            dayOfMonth = resolvedDayOfMonth,
            dayOfWeek = if (frequency == "WEEKLY") (dayOfWeek.toIntOrNull() ?: 1).coerceIn(0, 6) else null,
            dueDate = normalizedFirstDueDate,
            totalInstallments = parsedTotalInst,
            paidInstallments = if (parsedTotalInst != null) (paidInstallments.toIntOrNull() ?: 0).coerceAtLeast(0) else null,
            paymentRestriction = paymentRestriction,
            linkedAccountId = linkedAccountId.takeIf { it.isNotBlank() },
            lastPaidKey = initialObligation?.lastPaidKey,
            done = initialObligation?.done ?: false,
            reminderEnabled = reminderEnabled,
            reminderDaysBefore = reminderDaysBefore,
            reminderHour = reminderHour,
            anchorMonth = if (frequency == "BIMONTHLY") {
              initialObligation?.anchorMonth
                ?: FinancialEngine.parseIsoDateOrNull(dueDate)?.monthValue
                ?: FinancialEngine.todayLocalDate().monthValue
            } else null,
            isCutoffNotice = initialObligation?.isCutoffNotice ?: false
          )
          val deferCents = if (isNew && isCreditCardPlan && deferExistingPurchase && (linkedAccount?.balanceCents ?: 0L) > 0L) {
            val typedDefer = (Money.parseDecimalInput(deferOriginalAmount) ?: 0.0).toCents()
            min(max(0L, typedDefer), max(0L, linkedAccount?.balanceCents ?: 0L))
          } else 0L

          if (onSaveWithDeferral != null) {
            onSaveWithDeferral(entity, deferCents)
          } else {
            onSave(entity)
          }
          onDismiss()
        },
        colors = ButtonDefaults.buttonColors(containerColor = BluePrimaryDark, contentColor = Color.White),
        modifier = Modifier
          .heightIn(min = 48.dp)
          .testTag("save_obligation_button")
      ) {
        Text("Guardar programación", fontWeight = FontWeight.Bold)
      }
    }
  ) {
    Text("Tipo de programación", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      listOf(
        "EXPENSE" to "Gasto fijo",
        "DEBT_INSTALLMENT" to "Deuda / MSI",
        "INCOME" to "Ingreso / Salario"
      ).forEach { (k, label) ->
        FilterChip(
          selected = type == k,
          onClick = { type = k },
          label = { Text(label, fontSize = 12.sp) }
        )
      }
    }

    OutlinedTextField(
      value = title,
      onValueChange = { title = it },
      label = { Text("Concepto (ej. Renta, Comida gatos, iPhone MSI)") },
      modifier = Modifier.fillMaxWidth().testTag("obligation_title_input"),
      singleLine = true
    )

    if (type == "DEBT_INSTALLMENT" || totalInstallments.isNotBlank()) {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = totalInstallments,
          onValueChange = { totalInstallments = it },
          label = { Text("Total cuotas / meses") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier
            .weight(1f)
            .testTag("obligation_total_installments_input"),
          singleLine = true
        )
        OutlinedTextField(
          value = paidInstallments,
          onValueChange = { paidInstallments = it },
          label = { Text("Cuotas ya pagadas") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier
            .weight(1f)
            .testTag("obligation_paid_installments_input"),
          singleLine = true
        )
      }
      if (linkedAccount?.type == "CREDIT") {
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = AmberAccent.copy(alpha = 0.14f),
          border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.45f)),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("credit_msi_paid_installments_warning")
        ) {
          Text(
            text = "En tarjetas, las cuotas avanzan al pagar la tarjeta. Editar este número a mano puede descuadrar el pago para no generar intereses.",
            fontSize = 11.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.Medium,
            color = AmberAccent,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
          )
        }
      }
    }

    // Bloque 1.1: Selector de modo de captura y modalidad cuando hay >= 2 cuotas
    if (isMultiInstallmentPlan) {
      Text(
        text = "¿Qué monto vas a ingresar?",
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
      FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        FilterChip(
          selected = installmentCaptureMode == "TOTAL",
          onClick = { installmentCaptureMode = "TOTAL" },
          label = { Text("Monto total de la compra/plan", fontSize = 11.5.sp) },
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("installment_capture_total_chip")
        )
        FilterChip(
          selected = installmentCaptureMode == "MONTHLY",
          onClick = { installmentCaptureMode = "MONTHLY" },
          label = { Text("Monto de cada mensualidad", fontSize = 11.5.sp) },
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("installment_capture_monthly_chip")
        )
      }

      Text(
        text = "Modalidad del plan:",
        fontSize = 11.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        FilterChip(
          selected = installmentModality == "MSI",
          onClick = { installmentModality = "MSI" },
          label = { Text("Sin intereses (MSI)", fontSize = 11.5.sp) },
          modifier = Modifier.testTag("installment_modality_msi_chip")
        )
        FilterChip(
          selected = installmentModality == "FIXED_INTEREST",
          onClick = { installmentModality = "FIXED_INTEREST" },
          label = { Text("Pagos fijos / Con intereses (ej. Nu)", fontSize = 11.5.sp) },
          modifier = Modifier.testTag("installment_modality_fixed_chip")
        )
      }
    }

    OutlinedTextField(
      value = amount,
      onValueChange = { amount = it },
      label = {
        Text(
          when {
            isMultiInstallmentPlan && installmentCaptureMode == "TOTAL" -> "Monto total a pagar del plan ($)"
            isMultiInstallmentPlan -> "Monto de cada mensualidad ($)"
            else -> "Monto por periodo ($)"
          }
        )
      },
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
      modifier = Modifier.fillMaxWidth().testTag("obligation_amount_input"),
      singleLine = true
    )

    // Bloque 1.1: Tarjeta de vista previa en vivo OBLIGATORIA antes de guardar
    if (isMultiInstallmentPlan && planSplit != null && planSplit.monthlyBaseCents > 0L) {
      val modalityLabel = if (installmentModality == "MSI") "Sin intereses (MSI)" else "Pagos fijos / Con intereses"
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = EmeraldAccent.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, EmeraldAccent.copy(alpha = 0.45f)),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("installment_plan_preview_card")
      ) {
        Column(
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
          verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
          Text(
            text = "Resumen del plan ($modalityLabel):",
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            color = EmeraldAccent
          )
          Text(
            text = "${planSplit.installments} pagos mensuales de ${FinancialEngine.moneyCents(planSplit.monthlyBaseCents)} • Total: ${FinancialEngine.moneyCents(planSplit.totalPlanCents)}",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurface
          )
          if (planSplit.residualCents != 0L) {
            Text(
              text = "Ajuste de centavos residuales en última cuota: ${FinancialEngine.moneyCents(planSplit.lastInstallmentCents)} (${if (planSplit.residualCents > 0) "+" else ""}${planSplit.residualCents}¢).",
              fontSize = 11.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }
      }
    }

    // COMPACT DROPDOWN SELECTOR FOR LINKED ACCOUNT (Respects Departmental Credit Rule)
    val candidateAccounts = when (type) {
      "DEBT_INSTALLMENT" -> if (debtAccounts.isNotEmpty()) debtAccounts else activeAccounts
      "INCOME" -> liquidAccounts
      else -> expenseAccounts
    }

    val linkedLabel = when (type) {
      "DEBT_INSTALLMENT" -> "Tarjeta / Préstamo / Crédito Departamental vinculado:"
      "INCOME" -> "Cuenta de depósito vinculada (Débito o Efectivo):"
      else -> "Cuenta o tarjeta vinculada (opcional):"
    }

    FlujoAccountDropdownSelector(
      label = linkedLabel,
      accounts = candidateAccounts,
      selectedAccountId = linkedAccountId,
      onSelectAccount = { linkedAccountId = it },
      includeUnlinkedOption = true,
      unlinkedOptionLabel = "Sin vincular (Elegir al confirmar)"
    )

    // Bloque 1.2: Opción para diferir una compra ya existente en el saldo revolvente de la TDC (evita doble conteo)
    if (isNew && isCreditCardPlan && linkedAccount != null && linkedAccount.balanceCents > 0L) {
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = BluePrimaryDark.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, BluePrimaryDark.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
      ) {
        Column(
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
              Text(
                text = "Esta compra ya estaba cargada en el saldo de la tarjeta",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
              )
              Text(
                text = "Diferir gasto existente en ${linkedAccount.name}: descuenta el monto original del saldo revolvente (${FinancialEngine.money(linkedAccount.balance)}) sin duplicar tu deuda.",
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Switch(
              checked = deferExistingPurchase,
              onCheckedChange = { deferExistingPurchase = it },
              modifier = Modifier.testTag("defer_existing_purchase_switch")
            )
          }
          if (deferExistingPurchase) {
            OutlinedTextField(
              value = deferOriginalAmount,
              onValueChange = { deferOriginalAmount = it },
              label = { Text("Monto original a restar del saldo revolvente ($)") },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
              modifier = Modifier
                .fillMaxWidth()
                .testTag("defer_original_amount_input"),
              singleLine = true
            )
          }
        }
      }
    }

    // Bloque 2.1: Selector de ciclo / fecha de primer pago obligatorio para planes en tarjeta CREDIT
    if (isCreditCardPlan && linkedAccount != null) {
      Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
      ) {
        Column(
          modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          Text(
            text = "¿En qué estado de cuenta entra la 1.ª mensualidad?",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
          )
          Text(
            text = "Corte día ${linkedAccount.cutoffDay ?: "--"} • Fecha límite ${FinancialEngine.creditDueRuleSummaryLabel(linkedAccount, referencePurchaseIso)}",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            if (currentCycleDueIso != null) {
              FilterChip(
                selected = dueDate.trim() == currentCycleDueIso,
                onClick = {
                  dueDate = currentCycleDueIso
                  FinancialEngine.parseIsoDateOrNull(currentCycleDueIso)?.let { dayOfMonth = it.dayOfMonth.toString() }
                },
                label = {
                  Text(
                    "Corte actual (pago ${FinancialEngine.formatShortDayMonth(currentCycleDueIso)})",
                    fontSize = 11.sp
                  )
                },
                modifier = Modifier
                  .heightIn(min = 48.dp)
                  .testTag("credit_plan_current_cycle_chip")
              )
            }
            if (nextCycleDueIso != null) {
              FilterChip(
                selected = dueDate.trim() == nextCycleDueIso,
                onClick = {
                  dueDate = nextCycleDueIso
                  FinancialEngine.parseIsoDateOrNull(nextCycleDueIso)?.let { dayOfMonth = it.dayOfMonth.toString() }
                },
                label = {
                  Text(
                    "Próximo corte (pago ${FinancialEngine.formatShortDayMonth(nextCycleDueIso)})",
                    fontSize = 11.sp
                  )
                },
                modifier = Modifier
                  .heightIn(min = 48.dp)
                  .testTag("credit_plan_next_cycle_chip")
              )
            }
          }
          FlujoDatePickerField(
            value = dueDate,
            label = "Fecha del primer pago (YYYY-MM-DD)",
            onDateSelectedIso = { dueDate = it },
            fieldTestTag = "obligation_first_due_date_input",
            allowClear = !isNew
          )
        }
      }
    }

    // LINKED ACCOUNT CATEGORY SELECTOR (FROM GESTOR DE CATEGORÍAS POR CUENTA + SIN CATEGORÍA)
    val linkedAccName = linkedAccount?.name
    FlujoOptionDropdownSelector(
      label = if (linkedAccName != null) {
        "Categoría de $linkedAccName (Gestor de Categorías):"
      } else {
        "Categoría (Gestor de Categorías o Sin categoría):"
      },
      options = dynamicCatOptions.map { catName ->
        catName to if (catName == "Sin categoría") "Sin categoría (No clasificar)" else catName
      },
      selectedKey = category,
      onSelectKey = { category = it }
    )

    if (linkedAccountId.isNotBlank() && onAddCategory != null) {
      if (!showQuickAddCat) {
        TextButton(
          onClick = { showQuickAddCat = true },
          contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
        ) {
          Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text(
            text = "Crear nueva categoría en ${linkedAccName ?: "esta cuenta"}",
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold
          )
        }
      } else {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          OutlinedTextField(
            value = quickNewCatName,
            onValueChange = { quickNewCatName = it },
            label = { Text("Nueva categoría en ${linkedAccName ?: "cuenta"}") },
            modifier = Modifier.weight(1f),
            singleLine = true
          )
          Button(
            enabled = quickNewCatName.isNotBlank(),
            onClick = {
              val clean = quickNewCatName.trim()
              if (clean.isNotBlank()) {
                val catType = if (type == "INCOME") "INCOME" else "EXPENSE"
                onAddCategory(linkedAccountId, clean, catType, "Tag")
                category = clean
                quickNewCatName = ""
                showQuickAddCat = false
              }
            }
          ) {
            Text("Agregar", fontSize = 11.sp, fontWeight = FontWeight.Bold)
          }
        }
      }
    }

    FlujoOptionDropdownSelector(
      label = "Frecuencia de programación:",
      options = listOf(
        "MONTHLY" to "Mensual",
        "WEEKLY" to "Semanal",
        "BIMONTHLY" to "Bimestral",
        "ONCE" to "Única vez"
      ),
      selectedKey = frequency,
      onSelectKey = { frequency = it }
    )

    when (frequency) {
      "ONCE" -> {
        FlujoDatePickerField(
          value = dueDate,
          label = "Fecha de vencimiento (YYYY-MM-DD)",
          onDateSelectedIso = { dueDate = it },
          fieldTestTag = "obligation_once_due_date_input"
        )
      }
      "WEEKLY" -> {
        OutlinedTextField(
          value = dayOfWeek,
          onValueChange = { dayOfWeek = it },
          label = { Text("Día de la semana (0=Dom, 1=Lun ... 6=Sáb)") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier.fillMaxWidth(),
          singleLine = true
        )
      }
      else -> {
        val creditRuleDueDay = if (linkedAccount?.type == "CREDIT") {
          FinancialEngine.effectiveCardPaymentDueDay(linkedAccount, referencePurchaseIso)
        } else null
        val isCreditPaymentDayLocked = linkedAccount?.type == "CREDIT" &&
          creditRuleDueDay != null &&
          initialObligation?.isCutoffNotice != true
        val displayedDayOfMonth = if (isCreditPaymentDayLocked) {
          creditRuleDueDay.toString()
        } else {
          dayOfMonth
        }
        OutlinedTextField(
          value = displayedDayOfMonth,
          onValueChange = { if (!isCreditPaymentDayLocked) dayOfMonth = it },
          enabled = !isCreditPaymentDayLocked,
          readOnly = isCreditPaymentDayLocked,
          label = {
            Text(
              if (isCreditPaymentDayLocked) {
                "Día de pago mensual (fijado por ${linkedAccount!!.name})"
              } else {
                "Día del mes (1 al 31)"
              }
            )
          },
          supportingText = if (isCreditPaymentDayLocked) {
            {
              Text(
                "Sincronizado con la fecha límite de la tarjeta (${FinancialEngine.creditDueRuleSummaryLabel(linkedAccount!!, referencePurchaseIso)})."
              )
            }
          } else null,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier
            .fillMaxWidth()
            .testTag("obligation_day_of_month_input"),
          singleLine = true
        )
      }
    }

    if (type != "INCOME") {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlujoOptionDropdownSelector(
          label = "Método permitido para liquidar este pago (Restricción de pago):",
          options = listOf(
            "CASH_DEBIT_ONLY" to "Solo Efectivo o Débito (Recomendado para créditos y préstamos)",
            "ANY" to "Cualquier cuenta o Tarjeta de Crédito (Para gastos y servicios)"
          ),
          selectedKey = paymentRestriction,
          onSelectKey = { paymentRestriction = it }
        )
        Text(
          text = "Nota aclaratoria: Un Crédito Departamental o Préstamo Personal es una deuda, por lo que normalmente solo se puede abonar con dinero líquido (Efectivo o Tarjeta de Débito) y no con otra tarjeta de crédito. Puedes cambiarlo libremente según lo permita tu institución.",
          fontSize = 11.sp,
          lineHeight = 14.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    }

    // PRECONFIGURED REMINDER SECTION (LINKED TO SYSTEM PUSH NOTIFICATIONS)
    Surface(
      shape = RoundedCornerShape(12.dp),
      color = AmberAccent.copy(alpha = 0.12f),
      border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.45f))
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
              text = if (type == "INCOME") {
                "Recordatorio de ingreso / salario"
              } else {
                "Recordatorio de pago programado"
              },
              fontWeight = FontWeight.ExtraBold,
              fontSize = 13.sp,
              color = AmberAccent
            )
            Text(
              text = "Preconfigurado 1 día antes a las 09:00 AM • Sincronizado con Notificaciones Push en Ajustes",
              fontSize = 11.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
          androidx.compose.material3.Switch(
            checked = reminderEnabled,
            onCheckedChange = { reminderEnabled = it },
            modifier = Modifier.testTag("obligation_reminder_switch")
          )
        }

        if (reminderEnabled) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            FlujoOptionDropdownSelector(
              label = "Anticipación del aviso:",
              options = listOf(
                "1" to "1 día antes (Preconfigurado)",
                "0" to "El mismo día",
                "2" to "2 días antes",
                "3" to "3 días antes",
                "7" to "7 días antes"
              ),
              selectedKey = reminderDaysBefore.toString(),
              onSelectKey = { reminderDaysBefore = it.toIntOrNull() ?: 1 },
              modifier = Modifier.weight(1.2f)
            )

            FlujoOptionDropdownSelector(
              label = "Hora de notificación:",
              options = listOf(
                "8" to "08:00 AM",
                "9" to "09:00 AM",
                "12" to "12:00 PM",
                "18" to "06:00 PM",
                "20" to "08:00 PM"
              ),
              selectedKey = reminderHour.toString(),
              onSelectKey = { reminderHour = it.toIntOrNull() ?: 9 },
              modifier = Modifier.weight(0.9f)
            )
          }
        }
      }
    }
  }
}

@Composable
fun ConfirmObligationDialog(
  obligation: ObligationEntity,
  accounts: List<AccountEntity>,
  accountCategories: List<AccountCategoryEntity> = emptyList(),
  onDismiss: () -> Unit,
  onConfirm: (ObligationEntity, String, String) -> Unit,
  onPayCreditCard: ((AccountEntity) -> Unit)? = null
) {
  val activeAccounts = remember(accounts) { accounts.filter { it.status != "CANCELLED" } }
  val linkedAccount = remember(obligation, activeAccounts) {
    activeAccounts.find { it.id == obligation.linkedAccountId }
  }

  if (linkedAccount?.type == "CREDIT" && obligation.totalInstallments != null) {
    AlertDialog(
      onDismissRequest = onDismiss,
      modifier = Modifier.testTag("credit_msi_block_dialog"),
      title = {
        Text(
          text = "Mensualidad de tarjeta protegida",
          fontWeight = FontWeight.Bold
        )
      },
      text = {
        Text(
          text = "Las mensualidades de esta tarjeta avanzan solas al registrar el pago de la tarjeta",
          fontSize = 13.5.sp,
          lineHeight = 19.sp
        )
      },
      confirmButton = {
        Button(
          onClick = {
            onDismiss()
            onPayCreditCard?.invoke(linkedAccount)
          },
          colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = Color.White),
          modifier = Modifier.testTag("credit_msi_block_pay_card_button")
        ) {
          Icon(Icons.Default.CreditCard, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Pagar tarjeta", fontWeight = FontWeight.Bold)
        }
      },
      dismissButton = {
        TextButton(
          onClick = onDismiss,
          modifier = Modifier.testTag("credit_msi_block_cancel_button")
        ) {
          Text("Cancelar")
        }
      }
    )
    return
  }

  // If the obligation is a DEBT_INSTALLMENT linked to a DEPARTMENTAL_CREDIT or LOAN,
  // the user pays that installment FROM a liquid account (which reduces the departmental credit/loan balance).
  val isPayingOffDepartmentalOrLoan = linkedAccount != null &&
    (linkedAccount.isDepartmentalCredit || linkedAccount.type == "LOAN") &&
    obligation.type == "DEBT_INSTALLMENT"

  val eligibleAccounts = remember(obligation, activeAccounts, isPayingOffDepartmentalOrLoan) {
    when {
      isPayingOffDepartmentalOrLoan -> activeAccounts.filter { it.canBeUsedForIncome }
      obligation.type == "INCOME" -> activeAccounts.filter { it.canBeUsedForIncome }
      obligation.paymentRestriction == "CASH_DEBIT_ONLY" -> activeAccounts.filter { it.canBeUsedForIncome }
      else -> activeAccounts.filter { it.canBeUsedForExpense }
    }
  }

  var chosenAccountId by remember(eligibleAccounts, linkedAccount, isPayingOffDepartmentalOrLoan) {
    val defaultId = if (!isPayingOffDepartmentalOrLoan && linkedAccount != null && eligibleAccounts.any { it.id == linkedAccount.id }) {
      linkedAccount.id
    } else {
      eligibleAccounts.firstOrNull()?.id ?: ""
    }
    mutableStateOf(defaultId)
  }

  val confirmCategoryOptions = remember(chosenAccountId, obligation, accountCategories) {
    val targetCatType = if (obligation.type == "INCOME") "INCOME" else "EXPENSE"
    val accCats = accountCategories
      .filter { (it.accountId == chosenAccountId || it.accountId == obligation.linkedAccountId) && it.type == targetCatType }
      .map { it.name }
    val obCat = obligation.category.ifBlank { "Sin categoría" }
    (listOf(obCat) + accCats + listOf("Sin categoría")).distinct()
  }

  var chosenCategory by remember(obligation.id, obligation.category) {
    mutableStateOf(obligation.category.ifBlank { "Sin categoría" })
  }

  LaunchedEffect(confirmCategoryOptions) {
    if (chosenCategory !in confirmCategoryOptions && confirmCategoryOptions.isNotEmpty()) {
      chosenCategory = confirmCategoryOptions.first()
    }
  }

  FlujoSafeModalDialog(
    title = if (obligation.type == "INCOME") "Confirmar ingreso recibido" else "Confirmar pago programado",
    subtitle = "${obligation.title} • ${FinancialEngine.money(obligation.amount)}",
    onDismiss = onDismiss,
    footer = {
      TextButton(onClick = onDismiss) { Text("Cerrar") }
      Spacer(modifier = Modifier.width(8.dp))
      Button(
        enabled = chosenAccountId.isNotBlank(),
        colors = ButtonDefaults.buttonColors(
          containerColor = if (obligation.type == "INCOME") EmeraldAccent else BluePrimaryDark,
          contentColor = Color.White
        ),
        onClick = {
          if (chosenAccountId.isNotBlank()) {
            onConfirm(obligation, chosenAccountId, chosenCategory)
            onDismiss()
          }
        },
        modifier = Modifier.testTag("confirm_linked_account_button")
      ) {
        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("Confirmar ahora", fontWeight = FontWeight.Bold)
      }
    }
  ) {
    if (obligation.totalInstallments != null) {
      val nextInstallment = (obligation.paidInstallments ?: 0) + 1
      Surface(
        shape = RoundedCornerShape(10.dp),
        color = BluePrimaryDark.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, BluePrimaryDark.copy(alpha = 0.45f))
      ) {
        Text(
          text = "Se registrará la cuota $nextInstallment de ${obligation.totalInstallments}",
          fontSize = 12.sp,
          fontWeight = FontWeight.SemiBold,
          color = BluePrimaryDark,
          modifier = Modifier.fillMaxWidth().padding(10.dp)
        )
      }
    }

    if (isPayingOffDepartmentalOrLoan && linkedAccount != null) {
      Card(
        colors = CardDefaults.cardColors(containerColor = EmeraldAccent.copy(alpha = 0.14f)),
        border = BorderStroke(1.dp, EmeraldAccent)
      ) {
        Text(
          text = "Abono a ${linkedAccount.name}: selecciona la cuenta de Débito o Efectivo desde donde realizarás el pago para descontar automáticamente el saldo de tu crédito.",
          fontSize = 12.sp,
          lineHeight = 16.sp,
          color = EmeraldAccent,
          modifier = Modifier.padding(12.dp)
        )
      }
    } else if (linkedAccount != null && !linkedAccount.isDepartmentalCredit) {
      Card(
        colors = CardDefaults.cardColors(containerColor = EmeraldAccent.copy(alpha = 0.14f)),
        border = BorderStroke(1.dp, EmeraldAccent)
      ) {
        Column(
          modifier = Modifier.padding(12.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Text(
            text = "Cuenta vinculada lista para confirmar en 1 toque:",
            fontSize = 11.sp,
            color = EmeraldAccent,
            fontWeight = FontWeight.SemiBold
          )
          Button(
            onClick = {
              onConfirm(obligation, linkedAccount.id, chosenCategory)
              onDismiss()
            },
            colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = Color.White),
            modifier = Modifier.fillMaxWidth()
          ) {
            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Confirmar directo en ${linkedAccount.name}", fontWeight = FontWeight.Bold)
          }
        }
      }
    }

    if (eligibleAccounts.isEmpty()) {
      Text(
        text = "No tienes cuentas activas compatibles (Débito/Efectivo). Crea una cuenta primero.",
        color = AmberAccent,
        fontSize = 12.sp
      )
    } else {
      FlujoAccountDropdownSelector(
        label = if (isPayingOffDepartmentalOrLoan) {
          "Pagar cuota desde cuenta líquida:"
        } else {
          "Seleccionar cuenta donde se aplicará el movimiento:"
        },
        accounts = eligibleAccounts,
        selectedAccountId = chosenAccountId,
        onSelectAccount = { chosenAccountId = it }
      )

      FlujoOptionDropdownSelector(
        label = "Categoría a reflejar en Movimientos y Gráficos:",
        options = confirmCategoryOptions.map { cat ->
          cat to if (cat == "Sin categoría") "Sin categoría (No clasificar)" else cat
        },
        selectedKey = chosenCategory,
        onSelectKey = { chosenCategory = it }
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
fun resolvePreselectedMovementAccountId(
  activeFilterAccountId: String?,
  lastUsedAccountId: String?,
  eligibleAccounts: List<AccountEntity>
): String {
  val cleanFilter = activeFilterAccountId?.takeIf { it.isNotBlank() && it != "ALL" }
  if (cleanFilter != null && eligibleAccounts.any { it.id == cleanFilter }) {
    return cleanFilter
  }
  val cleanLast = lastUsedAccountId?.takeIf { it.isNotBlank() }
  if (cleanLast != null && eligibleAccounts.any { it.id == cleanLast }) {
    return cleanLast
  }
  return eligibleAccounts.firstOrNull()?.id ?: ""
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlujoDatePickerField(
  value: String,
  label: String,
  onDateSelectedIso: (String) -> Unit,
  modifier: Modifier = Modifier,
  fieldTestTag: String? = null,
  allowClear: Boolean = false
) {
  var showDatePicker by remember { mutableStateOf(false) }

  Row(
    modifier = modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(4.dp)
  ) {
    Box(modifier = Modifier.weight(1f)) {
      OutlinedTextField(
        value = value,
        onValueChange = {},
        readOnly = true,
        label = { Text(label) },
        trailingIcon = {
          IconButton(
            onClick = { showDatePicker = true },
            modifier = Modifier
              .size(48.dp)
              .let { base ->
                if (fieldTestTag != null) base.testTag("${fieldTestTag}_picker_btn") else base
              }
          ) {
            Icon(Icons.Default.CalendarMonth, contentDescription = "Seleccionar fecha")
          }
        },
        modifier = Modifier
          .fillMaxWidth()
          .let { base -> if (fieldTestTag != null) base.testTag(fieldTestTag) else base },
        singleLine = true
      )
      Box(
        modifier = Modifier
          .matchParentSize()
          .clickable(onClickLabel = "Seleccionar fecha") { showDatePicker = true }
      )
    }
    if (allowClear && value.isNotBlank()) {
      IconButton(
        onClick = { onDateSelectedIso("") },
        modifier = Modifier
          .size(48.dp)
          .let { base ->
            if (fieldTestTag != null) base.testTag("${fieldTestTag}_clear_btn") else base
          }
      ) {
        Icon(Icons.Default.Close, contentDescription = "Limpiar fecha")
      }
    }
  }

  if (showDatePicker) {
    val initialMillis = remember(value) {
      val parsed = FinancialEngine.parseIsoDateOrNull(value) ?: FinancialEngine.todayLocalDate()
      parsed.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
    }
    val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
    DatePickerDialog(
      onDismissRequest = { showDatePicker = false },
      confirmButton = {
        Button(
          onClick = {
            pickerState.selectedDateMillis?.let { millis ->
              onDateSelectedIso(FinancialEngine.epochMillisFromDatePickerToIso(millis))
            }
            showDatePicker = false
          },
          modifier = Modifier.testTag("date_picker_confirm_button")
        ) {
          Text("Seleccionar")
        }
      },
      dismissButton = {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
          if (allowClear && value.isNotBlank()) {
            TextButton(
              onClick = {
                onDateSelectedIso("")
                showDatePicker = false
              },
              modifier = Modifier.testTag("date_picker_clear_button")
            ) {
              Text("Sin fecha")
            }
          }
          TextButton(onClick = { showDatePicker = false }) {
            Text("Cancelar")
          }
        }
      }
    ) {
      DatePicker(state = pickerState)
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MovementFormDialog(
  accounts: List<AccountEntity>,
  accountCategories: List<AccountCategoryEntity>,
  onDismiss: () -> Unit,
  initialMovement: MovementEntity? = null,
  initialType: String = "EXPENSE",
  activeAccountFilterId: String? = null,
  lastUsedAccountId: String? = null,
  onDeleteMovement: ((String) -> Unit)? = null,
  dimAmount: Float? = null,
  isSaving: Boolean = false,
  dismissOnSave: Boolean = true,
  onSaveMovement: (
    date: String,
    type: String,
    amount: Double,
    accountId: String,
    toAccountId: String?,
    title: String,
    category: String
  ) -> Unit
) {
  val isEditing = initialMovement != null
  val activeAccounts = remember(accounts) { accounts.filter { it.status != "CANCELLED" } }
  val initialResolvedType = remember(initialMovement, initialType) {
    when (val t = initialMovement?.type ?: initialType) {
      "INCOME", "EXPENSE", "TRANSFER", "CREDIT_PAYMENT" -> t
      else -> "EXPENSE"
    }
  }
  var type by remember(initialMovement?.id, initialResolvedType) { mutableStateOf(initialResolvedType) }

  // Departmental Credit (DEPARTMENTAL_CREDIT) and Personal Loans (LOAN) are NEVER shown
  // as source accounts for regular Expenses or Incomes. They only appear when paying off debt!
  val sourceAccounts = remember(activeAccounts, type) {
    when (type) {
      "INCOME" -> activeAccounts.filter { it.canBeUsedForIncome }
      "EXPENSE" -> activeAccounts.filter { it.canBeUsedForExpense }
      "CREDIT_PAYMENT", "TRANSFER" -> activeAccounts.filter { it.canBeUsedForIncome }
      else -> activeAccounts.filter { it.canBeUsedForExpense }
    }
  }

  var accountId by remember(initialMovement?.id, activeAccountFilterId, lastUsedAccountId) {
    mutableStateOf(
      initialMovement?.accountId ?: resolvePreselectedMovementAccountId(
        activeFilterAccountId = activeAccountFilterId,
        lastUsedAccountId = lastUsedAccountId,
        eligibleAccounts = sourceAccounts
      )
    )
  }

  LaunchedEffect(sourceAccounts, activeAccountFilterId, lastUsedAccountId) {
    if (sourceAccounts.none { it.id == accountId }) {
      accountId = if (initialMovement != null) {
        sourceAccounts.firstOrNull()?.id ?: ""
      } else {
        resolvePreselectedMovementAccountId(
          activeFilterAccountId = activeAccountFilterId,
          lastUsedAccountId = lastUsedAccountId,
          eligibleAccounts = sourceAccounts
        )
      }
    }
  }

  val destCandidates = remember(activeAccounts, type, accountId) {
    when (type) {
      "CREDIT_PAYMENT" -> activeAccounts.filter { it.isDebtType }
      "TRANSFER" -> activeAccounts.filter { it.id != accountId && !it.isDepartmentalCredit }
      else -> emptyList()
    }
  }

  var toAccountId by remember(initialMovement?.id) {
    mutableStateOf(initialMovement?.toAccountId ?: destCandidates.firstOrNull()?.id ?: "")
  }

  LaunchedEffect(destCandidates) {
    if (destCandidates.none { it.id == toAccountId }) {
      toAccountId = destCandidates.firstOrNull()?.id ?: ""
    }
  }

  var amount by remember(initialMovement?.id) {
    mutableStateOf(initialMovement?.amount?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } ?: "")
  }
  var title by remember(initialMovement?.id) { mutableStateOf(initialMovement?.title ?: "") }
  var date by remember(initialMovement?.id) { mutableStateOf(initialMovement?.date ?: FinancialEngine.todayISO()) }

  val dynamicCats = remember(accountId, toAccountId, type, accountCategories, initialMovement?.category, destCandidates) {
    val destAcc = destCandidates.find { it.id == toAccountId }
    when (type) {
      "INCOME" -> {
        val custom = accountCategories
          .filter { it.accountId == accountId && it.type == "INCOME" }
          .map { it.name }
        val base = if (custom.isNotEmpty()) custom else FinancialEngine.INCOME_CATEGORIES
        val existing = initialMovement?.category?.takeIf { it.isNotBlank() && initialMovement.type == "INCOME" }
        (listOfNotNull(existing) + base + listOf("Sin categoría")).distinct()
      }
      "TRANSFER" -> {
        val customFrom = accountCategories
          .filter { it.accountId == accountId || it.accountId == toAccountId }
          .map { it.name }
        val existing = initialMovement?.category?.takeIf { it.isNotBlank() && initialMovement.type == "TRANSFER" }
        (listOfNotNull(existing) + listOf("Transferencia", "Sin categoría") + customFrom).distinct()
      }
      "CREDIT_PAYMENT" -> {
        val defaultDebtCat = if (destAcc?.isDepartmentalCredit == true) "Crédito departamental" else "Deudas / MSI"
        val customFrom = accountCategories
          .filter { (it.accountId == accountId || it.accountId == toAccountId) && it.type == "EXPENSE" }
          .map { it.name }
        val existing = initialMovement?.category?.takeIf { it.isNotBlank() && initialMovement.type == "CREDIT_PAYMENT" }
        (listOfNotNull(existing) + listOf(defaultDebtCat, "Deudas / MSI", "Crédito departamental", "Sin categoría") + customFrom).distinct()
      }
      else -> {
        val custom = accountCategories
          .filter { it.accountId == accountId && it.type == "EXPENSE" }
          .map { it.name }
        val base = if (custom.isNotEmpty()) custom else FinancialEngine.EXPENSE_CATEGORIES
        val existing = initialMovement?.category?.takeIf { it.isNotBlank() && initialMovement.type == "EXPENSE" }
        (listOfNotNull(existing) + base + listOf("Sin categoría")).distinct()
      }
    }
  }

  var category by remember(initialMovement?.id) {
    mutableStateOf(initialMovement?.category?.ifBlank { "Sin categoría" } ?: dynamicCats.firstOrNull() ?: "Sin categoría")
  }

  LaunchedEffect(dynamicCats, type) {
    if (category !in dynamicCats && dynamicCats.isNotEmpty()) {
      category = dynamicCats.first()
    }
  }

  FlujoSafeModalDialog(
    title = if (isEditing) "Editar movimiento" else "Registrar movimiento",
    subtitle = if (isEditing) {
      "Cambia monto, descripción, cuenta, categoría o tipo; los saldos se recalcularán automáticamente"
    } else {
      "Vinculado con las categorías de tu cuenta y reflejado en Gráficos"
    },
    onDismiss = { if (!isSaving) onDismiss() },
    dimAmount = dimAmount,
    dismissEnabled = !isSaving,
    footer = {
      if (isEditing && onDeleteMovement != null && initialMovement != null) {
        OutlinedButton(
          enabled = !isSaving,
          onClick = {
            onDeleteMovement(initialMovement.id)
            onDismiss()
          },
          colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseAccent),
          border = BorderStroke(1.dp, RoseAccent.copy(alpha = 0.6f)),
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
        ) {
          Icon(Icons.Default.Delete, contentDescription = "Eliminar", modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text("Eliminar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(modifier = Modifier.weight(1f))
      }
      TextButton(
        onClick = { if (!isSaving) onDismiss() },
        enabled = !isSaving,
        modifier = Modifier.testTag("cancel_movement_button")
      ) { Text("Cancelar") }
      Spacer(modifier = Modifier.width(8.dp))
      Button(
        enabled = !isSaving && sourceAccounts.isNotEmpty() && (Money.parseDecimalInput(amount) ?: 0.0) > 0.0 &&
          (type !in listOf("TRANSFER", "CREDIT_PAYMENT") || toAccountId.isNotBlank()),
        colors = ButtonDefaults.buttonColors(
          containerColor = if (type == "INCOME") EmeraldAccent else BluePrimaryDark,
          contentColor = Color.White
        ),
        onClick = {
          val amt = Money.parseDecimalInput(amount) ?: 0.0
          if (!isSaving && amt > 0.0 && accountId.isNotBlank()) {
            val destAcc = destCandidates.find { it.id == toAccountId }
            val resolvedCat = category.trim().ifBlank { "Sin categoría" }
            onSaveMovement(
              date,
              type,
              amt,
              accountId,
              if (type in listOf("TRANSFER", "CREDIT_PAYMENT")) toAccountId else null,
              title.trim().ifBlank {
                if (type == "CREDIT_PAYMENT" && destAcc != null) "Abono a ${destAcc.name}" else resolvedCat
              },
              resolvedCat
            )
            if (dismissOnSave) {
              onDismiss()
            }
          }
        },
        modifier = Modifier.testTag("save_movement_button")
      ) {
        Text(
          text = when {
            isSaving -> "Guardando..."
            isEditing -> "Guardar cambios"
            else -> "Guardar movimiento"
          },
          fontWeight = FontWeight.Bold
        )
      }
    }
  ) {
    Text(
      text = "Tipo de movimiento:",
      fontSize = 12.sp,
      fontWeight = FontWeight.Bold,
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    FlowRow(
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      listOf(
        "EXPENSE" to "Gasto",
        "INCOME" to "Ingreso",
        "TRANSFER" to "Transferencia",
        "CREDIT_PAYMENT" to "Abono deuda / Departamental"
      ).forEach { (k, label) ->
        FilterChip(
          selected = type == k,
          onClick = { type = k },
          label = { Text(label, fontSize = 12.sp, fontWeight = if (type == k) FontWeight.Bold else FontWeight.Medium) }
        )
      }
    }

    if (sourceAccounts.isEmpty()) {
      Text(
        text = "No tienes cuentas disponibles para este tipo de movimiento. Crea primero una cuenta de Débito o Efectivo en Cuentas y préstamos.",
        color = AmberAccent,
        fontSize = 13.sp
      )
    } else {
      FlujoAccountDropdownSelector(
        label = when (type) {
          "INCOME" -> "Cuenta donde ingresa el dinero (Débito / Efectivo):"
          "TRANSFER", "CREDIT_PAYMENT" -> "Cuenta origen (Débito / Efectivo):"
          else -> "Cuenta o tarjeta de cargo:"
        },
        accounts = sourceAccounts,
        selectedAccountId = accountId,
        onSelectAccount = { accountId = it }
      )

      if (type == "TRANSFER" || type == "CREDIT_PAYMENT") {
        if (destCandidates.isEmpty()) {
          Text(
            text = if (type == "CREDIT_PAYMENT") {
              "No tienes tarjetas, préstamos ni créditos departamentales registrados para abonar."
            } else {
              "Necesitas otra cuenta activa para realizar una transferencia."
            },
            color = AmberAccent,
            fontSize = 12.sp
          )
        } else {
          FlujoAccountDropdownSelector(
            label = if (type == "CREDIT_PAYMENT") {
              "Tarjeta / Préstamo / Crédito Departamental a abonar:"
            } else {
              "Cuenta destino:"
            },
            accounts = destCandidates,
            selectedAccountId = toAccountId,
            onSelectAccount = { toAccountId = it }
          )
        }
      }

      OutlinedTextField(
        value = amount,
        onValueChange = { amount = it },
        label = { Text("Monto ($)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth().testTag("movement_amount_input"),
        singleLine = true
      )

      OutlinedTextField(
        value = title,
        onValueChange = { title = it },
        label = { Text("Concepto / Descripción completa") },
        placeholder = { Text("Escribe tantos detalles como necesites (se mostrará completo)") },
        modifier = Modifier.fillMaxWidth().testTag("movement_title_input"),
        minLines = 2,
        maxLines = 5,
        singleLine = false
      )

      FlujoOptionDropdownSelector(
        label = "Categoría de la cuenta (o Sin categoría):",
        options = dynamicCats.map { catName ->
          catName to if (catName == "Sin categoría") "Sin categoría (No clasificar)" else catName
        },
        selectedKey = category,
        onSelectKey = { category = it }
      )

      FlujoDatePickerField(
        value = date,
        label = "Fecha (YYYY-MM-DD)",
        onDateSelectedIso = { date = it },
        fieldTestTag = "movement_date_input"
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoalFormDialog(
  initialGoal: GoalEntity?,
  liquidAccounts: List<AccountEntity> = emptyList(),
  onDismiss: () -> Unit,
  onSave: (GoalEntity, String?) -> Unit
) {
  val isEditing = initialGoal != null
  var name by remember { mutableStateOf(initialGoal?.name ?: "") }
  var target by remember { mutableStateOf(initialGoal?.target?.toString() ?: "20000") }
  var saved by remember { mutableStateOf(initialGoal?.saved?.toString() ?: "0") }
  var deadline by remember { mutableStateOf(initialGoal?.deadline ?: "2026-12-31") }

  val activeLiquidAccounts = remember(liquidAccounts) {
    liquidAccounts.filter { it.status != "CANCELLED" && it.canBeUsedForIncome }
  }
  var sourceAccountId by remember(activeLiquidAccounts) {
    mutableStateOf(activeLiquidAccounts.firstOrNull()?.id ?: "")
  }
  LaunchedEffect(activeLiquidAccounts) {
    if (activeLiquidAccounts.none { it.id == sourceAccountId }) {
      sourceAccountId = activeLiquidAccounts.firstOrNull()?.id ?: ""
    }
  }

  val parsedSavedAmount = if (isEditing) {
    initialGoal?.saved ?: 0.0
  } else {
    max(0.0, Money.parseDecimalInput(saved) ?: 0.0)
  }
  val requiresSourceAccount = !isEditing && parsedSavedAmount > 0.0
  val canSave = !requiresSourceAccount || (activeLiquidAccounts.isNotEmpty() && sourceAccountId.isNotBlank())

  FlujoSafeModalDialog(
    title = if (initialGoal == null) "Nueva meta de ahorro" else "Editar meta",
    subtitle = "Define tu monto objetivo y fecha límite",
    onDismiss = onDismiss,
    footer = {
      TextButton(onClick = onDismiss) { Text("Cancelar") }
      Spacer(modifier = Modifier.width(8.dp))
      Button(
        enabled = canSave,
        modifier = Modifier.testTag("save_goal_button"),
        onClick = {
          val t = max(1.0, Money.parseDecimalInput(target) ?: 1000.0)
          val s = if (isEditing) {
            initialGoal?.saved ?: 0.0
          } else {
            max(0.0, Money.parseDecimalInput(saved) ?: 0.0)
          }
          if (!FinancialEngine.isValidIsoDate(deadline)) {
            return@Button
          }
          val chosenSourceAcc = if (!isEditing && s > 0.0) sourceAccountId.takeIf { it.isNotBlank() } else null
          onSave(
            GoalEntity(
              id = initialGoal?.id ?: FinancialEngine.uid(),
              name = name.ifBlank { "Meta de ahorro" },
              target = t,
              saved = s,
              deadline = deadline
            ),
            chosenSourceAcc
          )
          onDismiss()
        }
      ) {
        Text("Guardar meta", fontWeight = FontWeight.Bold)
      }
    }
  ) {
    OutlinedTextField(
      value = name,
      onValueChange = { name = it },
      label = { Text("Nombre de la meta") },
      modifier = Modifier.fillMaxWidth().testTag("goal_name_input"),
      singleLine = true
    )
    OutlinedTextField(
      value = target,
      onValueChange = { target = it },
      label = { Text("Monto objetivo ($)") },
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
      modifier = Modifier.fillMaxWidth().testTag("goal_target_input"),
      singleLine = true
    )
    OutlinedTextField(
      value = saved,
      onValueChange = { if (!isEditing) saved = it },
      readOnly = isEditing,
      enabled = !isEditing,
      label = {
        Text(
          if (isEditing) "Saldo ahorrado (se modifica mediante Aportar / movimientos)"
          else "Ahorrado inicialmente ($)"
        )
      },
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
      modifier = Modifier.fillMaxWidth().testTag("goal_saved_input"),
      singleLine = true
    )
    if (requiresSourceAccount) {
      if (activeLiquidAccounts.isEmpty()) {
        Text(
          text = "Para iniciar con ahorro > $0 necesitas una cuenta de Débito o Efectivo activa, o pon $0 en Ahorrado inicialmente.",
          color = AmberAccent,
          fontSize = 12.sp,
          modifier = Modifier.testTag("goal_no_liquid_account_warning")
        )
      } else {
        FlujoAccountDropdownSelector(
          label = "Cuenta de origen para el ahorro inicial (Débito / Efectivo):",
          accounts = activeLiquidAccounts,
          selectedAccountId = sourceAccountId,
          onSelectAccount = { sourceAccountId = it },
          modifier = Modifier.testTag("goal_source_account_selector")
        )
      }
    }
    FlujoDatePickerField(
      value = deadline,
      label = "Fecha meta (YYYY-MM-DD)",
      onDateSelectedIso = { deadline = it },
      fieldTestTag = "goal_deadline_input"
    )
  }
}

@Composable
fun DepositGoalDialog(
  goal: GoalEntity,
  liquidAccounts: List<AccountEntity>,
  onDismiss: () -> Unit,
  onDeposit: (GoalEntity, String, Double) -> Unit
) {
  var fromAccountId by remember { mutableStateOf(liquidAccounts.firstOrNull()?.id ?: "") }
  var amount by remember { mutableStateOf("1000") }

  FlujoSafeModalDialog(
    title = "Aportar a ${goal.name}",
    subtitle = "Progreso actual: ${FinancialEngine.money(goal.saved)} / ${FinancialEngine.money(goal.target)}",
    onDismiss = onDismiss,
    footer = {
      TextButton(onClick = onDismiss) { Text("Cancelar") }
      Spacer(modifier = Modifier.width(8.dp))
      Button(
        enabled = liquidAccounts.isNotEmpty() && (Money.parseDecimalInput(amount) ?: 0.0) > 0.0,
        colors = ButtonDefaults.buttonColors(containerColor = EmeraldAccent, contentColor = Color.White),
        onClick = {
          val amt = Money.parseDecimalInput(amount) ?: 0.0
          if (amt > 0.0 && fromAccountId.isNotBlank()) {
            onDeposit(goal, fromAccountId, amt)
            onDismiss()
          }
        }
      ) {
        Text("Aportar", fontWeight = FontWeight.Bold)
      }
    }
  ) {
    if (liquidAccounts.isEmpty()) {
      Text("Crea primero una cuenta de Débito o Efectivo para transferir a tu meta.", color = AmberAccent, fontSize = 12.sp)
    } else {
      FlujoAccountDropdownSelector(
        label = "Seleccionar cuenta de origen (Débito / Efectivo):",
        accounts = liquidAccounts,
        selectedAccountId = fromAccountId,
        onSelectAccount = { fromAccountId = it }
      )

      OutlinedTextField(
        value = amount,
        onValueChange = { amount = it },
        label = { Text("Monto a aportar ($)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
        singleLine = true
      )
    }
  }
}
