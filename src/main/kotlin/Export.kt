package udgu.dev.nerei.schedule

import java.io.File
import java.security.MessageDigest
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.*
import kotlinx.serialization.json.*
import udgu.dev.nerei.data.Selection
import udgu.dev.nerei.ui.*
import udgu.dev.nerei.session.*

private val json = Json { ignoreUnknownKeys = true }
private fun ByteArray.sha() = MessageDigest.getInstance("SHA-256").digest(this).joinToString("") { "%02x".format(it) }
private fun String.hash() = toByteArray().sha().take(24)
private val cache = File(".cache/files").apply { mkdirs() }
private val fixtures = System.getenv("WEB_FIXTURES")?.let(::File)
private val today = if (fixtures == null) LocalDate.now(ZoneId.of("Europe/Samara")) else LocalDate.parse("2026-12-16")
private val monday = today.with(java.time.DayOfWeek.MONDAY)
private val pool = Semaphore(3)
private val verified = json.decodeFromString<Map<String,Map<String,List<SessionEntry>>>>(File("session-2026-27.json").readText())

@Serializable private data class Source(val meta: FileMeta, val digest: String)
@Serializable private data class Check(val digest:String, val at:Long)
@Serializable private data class Ledger(val files:Map<String,Check>, val scopes:Map<String,List<String>>)
@Serializable private data class Row(val selection: Selection, val lessons: Map<String,List<JsonObject>>)

private suspend fun <T> retry(attempt: suspend () -> T): T {
    for (pause in listOf(1500L, 5000L)) {
        try {
            return attempt()
        } catch (e: ScheduleException) {
            if (e.kind == ErrorKind.FileGone || e.kind == ErrorKind.BadFile) throw e
            delay(pause)
        }
    }
    return attempt()
}

private fun recognized(digest: String) = File(cache,"ocr-v1-$digest.txt")
private fun scanFile(digest: String) = File(cache,"$digest.pdf")

private fun sessionRows(digest: String): Map<String,List<SessionEntry>>? {
    verified[digest]?.let { return it }
    val result = recognized(digest)
    if (!result.exists()) {
        val pdf = scanFile(digest)
        if (System.getenv("DEFER_OCR") == "1") {
            File("build/needs-ocr").apply { parentFile.mkdirs(); createNewFile() }
            return null
        }
        try {
            val rows = SessionOcr.read(pdf)
            result.writeText(json.encodeToString(rows))
            pdf.delete()
            println("OCR $digest: ${rows.size} groups")
        } catch (e: Exception) {
            println("OCR unavailable for $digest: ${e.message}")
            return null
        }
    }
    return json.decodeFromString<Map<String,List<SessionEntry>>>(result.readText()).ifEmpty { null }
}

private fun cachedSource(url:String): Source? {
    val path = File(cache, url.hash())
    val old = runCatching { json.decodeFromString<Source>(path.readText()) }.getOrNull()
    val pdf = url.substringBefore('?').endsWith(".pdf",true)
    return old?.takeIf {
        if (pdf) it.digest in verified || recognized(it.digest).exists() || scanFile(it.digest).exists()
        else File(cache,it.digest).exists()
    }
}

private suspend fun source(url: String, known:Source?): Source = pool.withPermit {
    if (fixtures != null) return@withPermit Source(FileMeta(url),File(url).readBytes().sha())
    val path = File(cache, url.hash())
    val pdf = url.substringBefore('?').endsWith(".pdf",true)
    val got = retry { Fetcher.document(url, known?.meta) }
    val bytes = got.bytes ?: return@withPermit requireNotNull(known)
    val digest = bytes.sha()
    if (!pdf) File(cache,digest).writeBytes(bytes)
    else if (digest !in verified && !recognized(digest).exists()) scanFile(digest).writeBytes(bytes)
    val result = Source(FileMeta(url,got.etag,got.modified),digest)
    path.writeText(json.encodeToString(result))
    result
}

