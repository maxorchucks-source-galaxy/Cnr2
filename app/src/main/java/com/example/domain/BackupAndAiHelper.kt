package com.example.domain

import com.example.data.local.AccountCategoryEntity
import com.example.data.local.AccountEntity
import com.example.data.local.BudgetEntity
import com.example.data.local.GoalEntity
import com.example.data.local.MovementEntity
import com.example.data.local.ObligationEntity
import com.example.data.local.WishlistEntity
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

class BackupValidationException(message: String) : IllegalArgumentException(message)

data class BackupBundleV3(
  val userName: String?,
  val themeColor: String? = null,
  val customThemeColorHex: String? = null,
  val themeMode: String? = null,
  val accounts: List<AccountEntity>,
  val accountCategories: List<AccountCategoryEntity>,
  val movements: List<MovementEntity>,
  val obligations: List<ObligationEntity>,
  val budgets: List<BudgetEntity>,
  val goals: List<GoalEntity>,
  val wishlist: List<WishlistEntity>
)

object BackupAndAiHelper {

  fun escapeCsvCell(raw: String): String {
    val rawFirst = raw.firstOrNull()
    val trimmedFirst = raw.trimStart().firstOrNull()
    val formulaSafe = if (
      rawFirst == '\t' ||
      rawFirst == '\r' ||
      (trimmedFirst != null && (
        trimmedFirst == '=' ||
          trimmedFirst == '+' ||
          trimmedFirst == '-' ||
          trimmedFirst == '@' ||
          trimmedFirst == '\t' ||
          trimmedFirst == '\r'
        ))
    ) {
      "'$raw"
    } else {
      raw
    }
    return if (
      formulaSafe.startsWith("'") ||
      formulaSafe.any { it == ';' || it == '"' || it == '\n' || it == '\r' }
    ) {
      "\"${formulaSafe.replace("\"", "\"\"")}\""
    } else {
      formulaSafe
    }
  }

  fun exportBackupJson(
    userName: String,
    accounts: List<AccountEntity>,
    accountCategories: List<AccountCategoryEntity>,
    movements: List<MovementEntity>,
    obligations: List<ObligationEntity>,
    budgets: List<BudgetEntity>,
    goals: List<GoalEntity>,
    wishlist: List<WishlistEntity>,
    themeColor: String = "PURE_WHITE_MONO",
    themeMode: String = "m3dark",
    customThemeColorHex: String? = null
  ): String {
    val root = JSONObject()
    root.put("version", 3)
    root.put("app", "FlujoControl Pro Native")
    root.put("exportedAt", FinancialEngine.todayISO())
    root.put("userName", userName.take(100).replace("<", "").replace(">", ""))
    val sanitizedThemeColor = FinancialEnums.sanitizeThemeColor(themeColor)
    root.put("theme_color", sanitizedThemeColor)
    root.put("theme_mode", FinancialEnums.sanitizeThemeMode(themeMode))
    val validCustomHex = FinancialEnums.sanitizeCustomThemeHex(customThemeColorHex)
    if (sanitizedThemeColor == com.example.ui.theme.M3ThemePalettes.CUSTOM_THEME_COLOR_KEY && validCustomHex != null) {
      root.put("theme_color_custom_hex", validCustomHex)
    }

    val accArr = JSONArray()
    accounts.forEach { a ->
      val o = JSONObject()
      o.put("id", a.id)
      o.put("name", a.name)
      o.put("bankName", a.bankName)
      o.put("type", a.type)
      o.put("balance", a.balance)
      a.totalOriginal?.let { o.put("totalOriginal", it) }
      a.monthlyPayment?.let { o.put("monthlyPayment", it) }
      a.creditLimit?.let { o.put("creditLimit", it) }
      a.cutoffDay?.let { o.put("cutoffDay", it) }
      a.paymentDueDay?.let { o.put("paymentDueDay", it) }
      a.paymentDueDaysAfterCutoff?.let { o.put("paymentDueDaysAfterCutoff", it) }
      a.minimumPaymentFixed?.let { o.put("minimumPaymentFixed", it) }
      a.endDate?.let { o.put("endDate", it) }
      a.apr?.let { o.put("apr", it) }
      o.put("color", a.color)
      a.imageUrl?.let { o.put("imageUrl", it) }
      o.put("status", a.status)
      accArr.put(o)
    }
    root.put("accounts", accArr)

    val catArr = JSONArray()
    accountCategories.forEach { c ->
      val o = JSONObject()
      o.put("id", c.id)
      o.put("accountId", c.accountId)
      o.put("name", c.name)
      o.put("type", c.type)
      o.put("icon", c.icon)
      catArr.put(o)
    }
    root.put("accountCategories", catArr)

    val movArr = JSONArray()
    movements.forEach { m ->
      val o = JSONObject()
      o.put("id", m.id)
      o.put("date", m.date)
      MovementTimeFormatter.sanitizeTimeOrNull(m.time)?.let { o.put("time", it) }
      o.put("type", m.type)
      o.put("amount", m.amount)
      o.put("accountId", m.accountId)
      m.toAccountId?.let { o.put("toAccountId", it) }
      o.put("title", m.title)
      o.put("category", m.category)
      m.obligationId?.let { o.put("obligationId", it) }
      m.goalId?.let { o.put("goalId", it) }
      m.receipt?.let { o.put("receipt", it) }
      movArr.put(o)
    }
    root.put("movements", movArr)

    val obArr = JSONArray()
    obligations.forEach { ob ->
      val o = JSONObject()
      o.put("id", ob.id)
      o.put("title", ob.title)
      o.put("type", ob.type)
      o.put("category", ob.category)
      o.put("amount", ob.amount)
      o.put("frequency", ob.frequency)
      ob.dayOfMonth?.let { o.put("dayOfMonth", it) }
      ob.dayOfWeek?.let { o.put("dayOfWeek", it) }
      ob.dueDate?.let { o.put("dueDate", it) }
      ob.totalInstallments?.let { o.put("totalInstallments", it) }
      ob.paidInstallments?.let { o.put("paidInstallments", it) }
      o.put("paymentRestriction", ob.paymentRestriction)
      ob.linkedAccountId?.let { o.put("linkedAccountId", it) }
      ob.lastPaidKey?.let { o.put("lastPaidKey", it) }
      o.put("done", ob.done)
      o.put("reminderEnabled", ob.reminderEnabled)
      o.put("reminderDaysBefore", ob.reminderDaysBefore)
      o.put("reminderHour", ob.reminderHour)
      ob.anchorMonth?.let { o.put("anchorMonth", it) }
      o.put("isCutoffNotice", ob.isCutoffNotice)
      obArr.put(o)
    }
    root.put("obligations", obArr)

    val budArr = JSONArray()
    val budObj = JSONObject()
    budgets.forEach { b ->
      val o = JSONObject()
      o.put("category", b.category)
      o.put("monthlyLimit", b.monthlyLimit)
      budArr.put(o)
      budObj.put(b.category, b.monthlyLimit)
    }
    root.put("budgets", budArr)
    root.put("budgetsMap", budObj)

    val goalArr = JSONArray()
    goals.forEach { g ->
      val o = JSONObject()
      o.put("id", g.id)
      o.put("name", g.name)
      o.put("target", g.target)
      o.put("saved", g.saved)
      o.put("deadline", g.deadline)
      goalArr.put(o)
    }
    root.put("goals", goalArr)

    val wishArr = JSONArray()
    wishlist.forEach { w ->
      val o = JSONObject()
      o.put("id", w.id)
      o.put("type", w.type)
      o.put("title", w.title)
      o.put("store", w.store)
      o.put("preorderDate", w.preorderDate)
      o.put("releaseDate", w.releaseDate)
      o.put("currency", w.currency)
      o.put("price", w.price)
      o.put("url", w.url)
      o.put("notes", w.notes)
      o.put("status", w.status)
      w.imageUrl?.takeIf { it.isNotBlank() }?.let { o.put("imageUrl", it) }
      if (w.releaseDateEstimated) o.put("releaseDateEstimated", true)
      w.releaseOriginalLabel?.takeIf { it.isNotBlank() }?.let { o.put("releaseOriginalLabel", it) }
      w.storeStatus?.takeIf { it.isNotBlank() }?.let { o.put("storeStatus", it) }
      wishArr.put(o)
    }
    root.put("wishlist", wishArr)

    return root.toString(2)
  }

  private fun requireValidAmount(value: Double, fieldName: String, index: Int) {
    if (!FinancialEnums.isValidFinancialAmount(value)) {
      throw BackupValidationException(
        "Monto financiero inválido en $fieldName[$index]: $value (máximo permitido 999,999,999.99)"
      )
    }
  }

  fun parseBackupJson(rawJson: String, strictValidation: Boolean = true): BackupBundleV3 {
    val root = try {
      JSONObject(rawJson)
    } catch (e: Exception) {
      throw BackupValidationException("El archivo no contiene un JSON válido.")
    }

    val dataObj = if (root.has("data") && root.optJSONObject("data") != null) {
      root.getJSONObject("data")
    } else {
      root
    }

    val version = if (root.has("version")) root.optInt("version", -1) else dataObj.optInt("version", 3)
    if (strictValidation && root.has("version") && version != 3) {
      throw BackupValidationException(
        "Versión de respaldo no compatible: se esperaba v3, se recibió v$version"
      )
    }

    val userName = dataObj.optString("userName", "").takeIf { it.isNotBlank() }
    if (strictValidation && userName != null && !FinancialEnums.isValidUserName(userName)) {
      throw BackupValidationException(
        "Campo userName inválido: máximo 100 caracteres y sin etiquetas HTML (< o >)."
      )
    }

    val rawThemeColor = dataObj.optString("theme_color", dataObj.optString("themeColor", "")).takeIf { it.isNotBlank() }
    val normalizedRawThemeColor = rawThemeColor?.trim()?.uppercase(java.util.Locale.US)
    if (strictValidation && normalizedRawThemeColor != null && normalizedRawThemeColor !in FinancialEnums.ALLOWED_THEME_COLORS) {
      throw BackupValidationException("Color de tema no permitido en respaldo: $rawThemeColor")
    }
    val rawCustomHex = dataObj.optString("theme_color_custom_hex", dataObj.optString("themeColorCustomHex", ""))
      .takeIf { it.isNotBlank() }
    val customThemeColorHex = FinancialEnums.sanitizeCustomThemeHex(rawCustomHex)
    val sanitizedThemeColor = normalizedRawThemeColor?.let { FinancialEnums.sanitizeThemeColor(it) }
    val themeColor = if (
      sanitizedThemeColor == com.example.ui.theme.M3ThemePalettes.CUSTOM_THEME_COLOR_KEY &&
      customThemeColorHex == null
    ) {
      com.example.ui.theme.M3ThemePalettes.DEFAULT_THEME_COLOR_KEY
    } else {
      sanitizedThemeColor
    }

    val rawThemeMode = dataObj.optString("theme_mode", dataObj.optString("themeMode", "")).takeIf { it.isNotBlank() }
    if (strictValidation && rawThemeMode != null && rawThemeMode !in FinancialEnums.ALLOWED_THEME_MODES) {
      throw BackupValidationException("Modo de tema no permitido en respaldo: $rawThemeMode")
    }
    val themeMode = rawThemeMode?.let { FinancialEnums.sanitizeThemeMode(it) }

    val accounts = mutableListOf<AccountEntity>()
    val seenAccountIds = mutableSetOf<String>()
    val accArr = dataObj.optJSONArray("accounts")
    if (accArr != null) {
      if (strictValidation && accArr.length() > FinancialEnums.MAX_COLLECTION_ITEMS) {
        throw BackupValidationException(
          "Colección accounts excede el límite máximo de ${FinancialEnums.MAX_COLLECTION_ITEMS} elementos."
        )
      }
      for (i in 0 until accArr.length()) {
        val o = accArr.optJSONObject(i) ?: continue
        val rawId = o.optString("id", "").trim()
        val id = if (rawId.isBlank()) {
          if (strictValidation && o.has("id")) {
            throw BackupValidationException("accounts[$i].id no puede estar vacío.")
          }
          FinancialEngine.uid()
        } else {
          rawId
        }
        if (strictValidation && !seenAccountIds.add(id)) {
          throw BackupValidationException("ID duplicado en accounts[$i]: $id")
        }

        val type = o.optString("type", "DEBIT").trim()
        if (strictValidation && !AccountType.isValid(type)) {
          throw BackupValidationException("Tipo de cuenta inválido en accounts[$i].type: $type")
        }

        val status = o.optString("status", "ACTIVE").trim()
        if (strictValidation && !AccountStatus.isValid(status)) {
          throw BackupValidationException("Estado de cuenta inválido en accounts[$i].status: $status")
        }

        val balance = o.optDouble("balance", 0.0)
        val totalOriginal = if (o.has("totalOriginal") && !o.isNull("totalOriginal")) o.optDouble("totalOriginal") else null
        val monthlyPayment = if (o.has("monthlyPayment") && !o.isNull("monthlyPayment")) o.optDouble("monthlyPayment") else null
        val creditLimit = if (o.has("creditLimit") && !o.isNull("creditLimit")) o.optDouble("creditLimit") else null
        val cutoffDay = if (o.has("cutoffDay") && !o.isNull("cutoffDay")) o.optInt("cutoffDay") else null
        val paymentDueDay = if (o.has("paymentDueDay") && !o.isNull("paymentDueDay")) o.optInt("paymentDueDay") else null
        val paymentDueDaysAfterCutoff =
          if (o.has("paymentDueDaysAfterCutoff") && !o.isNull("paymentDueDaysAfterCutoff")) o.optInt("paymentDueDaysAfterCutoff") else null
        val minimumPaymentFixed = when {
          o.has("minimumPaymentFixed") && !o.isNull("minimumPaymentFixed") -> o.optDouble("minimumPaymentFixed")
          o.has("minimumPaymentFixedCents") && !o.isNull("minimumPaymentFixedCents") -> o.optLong("minimumPaymentFixedCents").toPesos()
          else -> null
        }
        val endDate = o.optString("endDate", "").trim().takeIf { it.isNotBlank() }
        val apr = if (o.has("apr") && !o.isNull("apr")) o.optDouble("apr") else null
        val imageUrl = o.optString("imageUrl", "").trim().takeIf { it.isNotBlank() }

        if (strictValidation) {
          requireValidAmount(balance, "accounts.balance", i)
          totalOriginal?.let { requireValidAmount(it, "accounts.totalOriginal", i) }
          monthlyPayment?.let { requireValidAmount(it, "accounts.monthlyPayment", i) }
          creditLimit?.let {
            requireValidAmount(it, "accounts.creditLimit", i)
            if (it < 0.0) throw BackupValidationException("accounts[$i].creditLimit no puede ser negativo: $it")
          }
          minimumPaymentFixed?.let {
            requireValidAmount(it, "accounts.minimumPaymentFixed", i)
            if (it < 0.0) throw BackupValidationException("accounts[$i].minimumPaymentFixed no puede ser negativo: $it")
          }
          cutoffDay?.let {
            if (it !in 1..31) throw BackupValidationException("accounts[$i].cutoffDay fuera de rango (1..31): $it")
          }
          paymentDueDay?.let {
            if (it !in 1..31) throw BackupValidationException("accounts[$i].paymentDueDay fuera de rango (1..31): $it")
          }
          paymentDueDaysAfterCutoff?.let {
            if (it !in 1..31) throw BackupValidationException("accounts[$i].paymentDueDaysAfterCutoff fuera de rango (1..31): $it")
          }
          endDate?.let {
            if (!FinancialEnums.isValidStrictIsoDate(it)) {
              throw BackupValidationException("accounts[$i].endDate no es una fecha ISO válida: $it")
            }
          }
          apr?.let {
            if (it.isNaN() || it.isInfinite() || it < 0.0 || it > 200.0) {
              throw BackupValidationException("accounts[$i].apr fuera de rango (0..200): $it")
            }
          }
          if (!FinancialEnums.isSafeImageUrl(imageUrl)) {
            throw BackupValidationException("accounts[$i].imageUrl contiene un esquema no permitido: $imageUrl")
          }
        }

        accounts.add(
          AccountEntity(
            id = id,
            name = o.optString("name", "Cuenta"),
            bankName = o.optString("bankName", ""),
            type = type,
            balance = balance,
            totalOriginal = totalOriginal,
            monthlyPayment = monthlyPayment,
            creditLimit = creditLimit,
            cutoffDay = cutoffDay,
            paymentDueDay = paymentDueDay,
            endDate = endDate,
            apr = apr,
            color = o.optString("color", "#2563eb"),
            imageUrl = imageUrl,
            status = status,
            paymentDueDaysAfterCutoff = paymentDueDaysAfterCutoff,
            minimumPaymentFixed = minimumPaymentFixed
          )
        )
      }
    }

    val categories = mutableListOf<AccountCategoryEntity>()
    val seenCategoryIds = mutableSetOf<String>()
    val catArr = dataObj.optJSONArray("accountCategories")
    if (catArr != null) {
      for (i in 0 until catArr.length()) {
        val o = catArr.optJSONObject(i) ?: continue
        val rawId = o.optString("id", "").trim()
        val id = if (rawId.isBlank()) {
          if (strictValidation && o.has("id")) {
            throw BackupValidationException("accountCategories[$i].id no puede estar vacío.")
          }
          FinancialEngine.uid()
        } else {
          rawId
        }
        if (strictValidation && !seenCategoryIds.add(id)) {
          throw BackupValidationException("ID duplicado en accountCategories[$i]: $id")
        }
        val type = o.optString("type", "EXPENSE").trim()
        if (strictValidation && type != "INCOME" && type != "EXPENSE") {
          throw BackupValidationException("accountCategories[$i].type inválido: $type")
        }
        categories.add(
          AccountCategoryEntity(
            id = id,
            accountId = o.optString("accountId", ""),
            name = o.optString("name", "General"),
            type = type,
            icon = o.optString("icon", "Tag")
          )
        )
      }
    } else if (dataObj.optJSONObject("accountCategories") != null) {
      val catMapObj = dataObj.getJSONObject("accountCategories")
      val keys = catMapObj.keys()
      while (keys.hasNext()) {
        val accId = keys.next()
        val arr = catMapObj.optJSONArray(accId) ?: continue
        for (i in 0 until arr.length()) {
          val o = arr.optJSONObject(i) ?: continue
          val id = o.optString("id").ifBlank { FinancialEngine.uid() }
          seenCategoryIds.add(id)
          categories.add(
            AccountCategoryEntity(
              id = id,
              accountId = accId,
              name = o.optString("name", "General"),
              type = o.optString("type", "EXPENSE"),
              icon = o.optString("icon", "Tag")
            )
          )
        }
      }
    }

    val movements = mutableListOf<MovementEntity>()
    val seenMovementIds = mutableSetOf<String>()
    val movArr = dataObj.optJSONArray("movements")
    if (movArr != null) {
      if (strictValidation && movArr.length() > FinancialEnums.MAX_MOVEMENTS_PER_BACKUP) {
        throw BackupValidationException(
          "Colección movements excede el límite máximo de ${FinancialEnums.MAX_MOVEMENTS_PER_BACKUP} elementos."
        )
      }
      for (i in 0 until movArr.length()) {
        val o = movArr.optJSONObject(i) ?: continue
        val rawId = o.optString("id", "").trim()
        val id = if (rawId.isBlank()) {
          if (strictValidation && o.has("id")) {
            throw BackupValidationException("movements[$i].id no puede estar vacío.")
          }
          FinancialEngine.uid()
        } else {
          rawId
        }
        if (strictValidation && !seenMovementIds.add(id)) {
          throw BackupValidationException("ID duplicado en movements[$i]: $id")
        }

        val date = o.optString("date", FinancialEngine.todayISO()).trim()
        val type = o.optString("type", "EXPENSE").trim()
        val amount = o.optDouble("amount", 0.0)

        if (strictValidation) {
          if (!FinancialEnums.isValidStrictIsoDate(date)) {
            throw BackupValidationException("Fecha ISO inválida en movements[$i].date: $date")
          }
          if (!MovementType.isValid(type)) {
            throw BackupValidationException("Tipo de movimiento inválido en movements[$i].type: $type")
          }
          requireValidAmount(amount, "movements.amount", i)
        }

        movements.add(
          MovementEntity(
            id = id,
            date = date,
            type = type,
            amount = amount,
            accountId = o.optString("accountId", ""),
            toAccountId = o.optString("toAccountId", "").takeIf { it.isNotBlank() },
            title = o.optString("title", "Movimiento"),
            category = o.optString("category", "Otros gastos"),
            obligationId = o.optString("obligationId", "").takeIf { it.isNotBlank() },
            goalId = o.optString("goalId", "").takeIf { it.isNotBlank() },
            receipt = o.optString("receipt", "").takeIf { it.isNotBlank() },
            time = MovementTimeFormatter.sanitizeTimeOrNull(o.optString("time", "").takeIf { it.isNotBlank() })
          )
        )
      }
    }

    val obligations = mutableListOf<ObligationEntity>()
    val seenObligationIds = mutableSetOf<String>()
    val obArr = dataObj.optJSONArray("obligations")
    if (obArr != null) {
      if (strictValidation && obArr.length() > FinancialEnums.MAX_COLLECTION_ITEMS) {
        throw BackupValidationException(
          "Colección obligations excede el límite máximo de ${FinancialEnums.MAX_COLLECTION_ITEMS} elementos."
        )
      }
      for (i in 0 until obArr.length()) {
        val o = obArr.optJSONObject(i) ?: continue
        val rawId = o.optString("id", "").trim()
        val id = if (rawId.isBlank()) {
          if (strictValidation && o.has("id")) {
            throw BackupValidationException("obligations[$i].id no puede estar vacío.")
          }
          FinancialEngine.uid()
        } else {
          rawId
        }
        if (strictValidation && !seenObligationIds.add(id)) {
          throw BackupValidationException("ID duplicado en obligations[$i]: $id")
        }

        val type = o.optString("type", "EXPENSE").trim()
        val amount = o.optDouble("amount", 0.0)
        val frequency = o.optString("frequency", "MONTHLY").trim()
        val dayOfMonth = if (o.has("dayOfMonth") && !o.isNull("dayOfMonth")) o.optInt("dayOfMonth") else null
        val dayOfWeek = if (o.has("dayOfWeek") && !o.isNull("dayOfWeek")) o.optInt("dayOfWeek") else null
        val dueDate = o.optString("dueDate", "").trim().takeIf { it.isNotBlank() }
        val totalInstallments = if (o.has("totalInstallments") && !o.isNull("totalInstallments")) o.optInt("totalInstallments") else null
        val paidInstallments = if (o.has("paidInstallments") && !o.isNull("paidInstallments")) o.optInt("paidInstallments") else null
        val paymentRestriction = o.optString("paymentRestriction", "ANY").trim()
        val rawReminderDaysBefore = o.optInt("reminderDaysBefore", 1)
        val rawReminderHour = o.optInt("reminderHour", 9)

        if (strictValidation) {
          if (!ObligationType.isValid(type)) {
            throw BackupValidationException("Tipo inválido en obligations[$i].type: $type")
          }
          requireValidAmount(amount, "obligations.amount", i)
          if (!ObligationFrequency.isValid(frequency)) {
            throw BackupValidationException("Frecuencia inválida en obligations[$i].frequency: $frequency")
          }
          if (!PaymentRestriction.isValid(paymentRestriction)) {
            throw BackupValidationException("Restricción de pago inválida en obligations[$i].paymentRestriction: $paymentRestriction")
          }
          dayOfMonth?.let {
            if (it !in 1..31) throw BackupValidationException("obligations[$i].dayOfMonth fuera de rango (1..31): $it")
          }
          dayOfWeek?.let {
            if (it !in 0..6) throw BackupValidationException("obligations[$i].dayOfWeek fuera de rango (0..6): $it")
          }
          dueDate?.let {
            if (!FinancialEnums.isValidStrictIsoDate(it)) {
              throw BackupValidationException("obligations[$i].dueDate no es una fecha ISO válida: $it")
            }
          }
          totalInstallments?.let {
            if (it < 1) throw BackupValidationException("obligations[$i].totalInstallments debe ser >= 1: $it")
          }
          paidInstallments?.let {
            val maxAllowed = totalInstallments ?: Int.MAX_VALUE
            if (it < 0 || it > maxAllowed) {
              throw BackupValidationException("obligations[$i].paidInstallments fuera de rango (0..$maxAllowed): $it")
            }
          }
          if (rawReminderDaysBefore !in 0..30) {
            throw BackupValidationException("obligations[$i].reminderDaysBefore fuera de rango (0..30): $rawReminderDaysBefore")
          }
          if (rawReminderHour !in 0..23) {
            throw BackupValidationException("obligations[$i].reminderHour fuera de rango (0..23): $rawReminderHour")
          }
        }

        val titleVal = o.optString("title", "Pago programado")
        val isCutoffNotice = if (o.has("isCutoffNotice") && !o.isNull("isCutoffNotice")) {
          o.optBoolean("isCutoffNotice", false)
        } else {
          titleVal.startsWith("Corte de tarjeta", ignoreCase = true)
        }
        val anchorMonth = if (o.has("anchorMonth") && !o.isNull("anchorMonth")) o.optInt("anchorMonth") else null

        obligations.add(
          ObligationEntity(
            id = id,
            title = titleVal,
            type = type,
            category = o.optString("category", "Servicios"),
            amount = amount,
            frequency = frequency,
            dayOfMonth = dayOfMonth,
            dayOfWeek = dayOfWeek,
            dueDate = dueDate,
            totalInstallments = totalInstallments,
            paidInstallments = paidInstallments,
            paymentRestriction = paymentRestriction,
            linkedAccountId = o.optString("linkedAccountId", "").takeIf { it.isNotBlank() },
            lastPaidKey = o.optString("lastPaidKey", "").takeIf { it.isNotBlank() },
            done = o.optBoolean("done", false),
            reminderEnabled = o.optBoolean("reminderEnabled", true),
            reminderDaysBefore = rawReminderDaysBefore.coerceIn(0, 30),
            reminderHour = rawReminderHour.coerceIn(0, 23),
            anchorMonth = anchorMonth,
            isCutoffNotice = isCutoffNotice
          )
        )
      }
    }

    val budgets = mutableListOf<BudgetEntity>()
    val budArr = dataObj.optJSONArray("budgets")
    if (budArr != null) {
      for (i in 0 until budArr.length()) {
        val o = budArr.optJSONObject(i) ?: continue
        val cat = o.optString("category", "").trim()
        val lim = o.optDouble("monthlyLimit", 0.0)
        if (strictValidation) {
          requireValidAmount(lim, "budgets.monthlyLimit", i)
        }
        if (cat.isNotBlank() && lim > 0.0) {
          budgets.add(BudgetEntity(category = cat, monthlyLimit = lim))
        }
      }
    } else if (dataObj.optJSONObject("budgets") != null) {
      val budMap = dataObj.getJSONObject("budgets")
      val keys = budMap.keys()
      var idx = 0
      while (keys.hasNext()) {
        val cat = keys.next()
        val lim = budMap.optDouble(cat, 0.0)
        if (strictValidation) {
          requireValidAmount(lim, "budgets.monthlyLimit", idx)
        }
        if (lim > 0.0) {
          budgets.add(BudgetEntity(category = cat, monthlyLimit = lim))
        }
        idx++
      }
    }

    val goals = mutableListOf<GoalEntity>()
    val seenGoalIds = mutableSetOf<String>()
    val goalArr = dataObj.optJSONArray("goals")
    if (goalArr != null) {
      if (strictValidation && goalArr.length() > FinancialEnums.MAX_COLLECTION_ITEMS) {
        throw BackupValidationException(
          "Colección goals excede el límite máximo de ${FinancialEnums.MAX_COLLECTION_ITEMS} elementos."
        )
      }
      for (i in 0 until goalArr.length()) {
        val o = goalArr.optJSONObject(i) ?: continue
        val rawId = o.optString("id", "").trim()
        val id = if (rawId.isBlank()) {
          if (strictValidation && o.has("id")) {
            throw BackupValidationException("goals[$i].id no puede estar vacío.")
          }
          FinancialEngine.uid()
        } else {
          rawId
        }
        if (strictValidation && !seenGoalIds.add(id)) {
          throw BackupValidationException("ID duplicado en goals[$i]: $id")
        }

        val target = o.optDouble("target", 1000.0)
        val saved = o.optDouble("saved", 0.0)
        val deadline = o.optString("deadline", "2026-12-31").trim()

        if (strictValidation) {
          requireValidAmount(target, "goals.target", i)
          requireValidAmount(saved, "goals.saved", i)
          if (!FinancialEnums.isValidStrictIsoDate(deadline)) {
            throw BackupValidationException("Fecha ISO inválida en goals[$i].deadline: $deadline")
          }
        }

        goals.add(
          GoalEntity(
            id = id,
            name = o.optString("name", "Meta"),
            target = target,
            saved = saved,
            deadline = deadline
          )
        )
      }
    }

    val wishlist = mutableListOf<WishlistEntity>()
    val seenWishlistIds = mutableSetOf<String>()
    val wishArr = dataObj.optJSONArray("wishlist")
    if (wishArr != null) {
      if (strictValidation && wishArr.length() > FinancialEnums.MAX_COLLECTION_ITEMS) {
        throw BackupValidationException(
          "Colección wishlist excede el límite máximo de ${FinancialEnums.MAX_COLLECTION_ITEMS} elementos."
        )
      }
      for (i in 0 until wishArr.length()) {
        val o = wishArr.optJSONObject(i) ?: continue
        val rawId = o.optString("id", "").trim()
        val id = if (rawId.isBlank()) {
          if (strictValidation && o.has("id")) {
            throw BackupValidationException("wishlist[$i].id no puede estar vacío.")
          }
          FinancialEngine.uid()
        } else {
          rawId
        }
        if (strictValidation && !seenWishlistIds.add(id)) {
          throw BackupValidationException("ID duplicado en wishlist[$i]: $id")
        }

        val type = o.optString("type", "WISHLIST").trim()
        val currency = o.optString("currency", "MXN").trim()
        val price = o.optDouble("price", 0.0)
        val status = o.optString("status", "PENDING").trim()
        val preorderDate = o.optString("preorderDate", "").trim()
        val releaseDate = o.optString("releaseDate", "").trim()

        if (strictValidation) {
          if (!WishlistType.isValid(type)) {
            throw BackupValidationException("Tipo inválido en wishlist[$i].type: $type")
          }
          if (!WishlistCurrency.isValid(currency)) {
            throw BackupValidationException("Moneda inválida en wishlist[$i].currency: $currency")
          }
          if (!WishlistStatus.isValid(status)) {
            throw BackupValidationException("Estado inválido en wishlist[$i].status: $status")
          }
          requireValidAmount(price, "wishlist.price", i)
          if (preorderDate.isNotBlank() && !FinancialEnums.isValidStrictIsoDate(preorderDate)) {
            throw BackupValidationException("Fecha ISO inválida en wishlist[$i].preorderDate: $preorderDate")
          }
          if (releaseDate.isNotBlank() && !FinancialEnums.isValidStrictIsoDate(releaseDate)) {
            throw BackupValidationException("Fecha ISO inválida en wishlist[$i].releaseDate: $releaseDate")
          }
        }

        val rawImageUrl = o.optString("imageUrl", "").trim().takeIf { it.isNotBlank() }
        val releaseDateEstimated = o.optBoolean("releaseDateEstimated", false)
        val releaseOriginalLabel = o.optString("releaseOriginalLabel", "").trim().takeIf { it.isNotBlank() }
        val storeStatus = o.optString("storeStatus", "").trim().takeIf { it.isNotBlank() }
        wishlist.add(
          WishlistEntity(
            id = id,
            type = type,
            title = o.optString("title", "Deseo"),
            store = o.optString("store", ""),
            preorderDate = preorderDate,
            releaseDate = releaseDate,
            currency = currency,
            price = price,
            url = o.optString("url", ""),
            notes = o.optString("notes", ""),
            status = status,
            imageUrl = rawImageUrl,
            releaseDateEstimated = releaseDateEstimated,
            releaseOriginalLabel = releaseOriginalLabel,
            storeStatus = storeStatus
          )
        )
      }
    }

    return BackupBundleV3(
      userName = userName,
      themeColor = themeColor,
      customThemeColorHex = customThemeColorHex,
      themeMode = themeMode,
      accounts = accounts,
      accountCategories = categories,
      movements = movements,
      obligations = obligations,
      budgets = budgets,
      goals = goals,
      wishlist = wishlist
    )
  }

  const val AI_PRIORITY_FREE_NEUTRAL = "Libre / Neutro (Sin sesgo)"

  fun isNeutralPriority(priority: String): Boolean {
    val norm = priority.trim().lowercase(java.util.Locale.ROOT)
    return norm.contains("libre") || norm.contains("neutro")
  }

  enum class AiTokenMode(
    val key: String,
    val shortLabel: String,
    val label: String,
    val description: String,
    val maxOutputTokens: Int,
    val maxImageDimPx: Int
  ) {
    ECONOMY(
      key = "ECONOMY",
      shortLabel = "Ahorro",
      label = "Ahorro de tokens",
      description = "Contexto ultra-compacto, respuestas concisas y compresión agresiva de imagen (512px).",
      maxOutputTokens = 350,
      maxImageDimPx = 512
    ),
    NORMAL(
      key = "NORMAL",
      shortLabel = "Normal",
      label = "Balanceado (Normal)",
      description = "Contexto estándar con categorías clave y detalle equilibrado (768px).",
      maxOutputTokens = 700,
      maxImageDimPx = 768
    ),
    DETAILED(
      key = "DETAILED",
      shortLabel = "Detallado",
      label = "Análisis detallado",
      description = "Contexto completo con métricas extendidas y respuestas profundas (1024px).",
      maxOutputTokens = 1400,
      maxImageDimPx = 1024
    );

    companion object {
      fun fromKey(key: String?): AiTokenMode {
        val clean = key?.trim()?.uppercase(java.util.Locale.US)
        return entries.find { it.key == clean } ?: ECONOMY
      }
    }
  }

  fun estimateTokens(
    text: String,
    hasImage: Boolean = false,
    mode: AiTokenMode = AiTokenMode.ECONOMY
  ): Int {
    val trimmed = text.trim()
    val textTokens = if (trimmed.isEmpty()) 0 else kotlin.math.max(1, (trimmed.length + 3) / 4)
    val imageTokens = if (!hasImage) 0 else when (mode) {
      AiTokenMode.ECONOMY -> 180
      AiTokenMode.NORMAL -> 320
      AiTokenMode.DETAILED -> 520
    }
    return textTokens + imageTokens
  }

  /**
   * Sección 3.5.1: Minimización estricta de PII antes de enviar datos a proveedores de IA externos.
   * Envía únicamente métricas agregadas y anonimizadas (sin nombre de usuario, nombres de bancos,
   * nombres de cuentas, contexto personal libre ni conceptos individuales de movimientos).
   */
  fun buildMinimalAiContext(
    question: String,
    priority: String,
    metrics: FinancialMetrics,
    tokenMode: AiTokenMode = AiTokenMode.NORMAL
  ): String {
    val priorityLine = if (isNeutralPriority(priority)) {
      "Modo Libre/Neutro: responde de forma objetiva, sin sesgo de estrategia fija."
    } else {
      "Prioridad: $priority"
    }
    return when (tokenMode) {
      AiTokenMode.ECONOMY -> """
        Copiloto FlujoControl (es-MX, breve). $priorityLine
        Liq:${FinancialEngine.money0(metrics.liquid)}|TDC:${FinancialEngine.money0(metrics.debtCards)}(Uso ${metrics.displayUtilization.roundToInt()}%)|Prést:${FinancialEngine.money0(metrics.debtLoans)}|Ing:${FinancialEngine.money0(metrics.incM)}|Gas:${FinancialEngine.money0(metrics.expM)}|Salud:${metrics.score}/100
        P: $question
      """.trimIndent()

      AiTokenMode.NORMAL -> """
        Eres el Copiloto Financiero de FlujoControl Pro.
        Responde en español claro, estructurado con viñetas y cálculos exactos.
        Datos agregados y anonimizados del usuario (en MXN):
        - $priorityLine
        - Liquidez disponible (efectivo + débito): ${FinancialEngine.money(metrics.liquid)}
        - Deuda en tarjetas: ${FinancialEngine.money(metrics.debtCards)}
        - Deuda en préstamos/departamentales: ${FinancialEngine.money(metrics.debtLoans)}
        - Utilización de crédito: ${metrics.displayUtilization.roundToInt()}%
        - Ingresos del mes: ${FinancialEngine.money(metrics.incM)}
        - Gastos del mes: ${FinancialEngine.money(metrics.expM)}
        - Tasa de ahorro: ${metrics.savingsRate.roundToInt()}%
        - Puntaje de salud financiera: ${metrics.score}/100
        - Fondo de emergencia: ${"%.1f".format(metrics.emergencyMonths)} meses
        - Compromisos vencidos: ${metrics.overdue.size} (total ${FinancialEngine.money(metrics.overdue.sumOf { it.obligation.amount })})
        - Compromisos próximos 14 días: ${metrics.next14.size} (total ${FinancialEngine.money(metrics.next14.sumOf { it.obligation.amount })})
        - Principales categorías de gasto del mes: ${metrics.byCat.take(5).joinToString("; ") { "${it.first}: ${FinancialEngine.money(it.second)}" }.ifBlank { "Sin gastos este mes" }}

        Pregunta del usuario: $question
      """.trimIndent()

      AiTokenMode.DETAILED -> """
        Eres el Copiloto Financiero de FlujoControl Pro.
        Responde en español claro, profundo, estructurado con encabezados, viñetas y escenarios numéricos paso a paso.
        Datos agregados y anonimizados del usuario (en MXN, sin datos personales identificables):
        - $priorityLine
        - Liquidez disponible (efectivo + débito): ${FinancialEngine.money(metrics.liquid)}
        - Patrimonio neto estimado: ${FinancialEngine.money(metrics.netWorth)}
        - Deuda total en tarjetas de crédito: ${FinancialEngine.money(metrics.debtCards)}
        - Límite total de tarjetas: ${FinancialEngine.money(metrics.creditLimit)} | Utilización de crédito: ${metrics.displayUtilization.roundToInt()}%
        - Deuda en préstamos/departamentales: ${FinancialEngine.money(metrics.debtLoans)}
        - Interés mensual estimado (revolvente/préstamos): ${FinancialEngine.money(metrics.interestMonthly)}
        - Ingresos del mes: ${FinancialEngine.money(metrics.incM)} | Gastos del mes: ${FinancialEngine.money(metrics.expM)}
        - Ahorro acumulado en metas: ${FinancialEngine.money(metrics.goalsSaved)} | Tasa de ahorro: ${metrics.savingsRate.roundToInt()}%
        - Proyección de liquidez a fin de mes (14 días): ${FinancialEngine.money(metrics.projectedEOM)}
        - Puntaje de salud financiera: ${metrics.score}/100 | Fondo de emergencia: ${"%.1f".format(metrics.emergencyMonths)} meses
        - Compromisos vencidos: ${metrics.overdue.size} (total ${FinancialEngine.money(metrics.overdue.sumOf { it.obligation.amount })})
        - Compromisos próximos 14 días: ${metrics.next14.size} (total ${FinancialEngine.money(metrics.next14.sumOf { it.obligation.amount })})
        - Principales categorías de gasto del mes: ${metrics.byCat.take(8).joinToString("; ") { "${it.first}: ${FinancialEngine.money(it.second)}" }.ifBlank { "Sin gastos este mes" }}

        Pregunta del usuario: $question
      """.trimIndent()
    }
  }

  @Suppress("UNUSED_PARAMETER")
  fun buildAiFinancialContext(
    userName: String,
    priority: String,
    personalContext: String,
    accounts: List<AccountEntity>,
    obligations: List<ObligationEntity>,
    goals: List<GoalEntity>,
    wishlist: List<WishlistEntity>,
    metrics: FinancialMetrics,
    convertToMxn: (Double, String) -> Double
  ): String {
    return buildMinimalAiContext(
      question = "Resumen general de diagnóstico financiero",
      priority = priority,
      metrics = metrics
    )
  }

  enum class AiContextMode(
    val key: String,
    val label: String,
    val description: String
  ) {
    ANONYMIZED(
      key = "ANONYMIZED",
      label = "Anonimizado",
      description = "Solo métricas agregadas sin nombres ni montos de cuentas o movimientos."
    ),
    FULL(
      key = "FULL",
      label = "Completo",
      description = "Incluye cuentas, saldos, movimientos recientes, compromisos próximos y metas."
    ),
    CUSTOM(
      key = "CUSTOM",
      label = "Personalizado",
      description = "Elige exactamente qué secciones financieras enviar."
    ),
    FREE(
      key = "FREE",
      label = "Libre",
      description = "Envía únicamente tu contexto libre y tu pregunta, sin datos financieros."
    );

    companion object {
      fun fromKey(key: String?): AiContextMode {
        val clean = key?.trim()?.uppercase(java.util.Locale.US)
        return entries.find { it.key == clean } ?: ANONYMIZED
      }
    }
  }

  private fun maxPromptTokensForMode(tokenMode: AiTokenMode): Int = when (tokenMode) {
    AiTokenMode.ECONOMY -> 650
    AiTokenMode.NORMAL -> 1500
    AiTokenMode.DETAILED -> 3200
  }

  fun suggestedContextFileName(dateIso: String = FinancialEngine.todayISO()): String {
    val safeDate = dateIso.trim().takeIf { Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(it) }
      ?: FinancialEngine.todayISO()
    return "contexto-copiloto-$safeDate.txt"
  }

  private fun redactPossibleApiKeys(raw: String): String {
    if (raw.isBlank()) return raw
    return raw
      .replace(Regex("AIza[0-9A-Za-z_\\-]{20,}"), "[CLAVE_OCULTA]")
      .replace(Regex("sk-ant-[0-9A-Za-z_\\-]{20,}"), "[CLAVE_OCULTA]")
      .replace(Regex("sk-[0-9A-Za-z_\\-]{20,}"), "[CLAVE_OCULTA]")
  }

  private fun attachContextMetadataHeader(
    body: String,
    modeLabel: String,
    generatedDateIso: String
  ): String {
    val dateLine = generatedDateIso.trim().ifBlank { FinancialEngine.todayISO() }
    val draftHeader = buildString {
      appendLine("Fecha de generación: $dateLine")
      appendLine("Modo de contexto: $modeLabel")
      appendLine("Tokens estimados: ~0000")
      append("----------------------------------------")
    }
    var est = estimateTokens("$draftHeader\n\n$body")
    var finalText = buildString {
      appendLine("Fecha de generación: $dateLine")
      appendLine("Modo de contexto: $modeLabel")
      appendLine("Tokens estimados: ~$est")
      appendLine("----------------------------------------")
      appendLine()
      append(body)
    }
    val refined = estimateTokens(finalText)
    if (refined != est) {
      est = refined
      finalText = buildString {
        appendLine("Fecha de generación: $dateLine")
        appendLine("Modo de contexto: $modeLabel")
        appendLine("Tokens estimados: ~$est")
        appendLine("----------------------------------------")
        appendLine()
        append(body)
      }
    }
    return finalText
  }

  fun buildCopilotContext(
    question: String,
    priority: String,
    metrics: FinancialMetrics,
    tokenMode: AiTokenMode = AiTokenMode.NORMAL,
    contextMode: AiContextMode = AiContextMode.ANONYMIZED,
    freeContextText: String = "",
    accounts: List<AccountEntity> = emptyList(),
    movements: List<MovementEntity> = emptyList(),
    obligations: List<ObligationEntity> = emptyList(),
    goals: List<GoalEntity> = emptyList(),
    ctxIncludeAccountNames: Boolean = false,
    ctxIncludeBalances: Boolean = false,
    ctxIncludeMovements: Boolean = false,
    ctxMovementsLimit: Int = 20,
    ctxIncludeObligations: Boolean = false,
    ctxIncludeGoals: Boolean = false,
    wishlist: List<WishlistEntity> = emptyList(),
    generatedDateIso: String = FinancialEngine.todayISO(),
    includeMetadataHeader: Boolean = false
  ): String {
    val cleanFreeText = redactPossibleApiKeys(freeContextText.trim())
    val priorityLine = if (isNeutralPriority(priority)) {
      "Modo Libre/Neutro: responde de forma objetiva, sin sesgo de estrategia fija."
    } else {
      "Prioridad: $priority"
    }
    val pendingWishlist = wishlist.filter { it.status == "PENDING" }

    fun finalizeOutput(rawBody: String): String {
      val cleanBody = redactPossibleApiKeys(rawBody.trimEnd())
      return if (includeMetadataHeader) {
        attachContextMetadataHeader(
          body = cleanBody,
          modeLabel = contextMode.label,
          generatedDateIso = generatedDateIso
        )
      } else {
        cleanBody
      }
    }

    if (contextMode == AiContextMode.FREE) {
      val body = buildString {
        appendLine("Eres el Copiloto Financiero de FlujoControl Pro.")
        appendLine("Responde en español claro, estructurado con viñetas y razonamiento preciso.")
        appendLine("- $priorityLine")
        if (cleanFreeText.isNotBlank()) {
          appendLine()
          appendLine("Contexto libre del usuario:")
          appendLine(cleanFreeText)
        }
        appendLine()
        append("Pregunta del usuario: $question")
      }
      return finalizeOutput(body)
    }

    if (contextMode == AiContextMode.ANONYMIZED) {
      val baseMinimal = buildMinimalAiContext(
        question = question,
        priority = priority,
        metrics = metrics,
        tokenMode = tokenMode
      )
      val body = buildString {
        append(baseMinimal)
        if (pendingWishlist.isNotEmpty()) {
          append("\n\nPreventas/deseos pendientes: ${pendingWishlist.size}")
        }
        if (cleanFreeText.isNotBlank()) {
          append("\n\nContexto adicional del usuario:\n$cleanFreeText")
        }
      }
      return finalizeOutput(body)
    }

    val isFull = contextMode == AiContextMode.FULL
    val includeNames = isFull || ctxIncludeAccountNames
    val includeBalances = isFull || ctxIncludeBalances
    val includeMovements = isFull || ctxIncludeMovements
    val includeObligations = isFull || ctxIncludeObligations
    val includeGoals = isFull || ctxIncludeGoals
    val includeWishlist = isFull || ctxIncludeObligations
    val safeLimit = when (ctxMovementsLimit) {
      10, 20, 50 -> ctxMovementsLimit
      else -> 20
    }

    val aggregatesBlock = buildString {
      appendLine("Eres el Copiloto Financiero de FlujoControl Pro.")
      appendLine("Responde en español claro, estructurado con viñetas y cálculos exactos.")
      appendLine("Resumen financiero agregado (en MXN):")
      appendLine("- $priorityLine")
      appendLine("- Liquidez disponible (efectivo + débito): ${FinancialEngine.money(metrics.liquid)}")
      appendLine("- Deuda en tarjetas: ${FinancialEngine.money(metrics.debtCards)}")
      appendLine("- Deuda en préstamos/departamentales: ${FinancialEngine.money(metrics.debtLoans)}")
      appendLine("- Utilización de crédito: ${metrics.displayUtilization.roundToInt()}%")
      appendLine("- Ingresos del mes: ${FinancialEngine.money(metrics.incM)} | Gastos del mes: ${FinancialEngine.money(metrics.expM)}")
      appendLine("- Tasa de ahorro: ${metrics.savingsRate.roundToInt()}% | Salud financiera: ${metrics.score}/100")
      append("- Principales categorías del mes: ${metrics.byCat.take(5).joinToString("; ") { "${it.first}: ${FinancialEngine.money(it.second)}" }.ifBlank { "Sin gastos este mes" }}")
    }.trimEnd()

    val accountMap = accounts.associateBy { it.id }
    val activeAccounts = accounts.filter { it.status == "ACTIVE" }

    val accountsSection: String = if ((includeNames || includeBalances) && activeAccounts.isNotEmpty()) {
      buildString {
        appendLine("Cuentas:")
        activeAccounts.forEachIndexed { idx, acc ->
          val label = if (includeNames) "${acc.name} (${acc.type})" else "Cuenta #${idx + 1} (${acc.type})"
          if (includeBalances) {
            if (acc.type == "CREDIT") {
              val limitTxt = acc.creditLimit?.takeIf { it > 0.0 }?.let { FinancialEngine.money(it) } ?: "N/D"
              val totalCardDebt = kotlin.math.max(0.0, acc.balance)
              val limitVal = acc.creditLimit ?: 0.0
              val usagePct = if (limitVal > 0.0) ((totalCardDebt / limitVal) * 100.0).coerceIn(0.0, 100.0).roundToInt() else 0
              appendLine("- $label: deuda total ${FinancialEngine.money(totalCardDebt)}, límite $limitTxt, uso $usagePct%")
            } else {
              appendLine("- $label: saldo ${FinancialEngine.money(acc.balance)}")
            }
          } else {
            appendLine("- $label")
          }
        }
      }.trimEnd()
    } else {
      ""
    }

    val sortedMovements = if (includeMovements) {
      movements
        .filter { !FinancialEngine.isInstallmentPlanTraceMovement(it) }
        .sortedWith(MovementTimeFormatter.RECENT_FIRST_COMPARATOR)
        .take(safeLimit)
    } else {
      emptyList()
    }

    val movementLines = sortedMovements.map { mov ->
      val sign = when (mov.type) {
        "INCOME" -> "+"
        "EXPENSE", "CREDIT_PAYMENT", "SAVING" -> "-"
        else -> ""
      }
      val accLabel = accountMap[mov.accountId]?.let { acc ->
        if (includeNames) acc.name else acc.type
      } ?: mov.accountId
      "- ${MovementTimeFormatter.formatDateAndTime(mov.date, mov.time)} | ${mov.title} (${mov.category}) | $sign${FinancialEngine.money(kotlin.math.abs(mov.amount))} | $accLabel"
    }

    val upcoming14 = if (includeObligations) metrics.next14 else emptyList()
    val obligationsSectionFull: String = if (includeObligations) {
      buildString {
        appendLine("Compromisos próximos 14 días:")
        if (upcoming14.isEmpty()) {
          append("- Sin compromisos próximos en los siguientes 14 días")
        } else {
          upcoming14.forEach { item ->
            val ob = item.obligation
            val accSuffix = ob.linkedAccountId?.let { accId ->
              accountMap[accId]?.let { if (includeNames) " (${it.name})" else " (${it.type})" }
            } ?: ""
            appendLine("- ${item.due} | ${ob.title}$accSuffix: ${FinancialEngine.money(ob.amount)}")
          }
        }
      }.trimEnd()
    } else {
      ""
    }

    val goalsSectionFull: String = if (includeGoals) {
      buildString {
        appendLine("Metas:")
        if (goals.isEmpty()) {
          append("- Sin metas registradas")
        } else {
          goals.forEach { g ->
            appendLine("- ${g.name}: ${FinancialEngine.money(g.saved)} / ${FinancialEngine.money(g.target)} (límite ${g.deadline})")
          }
        }
      }.trimEnd()
    } else {
      ""
    }

    val wishlistSectionFull: String = if (includeWishlist && pendingWishlist.isNotEmpty()) {
      buildString {
        appendLine("Preventas y deseos pendientes (${pendingWishlist.size}):")
        pendingWishlist.forEachIndexed { idx, w ->
          val storeLabel = if (includeNames && w.store.isNotBlank()) " • ${w.store}" else ""
          val titleLabel = if (includeNames) w.title else "Artículo #${idx + 1}"
          val releasePart = w.releaseDate.takeIf { it.isNotBlank() }?.let { " | salida $it" } ?: ""
          val pricePart = if (includeBalances) {
            val formattedPrice = when (w.currency.trim().uppercase(java.util.Locale.US)) {
              "JPY" -> "¥${"%,.0f".format(java.util.Locale.US, w.price)}"
              "HKD" -> "HK\$${"%,.2f".format(java.util.Locale.US, w.price)} HKD"
              else -> "${FinancialEngine.money(w.price)} ${w.currency}"
            }
            " | $formattedPrice"
          } else {
            ""
          }
          appendLine("- $titleLabel$storeLabel$pricePart$releasePart")
        }
      }.trimEnd()
    } else {
      ""
    }

    val freeBlock = if (cleanFreeText.isNotBlank()) {
      "Contexto adicional del usuario:\n$cleanFreeText"
    } else {
      ""
    }

    fun assemblePrompt(
      keptMovementsCount: Int,
      keepGoals: Boolean,
      keepObligations: Boolean,
      keepWishlist: Boolean
    ): String {
      return buildString {
        appendLine(aggregatesBlock)
        if (accountsSection.isNotBlank()) {
          appendLine()
          appendLine(accountsSection)
        }
        if (includeMovements) {
          appendLine()
          appendLine("Movimientos recientes (últimos $safeLimit):")
          if (movementLines.isEmpty()) {
            appendLine("- Sin movimientos recientes")
          } else {
            val omitted = movementLines.size - keptMovementsCount
            movementLines.take(keptMovementsCount).forEach { appendLine(it) }
            if (omitted > 0) {
              appendLine("[... $omitted movimientos omitidos por tamaño]")
            }
          }
        }
        if (includeObligations && keepObligations && obligationsSectionFull.isNotBlank()) {
          appendLine()
          appendLine(obligationsSectionFull)
        }
        if (includeWishlist && keepWishlist && wishlistSectionFull.isNotBlank()) {
          appendLine()
          appendLine(wishlistSectionFull)
        }
        if (includeGoals && keepGoals && goalsSectionFull.isNotBlank()) {
          appendLine()
          appendLine(goalsSectionFull)
        }
        if (freeBlock.isNotBlank()) {
          appendLine()
          appendLine(freeBlock)
        }
        appendLine()
        append("Pregunta del usuario: $question")
      }.trimEnd()
    }

    val maxBudget = maxPromptTokensForMode(tokenMode)
    var keptMovements = movementLines.size
    var keepGoals = includeGoals
    var keepObligations = includeObligations
    var keepWishlist = includeWishlist

    var candidate = assemblePrompt(keptMovements, keepGoals, keepObligations, keepWishlist)
    while (keptMovements > 0 && estimateTokens(candidate) > maxBudget) {
      keptMovements -= 1
      candidate = assemblePrompt(keptMovements, keepGoals, keepObligations, keepWishlist)
    }
    if (keepWishlist && estimateTokens(candidate) > maxBudget) {
      keepWishlist = false
      candidate = assemblePrompt(keptMovements, keepGoals, keepObligations, keepWishlist)
    }
    if (keepGoals && estimateTokens(candidate) > maxBudget) {
      keepGoals = false
      candidate = assemblePrompt(keptMovements, keepGoals, keepObligations, keepWishlist)
    }
    if (keepObligations && estimateTokens(candidate) > maxBudget) {
      keepObligations = false
      candidate = assemblePrompt(keptMovements, keepGoals, keepObligations, keepWishlist)
    }
    return finalizeOutput(candidate)
  }

  data class CopilotExportMessage(
    val role: String,
    val timestamp: String,
    val text: String
  )

  fun formatCopilotSessionAsPlainText(
    title: String,
    exportedAtMillis: Long,
    messages: List<CopilotExportMessage>
  ): String {
    val dateFmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
    val safeTitle = title.trim().ifBlank { "Conversación Copiloto IA" }
    val dateText = dateFmt.format(java.util.Date(exportedAtMillis))
    return buildString {
      appendLine("FlujoControl Pro — Historial de Chat Copiloto IA")
      appendLine("Título: $safeTitle")
      appendLine("Fecha: $dateText")
      appendLine("Mensajes: ${messages.size}")
      appendLine("------------------------------------------------------------")
      if (messages.isEmpty()) {
        appendLine("(Sin mensajes en esta conversación)")
      } else {
        messages.forEach { msg ->
          val roleLabel = if (msg.role == "user") "Tú" else "Copiloto IA"
          appendLine()
          appendLine("[$roleLabel • ${msg.timestamp}]")
          appendLine(msg.text.trim())
        }
      }
    }.trimEnd()
  }

  fun formatCopilotSessionAsHtml(
    title: String,
    exportedAtMillis: Long,
    messages: List<CopilotExportMessage>
  ): String {
    val dateFmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
    val safeTitle = HtmlReportGenerator.escapeHtml(title.trim().ifBlank { "Conversación Copiloto IA" })
    val safeDateText = HtmlReportGenerator.escapeHtml(dateFmt.format(java.util.Date(exportedAtMillis)))
    val countLabel = if (messages.size == 1) "1 mensaje" else "${messages.size} mensajes"

    val messagesHtml = if (messages.isEmpty()) {
      """<div class="empty-note">Sin mensajes</div>"""
    } else {
      buildString {
        messages.forEach { msg ->
          val isUser = msg.role == "user"
          val rowClass = if (isUser) "msg-row user-row" else "msg-row assistant-row"
          val bubbleClass = if (isUser) "bubble user-bubble" else "bubble assistant-bubble"
          val roleLabel = if (isUser) "Tú" else "Copiloto"
          val safeTime = HtmlReportGenerator.escapeHtml(msg.timestamp.trim())
          val safeText = HtmlReportGenerator.escapeHtml(msg.text.trim())
          append(
            """
            <div class="$rowClass">
              <article class="$bubbleClass">
                <header class="bubble-meta">
                  <span class="role-label">$roleLabel</span>
                  <time class="msg-time">$safeTime</time>
                </header>
                <div class="bubble-body">$safeText</div>
              </article>
            </div>
            """.trimIndent()
          )
          appendLine()
        }
      }.trimEnd()
    }

    return """
<!DOCTYPE html>
<html lang="es">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; object-src 'none'; base-uri 'none'; form-action 'none';" />
  <meta name="referrer" content="no-referrer" />
  <title>$safeTitle — Copiloto IA</title>
  <style>
    * { box-sizing: border-box; margin: 0; padding: 0; }
    body {
      background: #F8FAFC;
      color: #0F172A;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif;
      line-height: 1.5;
      padding: 16px;
    }
    .chat-container {
      max-width: 760px;
      margin: 0 auto;
      background: #FFFFFF;
      border: 1px solid #E2E8F0;
      border-radius: 18px;
      overflow: hidden;
      box-shadow: 0 8px 24px rgba(15, 23, 42, 0.06);
    }
    .chat-header {
      background: linear-gradient(135deg, #0F172A, #1E293B);
      color: #FFFFFF;
      padding: 18px 20px;
      border-bottom: 1px solid #334155;
    }
    .brand-tag {
      font-size: 11px;
      font-weight: 700;
      letter-spacing: 0.06em;
      text-transform: uppercase;
      color: #93C5FD;
      margin-bottom: 4px;
    }
    .chat-title {
      font-size: 20px;
      font-weight: 800;
      line-height: 1.25;
      word-break: break-word;
    }
    .chat-meta {
      margin-top: 6px;
      font-size: 12px;
      color: #CBD5E1;
      display: flex;
      flex-wrap: wrap;
      gap: 10px;
    }
    .chat-thread {
      padding: 18px 16px;
      display: flex;
      flex-direction: column;
      gap: 12px;
      background: #F8FAFC;
    }
    .msg-row {
      display: flex;
      width: 100%;
      break-inside: avoid;
      page-break-inside: avoid;
    }
    .user-row {
      justify-content: flex-end;
    }
    .assistant-row {
      justify-content: flex-start;
    }
    .bubble {
      max-width: 82%;
      padding: 10px 14px;
      border-radius: 18px;
      font-size: 14.5px;
      line-height: 1.5;
    }
    .user-bubble {
      background: #2563EB;
      color: #FFFFFF;
      border-bottom-right-radius: 4px;
    }
    .assistant-bubble {
      background: #FFFFFF;
      color: #0F172A;
      border: 1px solid #CBD5E1;
      border-bottom-left-radius: 4px;
    }
    .bubble-meta {
      display: flex;
      justify-content: space-between;
      align-items: baseline;
      gap: 12px;
      font-size: 11px;
      font-weight: 700;
      margin-bottom: 4px;
    }
    .user-bubble .bubble-meta {
      color: rgba(255, 255, 255, 0.85);
    }
    .assistant-bubble .bubble-meta {
      color: #475569;
    }
    .msg-time {
      font-weight: 500;
      white-space: nowrap;
    }
    .bubble-body {
      white-space: pre-wrap;
      word-wrap: break-word;
      overflow-wrap: anywhere;
    }
    .empty-note {
      text-align: center;
      color: #64748B;
      font-size: 14px;
      padding: 28px 12px;
      background: #FFFFFF;
      border: 1px dashed #CBD5E1;
      border-radius: 12px;
    }
    @media print {
      body {
        background: #FFFFFF;
        padding: 0;
        -webkit-print-color-adjust: exact;
        print-color-adjust: exact;
      }
      .chat-container {
        border: none;
        box-shadow: none;
        max-width: 100%;
      }
      .chat-thread {
        background: #FFFFFF;
      }
    }
  </style>
</head>
<body>
  <main class="chat-container">
    <header class="chat-header">
      <div class="brand-tag">FlujoControl Pro • Copiloto IA</div>
      <h1 class="chat-title">$safeTitle</h1>
      <div class="chat-meta">
        <span>Exportado: $safeDateText</span>
        <span>$countLabel</span>
      </div>
    </header>
    <section class="chat-thread" aria-label="Mensajes del chat">
      $messagesHtml
    </section>
  </main>
</body>
</html>
    """.trimIndent()
  }
}

