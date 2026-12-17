package udgu.dev.nerei.schedule

import java.util.IdentityHashMap

object FileParser {
    private val TIME = Regex("(\\d{1,2})[.:,](\\d{2})\\D+(\\d{1,2})[.:,](\\d{2})")
    private val WS = Regex("[\\s\\u00A0]+")
    private val DAYS = listOf("понедельник", "вторник", "среда", "четверг", "пятница", "суббота")

    private val STD = mapOf("8:10" to 1, "9:40" to 2, "9:50" to 2, "12:00" to 3, "13:40" to 4, "15:30" to 5, "17:10" to 6, "18:50" to 7)

    fun norm(s: String): String = s.replace(WS, " ").trim()

    private fun dayOf(v: String): Int? {
        val t = norm(v).lowercase()
        return DAYS.indexOfFirst { t.startsWith(it) }.takeIf { it >= 0 }
    }

    private class Slot(val day: Int, val n: Int, val start: String, val end: String, val row: Int, val next: Int)

    fun parse(sheet: XSheet): ParsedFile {
        val rows = maxOf(sheet.rows, (sheet.merges.maxOfOrNull { it.r2 } ?: -1) + 1)
        val cols = maxOf(sheet.cols, (sheet.merges.maxOfOrNull { it.c2 } ?: -1) + 1)

        val hr = (0 until minOf(rows, 20)).firstOrNull { r ->
            (0 until 3).any { c -> sheet.text(r, c).lowercase().contains("специальность") }
        } ?: throw ScheduleException(ErrorKind.HeaderNotFound, "Специальность")
        val gr = hr + 1
        val sr = hr + 2

        var tcol = -1
        loop@ for (r in sr + 1 until sr + 6) for (c in 0 until 4) {
            if (TIME.containsMatchIn(sheet.text(r, c))) { tcol = c; break@loop }
        }
        if (tcol < 0) throw ScheduleException(ErrorKind.HeaderNotFound, "time column")
        val first = tcol + 1

        val trows = (sr until rows).filter { TIME.containsMatchIn(sheet.text(it, tcol)) }
        val labels = (sr until rows).mapNotNull { r -> dayOf(sheet.text(r, 0))?.let { r to it } }
        if (trows.isEmpty() || labels.isEmpty()) throw ScheduleException(ErrorKind.HeaderNotFound, "days")

        fun dayFor(r: Int): Int {
            dayOf(sheet.value(r, 0))?.let { return it }

            return labels.lastOrNull { it.first <= r }?.second ?: labels[0].second
        }

        val count = IntArray(6)
        val slots = trows.mapIndexed { i, r ->
            val d = dayFor(r)
            count[d]++
            val m = TIME.find(sheet.text(r, tcol))!!
            val st = "${m.groupValues[1].toInt()}:${m.groupValues[2]}"
            val en = "${m.groupValues[3].toInt()}:${m.groupValues[4]}"
            val next = if (i + 1 < trows.size) trows[i + 1] else minOf(r + 2, rows)
            Slot(d, STD[st] ?: count[d], st, en, r, next)
        }

        val parsedColumns = HashMap<Int, Week>()
        val sharedRanges = IdentityHashMap<RawCell, XRange>()
        fun lessons(col: Int): Week = parsedColumns.getOrPut(col) {
            val days = List(6) { ArrayList<RawCell>() }
            for (s in slots) {
                val cells = ArrayList<Triple<Int, Int, Int>>()
                for (rr in s.row until s.next) {
                    val (r0, c0) = sheet.topLeft(rr, col)
                    if (r0 < s.row) continue
                    if (cells.any { it.first == r0 && it.second == c0 }) continue
                    cells += Triple(r0, c0, rr)
                }
                val split = cells.size > 1
                for ((r0, c0, rr) in cells) {
                    val raw = norm(sheet.text(r0, c0))
                    if (raw.isEmpty()) continue
                    val f = sheet.raw(r0, c0)?.fill
                    val fill = when {
                        f == "#FFFF00" -> Fill.Doubt
                        f != null && f.startsWith("#") -> Fill.Mark
                        else -> Fill.None
                    }
                    val half = if (!split) null else if (rr == s.row) Half.Top else Half.Bottom
                    val cell = RawCell(s.n, s.start, s.end, raw, fill, half, sourceColor = f)
                    days[s.day] += cell
                    val range = sheet.mergeAt(r0, c0)
                    if (range != null && range.c1 < range.c2 && !SharedClasses.groupSpecific(raw)) {
                        sharedRanges[cell] = range
                    }
                }
            }
            days
        }

        val lastc = (first until cols).lastOrNull { norm(sheet.value(gr, it)).isNotEmpty() } ?: -1
        val hasLabel = (0 until first).any { sheet.text(sr, it).lowercase().contains("подгруппа") }

        class Key(val name: String, val course: Int?, val base: Base?) {
            override fun equals(other: Any?) = other is Key && other.name == name && other.course == course && other.base == base
            override fun hashCode() = (name.hashCode() * 31 + (course ?: 0)) * 31 + (base?.hashCode() ?: 0)
        }
        val specs = LinkedHashMap<Key, LinkedHashMap<String, ArrayList<SubgroupInfo>>>()
        val weeks = HashMap<Int, Week>()
        var lastSpec = ""
        var c = first
        while (c <= lastc) {
            val code = norm(sheet.value(gr, c))
            if (code.isEmpty()) { c++; continue }
            val m = sheet.mergeAt(gr, c)
            val groupCols = if (m != null && m.c1 == c) (m.c1..m.c2).toList() else listOf(c)
            val sp = norm(sheet.value(hr, c)).ifEmpty { lastSpec }
            lastSpec = sp
            val gcode = norm(code.replace(STUDENT_COUNT, ""))

            val labelled = groupCols.mapNotNull { cc ->
                val lab = if (sheet.topLeft(sr, cc) == (sr to cc)) norm(sheet.text(sr, cc)) else ""
                val ok = (hasLabel && SUB_NUM.matches(lab)) || SUB_WORD.containsMatchIn(lab)
                if (!ok) null else {
                    val n = LEADING.find(lab)!!.groupValues[1]
                    val half = HALF.find(lab)?.groupValues?.get(1)?.toInt()?.takeIf { it < 5 }
                    SubgroupInfo(if (half != null) "$n ($half)" else n, cc)
                }
            }
            val subs = labelled.ifEmpty {
                val ws = groupCols.map { lessons(it) }
                if (ws.distinct().size == 1) listOf(SubgroupInfo("", groupCols[0]))
                else groupCols.mapIndexed { i, cc -> SubgroupInfo("${i + 1}", cc) }
            }

            val course = COURSE_IN_SPEC.find(sp)?.groupValues?.get(1)?.toInt()
                ?: COURSE_SHORT.find(sp)?.groupValues?.get(1)?.toInt()
                ?: COURSE_IN_CODE.find(gcode)?.groupValues?.get(1)?.toInt()
                ?: subs.firstOrNull { it.n.isNotEmpty() && it.n.split(' ')[0].length == 2 }?.n?.get(0)?.digitToInt()
            val base = when {
                AFTER9.containsMatchIn(gcode) -> Base.After9
                AFTER11.containsMatchIn(gcode) -> Base.After11
                else -> null
            }
            val key = Key(specName(sp), course, base)
            val groups = specs.getOrPut(key) { LinkedHashMap() }
            val list = groups.getOrPut(gcode) { ArrayList() }
            for (s in subs) {
                weeks[s.col] = lessons(s.col)
                list += s
            }
            c = groupCols.max() + 1
        }
        if (specs.isEmpty()) throw ScheduleException(ErrorKind.HeaderNotFound, "groups")

        val out = specs.entries
            .sortedWith(compareBy<Map.Entry<Key, *>>({ it.key.course ?: 9 }, { it.key.base != Base.After9 }, { it.key.name }))
            .map { (k, g) -> SpecInfo(k.name, k.course, k.base, g.map { (code, s) -> GroupInfo(code, s) }) }
        val groupsByColumn = out.flatMap { spec ->
            spec.groups.flatMap { group ->
                group.subs.map { it.col to SharedGroup(spec.name, group.code, it.n) }
            }
        }.toMap()
        val participants = sharedRanges.values.distinct().associateWith { range ->
            (range.c1..range.c2).mapNotNull(groupsByColumn::get).distinct()
        }
        val possibleMatches = SharedClasses.possible(weeks, groupsByColumn)
        val annotatedWeeks = weeks.mapValues { (col, week) ->
            val own = groupsByColumn[col]
            week.map { day ->
                day.map { cell ->
                    val others = participants[sharedRanges[cell]].orEmpty().filter { it != own }
                    val possible = possibleMatches[cell].orEmpty().filterNot(others::contains)
                    if (others.isEmpty() && possible.isEmpty()) cell
                    else cell.copy(sharedWith = others, possibleSharedWith = possible)
                }
            }
        }
        return ParsedFile(out, annotatedWeeks)
    }



