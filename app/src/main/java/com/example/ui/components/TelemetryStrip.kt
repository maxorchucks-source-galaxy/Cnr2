package com.example.ui.components

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Process
import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.domain.ExchangeRateRepository
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import com.example.ui.theme.VioletAccent
import java.util.Locale
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

private const val HISTORY_SIZE = 12
private val PROCESS_START_REALTIME_MS = SystemClock.elapsedRealtime()

private data class TelemetrySample(
  val computedCpu: Float,
  val usedMb: Long,
  val availSysGb: Float,
  val computedRamRatio: Float,
  val tempC: Float,
  val formattedSession: String
)

@Composable
fun TelemetryStrip(modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val appContext = remember(context) { context.applicationContext }
  val lifecycleOwner = LocalLifecycleOwner.current

  // Pre-allocated primitive ring buffers (0 List/Array allocations per tick -> 0 GC pressure)
  val cpuHistory = remember { FloatArray(HISTORY_SIZE) }
  val ramHistory = remember { FloatArray(HISTORY_SIZE) }
  val cpuPath = remember { Path() }

  var historyWriteIdx by remember { mutableIntStateOf(0) }
  var sampleCount by remember { mutableIntStateOf(0) }
  var tickVersion by remember { mutableIntStateOf(0) }

  var cpuPercent by remember { mutableFloatStateOf(0.8f) }
  var appRamMb by remember { mutableLongStateOf(0L) }
  var sysFreeRamGb by remember { mutableFloatStateOf(0f) }
  var ramRatio by remember { mutableFloatStateOf(0.18f) }
  var batteryTempC by remember { mutableFloatStateOf(30.0f) }
  var sessionText by remember { mutableStateOf("Uso 1m") }

  LaunchedEffect(lifecycleOwner, appContext) {
    val activityManager = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val memInfo = ActivityManager.MemoryInfo()
    val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
    val cores = max(1, Runtime.getRuntime().availableProcessors())

    lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      var lastCpuMs = Process.getElapsedCpuTime()
      var lastWallMs = SystemClock.elapsedRealtime()

      while (isActive) {
        val currentSamples = sampleCount
        val sample = withContext(Dispatchers.Default) {
          val nowCpuMs = Process.getElapsedCpuTime()
          val nowWallMs = SystemClock.elapsedRealtime()
          val deltaWall = (nowWallMs - lastWallMs).coerceAtLeast(1L)
          val deltaCpu = (nowCpuMs - lastCpuMs).coerceAtLeast(0L)

          val computedCpu = if (currentSamples == 0) {
            1.2f
          } else {
            ((deltaCpu.toFloat() / (deltaWall.toFloat() * cores)) * 100f).coerceIn(0.1f, 100f)
          }
          lastCpuMs = nowCpuMs
          lastWallMs = nowWallMs

          val runtime = Runtime.getRuntime()
          val usedMb = ((runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)).coerceAtLeast(1L)
          val maxMb = (runtime.maxMemory() / (1024L * 1024L)).coerceAtLeast(64L)
          val computedRamRatio = (usedMb.toFloat() / maxMb.toFloat()).coerceIn(0.05f, 1f)

          var availSysGb = 0f
          if (activityManager != null) {
            try {
              activityManager.getMemoryInfo(memInfo)
              availSysGb = memInfo.availMem.toFloat() / (1024f * 1024f * 1024f)
            } catch (_: Exception) {
            }
          }

          val tempC = try {
            val sticky = appContext.registerReceiver(null, batteryFilter)
            val rawTenths = sticky?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) ?: 300
            (rawTenths / 10f).coerceIn(15f, 65f)
          } catch (_: Exception) {
            30.0f
          }

          val activeMs = (nowWallMs - PROCESS_START_REALTIME_MS).coerceAtLeast(0L)
          val totalMinutes = (activeMs / 60_000L).toInt()
          val hours = totalMinutes / 60
          val mins = (totalMinutes % 60).coerceAtLeast(1)
          val formattedSession = if (hours > 0) {
            "Uso ${hours}h ${mins}m"
          } else {
            "Uso ${mins}m"
          }

          TelemetrySample(
            computedCpu = computedCpu,
            usedMb = usedMb,
            availSysGb = availSysGb,
            computedRamRatio = computedRamRatio,
            tempC = tempC,
            formattedSession = formattedSession
          )
        }

        // Aplicar cambios de estado de Compose estrictamente en Main Thread
        val idx = historyWriteIdx
        cpuHistory[idx] = sample.computedCpu
        ramHistory[idx] = sample.computedRamRatio
        historyWriteIdx = (idx + 1) % HISTORY_SIZE
        if (sampleCount < HISTORY_SIZE) {
          sampleCount += 1
        }

        cpuPercent = sample.computedCpu
        appRamMb = sample.usedMb
        sysFreeRamGb = sample.availSysGb
        ramRatio = sample.computedRamRatio
        batteryTempC = sample.tempC
        sessionText = sample.formattedSession
        tickVersion += 1

        withContext(Dispatchers.Default) {
          delay(3000L)
        }
      }
    }
  }

  val cpuColor = when {
    cpuPercent < 15f -> EmeraldAccent
    cpuPercent <= 40f -> AmberAccent
    else -> RoseAccent
  }

  val tempColor = when {
    batteryTempC < 37f -> EmeraldAccent
    batteryTempC <= 40f -> AmberAccent
    else -> RoseAccent
  }

  Surface(
    modifier = modifier
      .fillMaxWidth()
      .height(26.dp)
      .testTag("telemetry_strip"),
    shape = RoundedCornerShape(8.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 8.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      // 1) CPU Indicator + Semaphore Dot + 12-sample Sparkline
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        Box(
          modifier = Modifier
            .size(6.dp)
            .clip(CircleShape)
            .background(cpuColor)
        )
        Text(
          text = String.format(Locale.US, "CPU %.1f%%", cpuPercent),
          fontSize = 11.sp,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          softWrap = false,
          overflow = TextOverflow.Clip
        )
        Canvas(
          modifier = Modifier
            .width(28.dp)
            .height(12.dp)
        ) {
          // Read tickVersion so Canvas redraws on each 3s sample
          val version = tickVersion
          if (version >= 0 && sampleCount > 0) {
            cpuPath.reset()
            val count = sampleCount
            val startIdx = if (count < HISTORY_SIZE) 0 else historyWriteIdx
            val stepX = if (count > 1) size.width / (HISTORY_SIZE - 1).toFloat() else size.width
            for (i in 0 until count) {
              val ringIdx = (startIdx + i) % HISTORY_SIZE
              val v = (cpuHistory[ringIdx] / 50f).coerceIn(0.08f, 1f)
              val x = i * stepX
              val y = size.height - (v * (size.height - 2f)) - 1f
              if (i == 0) {
                cpuPath.moveTo(x, y)
              } else {
                cpuPath.lineTo(x, y)
              }
            }
            if (count == 1) {
              cpuPath.lineTo(size.width, size.height * 0.75f)
            }
            drawPath(
              path = cpuPath,
              color = cpuColor,
              style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
          }
        }
      }

      // 2) RAM Indicator + Micro Progress/Sparkline Bar in Canvas
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
      ) {
        val ramLabel = if (sysFreeRamGb > 0.1f) {
          String.format(Locale.US, "RAM %dM/%.1fG", appRamMb, sysFreeRamGb)
        } else {
          "RAM ${appRamMb}MB"
        }
        Text(
          text = ramLabel,
          fontSize = 11.sp,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          softWrap = false,
          overflow = TextOverflow.Clip
        )
        val trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        Canvas(
          modifier = Modifier
            .width(20.dp)
            .height(6.dp)
        ) {
          val version = tickVersion
          if (version >= 0) {
            drawRoundRect(
              color = trackColor,
              topLeft = Offset.Zero,
              size = size,
              cornerRadius = CornerRadius(4f, 4f)
            )
            drawRoundRect(
              color = BluePrimaryDark,
              topLeft = Offset.Zero,
              size = Size(size.width * ramRatio.coerceIn(0.12f, 1f), size.height),
              cornerRadius = CornerRadius(4f, 4f)
            )
          }
        }
      }

      // 3) TEMP Indicator
      Text(
        text = String.format(Locale.US, "%.1f°C", batteryTempC),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        color = tempColor,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip
      )

      // 4) USO Session Active Time Indicator
      Text(
        text = sessionText,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip
      )
    }
  }
}

