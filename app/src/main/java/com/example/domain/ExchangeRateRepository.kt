package com.example.domain

import android.content.Context
import com.example.data.security.AppLogger
import com.example.data.security.HardenedNetworkClient
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

data class FetchedExchangeRates(
  val usdToMxn: Double,
  val jpyToMxn: Double,
  val eurToMxn: Double,
  val hkdToMxn: Double = ExchangeRateRepository.DEFAULT_HKD_TO_MXN,
  val label: String,
  val updatedEpochMs: Long,
  val isLive: Boolean
)

/**
 * Helper compartido para refrescar tipos de cambio (MXN / USD / EUR / JPY / HKD) usado tanto por
 * `MainViewModel.refreshExchangeRates()` como por la acción manual "Actualizar" del widget de divisas.
 */
object ExchangeRateRepository {

  private const val PREFS_NAME = "flujocontrol_native_prefs"
  private const val DEFAULT_RATES_URL = "https://open.er-api.com/v6/latest/USD"

  const val DEFAULT_USD_TO_MXN = 20.15
  const val DEFAULT_JPY_TO_MXN = 0.132
  const val DEFAULT_EUR_TO_MXN = 21.85
  const val DEFAULT_HKD_TO_MXN = 2.59

  const val PREF_BANNER_VISIBLE_CURRENCIES = "banner_visible_currencies"
  val BANNER_SUPPORTED_CURRENCIES: List<String> = listOf("USD", "JPY", "EUR", "HKD")
  val DEFAULT_BANNER_CURRENCIES: Set<String> = linkedSetOf("USD", "JPY", "EUR", "HKD")

  @Volatile
  internal var customHttpClientForTests: OkHttpClient? = null

  @Volatile
  internal var customRatesUrlForTests: String? = null

  @Volatile
  internal var lastRefreshInvokeCountForTests: Int = 0

  fun parseVisibleBannerCurrencies(stored: String?): Set<String> {
    if (stored == null) return DEFAULT_BANNER_CURRENCIES
    val parsed = stored
      .split(',')
      .map { it.trim().uppercase(Locale.US) }
      .filter { it.isNotEmpty() }
      .toSet()
    val canonical = BANNER_SUPPORTED_CURRENCIES
      .filter { it in parsed }
      .toCollection(LinkedHashSet())
    return canonical.ifEmpty { DEFAULT_BANNER_CURRENCIES }
  }

  fun readVisibleBannerCurrencies(context: Context): Set<String> {
    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    return parseVisibleBannerCurrencies(prefs.getString(PREF_BANNER_VISIBLE_CURRENCIES, null))
  }

  fun saveVisibleBannerCurrencies(context: Context, currencies: Collection<String>): Set<String> {
    val upper = currencies.map { it.trim().uppercase(Locale.US) }.toSet()
    val normalized = BANNER_SUPPORTED_CURRENCIES
      .filter { it in upper }
      .toCollection(LinkedHashSet())
    if (normalized.isNotEmpty()) {
      context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        .putString(PREF_BANNER_VISIBLE_CURRENCIES, normalized.joinToString(","))
        .apply()
    }
    return normalized
  }

  fun readCachedRates(context: Context): FetchedExchangeRates {
    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val usd = readDoublePref(prefs, "rate_usd_mxn", DEFAULT_USD_TO_MXN)
    val jpy = readDoublePref(prefs, "rate_jpy_mxn", DEFAULT_JPY_TO_MXN)
    val eur = readDoublePref(prefs, "rate_eur_mxn", DEFAULT_EUR_TO_MXN)
    val hkd = readDoublePref(prefs, "rate_hkd_mxn", DEFAULT_HKD_TO_MXN)
    val label = prefs.getString("rate_updated", "Tasas base offline") ?: "Tasas base offline"
    val epoch = prefs.getLong("rate_updated_epoch_ms", 0L)
    return FetchedExchangeRates(
      usdToMxn = usd,
      jpyToMxn = jpy,
      eurToMxn = eur,
      hkdToMxn = hkd,
      label = label,
      updatedEpochMs = epoch,
      isLive = label.startsWith("En vivo", ignoreCase = true)
    )
  }

  private fun readDoublePref(
    prefs: android.content.SharedPreferences,
    key: String,
    defaultVal: Double
  ): Double {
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

  fun fetchAndPersistLiveRates(context: Context): FetchedExchangeRates? {
    lastRefreshInvokeCountForTests++
    val appContext = context.applicationContext
    val client = customHttpClientForTests ?: HardenedNetworkClient.create()
    val url = customRatesUrlForTests ?: DEFAULT_RATES_URL
    return try {
      val req = Request.Builder().url(url).get().build()
      client.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) {
          AppLogger.w("ExchangeRates", "Respuesta HTTP no exitosa al actualizar divisas: ${resp.code}")
          return null
        }
        val body = resp.body?.string() ?: return null
        val json = JSONObject(body)
        val rates = json.optJSONObject("rates") ?: return null
        if (!rates.has("MXN")) return null
        val mxn = rates.optDouble("MXN", Double.NaN)
        if (mxn.isNaN() || mxn <= 0.0) return null
        val jpyPerUsd = rates.optDouble("JPY", 152.0)
        val eurPerUsd = rates.optDouble("EUR", 0.92)
        val rawHkdPerUsd = rates.optDouble("HKD", 7.78)
        val safeHkdPerUsd = if (rawHkdPerUsd.isNaN() || rawHkdPerUsd <= 0.0) 7.78 else rawHkdPerUsd
        val jpyMxn = mxn / max(1.0, jpyPerUsd)
        val eurMxn = mxn / max(0.01, eurPerUsd)
        val hkdMxn = mxn / max(0.01, safeHkdPerUsd)

        val now = System.currentTimeMillis()
        val timeStr = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(now))
        val label = "En vivo ($timeStr)"

        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
          .putString("rate_usd_mxn_double", mxn.toString())
          .putString("rate_jpy_mxn_double", jpyMxn.toString())
          .putString("rate_eur_mxn_double", eurMxn.toString())
          .putString("rate_hkd_mxn_double", hkdMxn.toString())
          .putString("rate_updated", label)
          .putLong("rate_updated_epoch_ms", now)
          .apply()

        AppLogger.i("ExchangeRates", "Tasas actualizadas en vivo USD=${"%.2f".format(Locale.US, mxn)}")
        FetchedExchangeRates(
          usdToMxn = mxn,
          jpyToMxn = jpyMxn,
          eurToMxn = eurMxn,
          hkdToMxn = hkdMxn,
          label = label,
          updatedEpochMs = now,
          isLive = true
        )
      }
    } catch (e: Exception) {
      AppLogger.w("ExchangeRates", "Fallo de red al consultar divisas", e)
      null
    }
  }
}
