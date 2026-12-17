package udgu.dev.nerei.schedule
fun Week.parsed(teacherNames: Map<String, List<String>> = emptyMap()): List<List<Lesson>> {
    val names = teacherNames.ifEmpty { CellText.teacherNames(asSequence().flatten()) }
    val parts = HashMap<String, List<CellInfo>>()
    return map { day ->
        day.flatMap { cell ->
            parts.getOrPut(cell.raw) { CellRules.parts(cell.raw).map { CellText.withTeacher(it, names) } }
                .map { Lesson(cell, it) }
        }
    }
}