object CopilotAttachmentHelper {
  const val MAX_TEXT_FILE_BYTES = 200 * 1024
  const val MAX_TEXT_CHARS = 12_000
  const val UNSUPPORTED_FORMAT_MESSAGE =
    "Formato no soportado por ahora. Adjunta texto (.txt, .md, .csv, .json) o una imagen."
  const val FILE_TOO_LARGE_MESSAGE =
    "El archivo supera el límite de 200 KB para adjuntar al chat."

  private val TEXT_EXTENSIONS = setOf("txt", "md", "csv", "json", "xml", "log")
  private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif")

  enum class AttachmentKind {
    IMAGE,
    TEXT,
    UNSUPPORTED
  }

  sealed class AttachmentParseResult {
    data class Image(val fileName: String) : AttachmentParseResult()
    data class TextFile(
      val fileName: String,
      val content: String,
      val wasTruncated: Boolean
    ) : AttachmentParseResult()
    data class Error(val message: String) : AttachmentParseResult()
  }

  fun classifyAttachment(mimeType: String?, fileName: String?): AttachmentKind {
    val cleanMime = mimeType?.trim()?.lowercase(java.util.Locale.US).orEmpty()
    val ext = fileName?.substringAfterLast('.', "")?.trim()?.lowercase(java.util.Locale.US).orEmpty()
    if (cleanMime == "application/pdf" || ext == "pdf") {
      return AttachmentKind.UNSUPPORTED
    }
    if (cleanMime.startsWith("image/") || ext in IMAGE_EXTENSIONS) {
      return AttachmentKind.IMAGE
    }
    if (cleanMime.startsWith("text/") ||
      cleanMime == "application/json" ||
      cleanMime == "application/csv" ||
      cleanMime == "application/xml" ||
      ext in TEXT_EXTENSIONS
    ) {
      return AttachmentKind.TEXT
    }
    return AttachmentKind.UNSUPPORTED
  }

