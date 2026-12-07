# Prompt para AI Studio — Ronda 5A: rediseño de Cuentas (tarjetas con carrusel) + arreglo del crédito ocupado por MSI + tests matemáticos — FlujoControl Pro 6.1.3

Sube el ZIP `flujocontrol-pro__11__3_ow0j.zip` (el corregido, no el original) y pega este mensaje. Usa el modo Plan antes de construir.

```
Lee primero el INFORME-CORRECCIONES.md completo y el código que se cita en cada punto antes de tocar nada.

CONTEXTO (verificado en el código):
- La pantalla de cuentas (ui/screens/AccountsScreen.kt:68) mezcla TODAS las cuentas en un solo LazyColumn (items(m.activeAccounts), línea 171) con tarjetas AccountCardItem (línea 236).
- Tipos de cuenta (data/local/Entities.kt:21-50): DEBIT, CASH, CREDIT, LOAN, DEPARTMENTAL_CREDIT (y CREDIT_DEPT legado). Cada cuenta ya tiene color (color, hex), balanceCents, creditLimitCents, cutoffDay, paymentDueDay, y helpers isDebtType / isDepartmentalCredit.
- BUG CONFIRMADO del crédito: la barra "Uso de línea" (AccountsScreen.kt:368-372) calcula usado = balance / límite, SOLO con el saldo de la cuenta. Las compras a MSI se guardan como obligaciones DEBT_INSTALLMENT vinculadas a la tarjeta (linkedAccountId, totalInstallments, paidInstallments, amount = mensualidad) y NO tocan el saldo, así que el uso de línea no baja aunque la tarjeta esté comprometida. Lo mismo pasa en FinancialEngine.kt:1240-1290: debtCardsCents suma solo balanceCents de las CREDIT, así que la deuda total y el patrimonio neto también ignoran el MSI.
- Existe dao.getMovementsForAccount(accountId) (data/local/FlujoControlDao.kt:102) pero no hay vista de historial por tarjeta con filtro de mes/año.
- La pantalla de Pagos Programados ya calcula "Saldo MSI rest." (ObligationsScreen.kt:291): usa esa misma idea (amount × (total − pagadas)) como fuente única.

Haz esto, en este orden:

1. Fuente única del MSI pendiente (nuevo helper en domain/FinancialEngine.kt):
   1a. Crea `fun msiRemainingPrincipalCents(obligations: List<ObligationEntity>, accountId: String): Cents` que sume, SOLO de obligaciones que cumplan TODAS: linkedAccountId == accountId, type == "DEBT_INSTALLMENT", !done, !isCutoffNotice, totalInstallments != null, paidInstallments < totalInstallments. Cada una aporta amountCents × (totalInstallments − paidInstallments). Esto excluye automáticamente el aviso de corte (isCutoffNotice) y el recordatorio automático "Pago tarjeta X" que se crea al guardar la cuenta (MainViewModel.kt:1413-1490, ese tiene totalInstallments == null en CREDIT). NO uses el título para distinguir.
   1b. Crea `fun creditOccupiedCents(account: AccountEntity, obligations: List<ObligationEntity>): Cents` = max(0, balanceCents) + msiRemainingPrincipalCents(...) SOLO si account.type == "CREDIT". Para LOAN y DEPARTMENTAL_CREDIT no cambies su lógica actual (su saldo ya es la deuda y sus obligaciones son el plan de pagos de esa misma deuda; sumarlas duplicaría).
   1c. Crea `fun creditAvailableCents(...)` = max(0, creditLimitCents − creditOccupiedCents) y el porcentaje de uso con el ocupado (no con el saldo solo).

2. Que todo use la misma cifra (sin duplicar):
   2a. AccountsScreen.kt: la barra "Uso de línea" usa creditOccupiedCents y creditAvailableCents. Muestra el desglose en una segunda línea pequeña: "Saldo $X + MSI $Y" cuando Y > 0. El % se muestra topeado a 100% pero los montos reales sin topar.
   2b. FinancialEngine.kt: debtCardsCents de las CREDIT suma creditOccupiedCents (saldo + MSI), no solo el saldo. Con eso patrimonio neto, utilización y salud financiera ven el MSI una sola vez. La mensualidad MSI sigue contando como salida de efectivo en las proyecciones (eso es flujo, no stock: no es duplicación).
   2c. Audita TODO el código buscando dónde se sume deuda de tarjetas (grep por balanceCents de CREDIT, debtCards, totalDebt, utilización) y sustituye por el helper. Si algún total ya sumaba obligaciones MSI por otro lado, quita esa suma para que no se duplique. Lista en el INFORME cada sitio tocado.
   2d. Pagar una mensualidad MSI (confirmObligation, MainViewModel.kt:~1787-1830, que incrementa paidInstallments) libera crédito automáticamente al bajar el restante. Pagar saldo de tarjeta (movimiento CREDIT_PAYMENT) solo baja el saldo, NO toca el MSI. Borrar una obligación MSI libera su restante. Documenta estas 3 reglas en el INFORME.
   2e. No cambies cómo se crea una compra MSI ni el formulario de obligaciones; solo el cálculo de ocupación.

3. Rediseño de la pantalla de Cuentas (AccountsScreen.kt):
   3a. Separa en SECCIONES con cabecera (título + conteo + total de la sección):
      - "Débito y efectivo": DEBIT y CASH.
      - "Crédito": CREDIT.
      - "Crédito departamental": DEPARTMENTAL_CREDIT y CREDIT_DEPT.
      - "Préstamos": LOAN (para no perder ninguna cuenta existente).
      Conserva la sección de canceladas como hoy.
   3b. En "Crédito" y "Crédito departamental", la cabecera va seguida de un carrusel horizontal (HorizontalPager de Compose) con una tarjeta visual por cuenta:
      - Tarjeta de crédito/débito: rectángulo redondeado con fondo en el color de la cuenta (account.color, a color completo, no la franja translúcida actual), mostrando banco, nombre de la tarjeta, saldo/deuda, y en crédito: límite, barra de uso con el ocupado corregido (punto 2), día de corte y día límite de pago. Indicador de puntos del carrusel. Deslizar cambia la tarjeta seleccionada.
      - Departamental: mismo carrusel pero estilo "tienda/Mall": icono de establecimiento, nombre de la tienda (account.name), color de la cuenta, crédito usado/disponible, y lista compacta de sus MSI activas con barra de progreso (pagadas/total). Nada de forma de tarjeta bancaria.
      - Débito/efectivo: carrusel simple igual que crédito pero mostrando saldo (sin barra de crédito), o lista compacta si no hay más de 3; elige carrusel para consistencia.
   3c. Debajo del carrusel, el detalle de la cuenta seleccionada:
      - Acciones existentes SIN quitar ninguna: editar, pagar deuda, ajustar saldo, activar/cancelar, eliminar, y confirmar obligación (las que hoy tiene AccountCardItem, líneas 236+). Pueden ir en una fila de botones o menú bajo el carrusel.
      - Historial de movimientos de ESA cuenta (dao.getMovementsForAccount) con filtro por mes/año: selector "Todo" + navegación ‹ mes › y selector de año, para que al pasar el tiempo se pueda ir por meses o años. Muestra el total del periodo filtrado.
   3d. El estado de la tarjeta seleccionada por sección se conserva al volver a la pantalla (rememberSaveable). Si se elimina la cuenta seleccionada, se selecciona la primera restante.
   3e. No rompas AccountCardItem para otros usos; si el carrusel lo sustituye en esta pantalla, conserva su lógica de acciones reutilizando sus callbacks.

4. Tests matemáticos (nuevo archivo app/src/test/java/com/example/PhaseRonda5AccountsTest.kt), con valores exactos:
   - MSI restante: amount 1500, total 12, pagadas 3 → 13500. Pagadas 12 (o done) → 0. totalInstallments null → 0. isCutoffNotice true → 0 aunque tenga installments. Obligación de otra cuenta → 0.
   - Crédito ocupado: saldo 5000 + MSI 13500, límite 20000 → ocupado 18500, disponible 1500, uso 92.5%.
   - Pagar una mensualidad libera: con pagadas 4 → restante 12000 → ocupado 17000.
   - Tope: ocupado 25000 con límite 20000 → disponible 0, % mostrado 100 pero montos reales.
   - Totales sin duplicar: FinancialEngine con 1 CREDIT (saldo 5000, MSI 13500) + 1 DEBIT (10000) → debtCards = 18500 (una sola vez), patrimonio neto = 10000 − 18500 (+ metas si hay). Un test con la obligación MSI presente en la lista de obligaciones del motor para probar que no se suma dos veces.
   - CASO REAL DEL USUARIO (de sus capturas): tarjeta Stori tdc, límite $4,300.00, saldo $0.00, con 5 obligaciones MSI activas ("Amazon meses" 3/9 resta $253, "Amazon meses 2" 3/6 resta $288, "Amazon meses 3" 3/9 resta $856, "Amazon meses 4" 5/9 resta $513, "Amazon meses 5" 5/9 resta $272) cuyo restante total es $2,181.29. Hoy la app muestra "Uso de línea: 0% (Disp: $4,300)" — incorrecto. Con el arreglo debe mostrar ocupado $2,181.29, disponible $2,118.71, uso ≈ 51% (2181.29/4300). Incluye este caso exacto como test.
   - LOAN/DEPARTMENTAL: creditOccupied no suma MSI (su deuda sigue siendo su saldo).
   - Si algún test viejo afirmaba el cálculo anterior (solo saldo), actualízalo al cálculo nuevo; no lo borres.
   Corre ./gradlew testDebugUnitTest y pega la salida real en el INFORME (sin editar los pies de Gradle).

5. Actualiza INFORME-CORRECCIONES.md con una sección "Ronda 5A — Cuentas con carrusel y crédito ocupado por MSI" (archivos y líneas, reglas de no-duplicación, salida de tests).

REGLAS GENERALES:
- No empieces de cero. No toques la lógica de dinero en centavos (Long), ni las migraciones de Room, ni el cifrado SQLCipher, ni los pines de certificado, ni la respuesta rápida de la notificación.
- Sube versionCode a 8 y versionName a "6.1.4" en app/build.gradle.kts.
- No cambies el namespace (sigue com.example) ni el applicationId.
- Si algún punto no se puede hacer tal como se pide, implémentalo de la forma más cercana posible y EXPLÍCALO en el INFORME, no lo omitas en silencio.
- Cuando termines, el usuario traerá el ZIP para revisarlo antes de instalar, como siempre.
```
