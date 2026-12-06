package com.luni.newsdroid

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Screen { FEEDS, ITEMS, ARTICLE }

class Reader(app: Application) : AndroidViewModel(app) {

    private val feedsFile = File(app.filesDir, "feeds.json")
    private val itemsFile = File(app.filesDir, "items.json")
    private val lock = Any()

    var feeds by mutableStateOf(listOf<Feed>())
    var items by mutableStateOf(listOf<Item>())
    var screen by mutableStateOf(Screen.FEEDS)
    var feedSel by mutableIntStateOf(0)
    var itemSel by mutableIntStateOf(0)
    var status by mutableStateOf("")
    var loading by mutableIntStateOf(0)

    var showAdd by mutableStateOf(false)
    var addPrefill by mutableStateOf("")
    var showHelp by mutableStateOf(false)
    var deleteIdx by mutableStateOf<Int?>(null)

    init { load() }

    // ---------- persistence ----------

    private fun load() {
        try {
            if (feedsFile.exists()) {
                val a = JSONArray(feedsFile.readText())
                feeds = (0 until a.length()).map {
                    val o = a.getJSONObject(it)
                    Feed(o.getString("url"), o.optString("title", o.getString("url")))
                }
            }
        } catch (e: Exception) { status = "Could not read feeds: ${e.message}" }
        try {
            if (itemsFile.exists()) {
                val a = JSONArray(itemsFile.readText())
                items = (0 until a.length()).map {
                    val o = a.getJSONObject(it)
                    Item(
                        o.getString("id"), o.getString("feed"), o.optString("title"), o.optString("link"),
                        o.optLong("date"), o.optString("author"), o.optString("body"), o.optBoolean("unread", true)
                    )
                }
            }
        } catch (e: Exception) { status = "Could not read cache: ${e.message}" }
    }

    private fun save() {
        val f = feeds
        val i = items
        viewModelScope.launch(Dispatchers.IO) {
            synchronized(lock) {
                try {
                    feedsFile.writeText(JSONArray().apply {
                        f.forEach { put(JSONObject().put("url", it.url).put("title", it.title)) }
                    }.toString())
                    itemsFile.writeText(JSONArray().apply {
                        i.forEach {
                            put(
                                JSONObject().put("id", it.id).put("feed", it.feed).put("title", it.title)
                                    .put("link", it.link).put("date", it.date).put("author", it.author)
                                    .put("body", it.body).put("unread", it.unread)
                            )
                        }
                    }.toString())
                } catch (e: Exception) { /* best effort */ }
            }
        }
    }

    // ---------- queries ----------

    fun currentFeed(): Feed? = feeds.getOrNull(feedSel)
    fun feedItems(url: String): List<Item> = items.filter { it.feed == url }.sortedByDescending { it.date }
    fun currentItems(): List<Item> = currentFeed()?.let { feedItems(it.url) } ?: emptyList()
    fun unread(url: String): Int = items.count { it.feed == url && it.unread }
    fun total(url: String): Int = items.count { it.feed == url }
    fun totalUnread(): Int = items.count { it.unread }

    // ---------- feeds ----------

    fun addFeed(raw: String) {
        var url = raw.trim()
        if (url.isEmpty()) return
        if (!url.contains("://")) url = "https://$url"
        if (feeds.any { it.url == url }) { status = "Feed already in list"; return }
        val f = Feed(url, url)
        feeds = feeds + f
        feedSel = feeds.lastIndex
        save()
        reload(f)
    }

    fun removeFeed(i: Int) {
        val f = feeds.getOrNull(i) ?: return
        feeds = feeds.filterIndexed { idx, _ -> idx != i }
        items = items.filter { it.feed != f.url }
        feedSel = feedSel.coerceIn(0, (feeds.size - 1).coerceAtLeast(0))
        status = "Removed ${f.title}"
        save()
    }

