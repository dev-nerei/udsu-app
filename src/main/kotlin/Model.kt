package udgu.dev.nerei.schedule

import kotlinx.serialization.Serializable

@Serializable
enum class Fill { None, Doubt, Mark }

@Serializable
enum class Half { Top, Bottom }

@Serializable
enum class Base { After9, After11 }

@Serializable
data class SharedGroup(val spec: String, val code: String, val subgroup: String)

@Serializable
data class RawCell(

    val n: Int,
    val start: String,
    val end: String,

    val raw: String,
    val fill: Fill = Fill.None,
    val half: Half? = null,
    val sourceColor: String? = null,
    val sharedWith: List<SharedGroup> = emptyList(),
    val possibleSharedWith: List<SharedGroup> = emptyList(),
)

typealias Week = List<List<RawCell>>

@Serializable
data class SubgroupInfo(

    val n: String,

    val col: Int,
)

@Serializable
data class GroupInfo(val code: String, val subs: List<SubgroupInfo>)

@Serializable
data class SpecInfo(

    val name: String,
    val course: Int?,
    val base: Base?,
    val groups: List<GroupInfo>,
)

class ParsedFile(
    val specs: List<SpecInfo>,
    private val lessons: Map<Int, Week>,
) {
    fun week(col: Int): Week? = lessons[col]

    val teacherNames: Map<String, List<String>> by lazy {
        CellText.teacherNames(lessons.values.asSequence().flatten().flatten())
    }
}

class ScheduleException(val kind: ErrorKind, val detail: String = "") : Exception("$kind: $detail")

enum class ErrorKind {
    NoInternet, SiteDown, Http, Timeout, NoLinks, FileGone, BadFile, HeaderNotFound, GroupGone, Unknown,
}
