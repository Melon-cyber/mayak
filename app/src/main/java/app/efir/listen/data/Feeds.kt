package app.efir.listen.data

import android.text.Html
import android.util.Xml
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Podcast search (Apple's public podcast directory) and reading of podcast RSS feeds. */
class Feeds(private val http: OkHttpClient) {

    suspend fun search(term: String): List<SearchResult> = withContext(Dispatchers.IO) {
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("media", "podcast").addQueryParameter("term", term)
            .addQueryParameter("limit", "40").addQueryParameter("country", "RU").build()
        val body = http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            response.body?.string().orEmpty()
        }
        val results = JsonParser.parseString(body).asJsonObject.getAsJsonArray("results") ?: return@withContext emptyList()
        results.mapNotNull { element ->
            val o = element.asJsonObject
            val feed = o.str("feedUrl") ?: return@mapNotNull null
            SearchResult(o.str("collectionName").orEmpty(), o.str("artistName").orEmpty(), o.str("artworkUrl600") ?: o.str("artworkUrl100").orEmpty(), feed)
        }.distinctBy { it.feedUrl }
    }

    suspend fun fetch(feedUrl: String): Pair<Podcast, List<Episode>> = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(feedUrl).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val stream = response.body?.byteStream() ?: throw IOException("Пустой ответ")
            // A feed that moved permanently keeps working under its new address.
            FeedParser.parse(response.request.url.toString().takeIf { response.priorResponse?.code == 301 } ?: feedUrl, stream)
        }
    }

    private fun JsonObject.str(name: String): String? = get(name)?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
}

object FeedParser {
    fun parse(feedUrl: String, input: InputStream): Pair<Podcast, List<Episode>> {
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(input, null)
        var title = ""; var author = ""; var image = ""; var description = ""
        var inImage = false
        var item: MutableMap<String, String>? = null
        val episodes = mutableListOf<Episode>()
        var event = p.eventType
        var sawChannel = false
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                val name = p.name.lowercase(Locale.ROOT)
                when {
                    name == "channel" || name == "feed" -> sawChannel = true
                    name == "item" || name == "entry" -> item = mutableMapOf()
                    item != null -> when (name) {
                        "enclosure" -> if (item["audio"] == null) p.getAttributeValue(null, "url")?.let { item["audio"] = it.trim() }
                        "link" -> p.getAttributeValue(null, "href")?.takeIf { p.getAttributeValue(null, "rel") == "enclosure" }?.let { item["audio"] = it }
                            ?: run { if (p.getAttributeValue(null, "href") == null) readText(p) }
                        "itunes:image" -> p.getAttributeValue(null, "href")?.let { item["image"] = it }
                        "title", "guid", "id", "pubdate", "published", "itunes:duration", "description", "content:encoded", "itunes:summary", "summary" ->
                            readText(p).takeIf { it.isNotBlank() }?.let { text -> if (item[name] == null) item[name] = text }
                    }
                    name == "image" && p.getAttributeValue(null, "href") == null -> inImage = true
                    inImage && name == "url" -> readText(p).let { if (image.isBlank()) image = it.trim() }
                    name == "itunes:image" -> p.getAttributeValue(null, "href")?.let { image = it.trim() }
                    !inImage && name == "title" && title.isBlank() -> title = readText(p).trim()
                    name == "itunes:author" && author.isBlank() -> author = readText(p).trim()
                    (name == "description" || name == "itunes:summary" || name == "subtitle") && description.isBlank() -> description = cleanHtml(readText(p))
                }
            } else if (event == XmlPullParser.END_TAG) {
                val name = p.name.lowercase(Locale.ROOT)
                if (name == "image") inImage = false
                if ((name == "item" || name == "entry") && item != null) {
                    toEpisode(feedUrl, item)?.let(episodes::add)
                    item = null
                }
            }
            event = p.next()
        }
        if (!sawChannel) throw IOException("Это не RSS-лента подкаста")
        val podcast = Podcast(feedUrl, title.ifBlank { feedUrl }, author, image, description.take(2000))
        val sorted = episodes.distinctBy { it.id }.sortedByDescending { it.published }
        return podcast to sorted.map { if (it.artwork.isBlank()) it.copy(artwork = image) else it }
    }

    private fun toEpisode(feedUrl: String, m: Map<String, String>): Episode? {
        val audio = m["audio"]?.takeIf { it.startsWith("http") } ?: return null
        val id = (m["guid"] ?: m["id"])?.trim()?.takeIf { it.isNotBlank() } ?: audio
        return Episode(
            id = id, feedUrl = feedUrl, title = cleanHtml(m["title"].orEmpty()).ifBlank { "Без названия" }, audioUrl = audio,
            published = parseDate(m["pubdate"] ?: m["published"]), durationMs = parseDuration(m["itunes:duration"]),
            description = cleanHtml(m["content:encoded"] ?: m["description"] ?: m["itunes:summary"] ?: m["summary"] ?: "").take(4000),
            artwork = m["image"].orEmpty(),
        )
    }

    /** Text of the current element, including the text of any nested tags; leaves the parser on its end tag. */
    private fun readText(p: XmlPullParser): String {
        val text = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (p.next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> text.append(p.text)
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> return text.toString()
            }
        }
        return text.toString()
    }

    fun cleanHtml(raw: String): String {
        if (raw.isBlank()) return ""
        val text = if ('<' in raw || '&' in raw) Html.fromHtml(raw, Html.FROM_HTML_MODE_COMPACT).toString() else raw
        return text.replace('￼', ' ').replace(Regex("[ \\t]+"), " ").replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    private val datePatterns = listOf("EEE, dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm:ss zzz", "EEE, dd MMM yyyy HH:mm Z", "dd MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy", "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd")

    fun parseDate(raw: String?): Long {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return 0
        runCatching { return ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
        runCatching { return ZonedDateTime.parse(text).toInstant().toEpochMilli() }
        for (pattern in datePatterns) runCatching { SimpleDateFormat(pattern, Locale.US).apply { isLenient = true }.parse(text)?.let { return it.time } }
        return 0
    }

    /** "1:02:03", "62:03", "3723" or "3723.5" → milliseconds. */
    fun parseDuration(raw: String?): Long {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return 0
        val parts = text.split(':').map { it.trim().toDoubleOrNull() ?: return 0 }
        val seconds = parts.fold(0.0) { total, part -> total * 60 + part }
        return (seconds * 1000).toLong().coerceAtLeast(0)
    }
}

/** Podcast lists from other apps: OPML is the common format for moving subscriptions. */
object Opml {
    fun feeds(input: InputStream): List<String> {
        val p = Xml.newPullParser()
        p.setInput(input, null)
        val result = mutableListOf<String>()
        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && p.name.equals("outline", true)) {
                (p.getAttributeValue(null, "xmlUrl") ?: p.getAttributeValue(null, "xmlurl"))?.trim()?.takeIf { it.startsWith("http") }?.let(result::add)
            }
            event = p.next()
        }
        return result.distinct()
    }

    fun write(podcasts: List<Podcast>): String = buildString {
        appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        appendLine("""<opml version="2.0"><head><title>Подписки Маяка</title></head><body>""")
        podcasts.forEach { appendLine("""  <outline type="rss" text="${esc(it.title)}" title="${esc(it.title)}" xmlUrl="${esc(it.feedUrl)}" />""") }
        appendLine("</body></opml>")
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
}
