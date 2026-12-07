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
  val label: String,
  val updatedEpochMs: Long,
  val isLive: Boolean
)

/**
 * Helper compartido para refrescar tipos de cambio (MXN / USD / EUR / JPY) usado tanto por
 * `MainViewModel.refreshExchangeRates()` como por la acción manual "Actualizar" del widget de divisas.
 */
object ExchangeRateRepository {

  private const val PREFS_NAME = "flujocontrol_native_prefs"
  private const val DEFAULT_RATES_URL = "https://open.er-api.com/v6/latest/USD"

  @Volatile
  internal var customHttpClientForTests: OkHttpClient? = null

  @Volatile
  internal var customRatesUrlForTests: String? = null

  @Volatile
  internal var lastRefreshInvokeCountForTests: Int = 0

  fun readCachedRates(context: Context): FetchedExchangeRates {
    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val usd = readDoublePref(prefs, "rate_usd_mxn", 20.15)
    val jpy = readDoublePref(prefs, "rate_jpy_mxn", 0.132)
    val eur = readDoublePref(prefs, "rate_eur_mxn", 21.85)
    val label = prefs.getString("rate_updated", "Tasas base offline") ?: "Tasas base offline"
    val epoch = prefs.getLong("rate_updated_epoch_ms", 0L)
    return FetchedExchangeRates(
      usdToMxn = usd,
      jpyToMxn = jpy,
      eurToMxn = eur,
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
        val jpyMxn = mxn / max(1.0, jpyPerUsd)
        val eurMxn = mxn / max(0.01, eurPerUsd)

        val now = System.currentTimeMillis()
        val timeStr = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(now))
        val label = "En vivo ($timeStr)"

        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
          .putString("rate_usd_mxn_double", mxn.toString())
          .putString("rate_jpy_mxn_double", jpyMxn.toString())
          .putString("rate_eur_mxn_double", eurMxn.toString())
          .putString("rate_updated", label)
          .putLong("rate_updated_epoch_ms", now)
          .apply()

        AppLogger.i("ExchangeRates", "Tasas actualizadas en vivo USD=${"%.2f".format(Locale.US, mxn)}")
        FetchedExchangeRates(
          usdToMxn = mxn,
          jpyToMxn = jpyMxn,
          eurToMxn = eurMxn,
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
