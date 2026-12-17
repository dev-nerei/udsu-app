package udgu.dev.nerei.schedule

import kotlinx.serialization.Serializable

@Serializable
data class DayMonth(val d: Int, val m: Int, val year: Int? = null) {
    override fun toString() = "$d.%02d".format(m)
    fun sourceText() = year?.let { "$this.$it" } ?: toString()

    fun dateIn(yearStart: Int): java.time.LocalDate? =
        runCatching { java.time.LocalDate.of(year ?: if (m >= 9) yearStart else yearStart + 1, m, d) }.getOrNull()
}

@Serializable
sealed interface Note {
    @Serializable data class From(val date: DayMonth) : Note
    @Serializable data class Only(val dates: List<DayMonth>) : Note
    @Serializable data class Cancel(val dates: List<DayMonth>) : Note
    @Serializable data object Lecture : Note
    @Serializable data object Practice : Note

    @Serializable data class Text(val text: String) : Note
}

data class CellInfo(

    val subject: String,
    val teacher: String? = null,
    val room: String? = null,

    val roomIsName: Boolean = false,
    val building: String? = null,
    val notes: List<Note> = emptyList(),
    val cancel: List<DayMonth> = emptyList(),
    val only: List<DayMonth> = emptyList(),
    val from: DayMonth? = null,
    val until: DayMonth? = null,
    val parity: WeekParity? = null,
    val classrooms: Map<WeekParity, Classroom> = emptyMap(),
    val teacherFullName: String? = null,
)

object CellText {

    val SUBJECTS = listOf(
        "Физическая культура", "Иностранный язык", "Русский язык", "Обществознание", "Информатика",
        "Математика", "Литература", "География", "Биология", "История", "Физика", "Химия", "ОБиЗР",
    )

    private val WS = Regex("[\\s\\u00A0]+")
    private val LEAD_ROOM = Regex("^(\\d{1,3}[а-яa-z]?)\\s*/\\s*(\\d{1,2})(?!\\d)\\s*", RegexOption.IGNORE_CASE)
    private val NAMED_ROOM = Regex("(\\d)\\s*корп(?:ус|\\.)?\\s*(.*)$", RegexOption.IGNORE_CASE)
    private val ROOM = Regex("(\\d{1,3}[а-яa-z]?)\\s*/\\s*(\\d)[\\s.]*$", RegexOption.IGNORE_CASE)
    private val PARENS = Regex("\\(([^()]*)\\)")
    private val FULL_TEACHER = Regex("([А-ЯЁ][а-яё]+(?:-[А-ЯЁ][а-яё]+)?)\\s*\\.?\\s*([А-ЯЁ])\\.\\s*([А-ЯЁ])\\.?")
    private val TEACHER_FULL_NAME = Regex("""(?:^|\s)([А-ЯЁ][а-яё]+(?:-[А-ЯЁ][а-яё]+)? [А-ЯЁ][а-яё]+ [А-ЯЁ][а-яё]+(?:ович|евич|овна|евна|ична))(?=$|[\s,.;(\d])""")
    private val CAP_WORD = Regex("^[А-ЯЁ][а-яё]{2,}[,.]?$")
    private val SURNAME = Regex("^[А-ЯЁ][а-яё]+(ова|ева|ёва|ина|ына|ская|цкая|ов|ев|ёв|ин|ын|ий|ой|ых|их|ко|ук|юк|ич|ец|ет)$")

    fun collapse(s: String): String = s.replace(WS, " ").trim()

    private fun cap(s: String) = s.replaceFirstChar { it.uppercase() }

    fun teacherNames(cells: Sequence<RawCell>): Map<String, List<String>> =
        cells.map { it.raw }.distinct().flatMap { raw ->
            val normalized = collapse(raw)
            FULL_TEACHER.findAll(normalized).map { m ->
                m.groupValues[1].lowercase().replace('ё', 'е') to
                    "${m.groupValues[1]} ${m.groupValues[2]}.${m.groupValues[3]}."
            } + TEACHER_FULL_NAME.findAll(normalized).map { m ->
                val fullName = m.groupValues[1]
                fullName.substringBefore(' ').lowercase().replace('ё', 'е') to TeacherDirectory.shortName(fullName)
            }
        }.groupBy({ it.first }, { it.second }).mapValues { (_, names) ->
            names.distinctBy { it.lowercase().replace('ё', 'е') }
        }

    fun withTeacher(info: CellInfo, names: Map<String, List<String>>): CellInfo {
        val teacher = info.teacher ?: return info
        if (info.teacherFullName != null) return info
        if (' ' in teacher) return info.copy(teacherFullName = TeacherDirectory.fullName(teacher))
        val candidates = names[teacher.lowercase().replace('ё', 'е')].orEmpty()
        val byDiscipline = TeacherDirectory.byDiscipline(teacher, info.subject)
        val short = if (candidates.isEmpty()) byDiscipline else candidates.singleOrNull()
        if (short == null) return info
        return info.copy(teacher = short, teacherFullName = TeacherDirectory.fullName(short))
    }

