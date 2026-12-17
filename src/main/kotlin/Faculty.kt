package udgu.dev.nerei.schedule

import kotlinx.serialization.Serializable
import udgu.dev.nerei.data.*
import udgu.dev.nerei.session.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

@Serializable
internal data class TeachingSlot(val day: Int, val cell: RawCell, val group: String, val spec: String, val course: Int?)
@Serializable
internal data class TeachingFile(
    val key: String, val meta: FileMeta, val teachers: Map<String,List<TeachingSlot>>,
    val names: Map<String,List<String>>, val groups: Map<String,String>,
)
@Serializable
internal data class FacultyCache(
    val files: List<TeachingFile> = emptyList(), val exams: List<SessionFile> = emptyList(),
    val at: Long = 0, val examAt: Long = 0, val year: Int = 0,
    val missing: List<String> = emptyList(), val examMissing: List<String> = emptyList(),
)


internal object Faculty {
    private val initials = Regex("""[А-ЯЁ][а-яё-]+ [А-ЯЁ]\.[А-ЯЁ]\.""")
    private val space = Regex("""\s+""")
    private val single by lazy { TeacherDirectory.directory.groupBy { it.substringBefore(' ') } }

    fun resolve(label: String?, subject: String): String? {
        val name = label?.trim()?.replace(". ", ".") ?: return null
        TeacherDirectory.fullName(name)?.let { return it }
        if (initials.matches(name) || name in TeacherDirectory.directory) return name
        if (' ' in name) return null
        return when (name) {
            "Гай" -> if (subject.startsWith("Иностранный")) "Гай Мария Дмитриевна" else null
            "Никитина" -> if (subject.startsWith("Математ")) "Никитина Мария Васильевна" else null
            "Наговицына" -> if (subject == "Метрология и стандартизация") "Наговицына И.В." else null
            else -> single[name]?.singleOrNull()
        }
    }

    fun index(key: String, file: ParsedFile, meta: FileMeta): TeachingFile {
        val people = mutableMapOf<String, MutableSet<TeachingSlot>>()
        val groups = mutableMapOf<String,String>()
        val teachers = HashMap<String,Set<String>>()
        for (spec in file.specs) for (group in spec.groups) for (sub in group.subs) {
            val selection = Selection(key, spec.name, spec.course, spec.base, group.code, sub.n)
            val groupKey = SessionIndex.selectionKey(selection)
            val number = groupKey?.substringAfterLast(':') ?: group.code.substringAfterLast('-')
            val suffix = sub.n.takeUnless { groupKey=="11:40.02.04:11" && it=="46" }?.takeIf { it.isNotBlank() && it != number && !it.startsWith("$number ") }
            val groupLabel = if (sub.n.startsWith("$number ")) sub.n else if (suffix == null) number else "$number ($suffix)"
            if (groupKey != null) groups[groupKey] = spec.name
            file.week(sub.col)?.forEachIndexed { day, cells ->
                for (cell in cells) {
                    val ids = teachers.getOrPut(cell.raw) {
                        CellRules.parts(cell.raw).mapNotNull { part ->
                            val info = CellText.withTeacher(part,file.teacherNames)
                            resolve(info.teacherFullName ?: info.teacher,info.subject)
                        }.toSet()
                    }
                    for (id in ids) people.getOrPut(id) { linkedSetOf() }.add(
                        TeachingSlot(day,cell.copy(sharedWith=emptyList(),possibleSharedWith=emptyList()),groupLabel,spec.name,spec.course)
                    )
                }
            }
        }
        return TeachingFile(key, meta, people.mapValues { it.value.toList() }, file.teacherNames, groups)
    }

    fun tokens(text: String) = text.lowercase().replace('ё','е').replace('.',' ').trim().split(space).filter { it.isNotEmpty() }
    class Person(val name: String) {
        val surname = name.substringBefore(' ')
        val rest = name.substringAfter(' ').replace(Regex("""\.(?=[А-ЯЁ])"""),". ")
        private val parts = tokens(name)
        private val initials = parts.drop(1).joinToString("") { it.take(1) }
        private val compact = listOf(initials,parts.first()+initials,initials+parts.first(),parts.joinToString(""),parts.drop(1).joinToString("")+parts.first())
        fun score(query: List<String>): Int {
            fun match(i: Int, used: Int): Int {
                if (i == query.size) return 0
                val q = query[i]
                var best = -100
                for ((j,part) in parts.withIndex()) {
                    if (used and (1 shl j) != 0) continue
                    val weight = when {
                        part == q -> 6
                        part.startsWith(q) -> 3
                        q.length > 1 && q in part -> 1
                        else -> continue
                    }
                    best = maxOf(best,weight+match(i+1,used or (1 shl j)))
                }
                return best
            }
            return if (query.joinToString("") in compact) 15 else match(0,0)
        }
    }
    fun search(people: List<Person>, text: String): List<Person> {
        val q = tokens(text)
        if (q.isEmpty()) return people
        fun filter(words: List<String>) = people.map { it to it.score(words) }.filter { it.second >= 0 }.sortedByDescending { it.second }.map { it.first }
        val direct = filter(q)
        if (direct.isNotEmpty() || text.none { it.lowercaseChar() in 'a'..'z' }) return direct
        val en = "qwertyuiop[]asdfghjkl;'zxcvbnm,."
        val ru = "йцукенгшщзхъфывапролджэячсмитьбю"
        return filter(tokens(text.lowercase().map { ru.getOrNull(en.indexOf(it)) ?: it }.joinToString("")))
    }
}

