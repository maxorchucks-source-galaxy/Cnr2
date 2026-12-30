package com.example.viewmodel

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AutoBackupFrequency
import com.example.AutoBackupManager
import com.example.AutoBackupSettingsSnapshot
import com.example.NotificationLogTracker
import com.example.QuickAddDefaults
import com.example.QuickAddNotificationManager
import com.example.ReminderNotificationWorker
import com.example.data.local.AccountingValidationException
import com.example.data.local.AccountCategoryEntity
import com.example.data.local.AccountEntity
import com.example.data.local.BudgetEntity
import com.example.data.local.CopilotMessageEntity
import com.example.data.local.CopilotSessionEntity
import com.example.data.local.FlujoControlDao
import com.example.data.local.GoalEntity
import com.example.data.local.MovementEntity
import com.example.data.local.NotificationLogEntity
import com.example.data.local.ObligationEntity
import com.example.data.local.PreMigrationBackupManager
import com.example.data.local.WishlistEntity
import com.example.data.local.copy
import com.example.data.security.AiCredentialsRepository
import com.example.data.security.AppLogger
import com.example.data.security.DeviceSecurityInspector
import com.example.data.security.EncryptedBackupCodec
import com.example.data.security.HardenedNetworkClient
import com.example.data.security.ProviderKeyStatus
import com.example.data.security.SecurityAuditLogger
import com.example.domain.AdviceItem
import com.example.domain.AppScreen
import com.example.domain.BackupAndAiHelper
import com.example.domain.BackupBundleV3
import com.example.domain.BackupValidationException
import com.example.domain.Cents
import com.example.domain.CopilotAttachmentHelper
import com.example.domain.DirectFetchFallbackMode
import com.example.domain.DuplicateResolution
import com.example.domain.ExchangeRateRepository
import com.example.domain.FetchHtmlResult
import com.example.domain.FinancialEngine
import com.example.domain.FinancialEnums
import com.example.domain.FinancialMetrics
import com.example.domain.HtmlReportGenerator
import com.example.domain.ImportDraftStatus
import com.example.domain.ImportFallbackModePrefs
import com.example.domain.ImportedWishlistDraft
import com.example.domain.MovementTimeFormatter
import com.example.domain.PersistentDomainCurrencyCookieJar
import com.example.domain.SharedPrefsDomainCurrencyCookieStorage
import com.example.domain.SharedPrefsImportFallbackModePrefs
import com.example.domain.SharedPrefsStoreCurrencyPrefs
import com.example.domain.SharedPrefsStoreWebViewViewModePrefs
import com.example.domain.StoreCurrencyPrefs
import com.example.domain.StoreParserRules
import com.example.domain.StoreWebViewMode
import com.example.domain.StoreWebViewPolicy
import com.example.domain.StoreWebViewViewModePrefs
import com.example.domain.WebViewExtractedSnapshot
import com.example.domain.WishlistBatchSaveSummary
import com.example.domain.WishlistExcelExporter
import com.example.domain.WishlistLinkImporter
import com.example.domain.WishlistStoreAutocomplete
import com.example.domain.toCents
import okhttp3.Cookie
import com.example.widget.FlujoQuickWidgetProvider
import com.example.widget.WidgetCustomThemeColors
import com.example.widget.WidgetPreferences
import com.example.widget.WidgetSkin
import com.example.widget.WidgetThemePart
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class ExchangeRatesState(
  val usdToMxn: Double = ExchangeRateRepository.DEFAULT_USD_TO_MXN,
  val jpyToMxn: Double = ExchangeRateRepository.DEFAULT_JPY_TO_MXN,
  val eurToMxn: Double = ExchangeRateRepository.DEFAULT_EUR_TO_MXN,
  val hkdToMxn: Double = ExchangeRateRepository.DEFAULT_HKD_TO_MXN,
  val lastUpdated: String = "Tasas base offline",
  val isLoading: Boolean = false,
  val isLive: Boolean = false
)

@Immutable
data class CurrencyHistoryPoint(
  val dateLabel: String,
  val rateToMxn: Double
)

@Immutable
data class CurrencyHistoryState(
  val currency: String = "USD",
  val period: String = "1M",
  val points: List<CurrencyHistoryPoint> = emptyList(),
  val isLoading: Boolean = false,
  val sourceLabel: String = "Estimación — sin datos en vivo",
  val isSynthetic: Boolean = true
)

@Immutable
data class CopilotChatMessage(
  val id: String = FinancialEngine.uid(),
  val role: String, // "user" or "assistant"
  val text: String,
  val timestamp: String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()),
  val hasImage: Boolean = false,
  val imageCaption: String? = null,
  val estimatedTokens: Int = 0
)

/**
 * Fase 1 (Sección 3.1.1): Estado de configuración de IA en memoria de UI sin exponer jamás
 * las claves completas en texto plano. Solo contiene metadatos (`hasKey`, `last4`, `savedAtDate`,
 * `isOlderThan180Days`), consentimiento por proveedor y modo solo local.
 */
@Immutable
data class AiConfigState(
  val userName: String = "Usuario",
  val provider: String = "GEMINI", // GEMINI, DEEPSEEK, CLAUDE, OPENAI
  val model: String = "gemini-3.8-flash",
  val priority: String = "Equilibrado (Regla 50/30/20)",
  val freeContextText: String = "",
  val hasActiveProviderKey: Boolean = false,
  val activeKeyLast4: String = "",
  val providerStatuses: Map<String, ProviderKeyStatus> = emptyMap(),
  val providerConsents: Map<String, Boolean> = emptyMap(),
  val localOnlyMode: Boolean = false,
  val tokenSavingMode: String = "ECONOMY",
  val contextMode: String = "ANONYMIZED",
  val ctxIncludeAccountNames: Boolean = false,
  val ctxIncludeBalances: Boolean = false,
  val ctxIncludeMovements: Boolean = false,
  val ctxMovementsLimit: Int = 20,
  val ctxIncludeObligations: Boolean = false,
  val ctxIncludeGoals: Boolean = false
) {
  val personalContext: String get() = freeContextText
  fun statusForProvider(prov: String = provider): ProviderKeyStatus {
    val clean = prov.trim().uppercase(Locale.US)
    return providerStatuses[clean] ?: ProviderKeyStatus(
      provider = clean,
      hasKey = false,
      last4 = "",
      savedAtMillis = 0L,
      savedAtDate = "",
      isOlderThan180Days = false
    )
  }

  fun hasKeyForProvider(prov: String = provider): Boolean = statusForProvider(prov).hasKey

  fun maskedKeyLabel(prov: String = provider): String {
    val st = statusForProvider(prov)
    return if (st.hasKey) "••••${st.last4}" else "Sin configurar"
  }

  fun hasConsentForProvider(prov: String = provider): Boolean {
    val clean = prov.trim().uppercase(Locale.US)
    return providerConsents[clean] == true
  }

  fun providerDisplayName(prov: String = provider): String = when (prov.uppercase(Locale.US)) {
    "DEEPSEEK" -> "DeepSeek AI"
    "CLAUDE" -> "Claude (Anthropic)"
    "OPENAI" -> "OpenAI (ChatGPT)"
    else -> "Google Gemini"
  }
}

@Immutable
data class BackupPreviewSummary(
  val rawJson: String,
  val sourceLabel: String,
  val userName: String,
  val accountsCount: Int,
  val categoriesCount: Int,
  val movementsCount: Int,
  val obligationsCount: Int,
  val budgetsCount: Int,
  val goalsCount: Int,
  val wishlistCount: Int
)

@Immutable
data class WishlistLinkImportUiState(
  val isOpen: Boolean = false,
  val rawUrlsText: String = "",
  val targetType: String = "PREORDER",
  val defaultPreorderDate: String = FinancialEngine.todayISO(),
  val fallbackMode: DirectFetchFallbackMode = DirectFetchFallbackMode.ASK_ME,
  val autoCaptureOnDetect: Boolean = true,
  val isFetching: Boolean = false,
  val progressCurrent: Int = 0,
  val progressTotal: Int = 0,
  val currentProcessingUrl: String = "",
  val drafts: List<ImportedWishlistDraft> = emptyList(),
  val hasParsedBatch: Boolean = false,
  val inputValidationError: String? = null,
  val activeWebViewDraftId: String? = null,
  val pendingBrowserQueueDraftIds: List<String> = emptyList(),
  val nextQueuedDraftPromptId: String? = null
)

@Immutable
data class SecuritySettingsState(
  val hideNotificationAmounts: Boolean = false,
  val biometricLockEnabled: Boolean = false,
  val biometricTimeoutMinutes: Int = 0, // 0 = inmediato, 1, 5, 15
  // En builds debug/preview (AI Studio Streaming Emulator) el valor por defecto es false para que
  // FLAG_SECURE no deje en negro el stream de video; en release (teléfono real) es true por defecto.
  val hideInRecentsEnabled: Boolean = !com.example.BuildConfig.DEBUG,
  val canUndoLastRestore: Boolean = false,
  val environmentWarning: String? = null
)

@Immutable
data class FlujoUiState(
  val accounts: List<AccountEntity> = emptyList(),
  val accountCategories: List<AccountCategoryEntity> = emptyList(),
  val movements: List<MovementEntity> = emptyList(),
  val obligations: List<ObligationEntity> = emptyList(),
  val budgets: List<BudgetEntity> = emptyList(),
  val goals: List<GoalEntity> = emptyList(),
  val wishlist: List<WishlistEntity> = emptyList(),
  val wishlistStores: List<String> = emptyList(),
  val metrics: FinancialMetrics = FinancialMetrics(),
  val advice: List<AdviceItem> = emptyList(),
  val aiContextPreview: String = "",
  val currentScreen: AppScreen = AppScreen.DASHBOARD,
  val isDarkTheme: Boolean = true,
  val themeColor: String = "PURE_WHITE_MONO",
  val customThemeColorHex: String? = null,
  val themeMode: String = "m3dark",
  val showTelemetryBar: Boolean = true,
  val showCurrencyBar: Boolean = true,
  val visibleBannerCurrencies: Set<String> = ExchangeRateRepository.DEFAULT_BANNER_CURRENCIES,
  val hideAmountsOnHome: Boolean = false,
  val defaultReminderDaysBefore: Int = 1,
  val defaultReminderHour: Int = 9,
  val requireBatteryNotLowForNotifications: Boolean = true,
  val allowOverdraft: Boolean = false,
  val securitySettings: SecuritySettingsState = SecuritySettingsState(),
  val pendingBackupPreview: BackupPreviewSummary? = null,
  val isDbLoading: Boolean = false,
  val toastMessage: String? = null,
  val errorMessage: String? = null,
  val exchangeRates: ExchangeRatesState = ExchangeRatesState(),
  val currencyHistory: CurrencyHistoryState = CurrencyHistoryState(),
  val aiConfig: AiConfigState = AiConfigState(),
  val copilotMessages: List<CopilotChatMessage> = emptyList(),
  val copilotSessions: List<CopilotSessionEntity> = emptyList(),
  val copilotSessionMessageCounts: Map<String, Int> = emptyMap(),
  val activeCopilotSessionId: String? = null,
  val isCopilotLoading: Boolean = false,
  val notificationLogs: List<NotificationLogEntity> = emptyList(),
  val unreadNotificationsCount: Int = 0,
  val quickAddNotificationEnabled: Boolean = false,
  val quickAddDefaults: QuickAddDefaults = QuickAddDefaults(),
  val widgetSkin: WidgetSkin = WidgetSkin.DARK,
  val customWidgetTheme: WidgetCustomThemeColors = WidgetCustomThemeColors(),
  val appLogDebugEnabled: Boolean = false,
  val autoBackupEnabled: Boolean = false,
  val autoBackupFrequency: AutoBackupFrequency = AutoBackupFrequency.WEEKLY,
  val autoBackupDestinationLabel: String = "Descargas/FlujoControl",
  val autoBackupHasCustomFolder: Boolean = false,
  val autoBackupLastStatus: String? = null,
  val lastMovementAccountId: String? = null
)

