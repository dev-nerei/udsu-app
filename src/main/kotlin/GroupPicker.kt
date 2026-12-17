package udgu.dev.nerei.ui

import udgu.dev.nerei.data.Selection
import udgu.dev.nerei.schedule.SpecInfo

private val numberedGroup = Regex("""^(.+\d{2}\.\d{2}\.\d{2})-(\d{2,3})$""")

internal data class PickerSub(val code: String, val raw: String, val label: String)
internal data class PickerGroup(val code: String, val subs: List<PickerSub>)

private fun displayNumber(code: String, sub: String): String {
    if (code.endsWith("-О-40.02.04") && sub == "46") return "11"
    val number = numberedGroup.matchEntire(code)?.groupValues?.get(2) ?: return sub
    return when (sub) {
        "", number -> number
        else -> if (sub.startsWith("$number (")) sub else "$number ($sub)"
    }
}

internal val Selection.displayGroup get() = numberedGroup.matchEntire(group)?.groupValues?.get(1) ?: group
internal val Selection.displaySub get() = displayNumber(group, sub)

internal val SpecInfo.pickerGroups: List<PickerGroup>
    get() = groups.groupBy { numberedGroup.matchEntire(it.code)?.groupValues?.get(1) ?: it.code }
        .map { (code, rows) ->
            PickerGroup(code, rows.flatMap { row ->
                row.subs.map { PickerSub(row.code, it.n, displayNumber(row.code, it.n)) }
            })
        }
