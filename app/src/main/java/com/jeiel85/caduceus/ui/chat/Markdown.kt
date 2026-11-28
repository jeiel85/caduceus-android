package com.jeiel85.caduceus.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.jeiel85.caduceus.ui.theme.Mono

/** Markdown blocks the agent commonly produces. Deliberately small: GFM tables yes, HTML no (rendered as text). */
sealed interface MdBlock {
  data class Heading(val level: Int, val text: String) : MdBlock
  data class Paragraph(val text: String) : MdBlock
  data class Bullet(val items: List<String>, val ordered: Boolean) : MdBlock
  data class Quote(val text: String) : MdBlock
  data class Code(val lang: String, val code: String) : MdBlock
  data object Rule : MdBlock
  /** A GFM pipe table; rows are padded to the header's column count. */
  data class Table(val header: List<String>, val rows: List<List<String>>) : MdBlock
}

object MarkdownParser {
  private val ordered = Regex("^\\s*\\d+[.)]\\s+(.*)")
  private val bullet = Regex("^\\s*[-*+]\\s+(.*)")
  private val heading = Regex("^(#{1,6})\\s+(.*)")
  private val tableRule = Regex("^\\|?\\s*:?-{3,}:?\\s*(\\|\\s*:?-{3,}:?\\s*)*\\|?$")

  /** `| a | b |` → [a, b]; a `\\|` stays a literal pipe inside a cell. */
  internal fun cells(line: String): List<String> {
    val t = line.trim().removePrefix("|").let { if (it.endsWith("|") && !it.endsWith("\\|")) it.dropLast(1) else it }
    return t.split(Regex("(?<!\\\\)\\|")).map { it.trim().replace("\\|", "|") }
  }

  fun parse(src: String): List<MdBlock> {
    val out = mutableListOf<MdBlock>()
    val lines = src.replace("\r\n", "\n").split('\n')
    var i = 0
    val para = StringBuilder()
    fun flushPara() { if (para.isNotBlank()) out += MdBlock.Paragraph(para.toString().trim()); para.clear() }
    while (i < lines.size) {
      val line = lines[i]
      val trimmed = line.trim()
      when {
        trimmed.startsWith("```") -> {
          flushPara()
          val lang = trimmed.removePrefix("```").trim()
          val code = StringBuilder()
          i++
          while (i < lines.size && !lines[i].trim().startsWith("```")) { code.appendLine(lines[i]); i++ }
          out += MdBlock.Code(lang, code.toString().trimEnd('\n'))
        }
        trimmed.isEmpty() -> flushPara()
        trimmed.contains('|') && i + 1 < lines.size && lines[i + 1].contains('|') && tableRule.matches(lines[i + 1].trim()) -> {
          flushPara()
          val header = cells(trimmed)
          i += 2
          val rows = mutableListOf<List<String>>()
          while (i < lines.size && lines[i].trim().let { it.isNotEmpty() && it.contains('|') }) {
            val r = cells(lines[i])
            rows += List(header.size) { c -> r.getOrElse(c) { "" } }
            i++
          }
          out += MdBlock.Table(header, rows); continue
        }
        heading.matches(trimmed) -> {
          flushPara(); val m = heading.find(trimmed)!!
          out += MdBlock.Heading(m.groupValues[1].length, m.groupValues[2].trim())
        }
        trimmed == "---" || trimmed == "***" || trimmed == "___" -> { flushPara(); out += MdBlock.Rule }
        trimmed.startsWith(">") -> {
          flushPara()
          val q = StringBuilder()
          while (i < lines.size && lines[i].trim().startsWith(">")) { q.appendLine(lines[i].trim().removePrefix(">").trim()); i++ }
          out += MdBlock.Quote(q.toString().trim()); continue
        }
        bullet.matches(line) || ordered.matches(line) -> {
          flushPara()
          val isOrdered = ordered.matches(line)
          val items = mutableListOf<String>()
          while (i < lines.size) {
            val m = (if (isOrdered) ordered else bullet).find(lines[i])
            if (m != null) items += m.groupValues[1]
            else if (lines[i].isNotBlank() && lines[i].startsWith("  ") && items.isNotEmpty()) items[items.lastIndex] += " " + lines[i].trim()
            else break
            i++
          }
          out += MdBlock.Bullet(items, isOrdered); continue
        }
        else -> { if (para.isNotEmpty()) para.append('\n'); para.append(line) }
      }
      i++
    }
    flushPara()
    return out
  }

