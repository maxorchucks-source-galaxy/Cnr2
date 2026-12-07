# FlujoControl Pro 5.0 (Nativo Android — Kotlin + Jetpack Compose)

**FlujoControl Pro 5.0** es una aplicación nativa Android de contabilidad personal, liquidez inmediata, gestión de tarjetas de crédito, préstamos, MSI, metas de ahorro, presupuestos 50/30/20, mercado de divisas en tiempo real y copiloto financiero opcional.

---

## Arquitectura y Características Clave

1. **Contabilidad Exacta en Centavos (`Cents` / `Money`):**
   - Todas las entidades de Room (`AccountEntity`, `MovementEntity`, `ObligationEntity`, `BudgetEntity`, `GoalEntity`, `WishlistEntity`) almacenan importes como enteros de 64 bits (`Long` en centavos, columna SQLite `INTEGER`) y tasas porcentuales (APR/CAT) en puntos base (`1% = 100 bps`).
   - Los cálculos financieros de porcentaje, amortización francesa, interés compuesto y prorrateo operan con `BigDecimal` y `RoundingMode.HALF_EVEN` (redondeo bancario).

2. **Seguridad y Cifrado en Reposo:**
   - **Base de datos cifrada con SQLCipher AES-256 (`SupportFactory`)**: la clave aleatoria de 32 bytes se genera con `SecureRandom` y se resguarda dentro de `EncryptedSharedPreferences` respaldado por Android Keystore (`MasterKey.KeyScheme.AES256_GCM`). Si la base existente en `v3`/`v4` estaba en texto plano, se cifra en sitio de forma transparente con `sqlcipher_export`.
   - **Credenciales de IA cifradas por proveedor**: las claves de API (Gemini, DeepSeek, Claude, OpenAI) se configuran exclusivamente dentro de la app (**Ajustes → Copiloto IA**), se cifran con `EncryptedSharedPreferences` y **nunca** se incluyen en `.env`, `BuildConfig`, código fuente ni respaldos exportados.
   - **Respaldos cifrados `.flujo`**: exportación e importación autenticada con `PBKDF2WithHmacSHA256` (210,000 iteraciones, sal aleatoria de 16 bytes), `AES/GCM/NoPadding` (IV de 12 bytes) y firma `HMAC-SHA256` verificada en tiempo constante antes de descifrar.
   - **Bloqueo biométrico y protección de pantalla**: soporte de `BiometricPrompt` (`BIOMETRIC_STRONG or DEVICE_CREDENTIAL`) con bloqueo por inactividad configurable y `FLAG_SECURE` en multitarea.

3. **Fiabilidad, Recordatorios y Widget:**
   - **Camino único de recordatorios**: `WorkManager` (`ReminderNotificationWorker`) actúa como vía principal con respaldo exacto en `AlarmManager` (`setExactAndAllowWhileIdle`) y deduplicación por `(obligationId, periodKey)`.
   - **Widget sincronizado**: el widget de inicio muestra el saldo líquido disponible y el próximo compromiso por vencer, y registra movimientos usando las mismas transacciones `@Transaction` (`dao.addMovementTransaction`) que la aplicación principal.

4. **Accesibilidad y Material Design 3:**
   - 11 paletas de color × 3 modos (`Sistema`, `Claro`, `Oscuro tonal`, `AMOLED Puro`) verificadas matemáticamente para cumplir contraste **WCAG 2.1 AA (`≥ 4.5:1`)**.
   - Tipografía **Ubuntu** con pesos TTF reales (`Light 300`, `Regular 400`, `Medium 500`, `Bold 700`) y tamaño mínimo de `11.sp`.
   - Navegación con `NavHost` + `NavigationRail` adaptativo en pantallas anchas (`≥ 840.dp`).

---

## Compilación y Ejecución de Pruebas

### Requisitos
- JDK 11+
- Android SDK (`compileSdk 36`, `minSdk 24`)

### Comandos principales (usar `gradle`, no `./gradlew` en el contenedor)

- **Compilar APK Debug:**
  ```bash
  gradle :app:assembleDebug
  ```

- **Compilar APK Release (con R8 / minificación y shrinkResources activos):**
  ```bash
  gradle :app:assembleRelease
  ```

- **Ejecutar la suite completa de pruebas unitarias y Robolectric (Fases 0 a 4):**
  ```bash
  gradle :app:testDebugUnitTest
  ```

---

## Firma de Release y Gestión de Claves

- **Firma de Release:** El bloque `signingConfigs.release` en `app/build.gradle.kts` lee las variables de entorno `KEYSTORE_PATH`, `STORE_PASSWORD` y `KEY_PASSWORD` (con alias `upload`). Nunca almacenes contraseñas de keystore ni archivos `.jks` de producción en el control de versiones.
- **Claves de IA del usuario:** No se utiliza `.env` ni `BuildConfig` para claves de API. El usuario introduce su propia clave directamente en **Ajustes → Copiloto IA**, donde se almacena cifrada en `EncryptedSharedPreferences` y puede borrarse individualmente por proveedor o globalmente en cualquier momento.
