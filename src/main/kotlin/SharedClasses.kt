package udgu.dev.nerei.schedule

import java.util.IdentityHashMap

internal object SharedClasses {
    private val groupReference = Regex(
        """(?<![а-яёa-z0-9])(?:спо[\s–—-]|(?:гр\.|групп[ауы]|подгрупп[ауы])\s*(?:№\s*)?(?:\d|спо))""",
        RegexOption.IGNORE_CASE,
    )

    fun groupSpecific(text: String): Boolean = groupReference.containsMatchIn(text)

    private data class Slot(val day: Int, val start: String, val end: String, val half: Half?)
    private data class Entry(val group: SharedGroup, val cell: RawCell)

    fun possible(weeks: Map<Int, Week>, groupsByColumn: Map<Int, SharedGroup>): Map<RawCell, List<SharedGroup>> {
        val bySlot = LinkedHashMap<Slot, MutableList<Entry>>()
        for ((column, group) in groupsByColumn.toSortedMap()) {
            val week = weeks[column].orEmpty()
            for ((day, cells) in week.withIndex()) for (cell in cells) {
                if (!isGreen(cell.sourceColor) || groupSpecific(cell.raw)) continue
                val slot = Slot(day, cell.start, cell.end, cell.half)
                bySlot.getOrPut(slot) { ArrayList() } += Entry(group, cell)
            }
        }
        val names by lazy { CellText.teacherNames(weeks.values.asSequence().flatten().flatten()) }
        val result = IdentityHashMap<RawCell, List<SharedGroup>>()
        for (entries in bySlot.values) {
            if (entries.map(Entry::group).distinct().size < 2) continue
            val byLesson = entries.mapNotNull { entry ->
                val info = CellRules.parts(entry.cell.raw).singleOrNull() ?: return@mapNotNull null
                val resolved = CellText.withTeacher(info, names)
                val teacher = resolved.teacher?.takeIf { ' ' in it } ?: return@mapNotNull null
                val room = info.room ?: return@mapNotNull null
                if (info.subject.isBlank() || info.building == null || info.classrooms.isNotEmpty()) return@mapNotNull null
                val key = info.copy(
                    subject = normalize(info.subject), teacher = normalize(teacher), room = normalize(room), teacherFullName = resolved.teacherFullName?.let(::normalize),
                )
                key to entry
            }.groupBy({ it.first }, { it.second })
            for (matching in byLesson.values) {
                val groups = matching.map(Entry::group).distinct()
                if (groups.size < 2) continue
                for ((group, cell) in matching) result[cell] = groups.filter { it != group }
            }
        }
        return result
    }

    private fun isGreen(color: String?): Boolean {
        val rgb = color?.removePrefix("#")?.toIntOrNull(16) ?: return false
        val red = rgb shr 16 and 255
        val green = rgb shr 8 and 255
        val blue = rgb and 255
        return green - red >= 24 && green - blue >= 24
    }

    private fun normalize(text: String) = CellText.collapse(text).lowercase().replace('ё', 'е')
}
