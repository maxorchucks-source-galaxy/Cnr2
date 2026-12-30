package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.AccountCategoryEntity
import com.example.data.local.AccountEntity
import com.example.data.local.CopilotSessionEntity
import com.example.data.local.GoalEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.data.local.WishlistEntity
import com.example.domain.FinancialEngine
import com.example.domain.HomePrivacyAndSummaryFormatter
import com.example.domain.MovementTimeFormatter
import com.example.domain.formatMxn
import com.example.domain.toCents
import com.example.ui.theme.RoseAccent
import kotlin.math.abs

@Immutable
data class DbChangeDiffLine(
  val label: String,
  val before: String,
  val after: String
)

@Immutable
data class DbChangeConfirmSpec(
  val title: String,
  val summaryLines: List<String> = emptyList(),
  val diffLines: List<DbChangeDiffLine> = emptyList(),
  val confirmLabel: String,
  val isDestructive: Boolean = false,
  val onConfirm: () -> Unit
)

/**
 * Diálogo único minimalista de confirmación antes de eliminar o modificar registros existentes en la BD.
 * Protege contra doble toque (`alreadyExecuted`), permite cancelar de forma segura tocando fuera,
 * con el botón atrás o con "Cancelar".
 */
@Composable
fun ConfirmDbChangeDialog(
  spec: DbChangeConfirmSpec,
  onDismiss: () -> Unit
) {
  var alreadyExecuted by remember(spec) { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = {
      if (!alreadyExecuted) onDismiss()
    },
    title = {
      Text(
        text = spec.title,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 17.sp,
        modifier = Modifier.testTag("confirm_db_change_title")
      )
    },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        if (spec.summaryLines.isNotEmpty()) {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("confirm_db_change_summary")
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              spec.summaryLines.forEach { line ->
                Text(
                  text = line,
                  fontSize = 13.sp,
                  lineHeight = 18.sp,
                  color = MaterialTheme.colorScheme.onSurface
                )
              }
            }
          }
        }

        if (spec.diffLines.isNotEmpty()) {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("confirm_db_change_diff")
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              spec.diffLines.forEach { diff ->
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                  Text(
                    text = diff.label,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                  Text(
                    text = "${diff.before} → ${diff.after}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                  )
                }
              }
            }
          }
        }
      }
    },
    confirmButton = {
      Button(
        enabled = !alreadyExecuted,
        onClick = {
          if (alreadyExecuted) return@Button
          alreadyExecuted = true
          onDismiss()
          spec.onConfirm()
        },
        colors = if (spec.isDestructive) {
          ButtonDefaults.buttonColors(containerColor = RoseAccent, contentColor = Color.White)
        } else {
          ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
          )
        },
        modifier = Modifier
          .heightIn(min = 48.dp)
          .testTag("confirm_db_change_confirm_btn")
      ) {
        Text(spec.confirmLabel, fontWeight = FontWeight.Bold)
      }
    },
    dismissButton = {
      Row {
        TextButton(
          enabled = !alreadyExecuted,
          onClick = { if (!alreadyExecuted) onDismiss() },
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("confirm_db_change_cancel_btn")
        ) {
          Text("Cancelar")
        }
      }
    }
  )
}

object DbChangeConfirmFactory {

  private fun formatAmount(amountCents: Long, hideAmounts: Boolean): String =
    if (hideAmounts) HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT else amountCents.formatMxn()

  private fun formatAmount(amountMxn: Double, hideAmounts: Boolean): String =
    formatAmount(amountMxn.toCents(), hideAmounts)

  private fun formatForeignAmount(amount: Double, currency: String, hideAmounts: Boolean): String {
    if (hideAmounts) return HomePrivacyAndSummaryFormatter.MASKED_HOME_AMOUNT
    val upper = currency.trim().uppercase()
    val formatted = when (upper) {
      "JPY" -> String.format(java.util.Locale.US, "¥%,.0f", amount)
      "HKD" -> String.format(java.util.Locale.US, "HK$%,.2f", amount)
      "USD" -> String.format(java.util.Locale.US, "US$%,.2f", amount)
      "EUR" -> String.format(java.util.Locale.US, "€%,.2f", amount)
      else -> amount.toCents().formatMxn()
    }
    return if (upper == "MXN") formatted else "$formatted $upper"
  }

