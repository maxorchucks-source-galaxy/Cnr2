# Prompt para AI Studio — Respuesta rápida en la notificación (estilo WhatsApp) + ventana flotante transparente — FlujoControl Pro 6.1.2



```
Lee primero el INFORME-CORRECCIONES.md completo y el código que se cita en cada punto antes de tocar nada.

CONTEXTO (verificado en el código): la notificación permanente (QuickAddNotificationManager.kt) hoy tiene 3 acciones estándar (addAction: "＋ Ingreso", "＋ Gasto", "⇄ Transferir") que abren QuickMovementWidgetActivity, una Activity a pantalla completa con tema opaco (AndroidManifest.xml:43-48, theme Theme.MyApplication = DeviceDefault.NoActionBar, sin translucidez). No existe RemoteInput en todo el proyecto. No existe el concepto de "cuenta predeterminada" para acceso rápido. El usuario quiere lo mismo que responder un WhatsApp desde la notificación: escribir el monto ahí mismo, sin salir de la barra de notificaciones y sin que se abra la app.

Haz esto, en este orden:

1. Respuesta rápida en línea (RemoteInput) en la notificación permanente:
   1a. En QuickAddNotificationManager.kt, convierte las 3 acciones en acciones de respuesta en línea con androidx.core.app.RemoteInput (KEY_AMOUNT, etiqueta "Monto", sin choices fijos): al pulsar "＋ Gasto", "＋ Ingreso" o "⇄ Transferir" se despliega la caja de texto DENTRO de la notificación (como la respuesta de WhatsApp), el usuario escribe el monto y lo envía sin salir de la barra de notificaciones y sin abrir ninguna Activity.
   1b. Cada acción lleva un PendingIntent.getBroadcast a NotificationActionReceiver (que hoy solo maneja ACTION_NOTIFICATION_DISMISSED y ACTION_REFRESH_CURRENCY_WIDGET) con una acción nueva por tipo (por ejemplo ACTION_QUICK_ADD_REPLY) y el tipo de movimiento. El receiver lee el texto con RemoteInput.getResultsFromIntent, lo parsea con el parseo que ya existe (Money.parseDecimalInput: acepta "1500", "1,500.50", "$1500"), valida que sea mayor que $0 y crea el movimiento en segundo plano con dao.addMovementTransaction (el mismo que usa el formulario), SIN lanzar ninguna Activity. Al guardar, actualiza la propia notificación permanente con una confirmación breve ("Gasto de $1,500 guardado en [cuenta]") y registra en AppLogger. Si el monto es inválido o vacío, actualiza la notificación con el error ("Monto no válido, inténtalo de nuevo") y conserva las acciones para reintentarlo.
   1c. Conserva el toque en el cuerpo de la notificación abriendo la app (MainActivity), como hoy. Y conserva las 3 addAction estándar como respaldo para fabricantes que restrinjan RemoteInput (el comentario en QuickAddNotificationManager.kt:34 ya prevé ese respaldo).
   1d. Seguridad: si el bloqueo biométrico está activo, la respuesta en línea NO debe saltárselo: en ese caso las acciones abren el formulario rápido con biometría como hoy, y la notificación lo indica. Documenta esta regla en el INFORME.

2. La cuenta: por qué hace falta una predeterminada (y cómo se elige):
   En la barra de notificaciones Android NO permite desplegables ni selectores de cuenta: solo texto (RemoteInput) y botones. Por eso el flujo en línea usa CUENTAS PREDETERMINADAS que el usuario elige una sola vez en Ajustes (punto 3), no una selección en el momento. Si en ese momento quiere otra cuenta distinta, usa el formulario flotante (punto 4), que sí tiene selector.
   2a. Gasto e ingreso en línea: usan su cuenta predeterminada (gasto: cuenta líquida; ingreso: cuenta líquida).
   2b. Transferencia en línea: necesita DOS cuentas (origen y destino), así que usa un PAR predeterminado (origen → destino) elegido en Ajustes. Si el par no está configurado, o si origen == destino, la acción de transferir en línea NO inventa nada: abre el formulario flotante (punto 4) para elegirlas ahí.
   2c. Si la cuenta predeterminada no existe, está cancelada o no tiene saldo suficiente para el gasto (según la regla de sobregiro que ya existe), el receiver no crea el movimiento: actualiza la notificación con el motivo ("No tienes cuenta predeterminada para gastos. Configúrala en Ajustes.") y registra en AppLogger.

3. Ajustes de acceso rápido (nueva sección en SettingsScreen, DataAndSettingsScreens.kt, junto al toggle "Acceso rápido en notificaciones"):
   3a. Selectores con las cuentas líquidas reales del usuario: "Cuenta predeterminada para gastos", "Cuenta predeterminada para ingresos" y "Par predeterminado para transferencias (origen → destino)". Persisten en SharedPreferences (flujocontrol_native_prefs, por ejemplo pref_quick_add_expense_account, pref_quick_add_income_account, pref_quick_add_transfer_from, pref_quick_add_transfer_to). Valores iniciales sensatos: la primera cuenta líquida activa.
   3b. Un texto explicativo junto al toggle: "Desde la notificación puedes escribir el monto sin abrir la app. Se usará tu cuenta predeterminada; para elegir otra cuenta usa el formulario."
   3c. Al activar el toggle por primera vez sin cuentas predeterminadas configuradas, pide que las elija (o aplica los valores iniciales del punto 3a y lo indica).

4. Ventana flotante transparente (adiós al fondo negro):
   El formulario rápido (QuickMovementWidgetActivity) hoy es una Activity opaca a pantalla completa con un cuadro centrado sobre fondo negro. El usuario lo quiere como ventana flotante: fondo transparente y solo el recuadro, igual para la notificación y para los widgets (ambos usan esta misma Activity, así que un solo cambio cubre los dos).
   4a. Crea un estilo nuevo (por ejemplo Theme.MyApplication.FloatingDialog en themes.xml, o reusa el tema de diálogo existente si lo hay) con windowIsTranslucent = true, windowBackground = @android:color/transparent, windowIsFloating = true y windowNoTitle = true, y aplícalo a QuickMovementWidgetActivity en AndroidManifest.xml (sustituye Theme.MyApplication). El área fuera del recuadro debe dejar ver la pantalla de fondo (sin fondo negro); usa backgroundDimAmount = 0 (transparente total) o un dim muy leve si hace falta legibilidad, y EXPLÍCALO en el INFORME con el valor elegido.
   4b. El layout ya centra el cuadro (Box fillMaxSize, Center con MovementFormDialog en QuickMovementWidgetActivity): verifica que con el tema nuevo el cuadro queda centrado, con sus márgenes, y que tocar fuera del recuadro cierra la ventana sin guardar (y sin abrir la app completa). El teclado debe abrirse bien sobre la ventana flotante (windowSoftInputMode adjustResize ya está en el manifiesto, consérvalo).
   4c. No cambies el contenido del formulario ni su lógica de guardado (sigue usando dao.addMovementTransaction y refrescando widgets/notificación).

5. Tests: (1) la acción de gasto con RemoteInput "1500" crea UN movimiento EXPENSE de 1500_00L en la cuenta predeterminada sin lanzar ninguna Activity; (2) monto inválido ("abc" / "0" / vacío) no crea movimiento y actualiza la notificación con el error; (3) transferencia sin par predeterminado abre el formulario en vez de inventar cuentas; (4) con bloqueo biométrico activo, la acción en línea abre el formulario con biometría y no crea el movimiento directo; (5) la Activity del formulario declara el tema flotante translúcido en el manifiesto.
6. Actualiza INFORME-CORRECCIONES.md con una sección "Respuesta rápida en notificación + ventana flotante", con archivos y líneas, y la salida real de ./gradlew testDebugUnitTest (sin editar los pies de Gradle).

REGLAS GENERALES:
- No empieces de cero. No toques la lógica de dinero (centavos Long), ni las migraciones, ni el cifrado SQLCipher, ni la exportación, ni los pines de certificado.
- Sube versionCode a 7 y versionName a "6.1.3" en app/build.gradle.kts.
- No cambies el namespace (sigue com.example) ni el applicationId.
- Si algún punto no se puede hacer tal como se pide (por ejemplo un límite de Android para RemoteInput en notificaciones permanentes), implémentalo de la forma más cercana posible y EXPLÍCALO en el INFORME, no lo omitas en silencio.
- Cuando termines, el usuario traerá el ZIP para revisarlo antes de instalar, como siempre.
```
