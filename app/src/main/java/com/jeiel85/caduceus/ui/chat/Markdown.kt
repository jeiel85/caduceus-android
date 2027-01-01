package com.jeiel85.caduceus.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.draw.drawBehind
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

  private val fence = Regex("^\\s*```.*$", RegexOption.MULTILINE)
  private val mdLink = Regex("\\[([^\\]\\n]+)]\\([^)\\s]*\\)")
  private val marks = Regex("\\*\\*|__|~~|[`*]")
  private val lead = Regex("^(#{1,6}\\s+|>\\s*|[-+]\\s+)")

  /** [src] as one plain line for a short preview (a quoted message): no markdown marks, link text only, lines joined. */
  fun plain(src: String): String = src.replace(fence, "").replace(mdLink, "$1").replace(marks, "")
    .lineSequence().map { it.trim().replace(lead, "") }.filter(String::isNotEmpty).joinToString(" ")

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

  /**
   * The address in a bare link as written in a sentence: without the full stop or comma that ends the
   * sentence, and without words attached to it ("https://a.example/x을 참고").
   */
  fun bareUrl(run: String): String {
    val ascii = run.indexOfFirst { it.code > 0x7E }.let { if (it < 0) run else run.substring(0, it) }
    return ascii.trimEnd { it in ".,;:!?'\"" }
  }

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
        else -> {
          val url = bareUrl(t)
          withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)))) { append(url) }
          append(t.substring(url.length))
        }
      }
      last = m.range.last + 1
    }
    append(text.substring(last))
  }
}

@Composable
fun MarkdownText(
  text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface,
  /** The reply is being written: the rail's light reaches the last word (ui/chat/WritingLight.kt). */
  writing: Boolean = false,
) {
  val blocks = remember(text) { MarkdownParser.parse(text) }
  val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest
  val link = MaterialTheme.colorScheme.primary
  val light = rememberWritingLight(writing)
  val body = MaterialTheme.typography.bodyLarge.copy(color = color)
  SelectionContainer(modifier) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
      blocks.forEachIndexed { at, b ->
        val last = light != null && at == blocks.lastIndex
        when (b) {
          is MdBlock.Heading -> Text(
            MarkdownParser.inline(b.text, codeBg, link),
            style = when (b.level) { 1 -> MaterialTheme.typography.titleLarge; 2 -> MaterialTheme.typography.titleMedium; else -> MaterialTheme.typography.titleSmall }.copy(color = color),
          )
          is MdBlock.Paragraph -> Text(MarkdownParser.inline(b.text, codeBg, link), if (last) light!!.on(0.dp) else Modifier, style = body, onTextLayout = { if (last) light!!.laid(it) })
          is MdBlock.Bullet -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            b.items.forEachIndexed { idx, item ->
              Row {
                val end = last && idx == b.items.lastIndex
                Text(if (b.ordered) "${idx + 1}." else "•", style = body.copy(color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.SemiBold), modifier = Modifier.width(if (b.items.size > 9 && b.ordered) 30.dp else 22.dp))
                Text(MarkdownParser.inline(item, codeBg, link), if (end) light!!.on(if (b.items.size > 9 && b.ordered) 30.dp else 22.dp) else Modifier, style = body, onTextLayout = { if (end) light!!.laid(it) })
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

/** Where the last layout put the rows and columns, read by the divider drawing in the same frame. */
private class TableGeometry {
  var colEdges = IntArray(0)
  var rowEdges = IntArray(0)
}

/**
 * Wide tables scroll sideways inside the bubble. Every cell of a column gets that column's width
 * (its widest cell, 48–260 dp), and every cell of a row that row's height, so the grid lines up.
 */
@Composable
private fun MdTable(t: MdBlock.Table, codeBg: Color, link: Color, color: Color) {
  val cell = MaterialTheme.typography.bodyMedium.copy(color = color)
  val line = MaterialTheme.colorScheme.outlineVariant
  val headerBg = MaterialTheme.colorScheme.surfaceContainerHigh
  val rows = remember(t) { listOf(t.header) + t.rows }
  val cols = t.header.size
  val geo = remember(t) { TableGeometry() }
  androidx.compose.foundation.layout.Box(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
      .horizontalScroll(rememberScrollState()),
  ) {
    androidx.compose.ui.layout.Layout(
      content = {
        rows.forEachIndexed { r, row ->
          row.forEach { text ->
            Text(
              MarkdownParser.inline(text, codeBg, link),
              style = if (r == 0) cell.copy(fontWeight = FontWeight.SemiBold) else cell,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
          }
        }
      },
      modifier = Modifier.drawBehind {
        if (geo.rowEdges.size < 2) return@drawBehind
        drawRect(headerBg, size = androidx.compose.ui.geometry.Size(size.width, geo.rowEdges[1].toFloat()))
        val stroke = 1.dp.toPx()
        for (i in 1 until geo.rowEdges.size - 1) {
          val y = geo.rowEdges[i].toFloat()
          drawLine(line, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), stroke)
        }
        for (i in 1 until geo.colEdges.size - 1) {
          val x = geo.colEdges[i].toFloat()
          drawLine(line, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height), stroke)
        }
      },
    ) { measurables, _ ->
      val minW = 48.dp.roundToPx()
      val maxW = 260.dp.roundToPx()
      val widths = IntArray(cols) { c ->
        rows.indices.maxOf { r -> measurables[r * cols + c].maxIntrinsicWidth(androidx.compose.ui.unit.Constraints.Infinity).coerceIn(minW, maxW) }
      }
      val placeables = measurables.mapIndexed { i, m -> m.measure(androidx.compose.ui.unit.Constraints.fixedWidth(widths[i % cols])) }
      val heights = IntArray(rows.size) { r -> (0 until cols).maxOf { c -> placeables[r * cols + c].height } }
      geo.colEdges = IntArray(cols + 1).also { e -> for (c in 0 until cols) e[c + 1] = e[c] + widths[c] }
      geo.rowEdges = IntArray(rows.size + 1).also { e -> for (r in rows.indices) e[r + 1] = e[r] + heights[r] }
      layout(geo.colEdges.last(), geo.rowEdges.last()) {
        placeables.forEachIndexed { i, p -> p.place(geo.colEdges[i % cols], geo.rowEdges[i / cols]) }
      }
    }
  }
}
