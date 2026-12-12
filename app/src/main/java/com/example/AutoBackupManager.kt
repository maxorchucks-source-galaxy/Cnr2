package com.example

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import com.example.data.local.FlujoControlDao
import com.example.data.local.FlujoControlDatabase
import com.example.data.security.AiCredentialsRepository
import com.example.data.security.AppLogger
import com.example.data.security.SecurityAuditLogger
import com.example.domain.BackupAndAiHelper
import com.example.domain.FinancialEnums
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class AutoBackupFrequency(
  val key: String,
  val label: String,
  val intervalDays: Long
) {
  OFF("OFF", "Desactivado", 0L),
  DAILY("DAILY", "Diaria", 1L),
  WEEKLY("WEEKLY", "Semanal", 7L),
  BIWEEKLY("BIWEEKLY", "Quincenal", 15L),
  MONTHLY("MONTHLY", "Mensual", 30L);

  companion object {
    val selectableFrequencies: List<AutoBackupFrequency>
      get() = listOf(DAILY, WEEKLY, BIWEEKLY, MONTHLY)

    fun fromKey(raw: String?): AutoBackupFrequency {
      val clean = raw?.trim()?.uppercase(Locale.US) ?: return OFF
      return entries.firstOrNull { it.key == clean } ?: OFF
    }
  }
}

sealed class AutoBackupRunOutcome {
  data object SkippedDisabled : AutoBackupRunOutcome()
  data class Success(
    val fileName: String,
    val locationLabel: String,
    val prunedCount: Int
  ) : AutoBackupRunOutcome()

  data class Failure(
    val reason: String,
    val cause: Throwable? = null
  ) : AutoBackupRunOutcome()
}

data class AutoBackupSettingsSnapshot(
  val enabled: Boolean = false,
  val frequency: AutoBackupFrequency = AutoBackupFrequency.WEEKLY,
  val treeUri: String? = null,
  val lastBackupAtMs: Long = 0L,
  val lastStatusMessage: String? = null
)

object AutoBackupManager {

  const val PREFS_NAME = "flujocontrol_native_prefs"
  const val PREF_AUTO_BACKUP_ENABLED = "auto_backup_enabled"
  const val PREF_AUTO_BACKUP_FREQUENCY = "auto_backup_frequency"
  const val PREF_AUTO_BACKUP_TREE_URI = "auto_backup_tree_uri"
  const val PREF_AUTO_BACKUP_LAST_AT_MS = "auto_backup_last_at_ms"
  const val PREF_AUTO_BACKUP_LAST_STATUS = "auto_backup_last_status"

  const val AUTO_BACKUP_PREFIX = "flujocontrol_respaldo_auto_"
  const val AUTO_BACKUP_SUFFIX = ".json"
  const val MAX_AUTO_BACKUPS_TO_KEEP = 5
  const val AUTO_BACKUP_FLEX_HOURS = 1L
  const val AUTO_BACKUP_GUARD_TOLERANCE_HOURS = 1L

  const val UNIQUE_AUTO_BACKUP_WORK_NAME = "flujocontrol_auto_backup_periodic"
  const val TAG_AUTO_BACKUP_WORK = "tag_flujocontrol_auto_backup"
  const val KEY_FREQUENCY = "key_auto_backup_frequency"
  const val AUTO_BACKUP_NOTIFICATION_ID = 9641

  fun tagForFrequency(frequency: AutoBackupFrequency): String =
    "tag_flujocontrol_auto_backup_${frequency.key.lowercase(Locale.US)}"

  fun isAutoBackupFileName(name: String): Boolean =
    name.startsWith(AUTO_BACKUP_PREFIX) && name.endsWith(AUTO_BACKUP_SUFFIX)

