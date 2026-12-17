package udgu.dev.nerei.schedule

import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class WeekParity {
    Numerator, Denominator;

    companion object {
        private val anchor = LocalDate.of(2026, 8, 31)
        private val last = LocalDate.of(2027, 2, 28)

        fun at(date: LocalDate): WeekParity? =
            if (date in anchor..last) entries[(ChronoUnit.DAYS.between(anchor, date) / 7 % 2).toInt()]
            else null
    }
}

data class Classroom(val room: String, val building: String)

internal object CellRules {
    private const val DATE = """(\d{1,2})[.,]\s*(\d{1,2})(?:\.(20\d{2}|\d{2}))?\.?(?![\d/:])"""
    private const val CANCEL = """(?:отмена|не\s*б[уy]?дет)"""
    private const val WEEK = """(?:по\s+)?(числ(?:итель)?|знам(?:енатель)?)\.?"""
    private const val ROOM = """(\d{1,3}[а-яa-z]?)/(\d{1,2})"""
    private val date = Regex(DATE)
    private val start = Regex("""^(?:[сc][оo]?\s*|только\s*(?:в\s+)?)(?=$DATE)""", RegexOption.IGNORE_CASE)
    private val separator = Regex("""^и\s+|^[\s,;]+""", RegexOption.IGNORE_CASE)
    private val cancelled = Regex("""^$CANCEL\s*[:–-]?\s*""", RegexOption.IGNORE_CASE)
    private val cancelBoundary = Regex("""(?:[,;]\s*|\s+)(?=$CANCEL\s*[А-ЯЁ])""", RegexOption.IGNORE_CASE)
    private val courseCode = Regex("""(?:^|\s)(?:МДК|ПМ|ОП|СГЦ|ОУД|УП|ПП)\.?$""", RegexOption.IGNORE_CASE)
    private val dateBoundary = Regex("""(?:[,;]\s*|\s+)(?=(?:[сc][оo]?\s*)?$DATE)""", RegexOption.IGNORE_CASE)
    private val inlineOnly = Regex("""(?<![а-яё])(?:только\s*(?:в\s+)?|(?:зач[её]т|экзамен)\s+)(?=$DATE)""", RegexOption.IGNORE_CASE)
    private val lastLesson = Regex("""^(?:посл\.?\s*зан\.?|последнее\s+занятие|до)\s*[:–-]?\s*$DATE$""", RegexOption.IGNORE_CASE)
    private val parity = Regex("""^$WEEK$""", RegexOption.IGNORE_CASE)
    private val trailingParity = Regex("""(?<![а-яё])$WEEK(?=[\s),;/]|$)""", RegexOption.IGNORE_CASE)
    private val leadingParity = Regex("""^$WEEK\s+(?=[А-ЯЁ])""", RegexOption.IGNORE_CASE)
    private val roomFirst = Regex("""$ROOM\s*\(?\s*$WEEK\s*\)?\s*[,;/]\s*$ROOM\s*\(?\s*$WEEK\s*\)?""", RegexOption.IGNORE_CASE)
    private val weekFirst = Regex("""\(?\s*$WEEK\s*$ROOM\s*[,;/]\s*$WEEK\s*$ROOM\s*\)?""", RegexOption.IGNORE_CASE)
    private val markedBoundary = Regex(
        """(?<=\))\s*[/;,]?\s*(?=(?:$WEEK\s+)?[А-ЯЁ][а-яё])|(?<=/\d)\s*[,;]\s*(?=(?:$WEEK\s+)?[А-ЯЁ][а-яё])|(?<=/\d)\s+(?=$WEEK\s+[А-ЯЁ])""",
        RegexOption.IGNORE_CASE,
    )

    data class Prefix(val remainder: String, val from: DayMonth?, val dates: List<DayMonth>, val cancel: Boolean, val only: Boolean)

    private fun dayMonth(match: MatchResult): DayMonth? {
        val (d, m, y) = match.destructured
        val day = d.toInt()
        val month = m.toInt()
        val year = y.toIntOrNull()?.let { if (y.length == 2) it + 2000 else it }
        return runCatching { java.time.MonthDay.of(month, day) }.getOrNull()?.let { DayMonth(day, month, year) }
    }

    private fun dateAtStart(text: String): MatchResult? =
        date.matchAt(text, 0)?.takeIf { dayMonth(it) != null && !text.drop(it.range.last + 1).startsWith('/') }

