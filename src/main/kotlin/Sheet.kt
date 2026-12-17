package udgu.dev.nerei.schedule

class BadFileException(message: String) : Exception(message)

data class XCell(val text: String, val fill: String? = null, val font: String? = null)

data class XRange(val r1: Int, val c1: Int, val r2: Int, val c2: Int) {
    operator fun contains(rc: Pair<Int, Int>) = rc.first in r1..r2 && rc.second in c1..c2
}

class XSheet(val name: String, private val cells: Map<Long, XCell>, val merges: List<XRange>) {
    val rows: Int = (cells.keys.maxOfOrNull { (it shr 32).toInt() } ?: -1) + 1
    val cols: Int = (cells.keys.maxOfOrNull { (it and 0xFFFFFFFF).toInt() } ?: -1) + 1

    private val mergeIndex: Map<Long, XRange> = HashMap<Long, XRange>().also { map ->
        for (m in merges) for (r in m.r1..m.r2) for (c in m.c1..m.c2) map[key(r, c)] = m
    }

    fun raw(r: Int, c: Int): XCell? = cells[key(r, c)]

    fun text(r: Int, c: Int): String = raw(r, c)?.text ?: ""

    fun mergeAt(r: Int, c: Int): XRange? = mergeIndex[key(r, c)]

    fun topLeft(r: Int, c: Int): Pair<Int, Int> = mergeAt(r, c)?.let { it.r1 to it.c1 } ?: (r to c)

    fun value(r: Int, c: Int): String {
        val (r0, c0) = topLeft(r, c)
        return text(r0, c0)
    }

    fun shown(r: Int, c: Int): XCell? {
        val (r0, c0) = topLeft(r, c)
        return raw(r0, c0)
    }

    companion object {
        fun key(r: Int, c: Int): Long = (r.toLong() shl 32) or c.toLong()
    }
}

object Workbook {
    fun read(bytes: ByteArray): XSheet = when {
        bytes.size >= 8 && bytes[0] == 0xD0.toByte() && bytes[1] == 0xCF.toByte() -> XlsReader.read(bytes)
        bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() -> XlsxReader.read(bytes)
        else -> throw BadFileException("not an xls or xlsx file")
    }
}

internal fun rgbHex(r: Int, g: Int, b: Int) = "#%02X%02X%02X".format(r and 0xFF, g and 0xFF, b and 0xFF)

internal fun meaningfulFill(hex: String?): String? = hex?.takeUnless { it == "#FFFFFF" }
internal fun meaningfulFont(hex: String?): String? = hex?.takeUnless { it == "#000000" }