private fun card(c: DayItem.Card) = buildJsonObject {
    val (cell, info) = c.lesson
    put("time",cell.start)
    put("end",cell.end)
    val title = SubjectNames.display(info.subject,info.teacher)
    put("subject",title)
    put("subjectEn",SubjectsEn.translate(title))
    put("number",cell.n)
    put("namedRoom",info.roomIsName)
    cell.sourceColor?.let { put("color",it) }
    info.teacherFullName?.let { put("fullName",it) }
    c.lesson.audience?.let { put("audience",it) }
    put("state",c.state.name)
    info.teacher?.let { put("teacher",it) }
    info.room?.let { put("room",it) }
    info.building?.let { put("building",it) }
    val notes = info.notes.mapNotNull {
        when (it) {
            is Note.Text -> it.text
            Note.Lecture -> "Лекция"
            Note.Practice -> "Практика"
            is Note.From -> "с ${it.date}"
            is Note.Only -> "пара только ${it.dates.joinToString()}"
            is Note.Cancel -> "${it.dates.joinToString()} не будет"
        }
    }.toMutableList()
    if (c.state == CardState.Dim) put("from",info.from.toString())
    cell.half?.let { put("half",it.name) }
    if (cell.sharedWith.isNotEmpty() || cell.possibleSharedWith.isNotEmpty()) {
        put("shared",json.encodeToJsonElement(cell.sharedWith + cell.possibleSharedWith))
        put("confirmed",cell.sharedWith.size)
    }
    if (notes.isNotEmpty()) put("note",notes.distinct().joinToString(" · "))
}

private val teaching = mutableListOf<TeachingFile>()

private fun exam(e:SessionEntry, audience:String?=null, peers:List<String>?=null) = buildJsonObject {
    json.encodeToJsonElement(e).jsonObject.forEach { (k,v) -> put(k,v) }
    put("subjectEn",SubjectsEn.translate(SubjectNames.display(e.subject,e.teacher)))
    val labels = peers ?: e.teacherNames()
    put("people",json.encodeToJsonElement(labels.associateWith { e.teacherFullName(it) ?: it }))
    audience?.let { put("audience",it) }
}

private fun teachers(out:File, pdfs:Map<SessionDocument,Map<String,List<SessionEntry>>?>, scanned:Set<SessionDocument>, year:Int, checked:Long):JsonArray {
    val exams = pdfs.map { (doc,events) -> SessionFile(doc,FileMeta(doc.url),"",events.orEmpty(),events!=null && doc !in scanned) }
    val faculty = FacultyCache(files=teaching,exams=exams,year=year)
    val names = (TeacherDirectory.directory + teaching.flatMap { it.teachers.keys } +
        exams.flatMap { it.groups.values.flatten() }.flatMap { e -> e.teacherNames().mapNotNull { Faculty.resolve(it,e.subject) } }).distinct().sorted()
    return JsonArray(names.map { name ->
        val agenda = TeachingAgenda(name,faculty)
        val lessons = (-35L..41L).associate { offset ->
            val day=monday.plusDays(offset)
            day.toString() to agenda.view(day,LocalDateTime.MIN,false).cards.map(::card)
        }
        val events=agenda.exams
        val data=buildJsonObject {
            put("lessons",json.encodeToJsonElement(lessons))
            put("exams",JsonArray(events.map { exam(it.entry,it.groups.joinToString("\n"),it.peers) }))
            if (events.any { event -> event.sources.any { it in scanned } }) put("ocr",true)
            put("pending",pdfs.isEmpty() || pdfs.values.any { it==null })
            put("pdf",json.encodeToJsonElement(events.flatMap { it.sources }.map { it.url }.distinct()))
            put("source",Fetcher.PAGE)
        }.toString()
        val hash=data.hash()
        File(out,"$hash.json").writeText(data)
        buildJsonObject {
            put("id",("faculty:"+name).hash())
            put("name",name)
            put("checked",checked)
            put("scope","faculty")
            put("hash",hash)
        }
    })
}

private fun rowFile(dep: Department, digest: String, year: Int) =
    File(cache,"v4-$digest-$year-$monday-${dep.key.hash()}.json")