class MainViewModel(
  private val dao: FlujoControlDao,
  context: Context
) : ViewModel() {

  private val appContext = context.applicationContext
  private val prefs = appContext.getSharedPreferences("flujocontrol_native_prefs", Context.MODE_PRIVATE)
  private val credentialsRepo = AiCredentialsRepository(appContext)
  private val httpClient = HardenedNetworkClient.create()
  internal var httpClientForTests: okhttp3.OkHttpClient? = null
  internal var wishlistHtmlFetcherForTests: (suspend (String) -> FetchHtmlResult)? = null
  internal var wishlistDelayMsBetweenSameDomainForTests: Long? = null
  internal var storeCurrencyPrefsForTests: StoreCurrencyPrefs? = null
  private val defaultStoreCurrencyPrefs by lazy { SharedPrefsStoreCurrencyPrefs(appContext) }
  internal var storeCurrencyCookieJarForTests: PersistentDomainCurrencyCookieJar? = null
  private val defaultStoreCurrencyCookieJar by lazy {
    PersistentDomainCurrencyCookieJar(SharedPrefsDomainCurrencyCookieStorage(appContext))
  }

  internal fun activeStoreCurrencyCookieJar(): PersistentDomainCurrencyCookieJar =
    storeCurrencyCookieJarForTests ?: defaultStoreCurrencyCookieJar

  internal var storeWebViewModePrefsForTests: StoreWebViewViewModePrefs? = null
  private val defaultStoreWebViewModePrefs by lazy { SharedPrefsStoreWebViewViewModePrefs(appContext) }

  internal fun activeStoreWebViewModePrefs(): StoreWebViewViewModePrefs =
    storeWebViewModePrefsForTests ?: defaultStoreWebViewModePrefs

  internal var importFallbackModePrefsForTests: ImportFallbackModePrefs? = null
  private val defaultImportFallbackModePrefs by lazy { SharedPrefsImportFallbackModePrefs(appContext) }

  internal fun activeImportFallbackModePrefs(): ImportFallbackModePrefs =
    importFallbackModePrefsForTests ?: defaultImportFallbackModePrefs

  private val _wishlistLinkImportState = MutableStateFlow(WishlistLinkImportUiState())
  val wishlistLinkImportState: StateFlow<WishlistLinkImportUiState> = _wishlistLinkImportState.asStateFlow()
  private var wishlistFetchJob: Job? = null

  private fun activeAiHttpClient(): okhttp3.OkHttpClient = httpClientForTests ?: httpClient

  private class AiProviderHttpException(
    val statusCode: Int,
    val bodySnippet: String
  ) : IllegalStateException("HTTP $statusCode")

  internal fun formatAiConnectionError(providerName: String, error: Throwable): String {
    val causeChain = generateSequence(error) { it.cause }.toList()
    val allMessages = causeChain.mapNotNull { it.message }.joinToString(" | ").lowercase(Locale.US)

    if (causeChain.any { it is javax.net.ssl.SSLPeerUnverifiedException } ||
      allMessages.contains("certificate pinning") ||
      allMessages.contains("pin verification") ||
      allMessages.contains("sslpeerunverified")
    ) {
      return "No se pudo verificar el certificado de $providerName. Los certificados fijados en la app están desactualizados; hay que actualizarlos."
    }

    val httpCode = causeChain.firstNotNullOfOrNull { (it as? AiProviderHttpException)?.statusCode }
    if (httpCode == 401 ||
      allMessages.contains("http 401") ||
      allMessages.contains("api_key_invalid") ||
      allMessages.contains("api key no es válida") ||
      allMessages.contains("api key not valid") ||
      allMessages.contains("invalid_api_key") ||
      allMessages.contains("authentication_error")
    ) {
      return "La API Key de $providerName no es válida o está vencida. Revísala en Ajustes."
    }
    if (httpCode == 404 || allMessages.contains("http 404")) {
      return "El modelo seleccionado ya no existe o no está disponible para tu clave. Cambia de modelo en Ajustes → Configuración de IA."
    }
    if (httpCode == 402 || allMessages.contains("http 402")) {
      return "Tu cuenta de $providerName no tiene saldo/créditos."
    }
    if (httpCode == 429 || allMessages.contains("http 429")) {
      return "El proveedor $providerName está limitando las peticiones. Inténtalo más tarde."
    }
    if (causeChain.any {
        it is java.net.SocketTimeoutException ||
          it is java.net.UnknownHostException ||
          it is java.net.ConnectException
      } || (causeChain.any { it is java.io.InterruptedIOException } && allMessages.contains("timeout"))
    ) {
      return "No se pudo conectar con $providerName. Revisa tu conexión a internet."
    }

    val detail = httpCode?.let { "HTTP $it" }
      ?: error.javaClass.simpleName.ifBlank { "Error de red" }
    return "No se pudo conectar con $providerName (error: $detail). Revisa el log en Ajustes para el detalle."
  }

  private val _currentScreen = MutableStateFlow(AppScreen.DASHBOARD)
  private val _customThemeColorHex = MutableStateFlow(
    FinancialEnums.sanitizeCustomThemeHex(
      credentialsRepo.getCustomThemeColorHex(prefs.getString(PREF_THEME_COLOR_CUSTOM_HEX, null))
    )
  )
  private val _themeColor = MutableStateFlow(
    run {
      val sanitized = FinancialEnums.sanitizeThemeColor(
        credentialsRepo.getThemeColor(prefs.getString("theme_color", "PURE_WHITE_MONO") ?: "PURE_WHITE_MONO")
      )
      if (sanitized == com.example.ui.theme.M3ThemePalettes.CUSTOM_THEME_COLOR_KEY && _customThemeColorHex.value == null) {
        com.example.ui.theme.M3ThemePalettes.DEFAULT_THEME_COLOR_KEY
      } else {
        sanitized
      }
    }
  )
  private val _themeMode = MutableStateFlow(
    FinancialEnums.sanitizeThemeMode(
      credentialsRepo.getThemeMode(prefs.getString("theme_mode", "m3dark") ?: "m3dark")
    )
  )
  private val _isDarkTheme = MutableStateFlow(_themeMode.value != "light")
  private val _showTelemetryBar = MutableStateFlow(prefs.getBoolean("show_telemetry_bar", true))
  private val _showCurrencyBar = MutableStateFlow(prefs.getBoolean("show_currency_bar", true))
  private val _visibleBannerCurrencies = MutableStateFlow(
    ExchangeRateRepository.readVisibleBannerCurrencies(appContext)
  )
  private val _hideAmountsOnHome = MutableStateFlow(prefs.getBoolean(PREF_HIDE_AMOUNTS_ON_HOME, false))
  private val _autoBackupSettings = MutableStateFlow(AutoBackupManager.readSettings(appContext))
  private val _lastMovementAccountId = MutableStateFlow(
    prefs.getString(PREF_LAST_MOVEMENT_ACCOUNT_ID, null)?.takeIf { it.isNotBlank() }
  )
  private val _defaultReminderDaysBefore = MutableStateFlow(prefs.getInt("default_reminder_days_before", 1))
  private val _defaultReminderHour = MutableStateFlow(prefs.getInt("default_reminder_hour", 9))
  private val _requireBatteryNotLow = MutableStateFlow(prefs.getBoolean("work_requires_battery_not_low", true))
  private val _allowOverdraft = MutableStateFlow(prefs.getBoolean("allow_overdraft", false))
  private val _toastMessage = MutableStateFlow<String?>(null)
  private val _errorMessage = MutableStateFlow<String?>(null)
  private var lastFailedWriteAction: (() -> Unit)? = null
  private val _pendingBackupPreview = MutableStateFlow<BackupPreviewSummary?>(null)

  /**
   * Fase 3 (Sección 5.3.1 y 5.3.5): Contador observable de ejecuciones de `computeMetrics`
   * para verificar mediante test que cambios en `exchangeRates` o `currencyHistory` NO recalculan
   * las métricas financieras del Dashboard.
   */
  val metricsComputationCount = AtomicInteger(0)

  private val _securitySettings = MutableStateFlow(
    run {
      val bioEnabled = prefs.getBoolean(PREF_BIOMETRIC_LOCK_ENABLED, false)
      val hideRecents = prefs.getBoolean(PREF_HIDE_IN_RECENTS, !com.example.BuildConfig.DEBUG) || bioEnabled
      val envStatus = DeviceSecurityInspector.inspect(appContext)
      SecuritySettingsState(
        hideNotificationAmounts = ReminderNotificationWorker.isHideNotificationAmountsEnabled(appContext),
        biometricLockEnabled = bioEnabled,
        biometricTimeoutMinutes = prefs.getInt(PREF_BIOMETRIC_TIMEOUT_MINUTES, 0),
        hideInRecentsEnabled = hideRecents,
        canUndoLastRestore = File(appContext.filesDir, UNDO_RESTORE_BACKUP_FILENAME).exists(),
        environmentWarning = envStatus.warningBannerMessage()
      )
    }
  )

  private fun readDoublePref(key: String, defaultVal: Double): Double {
    val strVal = prefs.getString("${key}_double", null)
    if (strVal != null) {
      strVal.toDoubleOrNull()?.let { return it }
    }
    return try {
      if (prefs.contains(key)) prefs.getFloat(key, defaultVal.toFloat()).toDouble() else defaultVal
    } catch (_: Exception) {
      defaultVal
    }
  }

  private val _exchangeRates = MutableStateFlow(
    ExchangeRatesState(
      usdToMxn = readDoublePref("rate_usd_mxn", ExchangeRateRepository.DEFAULT_USD_TO_MXN),
      jpyToMxn = readDoublePref("rate_jpy_mxn", ExchangeRateRepository.DEFAULT_JPY_TO_MXN),
      eurToMxn = readDoublePref("rate_eur_mxn", ExchangeRateRepository.DEFAULT_EUR_TO_MXN),
      hkdToMxn = readDoublePref("rate_hkd_mxn", ExchangeRateRepository.DEFAULT_HKD_TO_MXN),
      lastUpdated = prefs.getString("rate_updated", "Tasas guardadas") ?: "Tasas base"
    )
  )

  private val _currencyHistory = MutableStateFlow(CurrencyHistoryState())

  private val _aiConfig = MutableStateFlow(loadAiConfigStateFromVault())

  private val _copilotMessages = MutableStateFlow(
    listOf(
      CopilotChatMessage(
        role = "assistant",
        text = "¡Hola! Soy tu Copiloto Financiero IA conectado a tus métricas agregadas de FlujoControl Pro. Puedes usar el Modo Local o conectar Google Gemini, DeepSeek, Claude u OpenAI."
      )
    )
  )
  private val _isCopilotLoading = MutableStateFlow(false)
  private val _activeCopilotSessionId = MutableStateFlow<String?>(null)
  private val _quickAddNotificationEnabled = MutableStateFlow(QuickAddNotificationManager.isEnabled(appContext))
  private val _quickAddDefaults = MutableStateFlow(QuickAddNotificationManager.getDefaults(appContext))
  private val _widgetSkin = MutableStateFlow(WidgetPreferences.getSkin(appContext))
  private val _customWidgetTheme = MutableStateFlow(WidgetPreferences.getCustomThemeColors(appContext))
  private val _appLogDebugEnabled = MutableStateFlow(AppLogger.isDetailedDebugEnabled(appContext))
  private val _lastBellOpenedMs = MutableStateFlow(prefs.getLong(PREF_LAST_BELL_OPENED_MS, 0L))

  private fun loadAiConfigStateFromVault(): AiConfigState {
    val savedProv = credentialsRepo.getProvider()
    val statuses = credentialsRepo.getAllProviderStatuses()
    val activeStatus = statuses[savedProv]
    val consents = listOf("GEMINI", "DEEPSEEK", "CLAUDE", "OPENAI").associateWith {
      credentialsRepo.hasProviderConsent(it)
    }
    return AiConfigState(
      userName = credentialsRepo.getUserName(),
      provider = savedProv,
      model = credentialsRepo.getModel(),
      priority = credentialsRepo.getPriority(),
      freeContextText = credentialsRepo.getPersonalContext(),
      hasActiveProviderKey = activeStatus?.hasKey == true,
      activeKeyLast4 = activeStatus?.last4 ?: "",
      providerStatuses = statuses,
      providerConsents = consents,
      localOnlyMode = credentialsRepo.isLocalOnlyAiMode(),
      tokenSavingMode = credentialsRepo.getTokenSavingMode(),
      contextMode = credentialsRepo.getContextMode(),
      ctxIncludeAccountNames = credentialsRepo.isCtxIncludeAccountNames(),
      ctxIncludeBalances = credentialsRepo.isCtxIncludeBalances(),
      ctxIncludeMovements = credentialsRepo.isCtxIncludeMovements(),
      ctxMovementsLimit = credentialsRepo.getCtxMovementsLimit(),
      ctxIncludeObligations = credentialsRepo.isCtxIncludeObligations(),
      ctxIncludeGoals = credentialsRepo.isCtxIncludeGoals()
    )
  }

  private val dbBundleFlow = combine(
    dao.getAllAccounts(),
    dao.getAllCategories(),
    dao.getAllMovements(),
    dao.getAllObligations(),
    dao.getAllBudgets()
  ) { accs, cats, movs, obs, buds ->
    DbPartial(accs, cats, movs, obs, buds)
  }.conflate()

  private val uiPrefsBundleFlow = combine(
    combine(_isDarkTheme, _themeColor, _themeMode, _customThemeColorHex) { dark, color, mode, customHex ->
      UiThemeBundle(dark, color, customHex, mode)
    },
    combine(_showTelemetryBar, _showCurrencyBar, _hideAmountsOnHome, _visibleBannerCurrencies) { telemetry, currencyBar, hideHome, visibleCurrencies ->
      TopBarPrefsPartial(telemetry, currencyBar, hideHome, visibleCurrencies)
    },
    combine(_defaultReminderDaysBefore, _defaultReminderHour, _allowOverdraft) { days, hour, overdraft ->
      Triple(days, hour, overdraft)
    },
    combine(_requireBatteryNotLow, _securitySettings, _pendingBackupPreview) { reqBat, sec, preview ->
      Triple(reqBat, sec, preview)
    }
  ) { themeCfg, topBarPrefs, (remDays, remHour, overdraft), (reqBatteryNotLow, sec, preview) ->
    UiPrefsBundle(
      dark = themeCfg.dark,
      themeColor = themeCfg.themeColor,
      customThemeColorHex = themeCfg.customThemeColorHex,
      themeMode = themeCfg.themeMode,
      showTelemetryBar = topBarPrefs.showTelemetryBar,
      showCurrencyBar = topBarPrefs.showCurrencyBar,
      visibleBannerCurrencies = topBarPrefs.visibleBannerCurrencies,
      hideAmountsOnHome = topBarPrefs.hideAmountsOnHome,
      defaultReminderDaysBefore = remDays,
      defaultReminderHour = remHour,
      requireBatteryNotLow = reqBatteryNotLow,
      allowOverdraft = overdraft,
      securitySettings = sec,
      pendingBackupPreview = preview
    )
  }

  private val ronda4UiBundleFlow = combine(
    dao.getAllNotificationLogs(),
    _lastBellOpenedMs,
    combine(_quickAddNotificationEnabled, _quickAddDefaults) { enabled, defaults -> enabled to defaults },
    combine(_widgetSkin, _customWidgetTheme, _appLogDebugEnabled) { skin, customTheme, debugEnabled ->
      Triple(skin, customTheme, debugEnabled)
    },
    combine(_autoBackupSettings, _lastMovementAccountId) { backupCfg, lastAccId -> backupCfg to lastAccId }
  ) { logs, lastBellMs, (quickAddEnabled, quickAddDefs), (skin, customTheme, debugEnabled), (backupCfg, lastAccId) ->
    val unread = logs.count { log ->
      log.status == "SENT" && (log.sentAt ?: log.createdAt) > lastBellMs
    }
    Ronda4Bundle(
      notificationLogs = logs,
      unreadNotificationsCount = unread,
      quickAddNotificationEnabled = quickAddEnabled,
      quickAddDefaults = quickAddDefs,
      widgetSkin = skin,
      customWidgetTheme = customTheme,
      appLogDebugEnabled = debugEnabled,
      autoBackupSettings = backupCfg,
      lastMovementAccountId = lastAccId
    )
  }

  private val copilotUiBundleFlow = combine(
    _copilotMessages,
    _isCopilotLoading,
    dao.getAllCopilotSessions(),
    dao.getCopilotMessageCountsBySession().map { counts ->
      counts.associate { it.sessionId to it.messageCount }
    },
    _activeCopilotSessionId
  ) { msgs, loading, sessions, countMap, activeId ->
    CopilotUiBundle(
      messages = msgs,
      isLoading = loading,
      sessions = sessions,
      sessionMessageCounts = countMap,
      activeSessionId = activeId
    )
  }

  private val extraStateFlow = combine(
    combine(uiPrefsBundleFlow, _toastMessage, _errorMessage) { uiPrefs, toast, err ->
      Triple(uiPrefs, toast, err)
    },
    combine(_exchangeRates, _currencyHistory) { rates, history -> rates to history },
    _aiConfig,
    copilotUiBundleFlow,
    ronda4UiBundleFlow
  ) { (uiPrefs, toast, err), (rates, history), aiCfg, copilot, r4 ->
    ExtraUiBundle(
      dark = uiPrefs.dark,
      themeColor = uiPrefs.themeColor,
      customThemeColorHex = uiPrefs.customThemeColorHex,
      themeMode = uiPrefs.themeMode,
      showTelemetryBar = uiPrefs.showTelemetryBar,
      showCurrencyBar = uiPrefs.showCurrencyBar,
      visibleBannerCurrencies = uiPrefs.visibleBannerCurrencies,
      hideAmountsOnHome = uiPrefs.hideAmountsOnHome,
      defaultReminderDaysBefore = uiPrefs.defaultReminderDaysBefore,
      defaultReminderHour = uiPrefs.defaultReminderHour,
      requireBatteryNotLow = uiPrefs.requireBatteryNotLow,
      allowOverdraft = uiPrefs.allowOverdraft,
      securitySettings = uiPrefs.securitySettings,
      pendingBackupPreview = uiPrefs.pendingBackupPreview,
      toast = toast,
      errorMessage = err,
      rates = rates,
      currencyHistory = history,
      aiConfig = aiCfg,
      copilotMessages = copilot.messages,
      copilotSessions = copilot.sessions,
      copilotSessionMessageCounts = copilot.sessionMessageCounts,
      activeCopilotSessionId = copilot.activeSessionId,
      isCopilotLoading = copilot.isLoading,
      notificationLogs = r4.notificationLogs,
      unreadNotificationsCount = r4.unreadNotificationsCount,
      quickAddNotificationEnabled = r4.quickAddNotificationEnabled,
      quickAddDefaults = r4.quickAddDefaults,
      widgetSkin = r4.widgetSkin,
      customWidgetTheme = r4.customWidgetTheme,
      appLogDebugEnabled = r4.appLogDebugEnabled,
      autoBackupSettings = r4.autoBackupSettings,
      lastMovementAccountId = r4.lastMovementAccountId
    )
  }

  /**
   * Fase 3 (Sección 5.3.1 — E-06): Flujo financiero central desacoplado de tipos de cambio,
   * pantalla activa y chat de IA. Solo recalcula `computeMetrics()` y `buildAdvice()` cuando
   * cambia una tabla de Room (`accounts`, `categories`, `movements`, `obligations`, `budgets`, `goals`, `wishlist`).
   */
  private val coreFinancialSnapshotFlow = combine(
    dbBundleFlow,
    dao.getAllGoals(),
    dao.getAllWishlist().combine(dao.getDistinctWishlistStoresFlow()) { items, stores -> items to stores }
  ) { partial, goals, (wishlist, rawStores) ->
    metricsComputationCount.incrementAndGet()
    val metrics = FinancialEngine.computeMetrics(
      accounts = partial.accounts,
      movements = partial.movements,
      obligations = partial.obligations,
      budgets = partial.budgets,
      goals = goals
    )
    val advice = FinancialEngine.buildAdvice(
      accounts = partial.accounts,
      budgets = partial.budgets,
      goals = goals,
      m = metrics
    )
    CoreFinancialSnapshot(
      accounts = partial.accounts,
      categories = partial.categories,
      movements = partial.movements,
      obligations = partial.obligations,
      budgets = partial.budgets,
      goals = goals,
      wishlist = wishlist,
      wishlistStores = WishlistStoreAutocomplete.canonicalDistinctStores(rawStores),
      metrics = metrics,
      advice = advice
    )
  }
    .conflate()
    .flowOn(Dispatchers.Default)

  private data class AiContextConfigSignature(
    val tokenSavingMode: String,
    val priority: String,
    val contextMode: String,
    val freeContextText: String,
    val ctxIncludeAccountNames: Boolean,
    val ctxIncludeBalances: Boolean,
    val ctxIncludeMovements: Boolean,
    val ctxMovementsLimit: Int,
    val ctxIncludeObligations: Boolean,
    val ctxIncludeGoals: Boolean
  )

  private data class AiContextMemoKey(
    val metrics: FinancialMetrics,
    val accounts: List<AccountEntity>,
    val movements: List<MovementEntity>,
    val obligations: List<ObligationEntity>,
    val goals: List<GoalEntity>,
    val wishlist: List<WishlistEntity>,
    val config: AiContextConfigSignature,
    val todayIso: String
  )

  private data class AiContextMemoState(
    val lastConfig: AiContextConfigSignature,
    val cachedKey: AiContextMemoKey?,
    val preview: String
  )

  private fun AiConfigState.toContextSignature(): AiContextConfigSignature = AiContextConfigSignature(
    tokenSavingMode = tokenSavingMode,
    priority = priority,
    contextMode = contextMode,
    freeContextText = freeContextText,
    ctxIncludeAccountNames = ctxIncludeAccountNames,
    ctxIncludeBalances = ctxIncludeBalances,
    ctxIncludeMovements = ctxIncludeMovements,
    ctxMovementsLimit = ctxMovementsLimit,
    ctxIncludeObligations = ctxIncludeObligations,
    ctxIncludeGoals = ctxIncludeGoals
  )

  private val aiContextPreviewFlow = combine(
    coreFinancialSnapshotFlow,
    _currentScreen.map { it == AppScreen.AICOPILOT || it == AppScreen.SETTINGS }.distinctUntilChanged(),
    _aiConfig.map { it.toContextSignature() }.distinctUntilChanged()
  ) { snapshot, isContextViewerOpen, cfgSig ->
    Triple(snapshot, isContextViewerOpen, cfgSig)
  }
    .scan(
      AiContextMemoState(
        lastConfig = _aiConfig.value.toContextSignature(),
        cachedKey = null,
        preview = ""
      )
    ) { prev, (snapshot, isContextViewerOpen, cfgSig) ->
      val cfgChanged = cfgSig != prev.lastConfig
      val todayIso = FinancialEngine.todayISO()
      val key = AiContextMemoKey(
        metrics = snapshot.metrics,
        accounts = snapshot.accounts,
        movements = snapshot.movements,
        obligations = snapshot.obligations,
        goals = snapshot.goals,
        wishlist = snapshot.wishlist,
        config = cfgSig,
        todayIso = todayIso
      )
      val shouldCompute = isContextViewerOpen || cfgChanged
      if (shouldCompute && key != prev.cachedKey) {
        val preview = BackupAndAiHelper.buildCopilotContext(
          question = "Vista previa de contexto financiero",
          priority = cfgSig.priority,
          metrics = snapshot.metrics,
          tokenMode = BackupAndAiHelper.AiTokenMode.fromKey(cfgSig.tokenSavingMode),
          contextMode = BackupAndAiHelper.AiContextMode.fromKey(cfgSig.contextMode),
          freeContextText = cfgSig.freeContextText,
          accounts = snapshot.accounts,
          movements = snapshot.movements,
          obligations = snapshot.obligations,
          goals = snapshot.goals,
          ctxIncludeAccountNames = cfgSig.ctxIncludeAccountNames,
          ctxIncludeBalances = cfgSig.ctxIncludeBalances,
          ctxIncludeMovements = cfgSig.ctxIncludeMovements,
          ctxMovementsLimit = cfgSig.ctxMovementsLimit,
          ctxIncludeObligations = cfgSig.ctxIncludeObligations,
          ctxIncludeGoals = cfgSig.ctxIncludeGoals,
          wishlist = snapshot.wishlist,
          generatedDateIso = todayIso,
          includeMetadataHeader = true
        )
        AiContextMemoState(
          lastConfig = cfgSig,
          cachedKey = key,
          preview = preview
        )
      } else if (cfgChanged) {
        prev.copy(lastConfig = cfgSig)
      } else {
        prev
      }
    }
    .map { it.preview }
    .distinctUntilChanged()
    .flowOn(Dispatchers.Default)

  val uiState: StateFlow<FlujoUiState> = combine(
    coreFinancialSnapshotFlow,
    _currentScreen,
    extraStateFlow,
    aiContextPreviewFlow
  ) { snapshot, screen, extra, aiContext ->
    FlujoUiState(
      accounts = snapshot.accounts,
      accountCategories = snapshot.categories,
      movements = snapshot.movements,
      obligations = snapshot.obligations,
      budgets = snapshot.budgets,
      goals = snapshot.goals,
      wishlist = snapshot.wishlist,
      wishlistStores = snapshot.wishlistStores,
      metrics = snapshot.metrics,
      advice = snapshot.advice,
      aiContextPreview = aiContext,
      currentScreen = screen,
      isDarkTheme = extra.dark,
      themeColor = extra.themeColor,
      customThemeColorHex = extra.customThemeColorHex,
      themeMode = extra.themeMode,
      showTelemetryBar = extra.showTelemetryBar,
      showCurrencyBar = extra.showCurrencyBar,
      visibleBannerCurrencies = extra.visibleBannerCurrencies,
      hideAmountsOnHome = extra.hideAmountsOnHome,
      defaultReminderDaysBefore = extra.defaultReminderDaysBefore,
      defaultReminderHour = extra.defaultReminderHour,
      requireBatteryNotLowForNotifications = extra.requireBatteryNotLow,
      allowOverdraft = extra.allowOverdraft,
      securitySettings = extra.securitySettings,
      pendingBackupPreview = extra.pendingBackupPreview,
      isDbLoading = false,
      toastMessage = extra.toast,
      errorMessage = extra.errorMessage,
      exchangeRates = extra.rates,
      currencyHistory = extra.currencyHistory,
      aiConfig = extra.aiConfig,
      copilotMessages = extra.copilotMessages,
      copilotSessions = extra.copilotSessions,
      copilotSessionMessageCounts = extra.copilotSessionMessageCounts,
      activeCopilotSessionId = extra.activeCopilotSessionId,
      isCopilotLoading = extra.isCopilotLoading,
      notificationLogs = extra.notificationLogs,
      unreadNotificationsCount = extra.unreadNotificationsCount,
      quickAddNotificationEnabled = extra.quickAddNotificationEnabled,
      quickAddDefaults = extra.quickAddDefaults,
      widgetSkin = extra.widgetSkin,
      customWidgetTheme = extra.customWidgetTheme,
      appLogDebugEnabled = extra.appLogDebugEnabled,
      autoBackupEnabled = extra.autoBackupSettings.enabled,
      autoBackupFrequency = extra.autoBackupSettings.frequency,
      autoBackupDestinationLabel = AutoBackupManager.destinationDisplayLabel(appContext),
      autoBackupHasCustomFolder = !extra.autoBackupSettings.treeUri.isNullOrBlank(),
      autoBackupLastStatus = extra.autoBackupSettings.lastStatusMessage,
      lastMovementAccountId = extra.lastMovementAccountId
    )
  }
    .conflate()
    .flowOn(Dispatchers.Default)
    .stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = FlujoUiState(
        isDbLoading = true,
        isDarkTheme = _isDarkTheme.value,
        themeColor = _themeColor.value,
        customThemeColorHex = _customThemeColorHex.value,
        themeMode = _themeMode.value,
        showTelemetryBar = _showTelemetryBar.value,
        showCurrencyBar = _showCurrencyBar.value,
        visibleBannerCurrencies = _visibleBannerCurrencies.value,
        hideAmountsOnHome = _hideAmountsOnHome.value,
        defaultReminderDaysBefore = _defaultReminderDaysBefore.value,
        defaultReminderHour = _defaultReminderHour.value,
        requireBatteryNotLowForNotifications = _requireBatteryNotLow.value,
        allowOverdraft = _allowOverdraft.value,
        securitySettings = _securitySettings.value,
        exchangeRates = _exchangeRates.value,
        currencyHistory = _currencyHistory.value,
        aiConfig = _aiConfig.value,
        copilotMessages = _copilotMessages.value,
        quickAddNotificationEnabled = _quickAddNotificationEnabled.value,
        quickAddDefaults = _quickAddDefaults.value,
        widgetSkin = _widgetSkin.value,
        customWidgetTheme = _customWidgetTheme.value,
        appLogDebugEnabled = _appLogDebugEnabled.value,
        autoBackupEnabled = _autoBackupSettings.value.enabled,
        autoBackupFrequency = _autoBackupSettings.value.frequency,
        autoBackupDestinationLabel = AutoBackupManager.destinationDisplayLabel(appContext),
        autoBackupHasCustomFolder = !_autoBackupSettings.value.treeUri.isNullOrBlank(),
        autoBackupLastStatus = _autoBackupSettings.value.lastStatusMessage,
        lastMovementAccountId = _lastMovementAccountId.value
      )
    )

  private data class DbPartial(
    val accounts: List<AccountEntity>,
    val categories: List<AccountCategoryEntity>,
    val movements: List<MovementEntity>,
    val obligations: List<ObligationEntity>,
    val budgets: List<BudgetEntity>
  )

  private data class CoreFinancialSnapshot(
    val accounts: List<AccountEntity>,
    val categories: List<AccountCategoryEntity>,
    val movements: List<MovementEntity>,
    val obligations: List<ObligationEntity>,
    val budgets: List<BudgetEntity>,
    val goals: List<GoalEntity>,
    val wishlist: List<WishlistEntity>,
    val wishlistStores: List<String> = emptyList(),
    val metrics: FinancialMetrics,
    val advice: List<AdviceItem>
  )

  private data class UiThemeBundle(
    val dark: Boolean,
    val themeColor: String,
    val customThemeColorHex: String?,
    val themeMode: String
  )

  private data class TopBarPrefsPartial(
    val showTelemetryBar: Boolean,
    val showCurrencyBar: Boolean,
    val hideAmountsOnHome: Boolean,
    val visibleBannerCurrencies: Set<String>
  )

  private data class UiPrefsBundle(
    val dark: Boolean,
    val themeColor: String,
    val customThemeColorHex: String?,
    val themeMode: String,
    val showTelemetryBar: Boolean,
    val showCurrencyBar: Boolean,
    val visibleBannerCurrencies: Set<String>,
    val hideAmountsOnHome: Boolean,
    val defaultReminderDaysBefore: Int,
    val defaultReminderHour: Int,
    val requireBatteryNotLow: Boolean,
    val allowOverdraft: Boolean,
    val securitySettings: SecuritySettingsState,
    val pendingBackupPreview: BackupPreviewSummary?
  )

  private data class Ronda4Bundle(
    val notificationLogs: List<NotificationLogEntity>,
    val unreadNotificationsCount: Int,
    val quickAddNotificationEnabled: Boolean,
    val quickAddDefaults: QuickAddDefaults,
    val widgetSkin: WidgetSkin,
    val customWidgetTheme: WidgetCustomThemeColors,
    val appLogDebugEnabled: Boolean,
    val autoBackupSettings: AutoBackupSettingsSnapshot,
    val lastMovementAccountId: String?
  )

  private data class CopilotUiBundle(
    val messages: List<CopilotChatMessage>,
    val isLoading: Boolean,
    val sessions: List<CopilotSessionEntity>,
    val sessionMessageCounts: Map<String, Int>,
    val activeSessionId: String?
  )

  private data class ExtraUiBundle(
    val dark: Boolean,
    val themeColor: String,
    val customThemeColorHex: String?,
    val themeMode: String,
    val showTelemetryBar: Boolean,
    val showCurrencyBar: Boolean,
    val visibleBannerCurrencies: Set<String>,
    val hideAmountsOnHome: Boolean,
    val defaultReminderDaysBefore: Int,
    val defaultReminderHour: Int,
    val requireBatteryNotLow: Boolean,
    val allowOverdraft: Boolean,
    val securitySettings: SecuritySettingsState,
    val pendingBackupPreview: BackupPreviewSummary?,
    val toast: String?,
    val errorMessage: String?,
    val rates: ExchangeRatesState,
    val currencyHistory: CurrencyHistoryState,
    val aiConfig: AiConfigState,
    val copilotMessages: List<CopilotChatMessage>,
    val copilotSessions: List<CopilotSessionEntity>,
    val copilotSessionMessageCounts: Map<String, Int>,
    val activeCopilotSessionId: String?,
    val isCopilotLoading: Boolean,
    val notificationLogs: List<NotificationLogEntity>,
    val unreadNotificationsCount: Int,
    val quickAddNotificationEnabled: Boolean,
    val quickAddDefaults: QuickAddDefaults,
    val widgetSkin: WidgetSkin,
    val customWidgetTheme: WidgetCustomThemeColors,
    val appLogDebugEnabled: Boolean,
    val autoBackupSettings: AutoBackupSettingsSnapshot,
    val lastMovementAccountId: String?
  )

  init {
    AppLogger.initialize(appContext)
    AppLogger.i("MainViewModel", "ViewModel financiero iniciado")
    PreMigrationBackupManager.lastMigrationError?.let { err ->
      AppLogger.w("Migration", "Detectado error previo en migración: $err")
      showToast("Error en migración de base de datos. Tus datos están respaldados en el almacenamiento interno.")
    }
    viewModelScope.launch(Dispatchers.IO) {
      runCatching { dao.reconcilePendingNonCreditObligationsTransaction() }
        .onFailure { AppLogger.w("LoanSync", "Error en reconciliación inicial de préstamos", it) }
      runCatching { restoreInitialCopilotSessionSync() }
        .onFailure { AppLogger.w("AiCopilot", "Error al restaurar sesión activa del Copiloto", it) }
      NotificationLogTracker.refreshMissedStatuses(appContext)
      QuickAddNotificationManager.refreshIfEnabled(appContext)
      runCatching { AutoBackupManager.syncScheduleFromPreferences(appContext) }
        .onFailure { AppLogger.w("AutoBackup", "Error al sincronizar programación inicial de respaldo", it) }
    }
    // Fase 3 (Sección 5.3.3 — E-08): No disparar llamadas de red de divisas en `init`.
    // Se cargan bajo demanda al abrir `CURRENCY_HISTORY` o `WISHLIST` (o pull-to-refresh).
  }

  private suspend fun restoreInitialCopilotSessionSync() {
    if (_activeCopilotSessionId.value != null || _copilotMessages.value.size > 1) return
    val savedId = prefs.getString(PREF_ACTIVE_COPILOT_SESSION_ID, null)?.takeIf { it.isNotBlank() }
    val targetSession = savedId?.let { dao.getCopilotSessionById(it) }
      ?: dao.getAllCopilotSessionsList().firstOrNull()
    if (targetSession == null) {
      if (savedId != null) {
        prefs.edit().remove(PREF_ACTIVE_COPILOT_SESSION_ID).apply()
      }
      return
    }
    val stored = dao.getCopilotMessagesForSessionList(targetSession.id)
    if (_activeCopilotSessionId.value != null || _copilotMessages.value.size > 1) return
    prefs.edit().putString(PREF_ACTIVE_COPILOT_SESSION_ID, targetSession.id).apply()
    _activeCopilotSessionId.value = targetSession.id
    _copilotMessages.value = if (stored.isEmpty()) {
      listOf(
        CopilotChatMessage(
          role = "assistant",
          text = "Conversación lista. Escribe tu pregunta para continuar."
        )
      )
    } else {
      stored.map { e ->
        CopilotChatMessage(
          id = e.id,
          role = e.role,
          text = e.text,
          timestamp = e.timestamp,
          hasImage = e.hasImage,
          imageCaption = e.imageCaption,
          estimatedTokens = e.estimatedTokens
        )
      }
    }
  }

  fun navigateTo(screen: AppScreen) {
    val previous = _currentScreen.value
    _currentScreen.value = screen
    if (previous != screen) {
      AppLogger.i("Nav", "screen=${screen.name} from=${previous.name}")
    } else {
      AppLogger.d("Nav", "screen_reselect=${screen.name}")
    }
    if (screen == AppScreen.ACCOUNTS) {
      viewModelScope.launch(Dispatchers.IO) {
        runCatching { dao.reconcilePendingNonCreditObligationsTransaction() }
          .onFailure { AppLogger.w("LoanSync", "Error al reconciliar préstamos al abrir Cuentas", it) }
      }
    } else if (screen == AppScreen.NOTIFICATIONS) {
      markNotificationsBellOpened()
    } else if (screen == AppScreen.CURRENCY_HISTORY || screen == AppScreen.WISHLIST) {
      ensureExchangeRatesLoadedOnDemand()
    }
  }

  fun markNotificationsBellOpened() {
    val now = System.currentTimeMillis()
    _lastBellOpenedMs.value = now
    prefs.edit().putLong(PREF_LAST_BELL_OPENED_MS, now).apply()
    viewModelScope.launch(Dispatchers.IO) {
      NotificationLogTracker.refreshMissedStatuses(appContext)
    }
  }

  fun markNotificationRead(logId: String) {
    if (logId.isBlank()) return
    viewModelScope.launch(Dispatchers.IO) {
      dao.markNotificationLogRead(logId)
    }
  }

  fun markAllSentNotificationsRead() {
    markNotificationsBellOpened()
    viewModelScope.launch(Dispatchers.IO) {
      dao.markAllSentNotificationsRead()
    }
    showToast("Notificaciones marcadas como leídas")
  }

  fun setQuickAddNotificationEnabled(enabled: Boolean) {
    _quickAddNotificationEnabled.value = enabled
    if (enabled) {
      viewModelScope.launch(Dispatchers.IO) {
        val accounts = runCatching { dao.getAllAccountsList() }.getOrDefault(emptyList())
        val (updatedDefaults, assignedAccount) =
          QuickAddNotificationManager.ensureInitialDefaultsIfMissing(appContext, accounts)
        _quickAddDefaults.value = updatedDefaults
        val postedOrOk = QuickAddNotificationManager.setEnabled(appContext, true, showBlockedToast = true)
        AppLogger.i(
          "QuickAddNotif",
          "Acceso rápido en notificaciones activado (publicado=$postedOrOk, predeterminada=${assignedAccount?.name ?: "existente"})"
        )
        if (postedOrOk) {
          QuickAddNotificationManager.buildAndPublish(appContext)
          if (assignedAccount != null) {
            showToast("Acceso rápido activado. Cuenta predeterminada: ${assignedAccount.name}")
          } else {
            showToast("Acceso rápido en notificaciones activado")
          }
        }
      }
    } else {
      QuickAddNotificationManager.setEnabled(appContext, false, showBlockedToast = false)
      AppLogger.i("QuickAddNotif", "Acceso rápido en notificaciones desactivado")
      showToast("Acceso rápido en notificaciones desactivado")
    }
  }

  fun setQuickAddExpenseAccount(accountId: String) {
    QuickAddNotificationManager.setDefaultExpenseAccount(appContext, accountId)
    _quickAddDefaults.value = QuickAddNotificationManager.getDefaults(appContext)
    QuickAddNotificationManager.refreshIfEnabled(appContext)
    showToast("Cuenta predeterminada para gastos actualizada")
  }

  fun setQuickAddIncomeAccount(accountId: String) {
    QuickAddNotificationManager.setDefaultIncomeAccount(appContext, accountId)
    _quickAddDefaults.value = QuickAddNotificationManager.getDefaults(appContext)
    QuickAddNotificationManager.refreshIfEnabled(appContext)
    showToast("Cuenta predeterminada para ingresos actualizada")
  }

  fun setQuickAddTransferPair(fromAccountId: String, toAccountId: String) {
    QuickAddNotificationManager.setDefaultTransferPair(appContext, fromAccountId, toAccountId)
    _quickAddDefaults.value = QuickAddNotificationManager.getDefaults(appContext)
    QuickAddNotificationManager.refreshIfEnabled(appContext)
    if (fromAccountId.isBlank() || toAccountId.isBlank() || fromAccountId == toAccountId) {
      showToast("Transferencia desde notificación abrirá el selector flotante")
    } else {
      showToast("Par predeterminado de transferencia actualizado")
    }
  }

  fun setWidgetSkin(skin: WidgetSkin) {
    WidgetPreferences.setSkin(appContext, skin)
    _widgetSkin.value = skin
    FlujoQuickWidgetProvider.refreshAllWidgets(appContext)
    AppLogger.i("WidgetSkin", "Tema de widgets cambiado a ${skin.key}")
    showToast("Tema de widgets actualizado: ${skin.displayName}")
  }

  fun setCustomWidgetThemePart(part: WidgetThemePart, rawHex: String) {
    val saved = WidgetPreferences.setCustomPartColor(appContext, part, rawHex)
    if (!saved) {
      showToast("Código hexadecimal inválido. Usa el formato #RRGGBB.")
      return
    }
    _customWidgetTheme.value = WidgetPreferences.getCustomThemeColors(appContext)
    _widgetSkin.value = WidgetSkin.CUSTOM
    FlujoQuickWidgetProvider.refreshAllWidgets(appContext)
    AppLogger.i("WidgetSkin", "Parte personalizada de widget actualizada: ${part.key}")
    showToast("Color de widget actualizado: ${part.displayName}")
  }

  fun resetCustomWidgetTheme() {
    val defaults = WidgetPreferences.resetCustomThemeColors(appContext)
    _customWidgetTheme.value = defaults
    FlujoQuickWidgetProvider.refreshAllWidgets(appContext)
    AppLogger.i("WidgetSkin", "Colores personalizados de widgets restablecidos")
    showToast("Colores personalizados de widgets restablecidos")
  }

  fun setAppLogDebugEnabled(enabled: Boolean) {
    AppLogger.setDetailedDebugEnabled(appContext, enabled)
    _appLogDebugEnabled.value = enabled
    showToast(
      if (enabled) "Registro detallado (DEBUG) activado"
      else "Registro detallado (DEBUG) desactivado"
    )
  }

  fun ensureExchangeRatesLoadedOnDemand() {
    val lastFetchMs = prefs.getLong("rate_updated_epoch_ms", 0L)
    val nowMs = System.currentTimeMillis()
    // Cache de 60 minutos para evitar llamadas innecesarias
    if (!_exchangeRates.value.isLive && (nowMs - lastFetchMs > 60 * 60 * 1000L)) {
      refreshExchangeRates(silent = true)
    }
    if (_currentScreen.value == AppScreen.CURRENCY_HISTORY && _currencyHistory.value.points.isEmpty()) {
      fetchCurrencyHistory(_currencyHistory.value.currency, _currencyHistory.value.period)
    }
  }

  fun toggleTheme() {
    val nextMode = if (_themeMode.value == "light") "m3dark" else "light"
    setThemeMode(nextMode)
  }

  fun setThemeColor(colorKey: String) {
    val clean = FinancialEnums.sanitizeThemeColor(colorKey)
    val resolved = if (
      clean == com.example.ui.theme.M3ThemePalettes.CUSTOM_THEME_COLOR_KEY &&
      _customThemeColorHex.value == null
    ) {
      com.example.ui.theme.M3ThemePalettes.DEFAULT_THEME_COLOR_KEY
    } else {
      clean
    }
    _themeColor.value = resolved
    prefs.edit().putString("theme_color", resolved).apply()
    credentialsRepo.setThemeColor(resolved)
  }

  fun setCustomThemeColor(rawHex: String) {
    val cleanHex = FinancialEnums.sanitizeCustomThemeHex(rawHex)
    if (cleanHex == null) {
      setThemeColor(com.example.ui.theme.M3ThemePalettes.DEFAULT_THEME_COLOR_KEY)
      return
    }
    _customThemeColorHex.value = cleanHex
    _themeColor.value = com.example.ui.theme.M3ThemePalettes.CUSTOM_THEME_COLOR_KEY
    prefs.edit()
      .putString(PREF_THEME_COLOR_CUSTOM_HEX, cleanHex)
      .putString("theme_color", com.example.ui.theme.M3ThemePalettes.CUSTOM_THEME_COLOR_KEY)
      .apply()
    credentialsRepo.setCustomThemeColorHex(cleanHex)
    credentialsRepo.setThemeColor(com.example.ui.theme.M3ThemePalettes.CUSTOM_THEME_COLOR_KEY)
  }

  fun setThemeMode(modeKey: String) {
    val clean = FinancialEnums.sanitizeThemeMode(modeKey)
    _themeMode.value = clean
    val isDark = clean != "light"
    _isDarkTheme.value = isDark
    prefs.edit()
      .putString("theme_mode", clean)
      .putBoolean("dark_theme", isDark)
      .apply()
    credentialsRepo.setThemeMode(clean)
  }

  fun toggleTelemetryBar() {
    val next = !_showTelemetryBar.value
    _showTelemetryBar.value = next
    prefs.edit().putBoolean("show_telemetry_bar", next).apply()
  }

  fun toggleCurrencyBar() {
    val next = !_showCurrencyBar.value
    _showCurrencyBar.value = next
    prefs.edit().putBoolean("show_currency_bar", next).apply()
  }

  fun setBannerCurrencyVisible(currency: String, visible: Boolean) {
    val code = currency.trim().uppercase(Locale.US)
    if (code !in ExchangeRateRepository.BANNER_SUPPORTED_CURRENCIES) return
    val current = _visibleBannerCurrencies.value
    val next = if (visible) {
      ExchangeRateRepository.BANNER_SUPPORTED_CURRENCIES
        .filter { it in current || it == code }
        .toCollection(LinkedHashSet())
    } else {
      val remaining = ExchangeRateRepository.BANNER_SUPPORTED_CURRENCIES
        .filter { it in current && it != code }
      if (remaining.isEmpty()) {
        showToast("Debe quedar al menos una divisa visible en el banner")
        return
      }
      remaining.toCollection(LinkedHashSet())
    }
    _visibleBannerCurrencies.value = next
    ExchangeRateRepository.saveVisibleBannerCurrencies(appContext, next)
  }

  fun toggleBannerCurrency(currency: String) {
    val code = currency.trim().uppercase(Locale.US)
    setBannerCurrencyVisible(code, code !in _visibleBannerCurrencies.value)
  }

  fun setHideAmountsOnHome(enabled: Boolean) {
    _hideAmountsOnHome.value = enabled
    prefs.edit().putBoolean(PREF_HIDE_AMOUNTS_ON_HOME, enabled).commit()
    FlujoQuickWidgetProvider.refreshAllWidgets(appContext)
  }

  fun toggleHideAmountsOnHome() {
    setHideAmountsOnHome(!_hideAmountsOnHome.value)
  }

  fun setAutoBackupEnabled(enabled: Boolean) {
    val currentFreq = _autoBackupSettings.value.frequency
    val updated = AutoBackupManager.saveSettingsAndSync(
      context = appContext,
      enabled = enabled,
      frequency = if (enabled) currentFreq else AutoBackupFrequency.OFF
    )
    _autoBackupSettings.value = updated
    val effective = AutoBackupManager.resolveEffectiveFrequency(updated.enabled, updated.frequency)
    showToast(
      if (effective == AutoBackupFrequency.OFF) {
        "Respaldo automático desactivado"
      } else {
        "Respaldo automático activado (${effective.label})"
      }
    )
  }

  fun setAutoBackupFrequency(frequency: AutoBackupFrequency) {
    val updated = AutoBackupManager.saveSettingsAndSync(
      context = appContext,
      enabled = frequency != AutoBackupFrequency.OFF,
      frequency = frequency
    )
    _autoBackupSettings.value = updated
    val effective = AutoBackupManager.resolveEffectiveFrequency(updated.enabled, updated.frequency)
    showToast(
      if (effective == AutoBackupFrequency.OFF) {
        "Respaldo automático desactivado"
      } else {
        "Frecuencia de respaldo automático: ${effective.label}"
      }
    )
  }

  fun setAutoBackupFolderTreeUri(uri: Uri?) {
    _autoBackupSettings.value = AutoBackupManager.setCustomFolderTreeUri(appContext, uri)
    showToast(
      if (uri == null) {
        "Carpeta predeterminada restaurada (${AutoBackupManager.destinationDisplayLabel(appContext)})"
      } else {
        "Carpeta de respaldo automático actualizada"
      }
    )
  }

  fun setRequireBatteryNotLow(enabled: Boolean) {
    _requireBatteryNotLow.value = enabled
    prefs.edit().putBoolean("work_requires_battery_not_low", enabled).apply()
    showToast(
      if (enabled) {
        "WorkManager: restricción setRequiresBatteryNotLow(true) activada"
      } else {
        "WorkManager: restricción de batería baja desactivada"
      }
    )
  }

  fun setAllowOverdraft(enabled: Boolean) {
    _allowOverdraft.value = enabled
    prefs.edit().putBoolean("allow_overdraft", enabled).apply()
    showToast(
      if (enabled) "Permitir sobregiro en cuentas líquidas activado"
      else "Protección contra sobregiro activada"
    )
  }

  // --- SECURITY & PRIVACY SETTINGS (FASE 1) ---

  fun setHideNotificationAmounts(enabled: Boolean) {
    ReminderNotificationWorker.setHideNotificationAmountsEnabled(appContext, enabled)
    _securitySettings.value = _securitySettings.value.copy(hideNotificationAmounts = enabled)
    QuickAddNotificationManager.refreshIfEnabled(appContext)
    showToast(
      if (enabled) "Montos ocultos en notificaciones (VISIBILITY_SECRET)"
      else "Montos visibles al desbloquear pantalla (VISIBILITY_PRIVATE)"
    )
  }

  fun setBiometricLockEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(PREF_BIOMETRIC_LOCK_ENABLED, enabled).apply()
    val hideRecents = if (enabled) true else prefs.getBoolean(PREF_HIDE_IN_RECENTS, !com.example.BuildConfig.DEBUG)
    if (enabled) {
      prefs.edit().putBoolean(PREF_HIDE_IN_RECENTS, true).apply()
    }
    _securitySettings.value = _securitySettings.value.copy(
      biometricLockEnabled = enabled,
      hideInRecentsEnabled = hideRecents
    )
    showToast(
      if (enabled) "Bloqueo biométrico y protección en multitarea activados"
      else "Bloqueo biométrico desactivado"
    )
  }

  fun setBiometricTimeoutMinutes(minutes: Int) {
    val safeMinutes = if (minutes in listOf(0, 1, 5, 15)) minutes else 0
    prefs.edit().putInt(PREF_BIOMETRIC_TIMEOUT_MINUTES, safeMinutes).apply()
    _securitySettings.value = _securitySettings.value.copy(biometricTimeoutMinutes = safeMinutes)
    val label = if (safeMinutes == 0) "Inmediato" else "$safeMinutes min"
    showToast("Tiempo de gracia biométrico: $label")
  }

  fun setHideInRecentsEnabled(enabled: Boolean) {
    val finalEnabled = if (_securitySettings.value.biometricLockEnabled) true else enabled
    prefs.edit().putBoolean(PREF_HIDE_IN_RECENTS, finalEnabled).apply()
    _securitySettings.value = _securitySettings.value.copy(hideInRecentsEnabled = finalEnabled)
    showToast(
      if (finalEnabled) "Ocultar pantalla en recientes (FLAG_SECURE) activado"
      else "Ocultar pantalla en recientes desactivado"
    )
  }

  fun dismissEnvironmentWarning() {
    _securitySettings.value = _securitySettings.value.copy(environmentWarning = null)
  }

  fun setLocalOnlyAiMode(enabled: Boolean) {
    credentialsRepo.setLocalOnlyAiMode(enabled)
    _aiConfig.value = loadAiConfigStateFromVault()
    showToast(
      if (enabled) "Modo local activado: ningún dato saldrá del dispositivo"
      else "Modo conectado a proveedor de IA habilitado"
    )
  }

  fun setLocalOnlyMode(enabled: Boolean) = setLocalOnlyAiMode(enabled)

  fun setProviderConsent(provider: String, accepted: Boolean) {
    credentialsRepo.setProviderConsent(provider, accepted)
    _aiConfig.value = loadAiConfigStateFromVault()
  }

  fun deleteProviderApiKey(provider: String) {
    credentialsRepo.deleteApiKey(provider)
    _aiConfig.value = loadAiConfigStateFromVault()
    showToast("Clave de $provider eliminada del almacén cifrado")
  }

  fun deleteAiProviderKey(provider: String) = deleteProviderApiKey(provider)

  fun clearAllAiApiKeys() {
    credentialsRepo.clearAllApiKeys()
    _aiConfig.value = loadAiConfigStateFromVault()
    showToast("Todas las claves de IA han sido eliminadas de forma segura")
  }

  fun clearAllAiKeys() = clearAllAiApiKeys()

  fun updateDefaultReminderConfig(daysBefore: Int, hour: Int, applyToAll: Boolean) {
    val safeDays = daysBefore.coerceIn(0, 14)
    val safeHour = hour.coerceIn(0, 23)
    _defaultReminderDaysBefore.value = safeDays
    _defaultReminderHour.value = safeHour
    prefs.edit()
      .putInt("default_reminder_days_before", safeDays)
      .putInt("default_reminder_hour", safeHour)
      .apply()
    if (applyToAll) {
      viewModelScope.launch {
        val currentObs = uiState.value.obligations
        withContext(Dispatchers.IO) {
          currentObs.forEach { ob ->
            dao.upsertObligation(
              ob.copy(
                reminderEnabled = true,
                reminderDaysBefore = safeDays,
                reminderHour = safeHour
              )
            )
          }
        }
        showToast("Aviso predeterminado aplicado a todos los pagos e ingresos (${safeDays}d antes • ${String.format(Locale.US, "%02d:00", safeHour)})")
      }
    } else {
      showToast("Preconfiguración guardada para nuevos registros")
    }
  }

  fun toggleObligationReminder(ob: ObligationEntity) {
    viewModelScope.launch {
      val updated = ob.copy(reminderEnabled = !ob.reminderEnabled)
      withContext(Dispatchers.IO) {
        dao.upsertObligation(updated)
      }
      showToast(if (updated.reminderEnabled) "Recordatorio activado para ${ob.title}" else "Recordatorio desactivado para ${ob.title}")
    }
  }

  fun updateObligationReminder(ob: ObligationEntity, enabled: Boolean, daysBefore: Int, hour: Int) {
    viewModelScope.launch {
      val updated = ob.copy(
        reminderEnabled = enabled,
        reminderDaysBefore = daysBefore.coerceIn(0, 14),
        reminderHour = hour.coerceIn(0, 23)
      )
      withContext(Dispatchers.IO) {
        dao.upsertObligation(updated)
      }
      showToast("Recordatorio actualizado para ${ob.title}")
    }
  }

  fun showToast(msg: String) {
    _toastMessage.value = msg
  }

  fun clearToast() {
    _toastMessage.value = null
  }

  fun showError(msg: String, retryAction: (() -> Unit)? = null) {
    lastFailedWriteAction = retryAction
    _errorMessage.value = msg
    _toastMessage.value = msg
  }

  fun clearError() {
    _errorMessage.value = null
  }

  fun retryLastFailedWrite() {
    val action = lastFailedWriteAction
    _errorMessage.value = null
    action?.invoke()
  }

  /**
   * Fase 3 (Sección 5.3.2 — E-07): Paginación y filtrado en SQLite con 50 registros por página.
   */
  suspend fun queryMovementsPageSql(
    searchQuery: String,
    typeFilter: String,
    accountFilter: String,
    categoryFilter: String,
    limit: Int = 50,
    offset: Int = 0
  ): Pair<List<MovementEntity>, Int> = withContext(Dispatchers.IO) {
    val q = searchQuery.trim()
    val page = dao.getMovementsFilteredPaged(
      searchQuery = q,
      typeFilter = typeFilter,
      accountFilter = accountFilter,
      categoryFilter = categoryFilter,
      limit = limit,
      offset = offset
    )
    val totalCount = dao.countMovementsFiltered(
      searchQuery = q,
      typeFilter = typeFilter,
      accountFilter = accountFilter,
      categoryFilter = categoryFilter
    )
    page to totalCount
  }

  /**
   * Pruebas para Fase 3 (Sección 5.3.5): Permite actualizar el estado de tipos de cambio en memoria
   * para verificar que `metricsComputationCount` no incrementa cuando cambian las divisas.
   */
  @androidx.annotation.VisibleForTesting
  internal fun updateExchangeRatesForTesting(rates: ExchangeRatesState) {
    _exchangeRates.value = rates
  }

  // --- LIVE CURRENCY MARKET (USD, JPY, EUR, HKD -> MXN) ---

  fun convertToMxn(amount: Double, currency: String): Double {
    val r = _exchangeRates.value
    return when (currency.trim().uppercase(Locale.US)) {
      "MXN" -> amount
      "USD" -> amount * r.usdToMxn
      "JPY" -> amount * r.jpyToMxn
      "EUR" -> amount * r.eurToMxn
      "HKD" -> amount * r.hkdToMxn
      else -> throw IllegalArgumentException("Moneda no soportada: $currency")
    }
  }

  fun refreshExchangeRates(silent: Boolean = false) {
    viewModelScope.launch {
      _exchangeRates.value = _exchangeRates.value.copy(isLoading = true)
      try {
        val fetched = withContext(Dispatchers.IO) {
          ExchangeRateRepository.fetchAndPersistLiveRates(appContext)
        }
        if (fetched != null) {
          _exchangeRates.value = ExchangeRatesState(
            usdToMxn = fetched.usdToMxn,
            jpyToMxn = fetched.jpyToMxn,
            eurToMxn = fetched.eurToMxn,
            hkdToMxn = fetched.hkdToMxn,
            lastUpdated = fetched.label,
            isLoading = false,
            isLive = fetched.isLive
          )
          FlujoQuickWidgetProvider.refreshAllWidgets(appContext)
          if (!silent) showToast("Tipos de cambio actualizados en vivo")
        } else {
          _exchangeRates.value = _exchangeRates.value.copy(isLoading = false, isLive = false)
          if (!silent) showToast("Usando tipos de cambio guardados (sin datos MXN en vivo)")
        }
      } catch (e: Exception) {
        AppLogger.w("ExchangeRates", "Error en refreshExchangeRates", e)
        _exchangeRates.value = _exchangeRates.value.copy(isLoading = false, isLive = false)
        if (!silent) showToast("Modo offline: usando tasas de respaldo")
      }
    }
  }

  fun fetchCurrencyHistory(currency: String, period: String) {
    val cleanCurr = currency.uppercase(Locale.US).takeIf { it in listOf("USD", "JPY", "EUR", "HKD") } ?: "USD"
    val cleanPeriod = period.uppercase(Locale.US).ifBlank { "1M" }
    viewModelScope.launch {
      _currencyHistory.value = _currencyHistory.value.copy(
        currency = cleanCurr,
        period = cleanPeriod,
        isLoading = true
      )
      val spotRate = when (cleanCurr) {
        "JPY" -> _exchangeRates.value.jpyToMxn
        "EUR" -> _exchangeRates.value.eurToMxn
        "HKD" -> _exchangeRates.value.hkdToMxn
        else -> _exchangeRates.value.usdToMxn
      }

      val fetched = withContext(Dispatchers.IO) {
        try {
          if (cleanPeriod == "1D") {
            null
          } else {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val endCal = Calendar.getInstance()
            val startCal = (endCal.clone() as Calendar).apply {
              when (cleanPeriod) {
                "5D" -> add(Calendar.DAY_OF_MONTH, -7)
                "1M" -> add(Calendar.MONTH, -1)
                "6M" -> add(Calendar.MONTH, -6)
                "1A" -> add(Calendar.YEAR, -1)
                "5A" -> add(Calendar.YEAR, -5)
                else -> add(Calendar.MONTH, -1)
              }
            }
            val startStr = sdf.format(startCal.time)
            val endStr = sdf.format(endCal.time)
            val url = "https://api.frankfurter.app/$startStr..$endStr?from=$cleanCurr&to=MXN"
            val req = Request.Builder().url(url).get().build()
            httpClient.newCall(req).execute().use { resp ->
              if (!resp.isSuccessful) return@use null
              val body = resp.body?.string() ?: return@use null
              val json = JSONObject(body)
              val ratesObj = json.optJSONObject("rates") ?: return@use null
              val keys = mutableListOf<String>()
              val iter = ratesObj.keys()
              while (iter.hasNext()) {
                keys.add(iter.next())
              }
              keys.sort()
              val rawPoints = keys.mapNotNull { dateKey ->
                val dayObj = ratesObj.optJSONObject(dateKey)
                val v = dayObj?.optDouble("MXN", Double.NaN) ?: Double.NaN
                if (!v.isNaN() && v > 0.0) {
                  CurrencyHistoryPoint(dateLabel = dateKey, rateToMxn = v)
                } else null
              }
              if (rawPoints.size >= 2) {
                if (rawPoints.size > 48) {
                  val step = max(1, rawPoints.size / 40)
                  rawPoints.filterIndexed { index, _ -> index % step == 0 || index == rawPoints.lastIndex }
                } else {
                  rawPoints
                }
              } else null
            }
          }
        } catch (_: Exception) {
          null
        }
      }

      val isSynthetic = fetched == null || cleanPeriod == "1D"
      val finalPoints = fetched ?: buildSyntheticSeries(cleanCurr, cleanPeriod, spotRate)
      _currencyHistory.value = CurrencyHistoryState(
        currency = cleanCurr,
        period = cleanPeriod,
        points = finalPoints,
        isLoading = false,
        sourceLabel = if (!isSynthetic) {
          "Datos internacionales en vivo (ECB FX)"
        } else {
          "Estimación — sin datos en vivo"
        },
        isSynthetic = isSynthetic
      )
    }
  }

  private fun buildSyntheticSeries(currency: String, period: String, spotRate: Double): List<CurrencyHistoryPoint> {
    val count = when (period) {
      "1D" -> 16
      "5D" -> 15
      "1M" -> 22
      "6M" -> 26
      "1A" -> 30
      "5A" -> 36
      else -> 22
    }
    val volatility = when (period) {
      "1D" -> 0.0045
      "5D" -> 0.011
      "1M" -> 0.022
      "6M" -> 0.048
      "1A" -> 0.075
      "5A" -> 0.14
      else -> 0.022
    }
    val seedOffset = when (currency) {
      "JPY" -> 1.7
      "HKD" -> 2.4
      "EUR" -> 3.1
      else -> 0.4
    }
    val list = ArrayList<CurrencyHistoryPoint>(count)
    val cal = Calendar.getInstance()
    val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val hourFmt = SimpleDateFormat("HH:mm", Locale.US)

    for (i in 0 until count) {
      val progress = i.toDouble() / (count - 1).coerceAtLeast(1)
      val wave1 = kotlin.math.sin((progress * 6.28318) + seedOffset)
      val wave2 = kotlin.math.cos((progress * 12.566) - seedOffset) * 0.45
      val drift = (progress - 1.0) * (volatility * 0.55)
      val factor = if (i == count - 1) 1.0 else (1.0 + drift + ((wave1 + wave2) * volatility * 0.35))
      val label = if (period == "1D") {
        val c = (cal.clone() as Calendar).apply {
          add(Calendar.MINUTE, -((count - 1 - i) * 45))
        }
        "Hoy ${hourFmt.format(c.time)}"
      } else {
        val stepDays = when (period) {
          "5D" -> 1
          "1M" -> 1
          "6M" -> 7
          "1A" -> 12
          "5A" -> 50
          else -> 1
        }
        val c = (cal.clone() as Calendar).apply {
          add(Calendar.DAY_OF_MONTH, -((count - 1 - i) * stepDays))
        }
        if (i == count - 1) "Hoy (En vivo)" else dateFmt.format(c.time)
      }
      list.add(CurrencyHistoryPoint(dateLabel = label, rateToMxn = spotRate * factor))
    }
    return list
  }

  // --- AUTOMATIC ACCOUNTING ENGINE (ATOMIC @TRANSACTION IN DISPATCHERS.IO) ---

  fun addMovement(
    date: String,
    type: String,
    amount: Double,
    accountId: String,
    toAccountId: String? = null,
    title: String,
    category: String,
    obligationId: String? = null,
    goalId: String? = null,
    receipt: String? = null,
    time: String? = MovementTimeFormatter.nowHHmm()
  ) {
    if (amount == 0.0 || accountId.isBlank()) return
    val resolvedTime = MovementTimeFormatter.sanitizeTimeOrNull(time) ?: MovementTimeFormatter.nowHHmm()
    viewModelScope.launch {
      try {
        val cleanMov = MovementEntity(
          id = FinancialEngine.uid(),
          date = date.ifBlank { FinancialEngine.todayISO() },
          type = type,
          amount = amount,
          accountId = accountId,
          toAccountId = toAccountId?.takeIf { it.isNotBlank() },
          title = title.ifBlank { FinancialEngine.movementTypeLabel(type) },
          category = category.ifBlank { "Otros gastos" },
          obligationId = obligationId,
          goalId = goalId,
          receipt = receipt,
          time = resolvedTime
        )
        withContext(Dispatchers.IO) {
          dao.addMovementTransaction(cleanMov, allowOverdraft = _allowOverdraft.value)
        }
        prefs.edit().putString(PREF_LAST_MOVEMENT_ACCOUNT_ID, accountId).apply()
        _lastMovementAccountId.value = accountId
        FlujoQuickWidgetProvider.refreshAllWidgets(appContext)
        AppLogger.d("Movements", "Movimiento guardado tipo=$type id=${cleanMov.id}")
        showToast("Movimiento registrado")
      } catch (e: AccountingValidationException) {
        AppLogger.w("Movements", "Validación contable al registrar movimiento: ${e.message}")
        showError(e.message ?: "No se pudo registrar el movimiento por validación contable.") {
          addMovement(date, type, amount, accountId, toAccountId, title, category, obligationId, goalId, receipt, resolvedTime)
        }
      } catch (e: Exception) {
        AppLogger.e("Movements", "Error inesperado al registrar movimiento", e)
        SecurityAuditLogger.recordEvent("MOVEMENT_ADD_ERROR", "Error inesperado al registrar movimiento: ${e.javaClass.simpleName}: ${e.message}")
        showError("Ocurrió un error inesperado al registrar el movimiento. Inténtalo de nuevo.") {
          addMovement(date, type, amount, accountId, toAccountId, title, category, obligationId, goalId, receipt, resolvedTime)
        }
      }
    }
  }

  fun updateMovement(
    movementId: String,
    date: String,
    type: String,
    amount: Double,
    accountId: String,
    toAccountId: String? = null,
    title: String,
    category: String,
    time: String? = null,
    updateTimeExplicitly: Boolean = false
  ) {
    if (movementId.isBlank() || amount == 0.0 || accountId.isBlank()) return
    viewModelScope.launch {
      try {
        val updatedMov = MovementEntity(
          id = movementId,
          date = date.ifBlank { FinancialEngine.todayISO() },
          type = type,
          amount = amount,
          accountId = accountId,
          toAccountId = toAccountId?.takeIf { it.isNotBlank() },
          title = title.ifBlank { FinancialEngine.movementTypeLabel(type) },
          category = category.ifBlank { "Otros gastos" }
        )
        val ok = withContext(Dispatchers.IO) {
          val prev = dao.getMovementById(movementId)
          val resolvedTime = if (updateTimeExplicitly) {
            MovementTimeFormatter.sanitizeTimeOrNull(time)
          } else {
            prev?.time
          }
          dao.updateMovementTransaction(
            oldId = movementId,
            updatedMov = updatedMov.copy(
              obligationId = prev?.obligationId,
              goalId = prev?.goalId,
              receipt = prev?.receipt,
              time = resolvedTime
            ),
            allowOverdraft = _allowOverdraft.value
          )
        }
        if (ok) {
          FlujoQuickWidgetProvider.refreshAllWidgets(appContext)
          showToast("Movimiento actualizado y saldos recalculados")
        }
      } catch (e: AccountingValidationException) {
        showError(e.message ?: "No se pudo actualizar el movimiento.") {
          updateMovement(movementId, date, type, amount, accountId, toAccountId, title, category, time, updateTimeExplicitly)
        }
      } catch (e: Exception) {
        SecurityAuditLogger.recordEvent("MOVEMENT_UPDATE_ERROR", "Error inesperado al actualizar movimiento: ${e.javaClass.simpleName}: ${e.message}")
        showError("Ocurrió un error inesperado al actualizar el movimiento.") {
          updateMovement(movementId, date, type, amount, accountId, toAccountId, title, category, time, updateTimeExplicitly)
        }
      }
    }
  }

  fun deleteMovement(id: String) {
    viewModelScope.launch {
      try {
        val deleted = withContext(Dispatchers.IO) {
          dao.deleteMovementTransaction(id)
        }
        if (deleted) {
          FlujoQuickWidgetProvider.refreshAllWidgets(appContext)
          showToast("Movimiento eliminado y saldo revertido")
        }
      } catch (e: Exception) {
        showError(e.message ?: "No se pudo eliminar el movimiento.") {
          deleteMovement(id)
        }
      }
    }
  }

  // --- ACCOUNTS & PER-ACCOUNT CATEGORY MANAGER ---

  fun saveAccount(
    account: AccountEntity,
    isNew: Boolean,
    autoSyncObligation: Boolean = false,
    obligationCategory: String = "",
    autoSyncCutoffReminder: Boolean = false
  ) {
    viewModelScope.launch {
      try {
        val aprVal = account.apr
        if (aprVal != null && (aprVal < 0.0 || aprVal > 200.0)) {
          showError("El CAT / tasa anual debe estar entre 0% y 200%.")
          return@launch
        }
        if (account.cutoffDay != null && account.cutoffDay !in 1..31) {
          showError("El día de corte debe estar entre 1 y 31.")
          return@launch
        }
        if (account.paymentDueDay != null && account.paymentDueDay !in 1..31) {
          showError("El día límite de pago debe estar entre 1 y 31.")
          return@launch
        }
        if (account.paymentDueDaysAfterCutoff != null && account.paymentDueDaysAfterCutoff !in 1..31) {
          showError("Los días después del corte deben estar entre 1 y 31.")
          return@launch
        }
        if (!account.endDate.isNullOrBlank() && !FinancialEngine.isValidIsoDate(account.endDate)) {
          showError("La fecha de fin del crédito debe tener formato válido YYYY-MM-DD.")
          return@launch
        }

        val isDebtSyncType = account.type in listOf("CREDIT", "LOAN", "DEPARTMENTAL_CREDIT")
        withContext(Dispatchers.IO) {
          dao.saveAccountWithCategoriesTransaction(
            account = account,
            isNew = isNew,
            defaultCategoriesProvider = FinancialEngine::generateDefaultCategories
          )

          val defaultCat = if (account.type == "DEPARTMENTAL_CREDIT") "Crédito departamental" else "Deudas / MSI"
          val chosenCat = obligationCategory.trim().ifBlank {
            val accCats = dao.getCategoriesForAccount(account.id)
            accCats.firstOrNull()?.name ?: defaultCat
          }
          val needsObligationsLookup = (autoSyncObligation && isDebtSyncType) ||
            (account.type == "CREDIT" && autoSyncCutoffReminder)
          val accountObligations = if (needsObligationsLookup) {
            dao.getObligationsForAccount(account.id)
          } else {
            emptyList()
          }
          val todayIso = FinancialEngine.todayISO()

          if (autoSyncObligation && isDebtSyncType) {
            if (account.type == "CREDIT") {
              val existingOb = accountObligations.firstOrNull {
                it.linkedAccountId == account.id &&
                  !it.done &&
                  !it.isCutoffNotice &&
                  it.totalInstallments == null &&
                  !it.title.trim().startsWith("Corte de tarjeta", ignoreCase = true)
              }
              val effectiveDueDay = FinancialEngine.effectiveCardPaymentDueDay(account, todayIso) ?: 5
              val initialManualAmountCents = existingOb?.amountCents
                ?: maxOf(0L, (account.monthlyPayment ?: 0.0).toCents())
              val syncedOb = ObligationEntity(
                id = existingOb?.id ?: FinancialEngine.uid(),
                title = existingOb?.title ?: "Pago tarjeta ${account.name}",
                type = "DEBT_INSTALLMENT",
                category = existingOb?.category?.takeIf { it.isNotBlank() } ?: chosenCat,
                amountCents = initialManualAmountCents,
                frequency = "MONTHLY",
                dayOfMonth = effectiveDueDay.coerceIn(1, 31),
                dueDate = account.endDate,
                totalInstallments = null,
                paidInstallments = null,
                done = false,
                paymentRestriction = existingOb?.paymentRestriction ?: "CASH_DEBIT_ONLY",
                linkedAccountId = account.id,
                lastPaidKey = existingOb?.lastPaidKey,
                reminderEnabled = existingOb?.reminderEnabled ?: true,
                reminderDaysBefore = existingOb?.reminderDaysBefore ?: _defaultReminderDaysBefore.value,
                reminderHour = existingOb?.reminderHour ?: _defaultReminderHour.value,
                isCutoffNotice = false
              )
              dao.upsertObligation(syncedOb)
            } else {
              val monthlyPaymentVal = account.monthlyPayment
              val monthlyAmtCents = if (monthlyPaymentVal != null && monthlyPaymentVal > 0.0) {
                monthlyPaymentVal.toCents()
              } else {
                maxOf(0L, account.balanceCents)
              }
              if (monthlyAmtCents > 0L) {
                val orig = account.totalOriginal ?: account.balance
                val progress = if (orig > 0.0 && monthlyAmtCents > 0L) {
                  FinancialEngine.remainingInstallments(
                    totalOriginal = orig,
                    currentBalance = account.balance,
                    monthlyPayment = monthlyAmtCents / 100.0
                  )
                } else null
                val totalInst = progress?.totalInstallments
                val paidInst = if (totalInst != null) (progress?.paidInstallments ?: 0) else null
                val existingOb = accountObligations.firstOrNull {
                  it.linkedAccountId == account.id && !it.done && !it.isCutoffNotice
                }
                val effectiveDueDay = account.paymentDueDay ?: 15
                val syncedOb = ObligationEntity(
                  id = existingOb?.id ?: FinancialEngine.uid(),
                  title = existingOb?.title ?: "Abono ${account.name}",
                  type = "DEBT_INSTALLMENT",
                  category = chosenCat,
                  amountCents = maxOf(0L, monthlyAmtCents),
                  frequency = "MONTHLY",
                  dayOfMonth = effectiveDueDay.coerceIn(1, 31),
                  dueDate = account.endDate,
                  totalInstallments = totalInst,
                  paidInstallments = paidInst,
                  done = false,
                  paymentRestriction = existingOb?.paymentRestriction ?: "CASH_DEBIT_ONLY",
                  linkedAccountId = account.id,
                  lastPaidKey = existingOb?.lastPaidKey,
                  reminderEnabled = existingOb?.reminderEnabled ?: true,
                  reminderDaysBefore = existingOb?.reminderDaysBefore ?: _defaultReminderDaysBefore.value,
                  reminderHour = existingOb?.reminderHour ?: _defaultReminderHour.value,
                  isCutoffNotice = false
                )
                dao.upsertObligation(syncedOb)
              }
            }
          }

          if (account.type == "CREDIT" && autoSyncCutoffReminder) {
            val existingCutoffOb = accountObligations.firstOrNull {
              it.linkedAccountId == account.id && !it.done && it.isCutoffNotice
            }
            val cutoffOb = ObligationEntity(
              id = existingCutoffOb?.id ?: FinancialEngine.uid(),
              title = "Corte de tarjeta: ${account.name}",
              type = "DEBT_INSTALLMENT",
              category = chosenCat,
              amountCents = 0L,
              frequency = "MONTHLY",
              dayOfMonth = (account.cutoffDay ?: 15).coerceIn(1, 31),
              dueDate = account.endDate,
              totalInstallments = null,
              paidInstallments = null,
              done = false,
              paymentRestriction = existingCutoffOb?.paymentRestriction ?: "CASH_DEBIT_ONLY",
              linkedAccountId = account.id,
              lastPaidKey = existingCutoffOb?.lastPaidKey,
              reminderEnabled = existingCutoffOb?.reminderEnabled ?: true,
              reminderDaysBefore = existingCutoffOb?.reminderDaysBefore ?: _defaultReminderDaysBefore.value,
              reminderHour = existingCutoffOb?.reminderHour ?: _defaultReminderHour.value,
              isCutoffNotice = true
            )
            dao.upsertObligation(cutoffOb)
          }
        }
        FlujoQuickWidgetProvider.refreshAllWidgets(appContext)
        if ((autoSyncObligation || autoSyncCutoffReminder) && isDebtSyncType) {
          showToast("Cuenta y recordatorios en Pagos Programados sincronizados")
        } else if (isNew) {
          showToast("Cuenta creada con sus categorías")
        } else {
          showToast("Cuenta actualizada")
        }
      } catch (e: Exception) {
        AppLogger.e("Accounts", "Error al guardar cuenta ${account.id}", e)
        showError(e.message ?: "Error al guardar la cuenta.")
      }
    }
  }

  /**
   * Ronda 5A — Consulta directa de movimientos de una cuenta específica vía Room DAO
   * para el historial por tarjeta con filtro de mes/año en AccountsScreen.
   */
  suspend fun getMovementsForAccount(accountId: String): List<MovementEntity> =
    withContext(Dispatchers.IO) {
      try {
        dao.getMovementsForAccount(accountId)
      } catch (e: Exception) {
        AppLogger.e("Accounts", "Error al cargar movimientos de la cuenta $accountId", e)
        emptyList()
      }
    }

  fun addAccountCategory(accountId: String, name: String, type: String, icon: String) {
    if (name.isBlank()) return
    viewModelScope.launch {
      try {
        withContext(Dispatchers.IO) {
          dao.upsertCategory(
            AccountCategoryEntity(
              id = FinancialEngine.uid(),
              accountId = accountId,
              name = name.trim(),
              type = type,
              icon = icon
            )
          )
        }
        showToast("Categoría agregada")
      } catch (e: Exception) {
        showError(e.message ?: "Error al agregar categoría.")
      }
    }
  }

  fun updateAccountCategory(cat: AccountCategoryEntity, newName: String, newIcon: String, newType: String = cat.type) {
    if (newName.isBlank()) return
    viewModelScope.launch {
      try {
        withContext(Dispatchers.IO) {
          dao.upsertCategory(cat.copy(name = newName.trim(), icon = newIcon, type = newType))
        }
        showToast("Categoría actualizada")
      } catch (e: Exception) {
        showError(e.message ?: "Error al actualizar categoría.")
      }
    }
  }

  fun moveCategoryToAccount(cat: AccountCategoryEntity, targetAccountId: String) {
    if (targetAccountId.isBlank() || targetAccountId == cat.accountId) return
    viewModelScope.launch {
      try {
        withContext(Dispatchers.IO) {
          dao.upsertCategory(cat.copy(accountId = targetAccountId))
        }
        showToast("Categoría movida de cuenta")
      } catch (e: Exception) {
        showError(e.message ?: "Error al mover categoría.")
      }
    }
  }

  fun copyCategoryToAccount(cat: AccountCategoryEntity, targetAccountId: String) {
    if (targetAccountId.isBlank()) return
    viewModelScope.launch {
      try {
        withContext(Dispatchers.IO) {
          dao.upsertCategory(
            AccountCategoryEntity(
              id = FinancialEngine.uid(),
              accountId = targetAccountId,
              name = cat.name,
              type = cat.type,
              icon = cat.icon
            )
          )
        }
        showToast("Categoría copiada a la cuenta seleccionada")
      } catch (e: Exception) {
        showError(e.message ?: "Error al copiar categoría.")
      }
    }
  }

  fun resetAccountCategoriesToDefault(account: AccountEntity) {
    viewModelScope.launch {
      try {
        withContext(Dispatchers.IO) {
          val defaults = FinancialEngine.generateDefaultCategories(account.id, account.type)
          dao.resetAccountCategoriesTransaction(account.id, defaults)
        }
        showToast("Categorías restauradas por defecto para ${account.name}")
      } catch (e: Exception) {
        showError(e.message ?: "Error al restaurar categorías.")
      }
    }
  }

  fun deleteAccountCategory(categoryId: String) {
    viewModelScope.launch {
      try {
        withContext(Dispatchers.IO) {
          dao.deleteCategoryById(categoryId)
        }
        showToast("Categoría eliminada")
      } catch (e: Exception) {
        showError(e.message ?: "Error al eliminar categoría.")
      }
    }
  }

  fun toggleAccountStatus(account: AccountEntity) {
    viewModelScope.launch {
      try {
        val nextStatus = if (account.status == "CANCELLED") "ACTIVE" else "CANCELLED"
        withContext(Dispatchers.IO) {
          dao.updateAccount(account.copy(status = nextStatus))
        }
        showToast(if (nextStatus == "CANCELLED") "Cuenta marcada como cancelada" else "Cuenta reactivada")
      } catch (e: Exception) {
        showError(e.message ?: "Error al cambiar estado de la cuenta.")
      }
    }
  }

  fun deleteAccount(accountId: String, transferToAccountId: String? = null) {
    viewModelScope.launch {
      try {
        withContext(Dispatchers.IO) {
          dao.deleteAccountWithCategoriesTransaction(accountId, transferToAccountId)
        }
        showToast("Cuenta eliminada")
      } catch (e: AccountingValidationException) {
        showError(e.message ?: "No se puede eliminar la cuenta mientras tenga saldo o movimientos sin reasignar.")
      } catch (e: Exception) {
        showError(e.message ?: "Error al eliminar la cuenta.")
      }
    }
  }

  fun payCard(
    fromAccountId: String,
    toDebtAccountId: String,
    amount: Double,
    date: String,
    category: String = ""
  ) {
    if (amount <= 0.0) return
    viewModelScope.launch {
      try {
        val resultMsg = withContext(Dispatchers.IO) {
          val debtAcc = dao.getAccountById(toDebtAccountId) ?: return@withContext null
          val normalizedDate = date.ifBlank { FinancialEngine.todayISO() }
          val res = dao.payNonCreditDebtTransaction(
            fromAccountId = fromAccountId,
            toDebtAccountId = toDebtAccountId,
            amountCents = amount.toCents(),
            paymentDateIso = normalizedDate,
            category = category,
            allowOverdraft = _allowOverdraft.value,
            paymentTimeHHmm = MovementTimeFormatter.nowHHmm()
          )
          AppLogger.i(
            "PayCard",
            "Abono deuda=${debtAcc.id} tipo=${debtAcc.type} mov=${res.movementId} ob=${res.linkedObligationId} cubierto=${res.markedPeriodCovered} clave=${res.coveredPeriodKey}"
          )
          when {
            debtAcc.type == "CREDIT" && res.markedPeriodCovered ->
              "Pago de tarjeta registrado y periodo cubierto"
            debtAcc.type == "CREDIT" ->
              "Pago de tarjeta registrado"
            res.markedPeriodCovered ->
              "Abono registrado y pago programado cubierto"
            else ->
              "Movimiento registrado"
          }
        }
        if (resultMsg != null) {
          FlujoQuickWidgetProvider.refreshAllWidgets(appContext)
          showToast(resultMsg)
        }
      } catch (e: AccountingValidationException) {
        AppLogger.w("PayCard", "Validación contable en abono a deuda", e)
        showError(e.message ?: "No se pudo registrar el abono.")
      } catch (e: Exception) {
        AppLogger.e("PayCard", "Error al registrar abono a deuda", e)
        showError(e.message ?: "Error al registrar el abono.")
      }
    }
  }

  fun adjustAccountBalance(account: AccountEntity, realBalance: Double) {
    val diff = realBalance - account.balance
    if (diff == 0.0) return
    viewModelScope.launch {
      try {
        val mov = MovementEntity(
          id = FinancialEngine.uid(),
          date = FinancialEngine.todayISO(),
          type = "ADJUST",
          amount = diff,
          accountId = account.id,
          title = "Ajuste conciliación (${account.name})",
          category = if (diff >= 0) "Otros ingresos" else "Otros gastos",
          time = MovementTimeFormatter.nowHHmm()
        )
        withContext(Dispatchers.IO) {
          dao.adjustAccountBalanceTransaction(account, realBalance, mov)
        }
        FlujoQuickWidgetProvider.refreshAllWidgets(appContext)
        showToast("Saldo conciliado a ${FinancialEngine.money(realBalance)}")
      } catch (e: Exception) {
        AppLogger.e("Accounts", "Error al conciliar saldo de cuenta ${account.id}", e)
        showError(e.message ?: "Error al conciliar el saldo.")
      }
    }
  }

  // --- OBLIGATIONS CRUD & CONFIRMATION ---

  fun saveObligation(obligation: ObligationEntity) {
    viewModelScope.launch {
      try {
        if (obligation.amount < 0.0) {
          showError("El monto del pago programado no puede ser negativo.")
          return@launch
        }
        if (obligation.dayOfMonth != null && obligation.dayOfMonth !in 1..31) {
          showError("El día del mes debe estar entre 1 y 31.")
          return@launch
        }
        if (!obligation.dueDate.isNullOrBlank() && !FinancialEngine.isValidIsoDate(obligation.dueDate)) {
          showError("La fecha de vencimiento debe tener formato válido YYYY-MM-DD.")
          return@launch
        }
        val preNormalized = if (obligation.frequency == "BIMONTHLY" && obligation.anchorMonth == null) {
          val anchor = FinancialEngine.parseIsoDateOrNull(obligation.dueDate)?.monthValue
            ?: FinancialEngine.todayLocalDate().monthValue
          obligation.copy(anchorMonth = anchor)
        } else {
          obligation
        }
        withContext(Dispatchers.IO) {
          dao.upsertObligation(preNormalized)
        }
        FlujoQuickWidgetProvider.refreshAllWidgets(appContext)
        showToast("Pago programado guardado")
      } catch (e: AccountingValidationException) {
        showError(e.message ?: "No se pudo guardar el pago programado.")
      } catch (e: Exception) {
        showError(e.message ?: "Error al guardar el pago programado.")
      }
    }
  }

  fun deleteObligation(id: String) {
    viewModelScope.launch {
      try {
        withContext(Dispatchers.IO) {
          dao.deleteObligationById(id)
        }
        showToast("Pago programado eliminado")
      } catch (e: Exception) {
        showError(e.message ?: "Error al eliminar el pago programado.")
      }
    }
  }

  fun confirmObligation(
    obligation: ObligationEntity,
    accountId: String,
    categoryOverride: String? = null,
    date: String = FinancialEngine.todayISO(),
    amountOverride: Double? = null
  ) {
    viewModelScope.launch {
      try {
        if (obligation.isCutoffNotice) {
          AppLogger.w("Obligations", "Intento bloqueado de confirmar aviso de corte id=${obligation.id}")
          showError("La fecha de corte es solo un aviso, no se puede confirmar ni pagar; el pago se confirma en la fecha de pago")
          return@launch
        }
        val effectiveAmount = amountOverride ?: obligation.amount
        if (effectiveAmount <= 0.0) {
          showError("Ingresa un monto mayor a $0 para confirmar el pago.")
          return@launch
        }
        val preLinkedAcc = obligation.linkedAccountId?.let { id ->
          uiState.value.accounts.firstOrNull { it.id == id }
        }
        if (FinancialEngine.isObligationPaidThisPeriod(obligation, date, preLinkedAcc)) {
          showToast("Este pago programado ya fue cubierto en este periodo.")
          return@launch
        }
        if (accountId.isBlank()) {
          showError("Debes seleccionar una cuenta para registrar el pago.")
          return@launch
        }

        val confirmedAccName = withContext(Dispatchers.IO) {
          val acc = dao.getAccountById(accountId)
            ?: throw AccountingValidationException("La cuenta seleccionada no existe")
          val isIncome = obligation.type == "INCOME"

          if (!isIncome && acc.isDebtType) {
            throw AccountingValidationException("No se puede pagar una obligación desde una cuenta de crédito/deuda (${acc.name}). Selecciona una cuenta líquida.")
          }

          val linkedDebtAcc = obligation.linkedAccountId?.let { dao.getAccountById(it) }
          if (linkedDebtAcc?.type == "CREDIT" && obligation.totalInstallments != null) {
            throw AccountingValidationException(
              "Las mensualidades de tarjetas de crédito son solo informativas y no se confirman por separado."
            )
          }
          if (obligation.type == "DEBT_INSTALLMENT" && (linkedDebtAcc == null || !linkedDebtAcc.isDebtType)) {
            throw AccountingValidationException("Esta obligación es una cuota de deuda: vincula primero la cuenta de deuda o crédito destino antes de confirmar el pago.")
          }

          val resolvedCat = (categoryOverride ?: obligation.category).trim().ifBlank { "Sin categoría" }

          val nextPaid = (obligation.paidInstallments ?: 0) + 1
          val isDone = (obligation.frequency == "ONCE") ||
            (obligation.totalInstallments != null && nextPaid >= obligation.totalInstallments)

          val confirmTime = MovementTimeFormatter.nowHHmm()
          val mov = if (!isIncome && (obligation.type == "DEBT_INSTALLMENT" || linkedDebtAcc?.isDebtType == true)) {
            val targetDebtAcc = linkedDebtAcc
              ?: throw AccountingValidationException("Selecciona o vincula la cuenta de deuda destino para registrar el abono.")
            if (!targetDebtAcc.isDebtType) {
              throw AccountingValidationException("La cuenta vinculada (${targetDebtAcc.name}) no es una cuenta de deuda.")
            }
            val movTitle = when {
              targetDebtAcc.type == "CREDIT" -> "Pago tarjeta ${targetDebtAcc.name}"
              obligation.totalInstallments != null -> "${obligation.title} ($nextPaid/${obligation.totalInstallments})"
              else -> "${obligation.title} (Abono cuota)"
            }
            MovementEntity(
              id = FinancialEngine.uid(),
              date = date,
              type = "CREDIT_PAYMENT",
              amount = effectiveAmount,
              accountId = acc.id,
              toAccountId = targetDebtAcc.id,
              title = movTitle,
              category = resolvedCat,
              obligationId = obligation.id,
              time = confirmTime
            )
          } else {
            val movType = if (isIncome) "INCOME" else "EXPENSE"
            MovementEntity(
              id = FinancialEngine.uid(),
              date = date,
              type = movType,
              amount = effectiveAmount,
              accountId = acc.id,
              title = obligation.title,
              category = resolvedCat,
              obligationId = obligation.id,
              time = confirmTime
            )
          }

          val resolvedPeriodKey = if (linkedDebtAcc?.type == "CREDIT" &&
            linkedDebtAcc.cutoffDay != null && linkedDebtAcc.cutoffDay in 1..31
          ) {
            FinancialEngine.creditPaymentPeriodKey(linkedDebtAcc, obligation, date)
          } else {
            val unpaidDueIso = FinancialEngine.nextUnpaidDueDateIso(obligation, date, linkedDebtAcc)
            val unpaidDueDate = FinancialEngine.parseIsoDateOrNull(unpaidDueIso)
            val payLocalDate = FinancialEngine.parseIsoDateOrNull(date) ?: FinancialEngine.todayLocalDate()
            if (unpaidDueDate != null && unpaidDueDate.isBefore(payLocalDate)) {
              FinancialEngine.periodKey(obligation, unpaidDueIso)
            } else {
              FinancialEngine.periodKeyForPayment(obligation, date, linkedDebtAcc?.cutoffDay)
            }
          }

          val updatedOb = obligation.copy(
            category = resolvedCat,
            paidInstallments = if (obligation.totalInstallments != null) nextPaid else obligation.paidInstallments,
            lastPaidKey = resolvedPeriodKey,
            done = isDone
          )

          dao.confirmObligationTransaction(mov, updatedOb, allowOverdraft = _allowOverdraft.value)
          acc.name
        }
        if (confirmedAccName != null) {
          FlujoQuickWidgetProvider.refreshAllWidgets(appContext)
          AppLogger.i("Obligations", "Obligación confirmada id=${obligation.id} cuenta=$confirmedAccName")
          showToast("Confirmado en $confirmedAccName")
        }
      } catch (e: AccountingValidationException) {
        AppLogger.w("Obligations", "Validación contable al confirmar obligación: ${e.message}")
        showError(e.message ?: "No se pudo confirmar el pago programado.")
      } catch (e: Exception) {
        AppLogger.e("Obligations", "Error al confirmar obligación id=${obligation.id}", e)
        showError(e.message ?: "Error al confirmar el pago programado.")
      }
    }
  }

  // --- BUDGETS CRUD ---

  fun saveBudget(category: String, monthlyLimit: Double) {
    viewModelScope.launch {
      try {
        if (monthlyLimit <= 0.0) {
          dao.deleteBudgetByCategory(category)
        } else {
          dao.upsertBudget(BudgetEntity(category = category, monthlyLimit = monthlyLimit))
        }
        showToast("Presupuesto actualizado")
      } catch (e: Exception) {
        showError(e.message ?: "Error al actualizar presupuesto.")
      }
    }
  }

  fun suggestBudgets(customBaseIncome: Double? = null) {
    viewModelScope.launch {
      try {
        val state = uiState.value
        val baseIncome = when {
          customBaseIncome != null && customBaseIncome > 0.0 -> customBaseIncome
          state.metrics.incM > 0.0 -> state.metrics.incM
          state.metrics.avgMonthlyIncome3M > 0.0 -> state.metrics.avgMonthlyIncome3M
          else -> 0.0
        }
        if (baseIncome <= 0.0) {
          showError("Registra primero un ingreso o ingresa tu ingreso mensual estimado para sugerir presupuestos.")
          return@launch
        }
        val suggestions = FinancialEngine.allocateSuggestedBudgets(baseIncome)
        dao.upsertBudgets(suggestions)
        showToast("Límites sugeridos aplicados (50/30/20 = 100%)")
      } catch (e: Exception) {
        showError(e.message ?: "Error al sugerir presupuestos.")
      }
    }
  }

  // --- GOALS CRUD ---

  fun saveGoal(goal: GoalEntity, sourceAccountId: String? = null) {
    viewModelScope.launch {
      try {
        if (goal.targetCents <= 0L) {
          showError("El monto objetivo de la meta debe ser mayor a $0.")
          return@launch
        }
        if (!FinancialEngine.isValidIsoDate(goal.deadline)) {
          showError("La fecha límite de la meta debe tener formato válido YYYY-MM-DD.")
          return@launch
        }
        withContext(Dispatchers.IO) {
          dao.saveGoalWithInitialDepositTransaction(
            goal = goal,
            sourceAccountId = sourceAccountId,
            allowOverdraft = _allowOverdraft.value,
            currentTimeHHmm = MovementTimeFormatter.nowHHmm()
          )
        }
        showToast("Meta guardada")
      } catch (e: AccountingValidationException) {
        showError(e.message ?: "No se pudo guardar la meta por validación contable.")
      } catch (e: Exception) {
        showError(e.message ?: "Error al guardar la meta.")
      }
    }
  }

  fun deleteGoal(
    id: String,
    returnToAccountId: String? = null,
    transferToGoalId: String? = null
  ) {
    viewModelScope.launch {
      try {
        withContext(Dispatchers.IO) {
          dao.deleteGoalSafeTransaction(
            goalId = id,
            returnToAccountId = returnToAccountId,
            transferToGoalId = transferToGoalId,
            currentTimeHHmm = MovementTimeFormatter.nowHHmm()
          )
        }
        showToast("Meta eliminada")
      } catch (e: AccountingValidationException) {
        showError(e.message ?: "No se puede eliminar una meta con saldo ahorrado sin devolverlo o transferirlo.")
      } catch (e: Exception) {
        showError(e.message ?: "Error al eliminar la meta.")
      }
    }
  }

  fun createEmergencyGoal(targetAmount: Double) {
    viewModelScope.launch {
      try {
        val sixMonthsLater = FinancialEngine.todayLocalDate().plusMonths(6)
        val deadlineIso = "%04d-%02d-28".format(Locale.US, sixMonthsLater.year, sixMonthsLater.monthValue)
        val goal = GoalEntity(
          id = FinancialEngine.uid(),
          name = "Fondo de emergencia (3 meses)",
          target = max(15000.0, targetAmount.roundToInt().toDouble()),
          saved = 0.0,
          deadline = deadlineIso
        )
        dao.upsertGoal(goal)
        showToast("Fondo de emergencia creado")
      } catch (e: Exception) {
        showError(e.message ?: "Error al crear el fondo de emergencia.")
      }
    }
  }

  fun depositToGoal(goal: GoalEntity, fromAccountId: String, amount: Double) {
    if (amount <= 0.0 || fromAccountId.isBlank()) return
    addMovement(
      date = FinancialEngine.todayISO(),
      type = "SAVING",
      amount = amount,
      accountId = fromAccountId,
      title = "Aporte a meta: ${goal.name}",
      category = "Ahorro",
      goalId = goal.id
    )
  }

  // --- WISHLIST & PREORDERS ---

  fun saveWishlistItem(item: WishlistEntity) {
    viewModelScope.launch {
      try {
        if (item.price < 0.0) {
          showError("El precio del deseo o preventa no puede ser negativo.")
          return@launch
        }
        val normalizedItem = withContext(Dispatchers.IO) {
          val existingStores = dao.getDistinctWishlistStoresList()
          val normalizedStore = WishlistStoreAutocomplete.normalizeStoreName(item.store, existingStores)
          val sanitized = item.copy(
            title = item.title.trim(),
            store = normalizedStore
          )
          dao.upsertWishlistItem(sanitized)
          sanitized
        }
        AppLogger.d("Wishlist", "Guardado registro ${normalizedItem.id} en tienda='${normalizedItem.store}'")
        showToast("Preventa / deseo guardado")
      } catch (e: Exception) {
        showError(e.message ?: "Error al guardar preventa / deseo.")
      }
    }
  }

  fun deleteWishlistItem(id: String) {
    viewModelScope.launch {
      try {
        dao.deleteWishlistById(id)
        showToast("Elemento eliminado")
      } catch (e: Exception) {
        showError(e.message ?: "Error al eliminar el elemento.")
      }
    }
  }

  fun acquireWishlistItem(item: WishlistEntity, fromAccountId: String?, finalMxnAmount: Double) {
    viewModelScope.launch {
      try {
        val updatedItem = item.copy(
          status = "ACQUIRED",
          finalPaidAmountMxnCents = if (finalMxnAmount > 0.0) finalMxnAmount.toCents() else item.finalPaidAmountMxnCents
        )
        val purchaseMov = if (!fromAccountId.isNullOrBlank() && finalMxnAmount > 0.0) {
          MovementEntity(
            id = FinancialEngine.uid(),
            date = FinancialEngine.todayISO(),
            type = "EXPENSE",
            amount = finalMxnAmount,
            accountId = fromAccountId,
            title = "Compra ${if (item.type == "PREORDER") "preorden" else "deseo"}: ${item.title}",
            category = "Compras",
            time = MovementTimeFormatter.nowHHmm()
          )
        } else {
          null
        }
        withContext(Dispatchers.IO) {
          dao.acquireWishlistItemTransaction(
            updatedItem = updatedItem,
            purchaseMovement = purchaseMov,
            allowOverdraft = _allowOverdraft.value
          )
        }
        showToast(if (purchaseMov != null) "Movimiento registrado" else "Marcado como comprado")
      } catch (e: AccountingValidationException) {
        showError(e.message ?: "No se pudo registrar la compra de la preventa.")
      } catch (e: Exception) {
        showError(e.message ?: "Error al adquirir el elemento.")
      }
    }
  }

  fun reopenWishlistItem(item: WishlistEntity) {
    viewModelScope.launch {
      try {
        withContext(Dispatchers.IO) {
          dao.upsertWishlistItem(item.copy(status = "PENDING"))
        }
        showToast("Marcado como pendiente")
      } catch (e: Exception) {
        showError(e.message ?: "Error al reabrir el elemento.")
      }
    }
  }

  fun openWishlistLinkImporter(
    defaultType: String = "PREORDER",
    prefillUrl: String? = null
  ) {
    val cleanType = if (defaultType == "WISHLIST") "WISHLIST" else "PREORDER"
    val today = FinancialEngine.todayISO()
    val existingText = _wishlistLinkImportState.value.rawUrlsText
    val initialText = when {
      !prefillUrl.isNullOrBlank() && _wishlistLinkImportState.value.isOpen && existingText.isNotBlank() ->
        if (existingText.contains(prefillUrl)) existingText else "$existingText\n$prefillUrl"
      !prefillUrl.isNullOrBlank() -> prefillUrl.trim()
      else -> ""
    }
    val savedFallbackMode = activeImportFallbackModePrefs().getFallbackMode()
    val savedAutoCapture = activeImportFallbackModePrefs().isAutoCaptureOnDetectEnabled()
    AppLogger.i(
      "WishlistImport",
      "dialog_open type=$cleanType fallback=$savedFallbackMode autoCapture=$savedAutoCapture prefill=${!prefillUrl.isNullOrBlank()}"
    )
    wishlistFetchJob?.cancel()
    wishlistFetchJob = null
    _wishlistLinkImportState.value = WishlistLinkImportUiState(
      isOpen = true,
      rawUrlsText = initialText,
      targetType = cleanType,
      defaultPreorderDate = today,
      fallbackMode = savedFallbackMode,
      autoCaptureOnDetect = savedAutoCapture
    )
  }

  fun openWishlistLinkImporterFromSharedText(sharedText: String?): Boolean {
    val firstUrl = WishlistLinkImporter.extractFirstSharedUrl(sharedText)
    if (firstUrl == null) {
      showToast("No se encontró ningún enlace http o https en el texto compartido.")
      return false
    }
    AppLogger.i("WishlistImport", "shared_intent url=${AppLogger.sanitizeUrlForLog(firstUrl)}")
    navigateTo(AppScreen.WISHLIST)
    openWishlistLinkImporter(defaultType = "PREORDER", prefillUrl = firstUrl)
    return true
  }

  fun closeWishlistLinkImporter() {
    AppLogger.i("WishlistImport", "dialog_close drafts=${_wishlistLinkImportState.value.drafts.size}")
    wishlistFetchJob?.cancel()
    wishlistFetchJob = null
    _wishlistLinkImportState.value = WishlistLinkImportUiState()
  }

  fun updateWishlistImportInputText(text: String) {
    _wishlistLinkImportState.update {
      it.copy(rawUrlsText = text, inputValidationError = null)
    }
  }

  fun updateWishlistImportTargetType(type: String) {
    val cleanType = if (type == "WISHLIST") "WISHLIST" else "PREORDER"
    _wishlistLinkImportState.update { st ->
      st.copy(
        targetType = cleanType,
        drafts = st.drafts.map { d -> d.copy(type = cleanType) }
      )
    }
  }

  fun updateWishlistImportPreorderDate(dateIso: String) {
    _wishlistLinkImportState.update { st ->
      st.copy(
        defaultPreorderDate = dateIso,
        drafts = st.drafts.map { d -> d.copy(preorderDate = dateIso) }
      )
    }
  }

  fun updateWishlistImportFallbackMode(mode: DirectFetchFallbackMode) {
    activeImportFallbackModePrefs().saveFallbackMode(mode)
    AppLogger.i("WishlistImport", "fallback_mode_changed mode=$mode")
    _wishlistLinkImportState.update { it.copy(fallbackMode = mode) }
  }

  fun updateWishlistImportAutoCapture(enabled: Boolean) {
    activeImportFallbackModePrefs().saveAutoCaptureOnDetectEnabled(enabled)
    AppLogger.i("WishlistImport", "auto_capture_changed enabled=$enabled")
    _wishlistLinkImportState.update { it.copy(autoCaptureOnDetect = enabled) }
  }

  fun cancelWishlistLinkFetch() {
    AppLogger.i("WishlistImport", "fetch_cancelled_by_user")
    wishlistFetchJob?.cancel()
    wishlistFetchJob = null
    _wishlistLinkImportState.update {
      it.copy(isFetching = false, currentProcessingUrl = "")
    }
    showToast("Lectura de enlaces cancelada")
  }

  fun syncWebViewCurrencyCookies(pageUrl: String, cookieHeader: String?) {
    if (cookieHeader.isNullOrBlank()) return
    if (StoreWebViewPolicy.normalizeInitialWebViewUrl(pageUrl) == null) return
    activeStoreCurrencyCookieJar().saveCurrencyCookiesFromWebViewHeader(pageUrl, cookieHeader)
  }

  fun startWishlistLinkFetch() {
    val snapshot = _wishlistLinkImportState.value
    val allUrls = WishlistLinkImporter.extractUrlsFromText(snapshot.rawUrlsText, maxUrls = WishlistLinkImporter.MAX_BATCH_URLS + 1)
    if (allUrls.isEmpty()) {
      _wishlistLinkImportState.update {
        it.copy(inputValidationError = "Pega al menos un enlace válido (http:// o https://).")
      }
      return
    }
    if (allUrls.size > WishlistLinkImporter.MAX_BATCH_URLS) {
      _wishlistLinkImportState.update {
        it.copy(inputValidationError = "Puedes leer máximo ${WishlistLinkImporter.MAX_BATCH_URLS} enlaces por lote.")
      }
      return
    }

    wishlistFetchJob?.cancel()
    wishlistFetchJob = viewModelScope.launch {
      _wishlistLinkImportState.update {
        it.copy(
          isFetching = true,
          progressCurrent = 0,
          progressTotal = allUrls.size,
          currentProcessingUrl = allUrls.first(),
          drafts = emptyList(),
          hasParsedBatch = false,
          inputValidationError = null,
          activeWebViewDraftId = null,
          pendingBrowserQueueDraftIds = emptyList(),
          nextQueuedDraftPromptId = null
        )
      }

      try {
        val (existingWishlist, existingStores) = withContext(Dispatchers.IO) {
          dao.getAllWishlistList() to WishlistStoreAutocomplete.canonicalDistinctStores(dao.getDistinctWishlistStoresList())
        }
        val delayMs = wishlistDelayMsBetweenSameDomainForTests ?: WishlistLinkImporter.SAME_DOMAIN_DELAY_MS
        val storePrefs = storeCurrencyPrefsForTests ?: defaultStoreCurrencyPrefs
        val currencyCookieJar = activeStoreCurrencyCookieJar()

        // Sincronizar de forma segura únicamente cookies permitidas de moneda desde el navegador integrado
        if (wishlistHtmlFetcherForTests == null) {
          runCatching {
            val cm = android.webkit.CookieManager.getInstance()
            allUrls.forEach { targetUrl ->
              if (StoreWebViewPolicy.normalizeInitialWebViewUrl(targetUrl) != null) {
                val rawHeader = cm.getCookie(targetUrl)
                if (!rawHeader.isNullOrBlank()) {
                  currencyCookieJar.saveCurrencyCookiesFromWebViewHeader(targetUrl, rawHeader)
                }
              }
            }
          }
        }

        val currentFallbackMode = _wishlistLinkImportState.value.fallbackMode
        val allowBrowserCapture = currentFallbackMode != DirectFetchFallbackMode.DIRECT_ONLY
        val batchStartMs = System.currentTimeMillis()
        AppLogger.i(
          "WishlistImport",
          "fetch_batch_begin urls=${allUrls.size} fallback=$currentFallbackMode first=${AppLogger.sanitizeUrlForLog(allUrls.first())}"
        )

        val parsedDrafts = WishlistLinkImporter.fetchAndParseBatch(
          urls = allUrls,
          defaultType = snapshot.targetType,
          defaultPreorderDate = snapshot.defaultPreorderDate,
          existingWishlist = existingWishlist,
          existingStores = existingStores,
          fetcher = wishlistHtmlFetcherForTests,
          delayMsBetweenSameDomain = delayMs,
          onProgress = { cur, tot, curUrl ->
            _wishlistLinkImportState.update {
              it.copy(progressCurrent = cur, progressTotal = tot, currentProcessingUrl = curUrl)
            }
          },
          storeCurrencyPrefs = storePrefs,
          cookieJar = currencyCookieJar,
          allowBrowserCaptureFallback = allowBrowserCapture
        )

        val queueIds = parsedDrafts
          .filter { d ->
            d.status == ImportDraftStatus.NEEDS_BROWSER_CAPTURE &&
              StoreWebViewPolicy.normalizeInitialWebViewUrl(d.finalUrl.ifBlank { d.originalUrl }) != null
          }
          .map { it.draftId }

        val autoOpenDraftId = if (currentFallbackMode == DirectFetchFallbackMode.AUTO_BROWSER) {
          queueIds.firstOrNull()
        } else {
          null
        }

        AppLogger.i(
          "WishlistImport",
          "fetch_batch_end ms=${System.currentTimeMillis() - batchStartMs} drafts=${parsedDrafts.size} browserQueue=${queueIds.size} autoOpenBrowser=${autoOpenDraftId != null}"
        )

        _wishlistLinkImportState.update {
          it.copy(
            isFetching = false,
            currentProcessingUrl = "",
            drafts = parsedDrafts,
            hasParsedBatch = true,
            pendingBrowserQueueDraftIds = queueIds,
            activeWebViewDraftId = autoOpenDraftId,
            nextQueuedDraftPromptId = null
          )
        }
      } catch (_: CancellationException) {
        _wishlistLinkImportState.update {
          it.copy(isFetching = false, currentProcessingUrl = "")
        }
      } catch (e: Exception) {
        AppLogger.e("WishlistImport", "Error inesperado leyendo lote de enlaces", e)
        _wishlistLinkImportState.update {
          it.copy(
            isFetching = false,
            currentProcessingUrl = "",
            inputValidationError = e.message ?: "No se pudieron leer los enlaces."
          )
        }
      }
    }
  }

  fun updateWishlistImportDraft(
    draftId: String,
    transform: (ImportedWishlistDraft) -> ImportedWishlistDraft
  ) {
    val existingWishlist = uiState.value.wishlist
    _wishlistLinkImportState.update { st ->
      val edited = st.drafts.map { draft ->
        if (draft.draftId == draftId) transform(draft) else draft
      }
      val deduplicated = WishlistLinkImporter.recomputeDuplicateFlags(edited, existingWishlist)
      st.copy(drafts = deduplicated)
    }
  }

  fun removeWishlistImportDraft(draftId: String) {
    val existingWishlist = uiState.value.wishlist
    _wishlistLinkImportState.update { st ->
      val remaining = st.drafts.filterNot { it.draftId == draftId }
      val deduplicated = WishlistLinkImporter.recomputeDuplicateFlags(remaining, existingWishlist)
      val remainingQueue = st.pendingBrowserQueueDraftIds.filterNot { it == draftId }
      st.copy(
        drafts = deduplicated,
        activeWebViewDraftId = st.activeWebViewDraftId?.takeIf { activeId -> activeId != draftId },
        pendingBrowserQueueDraftIds = remainingQueue,
        nextQueuedDraftPromptId = st.nextQueuedDraftPromptId
          ?.takeIf { it != draftId && remainingQueue.contains(it) }
          ?: remainingQueue.firstOrNull()?.takeIf { st.nextQueuedDraftPromptId == draftId }
      )
    }
  }

  fun getStoreCurrencyCookiesForUrl(rawUrl: String): List<Cookie> {
    return activeStoreCurrencyCookieJar().snapshotCurrencyCookiesForUrl(rawUrl)
  }

  fun resolveWebViewModeForDraft(pageUrl: String, draftCurrency: String?): StoreWebViewMode {
    val host = runCatching { java.net.URI(pageUrl.trim()).host }.getOrNull()
    val saved = host?.let { activeStoreWebViewModePrefs().getViewMode(it) }
    return StoreWebViewPolicy.resolveDefaultViewMode(
      pageUrl = pageUrl,
      draftCurrency = draftCurrency,
      savedMode = saved
    )
  }

  fun saveWebViewModeForUrl(pageUrl: String, mode: StoreWebViewMode) {
    val host = runCatching { java.net.URI(pageUrl.trim()).host }.getOrNull().orEmpty()
    if (host.isNotBlank()) {
      activeStoreWebViewModePrefs().saveViewMode(host, mode)
    }
  }

  fun forgetStoreCurrencyForUrl(pageUrl: String) {
    activeStoreCurrencyCookieJar().clearCurrencyCookiesForUrl(pageUrl)
    val hostKey = runCatching {
      java.net.URI(pageUrl.trim()).host?.lowercase(Locale.US)?.removePrefix("www.").orEmpty()
    }.getOrDefault("")
    if (hostKey.isNotBlank()) {
      (storeCurrencyPrefsForTests ?: defaultStoreCurrencyPrefs).clearPreferredJpyRule(hostKey)
    }
  }

  fun openWishlistDraftWebView(draftId: String) {
    val st = _wishlistLinkImportState.value
    val draft = st.drafts.firstOrNull { it.draftId == draftId } ?: return
    val normalized = StoreWebViewPolicy.normalizeInitialWebViewUrl(
      draft.finalUrl.ifBlank { draft.originalUrl }
    )
    if (normalized == null) {
      AppLogger.w("StoreWebView", "open_blocked_url url=${AppLogger.sanitizeUrlForLog(draft.originalUrl)}")
      showToast("Este enlace no permite abrirse en la vista segura de tienda.")
      return
    }
    AppLogger.i(
      "StoreWebView",
      "open_manual url=${AppLogger.sanitizeUrlForLog(normalized)} prevPhase=${draft.directFetchPhaseCode ?: "NONE"}"
    )
    _wishlistLinkImportState.update {
      it.copy(
        activeWebViewDraftId = draftId,
        nextQueuedDraftPromptId = null
      )
    }
  }

  fun startPendingBrowserCaptureQueue() {
    _wishlistLinkImportState.update { st ->
      val pendingIds = st.drafts
        .filter { d ->
          d.status == ImportDraftStatus.NEEDS_BROWSER_CAPTURE &&
            StoreWebViewPolicy.normalizeInitialWebViewUrl(d.finalUrl.ifBlank { d.originalUrl }) != null
        }
        .map { it.draftId }
      val firstId = pendingIds.firstOrNull()
      st.copy(
        pendingBrowserQueueDraftIds = pendingIds,
        activeWebViewDraftId = firstId,
        nextQueuedDraftPromptId = null
      )
    }
  }

  fun openNextQueuedBrowserDraft() {
    val st = _wishlistLinkImportState.value
    val targetId = st.nextQueuedDraftPromptId
      ?.takeIf { id -> st.drafts.any { it.draftId == id && StoreWebViewPolicy.normalizeInitialWebViewUrl(it.finalUrl.ifBlank { it.originalUrl }) != null } }
      ?: st.pendingBrowserQueueDraftIds.firstOrNull { id ->
        st.drafts.any { d ->
          d.draftId == id &&
            d.status == ImportDraftStatus.NEEDS_BROWSER_CAPTURE &&
            StoreWebViewPolicy.normalizeInitialWebViewUrl(d.finalUrl.ifBlank { d.originalUrl }) != null
        }
      }
      ?: return
    openWishlistDraftWebView(targetId)
  }

  fun skipQueuedBrowserDraft(draftIdToSkip: String? = null) {
    _wishlistLinkImportState.update { st ->
      val targetSkipId = draftIdToSkip
        ?: st.activeWebViewDraftId
        ?: st.nextQueuedDraftPromptId
        ?: st.pendingBrowserQueueDraftIds.firstOrNull()
      val remaining = st.pendingBrowserQueueDraftIds.filter { qId ->
        qId != targetSkipId && st.drafts.any { d ->
          d.draftId == qId && d.status == ImportDraftStatus.NEEDS_BROWSER_CAPTURE
        }
      }
      val wasOpenForSkipped = st.activeWebViewDraftId != null && st.activeWebViewDraftId == targetSkipId
      if (wasOpenForSkipped) {
        st.copy(
          pendingBrowserQueueDraftIds = remaining,
          activeWebViewDraftId = remaining.firstOrNull(),
          nextQueuedDraftPromptId = null
        )
      } else {
        st.copy(
          pendingBrowserQueueDraftIds = remaining,
          nextQueuedDraftPromptId = remaining.firstOrNull()
        )
      }
    }
  }

  fun cancelBrowserCaptureQueue() {
    _wishlistLinkImportState.update { st ->
      st.copy(
        activeWebViewDraftId = null,
        pendingBrowserQueueDraftIds = emptyList(),
        nextQueuedDraftPromptId = null
      )
    }
  }

  fun closeWishlistDraftWebView() {
    AppLogger.i("StoreWebView", "close_manual")
    _wishlistLinkImportState.update { st ->
      val closedId = st.activeWebViewDraftId
      val remainingQueue = st.pendingBrowserQueueDraftIds.filter { qId ->
        st.drafts.any { d ->
          d.draftId == qId && d.status == ImportDraftStatus.NEEDS_BROWSER_CAPTURE
        }
      }
      val nextPrompt = remainingQueue.firstOrNull { it != closedId }
      st.copy(
        activeWebViewDraftId = null,
        pendingBrowserQueueDraftIds = remainingQueue,
        nextQueuedDraftPromptId = nextPrompt
      )
    }
  }

  fun applyWebViewPageToDraft(
    draftId: String,
    pageUrl: String,
    rawHtml: String,
    cookieHeader: String?,
    extractedSnapshot: WebViewExtractedSnapshot? = null
  ) {
    val snapshot = _wishlistLinkImportState.value
    val targetDraft = snapshot.drafts.firstOrNull { it.draftId == draftId } ?: return
    val existingWishlist = uiState.value.wishlist
    val existingStores = uiState.value.wishlistStores

    activeStoreCurrencyCookieJar().saveCurrencyCookiesFromWebViewHeader(pageUrl, cookieHeader)

    val updatedDraft = WishlistLinkImporter.applyWebViewHtmlToDraft(
      existingDraft = targetDraft,
      pageUrl = pageUrl,
      html = rawHtml,
      existingWishlist = existingWishlist,
      existingStores = existingStores,
      extractedSnapshot = extractedSnapshot
    )

    if (updatedDraft.isJpyLockedStore &&
      updatedDraft.currency.equals("JPY", ignoreCase = true) &&
      (updatedDraft.parsedPrice ?: 0.0) > 0.0
    ) {
      val rawQuery = runCatching { java.net.URI(pageUrl.trim()).rawQuery }.getOrNull()
      val safeJpyQuery = StoreParserRules.sanitizeJpySwitchQuery(rawQuery)
      val hostKey = runCatching {
        java.net.URI(pageUrl.trim()).host?.lowercase(Locale.US)?.removePrefix("www.").orEmpty()
      }.getOrDefault("")
      if (!safeJpyQuery.isNullOrBlank() && hostKey.isNotBlank()) {
        val storePrefs = storeCurrencyPrefsForTests ?: defaultStoreCurrencyPrefs
        storePrefs.savePreferredJpyRule(hostKey, safeJpyQuery)
      }
    }

    _wishlistLinkImportState.update { st ->
      val mapped = st.drafts.map { d -> if (d.draftId == draftId) updatedDraft else d }
      val deduped = WishlistLinkImporter.recomputeDuplicateFlags(mapped, existingWishlist)
      val remainingQueue = st.pendingBrowserQueueDraftIds.filter { qId ->
        qId != draftId && deduped.any { d ->
          d.draftId == qId && d.status == ImportDraftStatus.NEEDS_BROWSER_CAPTURE
        }
      }
      st.copy(
        drafts = deduped,
        activeWebViewDraftId = null,
        pendingBrowserQueueDraftIds = remainingQueue,
        nextQueuedDraftPromptId = remainingQueue.firstOrNull()
      )
    }
  }

  fun confirmSaveWishlistImportBatch(onCompleted: (WishlistBatchSaveSummary) -> Unit = {}) {
    val draftsSnapshot = _wishlistLinkImportState.value.drafts
    if (draftsSnapshot.isEmpty()) return

    viewModelScope.launch {
      try {
        val summary = withContext(Dispatchers.IO) {
          val existingWishlist = dao.getAllWishlistList()
          val existingStores = WishlistStoreAutocomplete.canonicalDistinctStores(dao.getDistinctWishlistStoresList())
          val (itemsToSave, obligationsToCreate) = WishlistLinkImporter.prepareBatchSavePayload(
            drafts = draftsSnapshot,
            existingWishlist = existingWishlist,
            existingStores = existingStores
          )
          dao.saveImportedWishlistBatchTransaction(
            wishlistItems = itemsToSave,
            obligations = obligationsToCreate
          )

          val failedCount = draftsSnapshot.count { it.status == ImportDraftStatus.FAILED }
          val updatedCount = draftsSnapshot.count {
            it.isValidToSave && it.isDuplicate && it.duplicateResolution == DuplicateResolution.UPDATE_EXISTING && it.duplicateExistingId != null
          }
          val savedNewCount = itemsToSave.size - updatedCount
          val skippedCount = (draftsSnapshot.size - failedCount - itemsToSave.size).coerceAtLeast(0)

          WishlistBatchSaveSummary(
            savedNew = savedNewCount,
            updatedExisting = updatedCount,
            skipped = skippedCount,
            failed = failedCount,
            createdObligations = obligationsToCreate.size
          )
        }

        if (summary.createdObligations > 0) {
          FlujoQuickWidgetProvider.refreshAllWidgets(appContext)
        }
        _wishlistLinkImportState.value = WishlistLinkImportUiState()

        val obNote = if (summary.createdObligations > 0) {
          " • ${summary.createdObligations} pago(s) programado(s)"
        } else {
          ""
        }
        val msg = "Importación: ${summary.savedNew} guardados, ${summary.updatedExisting} actualizados, ${summary.skipped} omitidos, ${summary.failed} fallidos$obNote"
        showToast(msg)
        AppLogger.i("WishlistImport", msg)
        onCompleted(summary)
      } catch (e: Exception) {
        AppLogger.e("WishlistImport", "Error al guardar lote importado", e)
        showError(e.message ?: "No se pudo guardar el lote de enlaces.")
      }
    }
  }

  // --- MULTI-PROVIDER AI COPILOT & ENCRYPTED CREDENTIALS VAULT ---

  fun saveAiConfig(
    userName: String,
    apiKey: String,
    model: String,
    priority: String,
    personalContext: String,
    provider: String = _aiConfig.value.provider,
    contextMode: String = _aiConfig.value.contextMode,
    ctxIncludeAccountNames: Boolean = _aiConfig.value.ctxIncludeAccountNames,
    ctxIncludeBalances: Boolean = _aiConfig.value.ctxIncludeBalances,
    ctxIncludeMovements: Boolean = _aiConfig.value.ctxIncludeMovements,
    ctxMovementsLimit: Int = _aiConfig.value.ctxMovementsLimit,
    ctxIncludeObligations: Boolean = _aiConfig.value.ctxIncludeObligations,
    ctxIncludeGoals: Boolean = _aiConfig.value.ctxIncludeGoals
  ) {
    val cleanProv = provider.trim().uppercase(Locale.US).ifBlank { "GEMINI" }
    val cleanKey = apiKey.trim()

    val defaultModelForProv = when (cleanProv) {
      "DEEPSEEK" -> "deepseek-chat"
      "CLAUDE" -> "claude-3-7-sonnet-latest"
      "OPENAI" -> "gpt-4o-mini"
      else -> "gemini-3.8-flash"
    }
    val requestedModel = model.trim().ifBlank { defaultModelForProv }
    val safeModel = if (FinancialEnums.isAllowedAiModel(cleanProv, requestedModel)) {
      requestedModel
    } else {
      defaultModelForProv
    }

    credentialsRepo.saveProfileMetadata(
      userName = userName,
      provider = cleanProv,
      model = safeModel,
      priority = priority,
      personalContext = personalContext,
      contextMode = contextMode,
      ctxIncludeAccountNames = ctxIncludeAccountNames,
      ctxIncludeBalances = ctxIncludeBalances,
      ctxIncludeMovements = ctxIncludeMovements,
      ctxMovementsLimit = ctxMovementsLimit,
      ctxIncludeObligations = ctxIncludeObligations,
      ctxIncludeGoals = ctxIncludeGoals
    )
    if (cleanKey.isNotBlank()) {
      credentialsRepo.saveApiKey(cleanProv, cleanKey)
    }

    val updatedCfg = loadAiConfigStateFromVault()
    _aiConfig.value = updatedCfg
    showToast("Configuración de IA cifrada guardada (${updatedCfg.providerDisplayName()})")
  }

  fun setTokenSavingMode(modeKey: String) {
    credentialsRepo.setTokenSavingMode(modeKey)
    val updated = loadAiConfigStateFromVault()
    _aiConfig.value = updated
    val mode = BackupAndAiHelper.AiTokenMode.fromKey(updated.tokenSavingMode)
    showToast("Modo de tokens IA: ${mode.label}")
  }

  fun createNewCopilotSession() {
    viewModelScope.launch {
      val now = System.currentTimeMillis()
      val newSession = CopilotSessionEntity(
        id = FinancialEngine.uid(),
        title = "Nueva conversación",
        tokenMode = _aiConfig.value.tokenSavingMode,
        createdAt = now,
        updatedAt = now
      )
      withContext(Dispatchers.IO) {
        dao.upsertCopilotSession(newSession)
      }
      prefs.edit().putString(PREF_ACTIVE_COPILOT_SESSION_ID, newSession.id).apply()
      _activeCopilotSessionId.value = newSession.id
      _copilotMessages.value = listOf(
        CopilotChatMessage(
          role = "assistant",
          text = "Nueva conversación iniciada. ¿Qué deseas analizar hoy sobre tu liquidez, tarjetas o metas?"
        )
      )
    }
  }

  fun selectCopilotSession(sessionId: String) {
    viewModelScope.launch {
      val stored = withContext(Dispatchers.IO) {
        dao.getCopilotMessagesForSessionList(sessionId)
      }
      prefs.edit().putString(PREF_ACTIVE_COPILOT_SESSION_ID, sessionId).apply()
      _activeCopilotSessionId.value = sessionId
      _copilotMessages.value = if (stored.isEmpty()) {
        listOf(
          CopilotChatMessage(
            role = "assistant",
            text = "Conversación lista. Escribe tu pregunta para continuar."
          )
        )
      } else {
        stored.map { e ->
          CopilotChatMessage(
            id = e.id,
            role = e.role,
            text = e.text,
            timestamp = e.timestamp,
            hasImage = e.hasImage,
            imageCaption = e.imageCaption,
            estimatedTokens = e.estimatedTokens
          )
        }
      }
    }
  }

  fun renameCopilotSession(sessionId: String, newTitle: String) {
    val clean = newTitle.trim().take(60)
    if (clean.isEmpty()) return
    viewModelScope.launch(Dispatchers.IO) {
      dao.renameCopilotSession(sessionId, clean, System.currentTimeMillis())
    }
  }

  fun deleteCopilotSession(sessionId: String) {
    viewModelScope.launch {
      withContext(Dispatchers.IO) {
        dao.deleteCopilotSessionWithMessagesTransaction(sessionId)
      }
      if (_activeCopilotSessionId.value == sessionId) {
        prefs.edit().remove(PREF_ACTIVE_COPILOT_SESSION_ID).apply()
        _activeCopilotSessionId.value = null
        clearCopilotChat()
      }
    }
  }

  private suspend fun loadCopilotSessionExportData(
    sessionId: String
  ): Triple<String, Long, List<BackupAndAiHelper.CopilotExportMessage>> {
    val session = if (sessionId.isNotBlank()) dao.getCopilotSessionById(sessionId) else null
    val storedMsgs = if (sessionId.isNotBlank()) dao.getCopilotMessagesForSessionList(sessionId) else emptyList()
    val exportMessages = if (storedMsgs.isNotEmpty()) {
      storedMsgs.map {
        BackupAndAiHelper.CopilotExportMessage(
          role = it.role,
          timestamp = it.timestamp,
          text = it.text
        )
      }
    } else if (sessionId == _activeCopilotSessionId.value || sessionId.isBlank()) {
      _copilotMessages.value.map {
        BackupAndAiHelper.CopilotExportMessage(
          role = it.role,
          timestamp = it.timestamp,
          text = it.text
        )
      }
    } else {
      emptyList()
    }
    return Triple(
      session?.title ?: "Copiloto IA",
      session?.updatedAt ?: System.currentTimeMillis(),
      exportMessages
    )
  }

  fun exportCopilotSessionText(
    sessionId: String,
    onReady: (fileName: String, content: String) -> Unit
  ) {
    viewModelScope.launch {
      val (fileName, content) = withContext(Dispatchers.IO) {
        val (title, exportedAt, exportMessages) = loadCopilotSessionExportData(sessionId)
        val formatted = BackupAndAiHelper.formatCopilotSessionAsPlainText(
          title = title,
          exportedAtMillis = exportedAt,
          messages = exportMessages
        )
        "chat_copilot_${FinancialEngine.todayISO()}.txt" to formatted
      }
      onReady(fileName, content)
    }
  }

  fun exportCopilotSessionHtml(
    sessionId: String,
    onReady: (fileName: String, content: String) -> Unit
  ) {
    viewModelScope.launch {
      val (fileName, content) = withContext(Dispatchers.IO) {
        val (title, exportedAt, exportMessages) = loadCopilotSessionExportData(sessionId)
        val formatted = BackupAndAiHelper.formatCopilotSessionAsHtml(
          title = title,
          exportedAtMillis = exportedAt,
          messages = exportMessages
        )
        "chat_copilot_${FinancialEngine.todayISO()}.html" to formatted
      }
      onReady(fileName, content)
    }
  }

  private suspend fun ensureActiveCopilotSession(firstPromptHint: String): String {
    val currentId = _activeCopilotSessionId.value
    if (!currentId.isNullOrBlank()) {
      prefs.edit().putString(PREF_ACTIVE_COPILOT_SESSION_ID, currentId).apply()
      return currentId
    }
    val now = System.currentTimeMillis()
    val autoTitle = firstPromptHint.trim().take(36).ifBlank { "Consulta financiera" }
    val session = CopilotSessionEntity(
      id = FinancialEngine.uid(),
      title = autoTitle,
      tokenMode = _aiConfig.value.tokenSavingMode,
      createdAt = now,
      updatedAt = now
    )
    withContext(Dispatchers.IO) {
      dao.upsertCopilotSession(session)
    }
    prefs.edit().putString(PREF_ACTIVE_COPILOT_SESSION_ID, session.id).apply()
    _activeCopilotSessionId.value = session.id
    return session.id
  }

  private fun persistCopilotMessageAsync(sessionId: String, msg: CopilotChatMessage) {
    viewModelScope.launch(Dispatchers.IO) {
      try {
        val now = System.currentTimeMillis()
        dao.insertCopilotMessage(
          CopilotMessageEntity(
            id = msg.id,
            sessionId = sessionId,
            role = msg.role,
            text = msg.text,
            timestamp = msg.timestamp,
            hasImage = msg.hasImage,
            imageCaption = msg.imageCaption,
            estimatedTokens = msg.estimatedTokens,
            createdAt = now
          )
        )
        dao.touchCopilotSession(sessionId, now)
      } catch (_: Exception) {
        // No interrumpir flujo de chat si falla persistencia secundaria
      }
    }
  }

  fun clearCopilotChat() {
    val activeId = _activeCopilotSessionId.value
    if (!activeId.isNullOrBlank()) {
      viewModelScope.launch(Dispatchers.IO) {
        runCatching { dao.deleteCopilotMessagesBySession(activeId) }
      }
    }
    _copilotMessages.value = listOf(
      CopilotChatMessage(
        role = "assistant",
        text = "Historial de conversación reiniciado. ¿Qué análisis deseas realizar sobre tu liquidez, deudas o presupuesto?"
      )
    )
  }

  fun buildCurrentAiContext(question: String = "Resumen general de diagnóstico financiero"): String {
    val s = uiState.value
    val cfg = s.aiConfig
    return BackupAndAiHelper.buildCopilotContext(
      question = question,
      priority = cfg.priority,
      metrics = s.metrics,
      tokenMode = BackupAndAiHelper.AiTokenMode.fromKey(cfg.tokenSavingMode),
      contextMode = BackupAndAiHelper.AiContextMode.fromKey(cfg.contextMode),
      freeContextText = cfg.freeContextText,
      accounts = s.accounts,
      movements = s.movements,
      obligations = s.obligations,
      goals = s.goals,
      ctxIncludeAccountNames = cfg.ctxIncludeAccountNames,
      ctxIncludeBalances = cfg.ctxIncludeBalances,
      ctxIncludeMovements = cfg.ctxIncludeMovements,
      ctxMovementsLimit = cfg.ctxMovementsLimit,
      ctxIncludeObligations = cfg.ctxIncludeObligations,
      ctxIncludeGoals = cfg.ctxIncludeGoals,
      wishlist = s.wishlist,
      generatedDateIso = FinancialEngine.todayISO(),
      includeMetadataHeader = true
    )
  }

  fun testGeminiConnection(
    apiKeyInput: String,
    modelInput: String,
    providerInput: String = _aiConfig.value.provider,
    onResult: (Boolean, String) -> Unit
  ) {
    val prov = providerInput.trim().uppercase(Locale.US).ifBlank { "GEMINI" }
    val key = apiKeyInput.trim().ifBlank { credentialsRepo.getApiKey(prov) }
    val defaultModel = when (prov) {
      "DEEPSEEK" -> "deepseek-chat"
      "CLAUDE" -> "claude-3-7-sonnet-latest"
      "OPENAI" -> "gpt-4o-mini"
      else -> "gemini-3.8-flash"
    }
    val requestedModel = modelInput.trim().ifBlank { defaultModel }
    if (!FinancialEnums.isAllowedAiModel(prov, requestedModel)) {
      onResult(false, "Modelo no permitido en la lista blanca para $prov.")
      return
    }
    if (key.isBlank()) {
      onResult(false, "Ingresa o guarda primero tu API Key para probar la conexión.")
      return
    }
    viewModelScope.launch {
      try {
        val reply = withContext(Dispatchers.IO) {
          callAiProviderEndpoint(
            provider = prov,
            apiKey = key,
            model = requestedModel,
            systemContext = "Eres el asistente financiero de FlujoControl Pro.",
            userPrompt = "Responde en una sola línea: Conexión exitosa con $prov ($requestedModel) en FlujoControl Pro."
          )
        }
        onResult(true, reply)
      } catch (e: Exception) {
        val provLabel = AiConfigState(provider = prov).providerDisplayName()
        AppLogger.w("AiCopilot", "Fallo al probar conexión con $prov ($provLabel)", e)
        SecurityAuditLogger.record(
          SecurityAuditLogger.Category.NETWORK_SECURITY_REJECTED,
          "Fallo al probar conexión con proveedor $prov: ${e.javaClass.simpleName}"
        )
        onResult(false, formatAiConnectionError(provLabel, e))
      }
    }
  }

  private fun buildLocalFallbackDiagnosis(cfg: AiConfigState): String {
    val m = uiState.value.metrics
    return buildString {
      appendLine("📊 **Diagnóstico Financiero Local (SQLite en vivo — Sin enviar datos):**")
      appendLine("• **Liquidez hoy:** ${FinancialEngine.money(m.liquid)} | **Deuda total:** ${FinancialEngine.money(m.debt)}")
      appendLine("• **Flujo del mes:** Ingresos ${FinancialEngine.money(m.incM)} vs Gastos ${FinancialEngine.money(m.expM)}")
      appendLine("• **Proyección a 14 días:** ${FinancialEngine.money(m.projectedEOM)} | **Salud:** ${m.score}/100")
      if (uiState.value.advice.isNotEmpty()) {
        appendLine("\n**Recomendaciones prioritarias:**")
        uiState.value.advice.take(3).forEach { tip ->
          appendLine("- **${tip.title}:** ${tip.body}")
        }
      }
      if (cfg.localOnlyMode) {
        appendLine("\n🔒 *Modo local activo: ningún dato salió de tu dispositivo.*")
      } else {
        appendLine("\n💡 *Para habilitar respuestas generativas con ${cfg.providerDisplayName()} (${cfg.model}), configura tu API Key en Ajustes → Configuración de IA.*")
      }
    }.trim()
  }

  fun sendCopilotMessage(
    prompt: String,
    imageUri: Uri? = null,
    attachmentFileName: String? = null,
    attachmentTextContent: String? = null
  ) {
    val userTyped = prompt.trim()
    val hasTextAttachment = !attachmentFileName.isNullOrBlank() && !attachmentTextContent.isNullOrBlank()
    val hasImageAttachment = imageUri != null && !hasTextAttachment
    val persistedDisplayText = when {
      hasTextAttachment -> {
        val marker = CopilotAttachmentHelper.formatPersistedAttachmentMarker(attachmentFileName!!)
        if (userTyped.isBlank()) marker else "$userTyped\n$marker"
      }
      hasImageAttachment -> userTyped.ifBlank { "Analiza esta imagen adjunta" }
      else -> userTyped
    }
    if (persistedDisplayText.isBlank() || _isCopilotLoading.value) return

    val aiUserPrompt = if (hasTextAttachment) {
      val questionPart = userTyped.ifBlank { "Analiza este archivo adjunto." }
      "$questionPart\n\n${CopilotAttachmentHelper.formatTextAttachmentForPrompt(attachmentFileName!!, attachmentTextContent!!)}"
    } else {
      persistedDisplayText
    }
    val tokenMode = BackupAndAiHelper.AiTokenMode.fromKey(_aiConfig.value.tokenSavingMode)

    val userMsg = CopilotChatMessage(
      role = "user",
      text = persistedDisplayText,
      hasImage = hasImageAttachment,
      imageCaption = if (hasImageAttachment) (attachmentFileName?.takeIf { it.isNotBlank() } ?: "Imagen adjunta") else null,
      estimatedTokens = BackupAndAiHelper.estimateTokens(aiUserPrompt, hasImage = hasImageAttachment, mode = tokenMode)
    )
    _copilotMessages.value = _copilotMessages.value + userMsg

    val sessionTitleHint = userTyped.ifBlank { attachmentFileName ?: persistedDisplayText }
    val cfg = _aiConfig.value
    if (cfg.localOnlyMode) {
      val localReply = CopilotChatMessage(
        role = "assistant",
        text = buildLocalFallbackDiagnosis(cfg)
      )
      _copilotMessages.value = _copilotMessages.value + localReply
      viewModelScope.launch {
        val sid = ensureActiveCopilotSession(sessionTitleHint)
        persistCopilotMessageAsync(sid, userMsg)
        persistCopilotMessageAsync(sid, localReply)
      }
      return
    }

    val activeKey = credentialsRepo.getApiKey(cfg.provider)
    val hasConsent = credentialsRepo.hasProviderConsent(cfg.provider)
    if (!hasConsent || activeKey.isBlank()) {
      val guardReply = CopilotChatMessage(
        role = "assistant",
        text = if (!hasConsent) {
          "Para utilizar el asistente con ${cfg.provider}, debes activar tu consentimiento de uso en Ajustes > Inteligencia Artificial."
        } else {
          buildLocalFallbackDiagnosis(cfg)
        }
      )
      _copilotMessages.value = _copilotMessages.value + guardReply
      return
    }

    val sysContext = buildCurrentAiContext(userTyped.ifBlank { persistedDisplayText })

    _isCopilotLoading.value = true
    viewModelScope.launch {
      val sid = ensureActiveCopilotSession(sessionTitleHint)
      persistCopilotMessageAsync(sid, userMsg)
      try {
        val reply = withContext(Dispatchers.IO) {
          callAiProviderEndpoint(
            provider = cfg.provider,
            apiKey = activeKey,
            model = cfg.model,
            systemContext = sysContext,
            userPrompt = aiUserPrompt
          )
        }
        val assistantMsg = CopilotChatMessage(
          role = "assistant",
          text = reply,
          estimatedTokens = BackupAndAiHelper.estimateTokens(reply)
        )
        _copilotMessages.value = _copilotMessages.value + assistantMsg
        persistCopilotMessageAsync(sid, assistantMsg)
      } catch (e: Exception) {
        val provLabel = cfg.providerDisplayName()
        AppLogger.w("AiCopilot", "Error en consulta al proveedor IA ${cfg.provider} ($provLabel)", e)
        SecurityAuditLogger.record(
          SecurityAuditLogger.Category.NETWORK_SECURITY_REJECTED,
          "Error en consulta al proveedor IA ${cfg.provider}: ${e.javaClass.simpleName}"
        )
        val errMsg = CopilotChatMessage(
          role = "assistant",
          text = formatAiConnectionError(provLabel, e)
        )
        _copilotMessages.value = _copilotMessages.value + errMsg
      } finally {
        _isCopilotLoading.value = false
      }
    }
  }

  private fun callAiProviderEndpoint(
    provider: String,
    apiKey: String,
    model: String,
    systemContext: String,
    userPrompt: String
  ): String {
    val cleanProv = provider.uppercase(Locale.US)
    val defaultModel = when (cleanProv) {
      "DEEPSEEK" -> "deepseek-chat"
      "CLAUDE" -> "claude-3-7-sonnet-latest"
      "OPENAI" -> "gpt-4o-mini"
      else -> "gemini-3.8-flash"
    }
    val rawModel = model.ifBlank { defaultModel }
    if (!FinancialEnums.isAllowedAiModel(cleanProv, rawModel)) {
      throw IllegalArgumentException("Modelo no permitido por lista blanca: $rawModel")
    }

    return when (cleanProv) {
      "DEEPSEEK" -> callOpenAiCompatibleEndpoint(
        endpointUrl = "https://api.deepseek.com/chat/completions",
        apiKey = apiKey,
        model = rawModel,
        systemContext = systemContext,
        userPrompt = userPrompt
      )
      "OPENAI" -> callOpenAiCompatibleEndpoint(
        endpointUrl = "https://api.openai.com/v1/chat/completions",
        apiKey = apiKey,
        model = rawModel,
        systemContext = systemContext,
        userPrompt = userPrompt
      )
      "CLAUDE" -> callClaudeEndpoint(
        apiKey = apiKey,
        model = rawModel,
        systemContext = systemContext,
        userPrompt = userPrompt
      )
      else -> callGeminiEndpointWithFallback(
        apiKey = apiKey,
        requestedModel = rawModel,
        systemContext = systemContext,
        userPrompt = userPrompt
      )
    }
  }

  private fun callGeminiEndpointWithFallback(
    apiKey: String,
    requestedModel: String,
    systemContext: String,
    userPrompt: String
  ): String {
    val fallbackChain = FinancialEnums.geminiFallbackChain(requestedModel)

    var lastError: Exception? = null
    for ((index, candidateModel) in fallbackChain.withIndex()) {
      try {
        val text = callSingleGeminiModel(
          apiKey = apiKey,
          model = candidateModel,
          systemContext = systemContext,
          userPrompt = userPrompt
        )
        return if (index == 0) {
          text
        } else {
          "$text\n\n*(Nota: Se respondió automáticamente con **$candidateModel**)*"
        }
      } catch (e: Exception) {
        lastError = e
        if (e is javax.net.ssl.SSLPeerUnverifiedException) {
          throw e
        }
        if (e is AiProviderHttpException && (e.statusCode == 401 || e.statusCode == 402 || e.statusCode == 429)) {
          throw e
        }
        val msg = e.message?.lowercase(Locale.US) ?: ""
        if (msg.contains("api_key_invalid") || msg.contains("api key not valid") || msg.contains("certificate pinning")) {
          throw e
        }
      }
    }
    throw lastError ?: IllegalStateException("No se pudo conectar con Gemini.")
  }

  private fun callSingleGeminiModel(
    apiKey: String,
    model: String,
    systemContext: String,
    userPrompt: String
  ): String {
    if (!FinancialEnums.isAllowedAiModel("GEMINI", model)) {
      throw IllegalArgumentException("Modelo de Gemini no autorizado.")
    }
    val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
    val payload = JSONObject().apply {
      put(
        "systemInstruction",
        JSONObject().apply {
          put("parts", JSONArray().put(JSONObject().put("text", systemContext)))
        }
      )
      put(
        "contents",
        JSONArray().put(
          JSONObject().apply {
            put("role", "user")
            put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
          }
        )
      )
    }

    val req = Request.Builder()
      .url(url)
      .addHeader("Content-Type", "application/json")
      .addHeader("x-goog-api-key", apiKey)
      .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
      .build()

    activeAiHttpClient().newCall(req).execute().use { resp ->
      val bodyStr = resp.body?.string() ?: ""
      if (!resp.isSuccessful) {
        throw AiProviderHttpException(resp.code, bodyStr.take(200))
      }
      val json = JSONObject(bodyStr)
      val candidates = json.optJSONArray("candidates")
      val first = candidates?.optJSONObject(0)
      val content = first?.optJSONObject("content")
      val parts = content?.optJSONArray("parts")
      val text = parts?.optJSONObject(0)?.optString("text")
      return text?.takeIf { it.isNotBlank() } ?: "Sin respuesta del modelo."
    }
  }

  private fun callOpenAiCompatibleEndpoint(
    endpointUrl: String,
    apiKey: String,
    model: String,
    systemContext: String,
    userPrompt: String
  ): String {
    val messages = JSONArray().apply {
      put(JSONObject().apply {
        put("role", "system")
        put("content", systemContext)
      })
      put(JSONObject().apply {
        put("role", "user")
        put("content", userPrompt)
      })
    }
    val payload = JSONObject().apply {
      put("model", model)
      put("messages", messages)
      put("temperature", 0.4)
    }

    val req = Request.Builder()
      .url(endpointUrl)
      .addHeader("Content-Type", "application/json")
      .addHeader("Authorization", "Bearer $apiKey")
      .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
      .build()

    activeAiHttpClient().newCall(req).execute().use { resp ->
      val bodyStr = resp.body?.string() ?: ""
      if (!resp.isSuccessful) {
        throw AiProviderHttpException(resp.code, bodyStr.take(200))
      }
      val json = JSONObject(bodyStr)
      val choices = json.optJSONArray("choices")
      val first = choices?.optJSONObject(0)
      val msg = first?.optJSONObject("message")
      val text = msg?.optString("content")
      return text?.takeIf { it.isNotBlank() } ?: "Sin respuesta del proveedor."
    }
  }

  private fun callClaudeEndpoint(
    apiKey: String,
    model: String,
    systemContext: String,
    userPrompt: String
  ): String {
    val messages = JSONArray().apply {
      put(JSONObject().apply {
        put("role", "user")
        put("content", userPrompt)
      })
    }
    val payload = JSONObject().apply {
      put("model", model)
      put("max_tokens", 1024)
      put("system", systemContext)
      put("messages", messages)
    }

    val req = Request.Builder()
      .url("https://api.anthropic.com/v1/messages")
      .addHeader("Content-Type", "application/json")
      .addHeader("x-api-key", apiKey)
      .addHeader("anthropic-version", "2023-06-01")
      .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
      .build()

    activeAiHttpClient().newCall(req).execute().use { resp ->
      val bodyStr = resp.body?.string() ?: ""
      if (!resp.isSuccessful) {
        throw AiProviderHttpException(resp.code, bodyStr.take(200))
      }
      val json = JSONObject(bodyStr)
      val contentArr = json.optJSONArray("content")
      val first = contentArr?.optJSONObject(0)
      val text = first?.optString("text")
      return text?.takeIf { it.isNotBlank() } ?: "Sin respuesta de Claude."
    }
  }

  // --- DEMO DATA, JSON V3 BACKUP, ENCRYPTED .FLUJO BACKUP & ASYNC EXPORTS ---

  fun loadDemo() {
    viewModelScope.launch {
      withContext(Dispatchers.IO) {
        val ym = FinancialEngine.ymOf(FinancialEngine.todayISO())

        val demoAccounts = listOf(
          AccountEntity(
            id = "acc_debit_1",
            name = "Nómina BBVA",
            bankName = "BBVA",
            type = "DEBIT",
            balance = 18450.0,
            color = "#2563eb",
            status = "ACTIVE"
          ),
          AccountEntity(
            id = "acc_cash_1",
            name = "Efectivo cartera",
            bankName = "Efectivo",
            type = "CASH",
            balance = 2300.0,
            color = "#10b981",
            status = "ACTIVE"
          ),
          AccountEntity(
            id = "acc_tdc_1",
            name = "Tarjeta Nu",
            bankName = "Nu",
            type = "CREDIT",
            balance = 6800.0,
            creditLimit = 20000.0,
            cutoffDay = 18,
            paymentDueDay = 8,
            apr = 48.0,
            color = "#8b5cf6",
            status = "ACTIVE"
          ),
          AccountEntity(
            id = "acc_dept_1",
            name = "Liverpool Departamental",
            bankName = "Liverpool",
            type = "DEPARTMENTAL_CREDIT",
            balance = 4500.0,
            totalOriginal = 9000.0,
            monthlyPayment = 750.0,
            paymentDueDay = 15,
            endDate = "2026-10-15",
            apr = 32.0,
            color = "#ec4899",
            status = "ACTIVE"
          ),
          AccountEntity(
            id = "acc_loan_1",
            name = "Préstamo Automotriz",
            bankName = "BBVA",
            type = "LOAN",
            balance = 42000.0,
            totalOriginal = 90000.0,
            monthlyPayment = 3200.0,
            paymentDueDay = 25,
            endDate = "2027-06-25",
            apr = 16.5,
            color = "#f59e0b",
            status = "ACTIVE"
          )
        )

        val allCats = demoAccounts.flatMap { acc ->
          FinancialEngine.generateDefaultCategories(acc.id, acc.type)
        }

        val demoMovements = listOf(
          MovementEntity(
            id = FinancialEngine.uid(),
            date = "$ym-01",
            type = "INCOME",
            amount = 28000.0,
            accountId = "acc_debit_1",
            title = "Sueldo quincenal 1",
            category = "Sueldo",
            time = "09:00"
          ),
          MovementEntity(
            id = FinancialEngine.uid(),
            date = "$ym-03",
            type = "EXPENSE",
            amount = 7500.0,
            accountId = "acc_debit_1",
            title = "Renta departamento",
            category = "Vivienda",
            time = "10:30"
          ),
          MovementEntity(
            id = FinancialEngine.uid(),
            date = "$ym-05",
            type = "EXPENSE",
            amount = 2450.0,
            accountId = "acc_tdc_1",
            title = "Supermercado mensual",
            category = "Alimentación",
            time = "13:15"
          ),
          MovementEntity(
            id = FinancialEngine.uid(),
            date = "$ym-07",
            type = "EXPENSE",
            amount = 980.0,
            accountId = "acc_cash_1",
            title = "Gasolina y transporte",
            category = "Transporte",
            time = "16:40"
          ),
          MovementEntity(
            id = FinancialEngine.uid(),
            date = "$ym-09",
            type = "EXPENSE",
            amount = 690.0,
            accountId = "acc_debit_1",
            title = "Internet y luz CFE",
            category = "Servicios",
            time = "18:20"
          ),
          MovementEntity(
            id = FinancialEngine.uid(),
            date = "$ym-10",
            type = "EXPENSE",
            amount = 349.0,
            accountId = "acc_tdc_1",
            title = "Spotify + Streaming",
            category = "Suscripciones",
            time = "20:00"
          )
        )

        val demoObligations = listOf(
          ObligationEntity(
            id = "ob_1",
            title = "Renta departamento",
            type = "EXPENSE",
            category = "Vivienda",
            amount = 7500.0,
            frequency = "MONTHLY",
            dayOfMonth = 3,
            paymentRestriction = "CASH_DEBIT_ONLY",
            linkedAccountId = "acc_debit_1",
            lastPaidKey = "M-$ym",
            done = false
          ),
          ObligationEntity(
            id = "ob_2",
            title = "MacBook Air MSI (Nu)",
            type = "DEBT_INSTALLMENT",
            category = "Deudas / MSI",
            amount = 1500.0,
            frequency = "MONTHLY",
            dayOfMonth = 8,
            totalInstallments = 12,
            paidInstallments = 5,
            paymentRestriction = "ANY",
            linkedAccountId = "acc_tdc_1",
            done = false
          ),
          ObligationEntity(
            id = "ob_3",
            title = "Mensualidad Préstamo Auto",
            type = "DEBT_INSTALLMENT",
            category = "Deudas / MSI",
            amount = 3200.0,
            frequency = "MONTHLY",
            dayOfMonth = 25,
            totalInstallments = 36,
            paidInstallments = 18,
            paymentRestriction = "CASH_DEBIT_ONLY",
            linkedAccountId = "acc_loan_1",
            done = false
          ),
          ObligationEntity(
            id = "ob_4",
            title = "Abono Liverpool Departamental",
            type = "DEBT_INSTALLMENT",
            category = "Crédito departamental",
            amount = 750.0,
            frequency = "MONTHLY",
            dayOfMonth = 15,
            totalInstallments = 12,
            paidInstallments = 6,
            paymentRestriction = "CASH_DEBIT_ONLY",
            linkedAccountId = "acc_dept_1",
            done = false
          ),
          ObligationEntity(
            id = "ob_5",
            title = "Quincena Nómina BBVA",
            type = "INCOME",
            category = "Sueldo",
            amount = 14000.0,
            frequency = "MONTHLY",
            dayOfMonth = 15,
            paymentRestriction = "ANY",
            linkedAccountId = "acc_debit_1",
            done = false
          )
        )

        val demoBudgets = listOf(
          BudgetEntity("Vivienda", 8000.0),
          BudgetEntity("Alimentación", 4500.0),
          BudgetEntity("Transporte", 2000.0),
          BudgetEntity("Servicios", 1200.0),
          BudgetEntity("Suscripciones", 600.0),
          BudgetEntity("Entretenimiento", 1500.0)
        )

        val demoGoals = listOf(
          GoalEntity(
            id = "goal_1",
            name = "Fondo de Emergencia (3 meses)",
            target = 45000.0,
            saved = 15000.0,
            deadline = "2026-12-31"
          ),
          GoalEntity(
            id = "goal_2",
            name = "Vacaciones Japón",
            target = 35000.0,
            saved = 8500.0,
            deadline = "2027-04-15"
          )
        )

        val demoWishlist = listOf(
          WishlistEntity(
            id = "wish_1",
            type = "PREORDER",
            title = "Figura Coleccionable Edición Limitada",
            store = "AmiAmi Japón",
            preorderDate = "$ym-02",
            releaseDate = "2026-11-20",
            currency = "JPY",
            price = 22800.0,
            url = "https://www.amiami.com",
            notes = "Pago al liberar envío DHL",
            status = "PENDING"
          ),
          WishlistEntity(
            id = "wish_2",
            type = "WISHLIST",
            title = "Monitor OLED 27\" 240Hz",
            store = "Amazon USA",
            preorderDate = "$ym-04",
            releaseDate = "2026-12-01",
            currency = "USD",
            price = 599.0,
            url = "https://www.amazon.com",
            notes = "Esperar descuento Black Friday",
            status = "PENDING"
          )
        )

        dao.replaceAllDataTransaction(
          accounts = demoAccounts,
          categories = allCats,
          movements = demoMovements,
          obligations = demoObligations,
          budgets = demoBudgets,
          goals = demoGoals,
          wishlist = demoWishlist
        )
      }
      showToast("Datos de ejemplo cargados en SQLite")
    }
  }

  fun resetAll() {
    viewModelScope.launch {
      withContext(Dispatchers.IO) {
        dao.clearAllTablesTransaction()
      }
      showToast("Base de datos reiniciada en cero")
    }
  }

  fun buildCsvContent(movementsSubset: List<MovementEntity>? = null): String {
    val state = uiState.value
    val accMap = state.accounts.associateBy { it.id }
    val list = movementsSubset ?: state.movements
    val sb = StringBuilder(list.size * 72 + 72)
    sb.append("\uFEFF") // UTF-8 BOM for Excel & Google Sheets
    sb.appendLine("Fecha;Hora;Tipo;Concepto;Categoría;Cuenta;Monto")
    list.forEach { m ->
      val safeDate = BackupAndAiHelper.escapeCsvCell(m.date)
      val safeTime = BackupAndAiHelper.escapeCsvCell(MovementTimeFormatter.formatDisplayTime12h(m.time) ?: "")
      val safeType = BackupAndAiHelper.escapeCsvCell(FinancialEngine.movementTypeLabel(m.type))
      val safeTitle = BackupAndAiHelper.escapeCsvCell(m.title)
      val safeCat = BackupAndAiHelper.escapeCsvCell(m.category)
      val safeAccName = BackupAndAiHelper.escapeCsvCell(accMap[m.accountId]?.name ?: "Cuenta")
      val safeAmount = "%.2f".format(Locale.US, m.amount)
      sb.appendLine("$safeDate;$safeTime;$safeType;$safeTitle;$safeCat;$safeAccName;$safeAmount")
    }
    return sb.toString()
  }

  fun exportCsvAsync(
    movementsSubset: List<MovementEntity>? = null,
    onReady: (String) -> Unit
  ) {
    viewModelScope.launch {
      try {
        val csv = withContext(Dispatchers.Default) {
          buildCsvContent(movementsSubset)
        }
        AppLogger.i("ExportAsync", "CSV generado correctamente (${csv.length} caracteres)")
        onReady(csv)
      } catch (e: Exception) {
        AppLogger.e("ExportAsync", "Error al generar respaldo CSV (${e.javaClass.simpleName})", e)
        SecurityAuditLogger.record("EXPORT_CSV_ERR", "Error al generar CSV: ${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}")
        showToast("No se pudo generar el archivo CSV.")
      }
    }
  }

  fun buildBackupJson(): String {
    val s = uiState.value
    return BackupAndAiHelper.exportBackupJson(
      userName = s.aiConfig.userName,
      accounts = s.accounts,
      accountCategories = s.accountCategories,
      movements = s.movements,
      obligations = s.obligations,
      budgets = s.budgets,
      goals = s.goals,
      wishlist = s.wishlist,
      themeColor = s.themeColor,
      themeMode = s.themeMode,
      customThemeColorHex = s.customThemeColorHex
    )
  }

  fun exportBackupJsonAsync(onReady: (String) -> Unit) {
    viewModelScope.launch {
      try {
        val json = withContext(Dispatchers.Default) {
          buildBackupJson()
        }
        AppLogger.i("ExportAsync", "Respaldo JSON generado correctamente (${json.length} caracteres)")
        onReady(json)
      } catch (e: Exception) {
        AppLogger.e("ExportAsync", "Error al generar respaldo JSON (${e.javaClass.simpleName})", e)
        SecurityAuditLogger.record("EXPORT_JSON_ERR", "Error al generar JSON: ${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}")
        showToast("No se pudo generar el respaldo JSON.")
      }
    }
  }

  fun exportEncryptedBackupAsync(password: String, onReady: (String) -> Unit) {
    viewModelScope.launch {
      try {
        val encrypted = withContext(Dispatchers.Default) {
          val json = buildBackupJson()
          val charPass = password.toCharArray()
          EncryptedBackupCodec.encryptBackupToFlujoFormat(json, charPass)
        }
        AppLogger.i("ExportAsync", "Respaldo cifrado (.flujo) generado correctamente (${encrypted.length} caracteres)")
        onReady(encrypted)
      } catch (e: Exception) {
        AppLogger.e("ExportAsync", "Error al generar respaldo cifrado .flujo (${e.javaClass.simpleName})", e)
        SecurityAuditLogger.record("EXPORT_FLUJO_ERR", "Error al cifrar .flujo: ${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}")
        showToast("No se pudo cifrar el respaldo. Usa una contraseña de al menos 8 caracteres.")
      }
    }
  }

  fun dismissPendingBackupPreview() {
    _pendingBackupPreview.value = null
  }

  fun dismissPendingRestore() = dismissPendingBackupPreview()

  fun prepareRestoreFromJson(rawJson: String) {
    prepareRestorePreviewFromRawContent(rawContent = rawJson)
  }

  fun prepareRestoreFromEncryptedFlujo(encryptedContent: String, passwordChars: CharArray) {
    prepareRestorePreviewFromRawContent(rawContent = encryptedContent, passwordCharsIfEncrypted = passwordChars)
  }

  fun prepareRestorePreviewFromRawContent(
    rawContent: String,
    passwordCharsIfEncrypted: CharArray? = null,
    onNeedsPasswordForEncrypted: (String) -> Unit = {}
  ) {
    viewModelScope.launch {
      try {
        val isEncrypted = EncryptedBackupCodec.isEncryptedFlujoContent(rawContent)
        if (isEncrypted && (passwordCharsIfEncrypted == null || passwordCharsIfEncrypted.isEmpty())) {
          onNeedsPasswordForEncrypted(rawContent)
          return@launch
        }

        val resolvedPair: Pair<String, String> = withContext(Dispatchers.Default) {
          if (isEncrypted && passwordCharsIfEncrypted != null) {
            val decrypted = EncryptedBackupCodec.decryptBackupFromFlujoFormat(
              rawContent,
              passwordCharsIfEncrypted
            )
            Pair(decrypted, "Respaldo cifrado (.flujo)")
          } else {
            Pair(rawContent, "Respaldo JSON v3 (.json)")
          }
        }
        val resolvedJson = resolvedPair.first
        val sourceLabel = resolvedPair.second

        val bundle = withContext(Dispatchers.Default) {
          BackupAndAiHelper.parseBackupJson(resolvedJson, strictValidation = true)
        }

        _pendingBackupPreview.value = BackupPreviewSummary(
          rawJson = resolvedJson,
          sourceLabel = sourceLabel,
          userName = bundle.userName ?: "Usuario",
          accountsCount = bundle.accounts.size,
          categoriesCount = bundle.accountCategories.size,
          movementsCount = bundle.movements.size,
          obligationsCount = bundle.obligations.size,
          budgetsCount = bundle.budgets.size,
          goalsCount = bundle.goals.size,
          wishlistCount = bundle.wishlist.size
        )
      } catch (e: BackupValidationException) {
        AppLogger.w("BackupRestore", "Esquema inválido al previsualizar respaldo", e)
        SecurityAuditLogger.record(
          SecurityAuditLogger.Category.BACKUP_VALIDATION_FAILED,
          e.message ?: "Esquema inválido en respaldo"
        )
        showToast(e.message ?: "El archivo de respaldo contiene datos fuera de rango.")
      } catch (e: SecurityException) {
        AppLogger.w("BackupRestore", "Fallo HMAC o contraseña en respaldo .flujo", e)
        showToast("Contraseña incorrecta o archivo .flujo modificado (integridad HMAC fallida).")
      } catch (e: Exception) {
        AppLogger.w("BackupRestore", "No se pudo leer el archivo de respaldo", e)
        showToast("No se pudo leer el archivo de respaldo seleccionado.")
      }
    }
  }

  fun confirmPendingRestore() {
    val preview = _pendingBackupPreview.value ?: return
    _pendingBackupPreview.value = null
    restoreFromJson(preview.rawJson)
  }

  private suspend fun saveUndoSnapshotBeforeRestoreSync() {
    try {
      val currentJson = BackupAndAiHelper.exportBackupJson(
        userName = _aiConfig.value.userName,
        accounts = dao.getAllAccountsList(),
        accountCategories = dao.getAllCategoriesList(),
        movements = dao.getAllMovementsList(),
        obligations = dao.getAllObligationsList(),
        budgets = dao.getAllBudgetsList(),
        goals = dao.getAllGoalsList(),
        wishlist = dao.getAllWishlistList(),
        themeColor = _themeColor.value,
        themeMode = _themeMode.value,
        customThemeColorHex = _customThemeColorHex.value
      )
      File(appContext.filesDir, UNDO_RESTORE_BACKUP_FILENAME).writeText(currentJson, Charsets.UTF_8)
      _securitySettings.value = _securitySettings.value.copy(canUndoLastRestore = true)
    } catch (e: Exception) {
      AppLogger.w("BackupRestore", "No se pudo guardar snapshot previo para deshacer", e)
    }
  }

  fun restoreFromJson(rawJson: String, saveUndoSnapshot: Boolean = true) {
    viewModelScope.launch {
      try {
        val bundle = withContext(Dispatchers.IO) {
          val parsed: BackupBundleV3 = BackupAndAiHelper.parseBackupJson(rawJson, strictValidation = true)
          if (saveUndoSnapshot) {
            saveUndoSnapshotBeforeRestoreSync()
          }
          val categoriesToSave = if (parsed.accountCategories.isNotEmpty()) {
            parsed.accountCategories
          } else {
            parsed.accounts.flatMap { acc ->
              FinancialEngine.generateDefaultCategories(acc.id, acc.type)
            }
          }
          dao.replaceAllDataTransaction(
            accounts = parsed.accounts,
            categories = categoriesToSave,
            movements = parsed.movements,
            obligations = parsed.obligations,
            budgets = parsed.budgets,
            goals = parsed.goals,
            wishlist = parsed.wishlist
          )
          parsed
        }

        if (bundle.themeColor == com.example.ui.theme.M3ThemePalettes.CUSTOM_THEME_COLOR_KEY && bundle.customThemeColorHex != null) {
          setCustomThemeColor(bundle.customThemeColorHex)
        } else {
          bundle.customThemeColorHex?.let { validHex ->
            _customThemeColorHex.value = validHex
            prefs.edit().putString(PREF_THEME_COLOR_CUSTOM_HEX, validHex).apply()
            credentialsRepo.setCustomThemeColorHex(validHex)
          }
          bundle.themeColor?.let { setThemeColor(it) }
        }
        bundle.themeMode?.let { setThemeMode(it) }

        bundle.userName?.let { name ->
          saveAiConfig(
            userName = name,
            apiKey = "",
            model = _aiConfig.value.model,
            priority = _aiConfig.value.priority,
            personalContext = _aiConfig.value.personalContext
          )
        }
        FlujoQuickWidgetProvider.refreshAllWidgets(appContext)
        AppLogger.i("BackupRestore", "Respaldo v3 restaurado (${bundle.accounts.size} cuentas, ${bundle.movements.size} movs)")
        showToast("Respaldo v3 restaurado (${bundle.accounts.size} cuentas, ${bundle.movements.size} movs)")
      } catch (e: BackupValidationException) {
        AppLogger.w("BackupRestore", "Validación de respaldo fallida", e)
        SecurityAuditLogger.record(
          SecurityAuditLogger.Category.BACKUP_VALIDATION_FAILED,
          e.message ?: "Validación de respaldo fallida"
        )
        showToast(e.message ?: "El respaldo no superó la validación de seguridad.")
      } catch (e: Exception) {
        AppLogger.e("BackupRestore", "Error inesperado al restaurar respaldo", e)
        showToast("No se pudo restaurar el respaldo. Tus datos actuales no fueron modificados.")
      }
    }
  }

  fun undoLastRestore() {
    viewModelScope.launch {
      val undoFile = File(appContext.filesDir, UNDO_RESTORE_BACKUP_FILENAME)
      if (!undoFile.exists()) {
        showToast("No hay una restauración previa para deshacer.")
        return@launch
      }
      try {
        val rawJson = withContext(Dispatchers.IO) {
          undoFile.readText(Charsets.UTF_8)
        }
        restoreFromJson(rawJson, saveUndoSnapshot = false)
        showToast("Se deshizo la última restauración y se recuperaron tus datos anteriores.")
      } catch (e: Exception) {
        AppLogger.e("BackupRestore", "Error al deshacer última restauración", e)
        showToast("No se pudo deshacer la última restauración.")
      }
    }
  }

  fun restoreFromLatestPreMigrationBackup() {
    val rawJson = PreMigrationBackupManager.readLatestPreMigrationBackupJson(appContext)
    if (rawJson.isNullOrBlank()) {
      AppLogger.w("BackupRestore", "No se encontró respaldo pre-migración interno")
      showToast("No se encontró respaldo pre-migración interno")
      return
    }
    PreMigrationBackupManager.clearMigrationError()
    restoreFromJson(rawJson)
  }

  fun buildInteractiveHtmlReport(
    periodLabel: String,
    startDate: String,
    endDate: String,
    selectedAccountId: String,
    customHorizonMonths: Int? = null
  ): String {
    val s = uiState.value
    val selectedAccName = if (selectedAccountId == "ALL") {
      "Todas las cuentas"
    } else {
      s.accounts.find { it.id == selectedAccountId }?.name ?: "Cuenta"
    }
    val filteredMovs = if (selectedAccountId == "ALL") {
      s.movements
    } else {
      s.movements.filter { it.accountId == selectedAccountId || it.toAccountId == selectedAccountId }
    }
    return HtmlReportGenerator.generateExecutiveHtmlReport(
      userName = s.aiConfig.userName,
      periodLabel = periodLabel,
      initialStartDate = startDate,
      initialEndDate = endDate,
      selectedAccountName = selectedAccName,
      accounts = s.accounts,
      movements = filteredMovs,
      metrics = s.metrics,
      advice = s.advice,
      obligations = s.obligations,
      customHorizonMonths = customHorizonMonths
    )
  }

  fun exportHtmlReportAsync(
    periodLabel: String,
    startDate: String,
    endDate: String,
    selectedAccountId: String,
    customHorizonMonths: Int? = null,
    onReady: (String) -> Unit
  ) {
    viewModelScope.launch {
      try {
        val html = withContext(Dispatchers.Default) {
          buildInteractiveHtmlReport(periodLabel, startDate, endDate, selectedAccountId, customHorizonMonths)
        }
        AppLogger.i("ExportAsync", "Reporte HTML generado correctamente (${html.length} caracteres)")
        onReady(html)
      } catch (e: Exception) {
        AppLogger.e("ExportAsync", "Error al generar reporte HTML (${e.javaClass.simpleName})", e)
        SecurityAuditLogger.record("EXPORT_HTML_ERR", "Error al generar HTML: ${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}")
        showToast("No se pudo generar el reporte HTML.")
      }
    }
  }

  fun exportWishlistExcelAsync(onReady: (fileName: String, bytes: ByteArray) -> Unit) {
    viewModelScope.launch {
      try {
        val snapshot = uiState.value
        val todayIso = FinancialEngine.todayISO()
        val fileName = WishlistExcelExporter.defaultFileName(todayIso)
        val bytes = withContext(Dispatchers.Default) {
          WishlistExcelExporter.exportToBytes(
            items = snapshot.wishlist,
            exportDateIso = todayIso,
            convertToMxn = { amt, curr -> convertToMxn(amt, curr) }
          )
        }
        AppLogger.i("ExportAsync", "Excel de preventas y deseos generado ($fileName, ${bytes.size} bytes)")
        onReady(fileName, bytes)
      } catch (e: Throwable) {
        AppLogger.e("ExportAsync", "Error al generar Excel de preventas y deseos (${e.javaClass.simpleName})", e)
        SecurityAuditLogger.record("EXPORT_XLSX_ERR", "Error al generar XLSX: ${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}")
        showToast("Error al generar el archivo Excel (${e.javaClass.simpleName}: ${e.message ?: "intenta de nuevo"})")
      }
    }
  }

  companion object {
    const val PREF_BIOMETRIC_LOCK_ENABLED = "pref_biometric_lock_enabled"
    const val PREF_BIOMETRIC_TIMEOUT_MINUTES = "pref_biometric_timeout_minutes"
    const val PREF_HIDE_IN_RECENTS = "pref_hide_in_recents"
    const val PREF_HIDE_AMOUNTS_ON_HOME = "hideAmountsOnHome"
    const val PREF_LAST_MOVEMENT_ACCOUNT_ID = "pref_last_movement_account_id"
    const val PREF_LAST_BELL_OPENED_MS = "pref_last_notifications_bell_opened_ms"
    const val PREF_THEME_COLOR_CUSTOM_HEX = "theme_color_custom_hex"
    const val PREF_ACTIVE_COPILOT_SESSION_ID = "pref_active_copilot_session_id"
    const val PREF_BANNER_VISIBLE_CURRENCIES = ExchangeRateRepository.PREF_BANNER_VISIBLE_CURRENCIES
    const val UNDO_RESTORE_BACKUP_FILENAME = "backup-antes-restaurar.json"
  }
}

class MainViewModelFactory(
  private val dao: FlujoControlDao,
  private val context: Context
) : ViewModelProvider.Factory {
  @Suppress("UNCHECKED_CAST")
  override fun <T : ViewModel> create(modelClass: Class<T>): T {
    if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
      return MainViewModel(dao, context.applicationContext) as T
    }
    throw IllegalArgumentException("Unknown ViewModel class")
  }
}
