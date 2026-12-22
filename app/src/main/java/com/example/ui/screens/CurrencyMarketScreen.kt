package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.security.SafeUrlOpener
import com.example.domain.FinancialEngine
import com.example.domain.Money
import com.example.ui.components.FlujoAmoledCard
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.BluePrimaryDark
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.EmeraldAccent
import com.example.ui.theme.RoseAccent
import com.example.ui.theme.VioletAccent
import com.example.viewmodel.CurrencyHistoryPoint
import com.example.viewmodel.FlujoUiState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CurrencyMarketScreen(
  state: FlujoUiState,
  onBack: () -> Unit,
  onRefreshLiveRates: () -> Unit,
  onFetchHistory: (currency: String, period: String) -> Unit
) {
  BackHandler { onBack() }

  val context = LocalContext.current
  val rates = state.exchangeRates
  val historyState = state.currencyHistory

  var selectedCurrency by remember { mutableStateOf(historyState.currency.ifBlank { "USD" }) }
  var selectedPeriod by remember { mutableStateOf(historyState.period.ifBlank { "1M" }) }
  var showGoogleFinanceWebView by remember { mutableStateOf(false) }

  // Multi-currency interactive calculator state
  var calcAmountInput by remember { mutableStateOf("100") }
  var calcDirectionToMxn by remember { mutableStateOf(true) } // true: Foreign -> MXN, false: MXN -> Foreign

  LaunchedEffect(selectedCurrency, selectedPeriod) {
    onFetchHistory(selectedCurrency, selectedPeriod)
  }

  val points = historyState.points
  var inspectedIndex by remember(points) {
    mutableIntStateOf((points.size - 1).coerceAtLeast(0))
  }

  val isJpy100 = selectedCurrency == "JPY"
  val multiplier = if (isJpy100) 100.0 else 1.0
  val unitLabel = when (selectedCurrency) {
    "JPY" -> "100 JPY → MXN"
    "EUR" -> "1 EUR → MXN"
    "HKD" -> "1 HKD → MXN"
    else -> "1 USD → MXN"
  }
  val googleFinancePair = when (selectedCurrency) {
    "JPY" -> "JPY-MXN"
    "EUR" -> "EUR-MXN"
    "HKD" -> "HKD-MXN"
    else -> "USD-MXN"
  }
  val googleFinanceUrl = "https://www.google.com/finance/quote/$googleFinancePair"

  val currentSpotUnit = when (selectedCurrency) {
    "JPY" -> rates.jpyToMxn * 100.0
    "EUR" -> rates.eurToMxn
    "HKD" -> rates.hkdToMxn
    else -> rates.usdToMxn
  }

  val firstVal = (points.firstOrNull()?.rateToMxn ?: (currentSpotUnit / multiplier)) * multiplier
  val lastVal = (points.lastOrNull()?.rateToMxn ?: (currentSpotUnit / multiplier)) * multiplier
  val inspectedPoint = points.getOrNull(inspectedIndex.coerceIn(0, (points.size - 1).coerceAtLeast(0)))
  val displayedRate = (inspectedPoint?.rateToMxn?.times(multiplier)) ?: currentSpotUnit
  val displayedDateLabel = inspectedPoint?.dateLabel ?: "Tiempo real"

  val deltaAbs = lastVal - firstVal
  val deltaPct = if (firstVal > 0.0001) ((lastVal - firstVal) / firstVal) * 100.0 else 0.0
  val minRate = points.minOfOrNull { it.rateToMxn * multiplier } ?: currentSpotUnit
  val maxRate = points.maxOfOrNull { it.rateToMxn * multiplier } ?: currentSpotUnit
  val avgRate = if (points.isNotEmpty()) points.map { it.rateToMxn * multiplier }.average() else currentSpotUnit

  val accentColor = when (selectedCurrency) {
    "JPY" -> AmberAccent
    "EUR" -> VioletAccent
    "HKD" -> CyanAccent
    else -> EmeraldAccent
  }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 16.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp)
  ) {
    item { Spacer(modifier = Modifier.height(4.dp)) }

    // 1. TOP NAVIGATION & LIVE HEADER
    item {
      FlujoAmoledCard(
        borderColor = accentColor.copy(alpha = 0.55f),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(14.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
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
              IconButton(
                onClick = onBack,
                modifier = Modifier
                  .size(38.dp)
                  .clip(RoundedCornerShape(10.dp))
                  .background(MaterialTheme.colorScheme.surfaceVariant)
                  .testTag("back_from_currency_history_btn")
              ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Regresar")
              }
              Column {
                Text(
                  text = "Mercado Internacional de Divisas",
                  fontWeight = FontWeight.ExtraBold,
                  fontSize = 15.sp
                )
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                  Text(
                    text = "${historyState.sourceLabel} • ${rates.lastUpdated}",
                    fontSize = 11.sp,
                    color = if (rates.isLive && !historyState.isSynthetic) EmeraldAccent else MaterialTheme.colorScheme.onSurfaceVariant
                  )
                  if (historyState.isSynthetic) {
                    Surface(
                      shape = RoundedCornerShape(6.dp),
                      color = AmberAccent.copy(alpha = 0.18f),
                      border = BorderStroke(1.dp, AmberAccent.copy(alpha = 0.65f)),
                      modifier = Modifier.testTag("currency_synthetic_badge")
                    ) {
                      Text(
                        text = "ESTIMADO",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AmberAccent,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                      )
                    }
                  }
                }
              }
            }

            Button(
              onClick = {
                onRefreshLiveRates()
                onFetchHistory(selectedCurrency, selectedPeriod)
              },
              colors = ButtonDefaults.buttonColors(containerColor = BluePrimaryDark, contentColor = Color.White),
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
              modifier = Modifier
                .height(36.dp)
                .testTag("currency_history_refresh_btn")
            ) {
              Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
              Spacer(modifier = Modifier.width(5.dp))
              Text(
                text = if (rates.isLoading || historyState.isLoading) "Sincronizando..." else "Actualizar",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
              )
            }
          }

          // Quick Live Ticker Cards for USD, 100 JPY, EUR, HKD (siempre visibles todas)
          Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              LivePairSelectorCard(
                title = "USD / MXN",
                subtitle = "Dólar EE.UU.",
                value = FinancialEngine.money(rates.usdToMxn),
                selected = selectedCurrency == "USD",
                color = EmeraldAccent,
                onClick = { selectedCurrency = "USD" },
                modifier = Modifier
                  .weight(1f)
                  .testTag("currency_history_card_USD")
              )
              LivePairSelectorCard(
                title = "100 JPY / MXN",
                subtitle = "Yen Japonés",
                value = FinancialEngine.money(rates.jpyToMxn * 100.0),
                selected = selectedCurrency == "JPY",
                color = AmberAccent,
                onClick = { selectedCurrency = "JPY" },
                modifier = Modifier
                  .weight(1f)
                  .testTag("currency_history_card_JPY")
              )
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              LivePairSelectorCard(
                title = "EUR / MXN",
                subtitle = "Euro",
                value = FinancialEngine.money(rates.eurToMxn),
                selected = selectedCurrency == "EUR",
                color = VioletAccent,
                onClick = { selectedCurrency = "EUR" },
                modifier = Modifier
                  .weight(1f)
                  .testTag("currency_history_card_EUR")
              )
              LivePairSelectorCard(
                title = "HKD / MXN",
                subtitle = "Dólar Hong Kong (HK\$)",
                value = FinancialEngine.money(rates.hkdToMxn),
                selected = selectedCurrency == "HKD",
                color = CyanAccent,
                onClick = { selectedCurrency = "HKD" },
                modifier = Modifier
                  .weight(1f)
                  .testTag("currency_history_card_HKD")
              )
            }
          }
        }
      }
    }

    // 2. INTERACTIVE CHART & PERIOD SELECTOR CARD
    item {
      FlujoAmoledCard(
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
          ) {
            Column {
              Text(
                text = "$unitLabel ($googleFinancePair)",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = accentColor
              )
              Text(
                text = "${FinancialEngine.money(displayedRate)} MXN",
                fontSize = 24.sp,
                fontWeight = FontWeight.ExtraBold
              )
              Text(
                text = "Fecha seleccionada: $displayedDateLabel",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }

            Column(horizontalAlignment = Alignment.End) {
              val isUp = deltaAbs >= 0.0
              val badgeColor = if (isUp) EmeraldAccent else RoseAccent
              Surface(
                shape = RoundedCornerShape(8.dp),
                color = badgeColor.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f))
              ) {
                val sign = if (isUp) "+" else ""
                Text(
                  text = String.format(Locale.US, "%s%.2f (%s%.2f%%)", sign, deltaAbs, sign, deltaPct),
                  fontSize = 11.sp,
                  fontWeight = FontWeight.ExtraBold,
                  color = badgeColor,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
              }
              Spacer(modifier = Modifier.height(4.dp))
              Text(
                text = "Periodo: $selectedPeriod",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          // Period Selector Chips (1D, 5D, 1M, 6M, 1A, 5A)
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            listOf(
              "1D" to "1 Día",
              "5D" to "5 Días",
              "1M" to "1 Mes",
              "6M" to "6 Meses",
              "1A" to "1 Año",
              "5A" to "5 Años"
            ).forEach { (code, label) ->
              val selected = selectedPeriod == code
              FilterChip(
                selected = selected,
                onClick = { selectedPeriod = code },
                label = {
                  Text(
                    text = label,
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                  )
                },
                colors = FilterChipDefaults.filterChipColors(
                  selectedContainerColor = accentColor.copy(alpha = 0.22f),
                  selectedLabelColor = accentColor
                )
              )
            }
          }

          // Interactive Touch & Drag Canvas Chart
          InteractiveCurrencyChart(
            points = points,
            multiplier = multiplier,
            selectedIndex = inspectedIndex,
            onSelectIndex = { inspectedIndex = it },
            accentColor = accentColor
          )

          Text(
            text = "💡 Toca o desliza el dedo sobre la gráfica para inspeccionar el tipo de cambio exacto por fecha/hora.",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )

          // Period Statistics Row (Mínimo, Promedio, Máximo, Rango)
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            StatMiniBox(
              label = "Mínimo ($selectedPeriod)",
              value = FinancialEngine.money(minRate),
              color = EmeraldAccent,
              modifier = Modifier.weight(1f)
            )
            StatMiniBox(
              label = "Promedio ($selectedPeriod)",
              value = FinancialEngine.money(avgRate),
              color = BluePrimaryDark,
              modifier = Modifier.weight(1f)
            )
            StatMiniBox(
              label = "Máximo ($selectedPeriod)",
              value = FinancialEngine.money(maxRate),
              color = AmberAccent,
              modifier = Modifier.weight(1f)
            )
          }
        }
      }
    }

    // 3. GOOGLE FINANCE DIRECT VIEW & EXTERNAL LAUNCHER CARD
    item {
      FlujoAmoledCard(
        borderColor = BluePrimaryDark.copy(alpha = 0.55f),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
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
              Icon(Icons.Default.Language, contentDescription = null, tint = BluePrimaryDark)
              Column {
                Text(
                  text = "Cotización Directa en Google Finance ($googleFinancePair)",
                  fontWeight = FontWeight.ExtraBold,
                  fontSize = 14.sp
                )
                Text(
                  text = "Consulta la pizarra internacional en vivo de Google Finance sin salir de la app o en tu navegador",
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Button(
              onClick = { showGoogleFinanceWebView = !showGoogleFinanceWebView },
              colors = ButtonDefaults.buttonColors(containerColor = BluePrimaryDark, contentColor = Color.White),
              modifier = Modifier
                .weight(1f)
                .testTag("toggle_google_finance_webview_btn")
            ) {
              Icon(Icons.AutoMirrored.Filled.ShowChart, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(
                text = if (showGoogleFinanceWebView) "Ocultar vista Google Finance" else "Ver Google Finance aquí",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
              )
            }

            OutlinedButton(
              onClick = {
                SafeUrlOpener.openSafeExternalHttps(context, googleFinanceUrl)
              },
              modifier = Modifier.weight(1f)
            ) {
              Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Abrir Google Finance", fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
          }

          if (showGoogleFinanceWebView) {
            Surface(
              modifier = Modifier
                .fillMaxWidth()
                .height(380.dp)
                .clip(RoundedCornerShape(12.dp)),
              shape = RoundedCornerShape(12.dp),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
              GoogleFinanceEmbeddedWebView(url = googleFinanceUrl)
            }
          }
        }
      }
    }

    // 4. INTERACTIVE MULTI-CURRENCY CALCULATOR
    item {
      FlujoAmoledCard(
        borderColor = EmeraldAccent.copy(alpha = 0.45f),
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Icon(Icons.Default.Calculate, contentDescription = null, tint = EmeraldAccent)
            Column {
              Text(
                text = "Calculadora Cambiaria en Tiempo Real",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp
              )
              Text(
                text = "Simula compras, preventas o envíos con la tasa actual o el punto seleccionado en la gráfica",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            OutlinedTextField(
              value = calcAmountInput,
              onValueChange = { calcAmountInput = it },
              label = {
                Text(
                  if (calcDirectionToMxn) "Monto en $selectedCurrency" else "Monto en MXN ($)"
                )
              },
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
              modifier = Modifier.weight(1f),
              singleLine = true
            )

            OutlinedButton(
              onClick = { calcDirectionToMxn = !calcDirectionToMxn },
              modifier = Modifier.height(52.dp)
            ) {
              Icon(Icons.Default.SwapHoriz, contentDescription = "Invertir conversión")
              Spacer(modifier = Modifier.width(4.dp))
              Text(
                if (calcDirectionToMxn) "$selectedCurrency → MXN" else "MXN → $selectedCurrency",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
              )
            }
          }

          val inputVal = Money.parseDecimalInput(calcAmountInput) ?: 0.0
          val rawUnitRate = when (selectedCurrency) {
            "JPY" -> rates.jpyToMxn
            "EUR" -> rates.eurToMxn
            "HKD" -> rates.hkdToMxn
            else -> rates.usdToMxn
          }.coerceAtLeast(0.0001)
          val inspectedRawRate = (inspectedPoint?.rateToMxn ?: rawUnitRate).coerceAtLeast(0.0001)

          val spotResult = if (calcDirectionToMxn) inputVal * rawUnitRate else inputVal / rawUnitRate
          val chartResult = if (calcDirectionToMxn) inputVal * inspectedRawRate else inputVal / inspectedRawRate

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Surface(
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(10.dp),
              color = EmeraldAccent.copy(alpha = 0.14f),
              border = BorderStroke(1.dp, EmeraldAccent.copy(alpha = 0.45f))
            ) {
              Column(modifier = Modifier.padding(10.dp)) {
                Text("A tasa actual en vivo", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                  text = if (calcDirectionToMxn) {
                    "${FinancialEngine.money(spotResult)} MXN"
                  } else {
                    String.format(Locale.US, "%.2f %s", spotResult, selectedCurrency)
                  },
                  fontSize = 14.sp,
                  fontWeight = FontWeight.ExtraBold,
                  color = EmeraldAccent
                )
              }
            }

            Surface(
              modifier = Modifier.weight(1f),
              shape = RoundedCornerShape(10.dp),
              color = accentColor.copy(alpha = 0.14f),
              border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
            ) {
              Column(modifier = Modifier.padding(10.dp)) {
                Text("En fecha gráfica ($displayedDateLabel)", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                  text = if (calcDirectionToMxn) {
                    "${FinancialEngine.money(chartResult)} MXN"
                  } else {
                    String.format(Locale.US, "%.2f %s", chartResult, selectedCurrency)
                  },
                  fontSize = 14.sp,
                  fontWeight = FontWeight.ExtraBold,
                  color = accentColor
                )
              }
            }
          }
        }
      }
    }

    // 5. HISTORICAL CLOSING TABLE
    item {
      FlujoAmoledCard(
        cornerRadius = 18.dp,
        contentPadding = PaddingValues(16.dp)
      ) {
        Column(
          modifier = Modifier.fillMaxWidth(),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Text(
            text = "Historial Detallado de Cierres ($unitLabel • $selectedPeriod)",
            fontWeight = FontWeight.ExtraBold,
            fontSize = 14.sp
          )
          Text(
            text = "Últimos registros del periodo seleccionado con variación respecto al inicio del rango",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )

          HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

          val recentSlice = remember(points) { points.takeLast(12).reversed() }
          recentSlice.forEachIndexed { idx, pt ->
            val scaledVal = pt.rateToMxn * multiplier
            val diffFromStart = scaledVal - firstVal
            val pctFromStart = if (firstVal > 0.0001) (diffFromStart / firstVal) * 100.0 else 0.0
            val isPositive = diffFromStart >= 0.0

            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                Box(
                  modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (idx == 0) accentColor else MaterialTheme.colorScheme.outline)
                )
                Text(
                  text = pt.dateLabel,
                  fontSize = 12.sp,
                  fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.Medium
                )
              }

              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
              ) {
                Text(
                  text = "${FinancialEngine.money(scaledVal)} MXN",
                  fontSize = 12.sp,
                  fontWeight = FontWeight.ExtraBold
                )
                val sign = if (isPositive) "+" else ""
                Text(
                  text = String.format(Locale.US, "%s%.2f%%", sign, pctFromStart),
                  fontSize = 11.sp,
                  fontWeight = FontWeight.Bold,
                  color = if (isPositive) EmeraldAccent else RoseAccent
                )
              }
            }
            if (idx < recentSlice.lastIndex) {
              HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
            }
          }
        }
      }
    }

    item { Spacer(modifier = Modifier.height(72.dp)) }
  }
}