  private fun movementTypeLabel(type: String): String = when (type) {
    "INCOME" -> "Ingreso"
    "EXPENSE" -> "Gasto"
    "TRANSFER" -> "Transferencia"
    "CREDIT_PAYMENT" -> "Pago de tarjeta"
    "ADJUST" -> "Ajuste"
    else -> type
  }

  private fun accountTypeLabel(type: String): String = when (type) {
    "DEBIT" -> "Débito"
    "CASH" -> "Efectivo"
    "CREDIT" -> "Tarjeta de crédito"
    "LOAN" -> "Préstamo"
    "DEPT_STORE", "DEPARTMENTAL_CREDIT", "CREDIT_DEPT" -> "Departamental"
    else -> type
  }

  private fun obligationTypeLabel(type: String): String = when (type) {
    "INCOME" -> "Ingreso programado"
    "DEBT_INSTALLMENT" -> "Cuota / deuda"
    else -> "Gasto programado"
  }

  private fun categoryTypeLabel(type: String): String =
    if (type == "INCOME") "Ingreso" else "Gasto"

  private fun formatTimeLabel(rawTime: String?): String =
    MovementTimeFormatter.sanitizeTimeOrNull(rawTime) ?: "sin hora"

  private fun accountName(accounts: List<AccountEntity>, id: String?): String {
    if (id.isNullOrBlank()) return "Sin cuenta"
    return accounts.firstOrNull { it.id == id }?.name ?: id
  }

  private fun accountFlowLabel(
    type: String,
    accountId: String,
    toAccountId: String?,
    accounts: List<AccountEntity>
  ): String {
    val origin = accountName(accounts, accountId)
    return if (type in listOf("TRANSFER", "CREDIT_PAYMENT") && !toAccountId.isNullOrBlank()) {
      "$origin → ${accountName(accounts, toAccountId)}"
    } else {
      origin
    }
  }

  fun deleteMovement(
    movement: MovementEntity,
    accounts: List<AccountEntity>,
    hideAmounts: Boolean,
    onConfirm: () -> Unit
  ): DbChangeConfirmSpec {
    return DbChangeConfirmSpec(
      title = "¿Eliminar este movimiento?",
      summaryLines = listOf(
        "Tipo: ${movementTypeLabel(movement.type)}",
        "Título: ${movement.title.ifBlank { "Sin título" }}",
        "Monto: ${formatAmount(movement.amountCents, hideAmounts)}",
        "Fecha: ${movement.date} • ${formatTimeLabel(movement.time)}",
        "Categoría: ${movement.category.ifBlank { "Sin categoría" }}",
        "Cuenta: ${accountFlowLabel(movement.type, movement.accountId, movement.toAccountId, accounts)}"
      ),
      confirmLabel = "Sí, eliminar",
      isDestructive = true,
      onConfirm = onConfirm
    )
  }

