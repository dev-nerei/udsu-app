package udgu.dev.nerei.session

import kotlin.math.abs
import kotlin.math.roundToInt
import java.time.LocalDate

internal data class Scan(val width: Int, val height: Int, val gray: ByteArray) {
    fun dark(x: Int, y: Int) = (gray[y * width + x].toInt() and 255) < 112
}

internal data class ScanCell(val x: Int, val y: Int, val width: Int, val height: Int)

internal object SessionTable {
    private val datePattern = Regex("""(?<!\d)([0-3]?\d)\s*[./,]\s*([01]?\d)(?:\s*[./,]\s*|\s+)(20\d{2}|0\d{2})(?!\d)""")
    private val kindPattern = Regex("""[\[(]\s*(конс[а-яё. ]*|э[кх][а-яё3]*)\s*[)\]]""", RegexOption.IGNORE_CASE)
    private val timePattern = Regex("""(?<![\d.])(0?\d|1\d|2[0-3])[.:]([0-5]\d)(?![./]\d)""")
    private val roomPattern = Regex("""(?<!\d)(\d{2,4}[а-яА-Яa-zA-Z]?)\s*/\s*(\d{1,2})(?!\d)""")
    private val notesPattern = Regex("""(?:\s*\n\s*)+""")

    fun deskew(scan: Scan): Scan {
        val (w, h) = scan
        val sampleX = (w / 50 until 97 * w / 100 step 9).toList()
        val sampleY = (h / 10 until 93 * h / 100 step 2)
        val center = w / 2
        val slope = (-22..22).maxBy { step ->
            val shifts = sampleX.map { ((it - center) * step / 500.0).roundToInt() }
            sampleY.sumOf { y ->
                val black = sampleX.indices.count { scan.dark(sampleX[it], y + shifts[it]) }
                if (black >= sampleX.size * 0.41) black * black else 0
            }
        } / 500.0
        if (abs(slope) < 0.001) return scan
        val xs = IntArray(h) { ((it - h / 2) * slope).roundToInt() }
        val ys = IntArray(w) { ((it - center) * slope).roundToInt() }
        val gray = ByteArray(w * h) { 255.toByte() }
        for (y in 0 until h) {
            for (x in 0 until w) {
                val sx = x - xs[y]
                val sy = y + ys[x]
                if (sx in 0 until w && sy in 0 until h) gray[y * w + x] = scan.gray[sy * w + sx]
            }
        }
        return Scan(w, h, gray)
    }

    fun read(scan: Scan, ocr: (ScanCell, Boolean) -> String): Map<String, List<SessionEntry>> {
        val (w, h) = scan
        val major = bands(h / 12, 96 * h / 100) { y ->
            (w / 100 until 99 * w / 100 step 3).count { scan.dark(it, y) } >= w * 0.135
        }.map { it.middle() }
        if (major.size < 5) return emptyMap()
        val outer = bands(0, w) { x ->
            major.count { y -> (-2..2).any { dy -> scan.dark(x, y + dy) } } >= major.size * 0.65
        }.maxByOrNull { it.last - it.first } ?: return emptyMap()
        if (outer.last - outer.first < w / 3) return emptyMap()
        val top = major.first()
        val bottom = major.last()
        val vertical = bands((outer.first - w / 30).coerceAtLeast(0), (outer.last + w / 30).coerceAtMost(w)) { x ->
            (top + 2 until bottom - 2 step 2).count { scan.dark(x, it) } >= (bottom - top) * 0.34
        }.map { it.middle() }
        val divider = vertical.firstOrNull { it - outer.first in w / 12..w / 3 } ?: return emptyMap()
        val left = vertical.lastOrNull { it < outer.first + w / 25 } ?: outer.first
        val right = vertical.firstOrNull { it > outer.last - w / 35 } ?: outer.last
        if (right <= divider) return emptyMap()

        fun horizontal(x0: Int, x1: Int): List<Int> {
            val width = x1 - x0
            return bands(top - 3, bottom + 4) { y ->
                (x0 + 7 until x1 - 6 step 2).count { x ->
                scan.dark(x, y)
            } >= width * 0.34
            }.map { it.middle() }
        }

        fun readCell(x0: Int, y0: Int, x1: Int, y1: Int, singleLine: Boolean = false): String {
            val inset = (w / 420).coerceAtLeast(3)
            if (x1 - x0 <= 2 * inset || y1 - y0 <= 2 * inset) return ""
            return ocr(ScanCell(x0 + inset, y0 + inset, x1 - x0 - 2 * inset, y1 - y0 - 2 * inset), singleLine).trim()
        }

        val dateBands = horizontal(left, divider)
        val rawDates = dateBands.zipWithNext().mapNotNull { (y0, y1) ->
            if (y1 - y0 < w / 65) return@mapNotNull null
            val trim = (divider - left) / 9
            val date = datePattern.find(readCell(left, y0, divider, y1, true))
                ?: datePattern.find(readCell(left + trim, y0, divider - trim, y1, true))
                ?: datePattern.find(readCell(left + trim, y0, divider - trim, y1))
                ?: return@mapNotNull null
            val (day, month, year) = date.destructured
            (y0 until y1) to Triple(day, month, year)
        }
        val dates = rawDates.mapNotNull { (range, fields) ->
            val (day,month,year) = fields
            val full = if (year.length == 4) year else "2$year"
            if (year != full && rawDates.none { it.second == Triple(day,month,full) }) return@mapNotNull null
            val parsed = runCatching { LocalDate.of(full.toInt(),month.toInt(),day.toInt()) }.getOrNull()
                ?: return@mapNotNull null
            range to parsed
        }
        val firstDate = dates.firstOrNull()?.first?.first ?: return emptyMap()
        val headerBands = dateBands.takeWhile { it <= firstDate }.zipWithNext().takeLast(3)
        if (headerBands.isEmpty()) return emptyMap()

        fun columns(y0: Int, y1: Int): List<Int> {
            val height = y1 - y0
            if (height < 9) return listOf(divider, right)
            return listOf(divider) + bands(divider + w / 35, right - w / 35) { x ->
                (y0 + 3 until y1 - 2).count { scan.dark(x, it) } >= height * 0.68
            }.map { it.middle() } + right
        }

        val headers = headerBands.asReversed().firstNotNullOfOrNull { (y0,y1) ->
            columns(y0,y1).zipWithNext().mapNotNull { (x0,x1) ->
                val key = SessionIndex.groupCode(readCell(x0,y0,x1,y1,true))
                key?.let { Triple(x0,x1,it) }
            }.takeIf { it.isNotEmpty() }
        } ?: return emptyMap()
        val result = linkedMapOf<String, List<SessionEntry>>()
        val recognized = mutableMapOf<List<Int>, List<SessionEntry>>()
        for ((x0,x1,group) in headers) {
            val groupRules = horizontal(x0, x1).filter { it >= firstDate - w / 100 }
            val groupRows = (listOf(firstDate) + groupRules.filter { it > firstDate + w / 120 } + bottom)
                .sorted().distinct()
            val center = (x0 + x1) / 2
            val entries = groupRows.zipWithNext().flatMap { (y0, y1) ->
                if (y1 - y0 < w / 90) return@flatMap emptyList()
                val y = (y0 + y1) / 2
                val date = dates.firstOrNull { y in it.first }?.second ?: return@flatMap emptyList()
                val colRules = columns(y0, y1)
                val cell = colRules.zipWithNext().firstOrNull { center in it.first until it.second }
                    ?: return@flatMap emptyList()
                recognized.getOrPut(listOf(cell.first, y0, cell.second, y1)) {
                    parse(date, readCell(cell.first, y0, cell.second, y1))
                }
            }
            if (entries.isNotEmpty()) result[group] = entries.distinct().sortedWith(compareBy({ it.date }, { it.time ?: "99:99" }, { it.kind }))
        }
        return result
    }

