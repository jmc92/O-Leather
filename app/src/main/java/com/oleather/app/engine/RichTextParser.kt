package com.oleather.app.engine

import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

internal object RichTextParser {
    fun parseAlign(el: Element): Int {
        val st = el.attr("style").lowercase()
        val al = el.attr("align").lowercase()
        val cls = el.className().lowercase()
        return when {
            el.tagName().equals("center", true) || el.parents()
                .any { it.tagName().equals("center", true) } || al == "center" || st.contains(
                Regex(
                    "text-align\\s*:\\s*center"
                )
            ) || cls.contains("center") -> 1

            al == "right" || st.contains(Regex("text-align\\s*:\\s*(right|end)")) -> 2
            else -> 0
        }
    }

    fun fromElement(root: Element): Pair<String, List<RichSpan>> {
        val sb = StringBuilder()
        val spans = mutableListOf<RichSpan>()
        fun walk(n: Node, b: Boolean, it: Boolean, u: Boolean, c: Boolean) {
            if (n is TextNode) {
                val raw = if (c) n.wholeText else n.text().replace(Regex("[\\s\u00A0]+"), " ")
                val norm =
                    if (!c && raw.startsWith(" ") && (sb.isEmpty() || sb.last() == ' ' || sb.last() == '\n')) raw.substring(
                        1
                    ) else raw
                if (norm.isEmpty()) return
                val s = sb.length
                sb.append(norm)
                val e = sb.length
                if ((b || it || u || c) && e > s) spans.add(RichSpan(s, e, b, it, u, c))
            } else if (n is Element) {
                val t = n.tagName().lowercase()
                val st = n.attr("style").lowercase()
                if (t == "br") {
                    sb.append('\n')
                    return
                }
                val nb =
                    b || t == "b" || t == "strong" || st.contains(Regex("font-weight\\s*:\\s*(bold|[6-9]00)"))
                val ni =
                    it || t == "i" || t == "em" || t == "cite" || t == "emphasis" || t == "dfn" || t == "var" || st.contains(
                        Regex("font-style\\s*:\\s*(italic|oblique)")
                    )
                val nu =
                    u || t == "u" || t == "ins" || st.contains(Regex("text-decoration[^;]*underline"))
                val nc =
                    c || t == "code" || t == "pre" || t == "tt" || t == "kbd" || t == "samp" || st.contains(
                        "monospace"
                    )
                for (ch in n.childNodes()) walk(ch, nb, ni, nu, nc)
            }
        }
        walk(root, false, false, false, false)
        val full = sb.toString()
        val lead = full.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
        val trimmed = full.trim()
        val adj = spans.mapNotNull {
            val s = (it.start - lead).coerceIn(0, trimmed.length)
            val e = (it.end - lead).coerceIn(0, trimmed.length)
            if (e > s) it.copy(start = s, end = e) else null
        }
        return trimmed to adj
    }

    fun fromMarkdown(src: String): Pair<String, List<RichSpan>> {
        val re = Regex("(\\*\\*(.+?)\\*\\*|\\*(.+?)\\*|`(.+?)`)")
        val sb = StringBuilder()
        val spans = mutableListOf<RichSpan>()
        var last = 0
        for (m in re.findAll(src)) {
            sb.append(src.substring(last, m.range.first))
            val s = sb.length
            when {
                m.groupValues[2].isNotEmpty() -> {
                    sb.append(m.groupValues[2])
                    spans.add(RichSpan(s, sb.length, bold = true))
                }

                m.groupValues[3].isNotEmpty() -> {
                    sb.append(m.groupValues[3])
                    spans.add(RichSpan(s, sb.length, italic = true))
                }

                m.groupValues[4].isNotEmpty() -> {
                    sb.append(m.groupValues[4])
                    spans.add(RichSpan(s, sb.length, code = true))
                }
            }
            last = m.range.last + 1
        }
        sb.append(src.substring(last))
        return sb.toString().trim() to spans
    }
}