  fun parseTextAttachmentBytes(
    fileName: String,
    bytes: ByteArray,
    mimeType: String? = null
  ): AttachmentParseResult {
    val safeName = fileName.trim().ifBlank { "archivo.txt" }
    if (classifyAttachment(mimeType, safeName) != AttachmentKind.TEXT) {
      return AttachmentParseResult.Error(UNSUPPORTED_FORMAT_MESSAGE)
    }
    if (bytes.size > MAX_TEXT_FILE_BYTES) {
      return AttachmentParseResult.Error(FILE_TOO_LARGE_MESSAGE)
    }
    val hasPdfMagic = bytes.size >= 5 &&
      bytes[0] == '%'.code.toByte() &&
      bytes[1] == 'P'.code.toByte() &&
      bytes[2] == 'D'.code.toByte() &&
      bytes[3] == 'F'.code.toByte() &&
      bytes[4] == '-'.code.toByte()
    if (hasPdfMagic || bytes.any { it == 0.toByte() }) {
      return AttachmentParseResult.Error(UNSUPPORTED_FORMAT_MESSAGE)
    }
    val decoded = String(bytes, Charsets.UTF_8)
    val wasTruncated = decoded.length > MAX_TEXT_CHARS
    val finalContent = if (wasTruncated) {
      decoded.take(MAX_TEXT_CHARS) + "\n[... contenido truncado]"
    } else {
      decoded
    }
    return AttachmentParseResult.TextFile(
      fileName = safeName,
      content = finalContent,
      wasTruncated = wasTruncated
    )
  }

  fun formatTextAttachmentForPrompt(fileName: String, content: String): String {
    val safeName = fileName.trim().ifBlank { "archivo.txt" }
    return "Archivo adjunto: $safeName\n```\n$content\n```"
  }

  fun formatPersistedAttachmentMarker(fileName: String): String {
    val safeName = fileName.trim().ifBlank { "archivo" }
    return "[Archivo adjunto: $safeName]"
  }
}