@Composable
private fun LivePairSelectorCard(
  title: String,
  subtitle: String,
  value: String,
  selected: Boolean,
  color: Color,
  onClick: () -> Unit,
  modifier: Modifier = Modifier
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(12.dp),
    color = if (selected) color.copy(alpha = 0.20f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) color else MaterialTheme.colorScheme.outline),
    onClick = onClick
  ) {
    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
      Text(title, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = color, maxLines = 1)
      Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
      Spacer(modifier = Modifier.height(2.dp))
      Text(value, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
  }
}

@Composable
private fun StatMiniBox(
  label: String,
  value: String,
  color: Color,
  modifier: Modifier = Modifier
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(10.dp),
    color = color.copy(alpha = 0.12f),
    border = BorderStroke(1.dp, color.copy(alpha = 0.4f))
  ) {
    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
      Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
      Text(value, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = color, maxLines = 1)
    }
  }
}

@Composable
private fun InteractiveCurrencyChart(
  points: List<CurrencyHistoryPoint>,
  multiplier: Double,
  selectedIndex: Int,
  onSelectIndex: (Int) -> Unit,
  accentColor: Color
) {
  val linePath = remember { Path() }
  val fillPath = remember { Path() }
  val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
  val crosshairColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)

  Surface(
    modifier = Modifier
      .fillMaxWidth()
      .height(210.dp),
    shape = RoundedCornerShape(14.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
  ) {
    if (points.isEmpty()) {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("Cargando serie histórica...", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    } else {
      Canvas(
        modifier = Modifier
          .fillMaxSize()
          .padding(horizontal = 12.dp, vertical = 14.dp)
          .pointerInput(points.size) {
            detectTapGestures { offset ->
              if (points.size > 1 && size.width > 0) {
                val ratio = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                val idx = (ratio * (points.size - 1)).roundToInt().coerceIn(0, points.size - 1)
                onSelectIndex(idx)
              }
            }
          }
          .pointerInput(points.size) {
            detectHorizontalDragGestures { change, _ ->
              change.consume()
              if (points.size > 1 && size.width > 0) {
                val ratio = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                val idx = (ratio * (points.size - 1)).roundToInt().coerceIn(0, points.size - 1)
                onSelectIndex(idx)
              }
            }
          }
      ) {
        val values = points.map { (it.rateToMxn * multiplier).toFloat() }
        val minV = values.minOrNull() ?: 1f
        val maxV = values.maxOrNull() ?: (minV + 1f)
        val span = max(0.0001f, maxV - minV)

        // Draw 3 horizontal reference grid lines
        for (g in 0..2) {
          val y = size.height * (g / 2f)
          drawLine(
            color = gridColor,
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = 1.dp.toPx()
          )
        }

        linePath.reset()
        fillPath.reset()

        val stepX = if (values.size > 1) size.width / (values.size - 1).toFloat() else size.width
        var selectedX = 0f
        var selectedY = 0f
        val safeSelected = selectedIndex.coerceIn(0, values.size - 1)

        values.forEachIndexed { index, v ->
          val norm = ((v - minV) / span).coerceIn(0f, 1f)
          val x = index * stepX
          val y = size.height - (norm * (size.height - 12f)) - 6f
          if (index == 0) {
            linePath.moveTo(x, y)
            fillPath.moveTo(x, size.height)
            fillPath.lineTo(x, y)
          } else {
            linePath.lineTo(x, y)
            fillPath.lineTo(x, y)
          }
          if (index == safeSelected) {
            selectedX = x
            selectedY = y
          }
        }

        fillPath.lineTo(size.width, size.height)
        fillPath.close()

        drawPath(
          path = fillPath,
          brush = Brush.verticalGradient(
            colors = listOf(
              accentColor.copy(alpha = 0.32f),
              accentColor.copy(alpha = 0.02f)
            )
          )
        )

        drawPath(
          path = linePath,
          color = accentColor,
          style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // Crosshair vertical line & highlighted point
        drawLine(
          color = crosshairColor,
          start = Offset(selectedX, 0f),
          end = Offset(selectedX, size.height),
          strokeWidth = 1.2.dp.toPx()
        )
        drawCircle(
          color = Color.White,
          radius = 6.dp.toPx(),
          center = Offset(selectedX, selectedY)
        )
        drawCircle(
          color = accentColor,
          radius = 4.5.dp.toPx(),
          center = Offset(selectedX, selectedY)
        )
      }
    }
  }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun GoogleFinanceEmbeddedWebView(url: String) {
  AndroidView(
    modifier = Modifier.fillMaxSize(),
    factory = { ctx ->
      WebView(ctx).apply {
        setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
        overScrollMode = android.view.View.OVER_SCROLL_NEVER
        settings.apply {
          javaScriptEnabled = true
          domStorageEnabled = false
          allowFileAccess = false
          allowContentAccess = false
          @Suppress("DEPRECATION")
          allowFileAccessFromFileURLs = false
          @Suppress("DEPRECATION")
          allowUniversalAccessFromFileURLs = false
          mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
          setSupportMultipleWindows(false)
          javaScriptCanOpenWindowsAutomatically = false
          saveFormData = false
          loadWithOverviewMode = true
          useWideViewPort = true
          cacheMode = WebSettings.LOAD_NO_CACHE
        }
        webViewClient = object : WebViewClient() {
          override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val uri = request?.url ?: return true
            val isAllowed = uri.scheme == "https" &&
              (uri.host == "www.google.com" || uri.host == "google.com") &&
              (uri.path?.startsWith("/finance") == true)
            return if (isAllowed) {
              false
            } else {
              if (uri.scheme == "https") {
                SafeUrlOpener.openSafeExternalHttps(ctx, uri.toString())
              }
              true
            }
          }
        }
        loadUrl(url)
      }
    },
    update = { webView ->
      if (webView.url != url) {
        webView.loadUrl(url)
      }
    }
  )
}
