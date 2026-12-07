# Prompt para AI Studio — Ronda 4 FlujoControl Pro 6.0 → 6.1
# Notificación permanente, widgets, campana, log exportable y corrección del aviso de corte


```
Lee primero el INFORME-CORRECCIONES.md completo (Fases 0-6, Ronda 2, Ronda 3) y el código que se cita en cada punto antes de tocar nada.

REGLAS GENERALES (obligatorias para todo):
- No empieces de cero. No toques la lógica de dinero (centavos Long, addMovementTransaction, confirmObligation salvo lo que se pide en el punto 2), ni la migración 3→4, ni el cifrado SQLCipher, ni el enfoque de la Ronda 3 (promoción a primaria).
- No borres ningún archivo de BD ni de respaldo en ningún caso.
- Cada función nueva debe tener su test en PhaseRonda2Test.kt (o en una clase nueva PhaseRonda4Test.kt) y su fila en el INFORME con archivo:línea.
- Al final, sube versionCode a 4 y versionName a "6.1" en app/build.gradle.kts (el 8.6 y el 7.1 comparten versionCode 3 y el instalador rechaza actualizar entre ellos). Genera el esquema Room que corresponda y pega la salida REAL de ./gradlew testDebugUnitTest (sin editar los pies de Gradle: las tareas listadas y el resumen deben coincidir; si la corrida es incremental, dilo explícitamente, no la presentes como limpia).

================================================================
PUNTO 0 — Dos correcciones pequeñas de la Ronda 3 (hazlas primero)
================================================================
0a. promoteRecoveryDatabaseToPrimary (FlujoControlDatabase.kt:405-523) hoy nunca lanza: si la promoción falla por dentro, MainActivity.kt:320 muestra igualmente "Respaldo restaurado y promovido a base de datos primaria". Cambia la función para que devuelva un resultado explícito (por ejemplo sealed class PromotionResult: Success / RecoveredOnly / Failed) y que MainActivity muestre el estado real: éxito solo si la primaria abrió con los datos; si quedó en la BD de recuperación, mensaje honesto ("Respaldo restaurado, pero no se pudo promover a primaria. Seguirá funcionando en esta sesión; vuelve a restaurar tras reiniciar") y registro en el log del punto 5.
0b. En la misma función, el catch vacío que traga el fallo de la escritura del respaldo automático previo (líneas 419-433) debe registrar el fallo en el log del punto 5 y, si no hay respaldo previo válido ni se pudo escribir el nuevo, ABORTAR la promoción antes de tocar ningún archivo (no promover sin red de seguridad).
0c. En el fallback de fallo (líneas 499-522): si el archivo de recuperación ya no existe, NO abras el primario vacío como si nada. Muestra la pantalla de error de BD con el mensaje de que los datos siguen en el archivo .corrupto y en el respaldo JSON, y ofrece restaurar de nuevo. Nunca presentes una BD vacía como si los datos se hubieran perdido.
Test: uno que fuerce el fallo de promoción y afirme que la UI NO muestra el mensaje de éxito.

================================================================
PUNTO 1 — CORRECCIÓN: el aviso de fecha de corte NO es un pago (doble aviso)
================================================================
Problema real de hoy (verificado en el código):
- Al guardar una cuenta de crédito, MainViewModel.kt:1235-1283 crea DOS obligaciones DEBT_INSTALLMENT: "Pago tarjeta X" (dayOfMonth = paymentDueDay) y "Corte de tarjeta: X" (dayOfMonth = cutoffDay). Solo se distinguen por el prefijo del título (NotificationReceiver.kt:156-188 hace startsWith("Corte de tarjeta")): no hay ningún campo que marque qué es corte.
- Confirmar el aviso de corte hoy registra un ABONO REAL a la tarjeta: ConfirmObligationDialog (Dialogs.kt:1698-1730) → MainViewModel.confirmObligation (:1537-1625) crea un movimiento CREDIT_PAYMENT por obligation.amount y marca lastPaidKey. El botón "Confirmar" aparece para el corte igual que para el pago en DashboardScreen.kt:443-454 y ObligationsScreen.kt:656-668, y el botón "Abonar TDC" (DashboardScreen.kt:431-441) también aparece para el corte.
- Resultado: el usuario ve el aviso de corte con opción de confirmar/pagar, y luego el aviso del último día de pago. Doble aviso y riesgo de pagar dos veces.

Haz esto, en este orden:
1a. Marca explícita: añade a ObligationEntity (Entities.kt) un campo explícito, por ejemplo `isCutoffNotice: Boolean = false` (o un enum ObligationKind). La obligación "Corte de tarjeta: X" se crea con isCutoffNotice = true; la de pago, con false. Como añade una columna a la tabla de obligaciones, crea la migración Room 4→5, genera app/schemas/.../5.json y actualiza CURRENT_VERSION a 5. NO uses más el prefijo del título para decidir nada: sustituye los startsWith("Corte de tarjeta") de NotificationReceiver.kt:161, 173, 183 y MainViewModel.kt:1226, 1261 por la marca explícita. La migración debe conservar todos los datos y marcar como corte las obligaciones existentes cuyo título empiece por "Corte de tarjeta".
1b. La obligación de corte es SOLO un aviso informativo:
- Su notificación (ReminderNotificationWorker.kt:548-614 y NotificationReceiver) NO lleva acción de confirmar ni de pagar, y su texto debe decir explícitamente que es solo informativo e indicar la fecha de pago que sigue (por ejemplo: "Aviso: hoy es el corte de tu tarjeta X. Esto no es un pago. Tu fecha límite de pago es el día N.").
- En DashboardScreen.kt ("Próximos 14 días") y ObligationsScreen.kt, la obligación de corte NO muestra el botón "Confirmar" ni el botón "Abonar TDC". Muestra en su lugar una etiqueta "Aviso de corte" y, como mucho, un botón "Ver tarjeta" que abre la cuenta.
- En CalendarScreen.kt (cutoffAccounts :92, 167-175, 660, 936-944), el corte sigue apareciendo como evento informativo, sin acción de pago.
1c. confirmObligation (MainViewModel.kt:1537-1625) debe RECHAZAR cualquier obligación con isCutoffNotice = true con un error legible ("La fecha de corte es solo un aviso, no se puede confirmar ni pagar; el pago se confirma en la fecha de pago"), sin crear ningún movimiento CREDIT_PAYMENT y sin marcar lastPaidKey. Lo mismo para cualquier otro camino que cree un pago desde una obligación de corte.
1d. Separación de periodos: la deduplicación por periodo (markAndCheckShouldNotifyThisPeriod, ReminderNotificationWorker.kt:261-275, clave (obligationId, periodKey)) y lastPaidKey NO deben compartirse entre la obligación de corte y la de pago de la misma tarjeta: confirmar/pagar la de pago no debe silenciar el aviso de corte del mes siguiente ni viceversa, y confirmar la de pago no debe marcar el corte como cubierto.
1e. El aviso de pago (último día de fecha de pago) queda como está: es el único que se puede confirmar/pagar.
Tests: (1) crear cuenta de crédito con corte y pago, afirmar que existen dos obligaciones con la marca correcta; (2) intentar confirmObligation sobre la de corte y afirmar que NO se crea ningún CREDIT_PAYMENT, que lastPaidKey no cambia y que devuelve el error legible; (3) confirmar la de pago y afirmar que se crea UN solo CREDIT_PAYMENT y que el corte del mismo periodo sigue pendiente; (4) migración 4→5 con una BD de prueba que tenga una obligación "Corte de tarjeta: X" y afirmar que tras migrar queda marcada como corte y los datos intactos.

================================================================
PUNTO 2 — Notificación permanente con agregar gasto y transferencia
================================================================
Qué quiere el usuario: desde la barra de notificaciones, sin abrir la app, poder agregar un gasto o una transferencia; que la notificación quede permanente (fija, no se pueda descartar deslizando); que NO afecte rendimiento ni batería; que esté vinculada a las mismas opciones del menú (el mismo formulario de movimiento que ya existe); y que se pueda activar/desactivar en Ajustes.

Hazlo así:
2a. Notificación permanente (ongoing): usa el canal existente flujocontrol_reminders (NotificationReceiver.kt:150) o un canal propio nuevo "flujocontrol_quick_add" con IMPORTANCE_LOW (no debe sonar ni vibrar). La notificación lleva setOngoing(true) para que no se descarte deslizando, y dos acciones: "＋ Gasto" y "⇄ Transferir". Cada acción abre el formulario rápido que YA existe: QuickMovementWidgetActivity (widget/QuickMovementWidgetActivity.kt:69-343) con EXTRA_MOVEMENT_TYPE = EXPENSE o TRANSFER, o el MovementFormDialog (Dialogs.kt:1817-2050) prellenado con ese tipo; reutiliza ese flujo completo, no crees un formulario nuevo. Debe respetarse el bloqueo biométrico si está activo (igual que hace hoy el widget).
2b. Sin coste de batería ni rendimiento: NO crees un ForegroundService, NO uses WorkManager periódico, NO uses WakeLock ni alarmas para esto. La notificación permanente se publica una sola vez al activar el ajuste (y se republica al arrancar el sistema con el receiver RECEIVE_BOOT_COMPLETED que ya existe, y al cambiar el ajuste), y solo se actualiza cuando cambia algo que ella muestra (por ejemplo el saldo, reutilizando refreshAllWidgets / el mismo mecanismo que actualiza el widget). Nada de sondeos ni actualizaciones por temporizador. Documenta esto en el INFORME.
2c. Ajuste: añade en la pantalla de Ajustes (SettingsScreen, DataAndSettingsScreens.kt:1380-1747, sección de Notificaciones) un toggle "Acceso rápido en notificaciones" (testTag "quick_add_notification_switch", por defecto APAGADO). Al encenderlo: pide el permiso POST_NOTIFICATIONS si falta (el flujo ya existe en MainActivity.kt:806-816) y publica la notificación permanente. Al apagarlo: la cancela. El estado debe persistir (SharedPreferences flujocontrol_native_prefs) y sobrevivir a reinicios.
2d. La notificación debe mostrar el saldo líquido actual ("Disponible: $X", mismo dato que muestra el widget) y actualizarse al guardar un movimiento (reutiliza los puntos donde MainViewModel.kt:1073, 1128, 1156 ya refresca el widget).
Tests: (1) encender el ajuste publica una notificación ongoing con las dos acciones; (2) apagarlo la cancela; (3) pulsar la acción Gasto abre el formulario con tipo EXPENSE; (4) afirmar que no se crea ningún Service ni trabajo periódico nuevo (no hay startForeground ni enqueuePeriodicWork en el código nuevo).

================================================================
PUNTO 3 — Más variedad de widgets: skins, tamaños y contenidos
================================================================
Hoy existe UN solo widget: FlujoQuickWidgetProvider (AppWidgetProvider clásico con RemoteViews, NO Glance), 4×1 (minWidth 250dp, minHeight 60dp), con saldo, próximo pago y 3 botones (+ Ingreso, − Gasto, ⇄ Transferir). No hay skins, ni tamaños, ni configuración.

Haz esto, reutilizando los datos que YA existen en la app (no inventes fuentes nuevas):
3a. Tamaños: añade al menos 3 variantes de widget, cada una como su propio provider o como un provider con layout según tamaño: (1) Compacto 2×1: solo saldo líquido + botón ＋ Gasto; (2) Rápido 4×1: el actual (saldo + próximo pago + 3 botones); (3) Resumen 4×2: saldo, salud financiera, próxima obligación y metas. Todas deben ser redimensionables (resizeMode horizontal|vertical) y declarar sus minWidth/minHeight/targetCellWidth/targetCellHeight correctos en sus xml.
3b. Skins: añade al menos 3 skins (por ejemplo: Claro, Oscuro y Color/acentuado con el color de tema de la app) elegibles en una pantalla de configuración del widget (AppWidget configuration Activity) o, si es más simple, un ajuste en la pantalla de Ajustes que elija la skin de todos los widgets. La skin debe respetar el modo de tema de la app y el contraste WCAG AA que ya se cumple en la app. No uses Glance: sigue con AppWidgetProvider + RemoteViews como el widget actual.
3c. Contenidos nuevos (cada uno como widget o como sección del widget Resumen, reutilizando el cálculo que YA existe):
- Salud financiera: el score 0-100 de FinancialEngine.computeHealthScoreBreakdown (FinancialEngine.kt:1154, 1225) con sus 5 pilares (CoachScreen.kt:73-74, 125-163). Al tocarlo abre la pantalla del Asesor (CoachScreen.kt:67).
- Próximos avisos: las próximas obligaciones/pagos (mismo origen que el digest diario de ReminderNotificationWorker.kt:165-222). Al tocar uno abre la app en esa obligación.
- Metas de ahorro: progreso de la meta principal (GoalsScreen.kt:51), con barra de progreso. Al tocarla abre Metas.
- Gráficos: un mini gráfico (últimos 7 o 30 días de gastos por día) reutilizando los datos de ChartsScreen.kt:134; dibujado como imagen en el RemoteViews, sin animaciones.
- Calendario: mini vista del mes con los días que tienen obligaciones/cortes/vencimientos marcados (mismo origen que CalendarScreen.kt:99, cutoffAccounts).
- Asesor financiero: el consejo/resumen corto del Copiloto IA (AiCopilotScreen.kt:67, CoachScreen.kt:67). Sin llamadas nuevas a la IA en segundo plano: muestra el último consejo guardado y solo se actualiza al abrir la app o al pulsar actualizar.
- Divisas: la tira de divisas con su botón "Actualizar" (el que YA existe en CurrencyMarketScreen.kt:243-257, testTag currency_history_refresh_btn, y en la barra superior NativeTopBar). El botón del widget debe llamar al mismo onRefreshLiveRates() / MainViewModel.refreshExchangeRates. No crees una fuente de divisas nueva ni sondeos en segundo plano.
3d. Rendimiento: los widgets se actualizan con updatePeriodMillis = 0 (sin sondeo del sistema) y solo al guardar movimientos, al abrir la app o al pulsar actualizar (igual que hoy refreshAllWidgets). Nada de actualizar cada X minutos en segundo plano.
Tests: (1) cada variante existe y su layout se infla sin error; (2) el widget de salud muestra el mismo score que computeHealthScoreBreakdown; (3) el botón Actualizar de divisas llama a refreshExchangeRates; (4) cambiar la skin cambia el layout/colores aplicados.

================================================================
PUNTO 4 — Campana de notificaciones en la barra superior
================================================================
Hoy la barra superior es NativeTopBar (MainActivity.kt:1653-1792, casera, no TopAppBar de Material3): hamburguesa a la izquierda, "FlujoControl Pro" y a la derecha YA hay 3 acciones (Copiloto IA topbar_copilot_btn, cambio de tema topbar_theme_toggle_btn, pill "+ Movimiento" topbar_new_movement_btn). No hay campana ni centro de notificaciones en la app (AppScreen en FinancialEngine.kt:35-51 tiene 15 pantallas, ninguna de notificaciones; al descartar una notificación del sistema desaparece para siempre).

Haz esto:
4a. Añade a la derecha de NativeTopBar, junto a las 3 acciones existentes (sin quitar ninguna), un botón campana (testTag "topbar_notifications_bell_btn", icono de campana) que abra una pantalla nueva "Notificaciones" (añade AppScreen.NOTIFICATIONS al enum y al drawer de MainActivity.kt:1843-1857).
4b. Centro de notificaciones: para poder resumir avisos activos, pasados y perdidos, primero hay que GUARDARLOS. Crea una tabla Room nueva (por ejemplo NotificationLogEntity: id, obligationId?, title, body, kind [CUTOFF/PAYMENT/REMINDER/DIGEST], scheduledAt, sentAt, status [SCHEDULED/SENT/READ/DISMISSED/MISSED], createdAt) con su DAO; registra cada aviso cuando se programa (SCHEDULED) y cuando se envía (SENT, en ReminderNotificationWorker.kt:548-614 y en MainActivity.showImmediateNotification :854-900). Marca READ al tocar la notificación (el ContentIntent ya abre MainActivity: añade el extra con el id del registro) y DISMISSED mediante deleteIntent en la notificación. Un aviso SENT que llegue a su fecha sin ser leído ni descartado y ya no esté vigente se muestra como MISSED ("se dejó pasar"). Esto requiere migración Room (misma migración 4→5 del punto 1, añade la tabla ahí; genera 5.json).
4c. La pantalla "Notificaciones" muestra 3 secciones: Activas (programadas próximas + enviadas sin leer), Pasadas (leídas) y Perdidas (descartadas o vencidas sin leer). Cada fila: título, texto, fecha/hora, tipo (corte/pago/recordatorio) y, si es un pago pendiente, botón para ir a confirmarlo (solo para pagos, NUNCA para cortes: ver punto 1). La campana muestra un distintivo (badge) con el número de avisos sin leer; al abrir la pantalla, el badge se pone a cero.
4d. No dupliques la lógica de programación: el centro solo LEE y MUESTRA lo que el sistema de recordatorios ya programa (WorkManager + AlarmManager existentes); no reprogrames avisos ni cambies sus horas.
Tests: (1) programar un aviso crea un registro SCHEDULED; (2) enviarlo lo pasa a SENT; (3) tocarlo lo marca READ y baja el badge; (4) descartarlo lo marca DISMISSED; (5) la pantalla agrupa correctamente en las 3 secciones.

================================================================
PUNTO 5 — Log de errores y eventos en Ajustes (exportable) — SÍ, el log asíncrono viene al caso
================================================================
Sí, viene al caso, y es exactamente lo que hay que hacer: hoy NO existe un log de usuario. Lo único que hay es SecurityAuditLogger (data/security/SecurityAuditLogger.kt, 52 líneas): un object en memoria (máx. 100 eventos, se pierde al cerrar la app), SÍNCRONO (recordEvent escribe en el hilo que llama, sin Dispatchers.IO ni archivo), sin UI y sin exportación (getRecentEvents() no lo usa ninguna pantalla). Eso no sirve para diagnosticar un fallo.

Haz esto:
5a. Crea un AppLogger persistente y ASÍNCRONO: los eventos se encolan (por ejemplo con una cola concurrente o un Channel) y un único hilo/escritor en segundo plano (Dispatchers.IO o un HandlerThread) los escribe en un archivo de log en el almacenamiento privado (context.filesDir, por ejemplo app_log.txt), SIN bloquear jamás el hilo principal ni el hilo de la cámara/BD. Rotación: máximo 2 MB por archivo, conserva los últimos 2 archivos; nunca crezcas sin límite. Cada línea: timestamp ISO, nivel (DEBUG/INFO/WARN/ERROR), etiqueta (pantalla o módulo) y mensaje. No registres jamás contraseñas, claves API, tokens, ni contenido de la BD (reutiliza el sanitizado que ya tiene SecurityAuditLogger).
5b. Registra en el AppLogger los eventos que importan para diagnosticar: errores de apertura de BD y de promoción (punto 0), fallos de restauración, errores de WorkManager/AlarmManager, errores al guardar movimientos, errores de red de divisas y del Copiloto IA, y excepciones no controladas que lleguen al handler global si existe. Alimenta el AppLogger con los eventos de SecurityAuditLogger (que siga existiendo para seguridad, pero que sus eventos también queden en el archivo) o unifícalos; no dupliques dos sistemas de log separados.
5c. En Ajustes (SettingsScreen, DataAndSettingsScreens.kt:512-1747) añade una sección "Registro de errores y eventos" con: un visor simple de las últimas líneas del log (con scroll), botón "Exportar log" (comparte el archivo con ACTION_SEND + FileProvider, para que el usuario pueda enviártelo a ti para encontrar el fallo), botón "Limpiar log" (con confirmación), y un toggle "Registro detallado (DEBUG)" apagado por defecto. La exportación NO debe incluir el archivo de BD ni respaldos, solo el .txt del log.
5d. El log asíncrono NO es un lujo: es lo que evita que escribir el log ralentice la app o pierda eventos cuando falla algo. Si la escritura en disco falla, el logger no debe lanzar excepciones ni romper la app: lo registra en memoria y sigue.
Tests: (1) escribir 100 eventos desde varios hilos no bloquea el hilo principal y todos quedan en el archivo; (2) la rotación conserva como máximo 2 archivos; (3) exportar comparte solo el .txt; (4) el log nunca contiene una clave API ni una contraseña (prueba con un mensaje que las contenga y afirma que salen censuradas).

================================================================
CIERRE
================================================================
- Actualiza INFORME-CORRECCIONES.md con una sección "Ronda 4" con cada punto, archivos y líneas, y la salida real de los tests.
- No cambies el namespace (sigue com.example, decisión documentada) ni el applicationId.
- Si algún punto no se puede hacer tal como se pide (por ejemplo un límite de Android), implémentalo de la forma más cercana posible y EXPLÍCALO en el INFORME, no lo omitas en silencio.
- Cuando termines, el usuario traerá el ZIP para revisarlo antes de instalar, como siempre.
```
