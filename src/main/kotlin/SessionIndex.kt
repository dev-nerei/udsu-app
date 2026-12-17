package udgu.dev.nerei.session

import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import udgu.dev.nerei.data.Selection
import udgu.dev.nerei.schedule.Base
import udgu.dev.nerei.schedule.Fetcher
import udgu.dev.nerei.schedule.FileMeta

@Serializable
enum class SessionKind { Exam, Consultation, Other, QualifyingExam, QualifyingConsultation }

@Serializable
data class SessionEntry(
    val date: String,
    val time: String?,
    val kind: SessionKind,
    val subject: String,
    val teacher: String?,
    val room: String?,
    val building: String?,
    val sourceText: String,
    val notation: String? = null,
    val sourceDate: String? = null,
)

@Serializable
data class SessionDocument(
    val title: String,
    val url: String,
    val department: String,
)

@Serializable
data class SessionFile(
    val source: SessionDocument,
    val meta: FileMeta,
    val digest: String,
    val groups: Map<String, List<SessionEntry>>,
    val verified: Boolean = false,
)

@Serializable
data class SessionSnapshot(
    val group: String = "",
    val files: List<SessionFile> = emptyList(),
    val checkedAt: Long = 0,
) {
    val entries get() = files.flatMap { it.groups[group].orEmpty() }
        .distinct().sortedWith(compareBy({ it.date }, { it.time ?: "99:99" }, { it.kind }))
    val sources get() = files.filter { group in it.groups || it.groups.isEmpty() }
        .ifEmpty { files }.map { it.source }
    val unreadable get() = files.any { it.groups.isEmpty() }
    val recognized get() = files.any { group in it.groups && !it.verified }
}

internal object SessionIndex {
    private val code = Regex("""(?:СП[ОO0]\s*[-–—]\s*)?([ОO0]?[9]|[ОO0])?\s*[-–—]?\s*(\d{2})\s*\.?\s*(\d{2})\s*\.?\s*(\d{2})\s*[-–—]\s*(\d{1,3})(?!\d)""", RegexOption.IGNORE_CASE)
    private val programOnly = Regex("""(?:СП[ОO0]\s*[-–—]\s*)?([ОO0]?[9]|[ОO0])?\s*[-–—]?\s*(\d{2}\.\d{2}\.\d{2})\s*$""", RegexOption.IGNORE_CASE)
    private val programCode = Regex("""\b\d{2}\.\d{2}\.\d{2}\b""")
    private val subgroupCode = Regex("""^(\d{2,3})(?:\s*\(\d+\))?$""")
    private val adminTitle = Regex("""(?<![а-яa-z])(?:са(?![а-яa-z])|сисадмин|сетев\S*\s+и\s+системн)""")
    private val families = mapOf(
        "21.02.01" to "разработка и эксплуатация",
        "20.02.04" to "пожарная безопасность",
        "27.02.04" to "автоматические системы",
        "49.02.01" to "физическая культура",
        "38.02.01" to "экономик",
        "40.02.04" to "юриспруденц",
        "40.02.01" to "юриспруденц",
        "40.02.02" to "правоохранительн",
        "38.02.08" to "торгов",
        "38.02.04" to "торгов",
        "54.02.01" to "дизайн",
        "42.02.01" to "реклам",
        "43.02.16" to "туризм",
    )

    fun groupCode(raw: String, base: Base? = null): String? {
        val match = code.find(raw.replace('З', '3').replace('з', '3')) ?: return null
        val (prefix, a, b, c, group) = match.destructured
        val normalized = when {
            '9' in prefix -> "9"
            prefix.isNotEmpty() -> "11"
            base == Base.After9 -> "9"
            base == Base.After11 -> "11"
            else -> "?"
        }
        return key(normalized, "$a.$b.$c", group)
    }

    fun selectionKey(selection: Selection): String? {
        groupCode(selection.group, selection.base)?.let {
            return if (it == "11:49.02.01:21") "9:49.02.01:21" else it
        }
        val program = programOnly.find(selection.group) ?: return null
        val group = subgroupCode.matchEntire(selection.sub.trim())?.groupValues?.get(1) ?: return null
        val selected = groupCode("${program.value.trim()}-$group", selection.base)
        return when {
            selected == "11:40.02.04:46" && selection.course == 1 -> "11:40.02.04:11"
            selected == "9:27.02.04:21" -> "11:27.02.04:21"
            else -> selected
        }
    }

    private fun key(base: String, program: String, group: String): String {
        val currentProgram = if (program == "43.02.10") "43.02.16" else program
        return "$base:$currentProgram:$group"
    }

    fun documents(doc: Document): List<SessionDocument> {
        val heading = doc.select("h1,h2,h3,h4,h5,h6")
            .firstOrNull { it.text().contains("расписание зимней экзаменационной сессии", true) }
            ?: return emptyList()
        val rank = heading.tagName().last()
        return generateSequence(heading.nextElementSibling()) { it.nextElementSibling() }
            .takeWhile { node ->
                val tag = node.tagName()
                tag != "hr" && !(tag.matches(Regex("h[1-6]")) && tag.last() <= rank)
            }
            .flatMap { it.select("a[href]").asSequence() }
            .mapNotNull { anchor ->
                val url = anchor.absUrl("href").toHttpUrlOrNull() ?: return@mapNotNull null
                if (!url.isHttps || url.host != Fetcher.HOST || !url.encodedPath.endsWith(".pdf", true)) return@mapNotNull null
                val department = anchor.closest("details")?.selectFirst("summary")?.text().orEmpty()
                SessionDocument(anchor.text().ifBlank { url.pathSegments.last().substringBeforeLast('.') }, url.toString(), department)
            }.distinctBy { it.url }.toList()
    }

    fun candidates(documents: List<SessionDocument>, selection: Selection, key: String): List<SessionDocument> {
        val (base, spec, group) = key.split(':')
        val family = families[spec] ?: selection.specName.lowercase().split(Regex("""[^а-яё]+""")).firstOrNull { it.length >= 5 }
        val course = selection.course ?: group.firstOrNull()?.digitToIntOrNull()
        return documents.filter { doc ->
            val title = doc.title.lowercase().replace('ё', 'е')
            val familyMatches = family != null && family.replace('ё', 'е') in title
            val explicitCode = spec in title
            val admin = adminTitle.containsMatchIn(title)
            val combined = title.any { it in ",;/+" }
            val taggedCourse = Regex("""\b([1-6])\s*(?:[-–]\s*11\b|курс)""").find(title)?.groupValues?.get(1)?.toInt()
            val taggedGroups = Regex("""\b(\d{2,3}(?:\s+и\s+\d{2,3})*)\s+гр(?:упп\w*)?\b""")
                .find(title)?.groupValues?.get(1)?.split(Regex("""\s+и\s+"""))
            val after11 = Regex("""\b[1-6]\s*[-–]\s*11\b""").containsMatchIn(title)
            val unclassified = !programCode.containsMatchIn(title) && families.values.none { it in title }
            (familyMatches || explicitCode || (admin && spec == "09.02.06") || (unclassified && (!admin || combined))) &&
                (taggedCourse == null || course == null || taggedCourse == course) &&
                (taggedGroups == null || group in taggedGroups) &&
                (!after11 || base != "9")
        }
    }
}
