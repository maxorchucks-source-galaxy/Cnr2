package com.example.domain

import com.example.data.local.AccountEntity
import com.example.data.local.MovementEntity
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

object HtmlReportGenerator {

  const val CSP_HEADER = "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; object-src 'none'; base-uri 'none'; form-action 'none';"

  fun generateExecutiveHtmlReport(
    userName: String,
    periodLabel: String,
    initialStartDate: String,
    initialEndDate: String,
    selectedAccountName: String,
    accounts: List<AccountEntity>,
    movements: List<MovementEntity>,
    metrics: FinancialMetrics,
    advice: List<AdviceItem>
  ): String {
    val accountMap = accounts.associateBy { it.id }

    val movJsonArray = JSONArray()
    movements.sortedBy { it.date }.forEach { m ->
      val obj = JSONObject()
      obj.put("id", m.id)
      obj.put("date", m.date)
      obj.put("type", m.type)
      obj.put("typeLabel", FinancialEngine.movementTypeLabel(m.type))
      obj.put("title", m.title)
      obj.put("category", m.category)
      obj.put("accountName", accountMap[m.accountId]?.name ?: "Cuenta")
      obj.put("amount", m.amount)
      movJsonArray.put(obj)
    }

    // Prevent script breakouts or unescaped HTML tags inside the embedded JSON literal
    val safeJsonMovements = movJsonArray.toString()
      .replace("</", "<\\/")
      .replace("<", "\\u003c")
      .replace(">", "\\u003e")

    val proj3Months = metrics.liquid + ((metrics.incM - metrics.expM) * 3.0)
    val proj6Months = metrics.liquid + ((metrics.incM - metrics.expM) * 6.0)

    val tipsHtml = buildString {
      advice.forEach { tip ->
        val badgeColor = when (tip.level) {
          "danger" -> "#dc2626"
          "warn" -> "#d97706"
          "good" -> "#059669"
          else -> "#2563eb"
        }
        append(
          """
          <div class="advice-item" style="border-left: 4px solid $badgeColor;">
            <div class="advice-title">${escapeHtml(tip.title)}</div>
            <div class="advice-body">${escapeHtml(tip.body)}</div>
          </div>
          """.trimIndent()
        )
      }
    }

    val safeStartDate = escapeHtml(initialStartDate)
    val safeEndDate = escapeHtml(initialEndDate)

    return """
<!DOCTYPE html>
<html lang="es">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; object-src 'none'; base-uri 'none'; form-action 'none';" />
  <meta name="referrer" content="no-referrer" />
  <title>Reporte Ejecutivo — FlujoControl Pro</title>
  <style>
    * { box-sizing: border-box; margin: 0; padding: 0; }
    body {
      background: #FFFFFF;
      color: #0F172A;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif;
      line-height: 1.5;
      padding: 28px;
      max-width: 1180px;
      margin: 0 auto;
    }
    .header {
      display: flex;
      justify-content: space-between;
      align-items: flex-start;
      border-bottom: 2px solid #0F172A;
      padding-bottom: 16px;
      margin-bottom: 20px;
      flex-wrap: wrap;
      gap: 12px;
    }
    .brand-title { font-size: 24px; font-weight: 800; color: #0F172A; letter-spacing: -0.5px; }
    .brand-sub { font-size: 13px; color: #475569; margin-top: 2px; }
    .toolbar {
      background: #F8FAFC;
      border: 1px solid #E2E8F0;
      border-radius: 12px;
      padding: 14px 16px;
      margin-bottom: 22px;
      display: flex;
      flex-wrap: wrap;
      gap: 12px;
      align-items: center;
      justify-content: space-between;
    }
    .date-controls { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; }
    .date-controls label { font-size: 12px; font-weight: 700; color: #334155; }
    .date-controls input[type="date"], .search-input {
      border: 1px solid #CBD5E1;
      border-radius: 8px;
      padding: 6px 10px;
      font-size: 13px;
      background: #FFFFFF;
      color: #0F172A;
    }
    .btn {
      border: 1px solid #CBD5E1;
      background: #FFFFFF;
      color: #0F172A;
      padding: 6px 12px;
      border-radius: 8px;
      font-size: 12px;
      font-weight: 600;
      cursor: pointer;
    }
    .btn:hover { background: #F1F5F9; }
    .btn-primary {
      background: #2563EB;
      color: #FFFFFF;
      border-color: #2563EB;
    }
    .btn-primary:hover { background: #1D4ED8; }
    .badge-group {
      font-size: 12px;
      font-weight: 700;
      color: #1E40AF;
      background: #DBEAFE;
      padding: 4px 10px;
      border-radius: 999px;
    }
    .kpi-grid {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(175px, 1fr));
      gap: 12px;
      margin-bottom: 24px;
    }
    .kpi-card {
      background: #FFFFFF;
      border: 1px solid #E2E8F0;
      border-radius: 12px;
      padding: 14px;
    }
    .kpi-label { font-size: 11px; font-weight: 700; text-transform: uppercase; color: #64748B; }
    .kpi-val { font-size: 20px; font-weight: 800; margin-top: 4px; }
    .kpi-sub { font-size: 11px; color: #64748B; margin-top: 2px; }
    .inc { color: #059669; }
    .exp { color: #DC2626; }
    .blue { color: #2563EB; }
    .charts-grid {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(340px, 1fr));
      gap: 18px;
      margin-bottom: 24px;
    }
    .card {
      background: #FFFFFF;
      border: 1px solid #E2E8F0;
      border-radius: 12px;
      padding: 16px;
      margin-bottom: 20px;
    }
    .card-title {
      font-size: 15px;
      font-weight: 800;
      color: #0F172A;
      margin-bottom: 12px;
      display: flex;
      justify-content: space-between;
      align-items: center;
    }
    canvas { width: 100%; height: 250px; display: block; }
    .two-col {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
      gap: 18px;
      margin-bottom: 20px;
    }
    .advice-item {
      background: #F8FAFC;
      padding: 10px 12px;
      border-radius: 8px;
      margin-bottom: 8px;
      border: 1px solid #E2E8F0;
    }
    .advice-title { font-size: 13px; font-weight: 700; color: #0F172A; }
    .advice-body { font-size: 12px; color: #475569; margin-top: 2px; }
    table {
      width: 100%;
      border-collapse: collapse;
      font-size: 13px;
    }
    th, td {
      border-bottom: 1px solid #E2E8F0;
      padding: 9px 8px;
      text-align: left;
    }
    th {
      font-size: 11px;
      text-transform: uppercase;
      color: #475569;
      background: #F8FAFC;
      font-weight: 700;
    }
    .text-right { text-align: right; }
    @media print {
      .no-print { display: none !important; }
      body { padding: 10px; }
    }
  </style>
</head>
<body>
  <div class="header">
    <div>
      <div class="brand-title">FlujoControl Pro — Reporte Financiero Ejecutivo</div>
      <div class="brand-sub">Titular: ${escapeHtml(userName.ifBlank { "Usuario Principal" })} • Cuenta: ${escapeHtml(selectedAccountName)} • Periodo base: ${escapeHtml(periodLabel)}</div>
    </div>
    <div style="text-align: right;">
      <div style="font-size: 12px; color: #475569;">Generado el ${escapeHtml(FinancialEngine.todayISO())}</div>
      <button class="btn btn-primary no-print" style="margin-top: 6px;" onclick="window.print()">Imprimir / Guardar PDF</button>
    </div>
  </div>

  <div class="toolbar no-print">
    <div class="date-controls">
      <label>Desde:</label>
      <input type="date" id="startDate" value="$safeStartDate" onchange="updateReport()" />
      <label>Hasta:</label>
      <input type="date" id="endDate" value="$safeEndDate" onchange="updateReport()" />
      <span id="groupingBadge" class="badge-group">Agrupación automática</span>
    </div>
    <div class="date-controls">
      <button class="btn" onclick="quickRange(30)">Últimos 30 días</button>
      <button class="btn" onclick="quickRange(90)">Últimos 90 días</button>
      <button class="btn" onclick="quickYear(0)">Año actual</button>
      <button class="btn" onclick="quickYear(-1)">Año anterior</button>
      <button class="btn" onclick="quickAll()">Todo el historial</button>
    </div>
  </div>

  <div class="kpi-grid">
    <div class="kpi-card">
      <div class="kpi-label">Ingresos del Rango</div>
      <div class="kpi-val inc" id="kpiInc">$0.00</div>
      <div class="kpi-sub">Entradas registradas</div>
    </div>
    <div class="kpi-card">
      <div class="kpi-label">Gastos del Rango</div>
      <div class="kpi-val exp" id="kpiExp">$0.00</div>
      <div class="kpi-sub">Salidas y cargos</div>
    </div>
    <div class="kpi-card">
      <div class="kpi-label">Balance Neto</div>
      <div class="kpi-val blue" id="kpiNet">$0.00</div>
      <div class="kpi-sub" id="kpiSavRate">Tasa ahorro: 0%</div>
    </div>
    <div class="kpi-card">
      <div class="kpi-label">Liquidez Disponible</div>
      <div class="kpi-val inc">${escapeHtml(FinancialEngine.money(metrics.liquid))}</div>
      <div class="kpi-sub">Deuda Total: ${escapeHtml(FinancialEngine.money(metrics.debt))}</div>
    </div>
    <div class="kpi-card">
      <div class="kpi-label">Salud Financiera</div>
      <div class="kpi-val blue">${metrics.score}/100</div>
      <div class="kpi-sub">Uso TDC: ${metrics.displayUtilization.roundToInt()}%</div>
    </div>
  </div>

  <div class="charts-grid">
    <div class="card">
      <div class="card-title">
        <span>1. Flujo de Ingresos vs Gastos (Barras)</span>
      </div>
      <canvas id="barCanvas" width="500" height="250"></canvas>
    </div>
    <div class="card">
      <div class="card-title">
        <span>2. Distribución por Categoría (Dona)</span>
        <select id="donutMode" class="btn no-print" onchange="updateReport()">
          <option value="EXPENSE">Ver Gastos</option>
          <option value="INCOME">Ver Ingresos</option>
        </select>
      </div>
      <canvas id="donutCanvas" width="500" height="250"></canvas>
    </div>
  </div>

  <div class="card">
    <div class="card-title">
      <span>3. Curva de Evolución Financiera (Ingresos, Gastos y Balance Neto)</span>
    </div>
    <canvas id="lineCanvas" width="960" height="250"></canvas>
  </div>

  <div class="two-col">
    <div class="card">
      <div class="card-title">Proyecciones de Liquidez (3 y 6 Meses)</div>
      <table>
        <thead>
          <tr><th>Horizonte</th><th>Cálculo Base</th><th class="text-right">Liquidez Estimada</th></tr>
        </thead>
        <tbody>
          <tr>
            <td><strong>Actual (Hoy)</strong></td>
            <td>Efectivo + Débito activo</td>
            <td class="text-right inc"><strong>${escapeHtml(FinancialEngine.money(metrics.liquid))}</strong></td>
          </tr>
          <tr>
            <td><strong>Fin de mes (14 días)</strong></td>
            <td>Considerando pagos programados</td>
            <td class="text-right"><strong>${escapeHtml(FinancialEngine.money(metrics.projectedEOM))}</strong></td>
          </tr>
          <tr>
            <td><strong>Proyección a 3 Meses</strong></td>
            <td>Flujo mensual constante</td>
            <td class="text-right blue"><strong>${escapeHtml(FinancialEngine.money(proj3Months))}</strong></td>
          </tr>
          <tr>
            <td><strong>Proyección a 6 Meses</strong></td>
            <td>Flujo mensual constante</td>
            <td class="text-right blue"><strong>${escapeHtml(FinancialEngine.money(proj6Months))}</strong></td>
          </tr>
        </tbody>
      </table>
    </div>

    <div class="card">
      <div class="card-title">Diagnóstico y Consejos Financieros</div>
      $tipsHtml
    </div>
  </div>

  <div class="card">
    <div class="card-title">Desglose Analítico por Categoría (Rango Seleccionado)</div>
    <table>
      <thead>
        <tr>
          <th>Categoría</th>
          <th>Tipo</th>
          <th class="text-right">Monto</th>
          <th class="text-right">% del Total</th>
        </tr>
      </thead>
      <tbody id="catTableBody"></tbody>
    </table>
  </div>

  <div class="card">
    <div class="card-title">
      <span>Historial Detallado de Movimientos (<span id="movCount">0</span>)</span>
      <input type="text" id="searchBox" class="search-input no-print" placeholder="Buscar concepto, cuenta o categoría..." oninput="updateReport()" />
    </div>
    <table>
      <thead>
        <tr>
          <th>Fecha</th>
          <th>Concepto</th>
          <th>Categoría</th>
          <th>Cuenta</th>
          <th>Tipo</th>
          <th class="text-right">Monto</th>
        </tr>
      </thead>
      <tbody id="movTableBody"></tbody>
    </table>
  </div>

  <script>
    const RAW_MOVEMENTS = $safeJsonMovements;
    const COLORS = ["#2563EB", "#10B981", "#F59E0B", "#EF4444", "#8B5CF6", "#EC4899", "#06B6D4", "#64748B"];

    function fmtMoney(n) {
      const sign = n < 0 ? "-" : "";
      return sign + "$" + Math.abs(n).toLocaleString("es-MX", { minimumFractionDigits: 2, maximumFractionDigits: 2 });
    }

    function quickRange(days) {
      const end = new Date();
      const start = new Date();
      start.setDate(end.getDate() - days);
      document.getElementById("startDate").value = start.toISOString().slice(0, 10);
      document.getElementById("endDate").value = end.toISOString().slice(0, 10);
      updateReport();
    }

    function quickYear(offset) {
      const y = new Date().getFullYear() + offset;
      document.getElementById("startDate").value = y + "-01-01";
      document.getElementById("endDate").value = y + "-12-31";
      updateReport();
    }

    function quickAll() {
      if (RAW_MOVEMENTS.length === 0) return;
      document.getElementById("startDate").value = RAW_MOVEMENTS[0].date;
      document.getElementById("endDate").value = RAW_MOVEMENTS[RAW_MOVEMENTS.length - 1].date;
      updateReport();
    }

    function getBucketKey(dateStr, diffDays) {
      if (diffDays <= 14) return dateStr.slice(5);
      if (diffDays <= 62) {
        const d = new Date(dateStr + "T00:00:00");
        const day = d.getDay();
        d.setDate(d.getDate() - day);
        return "Sem " + d.toISOString().slice(5, 10);
      }
      if (diffDays <= 730) return dateStr.slice(0, 7);
      return dateStr.slice(0, 4);
    }

    function updateReport() {
      const s = document.getElementById("startDate").value || "2000-01-01";
      const e = document.getElementById("endDate").value || "2099-12-31";
      const q = (document.getElementById("searchBox").value || "").toLowerCase();
      const d1 = new Date(s + "T00:00:00");
      const d2 = new Date(e + "T00:00:00");
      const diffDays = Math.max(1, Math.round((d2 - d1) / 86400000) + 1);

      let groupLabel = "Agrupación mensual";
      if (diffDays <= 14) groupLabel = "Agrupación diaria (" + diffDays + "d)";
      else if (diffDays <= 62) groupLabel = "Agrupación semanal (" + diffDays + "d)";
      else if (diffDays <= 730) groupLabel = "Agrupación mensual (" + diffDays + "d)";
      else groupLabel = "Comparativa anual (" + diffDays + "d)";
      document.getElementById("groupingBadge").textContent = groupLabel;

      const filtered = RAW_MOVEMENTS.filter(m => {
        const inDate = m.date >= s && m.date <= e;
        const inSearch = !q || m.title.toLowerCase().includes(q) || m.category.toLowerCase().includes(q) || m.accountName.toLowerCase().includes(q);
        return inDate && inSearch;
      });

      let inc = 0, exp = 0;
      const buckets = {};
      const catExp = {}, catInc = {};

      filtered.forEach(m => {
        const k = getBucketKey(m.date, diffDays);
        if (!buckets[k]) buckets[k] = { inc: 0, exp: 0 };
        if (m.type === "INCOME") {
          inc += m.amount;
          buckets[k].inc += m.amount;
          catInc[m.category] = (catInc[m.category] || 0) + m.amount;
        } else if (m.type === "EXPENSE") {
          exp += m.amount;
          buckets[k].exp += m.amount;
          catExp[m.category] = (catExp[m.category] || 0) + m.amount;
        }
      });

      const net = inc - exp;
      const savRate = inc > 0 ? Math.round((net / inc) * 100) : 0;
      document.getElementById("kpiInc").textContent = fmtMoney(inc);
      document.getElementById("kpiExp").textContent = fmtMoney(exp);
      document.getElementById("kpiNet").textContent = fmtMoney(net);
      document.getElementById("kpiSavRate").textContent = "Tasa ahorro: " + savRate + "%";

      const keys = Object.keys(buckets).sort();
      drawBarChart(keys, buckets);
      const donutType = document.getElementById("donutMode").value;
      drawDonutChart(donutType === "INCOME" ? catInc : catExp);
      drawLineChart(keys, buckets);

      // Category Table — DOM safe (sin innerHTML con datos de usuario)
      const catBody = document.getElementById("catTableBody");
      catBody.replaceChildren();
      const activeCats = Object.entries(donutType === "INCOME" ? catInc : catExp).sort((a, b) => b[1] - a[1]);
      const totalCat = activeCats.reduce((acc, x) => acc + x[1], 0) || 1;
      activeCats.forEach(([cat, amt]) => {
        const pct = ((amt / totalCat) * 100).toFixed(1);
        const tr = document.createElement("tr");

        const tdCat = document.createElement("td");
        const strongCat = document.createElement("strong");
        strongCat.textContent = cat;
        tdCat.appendChild(strongCat);

        const tdType = document.createElement("td");
        tdType.textContent = donutType === "INCOME" ? "Ingreso" : "Gasto";

        const tdAmt = document.createElement("td");
        tdAmt.className = "text-right";
        tdAmt.textContent = fmtMoney(amt);

        const tdPct = document.createElement("td");
        tdPct.className = "text-right";
        tdPct.textContent = pct + "%";

        tr.append(tdCat, tdType, tdAmt, tdPct);
        catBody.appendChild(tr);
      });

      // Movements Table — DOM safe (sin innerHTML con datos de usuario)
      document.getElementById("movCount").textContent = String(filtered.length);
      const movBody = document.getElementById("movTableBody");
      movBody.replaceChildren();
      filtered.slice().reverse().forEach(m => {
        const isInc = m.type === "INCOME";
        const cls = isInc ? "inc" : (m.type === "EXPENSE" ? "exp" : "blue");
        const sign = isInc ? "+" : (m.type === "EXPENSE" ? "-" : "");
        const tr = document.createElement("tr");

        const tdDate = document.createElement("td");
        tdDate.textContent = m.date;

        const tdTitle = document.createElement("td");
        const strongTitle = document.createElement("strong");
        strongTitle.textContent = m.title;
        tdTitle.appendChild(strongTitle);

        const tdCategory = document.createElement("td");
        tdCategory.textContent = m.category;

        const tdAccount = document.createElement("td");
        tdAccount.textContent = m.accountName;

        const tdType = document.createElement("td");
        tdType.textContent = m.typeLabel;

        const tdAmount = document.createElement("td");
        tdAmount.className = "text-right " + cls;
        const strongAmount = document.createElement("strong");
        strongAmount.textContent = sign + fmtMoney(m.amount);
        tdAmount.appendChild(strongAmount);

        tr.append(tdDate, tdTitle, tdCategory, tdAccount, tdType, tdAmount);
        movBody.appendChild(tr);
      });
    }

    function drawBarChart(keys, buckets) {
      const c = document.getElementById("barCanvas");
      const ctx = c.getContext("2d");
      ctx.clearRect(0, 0, c.width, c.height);
      if (keys.length === 0) return;
      const maxVal = Math.max(1, ...keys.map(k => Math.max(buckets[k].inc, buckets[k].exp)));
      const padL = 45, padR = 15, padT = 20, padB = 35;
      const w = c.width - padL - padR;
      const h = c.height - padT - padB;
      const step = w / keys.length;

      keys.forEach((k, idx) => {
        const b = buckets[k];
        const x = padL + idx * step + step * 0.15;
        const bw = Math.max(4, step * 0.32);
        const incH = (b.inc / maxVal) * h;
        const expH = (b.exp / maxVal) * h;

        ctx.fillStyle = "#10B981";
        ctx.fillRect(x, padT + h - incH, bw, incH);
        ctx.fillStyle = "#EF4444";
        ctx.fillRect(x + bw + 2, padT + h - expH, bw, expH);

        ctx.fillStyle = "#475569";
        ctx.font = "10px sans-serif";
        ctx.fillText(k.slice(-5), x, c.height - 12);
      });
    }

    function drawDonutChart(catMap) {
      const c = document.getElementById("donutCanvas");
      const ctx = c.getContext("2d");
      ctx.clearRect(0, 0, c.width, c.height);
      const entries = Object.entries(catMap).sort((a, b) => b[1] - a[1]);
      const total = entries.reduce((acc, x) => acc + x[1], 0);
      if (total <= 0) return;

      let angle = -Math.PI / 2;
      const cx = 135, cy = 125, r = 85;
      entries.forEach(([cat, val], idx) => {
        const slice = (val / total) * Math.PI * 2;
        ctx.beginPath();
        ctx.moveTo(cx, cy);
        ctx.arc(cx, cy, r, angle, angle + slice);
        ctx.closePath();
        ctx.fillStyle = COLORS[idx % COLORS.length];
        ctx.fill();
        angle += slice;
      });
      ctx.beginPath();
      ctx.arc(cx, cy, 48, 0, Math.PI * 2);
      ctx.fillStyle = "#FFFFFF";
      ctx.fill();

      entries.slice(0, 6).forEach(([cat, val], idx) => {
        const ly = 35 + idx * 30;
        ctx.fillStyle = COLORS[idx % COLORS.length];
        ctx.fillRect(255, ly - 10, 12, 12);
        ctx.fillStyle = "#0F172A";
        ctx.font = "12px sans-serif";
        const pct = Math.round((val / total) * 100);
        ctx.fillText(cat + " (" + pct + "% - " + fmtMoney(val) + ")", 274, ly);
      });
    }

    function drawLineChart(keys, buckets) {
      const c = document.getElementById("lineCanvas");
      const ctx = c.getContext("2d");
      ctx.clearRect(0, 0, c.width, c.height);
      if (keys.length === 0) return;
      const maxVal = Math.max(1, ...keys.map(k => Math.max(buckets[k].inc, buckets[k].exp, Math.abs(buckets[k].inc - buckets[k].exp))));
      const padL = 50, padR = 20, padT = 20, padB = 35;
      const w = c.width - padL - padR;
      const h = c.height - padT - padB;

      function plot(series, color) {
        ctx.beginPath();
        ctx.strokeStyle = color;
        ctx.lineWidth = 2.5;
        keys.forEach((k, idx) => {
          const x = padL + (keys.length === 1 ? w / 2 : (idx / (keys.length - 1)) * w);
          const y = padT + h - (series(buckets[k]) / maxVal) * h;
          if (idx === 0) ctx.moveTo(x, y);
          else ctx.lineTo(x, y);
        });
        ctx.stroke();
      }

      plot(b => b.inc, "#10B981");
      plot(b => b.exp, "#EF4444");
      plot(b => Math.max(0, b.inc - b.exp), "#2563EB");
    }

    updateReport();
  </script>
</body>
</html>
    """.trimIndent()
  }

  fun escapeHtml(raw: String): String =
    raw
      .replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")
      .replace("'", "&#39;")
}