  fun editMovement(
    before: MovementEntity,
    newDate: String,
    newTime: String?,
    newType: String,
    newAmountMxn: Double,
    newAccountId: String,
    newToAccountId: String?,
    newTitle: String,
    newCategory: String,
    accounts: List<AccountEntity>,
    hideAmounts: Boolean,
    onConfirm: () -> Unit
  ): DbChangeConfirmSpec? {
    val diffs = mutableListOf<DbChangeDiffLine>()
    val cleanBeforeTime = MovementTimeFormatter.sanitizeTimeOrNull(before.time)
    val cleanAfterTime = MovementTimeFormatter.sanitizeTimeOrNull(newTime)
    val cleanNewAmountCents = newAmountMxn.toCents()
    val cleanBeforeTo = before.toAccountId?.takeIf { it.isNotBlank() }
    val cleanAfterTo = newToAccountId?.takeIf { it.isNotBlank() }

    if (before.type != newType) {
      diffs += DbChangeDiffLine("Tipo", movementTypeLabel(before.type), movementTypeLabel(newType))
    }
    if (before.title.trim() != newTitle.trim()) {
      diffs += DbChangeDiffLine("Título", before.title.ifBlank { "Sin título" }, newTitle.ifBlank { "Sin título" })
    }
    if (before.amountCents != cleanNewAmountCents) {
      diffs += DbChangeDiffLine(
        "Monto",
        formatAmount(before.amountCents, hideAmounts),
        formatAmount(cleanNewAmountCents, hideAmounts)
      )
    }
    if (before.date != newDate) {
      diffs += DbChangeDiffLine("Fecha", before.date, newDate)
    }
    if (cleanBeforeTime != cleanAfterTime) {
      diffs += DbChangeDiffLine("Hora", formatTimeLabel(cleanBeforeTime), formatTimeLabel(cleanAfterTime))
    }
    if (before.category.trim() != newCategory.trim()) {
      diffs += DbChangeDiffLine("Categoría", before.category.ifBlank { "Sin categoría" }, newCategory.ifBlank { "Sin categoría" })
    }
    if (before.accountId != newAccountId || cleanBeforeTo != cleanAfterTo) {
      diffs += DbChangeDiffLine(
        "Cuenta",
        accountFlowLabel(before.type, before.accountId, cleanBeforeTo, accounts),
        accountFlowLabel(newType, newAccountId, cleanAfterTo, accounts)
      )
    }

    if (diffs.isEmpty()) return null
    return DbChangeConfirmSpec(
      title = "¿Guardar estos cambios?",
      summaryLines = listOf("Movimiento: ${before.title.ifBlank { movementTypeLabel(before.type) }}"),
      diffLines = diffs,
      confirmLabel = "Sí, guardar",
      isDestructive = false,
      onConfirm = onConfirm
    )
  }

  fun deleteAccount(
    account: AccountEntity,
    hideAmounts: Boolean,
    onConfirm: () -> Unit
  ): DbChangeConfirmSpec {
    val balanceLabel = if (account.isDebtType) "Deuda actual" else "Saldo actual"
    val lines = mutableListOf(
      "Nombre: ${account.name}",
      "Tipo: ${accountTypeLabel(account.type)}",
      "$balanceLabel: ${formatAmount(account.balanceCents, hideAmounts)}"
    )
    account.creditLimitCents?.takeIf { it > 0L }?.let { limitCents ->
      lines += "Límite: ${formatAmount(limitCents, hideAmounts)}"
    }
    return DbChangeConfirmSpec(
      title = "¿Eliminar esta cuenta?",
      summaryLines = lines,
      confirmLabel = "Sí, eliminar",
      isDestructive = true,
      onConfirm = onConfirm
    )
  }

