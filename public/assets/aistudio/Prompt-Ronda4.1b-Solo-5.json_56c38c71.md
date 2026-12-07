# Prompt para AI Studio — Ronda 4.1b (solo el 5.json)


```
Lee el INFORME-CORRECCIONES.md, sección 6 (Ronda 4.1).

Problema: el informe afirma que el esquema Room v5 se regeneró con KSP (20,219 bytes, 664 líneas, identityHash b26511cb2bd693cfc6a7c7cf685f4dcb), pero el archivo app/schemas/com.example.data.local.FlujoControlDatabase/5.json que viene en el ZIP exportado tiene 0 bytes. El test r41_p1_version611_andSchema5JsonNonEmptyWithIdentityHash exige más de 1000 bytes y fallaría con este ZIP.

Haz SOLO esto, no toques ningún otro archivo de código:

1. Ejecuta ./gradlew :app:kspDebugKotlin --rerun-tasks para regenerar el esquema v5.
2. Persiste el archivo 5.json generado EXPLÍCITAMENTE en el índice de archivos del workspace (con la herramienta de escritura del workspace), como ya se hizo con el 4.json en la Ronda 2: el archivo generado por KSP en consola no queda registrado solo. Verifica con ls -l que 5.json tiene más de 1000 bytes y que su "version" es 5 y su identityHash coincide con el de FlujoControlDatabase_Impl.
3. Vuelve a correr ./gradlew testDebugUnitTest y confirma que el test r41_p1 pasa. Pega la salida real sin editarla.
4. Actualiza el INFORME-CORRECCIONES.md con una nota corta "Ronda 4.1b — 5.json persistido", con el tamaño real en bytes y el identityHash.
5. Exporta el ZIP y verifica ANTES de entregarlo que app/schemas/.../5.json viene no vacío dentro del ZIP.

No cambies versionCode ni versionName (siguen 5 / "6.1.1"). No toques nada más.
```
