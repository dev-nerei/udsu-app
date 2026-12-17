package udgu.dev.nerei.schedule

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters

data class Lesson(val cell: RawCell, val info: CellInfo, val audience: String? = null)

enum class CardState { Normal, Now, Past, Cancel, Dim, Doubt, Mark }

sealed interface Badge {
    data object Cancel : Badge
    data class From(val date: DayMonth) : Badge
    data object Doubt : Badge
    data object Mark : Badge
    data class HalfRow(val half: Half) : Badge
    data class Now(val minutesLeft: Int) : Badge
    data class Soon(val minutes: Int) : Badge
}

sealed interface DayItem {

    data class Gap(val kind: GapKind, val minutes: Int) : DayItem

    data class Card(
        val lesson: Lesson,
        val state: CardState,
        val badge: Badge?,

        val halfNote: Half?,

        val progress: Float = 0f,
    ) : DayItem {
        val counts: Boolean get() = state != CardState.Cancel && state != CardState.Dim
    }
}

enum class GapKind { Break, Window, Or }

data class DayView(val items: List<DayItem>) {
    val cards: List<DayItem.Card> get() = items.filterIsInstance<DayItem.Card>()
    val real: List<DayItem.Card> get() = cards.filter { it.counts }
}

object DayPlan {
    const val SOON_MINUTES = 180
    private val winterSession = LocalDate.of(2026, 12, 21)..LocalDate.of(2026, 12, 27)
    private val newYearBreak = LocalDate.of(2026, 12, 29)..LocalDate.of(2027, 1, 10)

    fun minutes(hm: String): Int {
        val p = hm.split(':')
        return p[0].toInt() * 60 + p.getOrElse(1) { "0" }.toInt()
    }

    fun supportsDay(date: LocalDate, course: Int?): Boolean =
        date.dayOfWeek != DayOfWeek.SUNDAY || date in newYearBreak || (course == 1 && date in winterSession)

    fun baseMonday(today: LocalDate, course: Int? = null): LocalDate =
        startDay(today, course).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun startDay(today: LocalDate, course: Int? = null): LocalDate =
        if (supportsDay(today, course)) today else today.plusDays(1)

    fun build(week: List<List<Lesson>>, date: LocalDate, now: LocalDateTime, yearStart: Int): DayView {
        if (date.dayOfWeek == DayOfWeek.SUNDAY || date in newYearBreak) return DayView(emptyList())
        val day = week.getOrNull(date.dayOfWeek.value - 1) ?: return DayView(emptyList())
        val isToday = now.toLocalDate() == date
        val nowMin = now.hour * 60 + now.minute
        val parity = WeekParity.at(date)
        val calendarYear = yearStart.takeIf { it > 0 } ?: Fetcher.defaultYear(date)
        fun matches(d: DayMonth) = d.dateIn(calendarYear) == date

        val out = ArrayList<DayItem>()
        var prevEnd: Int? = null
        var prevN: Int? = null
        var hadNext = false
        val relevant = day.filter { (_, info) ->
            (info.only.isEmpty() || info.only.any(::matches)) &&
                (info.until?.dateIn(calendarYear)?.let { date <= it } ?: true) &&
                (info.only.isNotEmpty() || parity == null || info.parity == null || info.parity == parity || info.cancel.any(::matches))
        }
        val replacements = relevant.filter { it.info.only.isNotEmpty() }.mapTo(HashSet()) { it.cell }
        for (lesson in relevant) {
            if (lesson.cell in replacements && lesson.info.only.isEmpty()) continue
            val room = lesson.info.classrooms[parity]
            val cell = lesson.cell
            val corrected = if (cell.n == 5 && cell.start == "15:30" && cell.end == "16:50")
                lesson.copy(cell = cell.copy(end = "17:00")) else lesson
            val l = if (room == null) corrected else corrected.copy(info = corrected.info.copy(room = room.room, building = room.building))
            val info = l.info
            val s = minutes(l.cell.start)
            val e = minutes(l.cell.end)
            if (prevEnd != null) {
                out += when (l.cell.n) {
                    prevN -> DayItem.Gap(GapKind.Or, 0)
                    prevN!! + 1 -> DayItem.Gap(GapKind.Break, maxOf(0, s - prevEnd))
                    else -> DayItem.Gap(GapKind.Window, maxOf(0, s - prevEnd))
                }
            }
            prevEnd = e
            prevN = l.cell.n

            var state = CardState.Normal
            var badge: Badge? = null
            var halfNote: Half? = null
            val fromDate = info.from?.dateIn(calendarYear)
            when {
                info.cancel.any(::matches) -> { state = CardState.Cancel; badge = Badge.Cancel }
                fromDate != null && date < fromDate -> { state = CardState.Dim; badge = Badge.From(info.from) }
                l.cell.fill == Fill.Doubt -> { state = CardState.Doubt; badge = Badge.Doubt }
                l.cell.fill == Fill.Mark -> { state = CardState.Mark; badge = Badge.Mark }
            }
            l.cell.half?.let { h -> if (badge == null) badge = Badge.HalfRow(h) else halfNote = h }
            var progress = 0f
            if (isToday && state != CardState.Cancel && state != CardState.Dim) {
                when {
                    nowMin in s until e -> {
                        (badge as? Badge.HalfRow)?.let { halfNote = it.half }
                        state = CardState.Now
                        badge = Badge.Now(e - nowMin)
                        progress = (nowMin - s).toFloat() / maxOf(1, e - s)
                    }
                    nowMin >= e -> { state = CardState.Past; if (badge !is Badge.HalfRow) badge = null }
                    !hadNext && s - nowMin <= SOON_MINUTES -> {
                        if (badge == null) badge = Badge.Soon(s - nowMin)
                        hadNext = true
                    }
                }
            }
            out += DayItem.Card(l, state, badge, halfNote, progress)
        }
        return DayView(out)
    }

    fun holiday(d: LocalDate, course: Int? = null): Holiday? {
        if (d in newYearBreak) return Holiday.NewYearBreak
        if (course == 1 && d in winterSession) return Holiday.WinterSession
        return publicHoliday(d)
    }

    private fun publicHoliday(d: LocalDate): Holiday? = when (d.monthValue to d.dayOfMonth) {
        1 to 1 -> Holiday.NewYear
        1 to 7 -> Holiday.Christmas
        2 to 23 -> Holiday.Defender
        3 to 8 -> Holiday.Women
        5 to 1 -> Holiday.Labour
        5 to 9 -> Holiday.Victory
        6 to 12 -> Holiday.Russia
        11 to 4 -> Holiday.Unity
        else -> if (d.monthValue == 1 && d.dayOfMonth in 2..8) Holiday.NewYearBreak else null
    }
}

enum class Holiday { NewYear, NewYearBreak, WinterSession, Christmas, Defender, Women, Labour, Victory, Russia, Unity }