  fun editAccount(
    before: AccountEntity,
    after: AccountEntity,
    hideAmounts: Boolean,
    onConfirm: () -> Unit
  ): DbChangeConfirmSpec? {
    val diffs = mutableListOf<DbChangeDiffLine>()
    if (before.name.trim() != after.name.trim()) {
      diffs += DbChangeDiffLine("Nombre", before.name, after.name)
    }
    if (before.bankName.trim() != after.bankName.trim()) {
      diffs += DbChangeDiffLine("Banco", before.bankName.ifBlank { "Sin banco" }, after.bankName.ifBlank { "Sin banco" })
    }
    if (before.type != after.type) {
      diffs += DbChangeDiffLine("Tipo", accountTypeLabel(before.type), accountTypeLabel(after.type))
    }
    if (before.balanceCents != after.balanceCents) {
      val label = if (after.isDebtType) "Deuda" else "Saldo"
      diffs += DbChangeDiffLine(
        label,
        formatAmount(before.balanceCents, hideAmounts),
        formatAmount(after.balanceCents, hideAmounts)
      )
    }
    if (before.creditLimitCents != after.creditLimitCents) {
      diffs += DbChangeDiffLine(
        "Límite de crédito",
        before.creditLimitCents?.let { formatAmount(it, hideAmounts) } ?: "Sin límite",
        after.creditLimitCents?.let { formatAmount(it, hideAmounts) } ?: "Sin límite"
      )
    }
    if (before.cutoffDay != after.cutoffDay) {
      diffs += DbChangeDiffLine(
        "Día de corte",
        before.cutoffDay?.toString() ?: "Sin dato",
        after.cutoffDay?.toString() ?: "Sin dato"
      )
    }
    if (before.paymentDueDay != after.paymentDueDay) {
      diffs += DbChangeDiffLine(
        "Día límite de pago",
        before.paymentDueDay?.toString() ?: "Sin dato",
        after.paymentDueDay?.toString() ?: "Sin dato"
      )
    }
    if (before.paymentDueDaysAfterCutoff != after.paymentDueDaysAfterCutoff) {
      diffs += DbChangeDiffLine(
        "Días tras corte",
        before.paymentDueDaysAfterCutoff?.toString() ?: "Sin dato",
        after.paymentDueDaysAfterCutoff?.toString() ?: "Sin dato"
      )
    }
    if (before.monthlyPaymentCents != after.monthlyPaymentCents) {
      diffs += DbChangeDiffLine(
        "Pago mensual",
        before.monthlyPaymentCents?.let { formatAmount(it, hideAmounts) } ?: "Sin dato",
        after.monthlyPaymentCents?.let { formatAmount(it, hideAmounts) } ?: "Sin dato"
      )
    }
    if (before.aprBps != after.aprBps) {
      val beforeApr = before.aprBps?.let { "${String.format(java.util.Locale.US, "%.2f", it / 100.0)}%" } ?: "Sin dato"
      val afterApr = after.aprBps?.let { "${String.format(java.util.Locale.US, "%.2f", it / 100.0)}%" } ?: "Sin dato"
      diffs += DbChangeDiffLine("Tasa anual", beforeApr, afterApr)
    }
    if (before.status != after.status) {
      diffs += DbChangeDiffLine("Estado", before.status, after.status)
    }
    if (before.color != after.color) {
      diffs += DbChangeDiffLine("Color", before.color, after.color)
    }

    if (diffs.isEmpty()) return null
    return DbChangeConfirmSpec(
      title = "¿Guardar estos cambios?",
      summaryLines = listOf("Cuenta: ${before.name} (${accountTypeLabel(before.type)})"),
      diffLines = diffs,
      confirmLabel = "Sí, guardar",
      isDestructive = false,
      onConfirm = onConfirm
    )
  }

  fun adjustAccountBalance(
    account: AccountEntity,
    newBalanceMxn: Double,
    hideAmounts: Boolean,
    onConfirm: () -> Unit
  ): DbChangeConfirmSpec? {
    val newCents = newBalanceMxn.toCents()
    if (abs(account.balanceCents - newCents) == 0L) return null
    val label = if (account.isDebtType) "Deuda" else "Saldo"
    return DbChangeConfirmSpec(
      title = "¿Guardar ajuste de saldo?",
      summaryLines = listOf("Cuenta: ${account.name} (${accountTypeLabel(account.type)})"),
      diffLines = listOf(
        DbChangeDiffLine(
          label = label,
          before = formatAmount(account.balanceCents, hideAmounts),
          after = formatAmount(newCents, hideAmounts)
        )
      ),
      confirmLabel = "Sí, guardar",
      isDestructive = false,
      onConfirm = onConfirm
    )
  }