    fun reload(f: Feed) {
        loading++
        viewModelScope.launch {
            try {
                val (title, fresh) = withContext(Dispatchers.IO) { Rss.fetch(f.url) }
                merge(f, title, fresh)
                status = "Loaded ${title.ifBlank { f.url }} (${fresh.size} items)"
            } catch (e: Exception) {
                status = "Error: ${f.url}: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                loading--
            }
        }
    }

    fun reloadSelected() { currentFeed()?.let { reload(it) } ?: run { status = "No feeds. Press 'a' to add one." } }
    fun reloadAll() { if (feeds.isEmpty()) status = "No feeds. Press 'a' to add one." else feeds.forEach { reload(it) } }

    private fun merge(f: Feed, title: String, fresh: List<Item>) {
        val old = items.filter { it.feed == f.url }.associateBy { it.id }
        val merged = fresh.distinctBy { it.id }.map { n -> old[n.id]?.let { o -> n.copy(unread = o.unread) } ?: n }
        val ids = merged.map { it.id }.toSet()
        val kept = old.values.filter { it.id !in ids }
        val all = (merged + kept).sortedByDescending { it.date }.take(300)
        items = items.filter { it.feed != f.url } + all
        if (title.isNotBlank()) feeds = feeds.map { if (it.url == f.url) it.copy(title = title) else it }
        save()
    }

    // ---------- read state ----------

    fun setUnread(a: Item, u: Boolean) {
        items = items.map { if (it.id == a.id && it.feed == a.feed) it.copy(unread = u) else it }
        save()
    }

    fun toggleRead() {
        val a = currentItems().getOrNull(itemSel) ?: return
        setUnread(a, !a.unread)
    }

    fun markAllRead() {
        val f = currentFeed() ?: return
        items = items.map { if (it.feed == f.url) it.copy(unread = false) else it }
        status = "Marked all items in ${f.title} as read"
        save()
    }

    // ---------- navigation ----------

    fun move(d: Int) {
        when (screen) {
            Screen.FEEDS -> feedSel = (feedSel + d).coerceIn(0, (feeds.size - 1).coerceAtLeast(0))
            Screen.ITEMS -> itemSel = (itemSel + d).coerceIn(0, (currentItems().size - 1).coerceAtLeast(0))
            Screen.ARTICLE -> step(d)
        }
    }

    fun enter() {
        when (screen) {
            Screen.FEEDS -> if (feeds.isNotEmpty()) { screen = Screen.ITEMS; itemSel = 0 }
            Screen.ITEMS -> currentItems().getOrNull(itemSel)?.let {
                screen = Screen.ARTICLE
                if (it.unread) setUnread(it, false)
            }
            Screen.ARTICLE -> {}
        }
    }

    /** Returns false if already at the top level (caller should quit). */
    fun back(): Boolean = when (screen) {
        Screen.ARTICLE -> { screen = Screen.ITEMS; true }
        Screen.ITEMS -> { screen = Screen.FEEDS; true }
        Screen.FEEDS -> false
    }

    /** Move to prev/next article while reading. */
    fun step(d: Int) {
        val l = currentItems()
        val n = itemSel + d
        if (n !in l.indices) { status = if (d > 0) "Already at the last item" else "Already at the first item"; return }
        itemSel = n
        if (screen == Screen.ARTICLE && l[n].unread) setUnread(l[n], false)
    }

    fun nextUnread() {
        if (screen == Screen.FEEDS) {
            val n = feeds.size
            for (d in 1..n) {
                val i = (feedSel + d) % n
                if (unread(feeds[i].url) > 0) { feedSel = i; return }
            }
            status = "No unread feeds"
        } else {
            val l = currentItems()
            for (i in itemSel + 1..l.lastIndex) {
                if (l[i].unread) {
                    itemSel = i
                    if (screen == Screen.ARTICLE) setUnread(l[i], false)
                    return
                }
            }
            status = "No more unread items in this feed"
        }
    }

    fun openBrowser(url: String? = currentItems().getOrNull(itemSel)?.link) {
        if (url.isNullOrBlank()) { status = "No link for this item"; return }
        try {
            getApplication<Application>().startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) { status = "Can't open link: ${e.message}" }
    }
}