  fun buildAutoBackupFileName(epochMillis: Long = System.currentTimeMillis()): String {
    val formatter = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US)
    return "$AUTO_BACKUP_PREFIX${formatter.format(Date(epochMillis))}$AUTO_BACKUP_SUFFIX"
  }

  fun readSettings(context: Context): AutoBackupSettingsSnapshot {
    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val enabled = prefs.getBoolean(PREF_AUTO_BACKUP_ENABLED, false)
    val savedFreq = AutoBackupFrequency.fromKey(prefs.getString(PREF_AUTO_BACKUP_FREQUENCY, AutoBackupFrequency.WEEKLY.key))
    val normalizedSelectable = if (savedFreq == AutoBackupFrequency.OFF) AutoBackupFrequency.WEEKLY else savedFreq
    return AutoBackupSettingsSnapshot(
      enabled = enabled,
      frequency = normalizedSelectable,
      treeUri = prefs.getString(PREF_AUTO_BACKUP_TREE_URI, null)?.takeIf { it.isNotBlank() },
      lastBackupAtMs = prefs.getLong(PREF_AUTO_BACKUP_LAST_AT_MS, 0L),
      lastStatusMessage = prefs.getString(PREF_AUTO_BACKUP_LAST_STATUS, null)?.takeIf { it.isNotBlank() }
    )
  }

  fun resolveEffectiveFrequency(enabled: Boolean, selectedFrequency: AutoBackupFrequency): AutoBackupFrequency {
    if (!enabled || selectedFrequency == AutoBackupFrequency.OFF) return AutoBackupFrequency.OFF
    return selectedFrequency
  }

  fun getEffectiveFrequency(context: Context): AutoBackupFrequency {
    val snapshot = readSettings(context)
    return resolveEffectiveFrequency(snapshot.enabled, snapshot.frequency)
  }

  fun isAutoBackupEnabled(context: Context): Boolean =
    getEffectiveFrequency(context) != AutoBackupFrequency.OFF

  fun saveSettingsAndSync(
    context: Context,
    enabled: Boolean,
    frequency: AutoBackupFrequency
  ): AutoBackupSettingsSnapshot {
    val appCtx = context.applicationContext
    val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val storedSelectable = if (frequency == AutoBackupFrequency.OFF) {
      val prev = AutoBackupFrequency.fromKey(prefs.getString(PREF_AUTO_BACKUP_FREQUENCY, AutoBackupFrequency.WEEKLY.key))
      if (prev == AutoBackupFrequency.OFF) AutoBackupFrequency.WEEKLY else prev
    } else {
      frequency
    }
    val finalEnabled = enabled && frequency != AutoBackupFrequency.OFF
    prefs.edit()
      .putBoolean(PREF_AUTO_BACKUP_ENABLED, finalEnabled)
      .putString(PREF_AUTO_BACKUP_FREQUENCY, storedSelectable.key)
      .commit()

    val effective = resolveEffectiveFrequency(finalEnabled, storedSelectable)
    scheduleOrCancelWork(appCtx, effective, replaceExisting = true)
    return readSettings(appCtx)
  }

  fun setCustomFolderTreeUri(context: Context, uri: Uri?): AutoBackupSettingsSnapshot {
    val appCtx = context.applicationContext
    val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    prefs.edit().apply {
      if (uri == null) {
        remove(PREF_AUTO_BACKUP_TREE_URI)
      } else {
        putString(PREF_AUTO_BACKUP_TREE_URI, uri.toString())
      }
    }.commit()
    return readSettings(appCtx)
  }

  fun shouldSkipDueToRecentBackup(
    lastBackupAtMs: Long,
    effectiveFrequency: AutoBackupFrequency,
    nowMillis: Long = System.currentTimeMillis(),
    toleranceMillis: Long = TimeUnit.HOURS.toMillis(AUTO_BACKUP_GUARD_TOLERANCE_HOURS)
  ): Boolean {
    if (effectiveFrequency == AutoBackupFrequency.OFF || effectiveFrequency.intervalDays <= 0L) {
      return true
    }
    if (lastBackupAtMs <= 0L) return false
    val intervalMillis = TimeUnit.DAYS.toMillis(effectiveFrequency.intervalDays)
    val requiredElapsed = (intervalMillis - toleranceMillis).coerceAtLeast(0L)
    val elapsed = nowMillis - lastBackupAtMs
    return elapsed in 0L until requiredElapsed
  }

  fun syncScheduleFromPreferences(context: Context): AutoBackupFrequency {
    val effective = getEffectiveFrequency(context.applicationContext)
    scheduleOrCancelWork(context.applicationContext, effective, replaceExisting = false)
    return effective
  }

  fun scheduleOrCancelWork(
    context: Context,
    effectiveFrequency: AutoBackupFrequency,
    replaceExisting: Boolean = false
  ) {
    val appCtx = context.applicationContext
    val wm = runCatching { WorkManager.getInstance(appCtx) }.getOrNull() ?: return
    if (effectiveFrequency == AutoBackupFrequency.OFF || effectiveFrequency.intervalDays <= 0L) {
      wm.cancelUniqueWork(UNIQUE_AUTO_BACKUP_WORK_NAME)
      AppLogger.i("AutoBackup", "Respaldo automático desactivado; tarea WorkManager cancelada")
      return
    }

    val requiresBatteryNotLow = ReminderNotificationWorker.isBatteryNotLowConstraintEnabled(appCtx)
    val constraints = Constraints.Builder()
      .setRequiresBatteryNotLow(requiresBatteryNotLow)
      .build()

    val inputData = Data.Builder()
      .putString(KEY_FREQUENCY, effectiveFrequency.key)
      .build()

    val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(
      effectiveFrequency.intervalDays,
      TimeUnit.DAYS,
      AUTO_BACKUP_FLEX_HOURS,
      TimeUnit.HOURS
    )
      .setConstraints(constraints)
      .addTag(TAG_AUTO_BACKUP_WORK)
      .addTag(tagForFrequency(effectiveFrequency))
      .setInputData(inputData)
      .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, WorkRequest.MIN_BACKOFF_MILLIS, TimeUnit.MILLISECONDS)
      .build()

    val policy = if (replaceExisting) {
      ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE
    } else {
      ExistingPeriodicWorkPolicy.KEEP
    }
    wm.enqueueUniquePeriodicWork(
      UNIQUE_AUTO_BACKUP_WORK_NAME,
      policy,
      request
    )
    AppLogger.i(
      "AutoBackup",
      "Respaldo automático programado (${effectiveFrequency.label}, cada ${effectiveFrequency.intervalDays} día(s), flex=${AUTO_BACKUP_FLEX_HOURS}h, policy=${policy.name})"
    )
  }

  fun defaultFallbackDirectory(context: Context): File {
    val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
    return File(base, "FlujoControlAutoBackups")
  }

  fun destinationDisplayLabel(context: Context): String {
    val snapshot = readSettings(context)
    val customUriStr = snapshot.treeUri
    if (!customUriStr.isNullOrBlank()) {
      val parsed = runCatching { Uri.parse(customUriStr) }.getOrNull()
      val folderHint = parsed?.lastPathSegment?.substringAfter(':')?.ifBlank { null }
      return if (folderHint != null) "Carpeta elegida ($folderHint)" else "Carpeta de respaldo elegida"
    }
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      "Descargas/FlujoControl"
    } else {
      "Descargas de la app"
    }
  }

  fun writeAndPruneInDirectory(
    directory: File,
    fileName: String,
    jsonContent: String,
    maxToKeep: Int = MAX_AUTO_BACKUPS_TO_KEEP,
    nowMillis: Long = System.currentTimeMillis()
  ): Int {
    if (!directory.exists() && !directory.mkdirs()) {
      throw IllegalStateException("No se pudo crear el directorio de respaldos: ${directory.absolutePath}")
    }
    val targetFile = File(directory, fileName)
    targetFile.writeText(jsonContent, Charsets.UTF_8)
    targetFile.setLastModified(nowMillis)

    val existing = directory.listFiles { file ->
      file.isFile && isAutoBackupFileName(file.name)
    }?.sortedWith(
      compareByDescending<File> { it.lastModified() }
        .thenByDescending { it.name }
    ) ?: emptyList()

    var deletedCount = 0
    if (existing.size > maxToKeep) {
      existing.drop(maxToKeep).forEach { old ->
        if (old.delete()) deletedCount++
      }
    }
    return deletedCount
  }

  private fun writeAndPruneInSafTree(
    context: Context,
    treeUri: Uri,
    fileName: String,
    jsonContent: String,
    maxToKeep: Int = MAX_AUTO_BACKUPS_TO_KEEP
  ): Pair<String, Int> {
    val resolver: ContentResolver = context.contentResolver
    val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
    val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)

    // Si ya existe un archivo con ese mismo nombre en el mismo minuto, reemplazarlo limpio
    val existingDocs = querySafAutoBackups(resolver, treeUri, childrenUri)
    existingDocs.filter { it.displayName == fileName }.forEach { dup ->
      runCatching { DocumentsContract.deleteDocument(resolver, dup.docUri) }
    }

    val createdUri = DocumentsContract.createDocument(
      resolver,
      parentDocUri,
      "application/json",
      fileName
    ) ?: throw IllegalStateException("No se pudo crear el archivo en la carpeta seleccionada")

    resolver.openOutputStream(createdUri)?.use { out ->
      out.write(jsonContent.toByteArray(Charsets.UTF_8))
      out.flush()
    } ?: throw IllegalStateException("No se pudo abrir flujo de escritura para el respaldo")

    val refreshed = querySafAutoBackups(resolver, treeUri, childrenUri)
    var pruned = 0
    if (refreshed.size > maxToKeep) {
      refreshed.drop(maxToKeep).forEach { oldDoc ->
        if (runCatching { DocumentsContract.deleteDocument(resolver, oldDoc.docUri) }.getOrDefault(false)) {
          pruned++
        }
      }
    }
    val folderHint = treeUri.lastPathSegment?.substringAfter(':')?.ifBlank { null } ?: "carpeta elegida"
    return folderHint to pruned
  }

  private data class SafBackupEntry(
    val docUri: Uri,
    val displayName: String,
    val lastModified: Long
  )

  private fun querySafAutoBackups(
    resolver: ContentResolver,
    treeUri: Uri,
    childrenUri: Uri
  ): List<SafBackupEntry> {
    val projection = arrayOf(
      DocumentsContract.Document.COLUMN_DOCUMENT_ID,
      DocumentsContract.Document.COLUMN_DISPLAY_NAME,
      DocumentsContract.Document.COLUMN_LAST_MODIFIED
    )
    val entries = mutableListOf<SafBackupEntry>()
    resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
      val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
      val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
      val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
      while (cursor.moveToNext()) {
        val docId = if (idIdx >= 0) cursor.getString(idIdx) else null
        val name = if (nameIdx >= 0) cursor.getString(nameIdx) else null
        val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
        if (!docId.isNullOrBlank() && !name.isNullOrBlank() && isAutoBackupFileName(name)) {
          entries.add(
            SafBackupEntry(
              docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId),
              displayName = name,
              lastModified = mod
            )
          )
        }
      }
    }
    return entries.sortedWith(
      compareByDescending<SafBackupEntry> { it.lastModified }
        .thenByDescending { it.displayName }
    )
  }

  private fun tryWriteAndPruneInMediaStoreDownloads(
    context: Context,
    fileName: String,
    jsonContent: String,
    maxToKeep: Int = MAX_AUTO_BACKUPS_TO_KEEP
  ): Pair<String, Int>? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    val resolver = context.contentResolver
    val relativeSubdir = "${Environment.DIRECTORY_DOWNLOADS}/FlujoControl"
    val values = ContentValues().apply {
      put(MediaStore.Downloads.DISPLAY_NAME, fileName)
      put(MediaStore.Downloads.MIME_TYPE, "application/json")
      put(MediaStore.Downloads.RELATIVE_PATH, relativeSubdir)
      put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val itemUri = runCatching {
      resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
    }.getOrNull() ?: return null

    try {
      val stream = resolver.openOutputStream(itemUri)
      if (stream == null) {
        runCatching { resolver.delete(itemUri, null, null) }
        return null
      }
      stream.use { os ->
        os.write(jsonContent.toByteArray(Charsets.UTF_8))
        os.flush()
      }
      val publishValues = ContentValues().apply {
        put(MediaStore.Downloads.IS_PENDING, 0)
      }
      resolver.update(itemUri, publishValues, null, null)
    } catch (e: Exception) {
      runCatching { resolver.delete(itemUri, null, null) }
      throw e
    }

    var pruned = 0
    val projection = arrayOf(
      MediaStore.Downloads._ID,
      MediaStore.Downloads.DISPLAY_NAME,
      MediaStore.Downloads.DATE_MODIFIED,
      MediaStore.Downloads.DATE_ADDED
    )
    val rows = mutableListOf<Triple<Uri, String, Long>>()
    val querySelection = "${MediaStore.Downloads.IS_PENDING} = 0"
    val queryResult = runCatching {
      resolver.query(
        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
        projection,
        querySelection,
        null,
        "${MediaStore.Downloads.DATE_MODIFIED} DESC"
      )
    }.onFailure { err ->
      AppLogger.w("AutoBackup", "Fallo al consultar MediaStore.Downloads para depuración", err)
    }.getOrNull()

    queryResult?.use { cursor ->
      val idCol = cursor.getColumnIndex(MediaStore.Downloads._ID)
      val nameCol = cursor.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
      val modCol = cursor.getColumnIndex(MediaStore.Downloads.DATE_MODIFIED)
      val addedCol = cursor.getColumnIndex(MediaStore.Downloads.DATE_ADDED)
      while (cursor.moveToNext()) {
        val id = if (idCol >= 0) cursor.getLong(idCol) else -1L
        val name = if (nameCol >= 0) cursor.getString(nameCol) else null
        val modSec = if (modCol >= 0 && !cursor.isNull(modCol)) cursor.getLong(modCol) else 0L
        val addedSec = if (addedCol >= 0 && !cursor.isNull(addedCol)) cursor.getLong(addedCol) else 0L
        if (id >= 0L && !name.isNullOrBlank() && isAutoBackupFileName(name)) {
          rows.add(
            Triple(
              ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id),
              name,
              maxOf(modSec, addedSec)
            )
          )
        }
      }
    }
    val sortedRows = rows.sortedWith(
      compareByDescending<Triple<Uri, String, Long>> { it.third }
        .thenByDescending { it.second }
    )
    if (sortedRows.size > maxToKeep) {
      sortedRows.drop(maxToKeep).forEach { (oldUri, oldName, _) ->
        val deleted = try {
          resolver.delete(oldUri, null, null)
        } catch (e: Exception) {
          AppLogger.w("AutoBackup", "No se pudo depurar respaldo previo $oldName ($oldUri)", e)
          0
        }
        if (deleted > 0) {
          pruned++
        } else {
          AppLogger.w("AutoBackup", "MediaStore.delete devolvió 0 para $oldName ($oldUri)")
        }
      }
    }
    return "Descargas/FlujoControl" to pruned
  }

  suspend fun buildLiveBackupJson(context: Context, dao: FlujoControlDao): String {
    val appCtx = context.applicationContext
    val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val credentialsRepo = AiCredentialsRepository(appCtx)

    val customHex = FinancialEnums.sanitizeCustomThemeHex(
      credentialsRepo.getCustomThemeColorHex(prefs.getString("theme_color_custom_hex", null))
    )
    val themeColor = FinancialEnums.sanitizeThemeColor(
      credentialsRepo.getThemeColor(prefs.getString("theme_color", "PURE_WHITE_MONO") ?: "PURE_WHITE_MONO")
    )
    val themeMode = FinancialEnums.sanitizeThemeMode(
      credentialsRepo.getThemeMode(prefs.getString("theme_mode", "m3dark") ?: "m3dark")
    )

    return BackupAndAiHelper.exportBackupJson(
      userName = credentialsRepo.getUserName(),
      accounts = dao.getAllAccountsList(),
      accountCategories = dao.getAllCategoriesList(),
      movements = dao.getAllMovementsList(),
      obligations = dao.getAllObligationsList(),
      budgets = dao.getAllBudgetsList(),
      goals = dao.getAllGoalsList(),
      wishlist = dao.getAllWishlistList(),
      themeColor = themeColor,
      themeMode = themeMode,
      customThemeColorHex = customHex
    )
  }

  suspend fun executeAutoBackup(
    context: Context,
    daoOverride: FlujoControlDao? = null,
    directoryOverride: File? = null,
    nowMillis: Long = System.currentTimeMillis(),
    postNotification: Boolean = true
  ): AutoBackupRunOutcome {
    val appCtx = context.applicationContext
    if (!isAutoBackupEnabled(appCtx)) {
      return AutoBackupRunOutcome.SkippedDisabled
    }

    val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val settings = readSettings(appCtx)
    val fileName = buildAutoBackupFileName(nowMillis)

    return try {
      val dao = daoOverride ?: FlujoControlDatabase.getDatabase(appCtx).dao()
      val json = buildLiveBackupJson(appCtx, dao)

      val (locationLabel, prunedCount) = when {
        directoryOverride != null -> {
          val pruned = writeAndPruneInDirectory(
            directory = directoryOverride,
            fileName = fileName,
            jsonContent = json,
            maxToKeep = MAX_AUTO_BACKUPS_TO_KEEP,
            nowMillis = nowMillis
          )
          directoryOverride.name to pruned
        }
        !settings.treeUri.isNullOrBlank() -> {
          writeAndPruneInSafTree(
            context = appCtx,
            treeUri = Uri.parse(settings.treeUri),
            fileName = fileName,
            jsonContent = json,
            maxToKeep = MAX_AUTO_BACKUPS_TO_KEEP
          )
        }
        else -> {
          tryWriteAndPruneInMediaStoreDownloads(
            context = appCtx,
            fileName = fileName,
            jsonContent = json,
            maxToKeep = MAX_AUTO_BACKUPS_TO_KEEP
          ) ?: run {
            val fallbackDir = defaultFallbackDirectory(appCtx)
            val pruned = writeAndPruneInDirectory(
              directory = fallbackDir,
              fileName = fileName,
              jsonContent = json,
              maxToKeep = MAX_AUTO_BACKUPS_TO_KEEP,
              nowMillis = nowMillis
            )
            fallbackDir.name to pruned
          }
        }
      }

      val statusSummary = "Último respaldo automático: $fileName ($locationLabel)"
      prefs.edit()
        .putLong(PREF_AUTO_BACKUP_LAST_AT_MS, nowMillis)
        .putString(PREF_AUTO_BACKUP_LAST_STATUS, statusSummary)
        .commit()
      AppLogger.i("AutoBackup", "$statusSummary • depurados=$prunedCount")

      if (postNotification) {
        val title = "Respaldo automático completado"
        val message = "Archivo guardado: $fileName en $locationLabel."
        val logId = runCatching {
          NotificationLogTracker.recordSent(
            context = appCtx,
            title = title,
            body = message,
            kind = "BACKUP"
          )
        }.getOrNull()
        ReminderNotificationWorker.postHighPriorityNotification(
          context = appCtx,
          title = title,
          message = message,
          notificationId = AUTO_BACKUP_NOTIFICATION_ID,
          hideAmounts = false,
          logId = logId
        )
      }

      AutoBackupRunOutcome.Success(
        fileName = fileName,
        locationLabel = locationLabel,
        prunedCount = prunedCount
      )
    } catch (e: Exception) {
      val reason = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
      val errStatus = "Error en respaldo automático: $reason"
      prefs.edit()
        .putString(PREF_AUTO_BACKUP_LAST_STATUS, errStatus)
        .commit()
      AppLogger.e("AutoBackup", errStatus, e)
      SecurityAuditLogger.record("AUTO_BACKUP_ERR", errStatus)

      if (postNotification && isAutoBackupEnabled(appCtx)) {
        val title = "Error en respaldo automático"
        val message = "No se pudo completar $fileName: $reason"
        val logId = runCatching {
          NotificationLogTracker.recordSent(
            context = appCtx,
            title = title,
            body = message,
            kind = "BACKUP_ERROR"
          )
        }.getOrNull()
        ReminderNotificationWorker.postHighPriorityNotification(
          context = appCtx,
          title = title,
          message = message,
          notificationId = AUTO_BACKUP_NOTIFICATION_ID,
          hideAmounts = false,
          logId = logId
        )
      }

      AutoBackupRunOutcome.Failure(reason = reason, cause = e)
    }
  }
}