  fun deleteObligation(
    obligation: ObligationEntity,
    hideAmounts: Boolean,
    onConfirm: () -> Unit
  ): DbChangeConfirmSpec {
    val schedule = obligation.dueDate?.takeIf { it.isNotBlank() }
      ?: obligation.dayOfMonth?.let { "Día $it" }
      ?: obligation.frequency
    return DbChangeConfirmSpec(
      title = "¿Eliminar este pago programado?",
      summaryLines = listOf(
        "Nombre: ${obligation.title}",
        "Tipo: ${obligationTypeLabel(obligation.type)}",
        "Monto: ${formatAmount(obligation.amountCents, hideAmounts)}",
        "Fecha / frecuencia: $schedule"
      ),
      confirmLabel = "Sí, eliminar",
      isDestructive = true,
      onConfirm = onConfirm
    )
  }

  fun editObligation(
    before: ObligationEntity,
    after: ObligationEntity,
    accounts: List<AccountEntity>,
    hideAmounts: Boolean,
    onConfirm: () -> Unit
  ): DbChangeConfirmSpec? {
    val diffs = mutableListOf<DbChangeDiffLine>()
    if (before.title.trim() != after.title.trim()) {
      diffs += DbChangeDiffLine("Nombre", before.title, after.title)
    }
    if (before.type != after.type) {
      diffs += DbChangeDiffLine("Tipo", obligationTypeLabel(before.type), obligationTypeLabel(after.type))
    }
    if (before.amountCents != after.amountCents) {
      diffs += DbChangeDiffLine(
        "Monto",
        formatAmount(before.amountCents, hideAmounts),
        formatAmount(after.amountCents, hideAmounts)
      )
    }
    if (before.category.trim() != after.category.trim()) {
      diffs += DbChangeDiffLine("Categoría", before.category, after.category)
    }
    if (before.frequency != after.frequency) {
      diffs += DbChangeDiffLine("Frecuencia", before.frequency, after.frequency)
    }
    if (before.dayOfMonth != after.dayOfMonth) {
      diffs += DbChangeDiffLine(
        "Día del mes",
        before.dayOfMonth?.toString() ?: "Sin dato",
        after.dayOfMonth?.toString() ?: "Sin dato"
      )
    }
    if (before.dueDate != after.dueDate) {
      diffs += DbChangeDiffLine(
        "Fecha",
        before.dueDate?.ifBlank { "Sin fecha" } ?: "Sin fecha",
        after.dueDate?.ifBlank { "Sin fecha" } ?: "Sin fecha"
      )
    }
    if (before.linkedAccountId != after.linkedAccountId) {
      diffs += DbChangeDiffLine(
        "Cuenta vinculada",
        accountName(accounts, before.linkedAccountId),
        accountName(accounts, after.linkedAccountId)
      )
    }
    if (before.done != after.done) {
      diffs += DbChangeDiffLine(
        "Estado",
        if (before.done) "Pagado" else "Pendiente",
        if (after.done) "Pagado" else "Pendiente"
      )
    }
    if (diffs.isEmpty()) return null
    return DbChangeConfirmSpec(
      title = "¿Guardar estos cambios?",
      summaryLines = listOf("Pago programado: ${before.title}"),
      diffLines = diffs,
      confirmLabel = "Sí, guardar",
      isDestructive = false,
      onConfirm = onConfirm
    )
  }

  fun deleteGoal(
    goal: GoalEntity,
    hideAmounts: Boolean,
    onConfirm: () -> Unit
  ): DbChangeConfirmSpec {
    return DbChangeConfirmSpec(
      title = "¿Eliminar esta meta?",
      summaryLines = listOf(
        "Nombre: ${goal.name}",
        "Ahorrado: ${formatAmount(goal.savedCents, hideAmounts)}",
        "Meta: ${formatAmount(goal.targetCents, hideAmounts)}",
        "Fecha objetivo: ${goal.deadline.ifBlank { "Sin fecha" }}"
      ),
      confirmLabel = "Sí, eliminar",
      isDestructive = true,
      onConfirm = onConfirm
    )
  }