    fun prefix(text: String): Prefix {
        val intro = start.find(text)?.value.orEmpty()
        var rest = text.drop(intro.length)
        val dates = mutableListOf<DayMonth>()
        while (true) {
            val m = dateAtStart(rest) ?: break
            dates += dayMonth(m)!!
            rest = rest.drop(m.range.last + 1).trimStart()
            val sep = separator.find(rest)?.value.orEmpty()
            if (dateAtStart(rest.drop(sep.length)) == null) break
            rest = rest.drop(sep.length)
        }
        if (dates.isEmpty()) return Prefix(text, null, emptyList(), false, false)
        val from = dates.firstOrNull()?.takeIf { intro.startsWith("с", true) || intro.startsWith("c", true) }
        rest = rest.trimStart(' ', ',', ';', '.', '-', '–', ':')
        val cancellation = cancelled.find(rest)
        return Prefix(rest.drop(cancellation?.value?.length ?: 0), from, dates.distinct(), cancellation != null, from == null && cancellation == null)
    }

    private fun week(label: String) = if (label.startsWith("числ", true)) WeekParity.Numerator else WeekParity.Denominator

    fun parts(text: String): List<CellInfo> {
        val normalized = CellText.collapse(text)
        val startOfContent = normalized.length - prefix(normalized).remainder.length
        val candidates = (dateBoundary.findAll(normalized) + cancelBoundary.findAll(normalized) + markedBoundary.findAll(normalized))
            .sortedBy { it.range.first }
        val clauses = mutableListOf<String>()
        var begin = 0
        for (m in candidates) {
            val at = m.range.first
            val next = at + m.value.length
            if (at <= maxOf(begin, startOfContent) || next >= normalized.length) continue
            val before = normalized.substring(0, at)
            if (before.count { it == '(' } > before.count { it == ')' }) continue
            val left = normalized.substring(begin, at).trim()
            val right = normalized.substring(next)
            if (prefix(left).remainder.isBlank()) continue
            val rightPrefix = prefix(right)
            if (rightPrefix.dates.isNotEmpty()) {
                if (courseCode.containsMatchIn(left)) continue
                if (!rightPrefix.remainder.any { it.isLetter() } || rightPrefix.remainder.startsWith("и в ", true)) continue
            } else if (cancelled.find(right) == null) {
                val leftParity = parityIn(left)
                val rightParity = parityIn(right)
                if (leftParity == null || rightParity == null || leftParity == rightParity ||
                    !rightPrefix.remainder.any { it.isLetter() }) continue
            }
            clauses += left
            begin = next
        }
        clauses += normalized.substring(begin)
        val firstDates = prefix(clauses.first()).dates
        return clauses.map { clause ->
            val cancel = cancelled.find(clause)
            if (cancel != null && firstDates.isNotEmpty()) {
                CellText.parse(firstDates.joinToString(", ", transform = DayMonth::sourceText) + " " + clause)
            } else {
                val leading = leadingParity.find(clause)
                val info = CellText.parse(clause.drop(leading?.value?.length ?: 0))
                info.copy(parity = leading?.let { week(it.groupValues[1]) } ?: info.parity)
            }
        }
    }

    fun inlineDates(text: String): Pair<String, List<DayMonth>>? {
        val match = inlineOnly.find(text) ?: return null
        val restriction = prefix(text.substring(match.range.last + 1))
        if (!restriction.only) return null
        val rest = restriction.remainder
        val label = match.value.trimEnd().takeUnless { it.startsWith("только", true) }.orEmpty()
        val body = listOf(text.substring(0, match.range.first).trimEnd(), label, rest)
            .filter { it.isNotEmpty() }.joinToString(" ")
        return body to restriction.dates
    }

    private fun parityIn(text: String): WeekParity? =
        leadingParity.find(text)?.let { week(it.groupValues[1]) }
            ?: trailingParity(text)

    fun trailingParity(text: String): WeekParity? = trailingParity.findAll(text).map { week(it.groupValues[1]) }.distinct().singleOrNull()

    fun parityNote(text: String): WeekParity? = parity.matchEntire(text)?.let { week(it.groupValues[1]) }
    fun endNote(text: String): DayMonth? = lastLesson.matchEntire(text)?.let(::dayMonth)

    fun classrooms(text: String): Map<WeekParity, Classroom> {
        val roomMatch = roomFirst.find(text)
        val weekMatch = weekFirst.find(text)
        val result = when {
            roomMatch != null -> roomMatch.destructured.let { (a, b, w1, c, d, w2) ->
                mapOf(week(w1) to Classroom(a, b), week(w2) to Classroom(c, d))
            }
            weekMatch != null -> weekMatch.destructured.let { (w1, a, b, w2, c, d) ->
                mapOf(week(w1) to Classroom(a, b), week(w2) to Classroom(c, d))
            }
            else -> emptyMap()
        }
        return result.takeIf { it.size == 2 }.orEmpty()
    }
}
