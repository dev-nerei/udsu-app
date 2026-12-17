package udgu.dev.nerei.schedule

import kotlinx.serialization.Serializable

@Serializable
sealed interface Section {

    @Serializable
    data class Grade9(val building: Int?) : Section

    @Serializable
    data class Shift(val n: Int) : Section

    @Serializable
    data object Other : Section
}

@Serializable
data class Department(

    val key: String,
    val linkText: String,
    val url: String,
    val section: Section,

    val title: String,
)

object Departments {

    fun key(text: String): String = text.lowercase().replace(Regex("[\\s,.\\u00A0]+"), "")

    private val BUILDING = Regex("(\\d)\\s*корпус", RegexOption.IGNORE_CASE)
    private val SHIFT = Regex("^\\s*(\\d)\\s*смена\\s*(.*)$", RegexOption.IGNORE_CASE)
    private val GRADE9 = Regex("^\\s*9\\s*класс", RegexOption.IGNORE_CASE)

    private val shiftPrograms = mapOf(
        "диз" to "Дизайн (по отраслям)",
        "рек" to "Реклама",
        "тур" to "Туризм и гостеприимство",
        "физк" to "Физическая культура",
        "рнг" to "Разработка и эксплуатация нефтяных и газовых месторождений",
        "са" to "Сетевое и системное администрирование",
        "пб" to "Пожарная безопасность",
        "асу" to "Автоматические системы управления",
        "юр" to "Юриспруденция",
        "пд" to "Правоохранительная деятельность",
        "экон" to "Экономика и бухгалтерский учет",
        "торгд" to "Торговое дело",
        "тд" to "Торговое дело",
    )

    fun displayTitle(dep: Department, translate: (String) -> String): String {
        if (dep.section !is Section.Shift) return translate(dep.title)
        val labels = SHIFT.find(dep.linkText)?.groupValues?.get(2).orEmpty().trim(' ', ',')
        return labels.ifEmpty { dep.title }.split(',').joinToString(", ") { label ->
            val name = label.trim()
            translate(shiftPrograms[key(name)] ?: name)
        }
    }

    fun of(linkText: String, url: String): Department {
        val text = FileParser.norm(linkText)
        val k = key(text)
        if (GRADE9.containsMatchIn(text)) {
            val building = BUILDING.find(text)?.groupValues?.get(1)?.toInt()
            val title = when {
                "инжен" in k -> "Инженерное отделение"
                "гуман" in k -> "Гуманитарное отделение"
                "правов" in k -> "Правовое отделение"
                else -> text.replace(GRADE9, "").replace(BUILDING, "").trim(' ', ',', '.').ifEmpty { text }
            }
            return Department(k, text, url, Section.Grade9(building), title)
        }
        SHIFT.find(text)?.let { m ->
            val rest = m.groupValues[2].trim(' ', ',').ifEmpty { text }
            return Department(k, text, url, Section.Shift(m.groupValues[1].toInt()), rest)
        }
        return Department(k, text, url, Section.Other, text)
    }
}