  fun editGoal(
    before: GoalEntity,
    after: GoalEntity,
    hideAmounts: Boolean,
    onConfirm: () -> Unit
  ): DbChangeConfirmSpec? {
    val diffs = mutableListOf<DbChangeDiffLine>()
    if (before.name.trim() != after.name.trim()) {
      diffs += DbChangeDiffLine("Nombre", before.name, after.name)
    }
    if (before.targetCents != after.targetCents) {
      diffs += DbChangeDiffLine(
        "Monto objetivo",
        formatAmount(before.targetCents, hideAmounts),
        formatAmount(after.targetCents, hideAmounts)
      )
    }
    if (before.savedCents != after.savedCents) {
      diffs += DbChangeDiffLine(
        "Ahorrado",
        formatAmount(before.savedCents, hideAmounts),
        formatAmount(after.savedCents, hideAmounts)
      )
    }
    if (before.deadline != after.deadline) {
      diffs += DbChangeDiffLine("Fecha objetivo", before.deadline, after.deadline)
    }
    if (diffs.isEmpty()) return null
    return DbChangeConfirmSpec(
      title = "¿Guardar estos cambios?",
      summaryLines = listOf("Meta: ${before.name}"),
      diffLines = diffs,
      confirmLabel = "Sí, guardar",
      isDestructive = false,
      onConfirm = onConfirm
    )
  }

  fun deleteWishlistItem(
    item: WishlistEntity,
    hideAmounts: Boolean,
    onConfirm: () -> Unit
  ): DbChangeConfirmSpec {
    val kind = if (item.type == "PREORDER") "preventa" else "deseo"
    val dateLabel = item.releaseDate.ifBlank { item.preorderDate }.ifBlank { "Sin fecha" }
    return DbChangeConfirmSpec(
      title = "¿Eliminar esta $kind?",
      summaryLines = listOf(
        "Nombre: ${item.title}",
        "Tienda: ${item.store.ifBlank { "Sin tienda" }}",
        "Precio: ${formatForeignAmount(item.price, item.currency, hideAmounts)}",
        "Fecha: $dateLabel"
      ),
      confirmLabel = "Sí, eliminar",
      isDestructive = true,
      onConfirm = onConfirm
    )
  }

  fun editWishlistItem(
    before: WishlistEntity,
    after: WishlistEntity,
    hideAmounts: Boolean,
    onConfirm: () -> Unit
  ): DbChangeConfirmSpec? {
    val diffs = mutableListOf<DbChangeDiffLine>()
    if (before.title.trim() != after.title.trim()) {
      diffs += DbChangeDiffLine("Título", before.title, after.title)
    }
    if (before.type != after.type) {
      diffs += DbChangeDiffLine(
        "Tipo",
        if (before.type == "PREORDER") "Preventa" else "Deseo",
        if (after.type == "PREORDER") "Preventa" else "Deseo"
      )
    }
    if (before.store.trim() != after.store.trim()) {
      diffs += DbChangeDiffLine("Tienda", before.store.ifBlank { "Sin tienda" }, after.store.ifBlank { "Sin tienda" })
    }
    if (before.priceCents != after.priceCents || before.currency != after.currency) {
      diffs += DbChangeDiffLine(
        "Precio",
        formatForeignAmount(before.price, before.currency, hideAmounts),
        formatForeignAmount(after.price, after.currency, hideAmounts)
      )
    }
    if (before.preorderDate != after.preorderDate) {
      diffs += DbChangeDiffLine(
        "Fecha preventa",
        before.preorderDate.ifBlank { "Sin fecha" },
        after.preorderDate.ifBlank { "Sin fecha" }
      )
    }
    if (before.releaseDate != after.releaseDate) {
      diffs += DbChangeDiffLine(
        "Fecha lanzamiento",
        before.releaseDate.ifBlank { "Sin fecha" },
        after.releaseDate.ifBlank { "Sin fecha" }
      )
    }
    if (before.status != after.status) {
      diffs += DbChangeDiffLine("Estado", before.status, after.status)
    }
    if (before.notes.trim() != after.notes.trim()) {
      diffs += DbChangeDiffLine(
        "Notas",
        before.notes.ifBlank { "Sin notas" },
        after.notes.ifBlank { "Sin notas" }
      )
    }
    if (before.url.trim() != after.url.trim()) {
      diffs += DbChangeDiffLine(
        "Enlace",
        if (before.url.isBlank()) "Sin enlace" else "Actualizado",
        if (after.url.isBlank()) "Sin enlace" else "Nuevo enlace"
      )
    }
    if (diffs.isEmpty()) return null
    return DbChangeConfirmSpec(
      title = "¿Guardar estos cambios?",
      summaryLines = listOf("Registro: ${before.title}"),
      diffLines = diffs,
      confirmLabel = "Sí, guardar",
      isDestructive = false,
      onConfirm = onConfirm
    )
  }

