package udgu.dev.nerei.schedule

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.LocalDate
import java.util.concurrent.TimeUnit

@kotlinx.serialization.Serializable
data class FileMeta(val url: String, val etag: String? = null, val modified: String? = null, val parser: Int = PARSER_VERSION)

const val PARSER_VERSION = 3

data class SitePage(val departments: List<Department>, val yearStart: Int)

object Fetcher {
    const val PAGE = "https://f-mkpo.udsu.ru/class_times"
    const val HOST = "f-mkpo.udsu.ru"
    private const val MAX_FILE = 20 * 1024 * 1024

    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .cookieJar(CookieJar.NO_COOKIES)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .build()

    fun page(doc: org.jsoup.nodes.Document, today: LocalDate): SitePage {
        val deps = doc.select("a[href]").mapNotNull { a ->
            val url = a.absUrl("href").ifEmpty { return@mapNotNull null }
            val path = url.substringBefore('?').substringBefore('#')
            if (!path.endsWith(".xls", true) && !path.endsWith(".xlsx", true)) return@mapNotNull null
            val text = a.text().ifBlank { java.net.URLDecoder.decode(path.substringAfterLast('/'), "UTF-8").substringBeforeLast('.') }
            Departments.of(text, url)
        }.distinctBy { it.key }
        if (deps.isEmpty()) throw ScheduleException(ErrorKind.NoLinks)
        return SitePage(deps, academicYear(doc.text()) ?: defaultYear(today))
    }

    fun academicYear(text: String): Int? =
        Regex("(20\\d{2})\\s*/\\s*(20\\d{2})\\s*учебн", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.toIntOrNull()

    fun defaultYear(today: LocalDate) = if (today.monthValue >= 8) today.year else today.year - 1

    internal suspend fun siteDocument() = withContext(Dispatchers.IO) {
        Jsoup.parse(get(PAGE, null).bytes!!.decodeToString(), PAGE)
    }

    internal suspend fun document(url: String, known: FileMeta?) = withContext(Dispatchers.IO) { get(url, known) }

    internal class Got(val bytes: ByteArray?, val etag: String?, val modified: String?)

    private fun get(url: String, known: FileMeta?): Got {
        require(java.net.URI(url).let { it.scheme == "https" && it.host == HOST })
        val b = Request.Builder().url(url).header("User-Agent", "UdSU-Web/1.0")
        known?.etag?.let { b.header("If-None-Match", it) }
        known?.modified?.let { b.header("If-Modified-Since", it) }
        try {
            client.newCall(b.build()).execute().use { r ->
                if (r.code == 304 && known != null) return Got(null, known.etag, known.modified)
                if (!r.isSuccessful) throw ScheduleException(if (r.code == 404 && url != PAGE) ErrorKind.FileGone else ErrorKind.Http, "HTTP ${r.code}")
                val body = r.body ?: throw ScheduleException(ErrorKind.SiteDown, "empty body")
                if (body.contentLength() > MAX_FILE) throw ScheduleException(ErrorKind.BadFile, "${body.contentLength() / 1024} KB")
                val source = body.source()
                if (source.request(MAX_FILE.toLong() + 1)) throw ScheduleException(ErrorKind.BadFile, "file exceeds ${MAX_FILE / 1024} KB")
                return Got(source.readByteArray(), r.header("ETag"), r.header("Last-Modified"))
            }
        } catch (e: ScheduleException) {
            throw e
        } catch (e: UnknownHostException) {
            throw ScheduleException(ErrorKind.NoInternet, HOST)
        } catch (e: SocketTimeoutException) {
            throw ScheduleException(ErrorKind.Timeout, HOST)
        } catch (e: IOException) {
            throw ScheduleException(ErrorKind.SiteDown, e.message ?: e.javaClass.simpleName)
        }
    }
}
