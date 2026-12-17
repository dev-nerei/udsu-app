package udgu.dev.nerei.schedule

internal object XlsReader {
    fun read(bytes: ByteArray): XSheet {
        val stream = Cfb(bytes).stream("Workbook") ?: Cfb(bytes).stream("Book")
            ?: throw BadFileException("в файле нет листа Excel (поток Workbook)")
        return Biff(stream).firstSheet()
    }
}

private fun ByteArray.u8(o: Int) = this[o].toInt() and 0xFF
private fun ByteArray.u16(o: Int) = u8(o) or (u8(o + 1) shl 8)
private fun ByteArray.i32(o: Int) = u16(o) or (u16(o + 2) shl 16)

private class Cfb(private val b: ByteArray) {
    private val ss: Int
    private val mss: Int
    private val fat: IntArray
    private val miniFat: IntArray
    private val miniCutoff: Int
    private val entries = mutableListOf<Entry>()
    private var miniStream = ByteArray(0)

    private class Entry(val name: String, val type: Int, val start: Int, val size: Int)

    init {
        if (b.size < 512 || b.i32(0) != 0xE011CFD0.toInt() || b.i32(4) != 0xE11AB1A1.toInt()) {
            throw BadFileException("повреждённый файл xls (нет заголовка OLE2)")
        }
        ss = 1 shl b.u16(0x1E)
        mss = 1 shl b.u16(0x20)
        if (ss !in listOf(512, 4096) || mss != 64) throw BadFileException("неизвестный размер сектора в xls")
        val numFat = b.i32(0x2C)
        val dirStart = b.i32(0x30)
        miniCutoff = b.i32(0x38)
        val miniFatStart = b.i32(0x3C)
        var difat = b.i32(0x44)
        val numDifat = b.i32(0x48)

        val fatSectors = ArrayList<Int>()
        for (i in 0 until 109) {
            val s = b.i32(0x4C + i * 4)
            if (s >= 0) fatSectors += s
        }
        var guard = 0
        while (difat >= 0 && guard++ < numDifat + 1) {
            val off = sectorOff(difat)
            val per = ss / 4 - 1
            for (i in 0 until per) {
                val s = b.i32(off + i * 4)
                if (s >= 0) fatSectors += s
            }
            difat = b.i32(off + per * 4)
        }
        if (fatSectors.size < numFat) throw BadFileException("повреждённая таблица секторов xls")
        fat = IntArray(fatSectors.size * ss / 4)
        fatSectors.forEachIndexed { i, s ->
            val off = sectorOff(s)
            for (j in 0 until ss / 4) fat[i * ss / 4 + j] = b.i32(off + j * 4)
        }
        val dir = readChain(dirStart, Int.MAX_VALUE)
        for (o in 0 until dir.size / 128) {
            val e = o * 128
            val nameLen = dir.u16(e + 0x40)
            val chars = ((nameLen - 2).coerceIn(0, 62)) / 2
            val name = String(CharArray(chars) { dir.u16(e + it * 2).toChar() })
            entries += Entry(name, dir.u8(e + 0x42), dir.i32(e + 0x74), dir.i32(e + 0x78))
        }
        val root = entries.firstOrNull { it.type == 5 } ?: throw BadFileException("в xls нет корневой записи")
        miniStream = if (root.size > 0) readChain(root.start, root.size) else ByteArray(0)
        miniFat = if (miniFatStart >= 0) readChain(miniFatStart, Int.MAX_VALUE).let { m -> IntArray(m.size / 4) { m.i32(it * 4) } } else IntArray(0)
    }

    private fun sectorOff(s: Int): Int {
        val off = (s + 1) * ss
        if (s < 0 || off + ss > b.size) throw BadFileException("повреждённый файл xls (сектор вне файла)")
        return off
    }

    private fun readChain(start: Int, size: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var s = start
        var n = 0
        while (s >= 0 && out.size() < size) {
            if (n++ > fat.size) throw BadFileException("повреждённый файл xls (зацикленная цепочка)")
            out.write(b, sectorOff(s), ss)
            s = if (s < fat.size) fat[s] else -2
        }
        val all = out.toByteArray()
        return if (size == Int.MAX_VALUE || all.size <= size) all else all.copyOf(size)
    }

    private fun readMini(start: Int, size: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var s = start
        var n = 0
        while (s >= 0 && out.size() < size) {
            if (n++ > miniFat.size || (s + 1) * mss > miniStream.size) throw BadFileException("повреждённый файл xls (мини-поток)")
            out.write(miniStream, s * mss, mss)
            s = if (s < miniFat.size) miniFat[s] else -2
        }
        return out.toByteArray().copyOf(size)
    }

