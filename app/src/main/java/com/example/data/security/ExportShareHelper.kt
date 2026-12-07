package com.example.data.security

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/**
 * Ronda 4.1 Punto 2c:
 * Vía alternativa de exportación que NO depende del selector de archivos SAF (ACTION_CREATE_DOCUMENT).
 * Escribe un archivo temporal únicamente en `filesDir/shared_exports/` (ruta acotada en `file_paths.xml`,
 * nunca la base de datos ni los respaldos automáticos) y construye un `Intent.ACTION_SEND` con `FileProvider`.
 */
object ExportShareHelper {

  const val SHARED_EXPORTS_DIR_NAME = "shared_exports"

  fun sanitizeFileName(rawName: String, fallbackName: String = "flujocontrol_export.json"): String {
    val base = File(rawName).name
      .replace(Regex("[^A-Za-z0-9._-]"), "_")
      .trim('.')
    return base.ifBlank { fallbackName }.take(120)
  }

  fun getSharedExportsDir(context: Context): File {
    return File(context.applicationContext.filesDir, SHARED_EXPORTS_DIR_NAME)
  }

  fun writeTempShareFile(context: Context, fileName: String, content: String): File {
    val dir = getSharedExportsDir(context)
    if (!dir.exists() && !dir.mkdirs()) {
      throw IllegalStateException("No se pudo crear el directorio temporal para compartir")
    }
    // Limpiar archivos temporales previos dentro de shared_exports/ únicamente
    dir.listFiles()?.forEach { existing ->
      if (existing.isFile) {
        existing.delete()
      }
    }
    val safeName = sanitizeFileName(fileName)
    val tempFile = File(dir, safeName)
    tempFile.writeText(content, Charsets.UTF_8)
    return tempFile
  }

  fun createShareDocumentIntent(
    context: Context,
    fileName: String,
    content: String,
    mimeType: String,
    subject: String? = null
  ): Intent? {
    val appContext = context.applicationContext
    AppLogger.initialize(appContext)
    return try {
      val file = writeTempShareFile(appContext, fileName, content)
      val authority = "${appContext.packageName}.fileprovider"
      val uri = FileProvider.getUriForFile(appContext, authority, file)
      AppLogger.i("ShareExport", "Archivo temporal listo para compartir: ${file.name} ($mimeType, ${content.length} chars)")
      Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_SUBJECT, subject ?: "FlujoControl Pro — ${file.name}")
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
    } catch (e: Exception) {
      AppLogger.e("ShareExport", "Error al preparar archivo temporal para compartir ($fileName)", e)
      SecurityAuditLogger.record(
        "SHARE_EXPORT_PREP_ERR",
        "Fallo al preparar compartir $fileName: ${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}"
      )
      null
    }
  }

  fun launchShareChooser(
    context: Context,
    shareIntent: Intent,
    chooserTitle: String = "Compartir archivo de FlujoControl Pro"
  ): Boolean {
    return try {
      val chooser = Intent.createChooser(shareIntent, chooserTitle)
      if (shareIntent.resolveActivity(context.packageManager) == null &&
        chooser.resolveActivity(context.packageManager) == null
      ) {
        AppLogger.w("ShareExport", "resolveActivity nulo al consultar hoja de compartir; intentando abrir chooser directamente")
      }
      context.startActivity(chooser)
      AppLogger.i("ShareExport", "Hoja de compartir lanzada correctamente (${shareIntent.type})")
      true
    } catch (e: ActivityNotFoundException) {
      AppLogger.w("ShareExport", "No hay aplicación disponible en el dispositivo para compartir (${shareIntent.type})", e)
      SecurityAuditLogger.record("SHARE_EXPORT_NO_APP", "Sin aplicación receptora para compartir (${shareIntent.type})")
      Toast.makeText(
        context,
        "No se encontró una aplicación disponible para compartir este archivo.",
        Toast.LENGTH_LONG
      ).show()
      false
    } catch (e: Exception) {
      AppLogger.e("ShareExport", "Fallo al lanzar hoja de compartir (${e.javaClass.simpleName})", e)
      SecurityAuditLogger.record(
        "SHARE_EXPORT_LAUNCH_ERR",
        "Fallo al compartir: ${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}"
      )
      Toast.makeText(
        context,
        "No se pudo abrir la hoja para compartir el archivo.",
        Toast.LENGTH_LONG
      ).show()
      false
    }
  }
}
