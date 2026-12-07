# Prompt para AI Studio — Ronda 4.1 FlujoControl Pro 6.1
# Correcciones: exportar JSON, log del fallo, botones visibles en la notificación, 5.json real


```
Lee primero el INFORME-CORRECCIONES.md completo (Fases 0-6, Rondas 2, 3 y 4) y el código que se cita en cada punto antes de tocar nada.

REGLAS GENERALES:
- No empieces de cero. No toques la lógica de dinero (centavos Long, addMovementTransaction), ni la migración 3→4, ni el cifrado SQLCipher.
- No borres ningún archivo de BD ni de respaldo en ningún caso.
- Cada corrección debe tener su test y su fila en el INFORME con archivo:línea.
- Sube versionCode a 5 y versionName a "6.1.1" en app/build.gradle.kts. Pega la salida REAL de ./gradlew testDebugUnitTest (sin editar los pies de Gradle; si la corrida es incremental, dilo explícitamente).

================================================================
PUNTO 1 — Regenerar el 5.json real (obligatorio, hazlo primero)
================================================================
El ZIP 9.0 trae app/schemas/com.example.data.local.FlujoControlDatabase/5.json VACÍO (0 bytes), aunque el informe afirma que se generó y el propio test r4_version61_andSchema5JsonPresent exige que contenga "version": 5, isCutoffNotice y notification_logs. Regenera el esquema real con una build de Room (./gradlew :app:kspDebugKotlin o assembleDebug) y verifica que 5.json existe, no está vacío y su identityHash coincide con el de la BD v5. Después vuelve a correr ./gradlew testDebugUnitTest y confirma que el test de esquema pasa. No edites el 5.json a mano: debe ser el generado por Room.

================================================================
PUNTO 2 — Exportar JSON: que el fallo quede registrado y que haya otra vía para sacarlo
================================================================
Problema real del usuario: al exportar el respaldo JSON, con o sin contraseña, aparece "No se pudo abrir el selector de archivos" (MainActivity.kt:920). El fallo ocurre al lanzar el selector del sistema (SAF ACTION_CREATE_DOCUMENT en saveDocumentFile, MainActivity.kt:909-924), ANTES de elegir destino, y el catch (_: Exception) traga la excepción sin registrarla: por eso el log no tiene nada.

2a. En el catch de saveDocumentFile (MainActivity.kt:917-921), captura la excepción con nombre y regístrala con AppLogger.e (con el tipo de excepción y el mensaje) y con SecurityAuditLogger.record. Haz lo mismo en el catch del launcher de restaurar (onPickBackupJsonFile, MainActivity.kt:754-758). Añade también un evento de AppLogger cuando el usuario cancela el selector (resultCode != RESULT_OK) y cuando la exportación empieza y termina con éxito.
2b. Antes del launch(), haz un pre-chequeo con intent.resolveActivity(packageManager) (el patrón ya existe en HardenedSecurityUtils.kt:117). Si es nulo, muestra un mensaje específico ("Tu teléfono no tiene un gestor de archivos disponible para elegir dónde guardar. Prueba con la opción Compartir respaldo.") y registra el evento en AppLogger.
2c. Alternativa que NO dependa del selector de archivos: añade en la pantalla de Datos (DataAndSettingsScreens.kt, junto a "Exportar JSON") la opción "Compartir respaldo" que guarde el JSON (con o sin cifrado, igual que la exportación actual) en un archivo temporal del almacenamiento privado y lo comparta con ACTION_SEND + FileProvider, exactamente como ya hace la exportación del log (AppLogger.createShareLogIntent). Para eso amplía res/xml/file_paths.xml con una ruta para respaldos (hoy solo permite logs/); la ruta debe ser solo para ese archivo temporal, nunca para la BD ni para respaldos automáticos. Aplica lo mismo a Exportar CSV y al informe HTML si usan el mismo saveDocumentFile().
2d. Cambia el launcher de exportar a ActivityResultContracts.CreateDocument() si es posible sin romper el flujo de restaurar (que usa OpenDocument()), o deja constancia en el INFORME de por qué se mantiene StartActivityForResult.
Tests: (1) simular que resolveActivity es nulo y afirmar que se registra el evento y se muestra el mensaje específico; (2) simular que launch() lanza ActivityNotFoundException y afirmar que queda en AppLogger; (3) la opción Compartir respaldo genera un intent ACTION_SEND con el JSON y no usa el selector.

================================================================
PUNTO 3 — Que la migración deje constancia (para aclarar lo de "se me movieron los datos")
================================================================
Contexto: el usuario instaló la 6.1 y sintió que una cantidad de movimientos "se movió". La migración 4→5 (FlujoControlDatabase.kt:312-335) no toca movimientos, cuentas ni saldos, y lo que cambió es solo lo que se MUESTRA: el corte ya no se resta en Proy. 14d, vencidos, calendario ni digest (FinancialEngine.kt:1412-1430, CalendarScreen.kt:716-719). Pero no hay forma de comprobarlo después, porque la migración no deja constancia.

3a. En la migración 4→5 (y en todas las migraciones futuras), antes y después de migrar, registra en AppLogger: número de movimientos, suma de importes por cuenta, saldos de cuentas y número de obligaciones, con un resumen "Migración 4→5: N movimientos, suma $X, M cuentas, sin cambios en importes". Si algún conteo cambiara, registra ERROR con el detalle.
3b. Añade un test de migración 4→5 con una BD de prueba con movimientos y cuentas que afirme que, tras migrar, el número de movimientos, las sumas por cuenta y los saldos son EXACTAMENTE los mismos que antes, y que solo cambia la marca isCutoffNotice de las obligaciones de corte.
3c. No cambies el comportamiento de visualización del corte: que siga sin restarse en Proy. 14d ni vencidos. Solo deja constancia.

================================================================
PUNTO 4 — Log: que registre los fallos de exportar y que el visor no se quede corto
================================================================
4a. Lo del punto 2a cubre el fallo de exportar. Además, registra en AppLogger los fallos de exportBackupJsonAsync / exportCsvAsync / exportEncryptedBackupAsync (MainViewModel.kt:2681-2730) y cualquier excepción en los launchers de documentos.
4b. El visor del log en Ajustes (DataAndSettingsScreens.kt:1833-1998) lee 150 líneas pero solo muestra 60 (línea 1919), y readRecentLines() hace I/O síncrono en remember{} durante la composición (:1837-1839). Muestra al menos 150 líneas (o pagina con "Cargar más"), y mueve la lectura a un hilo en segundo plano (por ejemplo LaunchedEffect + withContext(Dispatchers.IO)). Quita el flushForTests(1500) del hilo principal en la exportación del log (AppLogger ~300): nunca esperes hasta 1,5 s en el onClick en producción.
4c. Añade al subtítulo de la sección de log en Ajustes una línea que diga qué registra el log (errores de BD, exportación, recordatorios, etc.) para que el usuario sepa dónde buscar.
Tests: (1) el visor muestra las líneas leídas sin bloquear el hilo principal; (2) un fallo de exportar queda en el archivo de log.

================================================================
PUNTO 5 — Notificación permanente: que los botones se vean SIN desplegar
================================================================
Problema real del usuario: la notificación permanente sí tiene los botones "＋ Gasto" y "⇄ Transferir" (QuickAddNotificationManager.kt:170-174, addAction), pero Android solo los muestra en la vista DESPLEGADA de la notificación. El usuario tocó el cuerpo de la notificación y le abrió la app completa (MainActivity), y concluyó que no funcionaba. Además el canal es IMPORTANCE_LOW y silencioso, así que en muchos teléfonos aparece minimizada y hay que desplegarla incluso dos veces.

5a. Haz que los botones se vean sin desplegar: usa una vista personalizada (RemoteViews) para la notificación permanente, con el saldo y DOS botones visibles directamente en la fila colapsada: "＋ Gasto" y "⇄ Transferir", cableados a los mismos PendingIntent que ya existen (QuickMovementWidgetActivity con EXTRA_MOVEMENT_TYPE EXPENSE / TRANSFER). Si la vista personalizada no se puede mostrar en algún dispositivo, conserva los addAction estándar como respaldo.
5b. Añade una tercera acción/botón "＋ Ingreso" (mismo flujo, EXTRA_MOVEMENT_TYPE INCOME) para que la notificación tenga las mismas 3 opciones que el widget.
5c. En Ajustes, junto al toggle "Acceso rápido en notificaciones" (quick_add_notification_switch, DataAndSettingsScreens.kt:1498), añade un texto que diga: "Despliega la notificación para ver los botones, o usa los botones directos. Tocar la notificación abre la app." Y cuando setEnabled()/refreshIfEnabled() (QuickAddNotificationManager.kt:53-95) no publiquen la notificación por falta del permiso POST_NOTIFICATIONS o por notificaciones desactivadas, NO falles en silencio: registra el motivo en AppLogger y muestra un aviso al usuario (Toast) que diga qué falta activar.
5d. El formulario rápido (QuickMovementWidgetActivity) sigue abriendo el formulario pequeño centrado como hoy; no lo conviertas en la app completa. Al guardar un movimiento desde ahí, la notificación permanente debe actualizar su saldo.
Tests: (1) la notificación tiene vista personalizada con los 3 botones y sus PendingIntent correctos; (2) sin permiso de notificaciones, activar el toggle registra el motivo y avisa al usuario; (3) guardar un gasto desde el formulario rápido actualiza el saldo de la notificación.

================================================================
PUNTO 6 — Mensaje de RecoveredOnly (detalle de la Ronda 3)
================================================================
El texto de RecoveredOnly (FlujoControlDatabase.kt:614-618) debe incluir el aviso literal: "vuelve a restaurar tras reiniciar". Y si el fallo ocurre después de mover los archivos a la primaria, el mensaje no debe decir "archivo de recuperación ya no disponible" (los datos ya están en la primaria): distingue ambos casos con mensajes correctos.
Test: uno por cada caso.

================================================================
CIERRE
================================================================
- Actualiza INFORME-CORRECCIONES.md con una sección "Ronda 4.1" con cada punto, archivos y líneas, y la salida real de los tests.
- No cambies el namespace (sigue com.example) ni el applicationId.
- Si algún punto no se puede hacer tal como se pide (por ejemplo un límite de Android para la vista personalizada), implémentalo de la forma más cercana posible y EXPLÍCALO en el INFORME, no lo omitas en silencio.
- Cuando termines, el usuario traerá el ZIP para revisarlo antes de instalar, como siempre.
```
