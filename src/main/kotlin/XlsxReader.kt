package udgu.dev.nerei.schedule

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory

internal object XlsxReader {
    private const val THEME_MARK = "#THEME"

    fun read(bytes: ByteArray): XSheet {
        val parts = HashMap<String, ByteArray>()
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (!e.isDirectory && (e.name.endsWith(".xml") || e.name.endsWith(".rels"))) parts[e.name.removePrefix("/")] = z.readBytes()
                }
            }
        } catch (e: java.io.IOException) {
            throw BadFileException("повреждённый файл xlsx: ${e.message}")
        }
        val wb = parts["xl/workbook.xml"] ?: throw BadFileException("в xlsx нет xl/workbook.xml")

        var sheetName = ""
        var sheetRid: String? = null
        sax(wb) { name, a ->
            if (name == "sheet" && sheetRid == null) {
                sheetName = a.getValue("name") ?: ""
                sheetRid = a.getValue("r:id") ?: (0 until a.length).firstOrNull { a.getQName(it).endsWith(":id") }?.let { a.getValue(it) }
            }
        }
        var target: String? = null
        parts["xl/_rels/workbook.xml.rels"]?.let { rels ->
            sax(rels) { name, a -> if (name == "Relationship" && a.getValue("Id") == sheetRid) target = a.getValue("Target") }
        }
        val sheetPath = target?.let { if (it.startsWith("/")) it.removePrefix("/") else "xl/" + it.removePrefix("./") }
            ?: "xl/worksheets/sheet1.xml"
        val sheetXml = parts[sheetPath] ?: throw BadFileException("в xlsx нет листа $sheetPath")

        val shared = parts["xl/sharedStrings.xml"]?.let(::readShared) ?: emptyList()
        val styles = parts["xl/styles.xml"]?.let(::readStyles) ?: Styles(emptyList(), emptyList(), emptyList())
        return readSheet(sheetXml, sheetName, shared, styles)
    }

    private class Styles(val fonts: List<String?>, val fills: List<String?>, val xfs: List<IntArray>)

    private fun readShared(x: ByteArray): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var inT = false
        var inRph = false
        parse(x, object : DefaultHandler() {
            override fun startElement(u: String?, l: String?, q: String, a: Attributes) {
                when (local(q)) {
                    "si" -> sb.setLength(0)
                    "t" -> inT = !inRph
                    "rPh" -> inRph = true
                }
            }
            override fun endElement(u: String?, l: String?, q: String) {
                when (local(q)) {
                    "si" -> out += sb.toString()
                    "t" -> inT = false
                    "rPh" -> inRph = false
                }
            }
            override fun characters(ch: CharArray, s: Int, len: Int) { if (inT) sb.appendRange(ch, s, s + len) }
        })
        return out
    }

    private fun readStyles(x: ByteArray): Styles {
        val fonts = ArrayList<String?>()
        val fills = ArrayList<String?>()
        val xfs = ArrayList<IntArray>()
        var section = ""
        var curFont: String? = null
        var curFill: String? = null
        var pattern = ""
        parse(x, object : DefaultHandler() {
            override fun startElement(u: String?, l: String?, q: String, a: Attributes) {
                when (val n = local(q)) {
                    "fonts", "fills", "cellXfs", "cellStyleXfs", "dxfs" -> section = n
                    "font" -> if (section == "fonts") curFont = null
                    "fill" -> if (section == "fills") { curFill = null; pattern = "" }
                    "patternFill" -> pattern = a.getValue("patternType") ?: "none"
                    "color" -> if (section == "fonts") curFont = colourOf(a)
                    "fgColor" -> if (section == "fills" && pattern != "none" && pattern.isNotEmpty()) curFill = rgbOnly(a)
                    "xf" -> if (section == "cellXfs") {
                        xfs += intArrayOf(a.getValue("fontId")?.toIntOrNull() ?: 0, a.getValue("fillId")?.toIntOrNull() ?: 0)
                    }
                }
            }
            override fun endElement(u: String?, l: String?, q: String) {
                when (val n = local(q)) {
                    "font" -> if (section == "fonts") fonts += curFont
                    "fill" -> if (section == "fills") fills += curFill
                    "fonts", "fills", "cellXfs", "cellStyleXfs", "dxfs" -> if (section == n) section = ""
                }
            }
        })
        return Styles(fonts, fills, xfs)
    }

    private fun rgbOnly(a: Attributes): String? {
        val v = a.getValue("rgb") ?: return null
        if (v == "00000000") return null
        val h = v.takeLast(6)
        return if (h.length == 6) "#" + h.uppercase() else null
    }

    private fun colourOf(a: Attributes): String? {
        a.getValue("rgb")?.let { v ->
            val h = v.takeLast(6)
            return if (h.length == 6) "#" + h.uppercase() else null
        }
        a.getValue("indexed")?.toIntOrNull()?.let { i ->
            if (i >= 64) return null
            val rgb = INDEXED[i]
            return rgbHex(rgb shr 16, rgb shr 8, rgb)
        }
        a.getValue("theme")?.toIntOrNull()?.let { t ->

            return when (t) { 0 -> "#FFFFFF"; 1 -> "#000000"; else -> THEME_MARK }
        }
        return null
    }

    private fun readSheet(x: ByteArray, name: String, shared: List<String>, st: Styles): XSheet {
        val cells = HashMap<Long, XCell>()
        val merges = ArrayList<XRange>()
        var ref = ""
        var type = ""
        var style = 0
        val v = StringBuilder()
        var inV = false
        parse(x, object : DefaultHandler() {
            override fun startElement(u: String?, l: String?, q: String, a: Attributes) {
                when (local(q)) {
                    "c" -> { ref = a.getValue("r") ?: ""; type = a.getValue("t") ?: "n"; style = a.getValue("s")?.toIntOrNull() ?: 0; v.setLength(0) }
                    "v", "t" -> inV = true
                    "mergeCell" -> a.getValue("ref")?.let { r ->
                        val p = r.split(':')
                        val s = cellRef(p[0]); val e = cellRef(p.getOrElse(1) { p[0] })
                        if (s != null && e != null) merges += XRange(s.first, s.second, e.first, e.second)
                    }
                }
            }
            override fun endElement(u: String?, l: String?, q: String) {
                when (local(q)) {
                    "v", "t" -> inV = false
                    "c" -> {
                        val rc = cellRef(ref) ?: return
                        val raw = v.toString()
                        val text = when (type) {
                            "s" -> raw.trim().toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                            "n" -> raw.toDoubleOrNull()?.let { if (it == Math.floor(it)) it.toLong().toString() else it.toString() } ?: raw
                            else -> raw
                        }
                        if (text.isNotEmpty()) {
                            val xf = st.xfs.getOrNull(style)
                            val fill = xf?.let { st.fills.getOrNull(it[1]) }
                            val font = xf?.let { st.fonts.getOrNull(it[0]) }
                            cells[XSheet.key(rc.first, rc.second)] = XCell(text, meaningfulFill(fill), meaningfulFont(font))
                        }
                    }
                }
            }
            override fun characters(ch: CharArray, s: Int, len: Int) { if (inV) v.appendRange(ch, s, s + len) }
        })
        return XSheet(name, cells, merges)
    }

    private fun cellRef(r: String): Pair<Int, Int>? {
        var col = 0
        var i = 0
        while (i < r.length && r[i].isLetter()) { col = col * 26 + (r[i].uppercaseChar() - 'A' + 1); i++ }
        val row = r.substring(i).toIntOrNull() ?: return null
        if (col == 0) return null
        return (row - 1) to (col - 1)
    }

    private fun local(q: String) = q.substringAfter(':')

    private fun sax(x: ByteArray, onStart: (String, Attributes) -> Unit) = parse(x, object : DefaultHandler() {
        override fun startElement(u: String?, l: String?, q: String, a: Attributes) = onStart(local(q), a)
    })

    private fun parse(x: ByteArray, h: DefaultHandler) {
        try {
            val f = SAXParserFactory.newInstance()
            f.isNamespaceAware = false
            f.newSAXParser().parse(ByteArrayInputStream(x), h)
        } catch (e: Exception) {
            throw BadFileException("повреждённый XML внутри xlsx: ${e.message}")
        }
    }

    private val INDEXED = intArrayOf(
        0x000000, 0xFFFFFF, 0xFF0000, 0x00FF00, 0x0000FF, 0xFFFF00, 0xFF00FF, 0x00FFFF,
        0x000000, 0xFFFFFF, 0xFF0000, 0x00FF00, 0x0000FF, 0xFFFF00, 0xFF00FF, 0x00FFFF,
        0x800000, 0x008000, 0x000080, 0x808000, 0x800080, 0x008080, 0xC0C0C0, 0x808080,
        0x9999FF, 0x993366, 0xFFFFCC, 0xCCFFFF, 0x660066, 0xFF8080, 0x0066CC, 0xCCCCFF,
        0x000080, 0xFF00FF, 0xFFFF00, 0x00FFFF, 0x800080, 0x800000, 0x008080, 0x0000FF,
        0x00CCFF, 0xCCFFFF, 0xCCFFCC, 0xFFFF99, 0x99CCFF, 0xFF99CC, 0xCC99FF, 0xFFCC99,
        0x3366FF, 0x33CCCC, 0x99CC00, 0xFFCC00, 0xFF9900, 0xFF6600, 0x666699, 0x969696,
        0x003366, 0x339966, 0x003300, 0x333300, 0x993300, 0x993366, 0x333399, 0x333333,
    )
}