    private val STUDENT_COUNT = Regex("\\s*\\(\\d+\\)\\s*$")
    private val SUB_NUM = Regex("^\\d{1,2}\\s*(\\(\\d+\\))?$")
    private val SUB_WORD = Regex("^\\d\\s*подгр", RegexOption.IGNORE_CASE)
    private val LEADING = Regex("^(\\d{1,2})")
    private val HALF = Regex("\\((\\d)\\)$")
    private val COURSE_IN_SPEC = Regex("курс\\s*(\\d)\\s*/\\s*(\\d+)", RegexOption.IGNORE_CASE)
    private val COURSE_SHORT = Regex("(\\d)/(9|11)\\s*$")
    private val COURSE_IN_CODE = Regex("-(\\d)\\d$")

    private val AFTER9 = Regex("[ОOо0]9-")
    private val AFTER11 = Regex("-[ОOо]-")

    fun specName(s0: String): String {
        var s = norm(s0)
        s = s.replace(Regex("/?\\s*курс\\s*\\d\\s*/\\s*\\d+", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("\\s*\\d/\\d+\\s*$"), "")
        s = s.replace(Regex("\\(\\d+\\)"), "").trim(' ', '/')
        s = s.replace("ЭКСПЛУАТАЦЯ", "ЭКСПЛУАТАЦИЯ").lowercase()
        return s.replaceFirstChar { it.uppercase() }
    }
}