@Composable
fun CurrencyTickerStrip(
  rates: com.example.viewmodel.ExchangeRatesState,
  onRefresh: () -> Unit,
  onOpenCurrencyHistory: () -> Unit,
  modifier: Modifier = Modifier,
  visibleCurrencies: Set<String> = ExchangeRateRepository.DEFAULT_BANNER_CURRENCIES
) {
  val orderedVisible = ExchangeRateRepository.BANNER_SUPPORTED_CURRENCIES.filter { it in visibleCurrencies }
  if (orderedVisible.isEmpty()) return

  val isCompact = orderedVisible.size >= 4
  val rowHorizontalPadding = if (isCompact) 5.dp else 8.dp
  val labelFontSp = if (isCompact) 9.sp else 11.sp
  val rateFontSp = if (isCompact) 9.5.sp else 11.sp
  val pillFontSp = if (isCompact) 8.sp else 8.5.sp
  val ratesSpacing = if (isCompact) 6.dp else 10.dp

  Surface(
    modifier = modifier
      .fillMaxWidth()
      .height(26.dp)
      .clip(RoundedCornerShape(8.dp))
      .testTag("currency_ticker_strip"),
    shape = RoundedCornerShape(8.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    border = BorderStroke(0.8.dp, BluePrimaryDark.copy(alpha = 0.45f)),
    onClick = onOpenCurrencyHistory
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = rowHorizontalPadding),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      // Live status indicator + label
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
      ) {
        Box(
          modifier = Modifier
            .size(6.dp)
            .clip(CircleShape)
            .background(if (rates.isLoading) AmberAccent else if (rates.isLive) EmeraldAccent else BluePrimaryDark)
        )
        Text(
          text = "DIVISAS",
          fontSize = labelFontSp,
          fontWeight = FontWeight.ExtraBold,
          color = BluePrimaryDark,
          maxLines = 1,
          softWrap = false
        )
      }

      // Dynamic currency list (centered when it fits, horizontally scrollable under large font scales)
      Box(
        modifier = Modifier
          .weight(1f)
          .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center
      ) {
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(ratesSpacing),
          verticalAlignment = Alignment.CenterVertically
        ) {
          orderedVisible.forEach { code ->
            val (labelText, accent) = when (code) {
              "USD" -> String.format(Locale.US, "USD $%.2f", rates.usdToMxn) to EmeraldAccent
              "JPY" -> String.format(Locale.US, "100¥ $%.2f", rates.jpyToMxn * 100.0) to AmberAccent
              "EUR" -> String.format(Locale.US, "EUR $%.2f", rates.eurToMxn) to VioletAccent
              "HKD" -> String.format(Locale.US, "HK\$ $%.2f", rates.hkdToMxn) to CyanAccent
              else -> return@forEach
            }
            Text(
              text = labelText,
              fontSize = rateFontSp,
              fontWeight = FontWeight.Bold,
              color = accent,
              maxLines = 1,
              softWrap = false,
              overflow = TextOverflow.Clip,
              modifier = Modifier.testTag("currency_ticker_item_$code")
            )
          }
        }
      }

      // Quick refresh pill
      Surface(
        shape = RoundedCornerShape(6.dp),
        color = BluePrimaryDark.copy(alpha = 0.16f),
        onClick = onRefresh
      ) {
        Text(
          text = if (rates.isLoading) "..." else "↻ Hist.",
          fontSize = pillFontSp,
          fontWeight = FontWeight.ExtraBold,
          color = BluePrimaryDark,
          maxLines = 1,
          softWrap = false,
          modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
        )
      }
    }
  }
}