    fun stream(name: String): ByteArray? {
        val e = entries.firstOrNull { it.type == 2 && it.name.equals(name, ignoreCase = true) } ?: return null
        return if (e.size < miniCutoff) readMini(e.start, e.size) else readChain(e.start, e.size)
    }
}

private class Biff(private val s: ByteArray) {
    private class Rec(val id: Int, val data: ByteArray)

    private fun records(from: Int): Sequence<Rec> = sequence {
        var p = from
        while (p + 4 <= s.size) {
            val id = s.u16(p)
            val len = s.u16(p + 2)
            if (p + 4 + len > s.size) break
            yield(Rec(id, s.copyOfRange(p + 4, p + 4 + len)))
            p += 4 + len
        }
    }

    private val sst = ArrayList<String>()
    private val fonts = ArrayList<Int>()
    private val xfs = ArrayList<IntArray>()
    private val palette = DEFAULT_PALETTE.copyOf()

    fun firstSheet(): XSheet {
        var sheetPos = -1
        var sheetName = ""
        var first = true
        val it = records(0).iterator()
        var pending: Rec? = null
        while (pending != null || it.hasNext()) {
            val r = pending ?: it.next()
            pending = null
            if (first) {
                if (r.id != 0x0809 || r.data.size < 4) throw BadFileException("файл не является книгой Excel")
                if (r.data.u16(0) != 0x0600) throw BadFileException("слишком старый формат xls (не BIFF8)")
                first = false
                continue
            }
            when (r.id) {
                0x002F -> throw BadFileException("файл xls защищён паролем")
                0x00FC -> {
                    val segs = mutableListOf(r.data)
                    while (it.hasNext()) {
                        val n = it.next()
                        if (n.id == 0x003C) segs += n.data else { pending = n; break }
                    }
                    readSst(segs)
                }
                0x0031 -> fonts += if (r.data.size >= 6) r.data.u16(4) else 0x7FFF

                0x00E0 -> if (r.data.size >= 20) {
                    val fill = r.data.i32(14)
                    xfs += intArrayOf(r.data.u16(0), (fill ushr 26) and 0x3F, r.data.u16(18) and 0x7F)
                }
                0x0092 -> {
                    val n = r.data.u16(0)
                    for (i in 0 until n) {
                        val o = 2 + i * 4
                        if (o + 3 <= r.data.size && 8 + i < palette.size) {
                            palette[8 + i] = (r.data.u8(o) shl 16) or (r.data.u8(o + 1) shl 8) or r.data.u8(o + 2)
                        }
                    }
                }
                0x0085 -> if (sheetPos < 0 && r.data.size >= 8 && r.data.u8(5) == 0) {
                    sheetPos = r.data.i32(0)
                    val cch = r.data.u8(6)
                    sheetName = readChars(r.data, 8, cch, r.data.u8(7) and 1 != 0)
                }
                0x000A -> break
            }
        }
        if (sheetPos < 0 || sheetPos >= s.size) throw BadFileException("в книге нет рабочего листа")
        return readSheet(sheetPos, sheetName)
    }

    private fun readSheet(pos: Int, name: String): XSheet {
        val cells = HashMap<Long, XCell>()
        val merges = ArrayList<XRange>()
        var formulaAt: Pair<Pair<Int, Int>, Int>? = null
        var depth = 0
        for (r in records(pos)) {
            val d = r.data
            when (r.id) {
                0x0809 -> depth++
                0x000A -> { depth--; if (depth <= 0) break }
                0x00FD -> if (d.size >= 10) put(cells, d.u16(0), d.u16(2), d.u16(4), sst.getOrElse(d.i32(6)) { "" })
                0x0204, 0x00D6 -> if (d.size >= 9) {
                    put(cells, d.u16(0), d.u16(2), d.u16(4), readChars(d, 9, d.u16(6), d.u8(8) and 1 != 0))
                }
                0x0203 -> if (d.size >= 14) put(cells, d.u16(0), d.u16(2), d.u16(4), num(java.lang.Double.longBitsToDouble(le64(d, 6))))
                0x027E -> if (d.size >= 10) put(cells, d.u16(0), d.u16(2), d.u16(4), num(rk(d.i32(6))))
                0x00BD -> if (d.size >= 6) {
                    val row = d.u16(0)
                    val c1 = d.u16(2)
                    val n = (d.size - 6) / 6
                    for (i in 0 until n) put(cells, row, c1 + i, d.u16(4 + i * 6), num(rk(d.i32(6 + i * 6))))
                }
                0x0006 -> if (d.size >= 20) {
                    val row = d.u16(0); val col = d.u16(2); val xf = d.u16(4)
                    if (d.u8(12) == 0xFF && d.u8(13) == 0xFF) {
                        if (d.u8(6) == 0) formulaAt = (row to col) to xf
                    } else {
                        put(cells, row, col, xf, num(java.lang.Double.longBitsToDouble(le64(d, 6))))
                    }
                }
                0x0207 -> formulaAt?.let { (rc, xf) ->
                    if (d.size >= 3) put(cells, rc.first, rc.second, xf, readChars(d, 3, d.u16(0), d.u8(2) and 1 != 0))
                    formulaAt = null
                }
                0x00E5 -> {
                    val n = d.u16(0)
                    for (i in 0 until n) {
                        val o = 2 + i * 8
                        if (o + 8 <= d.size) merges += XRange(d.u16(o), d.u16(o + 4), d.u16(o + 2), d.u16(o + 6))
                    }
                }
            }
        }
        return XSheet(name, cells, merges)
    }