  fun deleteCategory(
    category: AccountCategoryEntity,
    accounts: List<AccountEntity>,
    onConfirm: () -> Unit
  ): DbChangeConfirmSpec {
    return DbChangeConfirmSpec(
      title = "¿Eliminar esta categoría?",
      summaryLines = listOf(
        "Nombre: ${category.name}",
        "Tipo: ${categoryTypeLabel(category.type)}",
        "Cuenta: ${accountName(accounts, category.accountId)}"
      ),
      confirmLabel = "Sí, eliminar",
      isDestructive = true,
      onConfirm = onConfirm
    )
  }

  fun editCategory(
    before: AccountCategoryEntity,
    newName: String,
    newIcon: String,
    newType: String,
    accounts: List<AccountEntity>,
    onConfirm: () -> Unit
  ): DbChangeConfirmSpec? {
    val diffs = mutableListOf<DbChangeDiffLine>()
    if (before.name.trim() != newName.trim()) {
      diffs += DbChangeDiffLine("Nombre", before.name, newName.trim())
    }
    if (before.type != newType) {
      diffs += DbChangeDiffLine("Tipo", categoryTypeLabel(before.type), categoryTypeLabel(newType))
    }
    if (before.icon != newIcon) {
      diffs += DbChangeDiffLine("Ícono", before.icon, newIcon)
    }
    if (diffs.isEmpty()) return null
    return DbChangeConfirmSpec(
      title = "¿Guardar estos cambios?",
      summaryLines = listOf("Categoría en ${accountName(accounts, before.accountId)}"),
      diffLines = diffs,
      confirmLabel = "Sí, guardar",
      isDestructive = false,
      onConfirm = onConfirm
    )
  }

  fun editBudget(
    category: String,
    beforeLimitMxn: Double,
    afterLimitMxn: Double,
    hideAmounts: Boolean,
    onConfirm: () -> Unit
  ): DbChangeConfirmSpec? {
    val beforeCents = beforeLimitMxn.toCents()
    val afterCents = afterLimitMxn.toCents()
    if (beforeCents == afterCents) return null
    val beforeLabel = if (beforeCents <= 0L) "Sin tope" else formatAmount(beforeCents, hideAmounts)
    val afterLabel = if (afterCents <= 0L) "Sin tope" else formatAmount(afterCents, hideAmounts)
    return DbChangeConfirmSpec(
      title = "¿Guardar estos cambios?",
      summaryLines = listOf("Presupuesto: $category"),
      diffLines = listOf(DbChangeDiffLine("Límite mensual", beforeLabel, afterLabel)),
      confirmLabel = "Sí, guardar",
      isDestructive = false,
      onConfirm = onConfirm
    )
  }

  fun deleteCopilotSession(
    session: CopilotSessionEntity,
    onConfirm: () -> Unit
  ): DbChangeConfirmSpec {
    return DbChangeConfirmSpec(
      title = "¿Eliminar esta conversación?",
      summaryLines = listOf("Conversación: ${session.title.ifBlank { "Sin título" }}"),
      confirmLabel = "Sí, eliminar",
      isDestructive = true,
      onConfirm = onConfirm
    )
  }
}
