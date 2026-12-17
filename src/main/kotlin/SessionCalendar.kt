package udgu.dev.nerei.session

import udgu.dev.nerei.schedule.Badge
import udgu.dev.nerei.schedule.DayPlan
import udgu.dev.nerei.schedule.Faculty
import udgu.dev.nerei.schedule.TeacherDirectory
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.DayOfWeek
import java.time.LocalDate

internal class SessionCalendar(entries: List<SessionEntry>) {
    private val byDay = entries.groupBy { LocalDate.parse(it.date) }.toSortedMap()
    private val sessionStart = LocalDate.of(2026, 12, 21)
    private val weeks = byDay.keys.mapTo(sortedSetOf(sessionStart)) { it.with(DayOfWeek.MONDAY) }

    fun entries(day: LocalDate): List<SessionEntry> = byDay[day].orEmpty()

    fun firstDay(today: LocalDate): LocalDate {
        if (today in sessionStart..sessionStart.plusDays(5)) return today
        val dates = byDay.keys
        if (dates.none { it >= sessionStart } && dates.none { it >= today }) return sessionStart
        return dates.firstOrNull { it >= today } ?: dates.lastOrNull() ?: sessionStart
    }

    fun containsWeek(day: LocalDate): Boolean = day.with(DayOfWeek.MONDAY) in weeks

    fun days(monday: LocalDate): Int = if (monday.plusDays(6) in byDay) 7 else 6

    fun adjacentWeek(day: LocalDate, direction: Int): LocalDate? {
        val week = day.with(DayOfWeek.MONDAY)
        return if (direction < 0) weeks.lastOrNull { it < week } else weeks.firstOrNull { it > week }
    }

    fun moveWeek(day: LocalDate, direction: Int): LocalDate? {
        val week = adjacentWeek(day, direction) ?: return null
        return week.plusDays(minOf(day.dayOfWeek.value, days(week)) - 1L)
    }

    fun shift(day: LocalDate, direction: Int): LocalDate? {
        val week = day.with(DayOfWeek.MONDAY)
        val next = day.plusDays(direction.toLong())
        if (next >= week && next < week.plusDays(days(week).toLong())) return next
        val adjacent = adjacentWeek(day, direction) ?: return null
        return if (direction > 0) adjacent else adjacent.plusDays(days(adjacent) - 1L)
    }
}

internal fun List<SessionEntry>.nextStart(now: LocalDateTime): Pair<Int, Badge.Soon>? =
    mapIndexedNotNull { index, entry ->
        if (entry.date != now.toLocalDate().toString()) return@mapIndexedNotNull null
        val time = entry.time ?: return@mapIndexedNotNull null
        val start = runCatching { LocalTime.parse(time) }.getOrNull() ?: return@mapIndexedNotNull null
        val minutes = start.toSecondOfDay() / 60 - now.toLocalTime().toSecondOfDay() / 60
        if (minutes in 1..DayPlan.SOON_MINUTES) index to Badge.Soon(minutes) else null
    }.minByOrNull { it.second.minutes }

private val joinedInitials = Regex("""(?<=\p{Lu}\.)(?=\p{Lu}\.)""")

internal fun SessionEntry.teacherNames(): List<String> =
    teacher.orEmpty().split(',', ';', '\n').map { it.trim().replace(joinedInitials, " ") }.filter { it.isNotEmpty() }

internal fun SessionEntry.teacherFullName(label: String): String? =
    Faculty.resolve(label, subject)?.takeIf { it in TeacherDirectory.directory }