    private fun put(cells: HashMap<Long, XCell>, row: Int, col: Int, xf: Int, text: String) {
        if (text.isEmpty()) return
        val x = xfs.getOrNull(xf)
        var fill: String? = null
        var font: String? = null
        if (x != null) {
            if (x[1] != 0) fill = colour(x[2])
            val fi = if (x[0] >= 4) x[0] - 1 else x[0]
            fonts.getOrNull(fi)?.let { font = colour(it) }
        }
        cells[XSheet.key(row, col)] = XCell(text, meaningfulFill(fill), meaningfulFont(font))
    }

    private fun colour(i: Int): String? {
        val rgb = when {
            i in 0..7 -> DEFAULT_PALETTE[i + 8]
            i in 8 until palette.size -> palette[i]
            else -> return null
        }
        return rgbHex(rgb shr 16, rgb shr 8, rgb)
    }

    private fun readSst(segs: List<ByteArray>) {
        val rd = SegReader(segs)
        rd.skip(4)
        val unique = rd.u32()
        for (i in 0 until unique) {
            if (rd.eof()) break
            val cch = rd.u16()
            val flags = rd.u8()
            val runs = if (flags and 8 != 0) rd.u16() else 0
            val ext = if (flags and 4 != 0) rd.u32() else 0
            sst += rd.chars(cch, flags and 1 != 0)
            rd.skip(runs * 4 + ext)
        }
    }

    private fun readChars(d: ByteArray, off: Int, cch: Int, high: Boolean): String {
        val sb = StringBuilder(cch)
        for (i in 0 until cch) {
            val o = off + if (high) i * 2 else i
            if (o + (if (high) 1 else 0) >= d.size) break
            sb.append(if (high) d.u16(o).toChar() else d.u8(o).toChar())
        }
        return sb.toString()
    }

    private fun le64(d: ByteArray, o: Int): Long = (d.i32(o).toLong() and 0xFFFFFFFFL) or (d.i32(o + 4).toLong() shl 32)

    private fun rk(v: Int): Double {
        val x = if (v and 2 != 0) (v shr 2).toDouble() else java.lang.Double.longBitsToDouble((v and -4).toLong() shl 32)
        return if (v and 1 != 0) x / 100 else x
    }

    private fun num(v: Double): String =
        if (v == Math.floor(v) && !v.isInfinite() && Math.abs(v) < 1e15) v.toLong().toString() else v.toString()

    private class SegReader(private val segs: List<ByteArray>) {
        private var si = 0
        private var pos = 0

        private fun ensure() {
            while (si < segs.size && pos >= segs[si].size) { si++; pos = 0 }
        }

        fun eof(): Boolean { ensure(); return si >= segs.size }

        fun u8(): Int {
            ensure()
            if (si >= segs.size) return 0
            return segs[si][pos++].toInt() and 0xFF
        }

        fun u16() = u8() or (u8() shl 8)
        fun u32() = u16() or (u16() shl 16)
        fun skip(n: Int) { repeat(n) { u8() } }

        fun chars(cch: Int, highStart: Boolean): String {
            val sb = StringBuilder(cch)
            var high = highStart
            var left = cch
            while (left > 0) {
                if (si < segs.size && pos >= segs[si].size) {
                    si++; pos = 0
                    if (si >= segs.size) break
                    high = (segs[si][pos++].toInt() and 1) != 0
                }
                if (si >= segs.size) break
                sb.append(if (high) u16().toChar() else u8().toChar())
                left--
            }
            return sb.toString()
        }
    }

    companion object {

        val DEFAULT_PALETTE = intArrayOf(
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
}
