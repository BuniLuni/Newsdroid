package com.luni.newsdroid

import android.text.Html
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale

data class Feed(val url: String, val title: String)

data class Item(
    val id: String,
    val feed: String,
    val title: String,
    val link: String,
    val date: Long,
    val author: String,
    val body: String,
    val unread: Boolean = true
)

object Rss {

    /** Downloads and parses a feed. Returns (feed title, items). Follows http<->https redirects. */
    fun fetch(url: String): Pair<String, List<Item>> {
        var u = url
        for (i in 0..5) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "newsdroid/1.0 (newsboat-style)")
            c.setRequestProperty("Accept", "application/rss+xml, application/atom+xml, application/xml, text/xml, */*")
            try {
                val code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location") ?: error("redirect without Location")
                    u = URL(URL(u), loc).toString()
                    continue
                }
                if (code !in 200..299) error("HTTP $code")
                return c.inputStream.use { parse(it, url) }
            } finally {
                c.disconnect()
            }
        }
        error("too many redirects")
    }

    fun parse(stream: InputStream, feedUrl: String): Pair<String, List<Item>> {
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(stream, null)

        var feedTitle = ""
        val items = mutableListOf<Item>()
        var inItem = false
        var title = ""; var link = ""; var date = ""; var author = ""
        var full = ""; var summary = ""; var guid = ""

        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                val n = p.name.lowercase()
                if (n == "item" || n == "entry") {
                    inItem = true
                    title = ""; link = ""; date = ""; author = ""; full = ""; summary = ""; guid = ""
                } else if (!inItem) {
                    if (n == "title" && feedTitle.isEmpty()) feedTitle = clean(text(p))
                } else {
                    when (n) {
                        "title" -> title = clean(text(p))
                        "link" -> {
                            val href = p.getAttributeValue(null, "href")
                            val rel = p.getAttributeValue(null, "rel")
                            val t = text(p)
                            if (href != null) { if (rel == null || rel == "alternate") link = href }
                            else if (t.isNotBlank()) link = t.trim()
                        }
                        "guid", "id" -> guid = text(p)
                        "pubdate", "published", "updated", "dc:date" -> { val t = text(p); if (date.isEmpty() || n != "updated") date = t }
                        "author", "dc:creator" -> author = clean(text(p))
                        "content:encoded", "content" -> full = text(p)
                        "description", "summary" -> summary = text(p)
                    }
                }
            } else if (ev == XmlPullParser.END_TAG) {
                val n = p.name.lowercase()
                if ((n == "item" || n == "entry") && inItem) {
                    inItem = false
                    val body = clean(full.ifBlank { summary })
                    val id = guid.ifBlank { link }.ifBlank { title }
                    if (id.isNotBlank()) items += Item(id, feedUrl, title.ifBlank { "(untitled)" }, link, parseDate(date), author, body)
                }
            }
            ev = p.next()
        }
        return feedTitle to items
    }

    /** Reads the text of the current element (including nested tags) and leaves the parser at its END_TAG. */
    private fun text(p: XmlPullParser): String {
        val sb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (p.next()) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> sb.append(p.text)
                XmlPullParser.END_DOCUMENT -> return sb.toString().trim()
            }
        }
        return sb.toString().trim()
    }

    private fun clean(s: String): String {
        if (s.isBlank()) return ""
        return Html.fromHtml(s, Html.FROM_HTML_MODE_COMPACT).toString()
            .replace('\uFFFC', ' ')
            .replace(Regex("[ \\t]+\\n"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    private val patterns = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm:ss zzz",
        "EEE, d MMM yyyy HH:mm:ss Z",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ss"
    )

    private fun parseDate(s: String): Long {
        val t = s.trim()
        if (t.isEmpty()) return 0
        for (pat in patterns) {
            try {
                return SimpleDateFormat(pat, Locale.US).parse(t)!!.time
            } catch (_: Exception) { }
        }
        return 0
    }
}
