# Informe de Correcciones y Auditoría — FlujoControl Pro (Ronda 6, Auditoría Bancaria y Optimización v6.2.1)

> Para el historial completo de **Fases 0 a 6 y Rondas 2 a 5** (incluyendo seguridad, migraciones 3→4 y 4→5, respuesta rápida v6.1.3 y visibilidad de paquetes Android 11+), consulta **`HISTORIAL-INFORMES.md`**.

---

## 1. Ronda 6 — Tarjeta estilo banco (pago único englobado, sin confirmar por obligación — v6.1.5 → v6.2.0)

### 1.1 Versión, Reglas Invariantes y Decisiones Confirmadas

- **Versión (`app/build.gradle.kts:15-16`):** `versionCode = 10` y `versionName = "6.2.0"`. Se mantienen intactos `namespace = "com.example"`, `applicationId = "com.aistudio.flujocontrol.pro"` y `signingConfigs`.
- **Invariantes preservadas:** Intactos la aritmética entera `Cents` (`Long`) en `Money.kt`, el cifrado SQLCipher AES-256, los pins TLS en `HardenedSecurityUtils.kt`, la respuesta rápida en notificación permanente y la regla de sincronización MSI de Ronda 5C.
- **Decisiones funcionales:**
  1. **Aplicación del pago único de tarjeta (`Pagar tarjeta`):** El monto cubre primero las cuotas MSI exigibles del ciclo actual y el excedente (`max(0, pago - msiAvanzado)`) reduce el saldo revolvente (`balanceCents`), con tope mínimo `$0.00`.
  2. **Eliminación de `"Confirmar"` en obligaciones vinculadas a tarjetas `CREDIT` en toda la app:** Reemplazado por estado informativo + acción directa `"Pagar tarjeta"` en Cuentas, Obligaciones/Pagos, Dashboard, Calendario y Notificaciones. Las cuentas `LOAN` y `DEPARTMENTAL_CREDIT` conservan su flujo `"Confirmar"`.
  3. **Visibilidad del botón `"Pagar tarjeta"`:** Visible en toda tarjeta `CREDIT` activa siempre que la deuda total (`creditOccupiedCents = saldo revolvente + MSI restante`) sea `> 0`, incluso con saldo revolvente en `$0.00`.

### 1.2 Fórmulas Bancarias Base (`FinancialEngine.kt`)

1. **Pago mínimo (`FinancialEngine.kt:1830,1963-1982`):**
   $$\text{Pago mínimo} = \min\Big(\text{Tope pago},\; \text{Cargo MSI del periodo} + \operatorname{round}_{\text{HALF\_EVEN}}\big(\text{Saldo facturado} \times \tfrac{3}{100}\big)\Big)$$
2. **Compras desde el corte (`FinancialEngine.kt:1837-1886`):**
   - `lastCutoffDate(cutoffDay, referenceDateIso)` calcula el último corte `<= hoy`.
   - Suma `EXPENSE` reales de esa tarjeta con fecha `> lastCutoffDate` y `<= today` (si `cutoffDay == null`, desde el día 1 del mes inclusive), excluyendo rastros de planes MSI (`isInstallmentPlanTraceMovement`), pagos `CREDIT_PAYMENT`, transferencias, ingresos y compras futuras.

---

## 2. Auditoría Bancaria, Esquemas Room v6/v7 y Lógica Bancaria Universal (v6.2.0)

### 2.1 Esquemas Room Persistidos y Estabilización de Pruebas

- **Esquemas Room (`app/schemas/com.example.data.local.FlujoControlDatabase/`):**
  - `6.json`: **24,440 bytes** (Room v6, sesiones y mensajes de Copiloto IA).
  - `7.json`: **26,444 bytes** (Room v7, `credit_card_payment_receipts` para reversión exacta al centavo).
- **Estabilización de pruebas históricas:**
  - `PhaseRonda42Test.kt:323-333`: actualización semántica de versión (`>= 6.2.0`, `VERSION_CODE >= 10`).
  - `Phase0BaselineMathTest.kt:121-135`: actualización contable esperada de `expM` (`$100.00`) y `savingsRate` (`99.0%`) sin doble conteo de `CREDIT_PAYMENT` hacia tarjetas `CREDIT`.
  - `PhaseRonda41Test.kt:334-360`: resolución de interbloqueo (`performScrollToNode` con `mainClock.autoAdvance = false`) en `r41_p4_logViewerShowsOver60LinesAsynchronously_andSubtitleExplainsScope`.

### 2.2 Lógica Bancaria Universal para Tarjetas de Crédito (`type == "CREDIT"`)

1. **División exacta y auto-vencimiento post-corte (`FinancialEngine.kt:1318-1378,1395-1435`):**
   - `splitInstallmentPlanTotal(totalPlanCents, installments)` calcula la mensualidad exacta `totalFinanciado / numeroDeCuotas` con `BigDecimal` (`RoundingMode.HALF_EVEN`) en centavos y registra el residuo para cuadrar el total al centavo.
   - `defaultFirstInstallmentDueDateForCard(account, purchaseDateIso)` y `normalizeInstallmentObligationForCreditCard(...)` asignan automáticamente `dueDate = nextCyclePaymentDueDateIso` cuando una compra a meses se registra después del último corte (`fechaCompra > lastCutoffDate`), evitando cobrarla en el corte ya cerrado. Funciona de forma universal para cualquier combinación de `cutoffDay` y `paymentDueDay` (tanto `cutoffDay < paymentDueDay` como `cutoffDay > paymentDueDay` o `cutoffDay == null`).

2. **Rastro visible en historial de movimientos sin duplicar deuda (`FinancialEngine.kt:292-304,531-545,1876`, `FlujoControlDao.kt:544-547,600-604,710-775,1031-1035,1327-1368`):**
   - Al guardar una compra a meses vinculada a una tarjeta `CREDIT` (`saveObligationWithDeferralTransaction`, llamado también desde `MainViewModel.saveObligation`), se registra un movimiento visible en `getMovementsForAccount` (`"Compra a meses (1/N • $cuota/mes): Concepto"` o `"Compra diferida a meses (N cuotas de $cuota): Concepto"`) marcado con `receipt = SYSTEM_MSI_TRACE|...`.
   - `applyMovementBalanceInternal` omite estos rastros (`isInstallmentPlanTraceMovement`) para que jamás alteren `balanceCents`; `creditPurchasesSinceCutoffCents` los excluye para no inflar `unbilledRevolvingCents`; `categorizeForMetrics` excluye los diferidos para no duplicar `expM`; y `revertObligationEffectInternal` / `deleteMovementTransaction` / `updateMovementTransaction` los ignoran para que borrar el rastro nunca altere `paidInstallments` ni `lastPaidKey`.
   - Al confirmar un pago único de tarjeta en `payCreditCardTransaction`, el movimiento `CREDIT_PAYMENT` en el historial incluye el detalle exacto de las cuotas cubiertas (`"Pago tarjeta X • Cubre MSI: Concepto (k/N)"`).

3. **Cálculo del próximo corte, reseteo en `$0.00` y prepagos (`FinancialEngine.kt:1993-2105`, `FlujoControlDao.kt:835-1055`):**
   - En `CreditCardStatementSummary`:
     - `unbilledRevolvingCents = min(revolvingTotalCents, purchasesSinceCutoffCents)`
     - `billedRevolvingCents = max(0L, revolvingTotalCents - unbilledRevolvingCents)`
     - `nextCycleMsiChargeCents`: suma de 1 mensualidad de cada plan a meses activo que caerá en el próximo corte (`dueDate <= nextCyclePaymentDueDateIso` con cuotas restantes para ese siguiente ciclo).
     - `nextStatementEstimateCents = unbilledRevolvingCents + nextCycleMsiChargeCents`.
   - `payCreditCardTransaction` cubre primero las cuotas MSI exigibles del corte actual (nunca las del próximo corte) y luego el saldo revolvente facturado, dejando `paymentNoInterestCents == 0L` ("Cubierto") con `ΔnetWorth == 0` y `nextStatementEstimateCents` intacto para el siguiente ciclo. También permite abonar por adelantado contra `unbilledRevolvingCents` cuando el corte actual ya está en `$0.00`.

### 2.3 Mapa de Archivos Tocados (Lógica Bancaria Universal)

| Archivo | Cambios Clave | Líneas |
| --- | --- | --- |
| `FinancialEngine.kt` | Constantes/helpers `MSI_PLAN_TRACE_RECEIPT_*`, exclusión en `creditPurchasesSinceCutoffCents` y `categorizeForMetrics`, `defaultFirstInstallmentDueDateForCard`, `normalizeInstallmentObligationForCreditCard`, `computeCreditCardStatementSummary` | `292-304`, `531-545`, `1318-1378`, `1876`, `1993-2105` |
| `FlujoControlDao.kt` | Protección en `applyMovementBalanceInternal`, `revertObligationEffectInternal`, `deleteMovementTransaction`, `updateMovementTransaction`, detalle MSI en `payCreditCardTransaction`, normalización y rastro en `saveObligationWithDeferralTransaction` | `544-547`, `600-604`, `710-775`, `916-1035`, `1282-1368` |
| `MainViewModel.kt` | Normalización de planes `CREDIT` y ruta unificada hacia `saveObligationWithDeferralTransaction` en `saveObligation`, etiqueta de cuota en `confirmObligation` | `1852-1904`, `1961-1986` |
| `CreditCardCutoffAndMathAuditTest.kt` | Escenarios 1–8 + `escenario9_universalCreditCardRules_traceHistory_andStatementReset` | `908-1100` |

### 2.4 Interfaz de Tarjetas a Meses y Estado de Cuenta (`Dialogs.kt`, `AccountCarouselComponents.kt`, `AccountsScreen.kt`)

- **`Dialogs.kt` (`ObligationFormDialog`, líneas `1553-1996`):**
  - Selector claro en planes con `>= 2` cuotas: **"Monto total de la compra/plan"** (por defecto en planes nuevos) vs. **"Monto de cada mensualidad"**, con vista previa en vivo (`"N pagos mensuales de $X • Total: $Y"`).
  - Preselección automática del primer vencimiento según fecha de corte (**Corte actual** vs **Próximo corte**) con 2 `FilterChip` táctiles (`min = 48.dp`).
  - Switch opcional **"Esta compra ya estaba cargada en el saldo de la tarjeta"** con descuento seguro al saldo revolvente vía `onSaveWithDeferral` sin duplicar la deuda.
- **`AccountCarouselComponents.kt` (`CreditCardVisual`, líneas `333-536`):**
  - Cuando `paymentNoInterestCents > 0`: muestra **"Pago para no generar intereses"** (`Corte $X + Meses $Y`), **"Pago mínimo"**, **"Próximo corte"** (`nextStatementEstimateCents`), **"Deuda total"** y **"Disponible"**.
  - Cuando `paymentNoInterestCents == 0`: muestra **"Corte al corriente ($0.00)"** y destaca **"Próximo estado de cuenta"** (`Compras post-corte $X + Meses $Y`), además de **"Deuda total"** y **"Disponible"**.
- **`AccountsScreen.kt` (`tab_credit`, `AccountActionsBar`, `LinkedObligationsBreakdownBox`, `AccountCardItem`):**
  - Eliminada por completo cualquier lectura de `msiMonthlyChargeCents` y la etiqueta heredada `"Cargo por periodo"`; todas las métricas de tarjetas `CREDIT` (activas y canceladas/archivadas) leen directamente de `CreditCardStatementSummary`.
- **`PhaseRonda6BankCardTest.kt`:** Agregadas pruebas de UI Robolectric `r6_06_obligationFormDialog_installmentModes_cycleChips_andDeferralSwitch` y `r6_07_creditCardVisual_bothStatementStates_andRoomSchemas6And7Over10Kb`.

---

## 3. Verificación Completa Final (Suite Completa Sin Filtros + `compile_applet`)

- **Compilación de la app (`compile_applet`):** `Build succeeded - the applet is compiled`.
- **Comando ejecutado:** `gradle :app:testDebugUnitTest --rerun --console=plain`

```text
Reusing configuration cache.
> Task :app:preBuild UP-TO-DATE
> Task :app:generateDebugAssets UP-TO-DATE
> Task :app:preDebugBuild UP-TO-DATE
> Task :app:preDebugUnitTestBuild UP-TO-DATE
> Task :app:generateDebugBuildConfig UP-TO-DATE
> Task :app:generateDebugResources UP-TO-DATE
> Task :app:javaPreCompileDebug UP-TO-DATE
> Task :app:packageDebugResources UP-TO-DATE
> Task :app:mapDebugSourceSetPaths UP-TO-DATE
> Task :app:kspDebugKotlin UP-TO-DATE
> Task :app:createDebugCompatibleScreenManifests UP-TO-DATE
> Task :app:extractDeepLinksDebug UP-TO-DATE
> Task :app:checkDebugAarMetadata UP-TO-DATE
> Task :app:processDebugMainManifest UP-TO-DATE
> Task :app:mergeDebugResources UP-TO-DATE
> Task :app:javaPreCompileDebugUnitTest UP-TO-DATE
> Task :app:processDebugManifest UP-TO-DATE
> Task :app:processDebugManifestForPackage UP-TO-DATE
> Task :app:processDebugNavigationResources UP-TO-DATE
> Task :app:mergeDebugAssets UP-TO-DATE
> Task :app:parseDebugLocalResources UP-TO-DATE
> Task :app:compileDebugNavigationResources UP-TO-DATE
> Task :app:generateDebugRFile UP-TO-DATE
> Task :app:processDebugUnitTestManifest UP-TO-DATE
> Task :app:processDebugResources UP-TO-DATE
> Task :app:packageDebugUnitTestForUnitTest UP-TO-DATE
> Task :app:compileDebugKotlin UP-TO-DATE
> Task :app:generateDebugUnitTestConfig UP-TO-DATE
> Task :app:processDebugJavaRes UP-TO-DATE
> Task :app:compileDebugJavaWithJavac UP-TO-DATE
> Task :app:bundleDebugClassesToRuntimeJar
> Task :app:bundleDebugClassesToCompileJar
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 1m 33s
32 actionable tasks: 5 executed, 27 up-to-date
Configuration cache entry reused.
```

**Resumen del reporte XML (`app/build/test-results/testDebugUnitTest/TEST-*.xml`):**
- **Total ejecutado:** **`137` pruebas en `18` suites (`0 failures`, `0 errors`, `0 skipped`, `100% successful`)**
  - `com.example.CreditCardCutoffAndMathAuditTest`: `9` tests (`0` fallos, `10.517s`)
  - `com.example.ExampleRobolectricTest`: `1` test (`0` fallos, `6.725s`)
  - `com.example.ExampleUnitTest`: `1` test (`0` fallos, `0.001s`)
  - `com.example.MathAndCopilotV614Test`: `9` tests (`0` fallos, `1.118s`)
  - `com.example.Phase0BaselineMathTest`: `4` tests (`0` fallos, `0.217s`)
  - `com.example.Phase0MigrationAndBackupTest`: `2` tests (`0` fallos, `0.307s`)
  - `com.example.Phase1SecurityTest`: `8` tests (`0` fallos, `8.324s`)
  - `com.example.Phase2FinancialMathTest`: `5` tests (`0` fallos, `0.273s`)
  - `com.example.Phase3ReliabilityTest`: `4` tests (`0` fallos, `1.038s`)
  - `com.example.Phase4AccessibilityAndVisualTest`: `3` tests (`0` fallos, `0.077s`)
  - `com.example.PhaseQuickReplyAndFloatingTest`: `7` tests (`0` fallos, `6.098s`)
  - `com.example.PhaseRonda2Test`: `27` tests (`0` fallos, `9.160s`)
  - `com.example.PhaseRonda41Test`: `14` tests (`0` fallos, `2.352s`)
  - `com.example.PhaseRonda42Test`: `6` tests (`0` fallos, `0.774s`)
  - `com.example.PhaseRonda4Test`: `15` tests (`0` fallos, `6.058s`)
  - `com.example.PhaseRonda5AccountsTest`: `9` tests (`0` fallos, `1.201s`)
  - `com.example.PhaseRonda5CFixTest`: `6` tests (`0` fallos, `0.953s`)
  - `com.example.PhaseRonda6BankCardTest`: `7` tests (`0` fallos, `1.904s`)

---

## 4. Optimización de rendimiento post-auditoría (v6.2.1)

> **Invariantes preservadas:** No se modificó ninguna fórmula monetaria ni redondeo `HALF_EVEN`, ni el cifrado SQLCipher AES-256, ni los pins TLS, ni la migración `v6→v7`, ni el esquema Room (`version = 7`; `6.json` y `7.json` intactos). En este entorno se usó `gradle` (equivalente directo del contenedor a `./gradlew`, ya que el wrapper no está soportado).

### 4.1 Resumen de optimizaciones aplicadas

1. **Consultas acotadas por cuenta en `syncDynamicCreditObligationAmounts` y `saveAccount` (`FlujoControlDao.kt`, `MainViewModel.kt`):**
   - Se agregaron en `FlujoControlDao.kt` dos consultas `@Query` indexadas por cuenta (sin alterar tablas ni esquema):
     - `getObligationsForAccount(accountId)`: `SELECT * FROM obligations WHERE linkedAccountId = :accountId`
     - `getMovementsForAccountSince(accountId, fromDate)`: `SELECT * FROM movements WHERE accountId = :accountId AND date >= :fromDate ORDER BY date DESC, id DESC`
   - `syncDynamicCreditObligationAmounts` (`MainViewModel.kt`) valida primero `acc.type == "CREDIT" && (mp == null || mp <= 0.0)`, consulta únicamente `dao.getObligationsForAccount(acc.id)` y, solo si existe al menos una obligación automática pendiente (`!done && !isCutoffNotice && totalInstallments == null`), consulta `dao.getMovementsForAccountSince(acc.id, cutoffIso)`. Se conserva el chequeo sin escritura redundante (`ob.amountCents != targetAmountCents || ob.paidInstallments != null`) y la **Regla MSI intocable** (`totalInstallments == null`).
   - `saveAccount` (`MainViewModel.kt`) reemplaza `getAllObligationsList()` y `getAllMovementsList()` por `getObligationsForAccount(account.id)` (solo cuando `autoSyncObligation` o `autoSyncCutoffReminder` lo requieren) y `getMovementsForAccountSince(account.id, cutoffIso)` (solo en cuentas `CREDIT` sin `monthlyPayment > 0` con `autoSyncObligation = true`).

2. **Preagrupación en `computeMetrics` (`FinancialEngine.kt`):**
   - Antes de recorrer `accounts`, cuando existen tarjetas `CREDIT` activas, `computeMetrics` agrupa `movements` por `accountId` y `obligations` por `linkedAccountId` en una sola pasada y pasa únicamente los subconjuntos de cada tarjeta a `computeCreditCardDebtBreakdown` y `computeCreditCardStatementSummary`, reduciendo el costo de $O(\text{tarjetas} \times \text{movimientos})$ a $O(\text{movimientos} + \sum \text{movimientos}_{\text{tarjeta}})$ sin alterar ningún valor calculado.

3. **Memoización de `aiContextPreview` fuera del `combine` caliente (`MainViewModel.kt`):**
   - Se extrajo `aiContextPreviewFlow` fuera del `combine` principal de `uiState`, memoizado por `(metrics, tokenSavingMode, priority)` mediante `AiContextMemoKey` / `AiContextMemoState`.
   - `BackupAndAiHelper.buildMinimalAiContext(...)` ahora solo se evalúa cuando el usuario abre `AppScreen.AICOPILOT` (o mientras permanece en esa pantalla y cambian las métricas/prioridad) o cuando cambia `tokenSavingMode`, manteniendo `aiContextPreview` estable en emisiones no relacionadas (cambio de tasas de cambio, toasts, tema o mensajes de chat) sin modificar el contenido del texto generado.

4. **Reutilización de `CreditCardStatementSummary` en tarjetas visuales (`AccountCarouselComponents.kt`, `AccountsScreen.kt`):**
   - `CreditCardVisual` ahora recibe `statementSummary: CreditCardStatementSummary? = null` y desde `AccountsScreen.kt` se le pasa `state.metrics.creditCardStatements[acc.id]` (cuando es `null` en pruebas aisladas, filtra primero por `account.id` y usa `remember` sobre las listas filtradas de esa cuenta).
   - Se propagó `precomputedStatement` desde `state.metrics.creditCardStatements` hacia `SelectedAccountDetailPanel`, `AccountActionsBar`, `LinkedObligationsBreakdownBox` y `AccountCardItem` (eliminando el cálculo inline en `AccountActionsBar` y evitando recomputar sobre `allMovements`/`allObligations` completos). Se conservó intacta la reutilización previa en los totales de sección (`AccountsScreen.kt:363`).

5. **Decisión sobre Paso D de `payCreditCardTransaction` (`FlujoControlDao.kt`):**
   - **Se decidió mantener el rechazo explícito (`AccountingValidationException`)** cuando un pago deja un remanente que no cabe en las cuotas MSI exigibles del corte actual ni en el saldo revolvente (salvo liquidación explícita de `"Deuda total"`).
   - **Justificación:** Evita consumir por error mensualidades MSI de ciclos futuros ante un error de captura del usuario (protegiendo el flujo de caja y `lastPaidKey` de cortes siguientes) y mantiene intactas todas las garantías contables de cero evaporación (`ΔnetWorth == 0`) verificadas en `CreditCardCutoffAndMathAuditTest`.

6. **Bump de versión (`app/build.gradle.kts:15-16` y `PhaseRonda6BankCardTest.kt`):**
   - `versionCode = 11`, `versionName = "6.2.1"` (sin modificar `namespace`, `applicationId` ni `signingConfigs`).
   - Actualizada la aserción de versión en `PhaseRonda6BankCardTest.r6_05` para aceptar `VERSION_CODE >= 11` y `VERSION_NAME >= "6.2.1"`.

### 4.2 Verificación filtrada y compilación (`v6.2.1`)

- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.
- **Comando ejecutado (solo los 3 conjuntos solicitados):**
  `gradle :app:testDebugUnitTest --tests "*CreditCardCutoffAndMathAuditTest*" --tests "*PhaseRonda6BankCardTest*" --tests "*PhaseRonda5CFixTest*" --console=plain`

```text
> Task :app:compileDebugKotlin
> Task :app:compileDebugJavaWithJavac
> Task :app:bundleDebugClassesToCompileJar
> Task :app:bundleDebugClassesToRuntimeJar
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 2m 31s
32 actionable tasks: 19 executed, 13 up-to-date
Configuration cache entry stored.
```

**Resultados XML (`app/build/test-results/testDebugUnitTest/`):**
- `com.example.CreditCardCutoffAndMathAuditTest`: **`9` tests (`0` failures, `0` errors, `0` skipped, `12.183s`)**
- `com.example.PhaseRonda5CFixTest`: **`6` tests (`0` failures, `0` errors, `0` skipped, `16.469s`)**
- `com.example.PhaseRonda6BankCardTest`: **`7` tests (`0` failures, `0` errors, `0` skipped, `2.425s`)**
- **Total ejecutado (suite filtrada):** **`22` pruebas en `3` suites (`0` fallos, `100%` exitosas)**.

---

## 5. Ronda 6.2.2 — Pago estilo banco (cualquier monto hasta deuda total)

### 5.1 Cambios aplicados (v6.2.2 / `versionCode = 12`)

1. **Aceptación universal de pagos hasta la deuda total (`FlujoControlDao.payCreditCardTransaction`):**
   - Eliminado el rechazo previo cuando un pago excedía `revolvente + MSI del corte actual`.
   - Nueva regla de aceptación: cualquier monto `0 < amountCents <= summary.totalDebtCents` (donde `totalDebtCents = revolving + rawMsiRemaining - unconsumedPartialMsi`) es aceptado. Si `amountCents > summary.totalDebtCents`, lanza `AccountingValidationException("El pago supera tu deuda total de ${summary.totalDebtCents.formatMxn()}")` sin modificar cuentas ni insertar movimientos.

2. **Orden determinista de aplicación y abonos parciales (`FlujoControlDao.kt`, `FinancialEngine.kt`):**
   - **2a-1:** Cubre primero `billedRevolvingCents` (permite liquidar el corte `"Sin intereses"` sin tocar compras post-corte cuando solo se paga el estado de cuenta actual).
   - **2b:** Cubre cuotas MSI exigibles del ciclo actual en orden de vencimiento (`creditStatementCycleKey` como `lastPaidKey`, consumiendo primero cualquier abono parcial previo de esa obligación).
   - **2a-2:** Lleva el saldo revolvente restante (incluyendo compras post-corte) hasta `$0.00` antes de aplicar excedentes a cuotas futuras o abonos parciales.
   - **Prioridad parcial:** Completa primero las cuotas más antiguas que ya tenían un abono parcial pendiente.
   - **2c:** Aplica excedentes a cuotas MSI de ciclos futuros en orden cronológico global (`nextUnpaidDueDateIso`) mientras alcance para la mensualidad completa (`isObligationPaidThisPeriod` actualizado con `comparePeriodKeys` para conservar cubiertas las cuotas prepagadas).
   - **2d:** Si queda un remanente `< siguiente mensualidad`, se guarda en `credit_card_payment_receipts` como abono parcial hacia la cuota próxima más cercana (`partialMsiObligationId`, `partialMsiInstallmentNumber`, `partialMsiAppliedCents`, `partialMsiRemainingCents`) sin modificar el monto de cuota de la obligación; en pagos posteriores se consumen los abonos parciales más antiguos primero (`consumedPartialsJson`).
   - **2e:** `deleteMovementTransaction` revierte atómicamente desde el recibo: restaura el saldo líquido, saldo revolvente, snapshots de obligaciones y `partialMsiRemainingCents += consumedCents` en los recibos previos afectados antes de eliminar recibo y movimiento (`ΔnetWorth == 0`).

3. **Migración Room `7 → 8` y esquema `8.json` (`Entities.kt`, `FlujoControlDatabase.kt`):**
   - `CURRENT_VERSION = 8` con `MIGRATION_7_8` agregando `partialMsiObligationId`, `partialMsiInstallmentNumber`, `partialMsiAppliedCents`, `partialMsiRemainingCents` y `consumedPartialsJson` en `credit_card_payment_receipts` (sin modificar las migraciones `1→2` a `6→7`).
   - Esquema `app/schemas/com.example.data.local.FlujoControlDatabase/8.json` exportado (`27,541 bytes > 10 KB`, `version = 8`, `identityHash = f316b684ee5bd27ab317da77d56179f1`).

4. **UI y ViewModel (`Dialogs.kt`, `MainActivity.kt`, `MainViewModel.kt`):**
   - `MainViewModel` expone `pendingPartialReceipts` en `FlujoUiState` y descuenta los abonos parciales pendientes dentro de `FinancialEngine.computeMetrics` (`msiRemainingPrincipalCents`, `totalDebtCents`, `paymentNoInterestCents` y crédito disponible).
   - `PayCardDialog` muestra **Pago para no generar intereses**, **Pago mínimo**, **Deuda total** (y el abono parcial acumulado a MSI cuando existe), acepta cualquier monto hasta la deuda total neta y muestra error inline `"El pago supera tu deuda total de $X"` sin cerrar el diálogo ni llamar `onPay` si se excede.

5. **Versión y pruebas adaptadas (`app/build.gradle.kts`, suites de prueba):**
   - Bump a `versionCode = 12`, `versionName = "6.2.2"`.
   - Agregada `PhaseRonda622BankPaymentTest.kt` (6 casos: sobrepago `$1,900` con `$4.16` parcial, consumo en siguiente pago `$50` dejando `$11.97`, rechazo `> deuda total` en DAO + `PayCardDialog`, pago `$300` parcial sobre `$100 rev + $476.87 MSI`, reversión exacta en cadena y pago adelantado el 20 para el 04-dic + migración `7→8` y `8.json`).
   - Pruebas existentes adaptadas por el cambio de regla en 6.2.2:
     - `CreditCardCutoffAndMathAuditTest.escenario3`: `3a` ahora acepta sobrepago sobre revolvente + MSI del ciclo generando abono parcial (y rechaza `> $8,500.00` deuda total); `3b` valida el abono parcial cuando se paga más del revolvente pero menos de una cuota MSI completa; `escenario6` registra `MIGRATION_7_8`.
     - `PhaseRonda6BankCardTest.r6_03`: ajustado el saldo revolvente inicial a `$350.00` para reflejar el nuevo orden 6.2.2 (revolvente llega a `$0` antes de cubrir `$250` de MSI del ciclo) y un segundo pago de `$50.00` queda como abono parcial sin avanzar `msi_due` más allá de `4/9`.
     - Builders de pruebas de migración (`Phase0MigrationAndBackupTest`, `PhaseRonda2Test`, `PhaseRonda4Test`, `PhaseRonda41Test`, `MathAndCopilotV614Test`, `CreditCardCutoffAndMathAuditTest`) actualizados añadiendo `MIGRATION_7_8`.

### 5.2 Verificación filtrada y compilación (`v6.2.2`)

- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.
- **Comando ejecutado (sustituyendo `./gradlew` por `gradle`, obligatorio en este entorno; solo las 3 suites solicitadas):**
  `gradle :app:testDebugUnitTest --tests "*PhaseRonda622BankPaymentTest*" --tests "*CreditCardCutoffAndMathAuditTest*" --tests "*PhaseRonda6BankCardTest*" --console=plain`

```text
> Task :app:compileDebugKotlin UP-TO-DATE
> Task :app:compileDebugJavaWithJavac UP-TO-DATE
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 44s
32 actionable tasks: 3 executed, 29 up-to-date
Configuration cache entry reused.
```

**Resultados XML (`app/build/test-results/testDebugUnitTest/`):**
- `com.example.PhaseRonda622BankPaymentTest`: **`6` tests (`0` failures, `0` errors, `0` skipped, `10.436s`)**
- `com.example.CreditCardCutoffAndMathAuditTest`: **`9` tests (`0` failures, `0` errors, `0` skipped, `0.622s`)**
- `com.example.PhaseRonda6BankCardTest`: **`7` tests (`0` failures, `0` errors, `0` skipped, `9.737s`)**
- **Total ejecutado (suite filtrada):** **`22` pruebas en `3` suites (`0` fallos, `100%` exitosas)**.

---

## 6. Ronda 6.2.3 — Sincronización pago de préstamo / pago programado

> **Invariantes preservadas:** No se modificó la lógica `CREDIT` (`payCreditCardTransaction`), ni ninguna fórmula monetaria (`Money.kt` / `HALF_EVEN`), ni la regla MSI `totalInstallments == null`, ni las optimizaciones de v6.2.1, ni el cifrado SQLCipher AES-256, ni los pins TLS, ni la respuesta rápida en notificación permanente, ni el esquema Room (`CURRENT_VERSION = 8`, sin nueva migración). En este entorno se usó `gradle` (equivalente directo del contenedor a `./gradlew`).

### 6.1 Causa raíz y reglas implementadas

- **Causa raíz:** En `MainViewModel.payCard()`, la rama `else` para cuentas no `CREDIT` (`LOAN` / `DEPARTMENTAL_CREDIT`) solo insertaba el movimiento `CREDIT_PAYMENT` con `obligationId = null` sin actualizar `lastPaidKey` ni `paidInstallments` en la obligación vinculada, dejando el pago programado como `"Pendiente"` en Inicio (`Próximos 14 días`), Pagos programados, Calendario y desglose de Cuentas.
- **Regla de clave por fecha de vencimiento (`FinancialEngine.kt:1157-1195`):** `targetDueDateForLoanPaymentIso(ob, paymentDateIso, debtAccount)` resuelve la fecha límite objetivo (p. ej. `2026-12-04` tanto si se paga el `2026-11-20` como el `2026-12-03`), garantizando que `lastPaidKey = periodKey(ob, targetDueIso)` (`"M-2026-12"`) y nunca la clave del día de pago.
- **Pago completo vs. abono parcial (`FlujoControlDao.payNonCreditDebtTransaction`, `1655-1731`):**
  - Selecciona la obligación activa vinculada (`linkedAccountId == toDebtAccountId`, `!done`, `!isCutoffNotice`, `type != "INCOME"`), priorizando aún no cubiertas en el periodo, vencimiento más cercano (`nextDueDate`), empate por monto exacto (`amountCents == amount`) e `id`.
  - Registra `CREDIT_PAYMENT` con `obligationId = targetOb?.id`.
  - **Pago completo (`amountCents >= targetOb.amountCents`):** marca `lastPaidKey = periodKey(targetOb, targetDueIso)` y, por decisión confirmada de producto, si tiene plazo fijo (`totalInstallments != null || paidInstallments != null`), avanza `paidInstallments + 1` (acotado a `totalInstallments`, marcando `done = true` al completar o en frecuencia `"ONCE"`).
  - **Abono parcial (`amountCents < targetOb.amountCents`):** registra el movimiento con `obligationId` y descuenta el saldo del préstamo, pero **NO** marca `lastPaidKey` ni avanza cuotas (`paidInstallments`).
- **Reconciliación idempotente acotada por cuenta (`FlujoControlDao.kt:133-138, 1741-1808`, `MainViewModel.kt:766, 779`):**
  - Ejecutada en `Dispatchers.IO` al iniciar `MainViewModel` y al navegar a `AppScreen.ACCOUNTS`.
  - Usa `@Query getCreditPaymentsToAccountInWindow(toAccountId, afterDate, upToDate)` dentro de la ventana `(previousDueDateIsoForWindow, targetDueDateForLoanPaymentIso]` para vincular `obligationId`, marcar `lastPaidKey` y avanzar cuota sin crear movimientos ni alterar saldos; ejecuciones repetidas retornan `0`.
- **Reversión segura al borrar movimiento (`FlujoControlDao.deleteMovementTransaction`, `764` y `1590-1644`):**
  - `revertNonCreditDebtPaymentObligationInternal` solo limpia `lastPaidKey = null` y decrementa `paidInstallments` cuando: (a) el movimiento borrado cubrió `>= ob.amountCents`, (b) `ob.lastPaidKey` coincide con el periodo del movimiento (`movDateKey` o `movTargetKey`), y (c) no existe otro movimiento completo restante para ese mismo periodo. Nunca borra un `lastPaidKey` de un periodo posterior ni revierte al borrar abonos parciales.

### 6.2 Coherencia visual y etiquetas (decisiones Q1 / Q2 confirmadas)

- **`AccountsScreen.kt:1155-1240`:** Movida la palomita verde (`Icons.Default.CheckCircle`) exclusivamente dentro del badge `"Cubierto"` (`isPaid == true`). Cuando la obligación está `"Pendiente"` (`!isPaid && !ob.isCutoffNotice && account.type != "CREDIT"`), muestra un `OutlinedButton("Confirmar")` explícito (`testTag("confirm_account_obligation_${ob.id}")`) en lugar de una palomita; una vez cubierta, oculta el botón.
- **`DashboardScreen.kt:484-497`:** Renombrado `"Abonar TDC"` → `"Abonar"` (`testTag("dashboard_abonar_debt_${ob.id}")`) para préstamos/departamentales pendientes (los elementos cubiertos ya se excluyen de `next14` y `overdue` en `FinancialEngine.computeMetrics`).
- **`CalendarScreen.kt:957-995`:** Protegidos los botones `"Pagar tarjeta"`, `"Confirmar pago"` y `"Confirmar ingreso"` con `!isPaid` para no mostrar botones de cobro cuando el periodo ya está cubierto. (`ObligationsScreen` y `NotificationsScreen` ya los ocultaban con `!paidThisPeriod`).

### 6.3 Versión, mapa de cambios y pruebas (`v6.2.3` / `versionCode = 13`)

| Archivo | Cambios Clave | Referencia |
| --- | --- | --- |
| `FinancialEngine.kt` | `targetDueDateForLoanPaymentIso`, `previousDueDateIsoForWindow` | `1157-1195` |
| `FlujoControlDao.kt` | `getCreditPaymentsToAccountInWindow`, `payNonCreditDebtTransaction`, `reconcilePendingNonCreditObligationsTransaction`, `revertNonCreditDebtPaymentObligationInternal` | `133-138`, `764`, `1582-1808` |
| `MainViewModel.kt` | Reconciliación en `init`/`navigateTo(ACCOUNTS)` y rama no-`CREDIT` en `payCard` | `766`, `779`, `1880-1900` |
| `DashboardScreen.kt` | Etiqueta `"Abonar"` y `testTag("dashboard_abonar_debt_*")` | `484-497` |
| `AccountsScreen.kt` | Badge `"Cubierto"` con palomita; botón explícito `"Confirmar"` solo si `!isPaid` | `1155-1240` |
| `CalendarScreen.kt` | Ocultar acciones de pago/confirmación cuando `isPaid == true` | `957-995` |
| `app/build.gradle.kts` | Bump `versionCode = 13`, `versionName = "6.2.3"` | `15-16` |
| `PhaseRonda622BankPaymentTest.kt` | Aserción de versión relajada (`>= 12` / `>= "6.2.2"`) para permitir 6.2.3+ | `547-552` |
| `PhaseRonda623LoanSyncTest.kt` | 7 pruebas unitarias/Robolectric/Compose para todos los escenarios 6.2.3 | `1-468` |

### 6.4 Verificación filtrada y compilación (`v6.2.3`)

- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.
- **Comando ejecutado (sustituyendo `./gradlew` por `gradle`, obligatorio en este entorno; solo las 3 suites solicitadas):**
  `gradle :app:testDebugUnitTest --tests "*PhaseRonda623LoanSyncTest*" --tests "*CreditCardCutoffAndMathAuditTest*" --tests "*PhaseRonda6BankCardTest*" --console=plain`

```text
> Task :app:compileDebugKotlin UP-TO-DATE
> Task :app:compileDebugJavaWithJavac UP-TO-DATE
> Task :app:bundleDebugClassesToCompileJar UP-TO-DATE
> Task :app:bundleDebugClassesToRuntimeJar UP-TO-DATE
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 44s
32 actionable tasks: 3 executed, 29 up-to-date
Configuration cache entry reused.
```

**Resultados XML (`app/build/test-results/testDebugUnitTest/`):**
- `com.example.PhaseRonda623LoanSyncTest`: **`7` tests (`0` failures, `0` errors, `0` skipped, `9.67s`)**
- `com.example.CreditCardCutoffAndMathAuditTest`: **`9` tests (`0` failures, `0` errors, `0` skipped, `0.706s`)**
- `com.example.PhaseRonda6BankCardTest`: **`7` tests (`0` failures, `0` errors, `0` skipped, `9.673s`)**
- **Total ejecutado (suite filtrada):** **`23` pruebas en `3` suites (`0` fallos, `100%` exitosas)**.

---

## 7. Ronda 6.2.4 — Tema: claves unificadas + color personalizado

### 7.1 Causa raíz del fallo de selección de color

- En `ui/theme/Color.kt`, `M3ThemePalettes.ALL_THEMES` exponía 10 paletas con claves de usuario (`ROYAL_BLUE`, `EMERALD`, `INDIGO_VIOLET`, `RUBY_ROSE`, `AMBER_GOLD`, `OCEAN_CYAN`, `CORAL_ORANGE`, `FOREST_TEAL`, `AMETHYST_PURPLE`, `TITANIUM_SLATE`).
- En `domain/FinancialEnums.kt`, `ALLOWED_THEME_COLORS` tenía un conjunto desfasado de nombres (`ROYAL_SAPPHIRE`, `EMERALD_MINT`, `AMETHYST_VIOLET`, etc.) donde únicamente coincidían `PURE_WHITE_MONO` y `AMBER_GOLD`.
- Al pulsar cualquier otro tema, `setThemeColor()` llamaba a `FinancialEnums.sanitizeThemeColor()`, que rechazaba la clave y devolvía `"PURE_WHITE_MONO"`.

### 7.2 Solución implementada y archivos modificados

| Archivo | Cambio realizado | Líneas aprox. |
|---|---|---|
| `ui/theme/Color.kt` | Fuente única de verdad (`ALL_THEME_KEYS`), soporte `"CUSTOM"`, validación estricta `#RRGGBB` (`STRICT_CUSTOM_HEX_REGEX`), generación tonal M3 (`buildCustomSeedFromHex`, `resolveSeed`) y contraste WCAG 2.1 (`pickBestOnColor`, `wcagContrastRatio`, `relativeLuminance`) | `284-446` |
| `domain/FinancialEnums.kt` | `ALLOWED_THEME_COLORS = M3ThemePalettes.ALL_THEME_KEYS`; `sanitizeThemeColor()` acepta las 10 paletas + `PURE_WHITE_MONO` + `CUSTOM`; helpers `isValidCustomThemeHex` y `sanitizeCustomThemeHex` | `237`, `355-370` |
| `ui/theme/Theme.kt` | `buildFlujoM3ColorScheme` y `MyApplicationTheme` aceptan `customThemeColorHex` y delegan en `M3ThemePalettes.resolveSeed()` | `24-33`, `147-163` |
| `data/security/AiCredentialsRepository.kt` | Persistencia cifrada de `cfg_theme_color_custom_hex` (`getCustomThemeColorHex` / `setCustomThemeColorHex`) | `487-499`, `539` |
| `domain/BackupAndAiHelper.kt` | Exportación condicional de `theme_color_custom_hex` cuando `themeColor == "CUSTOM"` y parseo seguro en `parseBackupJson` (ignora hex corrupto sin lanzar excepción; fallback a `PURE_WHITE_MONO` si `CUSTOM` no tiene hex válido) | `19`, `72-86`, `248-262`, `736` |
| `viewmodel/MainViewModel.kt` | `FlujoUiState.customThemeColorHex`, `_customThemeColorHex`, lectura/escritura dual (`SharedPreferences` + `AiCredentialsRepository`), guardia de arranque si `CUSTOM` carece de hex válido, `setCustomThemeColor(rawHex)` y respaldo/restauración | `206`, `956-971`, `3290`, `3421`, `3457-3466`, `3583` |
| `MainActivity.kt` | Pasa `customThemeColorHex = state.customThemeColorHex` a `MyApplicationTheme` y `onSelectCustomThemeColor = { vm.setCustomThemeColor(it) }` a `SettingsScreen` | `795`, `1847` |
| `ui/screens/DataAndSettingsScreens.kt` | Tarjeta `"Personalizado"` (`testTag("theme_color_CUSTOM")`) y diálogo `CustomThemeColorPickerDialog` con espectro de tono (`Hue` slider), cuadrícula de 12 tonos, campo `#RRGGBB`, botón de vista previa en vivo y acciones `"Cancelar"` / `"Aplicar"` | `735-736`, `1055`, `2360`, `3065-3330` |
| `app/build.gradle.kts` | Incremento de versión: `versionCode = 14`, `versionName = "6.2.4"` (sin modificar `namespace`, `applicationId` ni `signingConfigs`) | `15-16` |
| `PhaseRonda623LoanSyncTest.kt` | Aserción de versión relajada (`>= 13` / `>= "6.2.3"`) para compatibilidad con 6.2.4 | `364-368` |
| `PhaseRonda624ThemeColorTest.kt` | Nueva suite con 5 pruebas (claves unificadas, generación M3 y contraste WCAG `>= 4.5:1`, hex inválido sin crashes, backup/restore y flujo Compose/ViewModel + versión `6.2.4`) | `1-285` |

### 7.3 Generación dinámica Material 3 y contraste WCAG 2.1

- `buildCustomSeedFromHex(hex)` convierte `#RRGGBB` a HSL:
  - **Modo claro (`light`):** `primaryLight` usa saturación y luminosidad acotadas para legibilidad (`L` en `[0.28, 0.56]`); `primaryContainerLight` genera un tinte suave (`L = 0.90`, saturación moderada).
  - **Modos oscuros (`dark` AMOLED y `m3dark`):** `primaryDark` produce un tono luminoso (`L` en `[0.72, 0.84]`); `primaryContainerDark` genera un contenedor profundo (`L` en `[0.22, 0.34]`).
- `pickBestOnColor(bg)` evalúa la luminancia relativa WCAG 2.1 contra blanco (`#FFFFFF`) y negro (`#000000`) y elige el que maximiza el ratio (garantizado `>= 4.5:1` en todo el rango `#000000`–`#FFFFFF`), aplicándolo tanto a `onPrimary` como a `onPrimaryContainer`.
- Si el hex es nulo o inválido, `resolveSeed()` vuelve de forma segura a `PURE_WHITE_MONO` sin lanzar excepciones.

### 7.4 Verificación filtrada y compilación (`v6.2.4`)

- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.
- **Comando ejecutado (sustituyendo `./gradlew` por `gradle`, obligatorio en este entorno; solo las 2 suites solicitadas):**
  `gradle :app:testDebugUnitTest --tests "*PhaseRonda624ThemeColorTest*" --tests "*Phase4AccessibilityAndVisualTest*" --console=plain`

```text
> Task :app:compileDebugKotlin UP-TO-DATE
> Task :app:compileDebugJavaWithJavac UP-TO-DATE
> Task :app:bundleDebugClassesToCompileJar UP-TO-DATE
> Task :app:bundleDebugClassesToRuntimeJar UP-TO-DATE
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 36s
32 actionable tasks: 3 executed, 29 up-to-date
Configuration cache entry reused.
```

**Resultados XML (`app/build/test-results/testDebugUnitTest/`):**
- `com.example.PhaseRonda624ThemeColorTest`: **`5` tests (`0` failures, `0` errors, `0` skipped, `10.565s`)**
- `com.example.Phase4AccessibilityAndVisualTest`: **`3` tests (`0` failures, `0` errors, `0` skipped, `0.06s`)**
- **Total ejecutado (suite filtrada):** **`8` pruebas en `2` suites (`0` fallos, `100%` exitosas)**.

---

## 8. Build release (quitar `debuggable`, minificar y aislar `ui-tooling`)

> **Nota sobre versión y estado actual del proyecto:** El prompt referenciaba `versionCode 11 / versionName "6.2.1"` y Room `v7` (previos a las rondas 6.2.2–6.2.4). Siguiendo la regla *"Genera el APK de release con la MISMA versión actual... No subas la versión ni cambies namespace ni applicationId"*, se conservó la versión real vigente en `app/build.gradle.kts` (`versionCode = 14`, `versionName = "6.2.4"`), `namespace = "com.example"`, `applicationId = "com.aistudio.flujocontrol.pro"` y Room `CURRENT_VERSION = 8` sin degradar versiones ni modificar código Kotlin, fórmulas monetarias, cifrado, pins, notificaciones ni widgets.

### 8.1 Cambios en `app/build.gradle.kts`

1. **Bloque `buildTypes.release` (`app/build.gradle.kts:40-49`):**
   - Agregado explícitamente `isDebuggable = false`.
   - Conservados `isMinifyEnabled = true`, `isShrinkResources = true`, `isCrunchPngs = false` y `proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")`.
   - **`signingConfig`:** Se mantuvo intacto `signingConfig = signingConfigs.getByName("release")` del entorno (`KEYSTORE_PATH` o `${rootDir}/my-upload-key.jks`, `STORE_PASSWORD`, `KEY_PASSWORD`, `keyAlias = "upload"`), sin inventar keystores ni contraseñas.
2. **Dependencias `ui-tooling` (`app/build.gradle.kts:124-126`):**
   - Movido `libs.androidx.compose.ui.tooling.preview` de `implementation(...)` a `debugImplementation(...)` (junto con `libs.androidx.compose.ui.tooling`, que ya estaba en `debugImplementation`).
   - Verificado mediante `grep` en `app/src/main` que ningún archivo fuente importa `androidx.compose.ui.tooling.*`, por lo que `release` y `debug` compilan sin cambios de código.

### 8.2 Resultado de `gradle :app:assembleRelease` y verificación técnica

- **Comando ejecutado (sin correr suites de tests, usando `gradle` en este contenedor):**
  `gradle :app:assembleRelease --console=plain`
- **Tareas completadas con éxito:** `:app:kspReleaseKotlin`, `:app:compileReleaseKotlin`, `:app:processReleaseManifestForPackage`, `:app:lintVitalAnalyzeRelease`, `:app:lintVitalRelease`, `:app:minifyReleaseWithR8`, `:app:convertShrunkResourcesToBinaryRelease` y `:app:optimizeReleaseResources`.
- **Bloqueo exclusivamente de firma (`:app:packageRelease FAILED`):** En el contenedor no existe `/app/applet/my-upload-key.jks` ni están definidas las variables de entorno `KEYSTORE_PATH`, `STORE_PASSWORD` y `KEY_PASSWORD`. Por esta razón **no se pudo empaquetar el archivo final `app-release.apk` dentro del contenedor**; la configuración queda lista para que el flujo de exportación/APK de AI Studio o un entorno con el keystore de upload genere el APK firmado directamente.
- **Compilación debug (`compile_applet`):** `Build succeeded - the applet is compiled` (confirma que mover `ui-tooling-preview` a `debugImplementation` mantiene intacto el build debug).

### 8.3 Evidencia verificada (`aapt2`, `apkanalyzer`, R8 y classpath de release)

1. **`debuggable = false` verificado en manifiesto de release:**
   - **Debug (`app/build/outputs/apk/debug/app-debug.apk`):** `apkanalyzer manifest debuggable` devuelve `true` y `aapt2 dump xmltree --file AndroidManifest.xml` muestra `android:debuggable(0x0101000f)=true` y `androidx.compose.ui.tooling.PreviewActivity`.
   - **Release (`app/build/intermediates/packaged_manifests/release/processReleaseManifestForPackage/AndroidManifest.xml` y manifiesto binario dentro de `resources-release-optimize.ap_`):** `aapt2 dump xmltree --file AndroidManifest.xml` confirma `package="com.aistudio.flujocontrol.pro"`, `versionCode=14`, `versionName="6.2.4"`, **ausencia total de `android:debuggable`** (evaluado estrictamente como `debuggable = false` por Android/AGP con `isDebuggable = false`) y **ausencia total de `PreviewActivity`**.
2. **`ui-tooling` / `PreviewActivity` ausentes en release:**
   - `gradle :app:dependencies --configuration releaseRuntimeClasspath` → sin coincidencias de `tooling`.
   - `app/build/outputs/mapping/release/mapping.txt` (`65 MB`) → sin coincidencias de `androidx.compose.ui.tooling` ni `PreviewActivity`.
   - `grep -aE "androidx/compose/ui/tooling|PreviewActivity" app/build/intermediates/dex/release/minifyReleaseWithR8/classes.dex` → `NONE_IN_RELEASE_DEX_BYTES`.
3. **Comparación de tamaños (`app-debug.apk` vs artefactos R8/shrunk de release):**
   - **APK Debug actual (`app/build/outputs/apk/debug/app-debug.apk`):** **`36,425,082` bytes (`34.74 MB`)** (`84,492,878` bytes sin comprimir en 582 entradas, con **10 archivos `.dex` = `68,559,360` bytes / `65.38 MB` sin comprimir** + `resources.arsc` = `757,032` bytes).
   - **Artefactos de release generados por R8 + shrinker (previos al ZIP firmado de `:app:packageRelease`):**
     - **DEX único minificado (`app/build/intermediates/dex/release/minifyReleaseWithR8/classes.dex`):** **`4,902,764` bytes (`4.68 MB` sin comprimir)** — reducción de **92.8%** frente a los 10 `.dex` de debug.
     - **Recursos reducidos y optimizados (`resources-release-optimize.ap_`):** **`1,313,883` bytes (`1.25 MB`)**.
     - **Librerías nativas stripped (`stripped_native_libs/release`):** **`13,438,212` bytes (`12.82 MB` sin comprimir)**.
   - **APK Release final:** No generado en el contenedor por falta de keystore de firma (`my-upload-key.jks`); la compilación, minificación R8, reducción de recursos y manifiesto no depurable quedaron verificados al 100%.

---

## 9. Ronda 6.2.5 — Copiloto: Modelos Gemini vigentes + Contexto configurable + Adjuntos + Fix teclado + Historial de chats

- **Versión (`app/build.gradle.kts:15-16`):** `versionCode = 15`, `versionName = "6.2.5"`.
- **Base de datos y respaldo:** Sin cambios de esquema Room (permanece `CURRENT_VERSION = 8`) y sin cambios de formato de respaldo (`BackupBundleV3`). Intactos la matemática financiera, MSI, pagos de tarjeta/préstamos, temas, widgets, pins TLS, SQLCipher y proveedores DeepSeek/Claude/OpenAI.

### 9.1 Cambios implementados y archivos modificados

| Archivo | Cambios clave |
| --- | --- |
| `app/build.gradle.kts` | `versionCode = 15`, `versionName = "6.2.5"` (manteniendo `namespace`, `applicationId`, `signingConfigs` y `buildTypes`). |
| `domain/FinancialEnums.kt` | Catálogo Gemini actualizado a los 4 modelos vigentes (`gemini-3.8-flash` por defecto, `gemini-3.6-flash`, `gemini-3.5-flash-lite`, `gemini-3.1-flash-lite`); eliminados los 6 modelos retirados; `GEMINI_FALLBACK_ORDER`, `geminiFallbackChain` y migración automática vía `sanitizeAiModel`. |
| `data/security/AiCredentialsRepository.kt` | Default `gemini-3.8-flash`; persistencia cifrada de `contextMode` (`ANONYMIZED` / `FULL` / `CUSTOM` / `FREE`), toggles granulares (`ctxIncludeAccountNames`, `ctxIncludeBalances`, `ctxIncludeMovements`, `ctxMovementsLimit` 10/20/50, `ctxIncludeObligations`, `ctxIncludeGoals`) y `freeContextText` (tope 2,000 caracteres). |
| `domain/BackupAndAiHelper.kt` | `AiContextMode`, `buildCopilotContext(...)` con recorte progresivo según presupuesto de tokens (`ECONOMY=650`, `NORMAL=1500`, `DETAILED=3200`), `CopilotExportMessage`, `formatCopilotSessionAsPlainText(...)` y `CopilotAttachmentHelper` (imágenes y archivos de texto UTF-8 hasta 200 KB con truncado seguro a 12,000 chars y rechazo explícito de PDF/binarios). |
| `data/local/FlujoControlDao.kt` | Proyección `CopilotSessionMessageCountTuple` y query `getCopilotMessageCountsBySession()` para mostrar conteo real de mensajes en la lista de chats guardados. |
| `viewmodel/MainViewModel.kt` | Campos de contexto en `AiConfigState`, restauración automática de la sesión activa (`PREF_ACTIVE_COPILOT_SESSION_ID = "pref_active_copilot_session_id"` con fallback a la conversación más reciente `ORDER BY updatedAt DESC`), `copilotSessionMessageCounts`, `exportCopilotSessionText`, soporte de adjuntos en `sendCopilotMessage` (guardando únicamente marcador `[Archivo adjunto: <nombre>]` en BD), fallback de modelos Gemini y mensaje claro ante HTTP 404. |
| `ui/screens/DataAndSettingsScreens.kt` | Catálogo Gemini 3.8 en Ajustes, sección `"Contexto para la IA"` con los 4 chips de modo, banner de advertencia de privacidad, 5 interruptores táctiles (`>= 48.dp`), selector de límite de movimientos (10/20/50), campo `"Contexto libre (se envía a la IA)"` y vista previa reactiva scrollable (`13.sp`) con estimación de tokens. |
| `ui/screens/AiCopilotScreen.kt` | Fix de teclado (`MainActivity` + `WindowInsets.ime.union(WindowInsets.navigationBars)` en el compositor inferior, retiro de `.imePadding()` en raíz, colapso de cabecera únicamente cuando `WindowInsets.isImeVisible && ime.getBottom(density) > 0`, `OutlinedTextField` multilínea `2..6` líneas), selector general `OpenDocument` para imágenes/texto con chip único y mensaje de rechazo exacto, acceso visible a `"Chats guardados"` y `"Ver contexto"` (`13.sp` + botón Copiar) y menú `"Exportar"` (`Guardar .txt` + `Compartir`). |
| `MainActivity.kt` | `createTextDocumentLauncher` (`text/plain`) para `chat_copilot_YYYY-MM-DD.txt`, `Scaffold` con `contentWindowInsets` horizontales + superiores en `AppScreen.AICOPILOT`, y cableado de callbacks de adjuntos, contexto y exportación. |
| `PhaseRonda624ThemeColorTest.kt` | Aserción de versión ajustada (`>= 14`, `>= "6.2.4"`). |
| `PhaseRonda625CopilotTest.kt` | Nueva suite con 6 pruebas (`test1`..`test6`) cubriendo catálogo/migración/fallback Gemini, 4 modos de contexto + presupuesto de tokens, persistencia/restauración de sesión activa, adjuntos (texto, truncado, rechazo PDF/binario, marcador BD), exportación `.txt` + humo UI de Copiloto, y UI de Ajustes. |

### 9.2 Verificación de modelos retirados y compilación

- **`grep` en `app/src/main` para modelos retirados (`gemini-3-flash-preview`, `gemini-2.5-flash`, `gemini-2.5-pro`, `gemini-2.0-flash`, `gemini-1.5-flash`, `gemini-3.1-pro-preview`):** `0_MATCHES_CLEAN` (`0` coincidencias).
- **`compile_applet`:** `Build succeeded - the applet is compiled`.

### 9.3 Salida real de pruebas acotadas (`v6.2.5`)

- **Comando ejecutado (corrida acotada sin ejecutar la suite completa):**
  `gradle :app:testDebugUnitTest --tests "*PhaseRonda625CopilotTest*" --tests "*PhaseRonda42Test*" --tests "*MathAndCopilotV614Test*" --tests "*Phase1SecurityTest*" --tests "*PhaseRonda624ThemeColorTest*" --console=plain`

```text
> Task :app:kspDebugKotlin
> Task :app:compileDebugKotlin
...
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 2m 41s
32 actionable tasks: 7 executed, 25 up-to-date
Configuration cache entry reused.
```

**Resultados XML (`app/build/test-results/testDebugUnitTest/`):**
- `com.example.PhaseRonda625CopilotTest`: **`6` tests (`0` failures, `0` errors, `0` skipped, `13.233s`)**
- `com.example.PhaseRonda42Test`: **`6` tests (`0` failures, `0` errors, `0` skipped, `0.945s`)**
- `com.example.MathAndCopilotV614Test`: **`9` tests (`0` failures, `0` errors, `0` skipped, `5.942s`)**
- `com.example.Phase1SecurityTest`: **`8` tests (`0` failures, `0` errors, `0` skipped, `7.622s`)**
- `com.example.PhaseRonda624ThemeColorTest`: **`5` tests (`0` failures, `0` errors, `0` skipped, `1.158s`)**
- **Total ejecutado (suite acotada):** **`34` pruebas en `5` suites (`0` fallos, `100%` exitosas)**.

> **Nota sobre verificación visual de teclado (IME):** Robolectric no renderiza una ventana de teclado virtual interactivo en vivo; el ajuste de insets (`WindowInsets.ime.union(WindowInsets.navigationBars)` y colapso de cabecera condicionado a altura positiva de IME) queda verificado en compilación y pruebas de composición, y conviene validarlo visualmente en el Streaming Emulator al tocar la caja de texto.

---

## 10. Ronda 1 (sobre v6.2.5 / code 15, BD v8) — Inicio y privacidad (ojo en Inicio, encabezado, campana y orden de notificaciones)

- **Base preservada:** `versionCode = 15`, `versionName = "6.2.5"`, esquema Room `v8` sin migraciones ni cambios en formato de respaldo (`BackupBundleV3`), ni cambios en matemática financiera, MSI, pagos de tarjeta, préstamos, temas, widgets o proveedores de IA.

### 10.1 Archivos modificados / agregados

| Archivo | Cambios clave |
| --- | --- |
| `domain/HomePrivacyAndSummaryFormatter.kt` *(nuevo)* | `MASKED_HOME_AMOUNT = "$ ••••••"`, `formatHomeAmount`, `formatLabeledHomeAmount`, `buildSummaryPillContent`, `composeSummaryPillText`, `resolveTopBarBrandTitle`, `resolvePillAmountFontSizeSp` y `formatUnreadBellBadge`. |
| `viewmodel/MainViewModel.kt` | Preferencia persistente `hideAmountsOnHome` (`SharedPreferences`, default `false`) en `FlujoUiState`, `UiPrefsBundle`, `ExtraUiBundle`, `setHideAmountsOnHome(Boolean)` y `toggleHideAmountsOnHome()`. |
| `MainActivity.kt` | `NativeTopBar` reorganizado con `BoxWithConstraints`: título completo `"FlujoControl Pro"` sin recortes en `360dp` y `400dp`, botón de campana fijo en esquina superior derecha con badge rojo (`"9+"` máx.), píldoras de 2 líneas (`DISPONIBLE HOY` y `DEUDAS`) con autoajuste hasta 7 dígitos, FAB en pantallas principales y cableado de `hideAmountsOnHome`. |
| `ui/screens/DashboardScreen.kt` | Botón de ojo (`Visibility` / `VisibilityOff`, `48.dp`) sobre el resumen financiero y enmascaramiento `$ ••••••` de las píldoras superiores y las 4 tarjetas KPI (`LIQUIDEZ HOY`, `DEUDA TOTAL`, `FLUJO DEL MES`, `Patrimonio`) tanto en layout compacto 2x2 como en vista ancha; las pantallas de Cuentas, Movimientos y Gráficas siguen mostrando importes reales. |
| `ui/screens/DataAndSettingsScreens.kt` | Switch `"Ocultar cantidades en Inicio"` con descripción `"Oculta los montos de liquidez, deudas y flujo en la pantalla de inicio"` sincronizado bidireccionalmente con el botón de ojo de Inicio. |
| `data/local/FlujoControlDao.kt` | `markNotificationLogRead` ampliado a `('SCHEDULED', 'SENT', 'MISSED')` y `markAllSentNotificationsRead` ampliado a `('SENT', 'MISSED')` manteniendo orden `DESC`. |
| `ui/screens/NotificationsScreen.kt` | Orden estricto descendente (`sortNotificationsDescending`), agrupación por día (`"Hoy"`, `"Ayer"`, `"d de MMMM"`), filas compactas con punto de color para no leídas, título 1 línea, resumen máx. 2 líneas con elipsis, hora/tiempo relativo a la derecha (`"hace 5 min"`, `"ayer"`, `"4 dic"`), botón `"Marcar todas como leídas"` en cabecera y diálogo compacto de detalle con CTAs intactas (`"Pagar tarjeta"` / `"Confirmar pago"`). Se mantiene `groupNotificationLogs` para compatibilidad con pruebas existentes. |
| `PhaseRonda626Ronda1Test.kt` *(nuevo)* | Suite acotada de 4 pruebas cubriendo formato oculto vs normal y alcance exclusivo de Inicio, persistencia tras reinicio y sincronización ojo↔Ajustes, ordenamiento descendente y agrupación por día, y composición `360dp`/`400dp` con campana `9+`, píldoras de 7 dígitos y diálogo compacto. |

### 10.2 Salida real de pruebas acotadas y compilación

- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.
- **Comando ejecutado (corrida acotada sin ejecutar la suite completa):**
  `gradle :app:testDebugUnitTest --tests "*PhaseRonda626Ronda1Test*" --console=plain`

```text
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 40s
32 actionable tasks: 3 executed, 29 up-to-date
Configuration cache entry reused.
```

- **Resultado XML (`app/build/test-results/testDebugUnitTest/TEST-com.example.PhaseRonda626Ronda1Test.xml`):**
  - `com.example.PhaseRonda626Ronda1Test`: **`4` tests (`0` failures, `0` errors, `0` skipped, `12.247s`)**.

### 10.3 Verificación manual sugerida (360 dp y 400 dp)

1. **Ojo en Inicio y persistencia:** En Inicio, toca el icono de ojo junto a `"Resumen financiero"`: `DISPONIBLE HOY`, `DEUDA TOTAL` y los 4 KPI muestran `$ ••••••` (conservando etiquetas); entra a Cuentas y confirma que los saldos reales siguen visibles; ve a Ajustes → Seguridad y Privacidad y verifica que `"Ocultar cantidades en Inicio"` está activo; cierra y reabre la app y confirma que el modo privado persiste.
2. **Encabezado y píldoras (`360 dp` y `400 dp`):** En la barra superior verifica que `"FlujoControl Pro"` se lee completo sin `"Fl..."`, que `DISPONIBLE HOY` y `DEUDAS` muestran etiqueta arriba y monto íntegro abajo sin `"..."`, y que la campana está en la esquina superior derecha sin chocar con el título ni tapar el contenido.
3. **Notificaciones:** Toca la campana para abrir el centro de notificaciones, verifica el orden de más reciente a más antigua agrupado bajo `"Hoy"`, `"Ayer"` y fechas en español, confirma el punto de color en no leídas, toca una fila para abrir el diálogo compacto y marcarla como leída, y prueba `"Marcar todas como leídas"`.

---

## 11. Ronda 2 (`v6.2.6` / `versionCode = 16`, BD `v8`) — Respaldo automático periódico + Movimientos (cuenta preseleccionada y calendario M3)

- **Versión (`app/build.gradle.kts:15-16`):** `versionCode = 16`, `versionName = "6.2.6"` (manteniendo `namespace`, `applicationId` y `signingConfigs`).
- **Base de datos y respaldo:** Sin cambios de esquema Room (permanece `CURRENT_VERSION = 8`, sin migraciones nuevas) y sin cambios al formato de respaldo JSON (`BackupBundleV3`). Intactos la matemática financiera, MSI, pagos de tarjeta/préstamos, temas, widgets y proveedores de IA.

### 11.1 Archivos modificados / agregados

| Archivo | Cambios clave |
| --- | --- |
| `app/build.gradle.kts` | Bump a `versionCode = 16`, `versionName = "6.2.6"`. |
| `AutoBackupManager.kt` *(nuevo)* | `AutoBackupFrequency` (`OFF`, `DAILY(1d)`, `WEEKLY(7d)`, `BIWEEKLY(15d)`, `MONTHLY(30d)`), persistencia en `SharedPreferences`, programación WorkManager `PeriodicWorkRequest` (`ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE`) y cancelación al apagar, reutilización exacta de `BackupAndAiHelper.exportBackupJson` (`BackupBundleV3`), archivo `flujocontrol_respaldo_auto_YYYY-MM-DD_HHmm.json` (SAF carpeta elegida vía `OpenDocumentTree` o `MediaStore.Downloads/Descargas/FlujoControl` en Android 10+ / fallback app Downloads), retención estricta de los últimos `5` respaldos y notificación en `ReminderNotificationWorker` + `NotificationLogTracker` (sin ruido cuando está desactivado). |
| `AutoBackupWorker.kt` *(nuevo)* | `CoroutineWorker` que verifica si el respaldo automático está habilitado, controla reintentos (`<= 3`) y batería, y ejecuta `AutoBackupManager.executeAutoBackup`. |
| `NotificationReceiver.kt` | Re-sincroniza `AutoBackupManager.syncScheduleFromPreferences(context)` en `ACTION_BOOT_COMPLETED` y `ACTION_MY_PACKAGE_REPLACED`. |
| `viewmodel/MainViewModel.kt` | Campos de respaldo automático y `lastMovementAccountId` en `FlujoUiState` (`Ronda4Bundle` / `ExtraUiBundle`), sincronización inicial en `init`, acciones `setAutoBackupEnabled`, `setAutoBackupFrequency`, `setAutoBackupFolderTreeUri` y guardado persistente de `PREF_LAST_MOVEMENT_ACCOUNT_ID` al registrar movimiento en `addMovement`. |
| `ui/screens/DataAndSettingsScreens.kt` | Sección **Respaldo automático** (`auto_backup_card`) en Ajustes: switch (`auto_backup_switch`), chips de frecuencia (`Diaria` / `Semanal` / `Quincenal` / `Mensual`), etiqueta de destino, botón para elegir carpeta personalizada (`OpenDocumentTree`) o volver a Descargas, nota de retención (últimos 5 respaldos) y estado del último respaldo (`auto_backup_last_status`). |
| `ui/screens/AccountsScreen.kt` | Callback `onActiveAccountChanged` emitiendo la cuenta activa visible en las pestañas activas (`null` en Canceladas). |
| `ui/screens/MovementsScreen.kt` | Callback `onAccountFilterChanged` sincronizado con el filtro activo de cuenta. |
| `ui/components/Dialogs.kt` | `resolvePreselectedMovementAccountId` (prioridad: filtro activo → última cuenta usada persistida → primera cuenta elegible); componente reutilizable `FlujoDatePickerField` de solo lectura con selector Material 3 `DatePickerDialog` (`YYYY-MM-DD` sin restricción de pasado/futuro) aplicado en `MovementFormDialog` (`movement_date_input`) y `ObligationFormDialog` (`obligation_first_due_date_input` en compras a meses y `obligation_once_due_date_input` en frecuencia `Única vez`). |
| `MainActivity.kt` | Registro de `OpenDocumentTree` persistible (`takePersistableUriPermission`), rastreo de cuenta activa en Movimientos/Cuentas para preseleccionar en `MovementFormDialog` y cableado completo hacia `SettingsScreen`, `AccountsScreen` y `MovementsScreen`. |
| `PhaseRonda627Ronda2Test.kt` *(nuevo)* | 4 pruebas Robolectric/Compose (`r2_01` intervalos WorkManager 1/7/15/30d y cancelación en OFF; `r2_02` ejecución real con `BackupBundleV3`, nombre único, retención estricta de 5 archivos y notificaciones de éxito/error; `r2_03` prioridad de preselección de cuenta y persistencia de `lastMovementAccountId`; `r2_04` `FlujoDatePickerField` con formato `YYYY-MM-DD`, fechas pasadas/futuras y apertura del diálogo en Movimientos y Pagos programados). |

### 11.2 Salida real de pruebas acotadas y compilación

- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.
- **Comando ejecutado (corrida acotada sin ejecutar la suite completa):**
  `gradle :app:testDebugUnitTest --tests "*PhaseRonda627Ronda2Test*" --console=plain`

```text
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 42s
32 actionable tasks: 3 executed, 29 up-to-date
Configuration cache entry reused.
```

- **Resultado XML (`app/build/test-results/testDebugUnitTest/TEST-com.example.PhaseRonda627Ronda2Test.xml`):**
  - `com.example.PhaseRonda627Ronda2Test`: **`4` tests (`0` failures, `0` errors, `0` skipped, `13.684s`)**
    - `r2_01_autoBackupWorkManagerSchedule_intervalsSwitchAndOffCancellation` (`0.68s`)
    - `r2_02_autoBackupExecution_validBackupBundleV3_retention5_andNotifications` (`0.398s`)
    - `r2_03_movementAccountPreselection_priorityAndLastUsedPersistence` (`10.558s`)
    - `r2_04_datePickerSelectors_zeroPaddedIsoFormat_pastAndFutureDates_andReadOnlyInputs` (`1.651s`)

### 11.3 Qué debe probar el usuario antes de la Ronda 3

1. **Respaldo automático en Ajustes:** Activa el switch `"Respaldo automático"`, alterna entre `Diaria` / `Semanal` / `Quincenal` / `Mensual` y comprueba la carpeta destino (por defecto `Descargas/FlujoControl` o eligiendo una carpeta con `"Elegir carpeta"`), luego apaga el switch y confirma que muestra `"Desactivado"`.
2. **Preselección de cuenta al crear movimiento:** En **Movimientos**, filtra por una cuenta concreta y toca `+` (la cuenta del filtro debe venir preseleccionada); registra el movimiento, cambia el filtro a `"Todas"`, vuelve a tocar `+` y confirma que sugiere la última cuenta que usaste. Lo mismo al estar parado sobre una tarjeta/cuenta en **Cuentas** y abrir el diálogo rápido.
3. **Calendario Material 3 sin escritura manual:** Abre **Registrar movimiento** y toca el campo de fecha: se debe abrir el `DatePickerDialog` sin mostrar teclado, permitiendo elegir cualquier fecha pasada o futura y mostrándola en `YYYY-MM-DD`. Repite en **Nuevo pago programado** eligiendo frecuencia `"Única vez"` (y en plan a meses `"Fecha del primer pago"`).

---

## 12. Ronda 3 (`v6.2.7` / `versionCode = 17`, BD `v8`) — Gráficas (eje Y en Inicio, vista expandida responsiva y leyenda inferior en Tendencias)

- **Versión (`app/build.gradle.kts:15-16`):** `versionCode = 17`, `versionName = "6.2.7"` (manteniendo `namespace`, `applicationId` y `signingConfigs`).
- **Base de datos y alcance:** Room permanece en **`CURRENT_VERSION = 8`** sin migraciones ni cambios de esquema, ni cambios en formato de respaldo (`BackupBundleV3`). Intactos la matemática financiera, MSI, pagos de tarjeta/préstamos, temas, widgets y proveedores de IA.

### 12.1 Archivos modificados / agregados

| Archivo | Cambios clave |
| --- | --- |
| `app/build.gradle.kts` | Bump a `versionCode = 17`, `versionName = "6.2.7"`. |
| `domain/ChartScaleFormatter.kt` *(nuevo)* | `NiceYAxisScale`, `TrendLegendItem<T>`, `computeNiceYAxisScale(maxVisibleValue)` con pasos redondos (3–4 intervalos, cubriendo el máximo de ingresos/gastos), `formatCompactCurrency` (`$0`, `$500`, `$1.5 mil`, `$12 mil`, `$1.2 M`) y `buildTrendLegendItems` conservando orden, color cíclico y nombre completo sin recortes. |
| `ui/screens/DashboardScreen.kt` | Sección **Ingresos vs gastos (6 meses)**: columna izquierda dedicada para el eje Y (`dashboard_bar_y_axis`, `dashboard_bar_y_label_0..N`) sin traslape con las barras, rejilla horizontal alineada a los pasos redondos cubriendo ingresos y gastos, y eje X alineado al centro de cada columna mensual (`dashboard_bar_chart_canvas`). |
| `ui/screens/ChartsScreen.kt` | **1) Vista expandida responsiva (`FullscreenLandscapeChartOverlay`):** se eliminó el bloqueo forzado `SCREEN_ORIENTATION_USER_LANDSCAPE`, se guardó `expandedChartMode` con `rememberSaveable`, se configuró el `DialogWindowProvider` a `MATCH_PARENT` y se adaptaron `NativeBarChartCanvas`, `NativeDonutChartWithTable`, `NativeCategoryBarsLandscape` y `NativeMultiCategoryLineChartCanvas` con `BoxWithConstraints`, `onSizeChanged` y `WindowInsets.safeDrawing` para responder en vertical (`< 520.dp`) y horizontal (`>= 520.dp`) sin recortes ni espacios muertos.<br>**2) Tendencias sin traslape:** se eliminó la caja flotante de leyenda sobre el lienzo de líneas; la leyenda pasó debajo de la gráfica en un `FlowRow` multilínea (`trends_legend_container`, `trends_legend_item_*`) con punto de color y nombre completo sin `"+N más"`, y se añadió inspección táctil (`detectTapGestures`) mostrando valores del periodo debajo del eje X (`trends_touched_bucket_panel`). |
| `PhaseRonda628Ronda3Test.kt` *(nuevo)* | 5 pruebas Robolectric/Compose (`r3_01` pasos redondos del eje Y; `r3_02` formato compacto `$0`, `$500`, `$1.5 mil`, `$12 mil`, `$1.2 M`; `r3_03` mapeo de leyenda completo sin recortes; `r3_04` eje Y en `DashboardScreen` y confirmación de `6.2.7` / `17` / BD `v8`; `r3_05` leyenda inferior sin `"+N más"` y expansión/cambio de modo en `ChartsScreen`). |

### 12.2 Salida real de pruebas acotadas y compilación

- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.
- **Comando ejecutado (corrida acotada sin ejecutar la suite completa):**
  `gradle :app:testDebugUnitTest --tests "*PhaseRonda628Ronda3Test*" --console=plain`

```text
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 37s
32 actionable tasks: 3 executed, 29 up-to-date
Configuration cache entry reused.
```

- **Resultado XML (`app/build/test-results/testDebugUnitTest/TEST-com.example.PhaseRonda628Ronda3Test.xml`):**
  - `com.example.PhaseRonda628Ronda3Test`: **`5` tests (`0` failures, `0` errors, `0` skipped, `8.676s`)**
    - `r3_01_niceYAxisSteps_roundIncreasingAndCoverMaximum` (`0.074s`)
    - `r3_02_compactCurrencyFormatting_exactLabels` (`5.276s`)
    - `r3_03_trendLegendEntries_preservesColorsAndFullCategoryNames` (`0.077s`)
    - `r3_04_dashboardBarChart_displaysNiceCompactYAxisScale` (`1.699s`)
    - `r3_05_chartsScreen_trendsBottomLegendAndExpandedResponsiveView` (`1.082s`)

### 12.3 Qué debe probar el usuario (verificación manual)

1. **Eje Y en Inicio:** En la gráfica **Ingresos vs gastos (6 meses)** verifica las etiquetas a la izquierda (`$0`, `$5 mil`, `$10 mil`, etc.) con formato compacto (`$1.5 mil`, `$12 mil`, `$1.2 M`), confirmando que cubren la barra más alta sin superponerse con las barras ni desalinear los meses del eje X.
2. **Gráfica expandida en vertical y horizontal:** Entra a **Gráficas**, pulsa **Expandir** con el teléfono en vertical (debe verse proporcional y sin recortes), luego gira el teléfono a horizontal y cambia entre Barras por fecha, Dona por categoría, Barras por categoría y Tendencias; todo debe llenar la pantalla limpiamente con ejes y etiquetas legibles.
3. **Tendencias con 5+ categorías:** En **Tendencias en categorías** (normal y expandida), confirma que no hay ninguna caja flotante tapando las líneas ni puntos, que todas las categorías elegidas aparecen debajo de la gráfica en varias filas con su color y nombre completo (sin `"+N más"`), y que al tocar un punto/periodo de la línea el desglose aparece debajo del eje X.

---

## 13. Ronda 4 (`v6.2.8` / `versionCode = 18`, BD `v8`) — Preventas y deseos (botón de añadir + exportar a Excel `.xlsx`)

- **Versión (`app/build.gradle.kts:15-16`):** `versionCode = 18`, `versionName = "6.2.8"` (manteniendo `namespace`, `applicationId` y `signingConfigs`).
- **Base de datos y alcance:** Room permanece en **`CURRENT_VERSION = 8`** sin migraciones ni cambios de esquema, ni cambios en respaldo JSON (`BackupBundleV3`). Intactos la matemática financiera, MSI, pagos de tarjeta/préstamos, temas, widgets y proveedores de IA.

### 13.1 Archivos modificados / agregados

| Archivo | Cambios clave |
| --- | --- |
| `gradle/libs.versions.toml` | Agregados `poi-ooxml = "3.17"` y `xmlbeans = "3.1.0"` (compatibles con `minSdk = 24` y D8 sin `MethodHandle` de Java 9 ni duplicados de `xmlbeans:2.6.0`). |
| `app/build.gradle.kts` | Bump a `versionCode = 18`, `versionName = "6.2.8"`, dependencia `libs.poi.ooxml` (excluyendo `xmlbeans:2.6.0`) + `libs.xmlbeans`, y exclusiones `META-INF/*` en `packaging.resources`. |
| `app/proguard-rules.pro` | Reglas ProGuard/R8 acotadas para `org.openxmlformats.schemas.spreadsheetml.**`, `schemaorg_apache_xmlbeans.**` y `-dontwarn` sobre esquemas Word/PPT no usados para mantener la minificación release (`minifyReleaseWithR8` verificado). |
| `domain/WishlistExcelExporter.kt` *(nuevo)* | Exportador binario `.xlsx` con `XSSFWorkbook`: dos hojas (`"Preventas"` y `"Deseos"`), fila 0 de título con fecha de exportación, fila 1 de encabezados en negrita con fondo de color (`Nombre / Producto`, `Tienda / Vendedor`, `Moneda`, `Precio`, `Equivalente / Pagado (MXN)`, `Fecha reserva`, `Fecha salida`, `Estado`, `Enlace`, `Notas`), filas alternadas, anchos de columna automáticos seguros para Android (sin `java.awt.font`), nota `"Sin registros"` si la lista está vacía y fila final de totales (cantidad de elementos y sumas numéricas). |
| `ui/screens/WishlistScreen.kt` | Reemplazo del botón pequeño `"Agregar"` por un `ExtendedFloatingActionButton` (`new_wishlist_item_button`) en `primary` / `onPrimary` abajo a la derecha con ícono `+` y texto dinámico `"Añadir preventa"` / `"Añadir deseo"` según la pestaña; chips superiores en `FlowRow`; y botón de ancho completo `"Exportar a Excel"` (`export_wishlist_excel_button`) sobre el resumen. |
| `viewmodel/MainViewModel.kt` | Agregado `exportWishlistExcelAsync` en `Dispatchers.Default` generando `preventas_y_deseos_YYYY-MM-DD.xlsx` con manejo de errores. |
| `MainActivity.kt` | Soporte de escritura binaria SAF (`pendingBinaryFileContent`, `createXlsxDocumentLauncher` con `CreateDocument`, `saveBinaryDocumentFile`), obtención de nombre/ruta amigable vía `OpenableColumns.DISPLAY_NAME` para confirmar ubicación al usuario (`"Excel guardado en: ..."`) o mostrar error claro, y conexión de `onExportExcel` en `WishlistScreen`. |
| `PhaseRonda629Ronda4Test.kt` *(nuevo)* | Pruebas unitarias puras de exportación `.xlsx` (`r4_01` con datos de ejemplo y divisas mixtas reabriendo el temporal con `XSSFWorkbook` para validar hojas, encabezados, filas, valores, anchos y totales; `r4_02` con listas vacías validando encabezados, nota `"Sin registros"` y totales en cero). |
| `PhaseRonda629Ronda4TestUi.kt` *(nuevo)* | Prueba Compose/Robolectric (`r4_03`) validando `ExtendedFloatingActionButton` (`"Añadir preventa"` / `"Añadir deseo"`), apertura del formulario y clic en `"Exportar a Excel"`. |

### 13.2 Salida real de pruebas acotadas y compilación

- **Compilación debug (`compile_applet`):** `Build succeeded - the applet is compiled`.
- **Verificación de minificación release (`gradle :app:minifyReleaseWithR8 --console=plain`):** `BUILD SUCCESSFUL in 2m 35s`.
- **Comando ejecutado (corrida acotada sin ejecutar la suite completa):**
  `gradle :app:testDebugUnitTest --tests "*PhaseRonda629Ronda4Test*" --console=plain`

```text
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 59s
32 actionable tasks: 10 executed, 22 up-to-date
Configuration cache entry reused.
```

- **Resultados XML:**
  - `TEST-com.example.PhaseRonda629Ronda4Test.xml`: **`2` tests (`0` failures, `0` errors, `0` skipped, `1.149s`)**
    - `r4_01_excelExport_withSampleData_generatesValidXlsxWithTwoSheetsHeadersRowsAndTotals` (`0.986s`)
    - `r4_02_excelExport_withEmptyLists_keepsHeadersAndWritesSinRegistrosNote` (`0.156s`)
  - `TEST-com.example.PhaseRonda629Ronda4TestUi.xml`: **`1` test (`0` failures, `0` errors, `0` skipped, `11.946s`)**
    - `r4_03_wishlistScreen_displaysClearAddButtonPerTabAndTriggersExcelExport` (`11.456s`)

### 13.3 Qué debe probar el usuario (verificación manual)

1. **Botón de añadir en Preventas y deseos:** Entra a **Preventas y Deseos**; verifica abajo a la derecha el botón flotante en color de acento `"Añadir preventa"`, cambia a la pestaña **Lista de Deseos** y confirma que cambia a `"Añadir deseo"`, y tócalo para comprobar que abre el formulario de alta como siempre.
2. **Exportar a Excel con datos y con listas vacías:** Toca `"Exportar a Excel"`, elige carpeta en el selector SAF (`preventas_y_deseos_YYYY-MM-DD.xlsx`) y verifica el mensaje de confirmación con la ubicación (prueba también cuando una o ambas listas estén vacías).
3. **Abrir el `.xlsx` en Excel o Google Sheets:** Confirma que existen las dos hojas (`"Preventas"` y `"Deseos"`), la fila de título con la fecha, encabezados en negrita con color, filas alternadas, anchos legibles, fila final de totales (cantidad + suma de precios) y `"Sin registros"` cuando una hoja esté vacía.

---

## 14. Corrección de Bugs (`v6.2.9` / `versionCode = 19`, BD `v8`) — Respaldo automático, notificación permanente FGS, calendarios en fechas y exportación Excel release

- **Versión (`app/build.gradle.kts:12-16`):** `versionCode = 19`, `versionName = "6.2.9"` (manteniendo `namespace = "com.example"`, `applicationId = "com.aistudio.flujocontrol.pro"` y `signingConfigs`).
- **Base de datos y alcance:** Room permanece en **`CURRENT_VERSION = 8`** sin migraciones ni cambios de esquema, ni cambios en respaldo JSON (`BackupBundleV3`). Intactos la matemática financiera, MSI, pagos de tarjeta/préstamos, temas, widgets y proveedores de IA.

### 14.1 Resumen de causas raíz y correcciones

1. **Bug 1 — Respaldo automático disparándose en cada apertura + depuración:**
   - **Causa raíz:** `AutoBackupManager.syncScheduleFromPreferences()` (llamado en `MainViewModel.init` y `NotificationReceiver`) llamaba `scheduleOrCancelWork` con `ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE` sin `flexTimeInterval`, provocando que WorkManager programara una ejecución inmediata cada vez que se abría la app. Además, en `catch` de `executeAutoBackup` se sobrescribía `PREF_AUTO_BACKUP_LAST_AT_MS`, y `tryWriteAndPruneInMediaStoreDownloads` usaba `LIKE` sin `IS_PENDING = 0` ni trazabilidad de borrado.
   - **Solución:**
     - `syncScheduleFromPreferences` ahora usa `ExistingPeriodicWorkPolicy.KEEP` (`replaceExisting = false`), reservando `CANCEL_AND_REENQUEUE` únicamente para `saveSettingsAndSync` cuando el usuario cambia frecuencia/activación.
     - `PeriodicWorkRequestBuilder<AutoBackupWorker>` incluye ventana `flexTimeInterval = 1h` (`AUTO_BACKUP_FLEX_HOURS = 1L`) para las frecuencias `DAILY` (`1d`), `WEEKLY` (`7d`), `BIWEEKLY` (`15d`) y `MONTHLY` (`30d`).
     - Segunda guardia en `AutoBackupWorker.doWork()` (`runAutoBackupWork`) mediante `AutoBackupManager.shouldSkipDueToRecentBackup`: si `nowMillis - lastBackupAtMs < intervalMillis - 1h`, omite el respaldo sin generar archivo ni notificación y devuelve `Result.success()`.
     - `PREF_AUTO_BACKUP_LAST_AT_MS` solo se actualiza en `Success` (con `.commit()`). En `tryWriteAndPruneInMediaStoreDownloads` se consulta `IS_PENDING = 0` filtrando en Kotlin con `isAutoBackupFileName`, ordenando por `maxOf(DATE_MODIFIED, DATE_ADDED)` + `DISPLAY_NAME` y registrando en `AppLogger` cualquier excepción o `0` al depurar >5 archivos (nota: Android `MediaStore` solo permite borrar archivos creados por la misma instalación/UID; archivos de instalaciones previas desinstaladas requieren borrado manual del usuario).

2. **Bug 2 — Notificación de acceso rápido desaparece en segundo plano (MIUI/HyperOS):**
   - **Causa raíz:** `QuickAddNotificationManager` publicaba la notificación `9901` directamente con `NotificationManager.notify` sin un `ForegroundService` activo.
   - **Solución:**
     - Nuevo `QuickAddForegroundService` (`START_STICKY`, `foregroundServiceType="specialUse"`), que en `onStartCommand` llama de inmediato `startForegroundCompat(9901, buildLightForegroundNotification)` antes de construir la notificación completa con saldo y acciones (`RemoteInput` / acceso flotante), y se detiene limpiamente con `stopForegroundCompat() + stopSelf()` cuando se desactiva.
     - Declarados `<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />`, `FOREGROUND_SERVICE_SPECIAL_USE` y `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" ... />` en `AndroidManifest.xml`.
     - `QuickAddNotificationManager` coordina el inicio del servicio en `setEnabled(true)` y `refreshIfEnabled(allowStartService = true)` (protegido ante restricciones de segundo plano en Android 12+), y `FlujoQuickWidgetProvider` pasa `allowStartService = false` para no disparar arranques en segundo plano desde `onUpdate`.
   - **Nota operativa para teléfonos Xiaomi / POCO (MIUI / HyperOS):** Para evitar que el optimizador de batería del fabricante mate procesos en segundo plano al deslizar la app, recomienda al usuario activar **Ajustes → Aplicaciones → FlujoControl Pro → Batería → Sin restricciones** (y **Inicio automático** si aplica).

3. **Bug 3 — Fechas con calendario en Preventas/Deseos + Auditoría completa del repositorio:**
   - **Preventas y deseos (`WishlistScreen.kt`):** Reemplazados `Fecha reserva (YYYY-MM-DD)` y `Fecha salida (YYYY-MM-DD)` por `FlujoDatePickerField` (solo lectura, abre `DatePickerDialog` M3 sin mostrar teclado; `preorderDate` inicia con hoy y `releaseDate` permite vacío / botón `"Limpiar fecha"` / `"Sin fecha"`).
   - **Auditoría completa de `OutlinedTextField` de fechas en `app/src/main/java/com/example/ui/`:**
     - `Dialogs.kt` (`AccountFormDialog`, `type == CREDIT`): convertido `credit_end_date_input` a `FlujoDatePickerField(..., allowClear = true)`.
     - `Dialogs.kt` (`AccountFormDialog`, `type == LOAN || DEPARTMENTAL_CREDIT`): convertido `account_end_date_input` a `FlujoDatePickerField(..., allowClear = true)`.
     - `Dialogs.kt` (`PayCardDialog`): convertido `pay_card_date_input` a `FlujoDatePickerField`.
     - `Dialogs.kt` (`GoalFormDialog`): convertido `goal_deadline_input` a `FlujoDatePickerField` (eliminado el campo editable y su diálogo duplicado).
     - Ya usaban `FlujoDatePickerField`: `ObligationFormDialog` (`Fecha del primer pago`, `Fecha de vencimiento`) y `MovementFormDialog` (`Fecha`). **Resultado:** 0 campos `OutlinedTextField` editables para fechas en toda la app.

4. **Bug 4 — Exportar a Excel en APK release (`NoClassDefFoundError` / R8 / POI `5.2.5`):**
   - **Dependencias (`libs.versions.toml` + `app/build.gradle.kts`):** Alineadas a `poi-ooxml = "5.2.5"`, `xmlbeans = "5.1.1"` y `stax:stax-api:1.0.1` (`javax.xml.stream.XMLEventFactory`).
   - **Compatibilidad D8 (`minSdk = 26`):** `poi:5.2.5` (`CleanerUtil`) y `log4j-api:2.21.1` (`ServiceLoaderUtil`) utilizan `MethodHandle.invoke`, que D8 exige compilar con `--min-api 26` (Android 8.0+); se actualizó `minSdk` de `24` a `26` en `app/build.gradle.kts` para que tanto debug (`mergeExtDexDebug`) como release (`minifyReleaseWithR8`) compilen sin errores.
   - **ProGuard / R8 (`app/proguard-rules.pro`):** Añadidos `-keep class org.apache.poi.** { *; }`, `-keep class javax.xml.stream.** { *; }`, `-keep class org.apache.xmlbeans.** { *; }` y `-dontwarn com.microsoft.schemas.office.visio.**` (junto con `spreadsheetml` y `XmlObject`).
   - **Diagnóstico (`MainViewModel.kt`):** `exportWishlistExcelAsync` ahora muestra en `AppLogger`, `SecurityAuditLogger` y el Toast clase + mensaje exacto de la excepción (`${e.javaClass.simpleName}: ${e.message}`).

### 14.2 Lista completa de archivos modificados / agregados

- `gradle/libs.versions.toml`
- `app/build.gradle.kts`
- `app/proguard-rules.pro`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/example/AutoBackupManager.kt`
- `app/src/main/java/com/example/AutoBackupWorker.kt`
- `app/src/main/java/com/example/QuickAddForegroundService.kt` *(nuevo)*
- `app/src/main/java/com/example/QuickAddNotificationManager.kt`
- `app/src/main/java/com/example/widget/FlujoQuickWidgetProvider.kt`
- `app/src/main/java/com/example/ui/components/Dialogs.kt`
- `app/src/main/java/com/example/ui/screens/WishlistScreen.kt`
- `app/src/main/java/com/example/domain/WishlistExcelExporter.kt`
- `app/src/main/java/com/example/viewmodel/MainViewModel.kt`
- `app/src/test/java/com/example/PhaseRonda629Ronda4Test.kt`
- `app/src/test/java/com/example/PhaseCorreccionBugs629Test.kt` *(nuevo)*
- `app/src/test/java/com/example/PhaseCorreccionBugs629TestUi.kt` *(nuevo)*
- `INFORME-CORRECCIONES.md` y `HISTORIAL-INFORMES.md`

### 14.3 Verificación acotada y compilación debug + release R8

- **Compilación debug (`compile_applet`):** `Build succeeded - the applet is compiled`.
- **Minificación release R8 (`gradle :app:minifyReleaseWithR8 --console=plain`):** `BUILD SUCCESSFUL in 3m 10s`.
- **Pruebas acotadas ejecutadas (`gradle :app:testDebugUnitTest --tests "*PhaseCorreccionBugs629Test*" --console=plain`):**

```text
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 49s
32 actionable tasks: 3 executed, 29 up-to-date
Configuration cache entry reused.
```

- **Resultados XML:**
  - `TEST-com.example.PhaseCorreccionBugs629Test.xml`: **`2` tests (`0` failures, `0` errors, `0` skipped, `0.906s`)**
    - `bug1_01_frequencyMappingAndIntervalGuard_enforceExactCooldowns` (`0.005s`)
    - `bug4_01_excelExport_poi525WithXmlBeans511AndStax_writesValidXlsxAndTotals` (`0.9s`)
  - `TEST-com.example.PhaseCorreccionBugs629TestUi.xml`: **`6` tests (`0` failures, `0` errors, `0` skipped, `14.312s`)**
    - `bug1_02_syncKeepPolicy_workerIntervalGuard_andRetentionPruningAndFailurePreservesTimestamp` (`8.552s`)
    - `bug2_01_quickAddForegroundService_manifestDeclarationAndLifecycle` (`0.254s`)
    - `bug3_01_wishlistAndAuditedDialogs_useReadOnlyCalendarPickersAndSaveIsoDates` (`1.172s`)
    - `bug3_02_auditedDialogs_payCreditCardGoalAndAccountUseDatePickerFields` (`0.404s`)
    - `bug3_03_goalAndAccountDialogs_useDatePickerFields` (`0.321s`)
    - `bug3_04_accountFormDialog_creditEndDateUsesDatePickerField` (`3.167s`)

### 14.4 Qué debe probar el usuario en el teléfono

1. **Respaldo automático al abrir la app:** Configura frecuencia `Semanal`, cierra por completo la app y ábrela 2-3 veces seguidas; NO debe aparecer la notificación ni crearse nuevos archivos JSON en `Descargas/FlujoControl`.
2. **Notificación permanente de acceso rápido:** Actívala en Ajustes, cierra la app desde recientes y bloquea/desbloquea la pantalla; la barra debe mantenerse activa como servicio en primer plano. En Xiaomi/POCO configura además **Batería → Sin restricciones** si el sistema sigue restringiéndola en reposo.
3. **Calendarios sin teclado:** Abre **Añadir preventa / deseo** (`Fecha de reserva` y `Fecha de salida`, probando limpiar la fecha de salida), **Editar cuenta crédito/préstamo** (`Posible fecha del fin del crédito`), **Pagar tarjeta** (`Fecha de pago`) y **Nueva meta** (`Fecha meta`); todos deben abrir el calendario Material 3 sin teclado.
4. **Exportar a Excel en APK release:** Toca **Exportar a Excel** en Preventas y deseos, guarda el `.xlsx` y ábrelo en Excel o Google Sheets comprobando las 2 hojas y totales.

---

## 15. Corrección Widget de Movimiento Rápido (`v6.2.10` / `versionCode 20`, BD `v8`) — `LeftCompositionCancellationException` al guardar

### 15.1 Causa raíz doble identificada y corrección exacta

- **Causa raíz en el código:**
  1. `MovementFormDialog` (`Dialogs.kt`) llamaba de forma síncrona a `onDismiss()` inmediatamente después de invocar `onSaveMovement(...)`. En `QuickMovementWidgetActivity`, donde `onDismiss = { finish() }`, pulsar **"Guardar movimiento"** cerraba la `Activity` de inmediato antes de que terminara la inserción en SQLCipher/Room en `Dispatchers.IO`.
  2. `QuickMovementWidgetActivity` lanzaba la corrutina de guardado sobre `rememberCoroutineScope()` (ligado a la composición Compose), por lo que al comenzar a desmontarse la composición por `finish()`, cierre o toque fuera, la corrutina se cancelaba en vuelo generando `[ERROR] [QuickWidgetActivity] Error inesperado al guardar movimiento rápido | LeftCompositionCancellationException: The coroutine scope left the composition`.
- **Solución aplicada (`6.2.10` / `versionCode 20`, BD `v8` intacta):**
  1. **`QuickMovementWidgetActivity.kt`:**
     - Eliminado `rememberCoroutineScope()`; el guardado se lanza ahora sobre `this@QuickMovementWidgetActivity.lifecycleScope.launch`.
     - Extraída la función `internal suspend fun saveQuickMovementFromWidget(...) : QuickSaveResult` ejecutando `dao.addMovementTransaction(mov, allowOverdraft)` y el refresco de widgets/notificación dentro de `withContext(Dispatchers.IO + NonCancellable)` para que la transacción nunca pueda quedar abortada a mitad.
     - Agregado estado `isSaving` (`LaunchedEffect(isSaving) { setFinishOnTouchOutside(!isSaving) }`, `BackHandler(enabled = isSaving) {}`, bloqueo en `outerTapDismissEnabled`, `onDismiss = { if (!isSaving) finish() }`); tras finalizar la transacción en `Dispatchers.Main` se limpia `isSaving = false`, se muestra el `Toast` y se invoca `finish()` únicamente cuando el resultado fue `QuickSaveResult.Success` (en errores de validación contable o inesperados se muestra `Toast` sin cerrar el diálogo).
  2. **`Dialogs.kt` (`MovementFormDialog`) y `FlujoAmoledCard.kt` (`FlujoSafeModalDialog`):**
     - Añadidos parámetros opcionales `dismissEnabled: Boolean = true` en `FlujoSafeModalDialog` (controlando `DialogProperties(dismissOnBackPress = dismissEnabled, dismissOnClickOutside = dismissEnabled)`, toque en el fondo y botón `Cerrar`) y `isSaving: Boolean = false, dismissOnSave: Boolean = true` en `MovementFormDialog` (`dismissOnSave = false` en el widget).
     - Mientras `isSaving == true`, el botón primario muestra **`"Guardando..."`** y se deshabilitan Guardar, Cancelar, Eliminar y el cierre del modal.
  3. **`app/build.gradle.kts`:** Subido a **`versionCode = 20`** y **`versionName = "6.2.10"`** (`FlujoControlDatabase.CURRENT_VERSION == 8` intacto).

### 15.2 Lista de archivos modificados / agregados

- `app/build.gradle.kts` (`versionCode = 20`, `versionName = "6.2.10"`)
- `app/src/main/java/com/example/widget/QuickMovementWidgetActivity.kt`
- `app/src/main/java/com/example/ui/components/Dialogs.kt`
- `app/src/main/java/com/example/ui/components/FlujoAmoledCard.kt`
- `app/src/test/java/com/example/PhaseCorreccionWidget630Test.kt` *(nuevo)*
- `INFORME-CORRECCIONES.md` y `HISTORIAL-INFORMES.md`

### 15.3 Verificación acotada y compilación debug + release R8

- **Compilación debug (`compile_applet`):** `Build succeeded - the applet is compiled`.
- **Minificación release R8 (`gradle :app:minifyReleaseWithR8 --console=plain`):** `BUILD SUCCESSFUL in 4m 51s`.
- **Pruebas acotadas ejecutadas (`./gradlew :app:testDebugUnitTest --tests "*PhaseCorreccionWidget630Test*" --console=plain`):**

```text
Reusing configuration cache.
> Task :app:kspDebugKotlin
> Task :app:compileDebugKotlin
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 2m 4s
32 actionable tasks: 8 executed, 24 up-to-date
Configuration cache entry reused.
```

- **Resultados XML (`TEST-com.example.PhaseCorreccionWidget630Test.xml`):** **`5` tests (`0` failures, `0` errors, `0` skipped, `11.882s`)**:
  - `widget_01_cancelledCallerScope_stillPersistsMovementInRoomAndReturnsSuccess` (`0.114s`)
  - `widget_02_invalidInputs_doNotSaveToDbAndReturnInvalidInput` (`3.386s`)
  - `widget_03_isSavingUiState_showsGuardandoBlocksDismissAndHonorsDismissOnSaveFalse` (`7.77s`)
  - `widget_04_versionMetadataAndDbVersionRemainCompliant` (`0.073s`)
  - `widget_05_accountingValidationError_returnsValidationErrorWithoutThrowing` (`0.125s`)

### 15.4 Qué debe probar el usuario en el teléfono

1. **Guardar varios movimientos seguidos desde el widget:** Abre el widget de registro rápido varias veces (ingresos y gastos), pulsa **Guardar movimiento**, espera el mensaje `"Movimiento guardado en FlujoControl Pro"` y comprueba en la pestaña **Movimientos** que todos quedaron guardados sin pérdidas.
2. **Toque fuera o botón Atrás mientras guarda:** Introduce un movimiento desde el widget, pulsa **Guardar movimiento** y enseguida toca fuera del cuadro o presiona el botón **Atrás**; mientras dice `"Guardando..."` no debe cerrarse ni cancelarse el guardado.
3. **Validación sin cierre:** Si intentas registrar un gasto mayor al saldo disponible (sin sobregiro), debe mostrar el aviso y mantener abierto el diálogo para corregir el monto.

---

## 16. Corrección Mensualidad Vencida Sin Pagar (`v6.2.11` / `versionCode 21`, BD `v8`)

### 16.1 Causa raíz identificada y solución exacta

- **Causa raíz en el código:**
  1. `FinancialEngine.nextDueDate(...)` y `nextUnpaidDueDateIso(...)` saltaban al mes o semana siguiente en cuanto la fecha de referencia superaba el día de vencimiento (`candidate.isBefore(today)` / `startAnchor`), aunque `lastPaidKey` siguiera vacío o cubriera únicamente periodos anteriores. Así, una obligación del día 11 sin pagar desaparecía como pendiente desde el día 12 y dejaba de figurar en `overdue`.
  2. `MainViewModel.confirmObligation(...)` resolvía el periodo pagado tomando la fecha del movimiento (`date`), por lo que al pagar un vencimiento atrasado cerca de cambio de mes/semana podía asignar la clave del periodo siguiente o dejar desfasado el ancla.
  3. `ReminderNotificationWorker` (`executeDailyPeriodicCheck`, `markAndCheckShouldNotifyThisPeriod`) y las pantallas/widgets usaban `nextDueDate(...)` en lugar de `nextUnpaidDueDateIso(...)`, ocultando los atrasos.
- **Solución aplicada (`6.2.11` / `versionCode 21`, BD `v8` intacta sin migración ni cambios de saldo/MSI/temas/IA):**
  1. **`FinancialEngine.kt`:**
     - `nextUnpaidDueDateIso(ob, referenceDateIso, cardAccount)` se expone como `fun` pública y ancla el cálculo en `lastPaidKey` o el periodo/ciclo vencido actual (`WEEKLY`, `BIMONTHLY`, `MONTHLY`, `ONCE`) hasta confirmar el pago del periodo vencido; solo avanza al siguiente periodo una vez cubierto `periodKey`.
     - `nextDueDate(...)` se preserva intacta para programación futura de calendario (`nextReminderDelaySeconds`).
     - `dueDateForPaymentPeriodKey(...)` / `periodKeyForPayment(...)` se preservan sin cambios.
     - `computeMetrics(..., referenceDateIso)` calcula `activeObs` con `nextUnpaidDueDateIso(...)`, poblando correctamente `overdue` (`!paid && !isCutoffNotice && days < 0`) y `next14`.
  2. **`MainViewModel.kt` y `FlujoControlDao.kt`:**
     - En `confirmObligation(...)` (no-`CREDIT`), cuando `nextUnpaidDueDateIso(ob, date, linkedDebtAcc) < date`, se registra `periodKey(ob, unpaidDueIso)` para cubrir exactamente el periodo vencido (p. ej. `M-2026-12` al pagar el 12 un vencimiento del 11) y avanzar de inmediato al `2027-01-11`.
     - `FlujoControlDao` (`payNonCreditDebtAccountTransaction` y `reconcilePendingNonCreditObligationsTransaction`) ordena cuotas pendientes con `nextUnpaidDueDateIso`.
  3. **UI, widget y recordatorios:**
     - `AccountsScreen.kt`, `ObligationsScreen.kt` y `DashboardScreen.kt` usan `nextUnpaidDueDateIso`, muestran badge/texto `"Atrasado"` y `"Vencido el ..."` en `RoseAccent`, `dashboard_overdue_banner` en Inicio, y mantienen activos los botones `"Confirmar"` / `"Abonar"` hasta cubrir el periodo (y `"Ciclo atrasado: venció el ..."` / `"Atrasado"` en `PayCardDialog` y `CreditCardVisual` si una tarjeta `CREDIT` tiene saldo exigible vencido).
     - `FlujoQuickWidgetProvider.kt`, `ReminderNotificationWorker.kt` y `NotificationReceiver.kt` usan `nextUnpaidDueDateIso`, incluyen vencidos impagos en la revisión diaria y deduplican por `"${periodKey}_${unpaidDue}"`.

### 16.2 Lista de archivos modificados / agregados

- `app/build.gradle.kts` (`versionCode = 21`, `versionName = "6.2.11"`)
- `app/src/main/java/com/example/domain/FinancialEngine.kt`
- `app/src/main/java/com/example/viewmodel/MainViewModel.kt`
- `app/src/main/java/com/example/data/local/FlujoControlDao.kt`
- `app/src/main/java/com/example/ui/screens/AccountsScreen.kt`
- `app/src/main/java/com/example/ui/screens/ObligationsScreen.kt`
- `app/src/main/java/com/example/ui/screens/DashboardScreen.kt`
- `app/src/main/java/com/example/ui/components/Dialogs.kt`
- `app/src/main/java/com/example/ui/components/AccountCarouselComponents.kt`
- `app/src/main/java/com/example/widget/FlujoQuickWidgetProvider.kt`
- `app/src/main/java/com/example/ReminderNotificationWorker.kt`
- `app/src/main/java/com/example/NotificationReceiver.kt`
- `app/src/test/java/com/example/PhaseCorreccionVencidos631Test.kt` *(nuevo)*
- `INFORME-CORRECCIONES.md` y `HISTORIAL-INFORMES.md`

### 16.3 Verificación acotada y compilación debug + release R8

- **Compilación debug (`compile_applet`):** `Build succeeded - the applet is compiled`.
- **Minificación release R8 (`./gradlew :app:minifyReleaseWithR8 --console=plain`):** `BUILD SUCCESSFUL in 5m 37s`.
- **Pruebas acotadas ejecutadas (`./gradlew :app:testDebugUnitTest --tests "*PhaseCorreccionVencidos631Test*" --console=plain`):**

```text
Reusing configuration cache.
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
w: file:///app/applet/app/src/test/java/com/example/PhaseRonda629Ronda4Test.kt:111:68 'val fontIndexAsInt: Int' is deprecated. Deprecated in Java.
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 52s
32 actionable tasks: 4 executed, 28 up-to-date
Configuration cache entry reused.
```

- **Resultados XML (`TEST-com.example.PhaseCorreccionVencidos631Test.xml`):** **`7` tests (`0` failures, `0` errors, `0` skipped, `15.092s`)**:
  - `vencido_01_monthlyDue11_unpaidOnDec12AndDec28_showsDec11_andAdvancesAfterPayment` (`0.094s`)
  - `vencido_02_weeklyDueMonday_unpaidOnTuesdayAndSunday_showsMissedMonday_andAdvancesAfterPayment` (`0.126s`)
  - `vencido_03_bimonthlyUnpaidPastDue_staysOnUnpaidBimester_andAdvancesAfterPayment` (`0.084s`)
  - `vencido_04_computeMetrics_putsUnpaidPastMonthlyIntoOverdueAndNext14_andClearsWhenPaid` (`0.106s`)
  - `vencido_05_confirmObligationOnDec12_forDec11Due_recordsM202612AndAdvancesToJan11` (`8.616s`)
  - `vencido_06_onceUnpaidPastDue_staysOverdueAndPendingUntilDone` (`0.098s`)
  - `vencido_07_reminderDedup_uiOverdueVisibility_andVersionMetadata` (`1.877s`)

### 16.4 Qué debe probar el usuario en el teléfono

1. **Obligación mensual vencida de ayer:** Crea un gasto fijo o cuota mensual con día de vencimiento igual a ayer (sin marcarla como pagada) y verifica que en **Inicio** (banner y `Próximos 14 días`), **Pagos programados** y **Cuentas y préstamos** aparezca como **Atrasado / Vencido el <día de ayer>** con el botón **Confirmar** (y **Abonar** si aplica) disponible.
2. **Confirmar el pago atrasado:** Pulsa **Confirmar** (o abona la cuota) hoy y verifica que se registre el movimiento en la fecha de hoy, desaparezca la alerta de atraso y el próximo vencimiento avance exactamente al mes siguiente (sin saltarse ni duplicarse).
3. **Caso semanal:** Repite con una obligación semanal del día anterior y comprueba que sigue mostrando la fecha vencida hasta confirmarla y luego avanza a la semana siguiente.

---

## 17. Ronda 5 — Copiloto: exportar chats en HTML como un chat real (`v6.2.12` / `versionCode 22`, BD `v8`)

### 17.1 Cambios implementados por punto

1. **`BackupAndAiHelper.formatCopilotSessionAsHtml(title, exportedAtMillis, messages)` (`BackupAndAiHelper.kt`):**
   - Genera un documento HTML5 autocontenido con CSS en línea (cero recursos externos, `Content-Security-Policy` restrictiva `default-src 'none'; style-src 'unsafe-inline'; object-src 'none'; base-uri 'none'; form-action 'none';`, sin etiquetas `<script>`).
   - Encabezado oscuro con marca (`FlujoControl Pro • Copiloto IA`), título del chat, fecha de exportación y conteo de mensajes.
   - Diseño estilo conversación real: mensajes del usuario alineados a la derecha en burbuja con color de acento (`user-row` / `user-bubble`, etiqueta **`Tú`** y hora), mensajes del asistente a la izquierda en burbuja neutra (`assistant-row` / `assistant-bubble`, etiqueta **`Copiloto`** y hora), respetando saltos de línea (`white-space: pre-wrap`) y estilos `@media print` para navegador móvil e impresión.
   - Todo texto de título, fecha, hora y mensaje se escapa con `HtmlReportGenerator.escapeHtml(...)` para neutralizar `<script>`, `<img>` o cualquier inyección HTML.
   - Si el chat está vacío (`messages.isEmpty()`), exporta un documento HTML válido con encabezado y la nota **`"Sin mensajes"`**.
2. **`MainViewModel.exportCopilotSessionHtml(sessionId, onReady)` (`MainViewModel.kt`):**
   - Extraído `loadCopilotSessionExportData(sessionId)` compartido con `exportCopilotSessionText`, leyendo la sesión y mensajes desde Room (o desde `_copilotMessages` en memoria si es la sesión activa sin persistir).
   - Entrega `chat_copilot_YYYY-MM-DD.html` conservando intacto `exportCopilotSessionText` (`chat_copilot_YYYY-MM-DD.txt`) y el flujo SAF `CreateDocument` (`text/html` en `createHtmlDocumentLauncher`) / compartir (`MainActivity.kt`).
3. **UI del Copiloto (`AiCopilotScreen.kt` y `MainActivity.kt`):**
   - **Chat abierto:** botón **`Exportar`** (`copilot_active_export_button`) en la barra superior de acciones con menú **`"Exportar como HTML"`**, **`"Compartir HTML"`**, **`"Exportar como texto"`** y **`"Compartir texto"`**.
   - **Lista de chats guardados (`CopilotSessionsDialog`):** en el menú de cada sesión (`export_session_${session.id}`) se muestran **`"Exportar como HTML"`** y **`"Compartir HTML"`** junto a **`"Exportar como texto"`** y **`"Compartir texto"`**.
4. **Versión y BD (`app/build.gradle.kts`):**
   - Subido a **`versionCode = 22`** y **`versionName = "6.2.12"`**.
   - Base de datos Room intacta en **`CURRENT_VERSION = 8`** sin migraciones ni cambios en modelos IA, contexto, adjuntos, teclado, matemática financiera ni respaldo.

### 17.2 Lista de archivos modificados / agregados

- `app/build.gradle.kts` (`versionCode = 22`, `versionName = "6.2.12"`)
- `app/src/main/java/com/example/domain/BackupAndAiHelper.kt`
- `app/src/main/java/com/example/viewmodel/MainViewModel.kt`
- `app/src/main/java/com/example/ui/screens/AiCopilotScreen.kt`
- `app/src/main/java/com/example/MainActivity.kt`
- `app/src/test/java/com/example/PhaseRonda632CopilotHtmlTest.kt` *(nuevo)*
- `INFORME-CORRECCIONES.md` y `HISTORIAL-INFORMES.md`

### 17.3 Verificación acotada y compilación

- **Compilación debug (`compile_applet`):** `Build succeeded - the applet is compiled`.
- **Pruebas acotadas ejecutadas (`./gradlew testDebugUnitTest --tests "*PhaseRonda632CopilotHtmlTest*" --console=plain`):**

```text
Reusing configuration cache.
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
w: file:///app/applet/app/src/test/java/com/example/PhaseRonda629Ronda4Test.kt:111:68 'val fontIndexAsInt: Int' is deprecated. Deprecated in Java.
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 55s
32 actionable tasks: 3 executed, 29 up-to-date
Configuration cache entry reused.
```

- **Resultados XML (`TEST-com.example.PhaseRonda632CopilotHtmlTest.xml`):** **`6` tests (`0` failures, `0` errors, `0` skipped, `14.898s`)**:
  - `ronda5_01_htmlContainsTitleExportDateAndMultilineMessages` (`0.102s`)
  - `ronda5_02_userAndCopilotHaveDistinctBubbleStylesAndTimestamps` (`0.177s`)
  - `ronda5_03_scriptTagsAndHtmlInjectionAreEscapedSafely` (`0.094s`)
  - `ronda5_04_emptyChatProducesValidHtmlWithSinMensajesNote` (`0.089s`)
  - `ronda5_05_viewModelExportCopilotSessionHtml_andTextExportBothWork` (`10.289s`)
  - `ronda5_06_uiExposesHtmlAlongsideTextInOpenChatAndSavedSessions_andVersionIs22Db8` (`3.638s`)

### 17.4 Qué debe probar el usuario en el teléfono

1. Abre una conversación en **Copiloto IA**, toca **Exportar → Exportar como HTML**, guarda `chat_copilot_YYYY-MM-DD.html` y ábrelo en el navegador del teléfono comprobando encabezado con título y fecha, burbujas del usuario a la derecha (`Tú`), burbujas del Copiloto a la izquierda (`Copiloto`), horas y saltos de línea.
2. Abre **Chats guardados**, toca el ícono de compartir/exportar de un chat guardado y verifica que aparezca **Exportar como HTML** (y **Compartir HTML**) junto a **Exportar como texto**, y que la exportación HTML genere el archivo `.html` correctamente.

---

## 18. Ronda 6 — Reporte HTML de Gráficas con datos (`v6.2.13` / `versionCode 23`, BD `v8`)

### 18.1 Cambios implementados por punto

1. **Gráfica de barras con eje Y, rejilla y cantidades sobre barras (`HtmlReportGenerator.kt` — `drawBarChart`, `computeNiceScale`, `fmtCompact`):**
   - Eje Y izquierdo con pasos redondos calculados automáticamente (`computeNiceScale`) y líneas de rejilla horizontales con formato compacto (`$0`, `$5 mil`, `$10 mil`, `$15 mil`, `$1.5 M`).
   - Etiquetas de cantidad compacta encima de cada barra de ingresos y gastos (`fmtCompact(b.inc)`, `fmtCompact(b.exp)`), más fechas/meses en el eje X.
2. **Gráfica de dona con porcentajes al 100.0% y montos (`HtmlReportGenerator.kt` — `computeDonutSlices`, `computePercentTenths`, `drawDonutChart`):**
   - Algoritmo de residuo mayor en décimas (`1000` décimas) garantizando suma exacta a `100.0%` en cualquier combinación de categorías.
   - Leyenda `#donutLegend` con punto de color, nombre de categoría, porcentaje y cantidad (`pctLabel + " • " + fmtMoney(val)`), además de etiquetas dentro de las rebanadas amplias (`slice >= 0.45 rad`) y total al centro; se mantiene el selector `Ver Gastos` / `Ver Ingresos` (`#donutMode`).
3. **Gráfica de líneas completa con series por categoría, leyenda inferior y tooltip (`HtmlReportGenerator.kt` — `buildExpenseCategoryLineSeries`, `drawLineChart`, `handleLinePointer`):**
   - Eje X con fechas/meses, eje Y con pasos redondos y rejilla.
   - Mantiene las series de **Ingresos**, **Gastos** y **Balance Neto** y agrega una línea de color por cada categoría de gasto visible.
   - Leyenda `#lineLegend` colocada **debajo** de la gráfica con punto de color y nombre completo (sin superponer texto sobre líneas).
   - Interacción por cursor o toque (`mousemove` / `click` / `touchstart`) mostrando en `#lineTooltip` **Fecha**, **Categoría** y **Cantidad**, y resaltando el punto tocado.
4. **Filtro personalizable de categorías y fila de totales (`HtmlReportGenerator.kt` — `#categoryFilterList`, `updateReport`, `#catTableFoot`):**
   - Tarjeta de filtro con botones **`"Seleccionar todas"`**, **`"Ninguna"`** y casillas por cada categoría presente en los movimientos; al marcar o desmarcar se recalculan KPIs, barras, dona, línea, desglose por categoría e historial.
   - Agregada fila final `tfoot#catTableFoot` en **Desglose Analítico por Categoría** con el conteo de categorías, monto total y `100.0%`.
   - Conservada construcción DOM segura (`createElement`/`textContent`/`replaceChildren`, cero `tr.innerHTML`), política CSP y escape de HTML.
5. **Proyecciones a 1, 2 y 5 años + horizonte personalizado + resta exclusiva de obligaciones pendientes (`HtmlReportGenerator.kt`, `ChartsScreen.kt`, `MainViewModel.kt`, `MainActivity.kt`):**
   - Agregadas filas **12 Meses (1 año)**, **24 Meses (2 años)** y **60 Meses (5 años)** tras **Actual (Hoy)**, **Fin de mes (14 días)**, **3 Meses** y **6 Meses**, usando la base `liquidez + (ingreso mensual - gasto mensual) * meses` con etiqueta clara `"Flujo mensual constante menos pagos programados pendientes en el horizonte"`.
   - Agregado diálogo `FlujoSafeModalDialog` en `ChartsScreen.kt` al pulsar **Reporte Interactivo (.html)** o **Compartir HTML** con campo opcional **"Horizonte personalizado (meses, opcional)"** (`1..600`), agregando una fila `Proyección a N Meses (Personalizado)` cuando el usuario ingresa un horizonte.
   - `HtmlReportGenerator.buildLiquidityProjections(...)` descuenta **únicamente** pagos programados pendientes no completados, que no sean aviso de corte ni ingreso (`!done && !isCutoffNotice && type != "INCOME"`) ni estén pagados en el periodo actual (`!isObligationPaidThisPeriod`), cuyo `nextUnpaidDueDateIso` caiga dentro del horizonte (`<= refDate.plusMonths(months)`).
6. **Versión y BD (`app/build.gradle.kts`):**
   - Subido a **`versionCode = 23`** y **`versionName = "6.2.13"`**.
   - Base de datos Room intacta en **`CURRENT_VERSION = 8`** sin migraciones ni cambios en matemática de saldos, MSI, pagos ni respaldo.

### 18.2 Lista de archivos modificados / agregados

- `app/build.gradle.kts` (`versionCode = 23`, `versionName = "6.2.13"`)
- `app/src/main/java/com/example/domain/HtmlReportGenerator.kt`
- `app/src/main/java/com/example/viewmodel/MainViewModel.kt`
- `app/src/main/java/com/example/ui/screens/ChartsScreen.kt`
- `app/src/main/java/com/example/MainActivity.kt`
- `app/src/test/java/com/example/PhaseRonda633GraficasHtmlTest.kt` *(nuevo)*
- `INFORME-CORRECCIONES.md` y `HISTORIAL-INFORMES.md`

### 18.3 Verificación acotada y compilación

- **Compilación debug (`compile_applet`):** `Build succeeded - the applet is compiled`.
- **Pruebas acotadas ejecutadas (`./gradlew testDebugUnitTest --tests "*PhaseRonda633GraficasHtmlTest*" --console=plain`):**

```text
Reusing configuration cache.
> Task :app:preBuild UP-TO-DATE
> Task :app:generateDebugAssets UP-TO-DATE
> Task :app:preDebugBuild UP-TO-DATE
> Task :app:preDebugUnitTestBuild UP-TO-DATE
> Task :app:generateDebugBuildConfig UP-TO-DATE
> Task :app:generateDebugResources UP-TO-DATE
> Task :app:javaPreCompileDebug UP-TO-DATE
> Task :app:packageDebugResources UP-TO-DATE
> Task :app:mapDebugSourceSetPaths UP-TO-DATE
> Task :app:kspDebugKotlin UP-TO-DATE
> Task :app:createDebugCompatibleScreenManifests UP-TO-DATE
> Task :app:extractDeepLinksDebug UP-TO-DATE
> Task :app:javaPreCompileDebugUnitTest UP-TO-DATE
> Task :app:mergeDebugAssets UP-TO-DATE
> Task :app:processDebugMainManifest UP-TO-DATE
> Task :app:processDebugNavigationResources UP-TO-DATE
> Task :app:processDebugManifest UP-TO-DATE
> Task :app:compileDebugNavigationResources UP-TO-DATE
> Task :app:parseDebugLocalResources UP-TO-DATE
> Task :app:processDebugManifestForPackage UP-TO-DATE
> Task :app:generateDebugRFile UP-TO-DATE
> Task :app:processDebugUnitTestManifest UP-TO-DATE
> Task :app:processDebugResources UP-TO-DATE
> Task :app:packageDebugUnitTestForUnitTest UP-TO-DATE
> Task :app:generateDebugUnitTestConfig UP-TO-DATE
> Task :app:compileDebugKotlin
> Task :app:processDebugJavaRes UP-TO-DATE
> Task :app:compileDebugJavaWithJavac UP-TO-DATE
> Task :app:bundleDebugClassesToRuntimeJar
> Task :app:bundleDebugClassesToCompileJar
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
w: file:///app/applet/app/src/test/java/com/example/PhaseRonda629Ronda4Test.kt:111:68 'val fontIndexAsInt: Int' is deprecated. Deprecated in Java.
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 2m 26s
32 actionable tasks: 7 executed, 25 up-to-date
Configuration cache entry reused.
```

- **Resultados XML (`TEST-com.example.PhaseRonda633GraficasHtmlTest.xml`):** **`5` tests (`0` failures, `0` errors, `0` skipped, `9.83s`)**:
  - `r6_01_barChartNiceYAxisScaleAndHtmlBarDataHelpers` (`0.122s`)
  - `r6_02_donutSlicesAlwaysSumTo100PercentAndShowAmounts` (`6.139s`)
  - `r6_03_expenseCategoryLineSeriesTracksExactPointsAndHtmlHasBottomLegendAndTooltip` (`0.12s`)
  - `r6_04_projectionsInclude1_2_5Years_customHorizon_andSubtractOnlyUnpaidHorizonObligations` (`0.127s`)
  - `r6_05_categoryFilterRecalculatesTotals_tableFootPresent_exportDialogAcceptsHorizon_andVersion23Db8` (`2.892s`)

### 18.4 Qué debe probar el usuario en el teléfono

1. Entra a **Gráficos**, toca **Reporte Interactivo (.html)**, escribe opcionalmente un horizonte personalizado (ej. `18` meses) y genera el archivo `.html`.
2. Ábrelo en Chrome móvil y verifica:
   - **Barras:** eje Y con montos redondos y cantidades compactas visibles encima de cada barra.
   - **Dona:** porcentajes que suman `100.0%` + montos en la leyenda inferior/lateral y dentro de las rebanadas grandes, además del cambio entre Gastos e Ingresos.
   - **Línea de evolución:** fechas en eje X, cantidades en eje Y, líneas por categoría de gasto, leyenda completa debajo y tooltip con **Fecha / Categoría / Cantidad** al tocar un punto.
   - **Filtro de categorías y tabla:** desmarca y vuelve a marcar categorías para ver recalcular las gráficas, los KPIs y la fila de **Total** al pie de *Desglose Analítico por Categoría*.
   - **Proyecciones:** revisa las filas a **12 meses (1 año)**, **24 meses (2 años)**, **60 meses (5 años)** y tu horizonte personalizado (si ingresaste uno), validando que solo descuenten obligaciones pendientes sin pagar dentro del horizonte.

---

## 19. Ronda 7 — Preventas y deseos: tiendas con autocompletado (`v6.2.14` / `versionCode 24`, BD `v8`)

### 19.1 Cambios implementados por punto

1. **Autocompletado en "Tienda / Vendedor" (`WishlistScreen.kt` — `WishlistFormDialog`, `WishlistStoreAutocomplete.filterSuggestions`):**
   - Al escribir en `Tienda / Vendedor` (`wishlist_store_input`), se despliega una lista con hasta **8 sugerencias** ordenadas alfabéticamente que coinciden al inicio o dentro del nombre sin distinción de mayúsculas/minúsculas.
   - Al tocar una sugerencia (`wishlist_store_suggestion_0..N`), el campo se llena con la ortografía y mayúsculas exactas guardadas y se cierra el desplegable.
2. **Fuente de sugerencias desde la tabla existente (`FlujoControlDao.kt` y `MainViewModel.kt`):**
   - Agregadas las consultas `@Query("SELECT DISTINCT store FROM wishlist WHERE TRIM(store) != '' ORDER BY store ASC")` (`getDistinctWishlistStoresFlow()` y `getDistinctWishlistStoresList()`) en `FlujoControlDao.kt`, expuestas en `FlujoUiState.wishlistStores`.
   - **Sin tabla nueva de tiendas** y sin cambios en esquema de BD (`CURRENT_VERSION = 8`).
3. **Tiendas nuevas y normalización al guardar (`WishlistStoreAutocomplete.kt`, `MainViewModel.saveWishlistItem`, `WishlistScreen.kt`):**
   - `WishlistStoreAutocomplete.normalizeStoreName(rawStore, existingStores)` recorta espacios; si coincide sin distinción de mayúsculas con una tienda existente conserva exactamente el nombre guardado (`"  amiami "` → `"Amiami"`); si es nueva, la guarda recortada tal como se escribió (`"  Mandarake  "` → `"Mandarake"`).
   - Aplicado tanto al crear como al editar registros en `WishlistFormDialog` y reforzado en `MainViewModel.saveWishlistItem`.
4. **Exportador de Excel y resto del formulario intactos:**
   - `WishlistExcelExporter.kt` no fue modificado; al guardar los nombres normalizados, las filas de **Tienda / Vendedor** salen consistentes y con el mismo nombre exacto.
   - Conservados sin cambios el título, moneda, precio, equivalente MXN, fechas con selector de calendario, enlace, notas, estado y matemática financiera.
5. **Versión y BD (`app/build.gradle.kts`):**
   - Subido a **`versionCode = 24`** y **`versionName = "6.2.14"`**.
   - Base de datos Room intacta en **`CURRENT_VERSION = 8`**, sin migraciones ni tablas adicionales.

### 19.2 Lista de archivos modificados / agregados

- `app/build.gradle.kts` (`versionCode = 24`, `versionName = "6.2.14"`)
- `app/src/main/java/com/example/domain/WishlistStoreAutocomplete.kt` *(nuevo)*
- `app/src/main/java/com/example/data/local/FlujoControlDao.kt`
- `app/src/main/java/com/example/viewmodel/MainViewModel.kt`
- `app/src/main/java/com/example/ui/screens/WishlistScreen.kt`
- `app/src/test/java/com/example/PhaseRonda634TiendasAutocompleteTest.kt` *(nuevo)*
- `INFORME-CORRECCIONES.md` y `HISTORIAL-INFORMES.md`

### 19.3 Verificación acotada y compilación

- **Compilación debug (`compile_applet`):** `Build succeeded - the applet is compiled`.
- **Pruebas acotadas ejecutadas (`./gradlew testDebugUnitTest --tests "*PhaseRonda634TiendasAutocompleteTest*" --console=plain`):**

```text
> Task :app:compileDebugKotlin
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
w: file:///app/applet/app/src/test/java/com/example/PhaseRonda629Ronda4Test.kt:111:68 'val fontIndexAsInt: Int' is deprecated. Deprecated in Java.
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 2m 49s
32 actionable tasks: 17 executed, 15 up-to-date
Configuration cache entry reused.
```

- **Resultados XML (`TEST-com.example.PhaseRonda634TiendasAutocompleteTest.xml`):** **`5` tests (`0` failures, `0` errors, `0` skipped, `16.304s`)**:
  - `r7_01_daoDistinctWishlistStores_returnsUniqueNonEmptySortedStores` (`0.171s`)
  - `r7_02_autocompleteFiltering_caseInsensitivePrefixAndSubstringMax8Sorted` (`0.12s`)
  - `r7_03_normalizationOnSaveCreateAndEdit_preservesExistingCasingAndTrimsNew` (`10.733s`)
  - `r7_04_excelExport_outputsExactConsistentStoreNameWithoutTouchingExporter` (`1.545s`)
  - `r7_05_uiAutocompleteDropdownSelectsExactStore_savesNormalized_andVersion24Db8` (`3.291s`)

### 19.4 Qué debe probar el usuario en el teléfono

1. Entra a **Preventas y deseos**, toca **Añadir preventa** (o **Añadir deseo**) y escribe `"ami"` en **Tienda / Vendedor**: debe desplegarse `"Amiami"` (si ya existe) como sugerencia.
2. Toca la sugerencia `"Amiami"` y comprueba que el campo se rellena y se guarda exactamente como `"Amiami"`.
3. Crea otro registro escribiendo una tienda nueva (ej. `"  Mandarake  "`), guárdalo y al abrir un nuevo formulario comprueba que al escribir `"man"` ya aparece `"Mandarake"` como sugerencia.
4. Crea otro registro escribiendo `"amiami"` en minúsculas, luego toca **Exportar a Excel**, abre el `.xlsx` y verifica que en todas las filas de esa tienda aparece exactamente `"Amiami"` en **Tienda / Vendedor**.

---

## 20. Corrección Tarjetas: vencidos falsos, datos legacy y recordatorio en $0 (`v6.2.15` / `versionCode 25`, BD `v8`)

> **Confirmación explícita de alcance:** NO se modificaron saldos de cuentas, movimientos existentes, ni la matemática financiera de `computeCreditCardStatementSummary` o `payCreditCardTransaction`. La base de datos Room permanece en **`CURRENT_VERSION = 8`** sin migración de esquema; únicamente se reparan datos inconsistentes en obligaciones existentes de tarjetas `CREDIT`.

### 20.1 Cambios implementados por punto (Partes A–E)

1. **Parte A — Auto-reparación idempotente al iniciar y al abrir Cuentas (`FlujoControlDao.kt` y `MainViewModel.kt`):**
   - Agregada la transacción `reconcileAndRepairCreditCardObligationsTransaction(referenceDateIso, defaultReminderDaysBefore, defaultReminderHour)` con resultado `CreditCardObligationRepairResult`, ejecutada con `runCatching` + `AppLogger` tanto en `MainViewModel.init` como al navegar a `AppScreen.ACCOUNTS` (`MainViewModel.navigateTo`).
   - Para cada tarjeta `CREDIT` activa (`status == "ACTIVE"`, `cutoffDay in 1..31`, `paymentDueDay in 1..31`):
     1. Corrige `dayOfMonth = paymentDueDay` en planes MSI activos (`totalInstallments != null`) cuyo `dayOfMonth` difería (ej. `12` legacy → `4` en Stori, `15` → `25` en Nu), sin tocar `amountCents`, `dueDate`, `paidInstallments` ni `lastPaidKey`.
     2. Convierte avisos legacy `"Corte de tarjeta..."` con `isCutoffNotice = false` a aviso informativo real (`isCutoffNotice = true`, `dayOfMonth = cutoffDay`, `amountCents = 0L`, `paidInstallments = null`, `title = "Corte de tarjeta: {nombre}"`), o elimina duplicados estrictos bajo ese prefijo si ya existe un aviso válido (sin borrar nunca obligaciones personalizadas del usuario).
     3. Garantiza exactamente un par singleton por tarjeta (independiente de los toggles de formulario): 1 aviso de corte (`isCutoffNotice = true`, `$0`, `cutoffDay`) y 1 recordatorio `"Pago tarjeta {nombre}"` (`totalInstallments = null`, `dayOfMonth = paymentDueDay`), conservando `id`, `lastPaidKey`, recordatorio y restricción si ya existía.
     4. Refresca en el mismo pase el monto de `"Pago tarjeta {nombre}"` usando `monthlyPayment` (> 0) o `computeCreditCardStatementSummary(...).paymentNoInterestCents`, corrigiendo recordatorios en `$0.00` (caso Mercado Pago) y montos obsoletos.
     5. Registra conteos por `cardId` en `AppLogger` (sin montos ni títulos sensibles) y es estrictamente idempotente (`totalWrites == 0` en una segunda corrida consecutiva).
   - En `MainViewModel.saveAccount`, `MainViewModel.syncDynamicCreditObligationAmounts` y `FlujoControlDao.payCreditCardTransaction`, se excluyó `"Corte de tarjeta%"` y gastos fijos del usuario al seleccionar la obligación automática `"Pago tarjeta {nombre}"`.

2. **Parte B — Fecha efectiva según ciclo de tarjeta (`FinancialEngine.kt`, `ReminderNotificationWorker.kt`, `NotificationReceiver.kt`):**
   - En `FinancialEngine.nextUnpaidDueDateIso` (ramas `MONTHLY` y `BIMONTHLY`), cuando `cardAccount?.type == "CREDIT"`:
     - Si `isCutoffNotice == true`: usa `cardAccount.cutoffDay` y calcula el próximo corte vigente (`>= referenceDateIso`) para evitar avisos falsos en el mes anterior.
     - Si es MSI (`totalInstallments != null`) o `"Pago tarjeta"` (`!isCutoffNotice`): usa `cardAccount.paymentDueDay` (ignorando `dayOfMonth` legacy) anclado al ciclo vigente (`statementCycleDueDate`, salvo MSI explícito futuro posterior al ciclo).
   - Se pasó `cardAccount` en las llamadas faltantes de `ReminderNotificationWorker.markAndCheckShouldNotifyThisPeriod`, `NotificationReceiver.buildMessageForObligation` y `NotificationReceiver.onReceive`.

3. **Parte C — Semántica real de vencidos (`FinancialEngine.kt`, `ObligationsScreen.kt`, `AccountsScreen.kt`, `ReminderNotificationWorker.kt`, `NotificationReceiver.kt`, `FlujoQuickWidgetProvider.kt`):**
   - Las obligaciones MSI vinculadas a tarjeta `CREDIT` (`linkedAccount?.type == "CREDIT" && totalInstallments != null`) **nunca** entran a `computeMetrics(...).overdue` ni muestran estado `"Atrasado"` / `"Vencido"` en `ObligationsScreen`, `AccountsScreen`, notificaciones o widget.
   - Únicamente `"Pago tarjeta {nombre}"` puede marcarse vencida si pasa la fecha límite del ciclo sin estar cubierta por `lastPaidKey` (`!item.paid`).

4. **Parte D — Diálogo de edición de obligaciones (`Dialogs.kt`, `MainViewModel.kt`, `FlujoControlDao.kt`):**
   - Al editar una obligación existente (`initialObligation != null`), `dueDate` inicia con `initialObligation?.dueDate ?: ""` (jamás se rellena con `todayISO()`), y al guardar un plan `CREDIT` existente con fecha vacía se conserva `dueDate = null` (también en `normalizeInstallmentObligationForCreditCard(..., assignDefaultDueDateIfMissing = false)` y con `allowClear = !isNew` en `FlujoDatePickerField`).
   - El campo `"Día de pago mensual"` (`obligation_day_of_month_input`) queda sincronizado y bloqueado a `paymentDueDay` cuando la obligación está vinculada a una tarjeta `CREDIT` (imposible guardar `cutoffDay` como día de pago MSI).

5. **Parte E — Normalización MSI y versión (`FinancialEngine.kt`, `app/build.gradle.kts`):**
   - `FinancialEngine.normalizeInstallmentObligationForCreditCard` ahora prioriza siempre `cardAccount.paymentDueDay` sobre `ob.dayOfMonth` legacy.
   - Subida de versión a **`versionCode = 25`**, **`versionName = "6.2.15"`**, manteniendo **`CURRENT_VERSION = 8`**.

### 20.2 Lista de archivos modificados / agregados

- `app/build.gradle.kts` (`versionCode = 25`, `versionName = "6.2.15"`)
- `app/src/main/java/com/example/data/local/FlujoControlDao.kt`
- `app/src/main/java/com/example/domain/FinancialEngine.kt`
- `app/src/main/java/com/example/viewmodel/MainViewModel.kt`
- `app/src/main/java/com/example/ReminderNotificationWorker.kt`
- `app/src/main/java/com/example/NotificationReceiver.kt`
- `app/src/main/java/com/example/widget/FlujoQuickWidgetProvider.kt`
- `app/src/main/java/com/example/ui/screens/AccountsScreen.kt`
- `app/src/main/java/com/example/ui/screens/ObligationsScreen.kt`
- `app/src/main/java/com/example/ui/components/Dialogs.kt`
- `app/src/test/java/com/example/PhaseCorreccionTarjetas635Test.kt` *(nuevo)*
- `INFORME-CORRECCIONES.md` y `HISTORIAL-INFORMES.md`

### 20.3 Verificación acotada y compilación

- **Compilación debug (`compile_applet`):** `Build succeeded - the applet is compiled`.
- **Compilación release + R8 (`./gradlew :app:minifyReleaseWithR8 --console=plain`):** `BUILD SUCCESSFUL` (sin errores de ProGuard/R8).
- **Pruebas acotadas ejecutadas 1 (`./gradlew testDebugUnitTest --tests "*PhaseCorreccionTarjetas635Test*" --console=plain`):**

```text
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
w: file:///app/applet/app/src/test/java/com/example/PhaseRonda629Ronda4Test.kt:111:68 'val fontIndexAsInt: Int' is deprecated. Deprecated in Java.
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 1m 3s
32 actionable tasks: 4 executed, 28 up-to-date
Configuration cache entry reused.
```

- **Resultados XML (`TEST-com.example.PhaseCorreccionTarjetas635Test.xml`):** **`6` tests (`0` failures, `0` errors, `0` skipped, `18.055s`)**:
  - `tdc_01_legacyStoriData_repairs5MsiAndLegacyCutoff_createsAutoPayment_andZeroOverdueOnDec13` (`0.141s`)
  - `tdc_02_zeroReminderCase_refreshesPagoTarjetaWithNoInterestAmount` (`9.646s`)
  - `tdc_03_overdueSemantics_creditMsiNeverOverdue_andPagoTarjetaFollowsCyclePaidState` (`2.022s`)
  - `tdc_04_idempotency_duplicateCleanup_andViewModelAutoRepairOnInitAndNavigate` (`0.429s`)
  - `tdc_05_nuLegacyMsiAndDueDates_usesPaymentDay25AndCurrentCutoffNotice` (`0.15s`)
  - `tdc_06_editDialogPreservesNullDueDate_locksDayToPaymentDueDay_andChecksVersionMetadata` (`1.25s`)

- **Pruebas acotadas ejecutadas 2 — no regresión de vencidos no tarjeta (`./gradlew testDebugUnitTest --tests "com.example.PhaseCorreccionVencidos631Test.vencido_01*" ... "vencido_06*" --console=plain`):**
  - `BUILD SUCCESSFUL in 17s` — **`6` tests (`0` failures, `0` errors, `0` skipped, `12.191s`)**.

### 20.4 Qué debe probar el usuario en el teléfono

1. Abre la app y entra a **Cuentas y préstamos**: verifica que **Stori tdc** muestra cero pagos vencidos y su recordatorio **"Pago tarjeta Stori tdc"** apunta al **4 de enero**, mientras **"Corte de tarjeta: Stori tdc"** aparece como aviso informativo del día **12** en `$0.00`.
2. Revisa **TDC Mercado pago** en **Pagos programados**: verifica que su recordatorio **"Pago tarjeta TDC Mercado pago"** ya refleja el monto calculado para no generar intereses (y no `$0.00`) junto con su aviso de corte informativo.
3. Revisa **Nu** y tus compras a **Meses Sin Intereses (MSI)**: confirma que las MSI muestran su día de pago real (día **25** en Nu, día **4** en Stori) y que ninguna MSI aparece en el banner de **"pagos vencidos"** de Inicio.
4. Edita una compra a MSI existente en **Pagos programados**: comprueba que si no tenía fecha de primer pago sigue vacía (no pone la fecha de hoy) y que el campo **Día de pago mensual** muestra el día de pago de la tarjeta bloqueado para evitar errores.

---

## 21. Reglas por tarjeta: fecha límite, pago mínimo y protección MSI (`v6.2.16` / `versionCode 26`, BD `v9`)

> **Confirmación explícita de alcance:** NO se modificaron saldos de cuentas ni movimientos existentes, ni el orden de aplicación en `payCreditCardTransaction`, ni las fórmulas de `computeCreditCardStatementSummary` (salvo `minimumPaymentCents` cuando `minimumPaymentFixedCents != null`), ni las reglas de reparación 6.2.15 (únicamente adaptadas a la fuente única de fecha límite), ni `LOAN` / `DEPARTMENTAL_CREDIT`. Se ejecutó una migración aditiva segura Room **`8 → 9`** (`MIGRATION_8_9`, sin `fallbackToDestructiveMigration`).

### 21.1 Cambios implementados por punto (Partes A–D y BD v9)

1. **Parte A — Regla de fecha límite por tarjeta (`paymentDueDay` vs `paymentDueDaysAfterCutoff`):**
   - Agregada columna `paymentDueDaysAfterCutoff: Int? = null` en `AccountEntity`, `EntityMoneyAdapters.kt`, `BackupAndAiHelper.kt`, `PreMigrationBackupManager.kt` y `MIGRATION_8_9`.
   - Fuente única de verdad en `FinancialEngine`: `effectiveDueDateFromCutoffDate`, `statementCycleDueDate(account, ...)`, `nextStatementCycleDueDate(account, ...)`, `effectiveCardPaymentDueDay(account, ...)`, `creditDueRuleSummaryLabel(account, ...)` y `creditCardCalendarPaymentDaysInMonth(account, ym)`.
   - Propagado a `nextUnpaidDueDateIso` (ramas `MONTHLY` y `BIMONTHLY`), `defaultFirstInstallmentDueDateForCard`, `normalizeInstallmentObligationForCreditCard`, `creditStatementCycleKey`, `FlujoControlDao.reconcileAndRepairCreditCardObligationsTransaction`, `MainViewModel.saveAccount`, `NotificationReceiver`, `NotificationLogTracker`, `CalendarScreen`, `ObligationsScreen`, `AccountsScreen`, `AccountCarouselComponents` y `WidgetChartBitmapRenderer`.
   - En `AccountFormDialog` (`Dialogs.kt`): selector de chips **"Día fijo"** vs **"Días después del corte"** que muestra un solo campo y persiste únicamente la regla elegida (`null` en la otra), más ayuda en vivo `"Corte {día} → límite {día}"`.

2. **Parte B — Pago mínimo fijo por tarjeta (`minimumPaymentFixedCents`):**
   - Agregada columna `minimumPaymentFixedCents: Cents? = null` en `AccountEntity` (`AccountMoneyBridge` en `Money.kt`), `EntityMoneyAdapters.kt`, respaldos JSON y `MIGRATION_8_9`.
   - Actualizado `FinancialEngine.creditMinimumPaymentCents`: cuando `minimumPaymentFixedCents != null` (`>= 0`), calcula `min(paymentNoInterestCents, max(0L, minimumPaymentFixedCents) + msiPeriodChargeCents)`; cuando es `null`, conserva intacta la fórmula porcentual.
   - Conectado en `computeCreditCardStatementSummary` y `PayCardDialog` (`Dialogs.kt`).
   - Agregado campo opcional `"Pago mínimo fijo ($) (opcional, vacío = porcentaje)"` en `AccountFormDialog` (vacío guarda `null`).

3. **Parte C — Protección MSI en tarjetas `CREDIT`:**
   - En `FlujoControlDao.confirmObligationTransaction` y `MainViewModel.confirmObligation`: se rechaza cualquier confirmación directa de obligaciones con `totalInstallments != null` vinculadas a tarjetas `CREDIT` con el mensaje `"Las mensualidades de esta tarjeta avanzan solas al registrar el pago de la tarjeta"`, conservando intactos `LOAN` y `DEPARTMENTAL_CREDIT`.
   - En `ConfirmObligationDialog` (`Dialogs.kt`) y `MainActivity`: al abrir confirmación sobre una mensualidad MSI de tarjeta `CREDIT`, muestra el diálogo protector `"Las mensualidades de esta tarjeta avanzan solas al registrar el pago de la tarjeta"` con botón **"Pagar tarjeta"** (abre `PayCardDialog`) y **"Cancelar"**.
   - En `ObligationFormDialog` (`Dialogs.kt`): debajo de `"Cuotas ya pagadas"` (`obligation_paid_installments_input`), muestra permanentemente la advertencia `"En tarjetas, las cuotas avanzan al pagar la tarjeta. Editar este número a mano puede descuadrar el pago para no generar intereses."` sin bloquear la edición manual.

4. **Parte D — Subtítulo honesto en el checkbox de `AccountFormDialog` (`Dialogs.kt`):**
   - Cuando una tarjeta `CREDIT` no tiene pago mensual fijo, el subtítulo reemplaza `"Usa deuda actual de la tarjeta: $X"` por `"Usa el pago para no generar intereses calculado • Día límite de pago: {día} de cada mes"` o `"Usa el pago para no generar intereses calculado • Fecha límite: {N} días después del corte"`.

5. **Versión y esquema Room (`app/build.gradle.kts`, `FlujoControlDatabase.kt`):**
   - Subido a **`versionCode = 26`**, **`versionName = "6.2.16"`**, **`CURRENT_VERSION = 9`**.
   - `MIGRATION_8_9` registrada en los 3 builders (`getDatabase`, `restoreIntoRecoveryDatabase`, `promoteRecoveryDatabaseToPrimary`).
   - Esquema `app/schemas/com.example.data.local.FlujoControlDatabase/9.json` generado por KSP (`27,948 bytes`, `identityHash = e27f982639e6feb67afdfedc355bef35`).

### 21.2 Lista de archivos modificados / agregados

- `app/build.gradle.kts` (`versionCode = 26`, `versionName = "6.2.16"`)
- `app/src/main/java/com/example/domain/Money.kt`
- `app/src/main/java/com/example/data/local/Entities.kt`
- `app/src/main/java/com/example/data/local/EntityMoneyAdapters.kt`
- `app/src/main/java/com/example/data/local/PreMigrationBackupManager.kt`
- `app/src/main/java/com/example/domain/BackupAndAiHelper.kt`
- `app/src/main/java/com/example/data/local/FlujoControlDatabase.kt`
- `app/src/main/java/com/example/domain/FinancialEngine.kt`
- `app/src/main/java/com/example/data/local/FlujoControlDao.kt`
- `app/src/main/java/com/example/viewmodel/MainViewModel.kt`
- `app/src/main/java/com/example/NotificationReceiver.kt`
- `app/src/main/java/com/example/NotificationLogTracker.kt`
- `app/src/main/java/com/example/widget/WidgetChartBitmapRenderer.kt`
- `app/src/main/java/com/example/ui/screens/CalendarScreen.kt`
- `app/src/main/java/com/example/ui/screens/ObligationsScreen.kt`
- `app/src/main/java/com/example/ui/screens/AccountsScreen.kt`
- `app/src/main/java/com/example/ui/components/AccountCarouselComponents.kt`
- `app/src/main/java/com/example/ui/components/Dialogs.kt`
- `app/src/main/java/com/example/MainActivity.kt`
- `app/schemas/com.example.data.local.FlujoControlDatabase/9.json` *(generado por KSP)*
- `app/src/test/java/com/example/PhaseReglasTarjeta636Test.kt` *(nuevo)*
- `INFORME-CORRECCIONES.md` y `HISTORIAL-INFORMES.md`

### 21.3 Verificación acotada y compilación

- **Pruebas acotadas ejecutadas (`./gradlew testDebugUnitTest --tests "*PhaseReglasTarjeta636Test*" --console=plain`):**

```text
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
w: file:///app/applet/app/src/test/java/com/example/PhaseRonda629Ronda4Test.kt:111:68 'val fontIndexAsInt: Int' is deprecated. Deprecated in Java.
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 1m
32 actionable tasks: 3 executed, 29 up-to-date
Configuration cache entry reused.
```

- **Resultados XML (`TEST-com.example.PhaseReglasTarjeta636Test.xml`):** **`9` tests (`0` failures, `0` errors, `0` skipped, `15.913s`)**:
  - `caso1_nuReal_13DiasPostCorte_sinAtrasoEl14Dic_yLimite28Dic` (`0.138s`)
  - `caso2_storiReal_diaFijo5_minimoFijo100MasMsi47687_yTopes` (`0.113s`)
  - `caso3_mercadoPagoRegresion_sinMinimoFijo_conservaFormulaPorcentual` (`6.446s`)
  - `caso4_proteccionMsiCredit_daoViewModelDialogsYPartD` (`5.361s`)
  - `caso4b_obligationFormDialog_advertenciaMsiYEdicionPermitida` (`1.28s`)
  - `caso4c_accountFormDialog_reglasFechaLimiteMinimoFijoYPartD` (`1.003s`)
  - `caso4d_accountFormDialog_minimoFijoVacio_guardaNull` (`0.705s`)
  - `caso5_migracionRoom8a9_preservaDatos_backupRoundTrip_version26YSchema9Json` (`0.236s`)
  - `caso6_idempotenciaAutoReparacion_enTarjetaConDiasPostCorte` (`0.143s`)

- **Compilación debug (`compile_applet`):** `Build succeeded - the applet is compiled`.
- **Compilación release + R8 (`./gradlew :app:minifyReleaseWithR8 --console=plain`):** `BUILD SUCCESSFUL` (todas las tareas de compilación release y shrinking R8 completadas sin errores de ProGuard/R8).

### 21.4 Qué debe probar el usuario en el teléfono

- **(a) Stori tdc:** edita **Stori tdc**, elige **"Día fijo"** = `5` y pon **"Pago mínimo fijo ($)"** = `100`, guarda y abre **Pagar tarjeta** o revisa la tarjeta en **Cuentas**: el pago mínimo debe mostrar `$576.87` (`$100` fijos + `$476.87` de mensualidades) y fecha límite día `5` (`5 ene`).
- **(b) Nu tdc:** edita **Nu tdc**, cambia la regla a **"Días después del corte"** = `13` (observa la ayuda `"Corte 15 nov/dic → límite 28 nov/dic"`), guarda y verifica que desaparece cualquier atraso falso y la fecha límite apunta al **28 dic**.
- **(c) Checkbox en Cuenta:** al editar una tarjeta sin pago mensual fijo, verifica que el checkbox ya no dice `"Usa deuda actual de la tarjeta"`, sino `"Usa el pago para no generar intereses calculado • ..."`.
- **(d) Protección MSI:** entra a editar una compra MSI en tarjeta para ver la advertencia bajo `"Cuotas ya pagadas"`, y confirma que las MSI de tarjeta no permiten confirmación directa individual sino mediante el flujo **"Pagar tarjeta"**.

---

## 22. Ronda `6.2.18` — Detenida por base incompatible (esperada `6.2.17` / `code 27`, encontrada `6.2.16` / `code 26`)

> **Estado:** **DETENIDA SIN CAMBIOS DE CÓDIGO.** De acuerdo con la regla obligatoria del prompt (*"Base: 6.2.17 / code 27 (tarjetas manuales ya aplicada y revisada) → 6.2.18 / code 28. Esta ronda corre DESPUÉS de la 6.2.17, nunca mezclada con ella. Si la base no es 6.2.17, detente y repórtalo en el INFORME en vez de aplicar sobre otra versión"*), no se aplicó ningún cambio de la ronda `6.2.18`.

### 22.1 Verificación de la base actual en el repositorio

- **`app/build.gradle.kts` (`defaultConfig`):** `versionCode = 26`, `versionName = "6.2.16"`.
- **`FlujoControlDatabase.kt`:** `CURRENT_VERSION = 9` (última migración `MIGRATION_8_9`).
- **`INFORME-CORRECCIONES.md` / `HISTORIAL-INFORMES.md`:** La última ronda aplicada registrada es la **6.2.16 / code 26** (*Reglas por tarjeta: fecha límite, pago mínimo y protección MSI*). No existe registro ni código aplicado de la ronda **6.2.17 / code 27** (*tarjetas manuales*).

### 22.2 Archivos modificados y pruebas

- **Archivos de código/recursos/Gradle/esquema modificados:** ninguno (`0` archivos de la app modificados; proyecto intacto en `6.2.16 / versionCode 26`).
- **Documentación actualizada:** `INFORME-CORRECCIONES.md` y `HISTORIAL-INFORMES.md` únicamente para dejar constancia del bloqueo.
- **Pruebas ejecutadas:** ninguna (detención previa a cualquier modificación de código).

### 22.3 Siguiente paso requerido

1. Aplicar y verificar primero la ronda **6.2.17 / versionCode 27** (*tarjetas manuales*), o cargar el proyecto/ZIP ya actualizado a `6.2.17 / code 27`.
2. Una vez confirmada la base `6.2.17 / code 27`, volver a ejecutar el prompt de la ronda **6.2.18 / code 28** (*Importar preventas/deseos desde enlace*).

---

## 23. Tarjetas manuales simples (`v6.2.17` / `versionCode 27`, BD `v9` sin migración)

> **Confirmación explícita de alcance:** Base `6.2.16 / code 26` → **`6.2.17 / versionCode 27`**, manteniendo **BD `v9` (`FlujoControlDatabase.CURRENT_VERSION = 9`) sin migración de esquema**. Las columnas/entidades previas (`minimumPaymentFixedCents`, `CreditCardPaymentReceiptEntity`) permanecen en el esquema para compatibilidad total con bases `v9` y respaldos `6.2.16`. No se alteraron saldos, movimientos históricos, préstamos (`LOAN`) ni créditos departamentales (`DEPARTMENTAL_CREDIT`).

### 23.1 Modelo y flujo implementados

1. **Modelo simple de tarjeta `CREDIT` (`FinancialEngine.kt`, `AccountCarouselComponents.kt`, `AccountsScreen.kt`):**
   - `balance` (`balanceCents`) representa directamente la **deuda total** de la tarjeta tal como está guardada (las compras suman y los pagos restan; nunca se recalcula ni altera al actualizar).
   - **Disponible = `max(0, límite − deuda)`** y **Uso % = `deuda / límite`**.
   - Se conservan únicamente: límite de crédito, día de corte, regla de fecha límite (día fijo o días después del corte de 6.2.16) y CAT (`apr`).
   - Eliminados de lógica y UI: pago para no generar intereses, pago mínimo automático/fijo, próximo estado estimado, compras desde el corte, desglose saldo/meses y crédito parcial MSI.

2. **Pago de tarjeta = un solo pago programado manual (`Dialogs.kt`, `FlujoControlDao.kt`, `MainViewModel.kt`, `MainActivity.kt`):**
   - Cada tarjeta `CREDIT` tiene una única obligación mensual (`Pago tarjeta <nombre>`, `totalInstallments == null`, `!isCutoffNotice`) cuyo monto **inicia en `$0` editable y jamás se sobrescribe ni recalcula automáticamente**.
   - Al confirmar `Pago tarjeta` en `ConfirmObligationDialog`, el usuario elige la cuenta líquida origen (`DEBIT`/`CASH`) y edita libremente el monto confirmado (`confirm_obligation_amount_input`); se registra `CREDIT_PAYMENT`, resta de la deuda de la tarjeta y del saldo líquido, y marca cubierto el periodo (`lastPaidKey = FinancialEngine.creditPaymentPeriodKey(...)`).
   - `"Pagar tarjeta"` (`PayCardDialog` / `MainViewModel.payCard` / `dao.payNonCreditDebtTransaction`) funciona igual que `"Abonar"` en préstamos (sin cascada de MSI ni recibos parciales).

3. **Planes MSI en tarjetas `CREDIT` puramente informativos (`FinancialEngine.kt`, `ObligationsScreen.kt`, `DashboardScreen.kt`, `CalendarScreen.kt`, `NotificationsScreen.kt`, `ReminderNotificationWorker.kt`, `NotificationReceiver.kt`, `HtmlReportGenerator.kt`, `FlujoQuickWidgetProvider.kt`, `WidgetChartBitmapRenderer.kt`):**
   - `FinancialEngine.isCreditCardMsiObligation` identifica planes `CREDIT` con `totalInstallments != null`.
   - Se muestran de forma informativa en el detalle de la tarjeta y en Obligaciones (`cuota`, `x/y`, `Restante`), pero quedan completamente excluidos de: deuda, disponible, uso %, vencidos (`overdue`), próximos 14 días (`next14`), proyecciones, alertas, widget, calendario de cobros y notificaciones push.
   - No tienen botón `"Confirmar"` en UI (ni los acepta `FlujoControlDao.confirmObligationTransaction` / `MainViewModel.confirmObligation`).
   - En `ObligationFormDialog`, `"Cuotas ya pagadas"` es editable libremente sin advertencias ni restricciones de descuadre.

### 23.2 Código eliminado y conteo exacto de líneas removidas

- **Motor y cálculos retirados (`FinancialEngine.kt`, `FlujoControlDao.kt`, `MainViewModel.kt`):**
  - Eliminados `CreditCardStatementSummary`, `computeCreditCardStatementSummary`, `creditPurchasesSinceCutoffCents`, `creditMinimumPaymentCents`, `creditPeriodMsiChargeCents`, `creditOccupiedCents`, `msiRemainingPrincipalCents`, `defaultFirstInstallmentDueDateForCard`, `normalizeInstallmentObligationForCreditCard`, `MSI_PLAN_TRACE_RECEIPT_*` y lógica de rastros MSI.
  - Eliminados `payCreditCardTransaction`, `CreditCardPaymentResult`, `saveObligationWithDeferralTransaction`, `reconcileAndRepairCreditCardObligationsTransaction`, `syncDynamicCreditObligationAmounts`, lectura de recibos parciales en `credit_card_payment_receipts` y reversión de abonos parciales MSI.
  - Eliminada de UI toda la sección de estado de cuenta bancario, chips de corte actual/próximo corte en planes MSI, switch de compra ya cargada, campo de pago mínimo fijo y diálogos protectores obsoletos.

- **Conteo exacto de líneas en `app/src/main` (medición real con `wc -l` antes vs. después):**

| Archivo | Líneas antes (6.2.16) | Líneas después (6.2.17) | Diferencia neta |
| --- | ---: | ---: | ---: |
| `app/src/main/java/com/example/data/local/FlujoControlDao.kt` | 2,160 | 1,253 | **-907** |
| `app/src/main/java/com/example/domain/FinancialEngine.kt` | 3,126 | 2,459 | **-667** |
| `app/src/main/java/com/example/ui/components/Dialogs.kt` | 3,351 | 2,836 | **-515** |
| `app/src/main/java/com/example/viewmodel/MainViewModel.kt` | 4,039 | 3,877 | **-162** |
| `app/src/main/java/com/example/ui/screens/AccountsScreen.kt` | 1,607 | 1,454 | **-153** |
| `app/src/main/java/com/example/ui/components/AccountCarouselComponents.kt` | 1,606 | 1,502 | **-104** |
| `app/src/main/java/com/example/ui/screens/ObligationsScreen.kt` | 848 | 824 | **-24** |
| `app/src/main/java/com/example/ui/screens/CalendarScreen.kt` | 1,155 | 1,142 | **-13** |
| `app/src/main/java/com/example/ui/screens/NotificationsScreen.kt` | 579 | 567 | **-12** |
| `app/src/main/java/com/example/MainActivity.kt` | 2,569 | 2,561 | **-8** |
| `app/src/main/java/com/example/ui/screens/DashboardScreen.kt` | 1,010 | 1,003 | **-7** |
| `app/src/main/java/com/example/domain/BackupAndAiHelper.kt` | 1,513 | 1,512 | **-1** |
| `app/src/main/java/com/example/NotificationReceiver.kt` | 360 | 374 | +14 *(guardia MSI)* |
| `app/src/main/java/com/example/ReminderNotificationWorker.kt` | 720 | 753 | +33 *(guardia MSI)* |
| **Total (`14` archivos principales de producción)** | **24,643** | **22,117** | **-2,526 líneas netas** |

*(En los 12 archivos de código reducido suman **-2,573 líneas netas**; descontando las +47 líneas añadidas de guardas MSI en notificación/worker, la reducción neta total en `app/src/main` es exactamente de **2,526 líneas**.)*

### 23.3 Lista completa de archivos modificados / agregados

- **Configuración y producción (`app/src/main` + `app/build.gradle.kts`):**
  - `app/build.gradle.kts` (`versionCode = 27`, `versionName = "6.2.17"`)
  - `app/src/main/java/com/example/domain/FinancialEngine.kt`
  - `app/src/main/java/com/example/domain/BackupAndAiHelper.kt`
  - `app/src/main/java/com/example/domain/HtmlReportGenerator.kt`
  - `app/src/main/java/com/example/data/local/FlujoControlDao.kt`
  - `app/src/main/java/com/example/viewmodel/MainViewModel.kt`
  - `app/src/main/java/com/example/MainActivity.kt`
  - `app/src/main/java/com/example/ReminderNotificationWorker.kt`
  - `app/src/main/java/com/example/NotificationReceiver.kt`
  - `app/src/main/java/com/example/widget/FlujoQuickWidgetProvider.kt`
  - `app/src/main/java/com/example/widget/WidgetChartBitmapRenderer.kt`
  - `app/src/main/java/com/example/ui/components/Dialogs.kt`
  - `app/src/main/java/com/example/ui/components/AccountCarouselComponents.kt`
  - `app/src/main/java/com/example/ui/screens/AccountsScreen.kt`
  - `app/src/main/java/com/example/ui/screens/ObligationsScreen.kt`
  - `app/src/main/java/com/example/ui/screens/DashboardScreen.kt`
  - `app/src/main/java/com/example/ui/screens/CalendarScreen.kt`
  - `app/src/main/java/com/example/ui/screens/NotificationsScreen.kt`
- **Pruebas y documentación:**
  - `app/src/test/java/com/example/PhaseTarjetasManuales637Test.kt` *(nuevo)*
  - `app/src/test/java/com/example/PhaseRonda625CopilotTest.kt` *(actualizado)*
  - `app/src/test/java/com/example/MathAndCopilotV614Test.kt` *(limpiado de pruebas obsoletas)*
  - `app/src/test/java/com/example/PhaseRonda5AccountsTest.kt` *(limpiado de pruebas obsoletas)*
  - `app/src/test/java/com/example/PhaseRonda5CFixTest.kt` *(limpiado de pruebas obsoletas)*
  - `app/src/test/java/com/example/PhaseCorreccionTarjetas635Test.kt` *(limpiado de pruebas obsoletas)*
  - `app/src/test/java/com/example/PhaseReglasTarjeta636Test.kt` *(limpiado de pruebas obsoletas)*
  - `app/src/test/java/com/example/PhaseRonda6BankCardTest.kt` *(limpiado de pruebas obsoletas)*
  - `app/src/test/java/com/example/PhaseRonda622BankPaymentTest.kt` *(limpiado y actualizado)*
  - `app/src/test/java/com/example/CreditCardCutoffAndMathAuditTest.kt` *(limpiado y actualizado)*
  - `INFORME-CORRECCIONES.md` y `HISTORIAL-INFORMES.md`

### 23.4 Verificación acotada y compilación

- **Comando ejecutado:** `./gradlew testDebugUnitTest --tests "*PhaseTarjetasManuales637Test*" --console=plain`

```text
Reusing configuration cache.
> Task :app:generateDebugAssets UP-TO-DATE
> Task :app:preBuild UP-TO-DATE
> Task :app:preDebugBuild UP-TO-DATE
> Task :app:generateDebugBuildConfig UP-TO-DATE
> Task :app:generateDebugResources UP-TO-DATE
> Task :app:javaPreCompileDebug UP-TO-DATE
> Task :app:packageDebugResources UP-TO-DATE
> Task :app:mapDebugSourceSetPaths UP-TO-DATE
> Task :app:kspDebugKotlin UP-TO-DATE
> Task :app:createDebugCompatibleScreenManifests UP-TO-DATE
> Task :app:extractDeepLinksDebug UP-TO-DATE
> Task :app:checkDebugAarMetadata UP-TO-DATE
> Task :app:mergeDebugResources UP-TO-DATE
> Task :app:preDebugUnitTestBuild UP-TO-DATE
> Task :app:javaPreCompileDebugUnitTest UP-TO-DATE
> Task :app:processDebugMainManifest UP-TO-DATE
> Task :app:mergeDebugAssets UP-TO-DATE
> Task :app:processDebugManifest UP-TO-DATE
> Task :app:processDebugManifestForPackage UP-TO-DATE
> Task :app:processDebugNavigationResources UP-TO-DATE
> Task :app:processDebugUnitTestManifest UP-TO-DATE
> Task :app:compileDebugNavigationResources UP-TO-DATE
> Task :app:parseDebugLocalResources UP-TO-DATE
> Task :app:generateDebugRFile UP-TO-DATE
> Task :app:processDebugResources UP-TO-DATE
> Task :app:packageDebugUnitTestForUnitTest UP-TO-DATE
> Task :app:compileDebugKotlin UP-TO-DATE
> Task :app:generateDebugUnitTestConfig UP-TO-DATE
> Task :app:processDebugJavaRes UP-TO-DATE
> Task :app:compileDebugJavaWithJavac UP-TO-DATE
> Task :app:bundleDebugClassesToCompileJar UP-TO-DATE
> Task :app:bundleDebugClassesToRuntimeJar UP-TO-DATE
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
w: file:///app/applet/app/src/test/java/com/example/PhaseRonda629Ronda4Test.kt:111:68 'val fontIndexAsInt: Int' is deprecated. Deprecated in Java.
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 1m 3s
32 actionable tasks: 3 executed, 29 up-to-date
Configuration cache entry reused.
```

- **Resultados XML (`TEST-com.example.PhaseTarjetasManuales637Test.xml`):** **`7` pruebas ejecutadas (`0` fallos, `0` errores, `0` omitidas, `19.602s`)**:
  - `case1_confirmPagoTarjeta_editableAmount_updatesDebtAndMarksPeriodCovered` (`0.875s`)
  - `case2_availableCreditAndUtilization_neverContaminatedByMsi` (`0.166s`)
  - `case3_creditMsiPurelyInformational_zeroImpactOnMetricsNotificationsAndUi` (`0.468s`)
  - `case3b_creditMsiPaidInstallmentsEditableFreely_noWarningShown` (`0.475s`)
  - `case4_pagoTarjetaManualAmount_neverAutoOverwrittenOnCrudOrNavigation` (`15.646s`)
  - `case5_dueDateRules_fixedDayAndDaysAfterCutoff_preservedInEngineAndAccountFormDialog` (`1.157s`)
  - `case6_backwardCompatibilityWith6216BackupAndVersion6217Code27` (`0.158s`)
- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.

### 23.5 Qué debe probar el usuario en el teléfono

1. Abrir **Cuentas y préstamos → Crédito** y verificar que cada tarjeta muestra únicamente **Deuda total**, **Disponible = límite − deuda**, **Uso % = deuda / límite**, **Próximo pago**, **Corte** y **Fecha límite** (sin pago mínimo ni cálculo automático de intereses/estado).
2. Abrir **Pagos Programados**: verificar que el `"Pago tarjeta <nombre>"` permite tocar **Confirmar pago**, editar el monto real del banco y descontarlo de la cuenta líquida y de la deuda de la tarjeta marcando el periodo cubierto; comprobar también que **Pagar tarjeta** desde Cuentas funciona directo igual que Abonar.
3. Revisar que los planes MSI de tarjetas muestran el badge **"Solo informativo"** sin botón **Confirmar**, que no generan alertas de vencidos ni notificaciones push, y que al editarlos `"Cuotas ya pagadas"` se modifica libremente sin advertencias.
4. Registrar/editar/borrar una compra en tarjeta y navegar entre pestañas: comprobar que el monto manual configurado en `"Pago tarjeta"` nunca se sobrescribe solo.
5. Verificar que las reglas de fecha límite existentes (**día fijo** en Stori y **días post-corte** en Nu) siguen intactas.

---

## 24. Importar preventas y deseos desde enlace (`v6.2.18` / `versionCode 28`, BD `v10`)

- **Base verificada:** `6.2.17` / `versionCode 27` (BD `v9`, tarjetas manuales).
- **Versión resultante:** `versionName = "6.2.18"`, `versionCode = 28`, Room `CURRENT_VERSION = 10` con migración aditiva `MIGRATION_9_10`.
- **Dependencia agregada y justificación (`org.jsoup:jsoup:1.18.3`):**
  - Declarada en `gradle/libs.versions.toml` y `app/build.gradle.kts` (`libs.jsoup`).
  - Se utiliza exclusivamente para parseo estático, tolerante y seguro de HTML descargado por OkHttp (`<meta property="og:*">`, `<meta property="product:*">`, `<script type="application/ld+json">`, estructura DOM específica de Nin-Nin Game y lectura de texto visible), evitando fragilidad de expresiones regulares y sin usar `WebView`, ejecución de JavaScript, cookies ni evasión anti-bot.

### 24.1 Resumen de implementación

1. **Migración Room `9 → 10`, esquema `10.json` y respaldo compatible (`Entities.kt`, `EntityMoneyAdapters.kt`, `FlujoControlDatabase.kt`, `FlujoControlDao.kt`, `BackupAndAiHelper.kt`, `PreMigrationBackupManager.kt`):**
   - Agregada columna nullable `imageUrl: String? = null` en `WishlistEntity`.
   - `MIGRATION_9_10` ejecuta `ALTER TABLE wishlist ADD COLUMN imageUrl TEXT DEFAULT NULL` y queda registrada en los 3 builders (`getDatabase`, `reopenDatabase`, `runInTransaction`).
   - Esquema generado automáticamente por Room KSP en `app/schemas/com.example.data.local.FlujoControlDatabase/10.json` (**`28,097 bytes`**).
   - Exportación e importación JSON (`BackupAndAiHelper`) preservan `imageUrl` cuando existe y mantienen compatibilidad total con respaldos `6.2.17` sin ese campo.
   - `FlujoControlDao.saveImportedWishlistBatchTransaction` ejecuta altas nuevas, actualizaciones selectivas de duplicados y creación opcional de obligaciones de lanzamiento en una sola transacción atómica sin tocar cuentas, tarjetas, saldos ni movimientos.
2. **Motor seguro de extracción y red (`WishlistLinkImporter.kt`):**
   - Extracción de URLs desde texto multilínea con tope `MAX_BATCH_URLS = 20`, `extractFirstSharedUrl` para enlaces compartidos y `normalizeWishlistUrl` (minúsculas de esquema/host, remoción de parámetros `utm_*`, `fbclid`, `gclid`, fragmentos `#` y barra final).
   - Protección SSRF (`isSafeRemoteUrlSyntax`, `verifyRemoteUrlSafeWithDns`, `isPublicIpAddress`): admite únicamente `http`/`https`, bloquea credenciales embebidas (`user:pass@`), `localhost`, IPv4 privadas/loopback/link-local/CGNAT y equivalentes IPv6 antes y en cada redirección tras validar DNS.
   - Descarga secuencial segura (`fetchHtmlSafely` con OkHttp, límite de 2 MB, solo `text/html` / `application/xhtml+xml`, fallback `http → https` si falla cleartext, mensajes claros ante HTTP 403/429/503, bloqueos Cloudflare/captcha o timeouts; pausa de `2,000 ms` entre peticiones al mismo dominio y soporte de cancelación inmediata).
   - Extractores especializados:
     - **Nin-Nin Game:** prioriza `h1` real de producto, precio/moneda exactos en metadatos o bloques de precio, imagen principal normalizada a `https://` y fecha `PRE-ORDER YYYY/MM` (`releaseDateEstimated = true`, nota `"Lanzamiento estimado: ..."`).
     - **Extractor general:** prioridad `JSON-LD` (`Product` / `@graph` / `Offer`) → `OpenGraph` / metadatos `product:*` → heurística de texto visible marcando alertas `"Revisa este dato"` (`reviewTitle`, `reviewPrice`, `reviewCurrency`, `reviewDate`).
     - Parser numérico localizado (`12,800`, `1,234.56`, `1.234,56`, `49,99`) y parser internacional de fechas (ISO, japonés `YYYY年M月D日` / `YYYY年M月予定`, meses en español/inglés y trimestres `Q1..Q4`).
     - Detección automática de moneda sin conversión forzada; ante símbolo `$` ambiguo sin país deja moneda vacía y alerta obligatoria para que el usuario elija entre `MXN`, `USD`, `JPY`, `EUR`.
   - Carga cacheada en memoria (`LruCache`) de miniaturas seguras (`loadSafeThumbnailBitmap`).
3. **Vista previa editable por lote, UI, compartir y Excel (`MainViewModel.kt`, `MainActivity.kt`, `AndroidManifest.xml`, `WishlistLinkImportDialog.kt`, `WishlistScreen.kt`, `WishlistExcelExporter.kt`):**
   - Botón `"Importar desde enlace"` en **Preventas y deseos** con selección de tipo destino (`PREORDER` / `WISHLIST`), fecha por defecto, progreso en vivo (`"Leyendo X de Y…"`), botón cancelar, tarjetas editables por ítem, autocompletado de tienda (`WishlistStoreAutocomplete`), chips de moneda, badge `"Ya existe"` con interruptor `"Omitir"` / `"Actualizar datos"`, estimado opcional en MXN y casilla opcional `"Crear recordatorio de pago en Pagos Programados para la fecha de lanzamiento"` (desmarcada por defecto; crea obligación única `ONCE` usando estimado MXN o conversión vigente si existe monto).
   - **Guardado estrictamente manual:** nada se escribe en Room ni se crean obligaciones hasta pulsar `"Guardar N"`.
   - `AndroidManifest.xml` (`singleTop` + `<intent-filter>` `ACTION_SEND` `text/plain`) y `MainActivity` abren **Preventas y deseos** con el importador prellenado cuando reciben una URL compartida desde el navegador u otra app, o muestran Toast informativo si el texto compartido no contiene enlace.
   - `WishlistExcelExporter` añade la columna `"Imagen (URL)"` (índice `10`) y neutraliza posibles fórmulas (`=`, `+`, `-`, `@`, `\t`, `\r`) anteponiendo `'` en celdas `CellType.STRING`.
   - **Aislamiento verificado:** no se modificaron tarjetas de crédito, cuentas, saldos, movimientos, préstamos ni matemática financiera.

### 24.2 Archivos modificados y creados

- **Configuración y dependencias:**
  - `gradle/libs.versions.toml`
  - `app/build.gradle.kts` (`versionCode = 28`, `versionName = "6.2.18"`, `libs.jsoup`)
  - `app/src/main/AndroidManifest.xml` (`singleTop`, `ACTION_SEND` `text/plain`)
- **Base de datos, esquema y respaldos:**
  - `app/src/main/java/com/example/data/local/Entities.kt`
  - `app/src/main/java/com/example/data/local/EntityMoneyAdapters.kt`
  - `app/src/main/java/com/example/data/local/FlujoControlDatabase.kt`
  - `app/src/main/java/com/example/data/local/FlujoControlDao.kt`
  - `app/src/main/java/com/example/data/local/PreMigrationBackupManager.kt`
  - `app/src/main/java/com/example/domain/BackupAndAiHelper.kt`
  - `app/schemas/com.example.data.local.FlujoControlDatabase/10.json` *(nuevo, `28,097 bytes`)*
- **Dominio, Excel, ViewModel y UI:**
  - `app/src/main/java/com/example/domain/WishlistLinkImporter.kt` *(nuevo)*
  - `app/src/main/java/com/example/domain/WishlistExcelExporter.kt`
  - `app/src/main/java/com/example/viewmodel/MainViewModel.kt`
  - `app/src/main/java/com/example/MainActivity.kt`
  - `app/src/main/java/com/example/ui/components/WishlistLinkImportDialog.kt` *(nuevo)*
  - `app/src/main/java/com/example/ui/screens/WishlistScreen.kt`
- **Pruebas:**
  - `app/src/test/java/com/example/PhaseImportarEnlaces638Test.kt` *(nuevo, 11 pruebas)*

### 24.3 Verificación ejecutada y salida real

- **Comando ejecutado (corrida acotada):**
  `./gradlew testDebugUnitTest --tests "*PhaseImportarEnlaces638Test*" --console=plain`

```text
Reusing configuration cache.
> Task :app:preBuild UP-TO-DATE
> Task :app:generateDebugAssets UP-TO-DATE
> Task :app:preDebugBuild UP-TO-DATE
> Task :app:generateDebugBuildConfig UP-TO-DATE
> Task :app:generateDebugResources UP-TO-DATE
> Task :app:javaPreCompileDebug UP-TO-DATE
> Task :app:packageDebugResources UP-TO-DATE
> Task :app:mapDebugSourceSetPaths UP-TO-DATE
> Task :app:kspDebugKotlin UP-TO-DATE
> Task :app:createDebugCompatibleScreenManifests UP-TO-DATE
> Task :app:extractDeepLinksDebug UP-TO-DATE
> Task :app:checkDebugAarMetadata UP-TO-DATE
> Task :app:preDebugUnitTestBuild UP-TO-DATE
> Task :app:mergeDebugResources UP-TO-DATE
> Task :app:javaPreCompileDebugUnitTest UP-TO-DATE
> Task :app:processDebugMainManifest UP-TO-DATE
> Task :app:processDebugManifest UP-TO-DATE
> Task :app:processDebugManifestForPackage UP-TO-DATE
> Task :app:mergeDebugAssets UP-TO-DATE
> Task :app:processDebugUnitTestManifest UP-TO-DATE
> Task :app:processDebugNavigationResources UP-TO-DATE
> Task :app:compileDebugNavigationResources UP-TO-DATE
> Task :app:parseDebugLocalResources UP-TO-DATE
> Task :app:generateDebugRFile UP-TO-DATE
> Task :app:compileDebugKotlin UP-TO-DATE
> Task :app:processDebugResources UP-TO-DATE
> Task :app:packageDebugUnitTestForUnitTest UP-TO-DATE
> Task :app:processDebugJavaRes UP-TO-DATE
> Task :app:generateDebugUnitTestConfig UP-TO-DATE
> Task :app:compileDebugJavaWithJavac UP-TO-DATE
> Task :app:bundleDebugClassesToCompileJar UP-TO-DATE
> Task :app:bundleDebugClassesToRuntimeJar UP-TO-DATE
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
w: file:///app/applet/app/src/test/java/com/example/PhaseRonda629Ronda4Test.kt:111:68 'val fontIndexAsInt: Int' is deprecated. Deprecated in Java.
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 59s
32 actionable tasks: 3 executed, 29 up-to-date
Configuration cache entry reused.
```

- **Resultados XML (`TEST-com.example.PhaseImportarEnlaces638Test.xml`):** **`11` pruebas ejecutadas (`0` fallos, `0` errores, `0` omitidas, `18.737s`)**:
  - `test1_ninNinGameHtmlExtraction_parsesExactTitlePriceCurrencyImageAndEstimatedRelease` (`0.102s`)
  - `test2_generalJsonLdAndOpenGraph_preservesOriginalCurrencyWithoutMxnConversion` (`6.782s`)
  - `test3_localizedNumbersAndInternationalDates_parsesAllFormatsCorrectly` (`0.175s`)
  - `test4_visibleTextFallback_flagsReviewAlertsAndLeavesBareDollarAmbiguous` (`0.113s`)
  - `test4b_composeReviewBadgeAndCurrencySelectionEnablesSave` (`3.779s`)
  - `test5_urlSecuritySsrfAndNormalization_blocksUnsafeAndNormalizesTracking` (`0.119s`)
  - `test6_duplicateDetectionAndLaunchObligation_updatesOrSkipsWithoutTouchingBalances` (`0.970s`)
  - `test7_perItemErrorResilienceAndCancellation_doesNotAbortBatchAndRespectsCancel` (`3.775s`)
  - `test8_excelExport_includesImageUrlAndNeutralizesFormulaInjection` (`1.520s`)
  - `test9_actionSendShareIntent_withUrlOpensImporterAndWithoutUrlShowsToast` (`0.469s`)
  - `test10_roomMigration9To10_backupCompatibilityAndVersion6218` (`0.261s`)
- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.

### 24.4 Qué debe probar el usuario en el teléfono

> **Recomendación previa:** antes de instalar esta actualización (`6.2.18 / BD v10`), genera un **respaldo JSON manual** desde **Ajustes → Respaldo**.

1. En **Preventas y deseos**, pulsar **Importar desde enlace**, pegar entre 1 y varios enlaces reales (por ejemplo, de Nin-Nin Game u otra tienda de figuras) y verificar que muestra el avance `"Leyendo X de Y…"` y permite editar título, tienda (con autocompletado), precio, moneda, fecha e imagen antes de guardar.
2. Confirmar que un enlace con precio `$` ambiguo marca `"Revisa este dato"` y deshabilita **Guardar** hasta elegir manualmente `MXN`, `USD`, `JPY` o `EUR`; y que ningún elemento se guarda si se cierra o cancela antes de pulsar **Guardar N**.
3. Probar compartir un enlace desde el navegador usando el menú **Compartir** del sistema hacia la app y comprobar que abre directamente **Preventas y deseos** con el importador prellenado (y muestra aviso si se comparte texto sin URL).
4. Pegar un enlace ya guardado en la app para ver el badge `"Ya existe"` y alternar entre **Omitir** y **Actualizar datos**.
5. Activar opcionalmente `"Crear recordatorio de pago en Pagos Programados para la fecha de lanzamiento"` en un borrador con fecha y verificar que aparece en **Pagos Programados** como evento único (`ONCE`) y que saldos de cuentas y tarjetas permanecen intactos.
6. Exportar el archivo Excel de Preventas y confirmar que incluye la columna `"Imagen (URL)"`.

---

## 25. Tiendas JPY: parsers por tienda (`v6.2.19` / `versionCode 29`, BD `v11`)

- **Base verificada:** `6.2.18` / `versionCode 28` (BD `v10`, importar preventas y deseos desde enlace).
- **Versión resultante:** `versionName = "6.2.19"`, `versionCode = 29`, Room `CURRENT_VERSION = 11` con migración aditiva `MIGRATION_10_11` (sin pérdida de datos; se conservan intactos tarjetas de crédito, cuentas, saldos, movimientos, préstamos y matemática financiera).
- **Alcance respetado:** Sin WebView, sin ejecución de JavaScript, sin bypass de captchas/anti-bot, sin guardado automático y sin botón de actualización masiva en esta ronda.

### 25.1 Estado y reglas de las 7 tiendas japonesas (`JapaneseStoreRules.kt`)

> **Transparencia sobre fixtures de prueba (`app/src/test/resources/stores/`):** En el entorno aislado del contenedor no se descargó HTML en vivo desde servidores externos; los 8 fixtures (`nin_nin_game.html`, `nin_nin_game_eur.html`, `hlj_mxn.html`, `hlj_jpy.html`, `hobby_genki.html`, `yoyaku_now.html`, `amiami.html`, `hobby_search.html`) son **fixtures mínimos sintéticos sanitizados** (sin `<script>` externos ni tokens) modelados según la estructura DOM documentada en el requerimiento. Las tiendas con protección anti-bot/JS (como Cloudflare o renderizado dinámico en AmiAmi/Mandarake/HLJ) pueden responder HTTP 403/503 en red móvil si bloquean clientes OkHttp sin sesión, caso en el que el usuario recibe un mensaje claro y captura los datos manualmente.

| Tienda | Dominio | Moneda | Regla de cambio seguro a JPY | Params permitidos en URL | Notas / Estado |
| --- | --- | --- | --- | --- | --- |
| **Nin-Nin Game** | `nin-nin-game.com` | **JPY fija** | 1 reintento seguro si la página responde en otra moneda (`SubmitCurrency=1&id_currency=3` o enlace seguro en DOM + `InMemoryBatchCookieJar`) y memoria por dominio en `StoreCurrencyPrefs` (`SharedPreferences`) | Ninguno (`utm_*` y ruido eliminados) | Prioriza `PRE-ORDER YYYY/MM/DD` arriba del título y `Release Date` |
| **AmiAmi** | `amiami.com` | **JPY fija** | Enlace/parámetro JPY seguro si existe en DOM; si responde en otra moneda, vacía precio y marca revisión JPY | `gcode`, `scode` | Formato `May-2027` (`releaseDateEstimated = true`), estado `Available for Pre-order` / `Order Closed`; puede usar JS/anti-bot en vivo |
| **Hobby Genki** | `hobby-genki.com` | **JPY fija** | Selector seguro `?id_currency=...` / moneda si existe en DOM; fallback revisión JPY | Ninguno | Ignora `Due date` / `Buy Now Pay Later` y usa `Availability date` en orden `MM/DD/YYYY` (`preferMonthDayOrder = true`) |
| **HLJ** | `hlj.com` | **JPY fija** | Si muestra MXN/USD/EUR sin selector seguro en HTML estático, vacía precio y marca `NEEDS_REVIEW` + `"Revisa precio en JPY"` sin convertir divisas | Ninguno | Ignora `Cancellation Deadline` y extrae `expected to release in Sept. 2027` |
| **Yoyaku Now** | `yoyakunow.com` | **JPY fija** | Conserva JPY nativo / selector seguro en DOM si aplica | Ninguno | Lee `12.800 ¥` (punto de miles en contexto JPY), ignora tabla `Tasa de conversión estimada`, fecha `2026 / 11` y estado `Liberada al publico` |
| **Hobby Search** | `1999.co.jp` | **JPY fija** | Conserva JPY nativo (`yen` / `¥`); ignora equivalente `(about ... USD)` y puntos | `itcd` | Ignora `Orders cannot be cancelled until ...` y ante `After Feb(Dec. 7, 2026 Pre-order start.)` propone `2027-02-01` con `reviewDate = true` |
| **Mandarake** | `mandarake.co.jp` | **JPY fija** | Regla `isVerifiedFixturePending = true` + bloqueo JPY (`NEEDS_REVIEW` si precio/fecha no son claros en HTML real) | `itemcode`, `lang` | Pendiente de verificar contra HTML real descargado en dispositivo |

### 25.2 Cambios clave implementados (`v6.2.19`)

1. **Migración Room `10 → 11` y respaldos (`Entities.kt`, `EntityMoneyAdapters.kt`, `FlujoControlDatabase.kt`, `BackupAndAiHelper.kt`, `PreMigrationBackupManager.kt`):**
   - Agregados a `WishlistEntity`: `releaseDateEstimated: Boolean = false`, `releaseOriginalLabel: String? = null` y `storeStatus: String? = null`.
   - `MIGRATION_10_11` añade las 3 columnas (`INTEGER NOT NULL DEFAULT 0`, `TEXT DEFAULT NULL`, `TEXT DEFAULT NULL`) registrada en los 3 builders (`getDatabase`, `reopenDatabase`, `runInTransaction`).
   - Esquemas persistidos en `app/schemas/com.example.data.local.FlujoControlDatabase/`: `10.json` (**`28,097 bytes`**, v10) y `11.json` (**`28,666 bytes`**, v11, `identityHash = 1a91f4155ebf9b9a2bc9e3d37c4c6550`).
   - `BackupAndAiHelper` exporta/importa los 3 campos y mantiene compatibilidad hacia atrás con respaldos `6.2.18` o anteriores.
2. **Reglas JPY, cambio seguro, cookie de lote y limpieza de ruido (`JapaneseStoreRules.kt`, `WishlistLinkImporter.kt`, `MainViewModel.kt`):**
   - `StoreCurrencyPrefs` (`SharedPrefsStoreCurrencyPrefs` en producción / `InMemoryStoreCurrencyPrefs` en pruebas) guarda exclusivamente la regla sanitizada de moneda por dominio, validada contra parámetros permitidos (`submitcurrency`, `id_currency`, `currency`, `curr`) y rechazando cualquier clave de sesión/token (`sid`, `session`, `token`, `auth`, `csrf`, `cookie`, `key`, etc.). Si una regla guardada falla al verificar moneda JPY, se limpia automáticamente.
   - `InMemoryBatchCookieJar` retiene cookies únicamente en memoria durante una corrida de `fetchAndParseBatch` (se descarta al terminar el lote).
   - Máximo 1 reintento seguro por enlace cuando la respuesta de una tienda bloqueada a JPY llega en moneda distinta (respetando la espera de 2 s entre peticiones al mismo dominio y verificando que título/ruta sigan correspondiendo al mismo producto).
   - Limpieza de bloque de producto antes de leer precio y fechas: elimina tablas de conversión estimada, mueve precios tachados/de lista a `notes` (`"Precio lista/tachado: ¥..."`), descarta puntos (`Points Acquired`), ahorros (`You save`), equivalentes `(about ... USD)`, `(Tax included)` y frases trampa (`Due date`, `Cancellation Deadline`, `Order Stop`, `cancelled until`) sin comerse la oración siguiente; detecta anticipos/depósitos y múltiples precios de variantes marcando `reviewPrice = true`.
   - Soporte de `12.800 ¥` (punto como separador de miles en contexto JPY), sufijo `yen`, fechas `Early/Mid/Late Month YYYY` (días 1, 15 y último día del mes), `May-2027`, `Sept. 2027`, `2026 / 11`, `08/31/2027` (`preferMonthDayOrder` en Hobby Genki) y `After Feb(Dec. 7, 2026 Pre-order start.)`.
3. **Vista previa editable, lista y Excel (`WishlistLinkImportDialog.kt`, `WishlistScreen.kt`, `WishlistExcelExporter.kt`):**
   - En `WishlistLinkImportDialog`, las 7 tiendas muestran badge fijo `JPY (fija)` ocultando los chips `MXN`/`USD`/`EUR`; si el precio JPY quedó vacío para captura manual, **Guardar** permanece bloqueado hasta ingresar un monto `> 0`. Muestra también `storeStatus` y `releaseOriginalLabel`.
   - En `WishlistScreen`, agregados chips de ordenamiento (`Por defecto`, `Fecha de salida` poniendo vacías al final, `Fecha de pedido` orden descendente) mediante `sortWishlistItems`, badges informativos `"Estimada (...)"` y de `storeStatus`, formato JPY entero sin decimales (`¥12,800`), y limpieza de `releaseDateEstimated` cuando el usuario edita la fecha manualmente.
   - En `WishlistExcelExporter`, agregadas columnas `11` (`"¿Fecha estimada?"`) y `12` (`"Estado en tienda"`), fechas numéricas reales de Excel (`yyyy-mm-dd`) en columnas de fecha de pedido y lanzamiento, formato `¥#,##0` en columna Precio cuando la moneda es `JPY`, y totales por moneda separados en celda de texto cuando hay más de una divisa (`"Mixta"` + `"JPY ... | MXN ..."`) en lugar de sumar yenes con pesos.

### 25.3 Archivos modificados y creados

- **Configuración:**
  - `app/build.gradle.kts` (`versionCode = 29`, `versionName = "6.2.19"`)
- **Base de datos, esquema y respaldos:**
  - `app/src/main/java/com/example/data/local/Entities.kt`
  - `app/src/main/java/com/example/data/local/EntityMoneyAdapters.kt`
  - `app/src/main/java/com/example/data/local/FlujoControlDatabase.kt`
  - `app/src/main/java/com/example/data/local/PreMigrationBackupManager.kt`
  - `app/src/main/java/com/example/domain/BackupAndAiHelper.kt`
  - `app/schemas/com.example.data.local.FlujoControlDatabase/11.json` *(nuevo, `28,666 bytes`)*
- **Dominio, ViewModel, UI y Excel:**
  - `app/src/main/java/com/example/domain/JapaneseStoreRules.kt` *(nuevo)*
  - `app/src/main/java/com/example/domain/WishlistLinkImporter.kt`
  - `app/src/main/java/com/example/domain/WishlistExcelExporter.kt`
  - `app/src/main/java/com/example/viewmodel/MainViewModel.kt`
  - `app/src/main/java/com/example/ui/components/WishlistLinkImportDialog.kt`
  - `app/src/main/java/com/example/ui/screens/WishlistScreen.kt`
- **Fixtures sanitizados y pruebas:**
  - `app/src/test/resources/stores/nin_nin_game.html` *(nuevo)*
  - `app/src/test/resources/stores/nin_nin_game_eur.html` *(nuevo)*
  - `app/src/test/resources/stores/hlj_mxn.html` *(nuevo)*
  - `app/src/test/resources/stores/hlj_jpy.html` *(nuevo)*
  - `app/src/test/resources/stores/hobby_genki.html` *(nuevo)*
  - `app/src/test/resources/stores/yoyaku_now.html` *(nuevo)*
  - `app/src/test/resources/stores/amiami.html` *(nuevo)*
  - `app/src/test/resources/stores/hobby_search.html` *(nuevo)*
  - `app/src/test/java/com/example/PhaseTiendasJpy639Test.kt` *(nuevo, 9 pruebas)*
  - `app/src/test/java/com/example/PhaseImportarEnlaces638Test.kt` *(actualizado)*
  - `app/src/test/java/com/example/PhaseRonda629Ronda4Test.kt` *(actualizado)*
  - `app/src/test/java/com/example/PhaseRonda634TiendasAutocompleteTest.kt` *(actualizado)*

### 25.4 Verificación acotada y compilación (`v6.2.19`)

- **Comando ejecutado (corrida acotada de las 4 clases):**
  `./gradlew testDebugUnitTest --tests "*PhaseTiendasJpy639Test*" --tests "*PhaseImportarEnlaces638Test*" --tests "*PhaseRonda629Ronda4Test*" --tests "*PhaseRonda634TiendasAutocompleteTest*" --console=plain`

```text
Reusing configuration cache.
> Task :app:generateDebugAssets UP-TO-DATE
> Task :app:preBuild UP-TO-DATE
> Task :app:preDebugBuild UP-TO-DATE
> Task :app:preDebugUnitTestBuild UP-TO-DATE
> Task :app:generateDebugBuildConfig UP-TO-DATE
> Task :app:generateDebugResources UP-TO-DATE
> Task :app:javaPreCompileDebug UP-TO-DATE
> Task :app:packageDebugResources UP-TO-DATE
> Task :app:mapDebugSourceSetPaths UP-TO-DATE
> Task :app:checkDebugAarMetadata UP-TO-DATE
> Task :app:mergeDebugResources UP-TO-DATE
> Task :app:createDebugCompatibleScreenManifests UP-TO-DATE
> Task :app:extractDeepLinksDebug UP-TO-DATE
> Task :app:javaPreCompileDebugUnitTest UP-TO-DATE
> Task :app:processDebugNavigationResources UP-TO-DATE
> Task :app:mergeDebugAssets UP-TO-DATE
> Task :app:processDebugMainManifest UP-TO-DATE
> Task :app:parseDebugLocalResources UP-TO-DATE
> Task :app:compileDebugNavigationResources UP-TO-DATE
> Task :app:processDebugManifest UP-TO-DATE
> Task :app:generateDebugRFile UP-TO-DATE
> Task :app:processDebugManifestForPackage UP-TO-DATE
> Task :app:processDebugUnitTestManifest UP-TO-DATE
> Task :app:processDebugResources UP-TO-DATE
> Task :app:packageDebugUnitTestForUnitTest UP-TO-DATE
> Task :app:generateDebugUnitTestConfig UP-TO-DATE
> Task :app:kspDebugKotlin
> Task :app:compileDebugKotlin
> Task :app:processDebugJavaRes UP-TO-DATE
> Task :app:compileDebugJavaWithJavac UP-TO-DATE
> Task :app:bundleDebugClassesToCompileJar
> Task :app:bundleDebugClassesToRuntimeJar
> Task :app:kspDebugUnitTestKotlin UP-TO-DATE
> Task :app:compileDebugUnitTestKotlin UP-TO-DATE
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 2m 18s
32 actionable tasks: 5 executed, 27 up-to-date
Configuration cache entry reused.
```

- **Resultados XML (`app/build/test-results/testDebugUnitTest/`): `27` pruebas ejecutadas en `4` suites (`0` fallos, `0` errores, `0` omitidas, `100%` exitosas):**
  - `TEST-com.example.PhaseTiendasJpy639Test.xml`: **`9` tests (`0` fallos, `0` errores, `0` omitidas, `16.243s`)**
  - `TEST-com.example.PhaseImportarEnlaces638Test.xml`: **`11` tests (`0` fallos, `0` errores, `0` omitidas, `2.567s`)**
  - `TEST-com.example.PhaseRonda629Ronda4Test.xml`: **`2` tests (`0` fallos, `0` errores, `0` omitidas, `1.094s`)**
  - `TEST-com.example.PhaseRonda634TiendasAutocompleteTest.xml`: **`5` tests (`0` fallos, `0` errores, `0` omitidas, `1.426s`)**
- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.

### 25.5 Qué debe probar el usuario en el teléfono

> **Recomendación obligatoria previa:** antes de instalar esta actualización (`6.2.19 / BD v11`), realiza un **respaldo manual JSON** desde **Ajustes → Respaldo** para proteger tus registros previos a la migración `10 → 11`.

1. Abrir **Preventas y deseos → Importar desde enlace** y probar URLs reales de las tiendas configuradas (Nin-Nin Game, AmiAmi, Hobby Genki, HLJ, Yoyaku Now, Hobby Search, Mandarake): verificar que todas muestren moneda fija `JPY (fija)` (sin chips `MXN`/`USD`/`EUR`) y conserven el estado de tienda detectado.
2. En **HLJ** (o cualquier tienda JPY que responda en otra moneda sin cambio directo a yenes en HTML estático), confirmar que muestra alerta `"Revisa precio en JPY"`, deja el precio vacío y bloquea **Guardar** hasta capturar manualmente el precio en yenes.
3. Probar la captura de fechas: confirmar que no toma fechas de *"Cancellation Deadline"* ni *"Due date"*, que los meses estimados muestran el badge `"Estimada (...)"`, y que si editas la fecha manualmente desaparece la marca de estimada.
4. Usar los chips de ordenamiento en **Preventas y deseos** (**Por defecto**, **Fecha de salida**, **Fecha de pedido**) y comprobar que las fechas vacías quedan al final al ordenar por lanzamiento.
5. Exportar el Excel de **Preventas y deseos** y verificar en Excel/Sheets: fechas reales ordenables/filtrables, formato `¥#,##0` en yenes, las 2 columnas nuevas (`¿Fecha estimada?` y `Estado en tienda`) y totales separados cuando hay filas en distintas monedas (sin sumar yenes con pesos).

---

## 26. Preventas en tabla tipo historial de órdenes (`v6.2.20` / `code 30`)

> **Base y alcance:** Parte de **`6.2.19` / `versionCode = 29` (BD `v11`)** y sube a **`6.2.20` / `versionCode = 30`** manteniendo intacta la base de datos **`v11`** (sin migración de esquema). No modifica `Entities`, `FlujoControlDatabase`, `WishlistLinkImporter`, `WishlistExcelExporter`, tarjetas, cuentas, movimientos, préstamos ni matemática financiera.

### 26.1 Cambios implementados

1. **Nueva tabla estilo historial de órdenes (`WishlistOrderTable.kt`, `WishlistScreen.kt`):**
   - Reemplazadas las tarjetas previas por una tabla con encabezado fijo (`stickyHeader`) y desplazamiento horizontal suave sincronizado (`horizontalScroll(tableHorizontalScrollState)`) dentro de un `BoxWithConstraints` responsivo (`computeWishlistTableColumnWidths`).
   - Columnas en orden estricto:
     1. **Detalle de la orden:** título completo con salto de línea, badge de estado (`Estado: Pendiente` o `Estado: Comprado`), badges informativos (`Estimada (...)` / `storeStatus`), `Fecha de pre-orden: {preorderDate}` y `Fecha límite de pago: {computePaymentDeadlineDisplay}` (más fila compacta de acciones `48.dp`: abrir enlace, editar, marcar Comprado/Pendiente y eliminar + menú desplegable al tocar la fila).
     2. **Producto:** miniatura cuadrada (`WishlistThumbnail`) con marcador neutro cuando no hay `imageUrl`.
     3. **Precio original:** importe tal como fue guardado en su divisa original (`¥13,013`, `$49.99 USD`, `$1,597.40 MXN`) sin sobrescribir ni recalcular moneda guardada.
     4. **Precio actual (MXN):** conversión visual en tiempo real mediante `onConvertToMxn` (`$1,597.40 MXN`), con subtítulo `"Estimado al tipo actual"`.
     5. **Fecha de pre-orden** *(lanzamiento / ordenamiento)*: muestra `releaseDate` (o `"Por confirmar"`) con indicador `▲▼` interactivo en el encabezado (`wishlist_header_sort_release`).
     6. **Tienda:** nombre de tienda (o `"Sin tienda"`) con indicador `▲▼` interactivo en el encabezado (`wishlist_header_sort_store`).
2. **Regla de fecha límite de pago (solo cálculo de vista, sin BD):**
   - `computePaymentDeadlineDisplay(releaseDate, releaseDateEstimated)` calcula exactamente `releaseDate - 15 días` cuando existe una fecha confirmada (`YYYY-MM-DD`) y `!releaseDateEstimated`.
   - Si `releaseDate` está vacío o `releaseDateEstimated == true`, muestra `"por confirmar"` (`"Fecha límite de pago: por confirmar"`).
3. **Ordenamiento por encabezado (`▲▼`) y persistencia local:**
   - Solo **Fecha** (`RELEASE_ASC` / `RELEASE_DESC`) y **Tienda** (`STORE_ASC` / `STORE_DESC`) son ordenables; máximo 1 criterio activo a la vez (`toggleWishlistDateSort`, `toggleWishlistStoreSort`).
   - En fechas, los registros sin `releaseDate` quedan siempre al final tanto en ascendente como en descendente.
   - En tiendas, la comparación normaliza mayúsculas y acentos (`normalizeStoreSortKey` vía `Normalizer.Form.NFD`) y desempata por `releaseDate` (vacías al final) y título.
   - El estado de ordenamiento se persiste en `SharedPreferences` (`WishlistTableSortPrefs`: `flujocontrol_wishlist_ui_prefs` / `wishlist_table_sort_mode`) para conservarse al salir y volver a entrar a la pantalla.
4. **Funciones previas preservadas intactas:**
   - Filtros **Todos / Pendientes / Comprados**, subpestañas **Preventas / Deseos**, buscador en tiempo real, botón **Añadir preventa/deseo**, importador por enlace, enlaces compartidos, banner de divisas en vivo con actualización manual y exportación a Excel.

### 26.2 Archivos modificados y creados

- `app/build.gradle.kts` (`versionCode = 30`, `versionName = "6.2.20"`, manteniendo intactos `namespace`, `applicationId` y `signingConfigs`).
- `app/src/main/java/com/example/ui/screens/WishlistOrderTable.kt` *(nuevo)*: tabla estilo historial de órdenes, encabezado interactivo `▲▼`, filas responsivas de 6 columnas, cálculo de fecha límite `-15 días`, ordenamiento puro y `WishlistTableSortPrefs`.
- `app/src/main/java/com/example/ui/screens/WishlistScreen.kt`: integración de la tabla en `LazyColumn` con `stickyHeader` y `horizontalScroll` sincronizado, conservando filtros, búsqueda, acciones, divisas, importador y Excel.
- `app/src/test/java/com/example/PhasePreventasTabla639Test.kt` *(nuevo, 4 pruebas Robolectric + Compose UI)*: fecha límite `-15 días` / `por confirmar`, ordenamiento por fecha con vacías al final y persistencia al reingresar, ordenamiento por tienda sin distinción de acentos/mayúsculas con desempate por fecha, preservación del precio original + conversión visual MXN + filtros/acciones y verificación de `6.2.20`.

### 26.3 Verificación acotada y compilación (`v6.2.20`)

- **Comando ejecutado (solo la suite de esta ronda):**
  `./gradlew testDebugUnitTest --tests "*PhasePreventasTabla639Test*" --console=plain`

```text
Reusing configuration cache.
> Task :app:generateDebugAssets UP-TO-DATE
> Task :app:preBuild UP-TO-DATE
> Task :app:preDebugBuild UP-TO-DATE
> Task :app:preDebugUnitTestBuild UP-TO-DATE
> Task :app:generateDebugBuildConfig UP-TO-DATE
> Task :app:generateDebugResources UP-TO-DATE
> Task :app:javaPreCompileDebug UP-TO-DATE
> Task :app:packageDebugResources UP-TO-DATE
> Task :app:mapDebugSourceSetPaths UP-TO-DATE
> Task :app:kspDebugKotlin UP-TO-DATE
> Task :app:createDebugCompatibleScreenManifests UP-TO-DATE
> Task :app:extractDeepLinksDebug UP-TO-DATE
> Task :app:checkDebugAarMetadata UP-TO-DATE
> Task :app:mergeDebugResources UP-TO-DATE
> Task :app:processDebugMainManifest UP-TO-DATE
> Task :app:javaPreCompileDebugUnitTest UP-TO-DATE
> Task :app:processDebugManifest UP-TO-DATE
> Task :app:mergeDebugAssets UP-TO-DATE
> Task :app:processDebugManifestForPackage UP-TO-DATE
> Task :app:processDebugNavigationResources UP-TO-DATE
> Task :app:processDebugUnitTestManifest UP-TO-DATE
> Task :app:compileDebugNavigationResources UP-TO-DATE
> Task :app:parseDebugLocalResources UP-TO-DATE
> Task :app:generateDebugRFile UP-TO-DATE
> Task :app:compileDebugKotlin UP-TO-DATE
> Task :app:processDebugResources UP-TO-DATE
> Task :app:packageDebugUnitTestForUnitTest UP-TO-DATE
> Task :app:generateDebugUnitTestConfig UP-TO-DATE
> Task :app:processDebugJavaRes UP-TO-DATE
> Task :app:compileDebugJavaWithJavac UP-TO-DATE
> Task :app:bundleDebugClassesToCompileJar UP-TO-DATE
> Task :app:bundleDebugClassesToRuntimeJar UP-TO-DATE
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
w: file:///app/applet/app/src/test/java/com/example/PhaseRonda629Ronda4Test.kt:111:68 'val fontIndexAsInt: Int' is deprecated. Deprecated in Java.
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 59s
32 actionable tasks: 3 executed, 29 up-to-date
Configuration cache entry reused.
```

- **Resultados XML (`app/build/test-results/testDebugUnitTest/TEST-com.example.PhasePreventasTabla639Test.xml`):** **`4` pruebas ejecutadas (`0` fallos, `0` errores, `0` omitidas, `15.437s`)**:
  - `test1_paymentDeadline_isFifteenDaysBeforeRelease_andPorConfirmarWhenEmptyOrEstimated`: PASSED (`0.546s`)
  - `test2_sortByReleaseDate_ascAndDesc_keepsBlankDatesLast_andPersistsAcrossScreenReentry`: PASSED (`0.642s`)
  - `test3_sortByStore_caseAndAccentInsensitive_tieBreaksByReleaseDate`: PASSED (`13.352s`)
  - `test4_originalPricePreserved_mxnIsVisualOnly_actionsFiltersAndVersion6220`: PASSED (`0.458s`)
- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.

### 26.4 Qué debe probar el usuario en el teléfono

1. Entrar a **Preventas y deseos** y verificar que la lista ahora se muestra en **tabla** con las 6 columnas en orden (`Detalle de la orden`, `Producto`, `Precio original`, `Precio actual (MXN)`, `Fecha de pre-orden`, `Tienda`), con el encabezado fijo arriba al desplazarse verticalmente y scroll horizontal sincronizado al deslizar hacia los lados.
2. Revisar filas con **fecha de salida exacta** (ej. `2027-04-30`) y confirmar que muestran `Fecha límite de pago: 2027-04-15` (`-15 días`), mientras que las que tienen fecha estimada (`May-2027` / `Estimada`) o sin fecha muestran `Fecha límite de pago: por confirmar`.
3. Tocar las flechas `▲▼` en el encabezado de **Fecha** y de **Tienda** para alternar ascendente/descendente; confirmar que las fechas vacías siempre quedan hasta abajo, que tiendas como `"amiami"` y `"AmiAmi"` se agrupan juntas desempatando por fecha, y que al salir de la pestaña y volver a entrar se conserva el orden seleccionado.
4. Verificar que los precios en **JPY** conservan su valor original (ej. `¥13,013`) en *Precio original* y muestran su equivalente actualizado en *Precio actual (MXN)* al tocar **Actualizar** tasas.
5. Probar los filtros **Todos / Pendientes / Comprados**, el buscador, abrir enlace, marcar **Comprado/Pendiente**, editar/borrar una fila, añadir una nueva preventa y exportar a Excel.

---

## 27. Zoom de tabla y caché de imágenes en Preventas (`v6.2.21` / `code 31`)

> **Base y alcance:** Parte de **`6.2.20` / `versionCode = 30` (BD `v11`)** y sube a **`6.2.21` / `versionCode = 31`** manteniendo intacta la base de datos **`v11`** (sin migración ni cambios en datos, `WishlistLinkImporter`, `WishlistExcelExporter`, tarjetas ni matemática financiera).

### 27.1 Cambios implementados

1. **Parte A — Zoom proporcional de la tabla (`WishlistOrderTable.kt`, `WishlistScreen.kt`):**
   - Agregado botón de lupa con porcentaje visible sobre la tabla junto a los filtros (`wishlist_zoom_toggle_button`) y barra flotante `WishlistZoomFloatingBar` con botones **−**, porcentaje actual, **+**, deslizador en pasos de `5%` y **Restablecer** (`100%`).
   - Rango estricto **`10%` a `130%`** en pasos de **`5%`** (`clampWishlistZoomPercent`, `stepWishlistZoomOut`, `stepWishlistZoomIn`).
   - El zoom escala de manera proporcional todas las columnas, tipografía, interlineados, miniaturas, botones de acción y bordes de la tabla (`computeWishlistTableColumnWidths(availableWidth, zoomPercent)`, `zoomScale = zoomPercent / 100f`), conservando encabezado fijo, flechas de orden, filtros, acciones y `"Añadir preventa"`.
   - La barra flotante se cierra al volver a tocar la lupa o tocando fuera de ella (`wishlist_zoom_dismiss_overlay`).
   - Nivel de zoom guardado en preferencia local `SharedPreferences` (`WishlistTableZoomPrefs`: `flujocontrol_wishlist_ui_prefs` / `wishlist_table_zoom_percent`), fuera de la BD, conservándose al salir, volver y cerrar la app.
2. **Parte B — Caché de imágenes en memoria y disco (`WishlistThumbnailCache.kt`, `WishlistLinkImportDialog.kt`, `WishlistScreen.kt`):**
   - Implementado caché de dos niveles sin duplicar librerías sobre el cargador propio existente: memoria L1 (`LruCache<String, ImageBitmap>(64)`) + disco L2 en almacenamiento interno (`cacheDir/wishlist_thumbnails/`), fuera de la BD y de los respaldos JSON.
   - Sin conexión, las miniaturas ya cacheadas se sirven desde el caché; si nunca se descargaron y no hay red (`!isNetworkAvailable`), muestra el marcador neutro sin errores ni reintentos en bucle.
   - No re-descarga al desplazar la tabla, cambiar zoom, ordenar, filtrar ni reabrir la pantalla; si cambia la `imageUrl` al editar un registro, se invalida únicamente la URL anterior no compartida (`invalidateUrl`), conservando intactas el resto de miniaturas en caché.
   - Reducción automática a tamaño de miniatura (`MAX_THUMB_PX = 256px`, JPEG/PNG comprimido) antes de guardar en disco, límite máximo de **`300 MB`** (`MAX_DISK_CACHE_BYTES`) con limpieza **LRU** y expiración automática cada **`120` días naturales** (`MAX_AGE_MILLIS`).
   - Peticiones con `User-Agent` normal de la app (`FlujoControlPro/6.2.21`), deduplicación de descargas simultáneas por URL y límite de concurrencia (`Semaphore(3)`) sin ráfagas.
   - Agregado botón de ajustes de pantalla junto a la lupa (`wishlist_screen_settings_button` → `WishlistScreenSettingsDialog`) mostrando el espacio ocupado en disco y el botón **"Borrar caché de imágenes"** (`clear_wishlist_image_cache_button`).

### 27.2 Archivos modificados y creados

- `app/build.gradle.kts` (`versionCode = 31`, `versionName = "6.2.21"`, manteniendo intactos `namespace`, `applicationId` y `signingConfigs`).
- `app/src/main/java/com/example/domain/WishlistThumbnailCache.kt` *(nuevo)*: caché L1+L2 en memoria y disco, reducción a miniatura, control de red/modo avión sin reintentos en bucle, semáforo de concurrencia, limpieza LRU de 300 MB / 120 días e invalidación selectiva/total.
- `app/src/main/java/com/example/ui/components/WishlistLinkImportDialog.kt`: `WishlistThumbnail` conectado a `WishlistThumbnailCache` con lectura síncrona de memoria L1 y radio proporcional al zoom.
- `app/src/main/java/com/example/ui/screens/WishlistOrderTable.kt`: `WishlistTableZoomPrefs`, escalado proporcional de columnas/celdas/fuentes/miniaturas/acciones, `WishlistZoomFloatingBar` y `WishlistScreenSettingsDialog`.
- `app/src/main/java/com/example/ui/screens/WishlistScreen.kt`: botón de lupa y ajustes junto a filtros, overlay de cierre al tocar fuera, persistencia de zoom e invalidación selectiva de `imageUrl` al editar.
- `app/src/test/java/com/example/PhasePreventasZoomCache640Test.kt` *(nuevo, 4 pruebas Robolectric + Compose UI)*: pasos `+/−` de 5% en rango `10%-130%` y `Restablecer = 100%`, persistencia al reabrir pantalla, servido offline desde caché + marcador sin red + limpieza 120 días/LRU + diálogo `"Borrar caché de imágenes"`, e invalidación selectiva al cambiar `imageUrl` + versión `6.2.21`.

### 27.3 Verificación acotada y compilación (`v6.2.21`)

- **Comando ejecutado (solo la suite solicitada):**
  `./gradlew testDebugUnitTest --tests "*PhasePreventasZoomCache640Test*" --console=plain`

```text
Reusing configuration cache.
> Task :app:generateDebugAssets UP-TO-DATE
> Task :app:preBuild UP-TO-DATE
> Task :app:preDebugBuild UP-TO-DATE
> Task :app:preDebugUnitTestBuild UP-TO-DATE
> Task :app:generateDebugBuildConfig UP-TO-DATE
> Task :app:generateDebugResources UP-TO-DATE
> Task :app:javaPreCompileDebug UP-TO-DATE
> Task :app:packageDebugResources UP-TO-DATE
> Task :app:mapDebugSourceSetPaths UP-TO-DATE
> Task :app:checkDebugAarMetadata UP-TO-DATE
> Task :app:mergeDebugResources UP-TO-DATE
> Task :app:extractDeepLinksDebug UP-TO-DATE
> Task :app:createDebugCompatibleScreenManifests UP-TO-DATE
> Task :app:javaPreCompileDebugUnitTest UP-TO-DATE
> Task :app:processDebugMainManifest UP-TO-DATE
> Task :app:mergeDebugAssets UP-TO-DATE
> Task :app:processDebugNavigationResources UP-TO-DATE
> Task :app:processDebugManifest UP-TO-DATE
> Task :app:parseDebugLocalResources UP-TO-DATE
> Task :app:compileDebugNavigationResources UP-TO-DATE
> Task :app:processDebugManifestForPackage UP-TO-DATE
> Task :app:generateDebugRFile UP-TO-DATE
> Task :app:processDebugUnitTestManifest UP-TO-DATE
> Task :app:processDebugResources UP-TO-DATE
> Task :app:packageDebugUnitTestForUnitTest UP-TO-DATE
> Task :app:generateDebugUnitTestConfig UP-TO-DATE
> Task :app:kspDebugKotlin
> Task :app:compileDebugKotlin
> Task :app:processDebugJavaRes UP-TO-DATE
> Task :app:compileDebugJavaWithJavac UP-TO-DATE
> Task :app:bundleDebugClassesToCompileJar UP-TO-DATE
> Task :app:bundleDebugClassesToRuntimeJar UP-TO-DATE
> Task :app:kspDebugUnitTestKotlin UP-TO-DATE
> Task :app:compileDebugUnitTestKotlin UP-TO-DATE
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 2m 46s
32 actionable tasks: 7 executed, 25 up-to-date
Configuration cache entry reused.
```

- **Resultados XML (`app/build/test-results/testDebugUnitTest/TEST-com.example.PhasePreventasZoomCache640Test.xml`):** **`4` pruebas ejecutadas (`0` fallos, `0` errores, `0` omitidas, `17.238s`)**:
  - `test1_zoomPlusMinusStepsBy5_bounds10To130_reset100_andScalesTable`: PASSED (`2.394s`)
  - `test2_savedZoomPersistsAcrossScreenReentry`: PASSED (`13.072s`)
  - `test3_cachedImageServesOffline_uncachedOfflineShowsPlaceholder_andMaintenanceRules`: PASSED (`0.732s`)
  - `test4_changingImageUrlInvalidatesOnlyThatImage_keepsRestCached_andVersion6221`: PASSED (`0.468s`)
- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.

### 27.4 Qué debe probar el usuario en el teléfono

1. Entrar a **Preventas y deseos** y tocar el botón de **lupa** junto a los filtros: confirmar que abre la barra flotante con **−**, porcentaje, **+**, deslizador y **Restablecer**.
2. Probar reducir el zoom (ej. `70%` o `50%`) y ampliarlo hasta `130%`: verificar que columnas, texto, imágenes y filas escalan juntos sin desacomodarse ni cortar textos, que **Restablecer** vuelve a `100%`, que tocar fuera o en la lupa cierra la barra, y que el nivel elegido se conserva al salir y reabrir la app.
3. Con conexión cargada la tabla una vez, activar **Modo avión**: volver a entrar a **Preventas y deseos**, ordenar, filtrar y cambiar zoom comprobando que las imágenes ya vistas se muestran sin internet y que una imagen nueva sin caché muestra marcador neutro sin errores.
4. Tocar el ícono de **ajustes** junto a la lupa, verificar el tamaño ocupado en disco y pulsar **"Borrar caché de imágenes"** para comprobar que libera espacio y vuelve a `0 KB`.

---

## 28. Importador con reglas reales por tienda desde MHT (`v6.2.22` / `code 32`)

> **Base y alcance:** Parte de **`6.2.21` / `versionCode = 31` (BD `v11`)** y sube a **`6.2.22` / `versionCode = 32`**, conservando **`CURRENT_VERSION = 11` sin migración de base de datos** (`releaseDateEstimated`, `releaseOriginalLabel`, `storeStatus` y `imageUrl` ya existían en `WishlistEntity`). Intactos tarjetas, cuentas, saldos, movimientos, tabla de preventas, zoom, caché de imágenes y matemática financiera.

### 28.1 Cambios implementados

1. **Reglas reales por tienda basadas en estructuras MHT (`JapaneseStoreRules.kt`, `WishlistLinkImporter.kt`):**
   - **6 tiendas japonesas con precio JPY verificado en MHT:**
     - `1999.co.jp` (*Hobby Search*): `h1.c-product-detail__info-title`, `.c-product-detail__info-price-element`, `#masterBody_salesDate`, manejo de `After Feb(Dec. 7, 2026 Pre-order start.)`, ignorando `.c-product-detail__info-price-usd`, `.c-slider` y puntos.
     - `nin-nin-game.com`: `h1.product-short-desc-title`, `.preorder_date_box .status-box-date`, metas/JSON-LD, ignorando `Pay Later Due date`, `Order Stop` y `.related-products`.
     - `hlj.com`: `#buynow_item_price` / `.product-info p.price`, selección estricta de imagen de producto (`/productimages/`, `/productthumbs/`, evitando logos y `.recently-viewed`), limpieza de `| HLJ.com` en `<title>` y soporte para `<Mes> Release`.
     - `amiami.com`: `h2.item-detail__section-title`, `.item-detail__price_selling-price`, `.item-detail__delivery` para estado y fecha, ignorando `.item-detail__price_discount-price`, `.item-detail__price_discount-save`, `.item-detail__currency` y `.item-detail__point`.
     - `hobby-genki.com`: `.product-availability-date` con orden `MM/DD/YYYY`, ignorando `product:pretax_price:*` y `Due date`.
     - `yoyakunow.com`: `.product-price .current-price`, `.font-es-preorden`, `#product-availability` (*Estado de la Reserva*), eliminando tablas `"Tasa de conversión estimada"`.
     - Regla de prioridad en `extractStoreSpecificTitle`: utiliza únicamente selectores específicos de cada tienda antes del título `JSON-LD` para no pisar datos estructurados cuando solo existe un `<h1>` genérico.
     - Soporte de coma opcional tras mes abreviado/completo en `parseReleaseDate` (`"Late Jul, 2027"`, `"Jul., 2027"`).
   - **2 tiendas nuevas en MXN:**
     - `amazon.com.mx` (*Amazon MX*): parser dedicado (`parseAmazonMxProduct`) con `#productTitle`, `#corePrice_feature_div .a-price:not([data-a-strike=true]) .a-offscreen`, `#landingImage`, normalización de `/dp/<ASIN>` y `/gp/product/<ASIN>` para detectar duplicados, ignorando precios tachados, carruseles, fechas `"Entrega gratis"`/`"llega el"` y nodos personales (`#nav-global-location-slot`, `#nav-link-accountList`), extrayendo fecha solo en preventas (`#preorder-availability-message`).
     - `aliexpress.com` (*AliExpress*): parser dedicado (`parseAliExpressProduct`) con `[class*=price-default--current--]`, ignorando `[class*=price-default--original--]`, fecha vacía, detección de rangos/variantes con `NEEDS_REVIEW`, y manejo de muros de inicio de sesión o bloqueo HTTP 403/429 como borrador `NEEDS_REVIEW` editable (invitando a usar `"Abrir tienda"`).
   - **Regla estricta JPY intacta:** En las tiendas japonesas nunca se convierte USD/MXN/EUR a yenes; si la tienda no devuelve JPY, limpia el precio, marca `NEEDS_REVIEW` con moneda `JPY` y habilita `"Abrir tienda"`.

2. **Cookies persistentes de moneda por dominio (`JapaneseStoreRules.kt`, `MainViewModel.kt`):**
   - Implementados `DomainCurrencyCookieStorage`, `SharedPrefsDomainCurrencyCookieStorage` (`flujocontrol_store_currency_cookies`) y `PersistentDomainCurrencyCookieJar`.
   - Allowlist estricta (`StoreParserRules.isAllowedCurrencyCookie`): únicamente guarda cookies explícitas de preferencia de moneda (`id_currency`, `currency`, `currency_code`, `selected_currency`, `hlj_currency`, `amiami_currency`, `*_currency`, etc.) y rechaza sesiones, tokens, auth, carritos y rastreo (`PHPSESSID`, `session`, `token`, `auth`, `jwt`, `prestashop-*`, `user`, `login`, `track`).
   - Se persiste fuera de Room y jamás se exporta en respaldos JSON ni se muestra en UI o logs.

3. **WebView integrado seguro y claridad de fechas (`WishlistStoreWebViewDialog.kt`, `WishlistLinkImportDialog.kt`, `WishlistScreen.kt`, `MainActivity.kt`):**
   - Agregado `StoreWebViewPolicy` con normalización HTTPS y restricción estricta al mismo dominio registrable HTTPS (`isSameRegistrableDomainHttps`), bloqueando `http://`, `file://`, `javascript:`, dominios de terceros e IPs privadas/localhost.
   - Nuevo componente `WishlistStoreWebViewDialog`: sin `addJavascriptInterface`, `allowFileAccess = false`, `allowContentAccess = false`, `mixedContentMode = MIXED_CONTENT_NEVER_ALLOW`, `setSupportMultipleWindows(false)`, cookies de terceros desactivadas, aviso visible `"Solo fija la moneda o la variante; no inicies sesión ni pagues aquí"` y botón `"Usar esta página"` (`applyWebViewHtmlToDraft`) que re-parsea el HTML con las mismas reglas de tienda sin guardar nada automáticamente hasta que el usuario pulse `"Guardar N"`.
   - Botón `"Abrir tienda"` visible en borradores `NEEDS_REVIEW` y `FAILED` con URL HTTPS válida.
   - Aclarado en Paso A y tarjetas del importador: `"Fecha de pre-orden (tu registro, hoy por defecto)"`, distinta de la fecha de apertura de tienda y de la fecha de lanzamiento (`releaseDate`), y `storeStatus` separado de `WishlistEntity.status`.

### 28.2 Tiendas verificadas con fixtures MHT sanitizados (`app/src/test/resources/stores/mht_*.html`)

| Tienda | Dominio | Moneda | Fixture MHT | Estado |
| :--- | :--- | :--- | :--- | :--- |
| **Hobby Search** | `1999.co.jp` | JPY | `mht_hobby_search.html` | Verificada |
| **Nin-Nin Game** | `nin-nin-game.com` | JPY | `mht_nin_nin_game.html` | Verificada |
| **HLJ** | `hlj.com` | JPY | `mht_hlj.html` | Verificada |
| **AmiAmi** | `amiami.com` | JPY | `mht_amiami.html` | Verificada |
| **Hobby Genki** | `hobby-genki.com` | JPY | `mht_hobby_genki.html` | Verificada |
| **Yoyaku Now** | `yoyakunow.com` | JPY | `mht_yoyaku_now.html` | Verificada |
| **Amazon MX** | `amazon.com.mx` | MXN | `mht_amazon_mx.html` | Verificada |
| **AliExpress** | `aliexpress.com` | MXN | `mht_aliexpress.html` | Verificada |
| *Mandarake* | `mandarake.co.jp` | JPY | Fixture sintético 6.2.19 | Sin MHT nueva (se conserva parser JPY) |

### 28.3 Archivos modificados y creados

- `app/build.gradle.kts` (`versionCode = 32`, `versionName = "6.2.22"`).
- `app/src/main/java/com/example/domain/JapaneseStoreRules.kt`: reglas `amazon.com.mx` / `aliexpress.com`, `DomainCurrencyCookieStorage`, `SharedPrefsDomainCurrencyCookieStorage`, `PersistentDomainCurrencyCookieJar`, `isAllowedCurrencyCookie` y `StoreWebViewPolicy`.
- `app/src/main/java/com/example/domain/WishlistLinkImporter.kt`: selectores MHT para las 8 tiendas, parsers `parseAmazonMxProduct` y `parseAliExpressProduct`, `applyWebViewHtmlToDraft`, `normalizeWishlistUrl` ASIN para Amazon MX, ajuste de `extractStoreSpecificTitle` y coma opcional en `parseReleaseDate`.
- `app/src/main/java/com/example/ui/components/WishlistStoreWebViewDialog.kt` *(nuevo)*: WebView endurecido por dominio con aviso de seguridad y botón `"Usar esta página"`.
- `app/src/main/java/com/example/viewmodel/MainViewModel.kt`: `activeWebViewDraftId`, `PersistentDomainCurrencyCookieJar`, `openWishlistDraftWebView`, `closeWishlistDraftWebView` y `applyWebViewPageToDraft`.
- `app/src/main/java/com/example/ui/components/WishlistLinkImportDialog.kt`: etiquetas aclaradas de `"Fecha de pre-orden"`, botón `"Abrir tienda"` en `NEEDS_REVIEW`/`FAILED` e integración con `WishlistStoreWebViewDialog`.
- `app/src/main/java/com/example/ui/screens/WishlistScreen.kt` y `app/src/main/java/com/example/MainActivity.kt`: conexión de callbacks retrocompatibles de WebView y cookies.
- `app/src/test/resources/stores/mht_*.html` *(8 fixtures MHT sanitizados sin scripts, cookies ni datos personales)*: `mht_hobby_search.html`, `mht_nin_nin_game.html`, `mht_hlj.html`, `mht_amiami.html`, `mht_hobby_genki.html`, `mht_yoyaku_now.html`, `mht_amazon_mx.html`, `mht_aliexpress.html`.
- `app/src/test/java/com/example/PhaseImportadorMht622Test.kt` *(nuevo, 11 pruebas)*.
- `app/src/test/java/com/example/PhaseImportarEnlaces638Test.kt`: actualización de aserciones de versión/esquema (`6.2.*`, `versionCode >= 29`, esquema `11.json`).

### 28.4 Verificación acotada y compilación (`v6.2.22`)

- **Comando ejecutado (solo las 2 clases indicadas):**
  `./gradlew testDebugUnitTest --tests "*PhaseImportadorMht622Test*" --tests "*PhaseImportarEnlaces638Test*" --console=plain`

```text
Reusing configuration cache.
> Task :app:generateDebugAssets UP-TO-DATE
> Task :app:preBuild UP-TO-DATE
> Task :app:preDebugBuild UP-TO-DATE
> Task :app:generateDebugBuildConfig UP-TO-DATE
> Task :app:generateDebugResources UP-TO-DATE
> Task :app:javaPreCompileDebug UP-TO-DATE
> Task :app:packageDebugResources UP-TO-DATE
> Task :app:mapDebugSourceSetPaths UP-TO-DATE
> Task :app:checkDebugAarMetadata UP-TO-DATE
> Task :app:mergeDebugResources UP-TO-DATE
> Task :app:createDebugCompatibleScreenManifests UP-TO-DATE
> Task :app:preDebugUnitTestBuild UP-TO-DATE
> Task :app:extractDeepLinksDebug UP-TO-DATE
> Task :app:javaPreCompileDebugUnitTest UP-TO-DATE
> Task :app:processDebugNavigationResources UP-TO-DATE
> Task :app:mergeDebugAssets UP-TO-DATE
> Task :app:processDebugMainManifest UP-TO-DATE
> Task :app:processDebugManifest UP-TO-DATE
> Task :app:compileDebugNavigationResources UP-TO-DATE
> Task :app:parseDebugLocalResources UP-TO-DATE
> Task :app:processDebugManifestForPackage UP-TO-DATE
> Task :app:generateDebugRFile UP-TO-DATE
> Task :app:processDebugUnitTestManifest UP-TO-DATE
> Task :app:processDebugResources UP-TO-DATE
> Task :app:packageDebugUnitTestForUnitTest UP-TO-DATE
> Task :app:generateDebugUnitTestConfig UP-TO-DATE
> Task :app:kspDebugKotlin
> Task :app:compileDebugKotlin
> Task :app:processDebugJavaRes UP-TO-DATE
> Task :app:compileDebugJavaWithJavac UP-TO-DATE
> Task :app:bundleDebugClassesToRuntimeJar
> Task :app:bundleDebugClassesToCompileJar
> Task :app:kspDebugUnitTestKotlin
> Task :app:compileDebugUnitTestKotlin
> Task :app:compileDebugUnitTestJavaWithJavac NO-SOURCE
> Task :app:processDebugUnitTestJavaRes UP-TO-DATE
> Task :app:testDebugUnitTest

BUILD SUCCESSFUL in 3m 2s
32 actionable tasks: 7 executed, 25 up-to-date
Configuration cache entry reused.
```

- **Resultados XML:**
  - `TEST-com.example.PhaseImportadorMht622Test.xml`: **`11` pruebas ejecutadas (`0` fallos, `0` errores, `0` omitidas, `17.52s`)**:
    - `t01_sixJapaneseMhtFixtures_extractExactJpyAndIgnoreTrapNoise`: PASSED (`0.374s`)
    - `t02_japaneseStoreNonJpyResponse_clearsPriceNeverConvertsAndShowsOpenStoreButton`: PASSED (`0.811s`)
    - `t03_persistentDomainCurrencyCookieJar_persistsAcrossInstancesRejectsSessionAndNotInBackup`: PASSED (`0.092s`)
    - `t04_amazonMxMht_extractsMxnIgnoresStruckDeliveryPersonalAndNormalizesDuplicates`: PASSED (`0.143s`)
    - `t05_aliExpressMht_extractsCurrentPriceVariantsReviewAndHandlesLoginOrBlock`: PASSED (`0.098s`)
    - `t06_unknownStoreGeneralParser_worksNormallyAndThroughWebViewUpdate`: PASSED (`0.136s`)
    - `t07_webViewDomainWhitelist_blocksHttpFileJavascriptThirdPartyAndPrivateHosts`: PASSED (`0.14s`)
    - `t08_inAppWebViewFlow_updatesPreviewSavesCurrencyCookieNeverAutoSavesAndRespectsJpyRule`: PASSED (`4.59s`)
    - `t09_preorderDateDefaultsTodayDistinctFromReleaseDateAndStoreStatusSeparateFromUserStatus`: PASSED (`0.359s`)
    - `t10_offlineFallback_keepsDraftEditableWithoutCrashAndShowsOpenStore`: PASSED (`10.061s`)
    - `t11_versionBumpedAndDbRemainsV11WithoutMigration`: PASSED (`0.099s`)
  - `TEST-com.example.PhaseImportarEnlaces638Test.xml`: **`11` pruebas ejecutadas (`0` fallos, `0` errores, `0` omitidas, `12.392s`)**: todas en `PASSED`.
- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.

### 28.5 Qué debe probar el usuario en el teléfono

1. Exportar primero un **respaldo JSON manual** en **Ajustes → Respaldo** antes de instalar/probar la nueva versión (aunque la BD sigue en `v11` sin migración).
2. En **Preventas y deseos → Importar desde enlace**, pegar enlaces reales de las 6 tiendas japonesas (`1999.co.jp`, `nin-nin-game.com`, `hlj.com`, `amiami.com`, `hobby-genki.com`, `yoyakunow.com`), `amazon.com.mx`, `es.aliexpress.com` y 1 tienda desconocida.
3. Si alguna tienda japonesa responde en USD/MXN o AliExpress pide validar navegador, tocar **"Abrir tienda"**, comprobar el aviso de seguridad, fijar la moneda a **JPY** (o variante) y tocar **"Usar esta página"**; verificar que la vista previa actualiza el precio sin guardar nada hasta pulsar **"Guardar N"**.
4. Importar un **segundo enlace** de la misma tienda en otro lote (o tras cerrar y reabrir la app) y confirmar que la cookie de moneda guardada recuerda la moneda en JPY.
5. Revisar que **"Fecha de pre-orden (tu registro, hoy por defecto)"** aparece con la fecha de hoy y no sobrescribe ni se confunde con **"Fecha de lanzamiento"**.








---

## 29. Corrección WebView de tienda: vista escritorio + botón JPY (`6.2.23`, `versionCode 33`)

- **Base:** `6.2.22 / versionCode 32` (`BD v11`) → **`6.2.23 / versionCode 33`**, Room **`CURRENT_VERSION = 11` sin migración de esquema**.
- **Alcance respetado:** Solo se corrigió el WebView integrado de tiendas y su preferencia por dominio; intactos parsers de `WishlistLinkImporter`, tabla `WishlistOrderTable`, zoom, `WishlistThumbnailCache`, exportación Excel/JSON, tarjetas, cuentas, saldos y matemática financiera. Sin nuevas dependencias Gradle.

### 29.1 Cambios realizados por archivo

1. **`app/build.gradle.kts`**
   - Subida a `versionCode = 33`, `versionName = "6.2.23"`.
2. **`app/src/main/java/com/example/domain/JapaneseStoreRules.kt`**
   - Nuevos tipos `StoreWebViewMode` (`DESKTOP`, `MOBILE`), `JpySwitchActionResult`, `WebViewPageProbeResult` y preferencia por dominio `StoreWebViewViewModePrefs` (`InMemoryStoreWebViewViewModePrefs` y `SharedPrefsStoreWebViewViewModePrefs`).
   - En `StoreWebViewPolicy`:
     - `resolveDefaultViewMode`: abre en **`DESKTOP`** por defecto en las 7 tiendas japonesas (`forceJpy == true`) y en otras tiendas no-Amazon/no-AliExpress con moneda distinta de `JPY`, y en **`MOBILE`** en `amazon.com.mx`, `aliexpress.com` y demás casos; respeta siempre la preferencia guardada del usuario por dominio registrable.
     - `DESKTOP_USER_AGENT` (Chrome escritorio sin token Mobile/Android) + `computeDesktopInitialScalePercent(viewportWidthPx, 1280)` con pellizco/zoom habilitado (`builtInZoomControls = true`, `displayZoomControls = false`).
     - `BUILD_JPY_SWITCH_CLICK_SCRIPT` y `FIND_HLJ_JPY_OPTION_SCRIPT`: orden estricto (1) PrestaShop (`#setCurrency` / `#setCurrency_mobile` / `SubmitCurrency` sin re-clicar si ya tiene `li.selected`), (2) HLJ (`.switcher-currency__button` + reintento hasta 3 veces en 2 s), (3) selector genérico solo dentro de `[id*="currency"]` / `[class*="currency"]` para texto exacto `JPY` / `Japanese Yen` / `¥`, excluyendo siempre enlaces de carrito, compra, checkout, registro o inicio de sesión.
     - `BUILD_PAGE_STATUS_PROBE_SCRIPT` y `parsePageProbeResult`: verifica título/precio en DOM y devuelve chip nativo (`"Detectado: ¥18,018 JPY"` o aviso si sigue en USD/MXN sin convertir divisas).
3. **`app/src/main/java/com/example/ui/components/WishlistStoreWebViewDialog.kt`**
   - Pantalla completa real en teléfonos (`maxWidth < 840.dp`, sin márgenes externos ni redondeo; `statusBarsPadding()` + `navigationBarsPadding()`), manteniendo ancho acotado en tablet (`max = 960.dp`).
   - Encabezado compacto con candado HTTPS, dominio, recargar (`48.dp`) y cerrar (`48.dp`); aviso de seguridad de 1 línea; selector **`Escritorio` / `Móvil`** persistido por dominio y botón nativo **`¥ JPY`** con sondeo hasta 5 s para mostrar el chip detectado.
   - Botón Atrás (`BackHandler`) navega `webView.goBack()` mientras exista historial y solo cierra el diálogo cuando ya no hay historial.
   - Barra de progreso mientras carga; `"Usar esta página"` habilitado en cuanto hay título/precio en DOM o tras **8 s** con aviso `"La página tardó en cargar; revisa que se vea el precio"`.
   - `CookieManager.getInstance().flush()` en `onPageFinished` y antes de leer cookies en `"Usar esta página"`.
   - Manejo explícito de `onReceivedError` (`isForMainFrame == true`) y `onReceivedSslError` (`handler?.cancel()` obligatorio) mostrando mensaje y botón **"Reintentar"** sin cerrar ni perder el borrador.
4. **`MainViewModel.kt`, `WishlistLinkImportDialog.kt`, `WishlistScreen.kt`, `MainActivity.kt`**
   - Resolución y guardado por dominio de `StoreWebViewMode` (`resolveWebViewModeForDraft` / `saveWebViewModeForUrl`) conectados al diálogo sin alterar compatibilidad hacia atrás ni guardado automático.
5. **Pruebas (`PhaseWebViewTienda623Test.kt` y `PhaseImportadorMht622Test.kt`)**
   - Nueva suite `PhaseWebViewTienda623Test` (`7` pruebas unitarias + Compose Robolectric) y ajuste menor en `PhaseImportadorMht622Test.t11` para validar `versionCode >= 32` y `BD v11`.

### 29.2 Verificación acotada y compilación

- **Comando ejecutado:**
  ```text
  ./gradlew testDebugUnitTest --tests "*PhaseWebViewTienda623Test*" --tests "*PhaseImportadorMht622Test*" --tests "*PhaseImportarEnlaces638Test*" --console=plain
  ```
- **Salida real:** `BUILD SUCCESSFUL in 1m 41s` (`32 actionable tasks: 4 executed, 28 up-to-date`).
- **Resultados XML:**
  - `TEST-com.example.PhaseWebViewTienda623Test.xml`: **`7` pruebas ejecutadas (`0` fallos, `0` errores, `0` omitidas, `2.235s`)**:
    - `t01_defaultViewMode_desktopForJapaneseStoresAndNonJpyOther_mobileForAmazonAliExpress_andPersistsPerDomain`: PASSED (`0.103s`)
    - `t02_desktopScaleCalculation_andDesktopUserAgent_validBounds`: PASSED (`0.128s`)
    - `t03_jpySwitchScripts_preserveStrictOrderAndSafetyExclusions`: PASSED (`0.099s`)
    - `t04_pageProbeResult_formatsJpyChipAndNonJpyWarningWithoutConversion`: PASSED (`0.105s`)
    - `t05_composeUi_webViewDialog_defaultsToDesktopOnNinNin_togglesAndPersistsModePerDomain`: PASSED (`0.855s`)
    - `t06_composeUi_jpySwitchButton_showsDetectedChipAlreadyJpyAndNotFoundNotices`: PASSED (`0.792s`)
    - `t07_versionBumpedTo623Code33AndDbRemainsV11WithoutMigration`: PASSED (`0.144s`)
  - `TEST-com.example.PhaseImportadorMht622Test.xml`: **`11` pruebas ejecutadas (`0` fallos, `0` errores, `0` omitidas, `25.41s`)**: todas en `PASSED`.
  - `TEST-com.example.PhaseImportarEnlaces638Test.xml`: **`11` pruebas ejecutadas (`0` fallos, `0` errores, `0` omitidas, `21.984s`)**: todas en `PASSED`.
- **Total verificación acotada:** **`29` pruebas (`0` fallos, `0` errores)**.
- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.

### 29.3 Qué probar en teléfono (checklist breve)

1. Exportar primero un **respaldo JSON manual** en **Ajustes → Respaldo** antes de instalar/probar.
2. En **Preventas y deseos → Importar desde enlace**, pegar un enlace real de **Nin-Nin Game** que llegue en USD/MXN y tocar **"Abrir tienda"**.
3. Confirmar que el navegador abre a pantalla completa sin capa oscura bloqueando el contenido, en vista **Escritorio** y con **"Cancelar"** / **"Usar esta página"** completos arriba de la barra de navegación.
4. Tocar **`¥ JPY`** en la barra superior del WebView: esperar la detección (chip **`Detectado: ¥... JPY`**), verificar que permite hacer zoom con pellizco o cambiar entre **Escritorio / Móvil**, y tocar **"Usar esta página"** para actualizar la vista previa sin guardar aún.
5. Abrir un **segundo enlace de Nin-Nin Game** para confirmar que la cookie de JPY y el modo de vista elegido por dominio se recuerdan.

---

## 30. Mejora completa del WebView de tienda + traspaso del precio detectado (`6.2.24`, `versionCode 34`)

- **Base:** `6.2.23 / versionCode 33` (`BD v11`) → **`6.2.24 / versionCode 34`**, Room **`CURRENT_VERSION = 11` sin migración de esquema**.
- **Alcance respetado:** Intactos tabla de preventas (`WishlistOrderTable`), zoom, caché de imágenes (`WishlistThumbnailCache`), exportación Excel/JSON, tarjetas, cuentas, saldos, movimientos, préstamos y matemática financiera. Sin nuevas dependencias Gradle ni guardado automático.

### 30.1 Causas reales corregidas y mejoras implementadas

1. **Extracción unificada del chip y `"Usar esta página"` (`JapaneseStoreRules.kt`, `WishlistLinkImporter.kt`, `WishlistStoreWebViewDialog.kt`, `MainViewModel.kt`):**
   - Nuevo contrato `WebViewExtractedSnapshot` alimentado por `BUILD_STRUCTURED_EXTRACT_SCRIPT` y `buildUsePageExtractScript()` (incluye `<head>` + bloque de producto + campos visibles en DOM sin truncarse en páginas largas).
   - **Regla estricta visible > `<meta>`:** si el precio visible en el DOM indica `JPY` (p. ej. `#our_price_display` con `¥6,699`) pero `<meta property="product:price:amount/currency">` sigue en `USD`, el monto y moneda visibles ganan sobre las metas desactualizadas. Nunca se mezcla monto y moneda de fuentes distintas ni se convierte `USD`/`MXN` a `JPY`.
   - **Regla de conflicto en tiendas JPY:** si el precio visible sigue en otra moneda (ej. `USD`) aunque las metas digan `JPY`, se fuerza precio vacío + `NEEDS_REVIEW` + `reviewReason` legible (`"La tienda sigue en USD (...)"` o `"La página se ve en ¥... pero no pude leer el bloque del precio"`), mostrado en la tarjeta editable (`import_draft_review_reason_$index`).
   - En `parseNinNinProduct` y `parseJapaneseStoreProduct`: prioridad al selector visible `#our_price_display`, `.product_layout_top_prices .current-price`, `[itemprop=price]`, `.our_price_display` leyendo `.text()` visible antes que atributos `content` o `<meta>`.
   - En `extractNinNinReleaseDate`: `preOrderRegex` ahora soporta tanto `PRE-ORDER YYYY/MM/DD` como `PRE-ORDER DD/MM/YYYY` (p. ej. `PRE-ORDER 31/08/2027` → `2027-08-31`).
2. **Vista Escritorio real (`width=1280`), Móvil por defecto y capa oscura del menú (`JapaneseStoreRules.kt`, `WishlistStoreWebViewDialog.kt`):**
   - `StoreWebViewPolicy.resolveDefaultViewMode` ahora abre en **`Móvil`** por defecto (cuando el dominio aún no tiene preferencia guardada) y persiste la elección por dominio en `StoreWebViewViewModePrefs`.
   - En **`Escritorio`**, además del User-Agent desktop, `buildViewportOverrideScript` inyecta/actualiza `<meta name="viewport" content="width=1280, initial-scale=...">` y `textZoom = 100` (restaurando el `data-fc-orig-viewport` original al volver a **`Móvil`**), evitando que la tienda siga renderizando en ~390 px CSS con franja blanca derecha. Controles manuales de zoom `−` / `+` disponibles en modo Escritorio.
   - Detección automática de capa oscura / menú hamburguesa abierto (`hasDarkOverlay`) con botón visible **"Cerrar menú de la tienda"** (`BUILD_CLOSE_OVERLAY_SCRIPT`: Escape + clic en botón de cierre/backdrop sin tocar cookies, captcha, login, carrito ni compra). `BackHandler` sigue orden: cerrar overlay → `webView.goBack()` → `onDismiss()`.
3. **Diálogo edge-to-edge sin recorte inferior, controles seguros y diagnóstico (`WishlistStoreWebViewDialog.kt`):**
   - `DialogWindowProvider` configura `WindowCompat.setDecorFitsSystemWindows(win, false)` y `MATCH_PARENT`, con `WindowInsets.safeDrawing` para garantizar que los botones inferiores (`Cancelar`, `Usar esta página`) nunca queden cortados por la barra del sistema.
   - Controles compactos en barra: **Atrás**, **Adelante**, **Recargar**, botón **"Ir al precio"** (`BUILD_SCROLL_TO_PRICE_SCRIPT`), menú **"Más → Olvidar moneda de esta tienda"** (`clearCurrencyCookiesForUrl` + `expireCookiesForStoreDomain` respetando los demás dominios) y cerrar.
   - Bloqueo de descargas (`setDownloadListener`), bloqueo de popups (`setSupportMultipleWindows(false)` / `onCreateWindow`), `CookieManager.flush()` y franja copiable de diagnóstico por fases (`store_webview_phase_diagnostic`).

### 30.2 Archivos modificados y agregados

- `app/build.gradle.kts` (`versionCode = 34`, `versionName = "6.2.24"`)
- `app/src/main/java/com/example/domain/JapaneseStoreRules.kt`
- `app/src/main/java/com/example/domain/WishlistLinkImporter.kt`
- `app/src/main/java/com/example/ui/components/WishlistStoreWebViewDialog.kt`
- `app/src/main/java/com/example/viewmodel/MainViewModel.kt`
- `app/src/main/java/com/example/ui/components/WishlistLinkImportDialog.kt`
- `app/src/main/java/com/example/ui/screens/WishlistScreen.kt`
- `app/src/main/java/com/example/MainActivity.kt`
- `app/src/test/java/com/example/PhaseWebViewTienda624Test.kt` *(nuevo, 7 pruebas)*
- `app/src/test/java/com/example/PhaseWebViewTienda623Test.kt` *(ajustado para alinearse con default `MOBILE` y nuevo formato snapshot)*

### 30.3 Verificación acotada y compilación

- **Comando ejecutado (solo suites acotadas):**
  ```text
  ./gradlew testDebugUnitTest --tests "*PhaseWebViewTienda624Test*" --tests "*PhaseWebViewTienda623Test*" --tests "*PhaseImportadorMht622Test*" --tests "*PhaseImportarEnlaces638Test*" --console=plain
  ```
- **Salida real:** `BUILD SUCCESSFUL in 3m 48s` (`32 actionable tasks: 17 executed, 15 up-to-date`).
- **Resultados XML (`app/build/test-results/testDebugUnitTest/`): `36` pruebas ejecutadas en `4` suites (`0` fallos, `0` errores, `0` omitidas):**
  - `TEST-com.example.PhaseWebViewTienda624Test.xml`: **`7` tests (`0` fallos, `0` errores, `0` omitidas, `1.308s`)**:
    - `t01_ninNin_staleUsdMetaWithVisibleOurPriceJpyAndPreorderDate_resolvesReady6699Jpy20270831`: PASSED (`0.091s`)
    - `t02_ninNin_visibleUsdWithStaleJpyMeta_staysInReviewWithEmptyPriceAndClearReason`: PASSED (`0.097s`)
    - `t03_chipAndDraftUseSameUnifiedExtraction_viaStructuredSnapshot`: PASSED (`0.074s`)
    - `t04_desktopModeForcesWidth1280AndMobileRestoresOriginalViewport`: PASSED (`0.084s`)
    - `t05_composeUi_darkOverlayDetected_showsCloseMenuButton_fullFooterAndPhaseDiagnostics`: PASSED (`0.771s`)
    - `t06_forgetStoreCurrency_clearsOnlyTargetDomainAndPreservesOthers`: PASSED (`0.112s`)
    - `t07_versionBumpedTo624Code34AndDbRemainsV11WithoutMigration`: PASSED (`0.073s`)
  - `TEST-com.example.PhaseWebViewTienda623Test.xml`: **`7` tests (`0` fallos, `0` errores, `0` omitidas, `2.73s`)**: todas en `PASSED`.
  - `TEST-com.example.PhaseImportadorMht622Test.xml`: **`11` tests (`0` fallos, `0` errores, `0` omitidas, `20.544s`)**: todas en `PASSED`.
  - `TEST-com.example.PhaseImportarEnlaces638Test.xml`: **`11` tests (`0` fallos, `0` errores, `0` omitidas, `16.079s`)**: todas en `PASSED`.
- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.

### 30.4 Checklist para probar en teléfono

1. Exportar primero un **respaldo JSON manual** en **Ajustes → Respaldo** antes de instalar/probar.
2. En **Preventas y deseos → Importar desde enlace**, pegar el enlace real de **Nin-Nin Game (Nendoroid 3224)** y tocar **"Abrir tienda"**.
3. Verificar en vista **Móvil** (por defecto): si aparece la capa oscura del menú de la tienda, confirmar que aparece **"Cerrar menú de la tienda"** y la despeja; tocar **`¥ JPY`** y **"Ir al precio"**, esperar el chip **`Detectado: ¥6,699 JPY`** y tocar **"Usar esta página"** (comprobando que el pie completo es visible y sin recortes).
4. Comprobar en la vista previa editable que el borrador llega listo con **`6699`** en **`JPY`** y fecha **`2027-08-31`** (sin quedar vacío en revisión, sin haberse guardado automáticamente).
5. Volver a abrir el navegador de tienda y cambiar a **Escritorio**: confirmar que la página se ajusta a ancho real `1280 px` sin franja blanca derecha ni menú oscuro encima, probar el zoom `−`/`+` y **"Olvidar moneda de esta tienda"** en el menú **Más**.
6. Probar un **segundo enlace de Nin-Nin Game** para confirmar que conserva la moneda JPY y la preferencia de vista del dominio.

---

## 31. Capturar desde el navegador cuando la lectura directa falla (`6.2.25`, `versionCode 35`)

- **Base:** `6.2.24 / versionCode 34` (`BD v11`) → **`6.2.25 / versionCode 35`**, Room **`CURRENT_VERSION = 11` sin migración de esquema**.
- **Alcance respetado:** Intactos tabla de preventas (`WishlistOrderTable`), zoom, caché de imágenes (`WishlistThumbnailCache`), exportación Excel/JSON, tarjetas, cuentas, saldos, movimientos, préstamos y matemática financiera. Sin nuevas dependencias Gradle ni guardado automático.

### 31.1 Cambios realizados y reglas implementadas

1. **Respaldo de captura desde navegador ante fallo directo (`WishlistLinkImporter.kt`, `JapaneseStoreRules.kt`, `WishlistLinkImportDialog.kt`):**
   - Nuevo estado no terminal `ImportDraftStatus.NEEDS_BROWSER_CAPTURE` (`"Capturar desde navegador"`): cualquier enlace HTTPS válido cuya lectura directa falle por timeout, error de conexión, bloqueo HTTP `403`/`429`/`5xx` o HTML ilegible ya **no** queda como `FAILED` definitivo; pasa a `NEEDS_BROWSER_CAPTURE` cuando `allowBrowserCaptureFallback = true`, mantiene visible el motivo técnico de fase y habilita como acción principal el botón **`"Abrir tienda y capturar"`** (`import_draft_open_store_webview_$index`).
   - Enlaces inválidos o inseguros (`http://`, URL malformada, IP local/privada o bloqueados por validación DNS/SSRF mediante `SecurityUrlBlockedException`) permanecen como `FAILED` terminal **sin** mostrar `"Abrir tienda y capturar"`.
   - Contador dedicado **`"Por capturar: N"`** en la vista previa por lotes cuando hay borradores pendientes en `NEEDS_BROWSER_CAPTURE`, además del botón **`"Capturar pendientes en cola (N)"`**.
2. **Captura unificada, reintento automático y campos faltantes (`WishlistStoreWebViewDialog.kt`, `WishlistLinkImporter.kt`, `MainViewModel.kt`):**
   - El botón principal del navegador de tienda pasa a llamarse **`"Capturar datos de esta página"`** (`store_webview_use_page_button`).
   - `applyWebViewHtmlToDraft` reconstruye el borrador limpio desde cero a partir del `WebViewExtractedSnapshot` (`BUILD_STRUCTURED_EXTRACT_SCRIPT` con soporte `innerText || textContent` y `YYYY/MM`), limpia `errorMessage` y valida fecha de lanzamiento cuando el estado detectado en tienda es `PREORDER`.
   - Si tras pulsar `"Capturar datos de esta página"` falta título, precio, moneda o fecha de lanzamiento (en `PREORDER`), el diálogo ejecuta **1 reintento automático de extracción** (`delay(120L)` en proveedor de pruebas / `delay(650L)` en WebView real); si aun así falta algún dato, conserva todos los datos parciales ya capturados y marca el borrador como `NEEDS_REVIEW` indicando exactamente `missingCaptureFields` y `reviewReason`.
3. **Preferencia persistida de respaldo y cola secuencial de captura (`JapaneseStoreRules.kt`, `MainViewModel.kt`, `WishlistLinkImportDialog.kt`, `WishlistStoreWebViewDialog.kt`):**
   - Nueva preferencia `DirectFetchFallbackMode` (`ASK_ME` por defecto = `"Preguntarme"`, `AUTO_BROWSER` = `"Abrir navegador automáticamente"`, `DIRECT_ONLY` = `"Solo lectura directa"`), persistida en `SharedPrefsImportFallbackModePrefs` bajo el selector **`"Si no puede leer la tienda:"`** en el paso de captura de enlaces.
   - Soporte de **cola de captura por lotes** (`pendingBrowserQueueDraftIds`, `nextQueuedDraftPromptId`) con controles **`"Abrir siguiente"`**, **`"Saltar"`** y **`"Cancelar cola"`** tanto en el banner de vista previa como en la barra del WebView, sin perder borradores ya capturados ni guardar nada automáticamente.
4. **Compartición segura de cookies de moneda y diagnóstico por fases (`MainViewModel.kt`, `WishlistStoreWebViewDialog.kt`, `WishlistLinkImporter.kt`, `JapaneseStoreRules.kt`):**
   - Sincronización bidireccional `CookieManager` ↔ `PersistentDomainCurrencyCookieJar` filtrada estrictamente mediante `StoreParserRules.isAllowedCurrencyCookie` (nunca se exportan ni muestran cookies de sesión/token) junto con User-Agent real de Chrome móvil y `Accept-Language`.
   - Cadena de diagnóstico copiable por fases (`StoreWebViewPolicy.buildLivePhaseDiagnostic` y `buildPostCaptureDiagnostic`, p. ej. `Lectura directa falló (Timeout) → WebView ok → Captura: ¥7,608 JPY + 2027-06-30`) sin exponer cookies, tokens ni parámetros query sensibles.

### 31.2 Archivos modificados y agregados

- `app/build.gradle.kts` (`versionCode = 35`, `versionName = "6.2.25"`)
- `app/src/main/java/com/example/domain/JapaneseStoreRules.kt`
- `app/src/main/java/com/example/domain/WishlistLinkImporter.kt`
- `app/src/main/java/com/example/viewmodel/MainViewModel.kt`
- `app/src/main/java/com/example/ui/components/WishlistStoreWebViewDialog.kt`
- `app/src/main/java/com/example/ui/components/WishlistLinkImportDialog.kt`
- `app/src/main/java/com/example/ui/screens/WishlistScreen.kt`
- `app/src/main/java/com/example/MainActivity.kt`
- `app/src/test/java/com/example/PhaseCapturarNavegador625Test.kt` *(nuevo, 7 pruebas)*
- `app/src/test/java/com/example/PhaseImportadorMht622Test.kt` *(ajustado en `t05` y `t10` para transición `NEEDS_BROWSER_CAPTURE` y código `"Timeout"`)*
- `app/src/test/java/com/example/PhaseImportarEnlaces638Test.kt` *(ajustado en `test7` para estado no terminal `NEEDS_BROWSER_CAPTURE`)*
- `app/src/test/java/com/example/PhaseWebViewTienda624Test.kt` *(ajustado en `t07` para validar base `6.2.x` y `versionCode >= 34`)*

### 31.3 Verificación acotada y compilación

- **Comando ejecutado (solo suites acotadas):**
  ```text
  ./gradlew testDebugUnitTest --tests "*PhaseCapturarNavegador625Test*" --tests "*PhaseWebViewTienda624Test*" --tests "*PhaseWebViewTienda623Test*" --tests "*PhaseImportadorMht622Test*" --tests "*PhaseImportarEnlaces638Test*" --console=plain
  ```
- **Salida real:** `BUILD SUCCESSFUL in 1m 26s`.
- **Resultados XML (`app/build/test-results/testDebugUnitTest/`): `43` pruebas ejecutadas en `5` suites (`0` fallos, `0` errores, `0` omitidas):**
  - `TEST-com.example.PhaseCapturarNavegador625Test.xml`: **`7` tests (`0` fallos, `0` errores, `0` omitidas, `21.012s`)**:
    - `t01_directFetchTimeoutAnd403_becomeNeedsBrowserCaptureWithPorCapturarAndPrimaryButton`: PASSED (`14.868s`)
    - `t02_strongBodyBrowserCapture_fillsReady7608Jpy20270630_noAutoSaveAndDiagnosticChain`: PASSED (`0.939s`)
    - `t03_incompleteCaptureMissingDate_retriesOnceAutomatically_thenMarksNeedsReviewPreservingPartialData`: PASSED (`0.715s`)
    - `t04_fallbackModePreferencePersists_andAutoBrowserVsDirectOnlyWorkAsExpected`: PASSED (`1.032s`)
    - `t05_batchCaptureQueue_capturesFirstToReady_offersNextSkipCancelWithoutLosingFirst`: PASSED (`1.949s`)
    - `t06_invalidOrNonHttpsUrls_stayTerminalFailedWithoutCaptureButton_andCookieFilterStaysCurrencyOnly`: PASSED (`0.73s`)
    - `t07_versionBumpedTo625Code35AndDbRemainsV11WithoutMigration`: PASSED (`0.109s`)
  - `TEST-com.example.PhaseWebViewTienda624Test.xml`: **`7` tests (`0` fallos, `0` errores, `0` omitidas, `0.927s`)**: todas en `PASSED`.
  - `TEST-com.example.PhaseWebViewTienda623Test.xml`: **`7` tests (`0` fallos, `0` errores, `0` omitidas, `2.187s`)**: todas en `PASSED`.
  - `TEST-com.example.PhaseImportadorMht622Test.xml`: **`11` tests (`0` fallos, `0` errores, `0` omitidas, `2.554s`)**: todas en `PASSED`.
  - `TEST-com.example.PhaseImportarEnlaces638Test.xml`: **`11` tests (`0` fallos, `0` errores, `0` omitidas, `12.279s`)**: todas en `PASSED`.
- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.

### 31.4 Checklist para probar en teléfono

1. Exportar primero un **respaldo JSON manual** en **Ajustes → Respaldo** antes de compilar/instalar (y confirmar que la rama/commit local está sincronizada antes de generar el APK).
2. En **Preventas y deseos → Importar desde enlace**, pegar enlaces reales de **Nin-Nin Game** (por ejemplo *Strong Body 1/12*) que antes terminaban en error de conexión directa: confirmar que ahora muestran estado **"Capturar desde navegador"**, contador **"Por capturar: 1"** y botón principal **"Abrir tienda y capturar"** (mientras que un enlace inválido o `http://` queda en fallido sin ese botón).
3. Tocar **"Abrir tienda y capturar"**, verificar el chip **`Detectado: ¥7,608 JPY`** y la fecha **`2027-06-30`**, pulsar **"Capturar datos de esta página"** y comprobar que el borrador editable queda listo sin haberse guardado automáticamente hasta confirmar **"Guardar N"**.
4. Pegar 2–3 enlaces juntos para probar la **cola de captura** (**"Capturar pendientes en cola"**, **"Abrir siguiente"**, **"Saltar"**, **"Cancelar cola"**) y verificar que alternar el selector **"Si no puede leer la tienda:"** entre **"Preguntarme"**, **"Abrir navegador automáticamente"** y **"Solo lectura directa"** se conserva al cerrar y reabrir el diálogo.
5. Verificar la franja de diagnóstico por fases (`Lectura directa falló (...) → WebView ok → Captura: ...`) comprobando que se puede copiar sin exponer cookies ni tokens.

---

## 32. Autocaptura al detectar + botones alcanzables + llenar todo el formulario (`6.2.26`, `versionCode 36`)

- **Base:** `6.2.25 / versionCode 35` (`BD v11`) → **`6.2.26 / versionCode 36`**, Room **`CURRENT_VERSION = 11` sin migración de esquema**.
- **Alcance respetado:** Intactos tabla de preventas (`WishlistOrderTable`), zoom, caché de imágenes (`WishlistThumbnailCache`), exportación Excel/JSON, tarjetas, cuentas, saldos, movimientos, préstamos y matemática financiera. Sin nuevas dependencias Gradle ni guardado automático en BD.

### 32.1 Cambios realizados y reglas implementadas

1. **Autocaptura al detectar datos completos estables (`JapaneseStoreRules.kt`, `WishlistStoreWebViewDialog.kt`, `MainViewModel.kt`, `WishlistLinkImportDialog.kt`):**
   - Nueva preferencia persistida **`"Capturar automáticamente al detectar"`** (`isAutoCaptureOnDetectEnabled` / `saveAutoCaptureOnDetectEnabled` en `SharedPrefsImportFallbackModePrefs`, activada por defecto en `true`), mostrada junto a `"Si no puede leer la tienda:"`.
   - Agregados `StoreWebViewPolicy.isProbeCompleteForAutoCapture` y `StoreWebViewPolicy.autoCaptureSignature`: exigen título + precio numérico `> 0` + moneda válida; en tiendas japonesas con moneda fija a yenes (`isJpyLockedStore = true`), nunca dispara si la divisa detectada no es `JPY` (permanece en el navegador con el botón `¥ JPY` visible). Si falta la fecha de lanzamiento, **sí** autocaptura y deja únicamente la fecha pendiente en revisión (`reviewDate = true`).
   - En `WishlistStoreWebViewDialog`, al detectar 2 lecturas consecutivas idénticas y estables (`autoCaptureStabilityDelayMs = 500L`), muestra durante **`2 segundos`** el aviso **`"Datos detectados, capturando…"`** con botón **`"Cancelar"`** (`store_webview_autocapture_cancel_button`); si no se cancela, captura automáticamente los datos completos y regresa al formulario ya llenado (sin auto-guardar en Room). Cancelar aplica únicamente al `draftId` en curso sin desactivar los siguientes enlaces, y el botón manual **`"Capturar datos de esta página"`** permanece disponible como respaldo.
   - Mejorado `BUILD_STRUCTURED_EXTRACT_SCRIPT` para priorizar selectores no vacíos de título, ampliar selectores de imagen principal (`#bigpic`, `#image-block img`, `.product-cover img`, `img.js-qv-product-cover`, `.images-container img`, `img[itemprop="image"]`, `og:image`, `og:image:secure_url`) y detectar `(?:Release|Available)\s*Date`.
2. **Ventanas y controles alcanzables sin recortes ni desbordes (`WishlistStoreWebViewDialog.kt`, `WishlistLinkImportDialog.kt`):**
   - Ambos diálogos (`WishlistStoreWebViewDialog` y `WishlistLinkImportDialog`) migraron a `Scaffold` (`store_webview_scaffold` / `link_import_dialog_scaffold`) con `topBar`, contenido central con `weight(1f)` / desplazamiento vertical y `bottomBar` fija (`store_webview_bottom_bar` / `link_import_bottom_bar`), respetando `WindowInsets.safeDrawing` y `SOFT_INPUT_ADJUST_RESIZE` para que las barras del sistema o el teclado jamás corten los botones inferiores.
   - Los botones de pie de ambos diálogos (`Cancelar` / `Capturar datos de esta página`, `Cerrar` / `Guardar N`) cumplen altura mínima `>= 52.dp`.
   - En la barra superior del navegador de tienda, el antiguo `Row` con `horizontalScroll` oculto se reemplazó por un `FlowRow` (`store_webview_controls_flow`) que envuelve limpiamente **Móvil**, **Escritorio**, **`¥ JPY`**, **Ir al precio**, **Cerrar menú de la tienda** y zoom sin desbordar en pantallas chicas (`360dp`) ni con texto grande (`fontScale = 1.3f`).
   - El chip de precio detectado (`store_webview_detected_chip`) y la barra de diagnóstico por fases (`store_webview_phase_diagnostic`) van en filas independientes con `maxLines = 2` y elipsis.
3. **Llenado completo del formulario sin sobrescribir ediciones del usuario (`WishlistLinkImporter.kt`, `WishlistLinkImportDialog.kt`):**
   - `ImportedWishlistDraft` registra `userEditedFields` desde los campos editables de `WishlistLinkImportDialog` y añade `lastCaptureSummary`.
   - `applyWebViewHtmlToDraft` conserva cualquier campo no vacío editado manualmente por el usuario y rellena todos los campos vacíos o provenientes de un fallo previo (`title`, `store`, `priceText`, `currency`, `releaseDate` + etiquetas de fecha estimada, `preorderDate` con `FinancialEngine.todayISO()` si estaba vacío, `finalUrl` normalizada, `imageUrl`, `storeStatus` y `notes` con `"Capturado desde navegador; lectura directa falló"` cuando aplica).
   - Limpia `errorMessage`, recalcula `READY` / `NEEDS_REVIEW` (`Listos: N` / `Guardar N`) y genera `lastCaptureSummary` (`"Capturado: título · ¥7,608 JPY · 2027/06/30 · imagen ✓"`) mostrado en la tarjeta.
   - En cola por lote, tras capturar un enlace vuelve al formulario y ofrece **`"Capturar siguiente"`** (`queue_open_next_button`) sin abrir automáticamente el siguiente enlace.

### 32.2 Archivos modificados y agregados

- `app/build.gradle.kts` (`versionCode = 36`, `versionName = "6.2.26"`)
- `app/src/main/java/com/example/domain/JapaneseStoreRules.kt`
- `app/src/main/java/com/example/domain/WishlistLinkImporter.kt`
- `app/src/main/java/com/example/viewmodel/MainViewModel.kt`
- `app/src/main/java/com/example/ui/components/WishlistStoreWebViewDialog.kt`
- `app/src/main/java/com/example/ui/components/WishlistLinkImportDialog.kt`
- `app/src/main/java/com/example/ui/screens/WishlistScreen.kt`
- `app/src/main/java/com/example/MainActivity.kt`
- `app/src/test/java/com/example/PhaseAutocaptura626Test.kt` *(nuevo, 5 pruebas)*
- `app/src/test/java/com/example/PhaseCapturarNavegador625Test.kt` *(ajustado en `t07` para aceptar versión `6.2.x` y `versionCode >= 35`)*

### 32.3 Verificación acotada y compilación

- **Comando ejecutado (solo suites acotadas):**
  ```text
  ./gradlew :app:testDebugUnitTest --tests "com.example.PhaseAutocaptura626Test" --tests "com.example.PhaseCapturarNavegador625Test" --tests "com.example.PhaseImportadorMht622Test" --tests "com.example.PhaseImportarEnlaces638Test" --console=plain
  ```
- **Salida real:** `BUILD SUCCESSFUL in 3m 15s` (`32 actionable tasks: 7 executed, 25 up-to-date`).
- **Resultados XML (`app/build/test-results/testDebugUnitTest/`): `34` pruebas ejecutadas en `4` suites (`0` fallos, `0` errores, `0` omitidas):**
  - `TEST-com.example.PhaseAutocaptura626Test.xml`: **`5` tests (`0` fallos, `0` errores, `0` omitidas, `21.903s`)**:
    - `t01_autoCaptureStableDetection_shows2sCancelBanner_cancelsPerDraftAndCapturesNextWithoutAutoSave`: PASSED (`1.671s`)
    - `t02_autoCaptureWithoutReleaseDate_capturesAnywayAndLeavesOnlyDateInReview`: PASSED (`1.065s`)
    - `t03_nonJpyCurrencyOnJapaneseStore_neverAutoCapturesAndKeepsYenButtonVisible`: PASSED (`1.194s`)
    - `t04_capturePreservesUserEditedFieldsAndFillsAllEmptyFieldsWithSummary`: PASSED (`16.255s`)
    - `t05_compactPhoneLargeFontLayout_allButtonsAndControlsReachableNoOverflow_batchNextAndVersion`: PASSED (`1.187s`)
  - `TEST-com.example.PhaseCapturarNavegador625Test.xml`: **`7` tests (`0` fallos, `0` errores, `0` omitidas, `4.407s`)**: todas en `PASSED`.
  - `TEST-com.example.PhaseImportadorMht622Test.xml`: **`11` tests (`0` fallos, `0` errores, `0` omitidas, `2.472s`)**: todas en `PASSED`.
  - `TEST-com.example.PhaseImportarEnlaces638Test.xml`: **`11` tests (`0` fallos, `0` errores, `0` omitidas, `12.358s`)**: todas en `PASSED`.
- **Compilación (`compile_applet`):** verificada tras el último cambio.

### 32.4 Checklist para probar en teléfono

1. Exportar primero un **respaldo JSON manual** en **Ajustes → Respaldo** y confirmar que el código local está sincronizado antes de compilar/instalar.
2. En **Preventas y deseos → Importar desde enlace**, comprobar que aparece activado **"Capturar automáticamente al detectar"** y pegar el enlace real de **Nin-Nin Game (Strong Body 1/12)** y pulsar **"Abrir tienda y capturar"**.
3. Observar el aviso **"Datos detectados, capturando…"** durante `2 s` y probar dos flujos: (a) dejar completar los `2 s` para comprobar que captura automáticamente, cierra el navegador, muestra el resumen **`"Capturado: Strong Body 1/12 · ¥7,608 JPY · 2027/06/30 · imagen ✓"`**, deja **`Listos: 1` / `Guardar 1`** y **no guarda automáticamente**; (b) tocar **"Cancelar"** en el aviso de `2 s` para comprobar que se queda en el navegador en ese enlace y deja activo el siguiente.
4. En **pantalla angosta / texto grande del sistema**, revisar que todos los chips de la barra superior del navegador envuelven sin cortarse horizontalmente y que los botones inferiores (**Cancelar** / **Capturar datos de esta página** y **Cerrar** / **Guardar 1**) se ven completos por encima de la barra de navegación.
5. Probar un enlace japonés en **USD/MXN** para verificar que **no** autocaptura y mantiene visible el botón **`¥ JPY`** hasta cambiar a yenes; y probar un lote de 2 enlaces verificando que después del primero vuelve al formulario con **`"Capturar siguiente"`**.

---

## 33. Ronda 6.2.27 (`versionCode = 37` / BD `v11`) — Lectura directa, botones fuera de la barra de navegación y Logdebug completo

- **Base verificada → destino:** `6.2.26 / versionCode = 36` → **`6.2.27 / versionCode = 37`**. Room **`CURRENT_VERSION = 11` sin migración de BD** y sin nuevas dependencias Gradle. Intactos tabla de preventas, zoom, caché de miniaturas, exportación Excel/JSON, tarjetas, cuentas, saldos, movimientos, préstamos y matemática financiera.

### 33.1 Cambios aplicados por bloque

1. **Lectura directa más resistente, diagnósticos exactos y respaldo automático por defecto (`WishlistLinkImporter.kt`, `JapaneseStoreRules.kt`):**
   - **Causa raíz corregida:** `verifyRemoteUrlSafeWithDns()` atrapaba `UnknownHostException` y devolvía `false`, haciendo que `fetchHtmlSafely()` lanzara `SecurityUrlBlockedException` (no reintentable, bloqueando el respaldo en navegador y sin escribir nada en Logdebug). Se separó `resolveAndVerifyPublicDns()` para diferenciar `DnsResolutionException` (fallo de DNS transitorio/real) de un bloqueo de seguridad por IP privada/loopback.
   - **Reintentos seguros y timeouts separados:** Hasta **2 reintentos** ante fallos transitorios (DNS, conexión, timeout, TLS) con timeouts separados (`connect = 12 s`, `read = 20 s`, `write = 15 s`, `call = 35 s`; en reintento sube a `retryOnConnectionFailure(true)` y `15 s / 25 s / 15 s / 45 s` reutilizando el `CookieJar` de preferencias de moneda por dominio), sin reintentar nunca respuestas terminales HTTP `403/404` ni repetir lookup DNS duplicado cuando `finalUrl == targetUrl`.
   - **Causas visibles claras (sin mensajes falsos como `"página detenida"`):** Mensajes y códigos diferenciados para DNS, conexión rechazada, tiempo de espera agotado, error TLS/SSL, HTTP `403/429/503`, captcha/protección de tienda, respuesta no HTML (sin información legible) y bloqueo DNS de seguridad.
   - **Respaldo automático por defecto (`AUTO_BROWSER`):** `InMemoryImportFallbackModePrefs` y `SharedPrefsImportFallbackModePrefs` usan `ImportFallbackMode.AUTO_BROWSER` por defecto cuando la autocaptura está activa y no hay preferencia explícita guardada, respetando siempre cualquier elección manual (`ASK_ME` o `DIRECT_ONLY`).

2. **Botones de pie estrictamente por encima de la barra de navegación del sistema (`DialogSafeInsets.kt`, `MainActivity.kt`, `WishlistLinkImportDialog.kt`, `WishlistStoreWebViewDialog.kt`):**
   - **Causa raíz corregida:** Con `targetSdk = 36` (Android 15/16 edge-to-edge obligatorio), las ventanas `Dialog` a pantalla completa pueden recibir `WindowInsets.safeDrawing` en `0` en ciertos OEM mientras la ventana raíz de `MainActivity` sí reporta los insets reales de barra de estado, barra de navegación (3 botones o gestos) e IME.
   - **Solución centralizada:** Nuevo `DialogSafeInsets.kt` (`LocalDialogSafeSystemInsets` provisto desde `MainActivity` + `rememberDialogSafePadding()`) que toma el máximo por borde entre `MainActivity`, `ViewCompat.getRootWindowInsets(dialogView)`, `ViewCompat.getRootWindowInsets(activity.window.decorView)` y `WindowInsets.safeDrawing` (sin doble relleno).
   - **Layout a pantalla completa en teléfonos compactos:** Tanto `WishlistLinkImportDialog` (pasos A y B) como `WishlistStoreWebViewDialog` usan `fillMaxSize()` con `RoundedCornerShape(0.dp)` en pantallas compactas (eliminando `fillMaxHeight(0.96f)` centrado que empujaba el pie bajo la barra del sistema) y aplican `rememberDialogSafePadding()` a `topBar`, contenido y `bottomBar`, garantizando todos los botones de pie (`>= 52.dp`) completamente visibles y tocables por encima de la barra de navegación y el teclado.

3. **Logdebug completo y respetuoso de la privacidad (`AppLogger.kt`, `MainActivity.kt`, `MainViewModel.kt`, `WishlistLinkImporter.kt`, `WishlistStoreWebViewDialog.kt`, `DataAndSettingsScreens.kt`):**
   - **Sesión y diagnóstico del dispositivo al arranque:** Identificador corto de sesión `[sid=xxxxxx]` en cada línea; telemetría al iniciar (`app`, `device`, `android`, `screen`, `density`, `fontScale`, `navMode`, `locale`, `tz`); detección de cierre inesperado previo (`CrashRecovery`) con persistencia en `installUncaughtExceptionHandler`; y monitor pasivo `ConnectivityManager.NetworkCallback` registrando transporte (`wifi`/`cellular`), VPN, validación y DNS privado (nunca IP ni ubicación).
   - **Trazabilidad completa de importador, navegación y WebView:** Registro por fase y duración en milisegundos de `fetchHtmlSafely`, `fetchAndParseBatch`, `applyWebViewHtmlToDraft`, `MainViewModel` (`navigateTo`, apertura/cierre de diálogos, cambios de modo/autocaptura, inicio/fin de lote) y `WishlistStoreWebViewDialog` (`onPageStarted`/`onPageFinished`, progreso `DEBUG`, `onReceivedError`, `onReceivedSslError`, bloqueos de navegación/popups, `onConsoleMessage` acotado y sanitizado, cuenta regresiva/cancelación de autocaptura y campos detectados).
   - **Sanitización estricta:** `sanitizeUrlForLog` conserva solo dominio y ruta (sin query params ni fragmentos), y `sanitizeMessage` redacta cookies, tokens, encabezados de autorización, contraseñas y montos financieros antes de persistir o exportar. Se actualizó la tarjeta de Logdebug en Ajustes reflejando el alcance y las garantías de privacidad.

### 33.2 Archivos modificados y agregados

- `app/build.gradle.kts` (`versionCode = 37`, `versionName = "6.2.27"`)
- `app/src/main/java/com/example/data/security/AppLogger.kt`
- `app/src/main/java/com/example/ui/components/DialogSafeInsets.kt` *(nuevo)*
- `app/src/main/java/com/example/ui/components/WishlistLinkImportDialog.kt`
- `app/src/main/java/com/example/ui/components/WishlistStoreWebViewDialog.kt`
- `app/src/main/java/com/example/domain/JapaneseStoreRules.kt`
- `app/src/main/java/com/example/domain/WishlistLinkImporter.kt`
- `app/src/main/java/com/example/viewmodel/MainViewModel.kt`
- `app/src/main/java/com/example/MainActivity.kt`
- `app/src/main/java/com/example/ui/screens/DataAndSettingsScreens.kt`
- `app/src/test/java/com/example/PhaseLogdebugNavegacion627Test.kt` *(nuevo, 5 pruebas)*
- `app/src/test/java/com/example/PhaseAutocaptura626Test.kt` *(modo `ASK_ME` explícito en `t01..t04` y verificación de versión `>= 36` en `t05`)*
- `app/src/test/java/com/example/PhaseCapturarNavegador625Test.kt` *(modo `ASK_ME` explícito en `t01..t03`)*
- `app/src/test/java/com/example/PhaseImportadorMht622Test.kt` *(mensaje específico de timeout en `t10`)*

### 33.3 Verificación acotada y compilación

- **Comando ejecutado (solo suites acotadas):**
  ```text
  ./gradlew :app:testDebugUnitTest --tests "com.example.PhaseLogdebugNavegacion627Test" --tests "com.example.PhaseAutocaptura626Test" --tests "com.example.PhaseCapturarNavegador625Test" --tests "com.example.PhaseImportadorMht622Test" --tests "com.example.PhaseImportarEnlaces638Test" --console=plain
  ```
- **Salida real:** `BUILD SUCCESSFUL in 2m 51s` (`32 actionable tasks: 7 executed, 25 up-to-date`).
- **Resultados XML (`app/build/test-results/testDebugUnitTest/`): `39` pruebas ejecutadas en `5` suites (`0` fallos, `0` errores, `0` omitidas):**
  - `TEST-com.example.PhaseLogdebugNavegacion627Test.xml`: **`5` tests (`0` fallos, `0` errores, `0` omitidas, `1.901s`)**:
    - `t01_dnsAndConnectionErrors_retryUpTo2Times_reportExactReasonAndLogSanitizedDetails`: PASSED (`0.115s`)
    - `t02_http403_reportsBlocked403NotNoConnection_zeroConnectionRetriesAndLogsHttp403`: PASSED (`0.119s`)
    - `t03_simulatedNavigationBarInsets_keepFooterButtonsStrictlyAboveNavBarInAllImportDialogs`: PASSED (`0.444s`)
    - `t04_appLogger_recordsSessionDeviceCrashRecoveryNetworkAndSanitizesSensitiveDataAndExports`: PASSED (`0.088s`)
    - `t05_defaultAutoBrowserFlow_strongBodyEndToEnd_respectsExplicitAskMeAndVersion627`: PASSED (`1.124s`)
  - `TEST-com.example.PhaseAutocaptura626Test.xml`: **`5` tests (`0` fallos, `0` errores, `0` omitidas, `3.488s`)**: todas en `PASSED`.
  - `TEST-com.example.PhaseCapturarNavegador625Test.xml`: **`7` tests (`0` fallos, `0` errores, `0` omitidas, `3.284s`)**: todas en `PASSED`.
  - `TEST-com.example.PhaseImportadorMht622Test.xml`: **`11` tests (`0` fallos, `0` errores, `0` omitidas, `16.518s`)**: todas en `PASSED`.
  - `TEST-com.example.PhaseImportarEnlaces638Test.xml`: **`11` tests (`0` fallos, `0` errores, `0` omitidas, `11.931s`)**: todas en `PASSED`.
- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.

### 33.4 Checklist para probar en teléfono

1. Exportar primero un **respaldo JSON manual** en **Ajustes → Respaldo** y confirmar sincronización del repositorio antes de instalar `6.2.27 (37)`.
2. En **Preventas y deseos → Importar desde enlace**, pegar un enlace real de **Nin-Nin Game (Strong Body 1/12)**: verificar si la lectura directa se recupera sola tras reintento o, si la tienda responde `403`/bloqueo, comprobar que muestra el motivo exacto (nunca `"página detenida"`), abre automáticamente el navegador (`AUTO_BROWSER` por defecto), autocaptura en `2 s` y deja **`Listos: 1` / `Guardar 1`** sin guardar automáticamente.
3. Revisar tanto el diálogo de **Importar desde enlace** (pasos A y B) como el **WebView de tienda** con barra de navegación de **3 botones y de gestos**, en vertical, horizontal y con texto grande del sistema: todos los botones inferiores (**Cerrar**, **Guardar 1**, **Cancelar**, **Capturar datos de esta página**) deben quedar completamente visibles y tocables por encima de la barra del teléfono.
4. Ir a **Ajustes → Logdebug**, exportar/compartir el archivo y comprobar que incluye `[sid=...]`, datos de arranque del equipo/red y el rastro completo del intento de lectura directa y WebView, sin URLs con parámetros sensibles, sin cookies/tokens y sin montos personales.

---

## 34. Ronda 6.2.28 (`versionCode = 38` / BD `v11`) — Overlays en Activity (sin `Dialog`) y precio directo en Nin-Nin Game

- **Base verificada → destino:** `6.2.27 / versionCode = 37` (commit `f95c1a0`) → **`6.2.28 / versionCode = 38`**. Room **`CURRENT_VERSION = 11` sin migración de BD** y sin nuevas dependencias Gradle. Intactos captura en navegador, reglas de otras tiendas, tabla de preventas, zoom, caché de miniaturas, exportación Excel/JSON, tarjetas, cuentas, saldos, movimientos, préstamos y matemática financiera.

### 34.1 Cambios aplicados por bloque

1. **Botones de pie por encima de la barra de navegación — Corrección definitiva (Vía A, sin ventana `Dialog`) (`DialogSafeInsets.kt`, `MainActivity.kt`, `WishlistScreen.kt`, `WishlistLinkImportDialog.kt`, `WishlistStoreWebViewDialog.kt`):**
   - **Causa raíz confirmada:** En `6.2.27`, `Dialog` abría una ventana independiente donde el `CompositionLocal` de `MainActivity` no cruzaba y `ViewCompat.getRootWindowInsets()` podía devolver `Insets.NONE`, dejando el pie recortado bajo la barra de navegación de 3 botones.
   - **Eliminado el patrón `Dialog`:** `WishlistLinkImportDialog` y `WishlistStoreWebViewDialog` pasan a ser overlays a pantalla completa (`Box` con `zIndex(100f)` / `zIndex(110f)` y scrim separado con `pointerInput(Unit) { detectTapGestures {} }` para consumir toques de fondo sin fusionar semántica de hijos ni afectar TalkBack) alojados en `AnimatedVisibility` dentro de `MainActivity`, fuera de `ModalNavigationDrawer` y `Scaffold`.
   - **Respaldo obligatorio `navigation_bar_height + 12 dp` (nunca `0`):** Reemplazado `LocalDialogSafeSystemInsets` y el polling de insets por `ImporterSafeInsets` + `rememberActivityImporterSafeInsets()` leyendo directamente `WindowInsets.navigationBars`, `WindowInsets.ime` y `WindowInsets.safeDrawing`. El padding inferior del pie es `measuredBottom + 12.dp` si el inset real es `> 0.dp`, o `readSystemNavigationBarHeightFallbackDp(context) + 12.dp` (`navigation_bar_height`, con piso de `48.dp + 12.dp = 60.dp`) si el teléfono reporta `0.dp`.
   - **Orden de botón Atrás y gestos:** `ModalNavigationDrawer` desactiva gestos mientras el overlay está abierto; `BackHandler` cierra primero `WishlistStoreWebViewDialog` y en el siguiente toque cierra `WishlistLinkImportDialog`.
   - **Trazabilidad en Logdebug (`ImportInsets`):** En cada apertura (`IMPORT_STEP_A`, `IMPORT_STEP_B`, `STORE_WEBVIEW`) se registra `via=A_ACTIVITY_OVERLAY`, `insetSource`, `measuredBottomDp`, `fallbackResDp`, `appliedBottomDp` y `topDp`.

2. **Extracción directa de precio en Nin-Nin Game y diagnóstico privacy-safe (`WishlistLinkImporter.kt`):**
   - **Hallazgo del Logdebug (`sid=0cac30`):** La descarga directa de Chun-Li respondió HTTP 200 (`92,474 B`) sin precio (`fields=[title,store,currency,releaseDate,image]`). Se añadieron `priceSource` (`visible` / `meta` / `jsonld` / `texto` / `ninguna`) y `missingPriceReason` a `ParsedHtmlProduct`.
   - **Selectores y pares sin mezclar fuentes:** `parseNinNinProduct` revisa todos los nodos coincidentes para `#our_price_display`, `.product_layout_top_prices .current-price`, `.current-price-value` y selectores acotados del bloque de producto (soportando separadores de miles con espacio / NBSP `[ \u00A0\u202F]` como `¥6\u00A0188`), lee `product:price:amount`+`currency` y `og:price:amount`+`currency` estrictamente como par completo, y **nunca mezcla** el monto de una fuente con la moneda de otra ni convierte divisas.
   - **Fallback y reintentos preservados:** Si el HTML directo llega en otra moneda (ej. USD), mantiene el precio vacío en revisión con motivo `non_jpy_<CURR>` y respaldo de captura en navegador.
   - **Logdebug (`ImportParse`):** Registra estado inicial, reintento, limpieza por moneda no-JPY y resultado final (`priceSource`, `hasPrice`, `curr`, `status`, `reason`) **sin incluir montos financieros**.

### 34.2 Archivos modificados y agregados

- `app/build.gradle.kts` (`versionCode = 38`, `versionName = "6.2.28"`)
- `app/src/main/java/com/example/ui/components/DialogSafeInsets.kt`
- `app/src/main/java/com/example/ui/components/WishlistLinkImportDialog.kt`
- `app/src/main/java/com/example/ui/components/WishlistStoreWebViewDialog.kt`
- `app/src/main/java/com/example/ui/screens/WishlistScreen.kt`
- `app/src/main/java/com/example/MainActivity.kt`
- `app/src/main/java/com/example/domain/WishlistLinkImporter.kt`
- `app/src/test/java/com/example/PhaseInsetsParser628Test.kt` *(nuevo, 4 pruebas)*
- `app/src/test/java/com/example/PhaseLogdebugNavegacion627Test.kt` *(eliminada referencia a `LocalDialogSafeSystemInsets`, insets explícitos en `t03` y verificación de versión `>= 37` en `t05`)*

### 34.3 Verificación acotada y compilación

- **Nota de depuración durante la verificación:** La primera corrida falló en 12 pruebas UI porque `.clickable` en el `Box` raíz del overlay fusionaba la semántica de todos sus descendientes; se separó el scrim en un `Box` hermano con `pointerInput(Unit) { detectTapGestures {} }`, corrigiendo las 12 pruebas y evitando además problemas con TalkBack.
- **Comando ejecutado (solo suites acotadas):**
  ```text
  ./gradlew :app:testDebugUnitTest --tests "com.example.PhaseInsetsParser628Test" --tests "com.example.PhaseLogdebugNavegacion627Test" --tests "com.example.PhaseAutocaptura626Test" --tests "com.example.PhaseCapturarNavegador625Test" --tests "com.example.PhaseImportadorMht622Test" --tests "com.example.PhaseImportarEnlaces638Test" --console=plain
  ```
- **Salida real:** `BUILD SUCCESSFUL in 2m 49s` (`32 actionable tasks: 7 executed, 25 up-to-date`).
- **Resultados XML (`app/build/test-results/testDebugUnitTest/`): `43` pruebas ejecutadas en `6` suites (`0` fallos, `0` errores, `0` omitidas):**
  - `TEST-com.example.PhaseInsetsParser628Test.xml`: **`4` tests (`0` fallos, `0` errores, `0` omitidas, `0.772s`)**:
    - `t01_simulated48dpBottomInset_keepsLeerEnlacesGuardarAndCapturarBoundsStrictlyAboveInset`: PASSED (`0.273s`)
    - `t02_measuredZeroBottomInset_usesSystemNavigationBarHeightFallbackPlus12dp_neverZero`: PASSED (`0.228s`)
    - `t03_ninNinDirectChunLiJpy_extracts6188FromVisibleAndMetaPair_withoutBrowser_andLogsSource`: PASSED (`0.091s`)
    - `t04_activityOverlayBackOrder_closesWebViewFirstThenImporter_andVersion628`: PASSED (`0.173s`)
  - `TEST-com.example.PhaseLogdebugNavegacion627Test.xml`: **`5` tests (`0` fallos, `0` errores, `0` omitidas, `0.921s`)**:
    - `t01_dnsAndConnectionErrors_retryUpTo2Times_reportExactReasonAndLogSanitizedDetails`: PASSED (`0.123s`)
    - `t02_http403_reportsBlocked403NotNoConnection_zeroConnectionRetriesAndLogsHttp403`: PASSED (`0.082s`)
    - `t03_simulatedNavigationBarInsets_keepFooterButtonsStrictlyAboveNavBarInAllImportDialogs`: PASSED (`0.179s`)
    - `t04_appLogger_recordsSessionDeviceCrashRecoveryNetworkAndSanitizesSensitiveDataAndExports`: PASSED (`0.08s`)
    - `t05_defaultAutoBrowserFlow_strongBodyEndToEnd_respectsExplicitAskMeAndVersion627`: PASSED (`0.45s`)
  - `TEST-com.example.PhaseAutocaptura626Test.xml`: **`5` tests (`0` fallos, `0` errores, `0` omitidas, `17.666s`)**: todas en `PASSED`.
  - `TEST-com.example.PhaseCapturarNavegador625Test.xml`: **`7` tests (`0` fallos, `0` errores, `0` omitidas, `3.309s`)**: todas en `PASSED`.
  - `TEST-com.example.PhaseImportadorMht622Test.xml`: **`11` tests (`0` fallos, `0` errores, `0` omitidas, `2.098s`)**: todas en `PASSED`.
  - `TEST-com.example.PhaseImportarEnlaces638Test.xml`: **`11` tests (`0` fallos, `0` errores, `0` omitidas, `11.707s`)**: todas en `PASSED`.
- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.

### 34.4 Checklist para probar en teléfono (barra de navegación de 3 botones)

1. Exportar primero un **respaldo JSON manual** en **Ajustes → Respaldo** y revisar que el repositorio local esté al día antes de compilar/instalar `6.2.28 (38)`.
2. En **Preventas y deseos → Importar desde enlace** (en vertical con barra de navegación de **3 botones**), pegar el enlace de **Nin-Nin Game (Chun-Li)** y comprobar que los botones inferiores (**Cancelar** / **Leer enlaces**) quedan completamente visibles y tocables por encima de la barra del teléfono.
3. Pulsar **Leer enlaces**: si la tienda responde en JPY, verificar que muestra **`Listos: 1`**, **`¥6,188 JPY`** y fecha sin abrir el navegador; si responde en otra moneda, verificar que cae limpiamente a revisión/navegador sin mezclar divisas.
4. En **Revisar enlaces** (y en el **navegador de tienda** si se abre), confirmar que **Cerrar** / **Guardar 1** y **Cancelar** / **Capturar datos de esta página** quedan por encima de la barra de 3 botones; probar también el botón físico/sistema **Atrás** (debe cerrar primero el navegador y luego el importador).
5. Exportar **Ajustes → Logdebug** y (si es posible) guardar captura del pie visible sobre los 3 botones junto con las líneas `[ImportInsets]` (`via=A_ACTIVITY_OVERLAY`, `appliedBottomDp=...`) y `[ImportParse]` (`priceSource=...`, `reason=...`, sin montos).


---

## 35. Contexto Copilot exportable y Ajustes por apartados (`v6.2.29` / `code 39`, BD `v11` sin migración)

- **Base:** `6.2.28 / versionCode = 38` → **`6.2.29 / versionCode = 39`**.
- **Base de datos:** Room **`CURRENT_VERSION = 11`** sin migración de esquema y sin nuevas dependencias Gradle.
- **Alcance respetado:** No se modificaron saldos, movimientos, tarjetas, importador de preventas ni matemática financiera.

### 35.1 Parte A — Contexto del Copiloto IA siempre fresco, con metadatos y exportable

- **Generación siempre fresca y completa:**
  - `BackupAndAiHelper.buildCopilotContext(...)` incorpora los parámetros opcionales retrocompatibles `wishlist: List<WishlistEntity> = emptyList()`, `generatedDateIso: String = FinancialEngine.todayISO()` e `includeMetadataHeader: Boolean = false`.
  - En modo `ANONYMIZED` se incluye únicamente el conteo (`Preventas/deseos pendientes: N`) sin nombres, tiendas ni títulos. En `FULL` (y `CUSTOM` con obligaciones/preventas habilitadas) se incluye el bloque `Preventas y deseos pendientes (N):` respetando el límite de tokens. En `FREE` se omiten los datos financieros y de preventas.
  - `attachContextMetadataHeader(...)` antepone fecha de generación, modo de contexto y tokens estimados (`~N`).
  - `redactPossibleApiKeys(...)` limpia patrones accidentales (`AIza...`, `sk-ant-...`, `sk-...`) en el contexto resultante; la API key real nunca entra al contexto, portapapeles ni archivo exportado.
  - `MainViewModel` añade `wishlist` y `todayIso` a `AiContextMemoKey` y activa `includeMetadataHeader = true` tanto en `aiContextPreviewFlow` (se recalcula al volver a `SETTINGS` o `AICOPILOT` sin reiniciar la app) como en `buildCurrentAiContext(...)`.
- **Copiar y exportar desde Ajustes → Copiloto IA:**
  - Junto a la vista previa (`settings_ai_context_preview_text`) se agregan **Copiar contexto** (`copy_ai_context_button`, copia exactamente el texto de la vista previa y muestra aviso `"Contexto copiado"`) y **Exportar contexto** (`export_ai_context_button`, usa el selector SAF con nombre sugerido `contexto-copiloto-AAAA-MM-DD.txt` y MIME `text/plain`, con respaldo `ACTION_SEND`).
  - Ambos botones funcionan incluso cuando falta la API key o falla su validación.
  - Ajuste de `contentPadding` compacto y `maxLines = 1` con `TextOverflow.Ellipsis` en ambos botones para evitar saltos de línea incómodos en pantallas de `360 dp`.
  - En `AiCopilotScreen.kt`, el botón Copiar del diálogo de vista previa también muestra el aviso `"Contexto copiado"`.

### 35.2 Parte B — Ajustes reorganizados en 8 apartados de pantalla completa

- Nuevo archivo `app/src/main/java/com/example/ui/screens/SettingsSectionsComponents.kt` con:
  - `enum class SettingsSection` (8 apartados con ícono, descripción breve y resumen dinámico en vivo):
    1. `APPEARANCE` — **Tema y apariencia**
    2. `AI_COPILOT` — **Copiloto IA**
    3. `TOP_BAR` — **Barra superior**
    4. `SECURITY` — **Seguridad y privacidad**
    5. `BACKUP_DATA` — **Respaldo y datos**
    6. `NOTIFICATIONS` — **Notificaciones y recordatorios**
    7. `LOGS` — **Registro y diagnóstico (Log)**
    8. `ABOUT` — **Acerca de** (versión, código de compilación, BD v11, cifrado local y conteos)
  - `SettingsSectionMenuCard`, `SettingsSectionTopBar` (flecha atrás + indicador `"Cambios sin guardar"`), `SettingsUnsavedChangesDialog` (Seguir editando / Descartar / Guardar y salir) y `SettingsAboutSectionContent`.
- `DataAndSettingsScreens.kt`:
  - El hub principal (`settings_hub_list`) conserva la posición de scroll (`hubListState`), mientras cada apartado usa `sectionListState` independiente reiniciado al abrirlo.
  - `BackHandler` intercepta el botón Atrás dentro de un apartado y muestra aviso si hay cambios sin guardar en **Copiloto IA** o **Notificaciones y recordatorios**.
  - Se conservan exactamente las mismas claves de preferencias, valores guardados, interruptores instantáneos y botones de guardado.

### 35.3 Archivos modificados / creados

- `app/build.gradle.kts` (`versionCode = 39`, `versionName = "6.2.29"`)
- `app/src/main/java/com/example/domain/BackupAndAiHelper.kt`
- `app/src/main/java/com/example/viewmodel/MainViewModel.kt`
- `app/src/main/java/com/example/ui/screens/SettingsSectionsComponents.kt` *(nuevo)*
- `app/src/main/java/com/example/ui/screens/DataAndSettingsScreens.kt`
- `app/src/main/java/com/example/ui/screens/AiCopilotScreen.kt` (import `Toast` + aviso `"Contexto copiado"`)
- `app/src/main/java/com/example/MainActivity.kt` (conexión SAF `onExportAiContext` y accesos de respaldo/datos)
- `app/src/test/java/com/example/PhaseAjustesContexto641Test.kt` *(nuevo)*

### 35.4 Verificación acotada y compilación

- **Comando ejecutado (única suite solicitada):**
  ```bash
  ./gradlew testDebugUnitTest --tests "*PhaseAjustesContexto641Test*" --console=plain
  ```
- **Resultado XML (`app/build/test-results/testDebugUnitTest/TEST-com.example.PhaseAjustesContexto641Test.xml`):** **`3` pruebas ejecutadas, `0` fallos, `0` errores, `0` omitidas (`14.859s`)**:
  - `t01_contextUpdatesImmediatelyAfterNewMovementAndIncludesWishlist`: PASSED (`0.826s`)
  - `t02_copyAndExportMatchPreviewExactly_anonymizedHidesNames_andNeverExposesApiKey`: PASSED (`0.381s`)
  - `t03_allEightSettingsSectionsOpenAndReturn_unsavedChangesWarn_savedValuesPreservedAndVersion629`: PASSED (`13.202s`)
- **Compilación (`compile_applet`):** `Build succeeded - the applet is compiled`.

### 35.5 Checklist para probar en teléfono (`6.2.29 / código 39`)

1. Entrar a **Ajustes** y comprobar que aparecen los 8 apartados en orden con su resumen en vivo; desplazarse hacia abajo, abrir un apartado y regresar para confirmar que se conserva el scroll.
2. En **Ajustes → Acerca de**, confirmar versión **`6.2.29 (código 39)`**, **`BD v11`** y conteos reales de cuentas, movimientos y preventas.
3. Registrar un gasto nuevo con un título reconocible y volver a **Ajustes → Copiloto IA** (sin reiniciar la app): confirmar en la vista previa que el movimiento aparece al instante en modo **Completo** (y se oculta en **Anonimizado**), junto con fecha, modo y tokens estimados.
4. Pulsar **Copiar contexto** (comprobar aviso `"Contexto copiado"` y que al pegar coincide exactamente con la vista previa) y **Exportar contexto** (guardar `contexto-copiloto-AAAA-MM-DD.txt` con el selector del sistema); confirmar que ninguna API key aparece en el texto y que ambos funcionan incluso sin clave configurada.
5. Editar el campo de contexto libre en **Copiloto IA** (sin guardar) y pulsar Atrás: confirmar que aparece el diálogo **¿Salir sin guardar?** con las opciones Seguir editando, Descartar y Guardar y salir.
6. Confirmar que los ajustes guardados previos (tema, barra superior, biometría/ocultar montos, respaldo automático, recordatorios y Logdebug) conservan exactamente su valor anterior.


---

## 36. Divisa HKD (dólar de Hong Kong) y banner personalizable (`v6.2.30` / `code 40`, BD `v11` sin migración)

- **Versión (`app/build.gradle.kts:15-16`):** `versionCode = 40`, `versionName = "6.2.30"`.
- **Base de datos:** Room **`CURRENT_VERSION = 11` sin migración** (la moneda ya se almacena como texto; sin cambios en `FlujoControlDatabase.kt`, `FlujoControlDao.kt` ni `app/schemas/`).
- **Alcance respetado:** No se modificaron saldos, movimientos, tarjetas, `FinancialEngine.kt`, `Money.kt` ni las reglas JPY de tiendas japonesas (`StoreParserRules.RULES`, scripts de cambio a JPY ni parsers japoneses).

### 36.1 Cambios implementados

1. **Catálogo de divisas (`Entities.kt`, `FinancialEnums.kt`):**
   - `WishlistCurrency` y `FinancialEnums.SUPPORTED_CURRENCIES` incorporan `"HKD"`.
   - Comentario de `WishlistEntity.currency` actualizado para incluir `HKD`.
2. **Tipos de cambio y preferencias de banner (`ExchangeRateRepository.kt`, `MainViewModel.kt`):**
   - `ExchangeRateRepository` obtiene `HKD` de la misma respuesta `open.er-api.com/v6/latest/USD` (`mxn / hkdPerUsd`, con `safeHkdPerUsd = 7.78` si falta o es inválido) y persiste `rate_hkd_mxn_double`, con valor de respaldo offline **`DEFAULT_HKD_TO_MXN = 2.59`**.
   - Se agregan `DEFAULT_*_TO_MXN`, `PREF_BANNER_VISIBLE_CURRENCIES = "banner_visible_currencies"`, `BANNER_SUPPORTED_CURRENCIES = ["USD", "JPY", "EUR", "HKD"]` y helpers `parseVisibleBannerCurrencies`, `readVisibleBannerCurrencies` y `saveVisibleBannerCurrencies` (por defecto todas visibles).
   - `ExchangeRatesState`, `_exchangeRates`, `convertToMxn`, `refreshExchangeRates`, `fetchCurrencyHistory` y `buildSyntheticSeries` (`seedOffset = 2.4`) soportan `HKD`.
   - `FlujoUiState.visibleBannerCurrencies` conectado reactivamente en `MainViewModel`, con `setBannerCurrencyVisible` y `toggleBannerCurrency` que impiden apagar la última divisa visible (aviso `"Debe quedar al menos una divisa visible en el banner"`).
3. **Banner superior, Ajustes → Barra superior e Historial (`TelemetryStrip.kt`, `MainActivity.kt`, `SettingsSectionsComponents.kt`, `DataAndSettingsScreens.kt`, `CurrencyMarketScreen.kt`):**
   - `CurrencyTickerStrip` muestra **`HK$ $%.2f`** junto a USD, `100¥` y EUR con tipografía/espaciado compacto cuando hay 4 divisas y `horizontalScroll` centrado para evitar recortes. Acepta `visibleCurrencies` y se oculta sin romper la barra si la lista quedara vacía.
   - En **Ajustes → Barra superior** se agregan interruptores por divisa (`USD`, `JPY`, `EUR`, `HKD`) indicando `MXN` como referencia base; la elección se guarda localmente y persiste al reiniciar la app. El resumen dinámico del apartado refleja las divisas activas.
   - `CurrencyMarketScreen` pasa a cuadrícula **2×2** (`USD`, `100 JPY`, `EUR`, `HKD` con par `HKD-MXN` en Google Finance y calculadora en tiempo real) mostrando **siempre las 4 divisas** aunque alguna esté oculta en el banner.
4. **Preventas y deseos, tabla y diálogo de importación (`WishlistScreen.kt`, `WishlistOrderTable.kt`, `WishlistLinkImportDialog.kt`):**
   - Badges de tasas en `WishlistScreen` en cuadrícula 2×2 incluyendo `1 HK$`.
   - Selector manual de moneda (`WishlistFormDialog`) incluye `HKD` (`testTag("wishlist_currency_chip_HKD")`).
   - `formatWishlistOriginalPrice` formatea `HKD` como `HK$1,299.00`; la columna en pesos muestra la conversión visual con la tasa sin alterar el monto ni la moneda guardados.
   - Avisos de moneda ambigua/no soportada en `WishlistLinkImportDialog` actualizados a `"MXN, USD, JPY, EUR o HKD"` (los chips ya se generan desde `WishlistCurrency.entries`).
5. **Importador de enlaces (`WishlistLinkImporter.kt`, `JapaneseStoreRules.kt`):**
   - `normalizeCurrencyCode` reconoce `HKD`, `HK$`, `H.K.$`, `HKD$` y `Hong Kong Dollar` antes de la rama de dólares estadounidenses.
   - `extractPriceFromVisibleText` prioriza `HK$` / `HKD` antes de `$` y guarda un precio ambiguo `$` solo como respaldo para que `"Precio: 1,299 HKD (envío $20)"` devuelva `1299.0 to "HKD"`.
   - `parseGenericProduct` también lee moneda desde `metaPriceRaw` / `[itemprop=price]` y ejecuta respaldo de moneda si la lectura estructurada no trajo divisa.
   - Actualizados regex de rango/ruido en ayudantes generales y `parseAliExpressProduct` (priorizando `HK$`/`HKD` sobre `US$`/`MXN`), y `pickCurrFromText` + escaneo de respaldo en `BUILD_STRUCTURED_EXTRACT_SCRIPT` de `JapaneseStoreRules.kt` **sin tocar ninguna regla ni script JPY japonés**.
6. **Excel, contexto Copiloto, respaldo JSON y widget (`WishlistExcelExporter.kt`, `BackupAndAiHelper.kt`, `FlujoInsightsWidgetProvider.kt`, `flujo_insights_widget.xml`):**
   - `WishlistExcelExporter` aplica formato numérico `"HK$"#,##0.00` en filas y totales de moneda única, conservando las 13 columnas y totales mixtos (`HKD 1,299.00 | JPY 6,800`).
   - `BackupAndAiHelper.buildCopilotContext` formatea registros `HKD` como `HK$1,299.00 HKD`.
   - Respaldo JSON v3 exporta y valida `HKD` vía `WishlistCurrency.isValid`, manteniendo compatibilidad con respaldos anteriores sin `HKD`.
   - El widget de divisas (`FlujoInsightsWidgetProvider`) incluye `HK$ $%.2f` y permite hasta 2 líneas en `flujo_insights_widget.xml`.

### 36.2 Archivos modificados / creados

- `app/build.gradle.kts` (`versionCode = 40`, `versionName = "6.2.30"`)
- `app/src/main/java/com/example/data/local/Entities.kt` (solo comentario)
- `app/src/main/java/com/example/domain/FinancialEnums.kt`
- `app/src/main/java/com/example/domain/ExchangeRateRepository.kt`
- `app/src/main/java/com/example/viewmodel/MainViewModel.kt`
- `app/src/main/java/com/example/ui/components/TelemetryStrip.kt`
- `app/src/main/java/com/example/MainActivity.kt`
- `app/src/main/java/com/example/ui/screens/SettingsSectionsComponents.kt`
- `app/src/main/java/com/example/ui/screens/DataAndSettingsScreens.kt`
- `app/src/main/java/com/example/ui/screens/CurrencyMarketScreen.kt`
- `app/src/main/java/com/example/ui/screens/WishlistScreen.kt`
- `app/src/main/java/com/example/ui/screens/WishlistOrderTable.kt`
- `app/src/main/java/com/example/ui/components/WishlistLinkImportDialog.kt`
- `app/src/main/java/com/example/domain/WishlistLinkImporter.kt`
- `app/src/main/java/com/example/domain/JapaneseStoreRules.kt` (solo `BUILD_STRUCTURED_EXTRACT_SCRIPT`)
- `app/src/main/java/com/example/domain/WishlistExcelExporter.kt`
- `app/src/main/java/com/example/domain/BackupAndAiHelper.kt`
- `app/src/main/java/com/example/widget/FlujoInsightsWidgetProvider.kt`
- `app/src/main/res/layout/flujo_insights_widget.xml`
- `app/src/test/java/com/example/PhaseDivisaHkd642Test.kt` *(nuevo)*

### 36.3 Verificación

- **Suite creada (`PhaseDivisaHkd642Test.kt`):**
  1. `t01_hkdRateOfflineFallback_liveFetch_andMxnConversion`: respaldo offline (`2.59`), refresco JSON en vivo, conversión `HK$ → MXN` y versión `6.2.30 / 40 / BD v11`.
  2. `t02_linkImporter_parsesHkdAsHkdNotUsdOrMxn_andKeepsJapaneseJpyRules`: `HK$1,299`, `HK$1,299.00`, `HKD 1,299`, `1,299 HKD`, `$1,299.00 HKD`, `"Precio: 1,299 HKD (envío $20)"`, `itemprop="price"`, probe WebView y regla JPY (`hlj.com`).
  3. `t03_manualHkdPreorder_showsOriginalHkDollarAndMxnInTable_excelAndCopilotContext`: tabla (`HK$1,299.00` + pesos MXN), chip `HKD` en diálogo manual, Excel `.xlsx` con 13 columnas y totales mixtos, y contexto Copiloto IA.
  4. `t04_jsonBackup_exportsAndRestoresHkd_andLegacyBackupWithoutHkdRestores`: ida y vuelta JSON v3 con `HKD` y restauración de respaldo previo sin `HKD`.
  5. `t05_customizableBannerSettings_hidesCurrencyPersistsAcrossRestart_andHistoryShowsAll`: ocultar `EUR` en Ajustes → Barra superior, persistencia con nuevo `MainViewModel`, bloqueo al intentar apagar la última divisa y presencia de las 4 divisas en `CurrencyMarketScreen`.
- **Resultado al ejecutar en este entorno remoto:**
  ```bash
  ./gradlew testDebugUnitTest --tests "*PhaseDivisaHkd642Test*" --console=plain
  ```
  El comando falló antes de compilar por falta de acceso de red hacia `services.gradle.org` para descargar `gradle-9.3.1-bin.zip`:
  ```text
  java.net.UnknownHostException: services.gradle.org
  ```
  No se modificó `gradle-wrapper.properties` ni se intentó omitir la restricción de red.
- **Validaciones estáticas realizadas:**
  - Auditoría de todos los `$` en el `git diff` (sin interpolaciones ambiguas).
  - Pruebas en Python de las regex de `WishlistLinkImporter.extractPriceFromVisibleText` y `pickCurrFromText` de `JapaneseStoreRules.kt` sobre todos los formatos `HK$`, `HKD`, `¥`, `US$`, `MX$` y `€`.
  - Comprobación de que `Color(0x...)` no fue agregado fuera de `Color.kt`/`FlujoTokens.kt`, y que el diff de `JapaneseStoreRules.kt` solo modifica 2 líneas de `BUILD_STRUCTURED_EXTRACT_SCRIPT`.
  - Revisión de balance de llaves/paréntesis e imports en todos los archivos Kotlin tocados y en `PhaseDivisaHkd642Test.kt`.
- **Pendiente al abrir en AI Studio / entorno con Gradle:** Ejecutar `./gradlew testDebugUnitTest --tests "*PhaseDivisaHkd642Test*" --console=plain` y `compile_applet`.

### 36.4 Checklist manual (`6.2.30 / código 40`)

1. Confirmar en la barra superior que **`HK$`** aparece junto a `USD`, `100¥` y `EUR` con su tipo de cambio a MXN sin cortes ni superposiciones, y que tocar el banner abre el historial con las 4 divisas (`USD`, `100 JPY`, `EUR`, `HKD`).
2. Entrar a **Ajustes → Barra superior**, apagar una divisa (p. ej. `EUR`) y confirmar que desaparece del banner; cerrar y reabrir la app para verificar que la selección se conserva; intentar apagar todas y comprobar que queda al menos una visible; abrir el historial y confirmar que las 4 siguen apareciendo.
3. En **Preventas y deseos**, crear manualmente una preventa en **`HKD`** (ej. `1299.00`) y comprobar que la tabla muestra `HK$1,299.00` como precio original y su equivalente en pesos MXN en la columna actual, sin alterar el monto ni la moneda guardados.
4. En **Importar enlaces**, importar un producto de tienda general con precio en `HK$` (ej. `HK$1,299.00`, `HKD 1,299` o `1,299 HKD`) y verificar que se guarda como **`HKD`** con monto **`1299.00`** (no como USD ni MXN, ni convertido).
5. Probar un enlace de tienda japonesa (ej. HLJ / AmiAmi) y confirmar que sigue detectándose en **`JPY`**.
6. Exportar Excel `.xlsx`, revisar la vista previa del contexto del Copiloto IA (modo Completo) y hacer respaldo/restauración JSON v3 comprobando que el registro en `HKD` conserva moneda y monto.

---

## 37. Panel, gráficas y widgets (`v6.2.31` / `code 41`, BD `v11` sin migración)

### 37.1 Resumen técnico de cambios

1. **Gráficas principales interactivas (§1 — `InteractiveChartModels.kt`, `FinancialEngine.kt`, `DashboardScreen.kt`, `ChartsScreen.kt`):**
   - `FinancialEngine.computeMetrics` expone ahora campos de solo lectura retrocompatibles (`liquidCents`, `debtCents`, `byCatCents`, `byCatCounts` y `MonthBarData.incCents` / `expCents` / `movementCount`) **sin alterar ninguna fórmula ni cálculo financiero**.
   - `InteractiveChartHelper` centraliza el hit-testing geométrico de dona/barras, construcción de detalles y filtros exactos de drilldown.
   - En `DashboardScreen`, tanto la dona **“¿En qué gastas este mes?”** como las barras **“Ingresos vs gastos (6 meses)”** permiten seleccionar un segmento/columna, resaltar lo elegido y atenuar el resto (`alpha = 0.25f/0.28f`), mostrar el panel inline sin tapar la gráfica (`label`, monto exacto con centavos, ingreso/gasto/neto, `%`, conteo y botón `✕` de `48dp`), limpiar al tocar lo mismo o fuera, y limpiar automáticamente al cambiar datos/periodo. Las etiquetas de mes usan `heightIn(min = 48.dp)` y descripciones `semantics`.
   - En `ChartsScreen`, `NativeBarChartCanvas` y `NativeDonutChartWithTable` replican la misma interacción y reutilizan `internal fun DashboardBarStatChip`, manteniendo separada la acción de toque de las tarjetas del ranking (§3).
2. **Cabecera con centavos sin redondear (§2 — `HomePrivacyAndSummaryFormatter.kt`, `MainActivity.kt`):**
   - Se agregan `formatHomeAmountCents` y `buildSummaryPillContent(label, amountCents, hideAmounts)` usando `Money.formatCents2(cents)` directamente desde `Cents` (`Long`), **sin pasar por `Double`**.
   - `NativeTopBar` recibe y usa `liquidCents` y `debtCents` para **“DISPONIBLE HOY”** y **“DEUDAS”**.
   - La fila de píldoras usa `.height(IntrinsicSize.Max)` y `.fillMaxHeight()` para mantener igual alto; `SummaryTopPill` aplica dígitos tabulares (`fontFeatureSettings = "tnum"`), una sola línea sin `"..."` y auto-reducción dinámica (`BoxWithConstraints` + `onTextLayout`) para montos de 6–7 cifras y negativos.
3. **Drilldown del Ranking de Categorías (§3 — `InteractiveChartModels.kt`, `ChartsScreen.kt`, `MainActivity.kt`):**
   - Cada tarjeta en **“Ranking de Categorías de Mayor a Menor”** (y en `NativeCategoryBarsLandscape`) abre `CategoryMovementsDrilldownDialog` (`FlujoSafeModalDialog` con `Column` desplazable, sin `LazyColumn` anidado).
   - `resolveCategoryDrilldownMovements` replica exactamente los filtros de periodo, tipo/flujo, categoría normalizada y cuenta activa, ordena más reciente primero (sin inventar horas) y suma `amountCents` en `Long` para cuadrar al centavo exacto con la tarjeta.
   - Tocar una fila invoca `onEditMovement(mov)` conectado a `MovementFormDialog` en `MainActivity`, conservando la posición de `ChartsScreen` al volver. Respeta `state.hideAmountsOnHome` en total y filas.
4. **Ocultar saldos en los 4 widgets (§4 — `WidgetPreferences.kt`, `WidgetChartBitmapRenderer.kt`, `Flujo*WidgetProvider.kt`, `MainViewModel.kt`):**
   - Se reutiliza la clave exacta `hideAmountsOnHome` en `flujocontrol_native_prefs` mediante `WidgetPreferences.shouldMaskWidgetAmounts(context)`.
   - `MainViewModel.setHideAmountsOnHome` llama de inmediato a `FlujoQuickWidgetProvider.refreshAllWidgets(appContext)`.
   - `Compact`, `Quick`, `Summary` e `Insights` enmascaran saldos, metas, montos en texto libre del asesor (`Regex.replace` con lambda segura para `$` literal) y fallbacks con `$ ••••••`.
   - `WidgetChartBitmapRenderer.renderRecentExpenseBarsBitmap` enmascara el encabezado (`Gastos 7d: $ ••••••`) y dibuja barras neutras uniformes cuando `hideAmounts = true`, sin dibujar montos ni proporciones. Etiquetas, fechas, divisas y botones rápidos siguen visibles; `QuickMovementWidgetActivity` no enmascara lo que el usuario escribe.
5. **Tema de widgets personalizable por partes (§5 — `WidgetPreferences.kt`, `WidgetChartBitmapRenderer.kt`, `flujo_*_widget.xml`, `Flujo*WidgetProvider.kt`, `MainViewModel.kt`, `DataAndSettingsScreens.kt`):**
   - Se conservan `Oscuro AMOLED`, `Claro M3` y `Acento Zafiro`, y se agrega **`Personalizado`** (`WidgetSkin.CUSTOM`) con **11 partes independientes**: fondo principal, superficie/tarjetas internas, texto principal, texto secundario, monto positivo, monto negativo, acento/títulos, fondo de botones, texto e ícono de botones, borde y barras de la gráfica.
   - Los 4 layouts XML (`RelativeLayout`/`FrameLayout` + `ImageView` de fondo/superficie/botón) preservan todos los IDs existentes y dibujan paneles/bordes redondeados mediante `renderRoundedPanelBitmap` (`drawRoundRect`), compatible con `minSdk = 26` sin sobrescribir con rectángulos cuadrados.
   - En **Ajustes → Tema y apariencia → Estilo (Skin) de Widgets**, se agregaron: vista previa en vivo (`WidgetThemeLivePreviewCard`), aviso suave no bloqueante de contraste bajo (`evaluateLowContrastWarnings`), lista de las 11 partes con selector de color (`WidgetPartColorPickerDialog`: espectro de matiz, tonos, paleta rápida y hex `#RRGGBB` validado, reutilizando `FinancialEngine.parseHexColor` sin literales `Color(0x...)`) y botón **Restablecer**.
   - Cambiar a un preset **no borra** los colores personalizados guardados; editar cualquier parte activa `CUSTOM`; cualquier hex inválido guardado cae limpiamente a `DARK` sin tronar.

### 37.2 Archivos modificados / creados

- `app/build.gradle.kts` (`versionCode = 41`, `versionName = "6.2.31"`)
- `app/src/main/java/com/example/domain/FinancialEngine.kt`
- `app/src/main/java/com/example/domain/InteractiveChartModels.kt` *(nuevo)*
- `app/src/main/java/com/example/domain/HomePrivacyAndSummaryFormatter.kt`
- `app/src/main/java/com/example/MainActivity.kt`
- `app/src/main/java/com/example/ui/screens/DashboardScreen.kt`
- `app/src/main/java/com/example/ui/screens/ChartsScreen.kt`
- `app/src/main/java/com/example/ui/screens/DataAndSettingsScreens.kt`
- `app/src/main/java/com/example/viewmodel/MainViewModel.kt`
- `app/src/main/java/com/example/widget/WidgetPreferences.kt`
- `app/src/main/java/com/example/widget/WidgetChartBitmapRenderer.kt`
- `app/src/main/java/com/example/widget/FlujoCompactWidgetProvider.kt`
- `app/src/main/java/com/example/widget/FlujoQuickWidgetProvider.kt`
- `app/src/main/java/com/example/widget/FlujoSummaryWidgetProvider.kt`
- `app/src/main/java/com/example/widget/FlujoInsightsWidgetProvider.kt`
- `app/src/main/res/layout/flujo_compact_widget.xml`
- `app/src/main/res/layout/flujo_quick_widget.xml`
- `app/src/main/res/layout/flujo_summary_widget.xml`
- `app/src/main/res/layout/flujo_insights_widget.xml`
- `app/src/test/java/com/example/PhasePanelWidgets631Test.kt` *(nuevo)*

### 37.3 Verificación, hallazgos y lo no probado

- **Suite creada (`PhasePanelWidgets631Test.kt`):**
  1. `t01_dashboardMainChartsSelection_showsExactCentsCountAndClearsOnPeriodChange`
  2. `t02_topBarHeader_showsExactCentsWithoutDouble_longAmountsNegativeAndHidden`
  3. `t03_categoryRankingDrilldown_matchesCardTotalExactly_respectsPeriodFlowAccountAndMask`
  4. `t04_hideAmountsOnHome_masksAllWidgetsAndChartBitmap_andUnmasksWhenFalse`
  5. `t05_customWidgetTheme_persistsAllParts_invalidHexFallsBackToDark_andPresetPreservesCustom`
- **Comando ejecutado en este entorno remoto:**
  ```bash
  ./gradlew testDebugUnitTest --tests "*PhasePanelWidgets631Test*" --console=plain
  ```
  **No pudo compilar ni ejecutarse** por falta de red hacia `services.gradle.org` al intentar descargar `gradle-9.3.1-bin.zip`:
  ```text
  java.net.UnknownHostException: services.gradle.org
  ```
  No se modificó `gradle-wrapper.properties` ni se intentó eludir la restricción de red.
- **Lo no probado en este entorno:** Ejecución de Robolectric/Compose (`PhasePanelWidgets631Test`), compilación Kotlin/KSP (`compile_applet`), render visual real en launcher Android (esquinas redondeadas y tamaños de texto en `RemoteViews`), y comportamiento tras reiniciar el teléfono.
- **Corrección detectada durante la auditoría estática:** En `WidgetPreferences.maskAmountsInFreeText` se cambió `Regex.replace(text, MASKED_HOME_AMOUNT)` por `Regex.replace(text) { MASKED_HOME_AMOUNT }` para evitar que `$ ` en `"$ ••••••"` dispare `IllegalArgumentException` por referencia de grupo en Java/Android. En `PhasePanelWidgets631Test.kt` se cambió `currentState` a `mutableStateOf` y se aseguraron fechas válidas en `t03` cuando el día del mes es `1`.
- **Auditoría estática realizada (todo OK):**
  - Balance de llaves/paréntesis/corchetes/cadenas en los 15 archivos Kotlin tocados/creados.
  - Parseo XML de los 4 `flujo_*_widget.xml` y cruce de `R.id.*` (cero referencias faltantes: compact `9`, quick `17`, summary `20`, insights `11`).
  - Cero literales `Color(0x` agregados en `DashboardScreen.kt`, `ChartsScreen.kt`, `DataAndSettingsScreens.kt` y `MainActivity.kt`.
  - Cero `LazyColumn` dentro de `FlujoSafeModalDialog` en ambos diálogos nuevos.
  - Verificación de `versionCode = 41`, `versionName = "6.2.31"`, `FlujoControlDatabase.CURRENT_VERSION = 11` sin cambios y prueba regex de `maskAmountsInFreeText`.
- **Nota de compatibilidad con pruebas históricas:** `PhaseRonda626Ronda1Test.kt:482-483` esperaba `money0` (redondeado sin centavos) en `NativeTopBar`, previo al requisito §2 de `v6.2.31`; no se modificó ese archivo histórico.

### 37.4 Checklist manual (`6.2.31 / código 41`)

1. Tocar una barra/mes en **Ingresos vs gastos (6 meses)** y una sección en **¿En qué gastas este mes?** (y también en **Gráficos**): confirmar resaltado + atenuación, montos exactos con centavos, conteo, cierre con `✕` / toque fuera y limpieza al cambiar periodo.
2. Revisar la cabecera (**DISPONIBLE HOY** y **DEUDAS**): centavos exactos sin redondear, una sola línea, tarjetas de igual alto, dígitos tabulares y auto-reducción legible con montos de 6–7 cifras, negativos y ocultos.
3. En **Gráficos → Ranking de Categorías de Mayor a Menor**, tocar **“Alimentación”** (u otra categoría): confirmar que solo lista sus movimientos del mismo periodo/flujo/cuenta, más reciente primero (sin horas), sumando exactamente el total de la tarjeta; tocar una fila para editar y volver conservando la posición.
4. Activar **Ocultar saldos** (ojo en Inicio o switch en Ajustes): confirmar que los **4 widgets** (Compacto, Rápido, Resumen, Insights + mini-gráfica) se enmascaran de inmediato con `$ ••••••` manteniendo visibles etiquetas, fechas, divisas y botones rápidos (el formulario rápido no enmascara lo que tecleas).
5. En **Ajustes → Tema y apariencia → Estilo (Skin) de Widgets**, personalizar colores por parte (fondo, superficie, textos, positivo/negativo, acento, botones, borde, barras), revisar vista previa en vivo y aviso de contraste bajo, alternar a un preset comprobando que no se borran los personalizados, probar **Restablecer** y validar esquinas redondeadas en los widgets del launcher.

---

## 38. Hora en movimientos y exportación/importación de base de datos cifrada (`v6.2.32` / `code 42` / BD `v12`)

### 38.1 Resumen de cambios

- **Versión y BD (`app/build.gradle.kts`, `FlujoControlDatabase.kt`, `12.json`):** `versionCode = 42`, `versionName = "6.2.32"`, Room **`CURRENT_VERSION = 12`** con migración estrictamente aditiva `MIGRATION_11_12` (`ALTER TABLE \`movements\` ADD COLUMN \`time\` TEXT`, auditada vía `runAuditedMigration` y registrada en los **3** builders de Room mediante `ALL_MIGRATIONS`). Esquema exportado `app/schemas/com.example.data.local.FlujoControlDatabase/12.json` generado y validado contra SQLite real (Python `sqlite3`). *Nota: el `identityHash` (`50296a44812758d8920aa03e07c66e8e`) es un MD5 determinístico del esquema v12; KSP/Room confirmará o actualizará ese hash automáticamente al compilar con Gradle en Android Studio.*
- **Red de seguridad pre-migración para BD cifrada (`PreMigrationBackupManager.kt`, `DatabaseKeyManager.kt`):** Se habilitó respaldo JSON completo y verificado desde bases de datos cifradas (SQLCipher nativo en Android, `SQLCIPH1` en debug/JVM y SQLite plano legado) en solo lectura (con respaldo en copia temporal `db + wal + shm` si `OPEN_READONLY` encuentra recuperación WAL pendiente, sin mutar jamás el archivo original), exportando `movements.time`, validando JSON y conteos de `accounts`/`movements`, y reteniendo los 2 últimos respaldos. Si una migración pendiente no logra respaldarse y verificarse, lanza `PreMigrationBackupException`, registra `lastMigrationError` y **aborta la migración** preservando intactos los archivos en disco.
- **Hora en movimientos (`MovementTimeFormatter.kt`, `Entities.kt`, `EntityMoneyAdapters.kt`, `FlujoControlDao.kt`, `Dialogs.kt`, `MainViewModel.kt`, `QuickMovementWidgetActivity.kt`, `NotificationActionReceiver.kt`, `MainActivity.kt`):**
  - Nueva columna nullable `time` (`HH:mm` persistido, `h:mm a. m./p. m.` visible). Movimientos antiguos quedan en `null` (solo fecha o `"Sin hora"` en detalle/formulario); **nunca** se inventa `00:00`.
  - Reloj inyectable `MovementTimeFormatter.currentTimeProvider` para pruebas deterministas.
  - `FlujoTimePickerField` integrado en `MovementFormDialog`: en creación precarga la hora actual (si no se edita manualmente y la fecha es hoy, guarda la hora exacta del momento de guardar; si se edita a mano, respeta la elección incluso en fechas pasadas); en edición conserva la hora original (incluido `null`) salvo cambio manual.
  - Cobertura de todas las rutas que crean `MovementEntity`: formulario manual (`MainActivity` + `MainViewModel.addMovement`/`updateMovement`), widget rápido (`QuickMovementWidgetActivity`), respuesta en línea de notificación (`NotificationActionReceiver`), confirmación de obligación (`confirmObligation` en ramas `CREDIT_PAYMENT` e `INCOME`/`EXPENSE` con la hora de confirmación), abono/pago de tarjeta y deuda (`payNonCreditDebtTransaction`), aporte a meta (`depositToGoal`), aporte inicial y devolución de meta (`saveGoalWithInitialDepositTransaction`, `deleteGoalSafeTransaction`), ajuste de conciliación (`adjustAccountBalance`), compra de preventa/deseo (`acquireWishlistItem`) y movimientos demo (`loadDemo`).
  - Orden determinista mismo día (`ORDER BY date DESC, (time IS NULL) ASC, time DESC, id DESC`) en las 8 consultas de `FlujoControlDao.kt` y `MovementTimeFormatter.RECENT_FIRST_COMPARATOR` en Kotlin (`CalendarScreen`, `InteractiveChartModels`, `HtmlReportGenerator`, `BackupAndAiHelper`).
- **Visualización y exportaciones con hora:** Actualizados `MovementsScreen.kt`, `DashboardScreen.kt`, `CalendarScreen.kt`, `AccountCarouselComponents.kt`, `ChartsScreen.kt` (ranking drilldown + `contentDescription`), CSV (`buildCsvContent` agrega columna `Hora`, vacía cuando es `null`), `HtmlReportGenerator.kt` (`time`/`timeDisplay`), `BackupAndAiHelper.kt` (`exportBackupJson`, `parseBackupJson` retrocompatible sin `time` → `null`, `buildCopilotContext`).
- **Base de datos cifrada portable `.flujodb` (`EncryptedDatabasePortableManager.kt`, `DataAndSettingsScreens.kt`, `MainActivity.kt`):**
  - Exportación en **Ajustes → Respaldo y datos** (y `DataScreen`) mediante `PortableEncryptedDatabaseCard`: contraseña con confirmación (mínimo 8 caracteres, `CharArray` limpiado con `fill('\u0000')` en `finally`, nunca guardada ni registrada en logs). Producción usa exclusivamente `sqlcipher_export` hacia archivo temporal privado (copiando explícitamente `PRAGMA export_db.user_version`) y falla cerrado si `sqlcipher_export` no está soportado; **nunca** copia la BD viva + WAL ni escribe SQLite plano. En `BuildConfig.DEBUG` sin `libsqlcipher.so` (JVM/Robolectric) usa `FLUJODB1` (`PBKDF2-HMAC-SHA256` 120k + `AES-256-GCM`) sobre snapshot consistente `VACUUM INTO`. Verifica `PRAGMA integrity_check`, `user_version` y conteos antes de entregar por SAF (`FlujoControl-BD-v12-AAAAMMDD-HHmm.flujodb`), borrando temporales en `finally`.
  - Importación `.flujodb`: valida contraseña, integridad, esquema (`<= 12`; aborta si `> 12` o corrupto) y tablas requeridas antes de tocar la BD actual; muestra vista previa (versión de esquema, conteos, rango de fechas, disponible hoy y deuda total); tras confirmación explícita hace checkpoint WAL + respaldo JSON verificado de la BD actual, re-cifra hacia `RECOVERY_DB_NAME` con la clave del dispositivo (`sqlcipher_export('main', 'imported')` + `user_version`), migra en recuperación si `< 12`, verifica conteos/sumas, promueve con `promoteRecoveryDatabaseToPrimary(..., previousFileSuffix = "previo")` conservando el archivo previo renombrado, refresca widgets y notificación permanente, y recarga `MainViewModel` vía `key(dbRetryKey)`.
  - Texto transparente en UI: incluye todas las tablas cifradas con la contraseña elegida; sin ella no se puede recuperar; no incluye claves API ni preferencias de interfaz; la clave de `AndroidKeyStore` jamás se exporta.

### 38.2 Verificación, hallazgos y lo no probado

- **Suite creada (`PhaseHoraExportDb632Test.kt`):**
  1. `case1_migration11To12_encryptedPreMigrationBackup_andAbortOnBackupFailure`
  2. `case2_injectedClock_editPreservesTime_sameDayOrdering_andBackupsExports`
  3. `case3_exportEncryptedDatabase_opensOnlyWithPassword_andNoPlaintextTitles`
  4. `case4_importEncryptedDatabase_rejectsInvalidWithoutTouchingCurrent_andPromotesValidPreservingPrevious`
- **Comando ejecutado en este entorno remoto:**
  ```bash
  ./gradlew testDebugUnitTest --tests "*PhaseHoraExportDb632Test*" --console=plain
  ```
  **No pudo compilar ni ejecutarse** por falta de red hacia `services.gradle.org` al intentar descargar `gradle-9.3.1-bin.zip`:
  ```text
  Downloading https://services.gradle.org/distributions/gradle-9.3.1-bin.zip

  Exception in thread "main" java.net.UnknownHostException: services.gradle.org
  ```
  No se modificó `gradle-wrapper.properties`.
- **Auditoría estática realizada (todo OK):**
  - Balance de delimitadores en los 22 archivos Kotlin modificados/creados (nota: aviso de escaner simple en `BackupAndAiHelper.kt:55` corresponde a una línea preexistente con interpolación Kotlin `"\"${formulaSafe.replace("\"", "\"\"")}\""` fuera del diff).
  - Prueba real con `sqlite3` de Python: `11.json` → `ALTER TABLE movements ADD COLUMN time TEXT` → `PRAGMA table_info` idéntico a `12.json`, fila legada con `time = None`, y consulta `ORDER BY date DESC, (time IS NULL) ASC, time DESC, id DESC` verificada (`['m3', 'm2', 'm1', 'm4']`).
  - Corrección previa de capturas `var` mutables en objetos/lambdas dentro de `PreMigrationBackupManager.kt` y `EncryptedDatabasePortableManager.kt`, y agregado de respaldo WAL-safe en solo lectura y checkpoint WAL previo al respaldo de reemplazo.
  - Cero `Color(0x` nuevos en `ui/`, cero contraseñas/passphrases en logs y limpieza `fill('\u0000')` / `fill(0)` verificada.
- **Lo no probado en este entorno:** Compilación Kotlin/KSP (`compile_applet`), confirmación automática por Room/KSP del `identityHash` final de `12.json`, ejecución de `PhaseHoraExportDb632Test` bajo Robolectric, y ejecución real de `sqlcipher_export` con `libsqlcipher.so` v4.5.4 + selector SAF en un dispositivo Android físico.

### 38.3 Checklist manual (`6.2.32 / código 42 / BD v12`)

1. **Antes de instalar**, hacer un respaldo manual `.flujo` desde la versión instalada (`6.2.31`).
2. Instalar `6.2.32` y confirmar que los movimientos antiguos muestran solo fecha (sin inventar `00:00`) y que se conserva el respaldo pre-migración v11.
3. Crear un **ingreso**, un **gasto** y una **transferencia** y verificar que muestran la fecha y hora actuales (`h:mm a. m./p. m.`), y que editar un movimiento sin tocar la hora no cambia su hora.
4. En **Gráficos → Ranking**, tocar una categoría y confirmar fecha y hora en sus movimientos (más recientes primero, sin hora después de los que sí tienen).
5. En **Ajustes → Respaldo y datos**, ejecutar **Exportar base de datos cifrada** (`.flujodb`) hacia Descargas.
6. Ejecutar **Importar base de datos cifrada** con la contraseña correcta: revisar vista previa, confirmar y verificar saldos y archivo previo conservado.
7. Intentar importar el archivo `.flujodb` con una **contraseña incorrecta** y verificar que muestra error claro y que los datos actuales no cambiaron.


---

## 39. Corrección de arranque en frío, importación `.flujodb` y detalles 6.2.31 (`6.2.33 / code 43`, BD `v12` sin migración)

- **Rama y base:** `feat/correccion-arranque-6.2.33` creada desde `origin/main` (`d211b0d`, `6.2.32 / versionCode 42 / BD v12`).
- **Versión y BD:** `versionCode = 43`, `versionName = "6.2.33"`, `CURRENT_VERSION = 12` **sin migración de esquema**. No se modificó a mano `app/schemas/com.example.data.local.FlujoControlDatabase/12.json` ni su `identityHash` (`50296a44812758d8920aa03e07c66e8e`). Tampoco se tocaron saldos, montos, tarjetas manuales, preventas, reglas JPY/HKD ni matemática financiera.

### 39.1 Cambios realizados

1. **§1 — Arranque en frío sin comprobación pre-migración ni sonda SQLCipher cuando la BD ya está en `v12`:**
   - `FlujoControlDatabase.kt`: se agregó la preferencia `lastOpenedDbSchemaVersion` en `flujocontrol_native_prefs` con helpers `getLastOpenedDbSchemaVersion`, `setLastOpenedDbSchemaVersion` y `clearLastOpenedDbSchemaVersion`.
   - En `getDatabase()`, si `lastOpenedDbSchemaVersion >= CURRENT_VERSION`, se omite por completo `PreMigrationBackupManager.ensurePreMigrationBackupBeforeMigration()` (sin abrir la BD en solo lectura y sin correr `DatabaseKeyManager.isNativeSqlCipherAvailable`).
   - `lastOpenedDbSchemaVersion` se escribe con `CURRENT_VERSION` **únicamente** después de que `candidate.openHelper.writableDatabase` abre correctamente en `getDatabase()`, y tras una promoción exitosa (`PromotionResult.Success`) en `promoteRecoveryDatabaseToPrimary()`.
   - Si no hay valor guardado o es `< CURRENT_VERSION`, se conserva el comportamiento completo: inspeccionar versión real en disco, respaldar/verificar si hay migración pendiente (`1 until CURRENT_VERSION`) y abortar la migración si el respaldo falla; si en disco ya es `>= CURRENT_VERSION`, no genera respaldo y guarda el valor tras abrir bien.
   - En todos los retornos `PromotionResult.RecoveredOnly` y `PromotionResult.Failed` de `promoteRecoveryDatabaseToPrimary()` se borra `lastOpenedDbSchemaVersion` para evitar que un valor obsoleto salte una migración futura.
   - `DatabaseKeyManager.kt` y `PreMigrationBackupManager.kt`: se añadieron contadores/hooks internos exclusivamente para pruebas (`nativeSqlCipherProbeCountForTests`, `preMigrationCheckInvocationCountForTests`, `testReadOnlyOpenHookForTests`).
2. **§2 — Importación `.flujodb`: distinguir `SuccessWithWarning` cuando la BD ya se promovió:**
   - `EncryptedDatabasePortableManager.kt`: se añadió `EncryptedDbImportResult.SuccessWithWarning(accountsCount, movementsCount, previousPrimaryBackupName, migratedFromVersion, warningMessage)` y el hook de prueba `testPostPromotionVerificationFailureInjector`.
   - En `importEncryptedDatabaseAndPromote()`, la verificación posterior (`verifyRoomCountsAndSums`) dentro de `PromotionResult.Success` quedó aislada en su propio `try/catch`: si falla tras promover, igualmente refresca widgets y notificación permanente y devuelve `SuccessWithWarning` (nunca `Failed`). Los rechazos previos a promover (contraseña, integridad, esquema, respaldo previo, re-cifrado, validación en recuperación, `RecoveredOnly` y `Failed`) siguen devolviendo `Failed` con la BD actual intacta.
   - `MainActivity.kt`: se maneja `SuccessWithWarning` limpiando el estado pendiente, recargando `MainViewModel` (`dbRetryKey += 1`), mostrando `Toast` y un `AlertDialog` persistente fuera de `key(dbRetryKey)` que informa explícitamente que **la base de datos sí se importó**, el aviso para revisar saldos y el archivo previo conservado (sin decir jamás "no se modificó ningún dato").
3. **§3 — Detalles de `6.2.31`:**
   - **Tema de widgets desde preset:** `WidgetPreferences.kt` incorpora la marca `pref_widget_has_custom_theme` y `hasSavedCustomTheme()`. Al editar una parte desde un preset sin personalizado previo, `setCustomPartColor()` siembra primero las 11 partes desde `presetToCustomColors(getSkin(context))` y aplica el color elegido, evitando que las otras 10 salten a oscuro. Si ya existe personalizado guardado, volver a un preset no lo borra y editar no lo resiembra. `resetCustomThemeColors()` borra la marca y las claves de parte para permitir sembrar de nuevo desde otro preset. En `DataAndSettingsScreens.kt`, la lista de 11 partes y el `initialHex` de `WidgetPartColorPickerDialog` usan `activePreviewColors.hexFor(part)` para coincidir con la vista previa.
   - **Eje Y con saldos ocultos:** `ChartScaleFormatter.kt` añade `MASKED_Y_AXIS_LABEL = "••••••"` y `formattedLabelsDescending(hideAmounts: Boolean = false)`. Se conectó en `DashboardScreen.kt` (barras de 6 meses) y en `ChartsScreen.kt` (`NativeBarChartCanvas` con `testTag` `charts_bar_y_axis` / `charts_bar_y_label_$idx`, y `NativeMultiCategoryLineChartCanvas` tanto en compacto como en ampliado, incluyendo el tooltip táctil), preservando la cuadrícula y el resto de la gráfica.
4. **Compatibilidad de prueba previa:**
   - En `PhasePanelWidgets631Test.kt` (`t01`), las aserciones exactas `6.2.31` / `41` / `11` se relajaron a `>= 41` y `>= 11` para poder ejecutarla junto con `PhaseCorreccion633Test` y `PhaseHoraExportDb632Test` sobre `6.2.33 / 43 / BD v12`.

### 39.2 Estado real de compilación y pruebas

- **Nueva suite:** `app/src/test/java/com/example/PhaseCorreccion633Test.kt` (`case1`, `case2`, `case3`, `case4`, `case5a`, `case5b`).
- **Comando ejecutado:**
  ```bash
  ./gradlew testDebugUnitTest --tests "*PhaseCorreccion633Test*" --tests "*PhasePanelWidgets631Test*" --tests "*PhaseHoraExportDb632Test*" --console=plain
  ```
- **Resultado real en este entorno remoto:** **No pudo compilar ni ejecutarse** por falta de red hacia `services.gradle.org` al descargar `gradle-9.3.1-bin.zip`:
  ```text
  Downloading https://services.gradle.org/distributions/gradle-9.3.1-bin.zip

  Exception in thread "main" java.net.UnknownHostException: services.gradle.org
  ```
  No se modificó `gradle/wrapper/gradle-wrapper.properties`. No se afirma que las pruebas hayan pasado.
- **Auditoría estática realizada (Python):**
  - Balance sintáctico de `()[]{}` fuera de cadenas/comentarios: OK en los 12 archivos `.kt` modificados/creados.
  - `app/schemas/com.example.data.local.FlujoControlDatabase/12.json` intacto (sin diff).
  - `gradle/wrapper/gradle-wrapper.properties` intacto (sin diff).
  - Versiones confirmadas: `versionCode = 43`, `versionName = "6.2.33"`, `CURRENT_VERSION = 12`.
  - Cero `Color(0x` nuevos en `app/src/main/java/com/example/ui/`.
  - `promoteRecoveryDatabaseToPrimary`: `setLastOpenedDbSchemaVersion(appContext, CURRENT_VERSION)` en `Success` y `clearLastOpenedDbSchemaVersion(appContext)` antes de todos los retornos `RecoveredOnly` y `Failed`.
  - `EncryptedDbImportResult` manejado exhaustivamente en `MainActivity.kt` (`Success`, `SuccessWithWarning`, `Failed`), sin `"no se modificó ningún dato"` en la rama post-promoción y con `dbRetryKey += 1`.
  - `EncryptedDatabasePortableManager`: cero retornos `Failed` dentro de la rama `PromotionResult.Success`.
  - `WidgetPreferences`: `PREF_HAS_CUSTOM_WIDGET_THEME`, siembra desde `presetToCustomColors(getSkin(context))` y limpieza en `resetCustomThemeColors()`.
  - Sin cadenas sospechosas con `$ ` sin escapar en líneas añadidas.
- **Pendiente de validar en entorno con red / Android:** compilación Kotlin/KSP (`compile_applet` / confirmación de `identityHash` de `12.json`), ejecución real de las 3 suites Robolectric y pruebas manuales en dispositivo físico.

### 39.3 Checklist manual (`6.2.33 / code 43 / BD v12`)

- [ ] Respaldo `.flujo` manual antes de instalar 6.2.33.
- [ ] Primer arranque sobre la BD actual: migra, saldos iguales.
- [ ] Cerrar y reabrir la app: arranque normal sin pantalla de error.
- [ ] Exportar `.flujodb`, importarlo de vuelta y probar contraseña incorrecta sin que cambie nada.
- [ ] Editar un color de widget desde el preset Claro y revisar el resto.
- [ ] Ocultar saldos y revisar widgets y eje Y de las gráficas.