private fun rows(dep: Department, src: Source, year: Int): List<Row> {
    val file = rowFile(dep,src.digest,year)
    val staff = File(cache,"staff-"+file.name)
    if (file.exists() && staff.exists()) {
        teaching.add(json.decodeFromString<TeachingFile>(staff.readText()))
        return json.decodeFromString(file.readText())
    }
    val bytes = (if (fixtures == null) File(cache,src.digest) else File(dep.url)).readBytes()
    val parsed = FileParser.parse(Workbook.read(bytes))
    val index=Faculty.index(dep.key,parsed,src.meta)
    staff.writeText(json.encodeToString(index))
    teaching.add(index)
    val rows = buildList {
        for (s in parsed.specs) for (g in s.groups) for (sub in g.subs) {
            val sel = Selection(dep.key,s.name,s.course,s.base,g.code,sub.n)
            val week = requireNotNull(parsed.week(sub.col)).parsed(parsed.teacherNames)
            val days = (-35L..41L).associate { offset ->
                val d = monday.plusDays(offset)
                d.toString() to DayPlan.build(week,d,LocalDateTime.MIN,year).cards.map(::card)
            }
            add(Row(sel,days))
        }
    }
    check(rows.isNotEmpty())
    file.writeText(json.encodeToString(rows))
    println("Parsed ${dep.linkText}: ${rows.size}")
    return rows
}

private fun File.inputs() = listFiles()!!.sortedBy { it.name }
private fun File.label() = nameWithoutExtension.substringAfter('-').removeSuffix(" (1)")

