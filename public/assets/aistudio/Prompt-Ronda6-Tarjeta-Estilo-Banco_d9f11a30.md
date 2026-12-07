# Prompt para AI Studio — Ronda 6: tarjeta estilo banco (pago único englobado, sin confirmar por obligación) — FlujoControl Pro 6.1.5



```
Lee primero el INFORME-CORRECCIONES.md completo y el código que se cita en cada punto antes de tocar nada.

QUÉ QUIERE EL USUARIO (su modelo mental, como una app de banco):
- En las tarjetas de crédito NO debe haber botón "Confirmar pago" por cada obligación (sería confirmar varias veces: el pago de la tarjeta, cada MSI...). La tarjeta es el paraguas: UN solo pago por tarjeta.
- La tarjeta debe mostrar como un banco: deuda total, pago mínimo, fecha de corte, fecha límite de pago, y disponible. La deuda total suma las compras del periodo (desde el corte hasta la fecha de pago) más lo que falta de los meses sin intereses.
- Pagar antes de la fecha límite debe valer: si paga el 20 y la fecha límite es el 4, al llegar el 4 ya debe verse pagado. Hoy no pasa: la confirmación se registra con la clave del periodo de la fecha de pago (periodKey en FinancialEngine.kt:979 usa el mes de la fecha dada), así que un pago adelantado queda en el periodo equivocado y el día 4 vuelve a pedirlo.

Haz esto, en este orden:

1. Vista de tarjeta estilo banco (en el carrusel de crédito, ui/screens/AccountsScreen.kt y ui/components/AccountCarouselComponents.kt), reutilizando los helpers de la Ronda 5A (creditOccupiedCents, msiRemainingPrincipalCents en domain/FinancialEngine.kt):
   1a. "Deuda total" = crédito ocupado (saldo revolvente + MSI restante), con desglose "Saldo $X + MSI $Y".
   1b. "Compras desde el corte" = suma de movimientos EXPENSE de ESA tarjeta con fecha posterior al último corte y hasta hoy. El último corte se calcula desde cutoffDay: la fecha más reciente ≤ hoy con día == cutoffDay (si hoy es día de corte, cuenta desde ese corte). Si cutoffDay es null, usa el primer día del mes actual.
   1c. "Pago mínimo" = min(deuda total, cargoMSIperiodo + 3% del saldo revolvente). cargoMSIperiodo = suma de las mensualidades de las obligaciones MSI activas de la tarjeta que vencen en el periodo actual. El 3% es una constante documentada en FinancialEngine (p. ej. MIN_PAYMENT_REVOLVING_PCT = 3) para ajustarla después sin tocar la BD. Si el saldo revolvente es 0, el mínimo es solo el cargo MSI del periodo.
   1d. Muestra también: fecha de corte, fecha límite de pago (paymentDueDay), y "Disponible" = límite − deuda total (tope 0). Todo con los montos reales, % topeado a 100.

2. Pago único englobado ("Pagar tarjeta"), sin confirmar por obligación:
   2a. Quita el botón "Confirmar pago" de TODAS las obligaciones vinculadas a cuentas CREDIT, tanto en ObligationsScreen.kt como en el detalle de la tarjeta (AccountCarouselComponents.kt / AccountsScreen.kt). Las obligaciones MSI de tarjeta quedan SOLO informativas (progreso x/y, restante), sin botón de confirmar. Para LOAN y DEPARTMENTAL_CREDIT conserva el comportamiento actual.
   2b. Nueva acción "Pagar tarjeta" en la tarjeta de crédito: diálogo con monto (sugerido = pago mínimo, con accesos rápidos "Mínimo" y "Total"), selector de cuenta líquida de origen, y fecha = hoy (se puede pagar cualquier día, incluso antes de la fecha límite). Al confirmar: crea UN movimiento CREDIT_PAYMENT (origen líquida → tarjeta) por el monto, como ya hace confirmObligation, y baja el saldo.
   2c. Al registrar el pago de tarjeta, avanza las MSI vencidas del periodo: para cada obligación MSI activa vinculada a la tarjeta cuya fecha de vencimiento del periodo actual sea ≤ la fecha de pago, incrementa paidInstallments en 1 (nunca más de 1 por pago) y guarda lastPaidKey con la clave del periodo de la FECHA DE VENCIMIENTO (no de la fecha de pago), para que un pago adelantado (ej. pagar el 20 para vencer el 4) quede cubierto al llegar el 4. Si una MSI ya completó sus meses, márcala done.
   2d. La obligación automática "Pago tarjeta X" se conserva SOLO para recordatorios/notificaciones: sin botón de confirmar; su lastPaidKey se actualiza con la clave del periodo cubierto al registrar el pago de tarjeta (2c), para que no quede badge de pendiente. El aviso de corte (isCutoffNotice) sigue sin confirmarse, como hoy.
   2e. No cambies confirmObligation para obligaciones NO vinculadas a CREDIT; solo cambia la UI y el flujo de pago de tarjeta descrito arriba. Si el flujo actual de confirmObligation se reutiliza, asegúrate de que la clave de periodo guardada sea la del vencimiento (2c), no la del día de pago.

3. Tests (nuevo archivo app/src/test/java/com/example/PhaseRonda6BankCardTest.kt), con valores exactos:
   - Pago mínimo: saldo revolvente $10,000, cargo MSI del periodo $476.87 → mínimo = 476.87 + 300 = $776.87. Con deuda total menor que eso, el mínimo se topea a la deuda total. Con saldo 0 → mínimo = $476.87.
   - Compras desde el corte: cutoffDay = 12, hoy = 22 → suma movimientos EXPENSE de la tarjeta con fecha > 12 del mes actual; uno del día 5 no cuenta, uno del día 15 sí.
   - Pago de tarjeta avanza MSI: MSI 3/9 con vencimiento del periodo ≤ fecha de pago → queda 4/9 tras UN pago; una MSI con vencimiento futuro no cambia; una MSI 9/9 queda done.
   - Pago adelantado: pagar el 2026-11-20 una obligación con vencimiento 2026-12-04 deja lastPaidKey = clave del periodo de diciembre (no de noviembre), y al consultar el 2026-12-04 se considera cubierta.
   - IMPORTANTE para no tardar horas: corre SOLO los tests nuevos con `./gradlew testDebugUnitTest --tests "*PhaseRonda6BankCardTest*"` (más compilación del proyecto). NO corras la suite completa. Pega la salida real en el INFORME.

4. Actualiza INFORME-CORRECCIONES.md con una sección "Ronda 6 — Tarjeta estilo banco" (archivos y líneas, fórmulas de pago mínimo y compras del periodo, salida de tests).

REGLAS GENERALES:
- No empieces de cero. No toques la lógica de dinero en centavos (Long), el cifrado SQLCipher, los pines de certificado, la respuesta rápida de la notificación, la corrección de MSI de la Ronda 5C ni el esquema 6.json.
- Sube versionCode a 10 y versionName a "6.2.0" en app/build.gradle.kts.
- No cambies el namespace (sigue com.example) ni el applicationId.
- Si algún punto no se puede hacer tal como se pide, implémentalo de la forma más cercana posible y EXPLÍCALO en el INFORME, no lo omitas en silencio.
- Cuando termines, el usuario traerá el ZIP para revisarlo antes de instalar, como siempre.
```
