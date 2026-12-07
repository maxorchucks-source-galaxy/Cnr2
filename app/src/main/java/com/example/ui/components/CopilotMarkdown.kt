package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp

/**
 * Parser nativo de Markdown a [AnnotatedString] para el Copiloto Financiero IA.
 * Soporta encabezados (`#`, `##`, `###`), **negritas** (`**texto**` / `__texto__`),
 * *cursivas* (`*texto*` / `_texto_`), ***negrita cursiva***, ~~tachado~~ (`~~texto~~`),
 * `código en línea` y viñetas normalizadas (`- ` / `* ` -> `• `).
 */
object CopilotMarkdownParser {

  fun parse(
    markdown: String,
    accentColor: Color = Color(0xFF38BDF8),
    codeBackground: Color = Color(0x26888888)
  ): AnnotatedString {
    if (markdown.isEmpty()) return AnnotatedString("")
    val lines = markdown.replace("\r\n", "\n").split("\n")

    return buildAnnotatedString {
      var inCodeFence = false
      lines.forEachIndexed { lineIdx, rawLine ->
        val trimmed = rawLine.trim()
        if (trimmed.startsWith("```")) {
          inCodeFence = !inCodeFence
          if (lineIdx < lines.lastIndex) append("\n")
          return@forEachIndexed
        }

        if (inCodeFence) {
          pushStyle(
            SpanStyle(
              fontFamily = FontFamily.Monospace,
              background = codeBackground,
              fontSize = 12.sp
            )
          )
          append(rawLine)
          pop()
          if (lineIdx < lines.lastIndex) append("\n")
          return@forEachIndexed
        }

        when {
          trimmed.startsWith("### ") -> {
            pushStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 14.sp, color = accentColor))
            appendInlineMarkdown(trimmed.removePrefix("### "), codeBackground)
            pop()
          }
          trimmed.startsWith("## ") -> {
            pushStyle(SpanStyle(fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = accentColor))
            appendInlineMarkdown(trimmed.removePrefix("## "), codeBackground)
            pop()
          }
          trimmed.startsWith("# ") -> {
            pushStyle(SpanStyle(fontWeight = FontWeight.Black, fontSize = 16.sp, color = accentColor))
            appendInlineMarkdown(trimmed.removePrefix("# "), codeBackground)
            pop()
          }
          trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
            val indent = rawLine.takeWhile { it == ' ' }.take(4)
            append(indent)
            pushStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accentColor))
            append("• ")
            pop()
            appendInlineMarkdown(trimmed.drop(2), codeBackground)
          }
          else -> {
            appendInlineMarkdown(rawLine, codeBackground)
          }
        }

        if (lineIdx < lines.lastIndex) append("\n")
      }
    }
  }

  private fun AnnotatedString.Builder.appendInlineMarkdown(
    line: String,
    codeBackground: Color
  ) {
    var i = 0
    val n = line.length
    while (i < n) {
      // 1. Inline code: `code`
      if (line[i] == '`') {
        val end = line.indexOf('`', i + 1)
        if (end > i + 1) {
          pushStyle(
            SpanStyle(
              fontFamily = FontFamily.Monospace,
              background = codeBackground,
              fontSize = 12.sp
            )
          )
          append(line.substring(i + 1, end))
          pop()
          i = end + 1
          continue
        }
      }

      // 2. Bold + Italic: ***text***
      if (line.startsWith("***", i)) {
        val end = line.indexOf("***", i + 3)
        if (end > i + 3) {
          pushStyle(SpanStyle(fontWeight = FontWeight.ExtraBold, fontStyle = FontStyle.Italic))
          appendInlineMarkdown(line.substring(i + 3, end), codeBackground)
          pop()
          i = end + 3
          continue
        }
      }

      // 3. Bold: **text** or __text__
      if (line.startsWith("**", i) || line.startsWith("__", i)) {
        val delim = line.substring(i, i + 2)
        val end = line.indexOf(delim, i + 2)
        if (end > i + 2) {
          pushStyle(SpanStyle(fontWeight = FontWeight.ExtraBold))
          appendInlineMarkdown(line.substring(i + 2, end), codeBackground)
          pop()
          i = end + 2
          continue
        }
      }

      // 4. Strikethrough: ~~text~~
      if (line.startsWith("~~", i)) {
        val end = line.indexOf("~~", i + 2)
        if (end > i + 2) {
          pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
          appendInlineMarkdown(line.substring(i + 2, end), codeBackground)
          pop()
          i = end + 2
          continue
        }
      }

      // 5. Italic: *text* (avoid matching standalone bullet or spaces right after *)
      if (line[i] == '*' && i + 1 < n && line[i + 1] != ' ' && line[i + 1] != '*') {
        val end = findClosingSingleMarker(line, '*', i + 1)
        if (end > i + 1) {
          pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
          appendInlineMarkdown(line.substring(i + 1, end), codeBackground)
          pop()
          i = end + 1
          continue
        }
      }

      // 6. Italic: _text_ (only on word boundaries so snake_case is preserved)
      if (line[i] == '_' && i + 1 < n && line[i + 1] != ' ' && line[i + 1] != '_' &&
        (i == 0 || !line[i - 1].isLetterOrDigit())
      ) {
        val end = findClosingSingleMarker(line, '_', i + 1)
        if (end > i + 1 && (end + 1 >= n || !line[end + 1].isLetterOrDigit())) {
          pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
          appendInlineMarkdown(line.substring(i + 1, end), codeBackground)
          pop()
          i = end + 1
          continue
        }
      }

      append(line[i])
      i++
    }
  }

  private fun findClosingSingleMarker(text: String, marker: Char, startIdx: Int): Int {
    var idx = startIdx
    while (idx < text.length) {
      if (text[idx] == marker) {
        val prevIsSpace = idx > startIdx && text[idx - 1] == ' '
        val nextIsSame = idx + 1 < text.length && text[idx + 1] == marker
        if (!prevIsSpace && !nextIsSame) {
          return idx
        }
      }
      idx++
    }
    return -1
  }
}