internal data class ClassEvent(val date: LocalDate, val card: DayItem.Card, val title: String, val original: Set<String>, val groups: List<TeachingSlot>) {
    fun label(en: Boolean) = groups.groupBy { it.spec to it.course }.map { (spec, slots) ->
        val list = slots.map { it.group }.distinct().sorted()
        val prefix = if (en) { if (list.size>1) "Groups" else "Group" } else if (list.size>1) "Группы" else "Группа"
        val year = spec.second?.let { if(en) " · Year $it" else " · $it курс" }.orEmpty()
        "$prefix ${list.joinToString(", ")}\n${spec.first}$year"
    }.joinToString("\n")
}

internal data class ExamEvent(val entry: SessionEntry, val groups: List<String>, val sources: List<SessionDocument>, val peers: List<String>)

internal class TeachingAgenda(val person:String, val cache:FacultyCache, val separate:Set<String> = emptySet()) {
    private val days = cache.files.flatMap { file ->
        val parsed = hashMapOf<String,List<CellInfo>>()
        file.teachers[person].orEmpty().map { slot ->
            val info = parsed.getOrPut(slot.cell.raw) { CellRules.parts(slot.cell.raw).map { CellText.withTeacher(it,file.names) } }
            slot to info.map { Lesson(slot.cell,it) }
        }
    }.groupBy { it.first.day }
    fun events(date:LocalDate, now:LocalDateTime):List<ClassEvent> {
        val i = date.dayOfWeek.value-1
        val rows = days[i].orEmpty().flatMap { (slot,lessons) ->
            val week = List(7) { if(it==i) lessons else emptyList() }
            DayPlan.build(week,date,now,cache.year).cards.mapNotNull { card ->
                val info = card.lesson.info
                if (card.state == CardState.Dim || Faculty.resolve(info.teacherFullName ?: info.teacher,info.subject)!=person) return@mapNotNull null
                val title = SubjectNames.display(info.subject,info.teacher)
                ClassEvent(date,card,if ("$person|$title" in separate) info.subject else title,setOf(info.subject),listOf(slot))
            }
        }
        return rows.groupBy { event ->
            val (cell, info) = event.card.lesson
            listOf(cell.start,cell.end,event.title,info.room,info.building,event.card.state==CardState.Cancel,info.notes.filter { it is Note.Lecture || it is Note.Practice })
        }.values.map { same ->
            val first = same.first()
            first.copy(original=same.flatMap { it.original }.toSet(), groups=same.flatMap { it.groups }.distinctBy { Triple(it.group,it.spec,it.course) })
        }.sortedBy { DayPlan.minutes(it.card.lesson.cell.start) }
    }
    fun view(date:LocalDate, now:LocalDateTime, en:Boolean):DayView {
        val items=mutableListOf<DayItem>()
        var end:Int?=null
        var previousNumber=0
        for (event in events(date,now)) {
            val c=event.card
            val l=c.lesson
            if (c.counts) {
                val start=DayPlan.minutes(l.cell.start)
                if (end!=null && start>end) {
                    val kind=if(l.cell.n==previousNumber+1) GapKind.Break else GapKind.Window
                    items+=DayItem.Gap(kind,start-end)
                }
                val finish=DayPlan.minutes(l.cell.end)
                if (end==null || finish>end) {
                    end=finish
                    previousNumber=l.cell.n
                }
            }
            val shared=if(event.groups.size>1) event.groups.map { SharedGroup(it.spec,it.group,"") } else emptyList()
            items+=c.copy(lesson=l.copy(cell=l.cell.copy(sharedWith=shared),info=l.info.copy(subject=event.title,teacher=null,teacherFullName=null),audience=event.label(en)))
        }
        return DayView(items)
    }
    val exams:List<ExamEvent> by lazy {
        val specs=cache.files.flatMap { it.groups.entries }.associate { it.toPair() }
        cache.exams.flatMap { file -> file.groups.flatMap { (key,entries) ->
            entries.mapNotNull { e ->
                val names=e.teacherNames()
                fun mine(n:String)=Faculty.resolve(n,e.subject)==person
                if (names.none(::mine)) null else ExamEvent(e,listOf(key.substringAfterLast(':')+" · "+(specs[key] ?: key.split(':').getOrNull(1).orEmpty())),listOf(file.source),names.filterNot(::mine))
            }
        } }.groupBy { val e=it.entry; listOf(e.date,e.time,e.kind,e.subject,e.room,e.building,e.notation) }.values.map { same ->
            same.first().copy(groups=same.flatMap { it.groups }.distinct(),sources=same.flatMap { it.sources }.distinct(),peers=same.flatMap { it.peers }.distinct())
        }.sortedWith(compareBy({ it.entry.date },{ it.entry.time ?: "99:99" }))
    }
}