  private val inline = Regex("(`[^`]+`)|(\\*\\*[^*]+\\*\\*)|(__[^_]+__)|(\\*[^*\\s][^*]*\\*)|(\\[[^\\]]+\\]\\((https?://[^)\\s]+)\\))|(https?://[^\\s)]+)")

  fun inline(text: String, codeBg: Color, linkColor: Color): AnnotatedString = buildAnnotatedString {
    var last = 0
    for (m in inline.findAll(text)) {
      append(text.substring(last, m.range.first))
      val t = m.value
      when {
        t.startsWith("`") -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) { append(" ${t.trim('`')} ") }
        t.startsWith("**") || t.startsWith("__") -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(t.substring(2, t.length - 2)) }
        t.startsWith("*") -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(t.substring(1, t.length - 1)) }
        t.startsWith("[") -> {
          val label = t.substring(1, t.indexOf("]("))
          val url = m.groupValues[6]
          withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)))) { append(label) }
        }
        else -> withLink(LinkAnnotation.Url(t, TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)))) { append(t) }
      }
      last = m.range.last + 1
    }
    append(text.substring(last))
  }
}

@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
  val blocks = remember(text) { MarkdownParser.parse(text) }
  val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest
  val link = MaterialTheme.colorScheme.primary
  val body = MaterialTheme.typography.bodyLarge.copy(color = color)
  SelectionContainer(modifier) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      blocks.forEach { b ->
        when (b) {
          is MdBlock.Heading -> Text(
            MarkdownParser.inline(b.text, codeBg, link),
            style = when (b.level) { 1 -> MaterialTheme.typography.titleLarge; 2 -> MaterialTheme.typography.titleMedium; else -> MaterialTheme.typography.titleSmall }.copy(color = color),
          )
          is MdBlock.Paragraph -> Text(MarkdownParser.inline(b.text, codeBg, link), style = body)
          is MdBlock.Bullet -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            b.items.forEachIndexed { idx, item ->
              Row {
                Text(if (b.ordered) "${idx + 1}." else "•", style = body.copy(color = MaterialTheme.colorScheme.primary), modifier = Modifier.width(22.dp))
                Text(MarkdownParser.inline(item, codeBg, link), style = body)
              }
            }
          }
          is MdBlock.Quote -> Row(Modifier.fillMaxWidth()) {
            Text("▍", color = MaterialTheme.colorScheme.secondary, style = body)
            Text(MarkdownParser.inline(b.text, codeBg, link), style = body.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
          }
          is MdBlock.Code -> Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(12.dp),
          ) {
            if (b.lang.isNotEmpty()) Text(b.lang, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
            Text(b.code, style = Mono.copy(color = MaterialTheme.colorScheme.onSurface), modifier = Modifier.horizontalScroll(rememberScrollState()))
          }
          MdBlock.Rule -> Text("— — —", color = MaterialTheme.colorScheme.outline, style = body)
          is MdBlock.Table -> MdTable(b, codeBg, link, color)
        }
      }
    }
  }
}

/** Wide tables scroll sideways inside the bubble; each column is as wide as its widest cell. */
@Composable
private fun MdTable(t: MdBlock.Table, codeBg: Color, link: Color, color: Color) {
  val cell = MaterialTheme.typography.bodyMedium.copy(color = color)
  val line = MaterialTheme.colorScheme.outlineVariant
  androidx.compose.foundation.layout.Box(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
      .horizontalScroll(rememberScrollState()),
  ) {
    Column(Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max)) {
      (listOf(t.header) + t.rows).forEachIndexed { r, row ->
        Row(
          Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min)
            .background(if (r == 0) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent),
        ) {
          row.forEachIndexed { c, text ->
            if (c > 0) androidx.compose.foundation.layout.Box(Modifier.width(1.dp).fillMaxHeight().background(line))
            Text(
              MarkdownParser.inline(text, codeBg, link),
              style = if (r == 0) cell.copy(fontWeight = FontWeight.SemiBold) else cell,
              modifier = Modifier.widthIn(min = 48.dp, max = 260.dp).padding(horizontal = 10.dp, vertical = 6.dp),
            )
          }
        }
        if (r < t.rows.size) androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(1.dp).background(line))
      }
    }
  }
}