    fun parse(raw: String): CellInfo {
        val prefix = CellRules.prefix(collapse(raw))
        var t = prefix.remainder
        val notes = ArrayList<Note>()
        val from = prefix.from
        var cancel = prefix.dates.takeIf { prefix.cancel }.orEmpty()
        var only = prefix.dates.takeIf { prefix.only }.orEmpty()
        from?.let { notes += Note.From(it) }
        if (cancel.isNotEmpty()) notes += Note.Cancel(cancel)
        if (only.isNotEmpty()) notes += Note.Only(only)
        CellRules.inlineDates(t)?.let { (text, dates) ->
            t = text
            if (only.isEmpty()) {
                only = dates
                notes += Note.Only(dates)
            }
        }
        var until: DayMonth? = null
        val parities = mutableSetOf<WeekParity>()
        val rooms = CellRules.classrooms(t)
        var room: String? = null
        var building: String? = null
        var roomIsName = false
        LEAD_ROOM.find(t)?.let { m ->
            room = m.groupValues[1]; building = m.groupValues[2]
            t = t.substring(m.range.last + 1)
        }

        t = PARENS.replace(t) { m ->
            val x = m.groupValues[1].replace(Regex("[,\\s]+$"), "").trim()
            CellRules.endNote(x)?.let { until = it }
            if (rooms.isEmpty()) CellRules.parityNote(x)?.let { parities += it }
            val restriction = if (x.firstOrNull()?.isDigit() == true || x.startsWith("только", true)) CellRules.prefix(x) else null
            if (restriction != null && restriction.remainder.isBlank()) {
                if (restriction.cancel && cancel.isEmpty()) cancel = restriction.dates
                if (restriction.only && only.isEmpty() && x.startsWith("только", true)) only = restriction.dates
            }
            when {
                x.isEmpty() -> {}
                Regex("^лек\\.?$", RegexOption.IGNORE_CASE).matches(x) -> notes += Note.Lecture
                Regex("^практ?\\.?$", RegexOption.IGNORE_CASE).matches(x) -> notes += Note.Practice
                Regex("^лек[,.]?\\s*практ?\\.?$", RegexOption.IGNORE_CASE).matches(x) -> { notes += Note.Lecture; notes += Note.Practice }
                else -> notes += Note.Text(x)
            }
            " "
        }
        t = collapse(t)

        var namedNeedsText = false
        val named = NAMED_ROOM.find(t)
        if (named != null && room == null) {
            building = named.groupValues[1]
            roomIsName = true
            val nm = named.groupValues[2].replace(Regex("[.,]"), " ").let(::collapse).replace("спротзал", "спортзал", true)
            if (nm.isNotEmpty()) room = cap(nm.lowercase()) else namedNeedsText = true
            t = t.substring(0, named.range.first).trim()
        } else if (room == null) {
            ROOM.find(t)?.let { m ->
                room = m.groupValues[1]; building = m.groupValues[2]
                t = t.substring(0, m.range.first).trim()
            }
        }

        var subject: String
        var teacher: String? = null
        var rest = ""
        if ("М ерзлякова А.М" in t) t = t.replace("М ерзлякова А.М", "Мерзлякова А.М")
        val fullName = TEACHER_FULL_NAME.find(t)
        val full = FULL_TEACHER.find(t)
        if (fullName != null && full == null) {
            subject = t.substring(0, fullName.range.first)
            teacher = TeacherDirectory.shortName(fullName.groupValues[1])
            rest = t.substring(fullName.range.last + 1)
        } else if (full != null) {
            subject = t.substring(0, full.range.first)
            teacher = "${full.groupValues[1]} ${full.groupValues[2]}.${full.groupValues[3]}."
            rest = t.substring(full.range.last + 1)
        } else {
            val ws = t.split(' ').filter { it.isNotEmpty() }
            var idx = (1 until ws.size).firstOrNull { CAP_WORD.matches(ws[it]) && ws[it - 1][0].isLowerCase() } ?: -1
            if (idx < 0) {
                SUBJECTS.firstOrNull { t.startsWith("$it ") }?.let { s ->
                    val n = s.split(' ').size

                    if (ws.getOrNull(n)?.let { SURNAME.matches(it.trimEnd(',', '.')) } == true) idx = n
                }
            }
            if (idx < 0 && ws.size >= 2 && SURNAME.matches(ws.last().trimEnd('.', ','))) idx = ws.size - 1
            when {
                idx > 0 -> {
                    subject = ws.subList(0, idx).joinToString(" ")
                    teacher = ws[idx].trimEnd(',', '.')
                    rest = ws.subList(idx + 1, ws.size).joinToString(" ")
                }
                ws.size == 1 && ws[0] !in SUBJECTS && SURNAME.matches(ws[0]) -> { subject = ""; teacher = ws[0] }
                else -> subject = t
            }
        }
        subject = subject.trim('.', ',', ' ')
        rest = rest.trimStart('.', ',', ' ').trimEnd()
        if (namedNeedsText && rest.isNotEmpty()) { room = cap(rest.trimEnd('.')); rest = "" }
        if (rooms.isEmpty()) CellRules.parityNote(rest)?.let { parities += it }
        if (parities.isEmpty() && rooms.isEmpty() && rest.matches(Regex("""(?:по\s+)?(?:числ(?:итель)?|знам(?:енатель)?)\.?(?:\s+\d{1,3}[а-яa-z]?/\d)?""", RegexOption.IGNORE_CASE))) {
            CellRules.trailingParity(rest)?.let { parities += it }
        }
        if (rest.isNotEmpty() && rest.any { it.isLetterOrDigit() }) notes += Note.Text(rest)

        return CellInfo(
            subject = if (subject.isEmpty()) "" else cap(subject),
            teacher = teacher,
            room = room,
            roomIsName = roomIsName,
            building = building,
            notes = notes,
            cancel = cancel,
            only = only,
            from = from,
            until = until,
            parity = parities.singleOrNull(),
            classrooms = rooms,
            teacherFullName = fullName?.groupValues?.get(1)?.takeIf { TeacherDirectory.shortName(it) == teacher },
        )
    }
}