fun main() = runBlocking {
    System.getenv("OCR_TEST_PDF")?.let { path ->
        println(json.encodeToString(SessionOcr.read(File(path))))
        return@runBlocking
    }
    File("build/needs-ocr").delete()
    val page: SitePage
    val docs: List<SessionDocument>
    if (fixtures == null) {
        val doc = retry { Fetcher.siteDocument() }
        page = Fetcher.page(doc,today)
        docs = SessionIndex.documents(doc)
    } else {
        page = SitePage(File(fixtures,"catalog-2026-12-14").inputs().filter { it.extension.startsWith("xls") }
            .map { Departments.of(it.label(),it.path) },2026)
        docs = File(fixtures,"session").inputs().filter { it.extension=="pdf" }.map { SessionDocument(it.label(),it.path,"") }
    }
    val out = File(if (fixtures == null) "public/data" else "build/fixtures").apply { mkdirs() }
    val urls = (page.departments.map { it.url } + docs.map { it.url }).distinct()
    val requests = System.getenv("CHECK_SCOPES").orEmpty().split(',').filter { it.isNotBlank() }.associate {
        val (key,stamp) = it.split(':')
        require(key == "faculty" || key.matches(Regex("[a-f0-9]{24}")))
        key to stamp.toLong()
    }
    val ledger = if (requests.isEmpty()) null else runCatching {
        json.decodeFromString<Ledger>(File("build/previous.json").readText())
    }.getOrNull()
    val targets = mutableMapOf<String,Long>()
    for ((scope,at) in requests) {
        val files = ledger?.scopes?.get(scope) ?: urls.map { it.hash() }
        files.forEach { targets[it] = maxOf(targets[it] ?: 0L, at) }
    }
    val reuse = urls.mapNotNull { url ->
        val id = url.hash()
        val previous = ledger?.files?.get(id) ?: return@mapNotNull null
        if (previous.at < (targets[id] ?: 0L)) return@mapNotNull null
        val file = cachedSource(url)?.takeIf { it.digest == previous.digest && it.meta.url == url }
            ?: return@mapNotNull null
        url to file
    }.toMap()
    val started = System.currentTimeMillis()
    val sources = urls.map { url ->
        async { url to (reuse[url] ?: runCatching { source(url,cachedSource(url)) }
            .onFailure { println("Source failed: ${it.message}") }.getOrNull()) }
    }.awaitAll().toMap()
    val checks = urls.associate { url ->
        val id = url.hash()
        id to if (url in reuse) ledger!!.files.getValue(id) else Check(sources[url]?.digest.orEmpty(),started)
    }
    val scopes = mutableMapOf<String,List<String>>()
    println("College files checked: ${urls.size-reuse.size}, reused: ${reuse.size}")
    if (fixtures == null) {
        val active = sources.values.filterNotNull().map { it.digest }.toSet()
        cache.listFiles().orEmpty().filter { it.name.length == 64 && (it.name !in active ||
            docs.any { doc -> sources[doc.url]?.digest == it.name }) }.forEach { it.delete() }
    }
    val pdfs = docs.associateWith { sources[it.url]?.digest?.let(::sessionRows) }
    val scanned = docs.filter { sources[it.url]?.digest !in verified && pdfs[it]!=null }.toSet()
    val groups = mutableListOf<JsonObject>()
    val failed = mutableListOf<String>()
    for (dep in page.departments) {
        val entries = runCatching { rows(dep,requireNotNull(sources[dep.url]),page.yearStart) }.getOrElse {
            println("Skipped ${dep.linkText}: ${it.message}")
            failed.add(dep.key)
            continue
        }
        for ((sel,lessons) in entries) {
            val key = SessionIndex.selectionKey(sel)
            val candidates = key?.let { SessionIndex.candidates(docs,sel,it) }.orEmpty()
            val matches = docs.filter { pdfs[it]?.containsKey(key) == true }
            val unknown = candidates.filter { pdfs[it] == null }
            val exams = matches.flatMap { pdfs[it]?.get(key).orEmpty() }.distinct().sortedBy { it.date + (it.time ?: "99") }
            val data = buildJsonObject {
                put("lessons",json.encodeToJsonElement(lessons))
                put("exams",JsonArray(exams.map { exam(it) }))
                if (matches.any { it in scanned }) put("ocr",true)
                put("pending",unknown.isNotEmpty() || docs.isEmpty() || matches.isEmpty())
                put("pdf",json.encodeToJsonElement((matches + unknown).distinct().map { it.url }))
                put("source",dep.url)
            }.toString()
            val hash = data.hash()
            File(out,"$hash.json").writeText(data)
            val related = (listOf(dep.url) + (matches + unknown).map { it.url }).map { it.hash() }.distinct().sorted()
            val scope = related.joinToString(":").hash()
            scopes[scope] = related
            groups.add(buildJsonObject {
                put("scope",scope)
                put("checked",related.minOf { checks.getValue(it).at })
                put("id",json.encodeToString(sel).hash())
                put("dep",dep.linkText)
                put("title",Departments.displayTitle(dep) { it })
                put("section",when(val sec=dep.section) {
                    is Section.Shift -> "shift-${sec.n}"
                    is Section.Grade9 -> "grade-${sec.building ?: 0}"
                    Section.Other -> "other"
                })
                put("spec",sel.specName)
                put("code",sel.displayGroup)
                put("label",sel.displaySub)
                put("course",sel.course)
                put("base",sel.base?.name)
                put("group",sel.group)
                put("sub",sel.sub)
                put("key",key)
                put("hash",hash)
            })
        }
    }
    check(groups.isNotEmpty() && groups.distinctBy { it["id"] }.size == groups.size)
    check(failed.isEmpty()) { "Keeping the published timetable because a workbook could not be read" }
    check(docs.all { sources[it.url] != null }) { "Keeping the published timetable because a PDF could not be checked" }
    if (fixtures == null) {
        val current = page.departments.map { dep ->
            val digest = sources.getValue(dep.url)!!.digest
            rowFile(dep, digest, page.yearStart).name
        }.toSet()
        cache.listFiles().orEmpty().filter {
            it.extension == "json" && it.name.removePrefix("staff-") !in current
        }.forEach { it.delete() }
    }
    val index = buildJsonObject {
        put("schema",1)
        put("checked",System.currentTimeMillis())
        put("groups",JsonArray(groups))
        put("teachers",teachers(out,pdfs,scanned,page.yearStart,checks.values.minOf { it.at }))
        put("failed",failed.size)
    }
    File(out,"checks.json").writeText(json.encodeToString(Ledger(checks,scopes)))
    File(out,"index.json").writeText(index.toString())
    println("${groups.size} choices, ${groups.map { it["key"] }.distinct().size} keys, ${pdfs.values.count { it!=null }}/${docs.size} readable PDFs, ${scanned.size} via OCR")
}
