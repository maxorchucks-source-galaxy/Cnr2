# Prompt para AI Studio — Ronda 4.2 FlujoControl Pro 6.1.1
# Arreglar DeepSeek: pines de certificado desactualizados + mensajes de error honestos



```
Lee primero el INFORME-CORRECCIONES.md completo y el código que se cita en cada punto antes de tocar nada.

PROBLEMA (confirmado por el log real del usuario, no es teoría):
Al probar la conexión con DeepSeek, la app registra:
"SSLPeerUnverifiedException: Certificate pinning failure!"
La cadena real que presenta hoy api.deepseek.com es:
- Hoja: sha256/oZ5/lkiQN2drjggEEnNXCIk0xiU/nJEx/+WKUJsllwI= CN=*.deepseek.com
- Intermedia: sha256/v9ynqV4bb3tgtzvRDPip5WM67mIqDACOWO+xCSIrJL4= CN=Amazon RSA 2048 S24, O=Amazon, C=US
- Raíz: sha256/++MBgDH5WGvL9Bcn5Be30cRcL0f5O+NyoXuWtQdX1aI= CN=Amazon Root CA 1, O=Amazon, C=US
Los pines fijados en HardenedSecurityUtils.kt para api.deepseek.com son otros tres (ISRG Root X1, DigiCert G2, GlobalSign) y NINGUNO coincide con la cadena actual. Por eso la app rechaza la conexión antes de enviar la llave: la llave del usuario no es el problema y el internet tampoco. Google funciona porque sus pines sí coinciden con su cadena.

Haz esto, en este orden:

1. Actualiza los pines de api.deepseek.com en HardenedSecurityUtils.kt (HardenedNetworkClient.certificatePinner): añade los dos pines de la cadena real del log:
   - Intermedia Amazon RSA 2048 S24: sha256/v9ynqV4bb3tgtzvRDPip5WM67mIqDACOWO+xCSIrJL4=
   - Raíz Amazon Root CA 1: sha256/++MBgDH5WGvL9Bcn5Be30cRcL0f5O+NyoXuWtQdX1aI=
   NO fijes el pin de la hoja (oZ5/lkiQN2drjggEEnNXCIk0xiU/nJEx/+WKUJsllwI=): la hoja rota cada 60-90 días y volvería a romperse. Fija intermedia + raíz, como dice el plan de rotación ya documentado en el archivo. Conserva los tres pines anteriores como alternativas por si DeepSeek vuelve a cambiar de CA (no hacen daño: el pinning exige que AL MENOS UNO coincida). Actualiza el comentario del archivo para que diga que DeepSeek usa Amazon (Amazon RSA 2048 S24 + Amazon Root CA 1), no Let's Encrypt/DigiCert/GlobalSign.
2. Verifica también los pines de los otros tres proveedores (generativelanguage.googleapis.com, api.openai.com, api.anthropic.com) contra sus cadenas reales actuales: si alguno tampoco coincide con la cadena que presenta hoy ese dominio, actualízalo igual (intermedia + raíz, nunca solo la hoja) y documenta en el INFORME qué cambió y con qué valores. Si no puedes comprobar la cadena en vivo desde AI Studio, dilo explícitamente en el INFORME por proveedor, no inventes hashes.
3. Mensajes de error honestos en testGeminiConnection (MainViewModel.kt:2035-2078): hoy CUALQUIER excepción se convierte en "No se pudo conectar con $prov. Verifica tu API Key o conexión a internet.", lo que esconde la causa real. Distingue al menos estos casos y muestra el mensaje específico al usuario (además de seguir registrándolo en AppLogger con la excepción completa, como ya hace):
   - SSLPeerUnverifiedException / Certificate pinning failure → "No se pudo verificar el certificado de $prov. Los certificados fijados en la app están desactualizados; hay que actualizarlos."
   - HTTP 401 → "La API Key de $prov no es válida o está vencida. Revísala en Ajustes."
   - HTTP 402 → "Tu cuenta de $prov no tiene saldo/créditos."
   - HTTP 429 → "El proveedor $prov está limitando las peticiones. Inténtalo más tarde."
   - Timeout / UnknownHostException / ConnectException → "No se pudo conectar con $prov. Revisa tu conexión a internet."
   - Cualquier otro → "No se pudo conectar con $prov (error: <tipo de excepción>). Revisa el log en Ajustes para el detalle."
   Aplica lo mismo al camino que usa el Copiloto en uso normal (callAiProviderEndpoint), no solo al botón de probar conexión.
4. Tests: (1) un test que afirme que el CertificatePinner de HardenedNetworkClient contiene los dos pines nuevos de Amazon para api.deepseek.com; (2) un test que simule una SSLPeerUnverifiedException en la prueba de conexión y afirme que el mensaje que recibe el usuario menciona el certificado y NO dice "conexión a internet"; (3) un test que simule HTTP 401 y afirme que el mensaje menciona la llave inválida.
5. Actualiza INFORME-CORRECCIONES.md con una sección "Ronda 4.2 — Pines DeepSeek", con los pines antiguos y nuevos, la evidencia del log (cadena real) y la salida real de ./gradlew testDebugUnitTest (sin editar los pies de Gradle).

REGLAS:
- No toques la lógica de dinero, ni las migraciones, ni el cifrado SQLCipher, ni la exportación.
- No cambies versionCode ni versionName en esta ronda (siguen 5 / "6.1.1") salvo que AI Studio lo considere necesario; si los cambia, que lo diga en el INFORME.
- No inventes hashes de certificados: usa solo los del log del usuario (arriba) y, para los otros proveedores, solo valores comprobados en vivo o declara que no se pudieron comprobar.
- Cuando termines, el usuario traerá el ZIP para revisarlo antes de instalar, como siempre.
```