    fun parse(date: LocalDate, raw: String): List<SessionEntry> {
        val text = raw.replace(notesPattern, " ").replace(Regex("""\s+"""), " ")
            .replace(Regex("""[|{}_‹›’`*]"""), " ").replace(Regex(""" +"""), " ").trim()
        if (text.count(Char::isLetter) < 4) return emptyList()
        val kinds = kindPattern.findAll(text).toList()
        if (kinds.isEmpty() && !roomPattern.containsMatchIn(text) && !timePattern.containsMatchIn(text)) return emptyList()
        val splits = kinds.zipWithNext().mapNotNull { (previous, next) ->
            val between = text.substring(previous.range.last + 1, next.range.first)
            val end = roomPattern.find(between)?.range?.last ?: return@mapNotNull null
            (previous.range.last + 2 + end).takeIf { it < next.range.first }
        }
        val bounds = listOf(0) + splits + text.length
        return bounds.zipWithNext().map { (start, end) ->
            val part = text.substring(start, end).trim()
            val marker = kindPattern.find(part)
            val rest = marker?.let { part.substring(it.range.last + 1).trim() }.orEmpty()
            val metadata = rest.ifEmpty { part }.replace(
                Regex("""([0-2]?\d[.:][0-5]\d)[.]?(?=\d{2,4}[а-яА-Яa-zA-Z]?/)"""), "$1 ",
            )
            val rooms = roomPattern.findAll(metadata).toList()
            val times = timePattern.findAll(metadata).filter { time ->
                rooms.none { time.range.first in it.range }
            }.toList()
            val nameEnd = listOfNotNull(times.firstOrNull()?.range?.first, rooms.firstOrNull()?.range?.first).minOrNull() ?: rest.length
            val teacher = rest.take(nameEnd).trim().replace(Regex("""(?<=[. ])(?:[вВbB]\.?)+$"""), "")
                .trim(' ', '(', ',', ';', ':')
            val subject = marker?.let { part.substring(0, it.range.first).trim(' ', '.', ',', '(', ')') }.orEmpty()
            val notation = marker?.groupValues?.get(1)?.lowercase()?.replace(" ", "")
            val kind = when {
                notation == null -> SessionKind.Other
                notation == "консэкзк" -> SessionKind.QualifyingConsultation
                notation == "экзк" || notation == "экзкв" -> SessionKind.QualifyingExam
                notation.startsWith("конс") -> SessionKind.Consultation
                else -> SessionKind.Exam
            }
            (times.ifEmpty { listOf(null) }).mapIndexed { index, time ->
                val room = if (rooms.size == 1) rooms.firstOrNull() else rooms.getOrNull(index)
                SessionEntry(
                    date.toString(), time?.let { it.groupValues[1].padStart(2, '0') + ":" + it.groupValues[2] },
                    kind, subject.ifBlank { part }, teacher.ifBlank { null },
                    room?.groupValues?.get(1), room?.groupValues?.get(2), part,
                    "ЭкзКв".takeIf { notation == "экзкв" },
                )
            }
        }.flatten()
    }

    private fun bands(start: Int, end: Int, match: (Int) -> Boolean): List<IntRange> {
        val rows = mutableListOf<IntRange>()
        var first = -1
        var last = -1
        for (i in start until end) {
            if (!match(i)) continue
            if (first < 0) first = i
            else if (i - last > 3) {
                rows += first..last
                first = i
            }
            last = i
        }
        if (first >= 0) rows += first..last
        return rows
    }

    private fun IntRange.middle() = (first + last) / 2
}
