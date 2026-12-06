package com.luni.newsdroid

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val vm: Reader by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent { App(vm) { finish() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.action == Intent.ACTION_SEND) {
            i.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.let { vm.addPrefill = it; vm.showAdd = true }
        }
    }
}

// ---------- newsboat-ish palette ----------
private val BG = Color(0xFF000000)
private val FG = Color(0xFFC0C0C0)
private val BRIGHT = Color(0xFFFFFFFF)
private val BAR_BG = Color(0xFF0000AA)
private val BAR_FG = Color(0xFFFFFF55)
private val Mono = FontFamily.Monospace
private const val FS = 13

@Composable
private fun Line(
    text: String, fg: Color, bg: Color = Color.Transparent,
    bold: Boolean = false, modifier: Modifier = Modifier
) {
    Text(
        text, color = fg, fontFamily = Mono, fontSize = FS.sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
        modifier = modifier.fillMaxWidth().background(bg).padding(horizontal = 4.dp, vertical = 3.dp)
    )
}

@Composable
private fun HintBar(hints: List<Pair<String, () -> Unit>>) {
    @OptIn(ExperimentalLayoutApi::class)
    FlowRow(
        Modifier.fillMaxWidth().background(BAR_BG).padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        hints.forEach { (t, a) ->
            Text(t, color = BAR_FG, fontFamily = Mono, fontSize = FS.sp,
                modifier = Modifier.clickable { a() }.padding(vertical = 5.dp))
        }
    }
}

private fun shortDate(t: Long) =
    if (t == 0L) "      " else SimpleDateFormat("MMM dd", Locale.US).format(Date(t))

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun App(vm: Reader, quit: () -> Unit) {
    val fr = remember { FocusRequester() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val modal = vm.showAdd || vm.showHelp || vm.deleteIdx != null

    LaunchedEffect(modal) { if (!modal) try { fr.requestFocus() } catch (_: Exception) {} }
    LaunchedEffect(vm.itemSel, vm.screen) { scroll.scrollTo(0) }
    BackHandler(enabled = vm.screen != Screen.FEEDS) { vm.back() }

    fun scrollBy(dp: Float) = scope.launch { scroll.animateScrollBy(with(density) { dp.dp.toPx() }) }

    fun onKey(e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown || modal) return false
        val k = e.key
        val s = e.isShiftPressed
        // keys that work everywhere
        if (k == Key.F1 || (k == Key.Slash && s)) { vm.showHelp = true; return true }
        return when (vm.screen) {
            Screen.FEEDS -> when {
                k == Key.J || k == Key.DirectionDown -> { vm.move(1); true }
                k == Key.K || k == Key.DirectionUp -> { vm.move(-1); true }
                k == Key.Enter || k == Key.L || k == Key.DirectionRight -> { vm.enter(); true }
                k == Key.R && s -> { vm.reloadAll(); true }
                k == Key.R -> { vm.reloadSelected(); true }
                k == Key.A && s -> { vm.markAllRead(); true }
                k == Key.A -> { vm.addPrefill = ""; vm.showAdd = true; true }
                k == Key.N -> { vm.nextUnread(); true }
                k == Key.D || k == Key.Delete -> { if (vm.feeds.isNotEmpty()) vm.deleteIdx = vm.feedSel; true }
                k == Key.Q -> { quit(); true }
                else -> false
            }
            Screen.ITEMS -> when {
                k == Key.J || k == Key.DirectionDown -> { vm.move(1); true }
                k == Key.K || k == Key.DirectionUp -> { vm.move(-1); true }
                k == Key.Enter || k == Key.L || k == Key.DirectionRight -> { vm.enter(); true }
                k == Key.Q || k == Key.H || k == Key.DirectionLeft || k == Key.Escape -> { vm.back(); true }
                k == Key.R -> { vm.reloadSelected(); true }
                k == Key.A && s -> { vm.markAllRead(); true }
                k == Key.N && s -> { vm.toggleRead(); true }
                k == Key.N -> { vm.nextUnread(); true }
                k == Key.O -> { vm.openBrowser(); true }
                else -> false
            }
            Screen.ARTICLE -> when {
                k == Key.J && s -> { vm.step(1); true }
                k == Key.K && s -> { vm.step(-1); true }
                k == Key.J || k == Key.DirectionDown -> { scrollBy(48f); true }
                k == Key.K || k == Key.DirectionUp -> { scrollBy(-48f); true }
                k == Key.Spacebar || k == Key.PageDown -> { scrollBy(420f); true }
                k == Key.PageUp -> { scrollBy(-420f); true }
                k == Key.N && s -> { vm.toggleRead(); true }
                k == Key.N -> { vm.nextUnread(); true }
                k == Key.O -> { vm.openBrowser(); true }
                k == Key.Q || k == Key.H || k == Key.DirectionLeft || k == Key.Escape -> { vm.back(); true }
                else -> false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().background(BG).systemBarsPadding().imePadding()
            .focusRequester(fr).focusable().onPreviewKeyEvent { onKey(it) }
    ) {
        // ----- top status bar -----
        val feed = vm.currentFeed()
        val top = when (vm.screen) {
            Screen.FEEDS -> "newsdroid 1.0 - Your feeds (${vm.totalUnread()} unread, ${vm.feeds.size} total)"
            Screen.ITEMS -> "Articles in feed '${feed?.title.orEmpty()}' (${feed?.let { vm.unread(it.url) } ?: 0} unread, ${feed?.let { vm.total(it.url) } ?: 0} total)"
            Screen.ARTICLE -> "Article Mode"
        }
        Line(top, BAR_FG, BAR_BG, bold = true)

        // ----- main area -----
        Column(Modifier.weight(1f)) {
            when (vm.screen) {
                Screen.FEEDS -> FeedList(vm)
                Screen.ITEMS -> ItemList(vm)
                Screen.ARTICLE -> ArticleView(vm, scroll)
            }
        }

        // ----- message line -----
        val msg = buildString {
            append(vm.status)
            if (vm.loading > 0) append(if (isEmpty()) "" else "  ").append("[loading: ${vm.loading}]")
        }
        Line(msg, FG, Color.Transparent)

        // ----- hint bar (tappable) -----
        val hints: List<Pair<String, () -> Unit>> = when (vm.screen) {
            Screen.FEEDS -> listOf(
                "q:Quit" to quit, "ENTER:Open" to { vm.enter() }, "r:Reload" to { vm.reloadSelected() },
                "R:Reload-All" to { vm.reloadAll() }, "a:Add" to { vm.addPrefill = ""; vm.showAdd = true },
                "A:Mark-Read" to { vm.markAllRead() }, "n:Next-Unread" to { vm.nextUnread() },
                "d:Delete" to { if (vm.feeds.isNotEmpty()) vm.deleteIdx = vm.feedSel }, "?:Help" to { vm.showHelp = true }
            )
            Screen.ITEMS -> listOf(
                "q:Quit" to { vm.back() }, "ENTER:Open" to { vm.enter() }, "r:Reload" to { vm.reloadSelected() },
                "n:Next-Unread" to { vm.nextUnread() }, "A:Mark-All-Read" to { vm.markAllRead() },
                "N:Toggle-Read" to { vm.toggleRead() }, "o:Browser" to { vm.openBrowser() }, "?:Help" to { vm.showHelp = true }
            )
            Screen.ARTICLE -> listOf(
                "q:Quit" to { vm.back() }, "n:Next-Unread" to { vm.nextUnread() },
                "J:Next" to { vm.step(1) }, "K:Prev" to { vm.step(-1) },
                "N:Toggle-Read" to { vm.toggleRead() }, "o:Browser" to { vm.openBrowser() }, "?:Help" to { vm.showHelp = true }
            )
        }
        HintBar(hints)
    }

    if (vm.showAdd) AddDialog(vm)
    if (vm.showHelp) HelpDialog { vm.showHelp = false }
    vm.deleteIdx?.let { idx ->
        val f = vm.feeds.getOrNull(idx)
        if (f == null) vm.deleteIdx = null else
            AlertDialog(
                onDismissRequest = { vm.deleteIdx = null },
                containerColor = BG,
                title = { Text("Delete feed?", color = BAR_FG, fontFamily = Mono) },
                text = { Text("${f.title}\n${f.url}", color = FG, fontFamily = Mono, fontSize = FS.sp) },
                confirmButton = { TextButton({ vm.removeFeed(idx); vm.deleteIdx = null }) { Text("y: Delete", color = BAR_FG, fontFamily = Mono) } },
                dismissButton = { TextButton({ vm.deleteIdx = null }) { Text("n: Cancel", color = FG, fontFamily = Mono) } }
            )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FeedList(vm: Reader) {
    if (vm.feeds.isEmpty()) {
        Column(Modifier.padding(8.dp)) {
            Line("No feeds yet.", BRIGHT, bold = true)
            Line("Tap 'a:Add' below (or press a) and paste a feed URL.", FG)
            Line("Tip: share a link from your browser to NewsDroid.", FG)
        }
        return
    }
    val state = rememberLazyListState()
    LaunchedEffect(vm.feedSel) {
        val v = state.layoutInfo.visibleItemsInfo
        if (v.isNotEmpty() && (vm.feedSel < v.first().index || vm.feedSel >= v.last().index)) state.scrollToItem(vm.feedSel)
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
        itemsIndexed(vm.feeds, key = { _, f -> f.url }) { i, f ->
            val u = vm.unread(f.url)
            val sel = i == vm.feedSel
            val t = String.format(Locale.US, "%3d %s (%3d/%3d) %s", i + 1, if (u > 0) "N" else " ", u, vm.total(f.url), f.title)
            Line(
                t,
                fg = if (sel) BAR_FG else if (u > 0) BRIGHT else FG,
                bg = if (sel) BAR_BG else Color.Transparent,
                bold = sel || u > 0,
                modifier = Modifier.combinedClickable(
                    onClick = { vm.feedSel = i; vm.enter() },
                    onLongClick = { vm.feedSel = i; vm.deleteIdx = i }
                )
            )
        }
    }
}

@Composable
private fun ItemList(vm: Reader) {
    val list = vm.currentItems()
    if (list.isEmpty()) {
        Column(Modifier.padding(8.dp)) {
            Line("No items. Press r to reload this feed.", FG)
        }
        return
    }
    val state = rememberLazyListState()
    LaunchedEffect(vm.itemSel) {
        val v = state.layoutInfo.visibleItemsInfo
        if (v.isNotEmpty() && (vm.itemSel < v.first().index || vm.itemSel >= v.last().index)) state.scrollToItem(vm.itemSel)
    }
    LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
        itemsIndexed(list, key = { _, it -> it.id }) { i, a ->
            val sel = i == vm.itemSel
            val t = String.format(Locale.US, "%3d %s %s  %s", i + 1, if (a.unread) "N" else " ", shortDate(a.date), a.title)
            Line(
                t,
                fg = if (sel) BAR_FG else if (a.unread) BRIGHT else FG,
                bg = if (sel) BAR_BG else Color.Transparent,
                bold = sel || a.unread,
                modifier = Modifier.clickable { vm.itemSel = i; vm.enter() }
            )
        }
    }
}

@Composable
private fun ArticleView(vm: Reader, scroll: ScrollState) {
    val a = vm.currentItems().getOrNull(vm.itemSel) ?: return
    val dateStr = if (a.date == 0L) "" else SimpleDateFormat("EEE, dd MMM yyyy HH:mm", Locale.US).format(Date(a.date))

    @Composable
    fun Hdr(k: String, v: String, onClick: (() -> Unit)? = null) {
        if (v.isBlank()) return
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = BAR_FG, fontWeight = FontWeight.Bold)) { append("$k: ") }
                withStyle(SpanStyle(color = if (onClick != null) Color(0xFF55FFFF) else BRIGHT)) { append(v) }
            },
            fontFamily = Mono, fontSize = FS.sp,
            modifier = (if (onClick != null) Modifier.clickable { onClick() } else Modifier).fillMaxWidth().padding(vertical = 1.dp)
        )
    }

    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 8.dp, vertical = 6.dp)) {
        Hdr("Feed", vm.currentFeed()?.title.orEmpty())
        Hdr("Title", a.title)
        Hdr("Author", a.author)
        Hdr("Date", dateStr)
        Hdr("Link", a.link) { vm.openBrowser(a.link) }
        Line("", FG)
        Text(
            a.body.ifBlank { "(no content - press o to open in browser)" },
            color = FG, fontFamily = Mono, fontSize = FS.sp, lineHeight = (FS + 5).sp
        )
        Line("", FG)
    }
}

@Composable
private fun AddDialog(vm: Reader) {
    var url by remember { mutableStateOf(vm.addPrefill) }
    val close = { vm.showAdd = false; vm.addPrefill = "" }
    val submit = { vm.addFeed(url); close() }
    AlertDialog(
        onDismissRequest = { close() },
        containerColor = BG,
        title = { Text("Add feed", color = BAR_FG, fontFamily = Mono) },
        text = {
            OutlinedTextField(
                value = url, onValueChange = { url = it }, singleLine = true,
                placeholder = { Text("https://example.com/feed.xml", fontFamily = Mono, fontSize = FS.sp) },
                textStyle = TextStyle(color = BRIGHT, fontFamily = Mono, fontSize = FS.sp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() })
            )
        },
        confirmButton = { TextButton({ submit() }) { Text("Add", color = BAR_FG, fontFamily = Mono) } },
        dismissButton = { TextButton({ close() }) { Text("Cancel", color = FG, fontFamily = Mono) } }
    )
}

@Composable
private fun HelpDialog(onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = BG,
        title = { Text("Help", color = BAR_FG, fontFamily = Mono) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    """
Feed list
  j/k ↑/↓   move          ENTER/l  open feed
  a         add feed      d/Del    delete feed
  r         reload        R        reload all
  n         next unread   A        mark feed read
  q         quit
  (long-press a feed to delete it)

Article list
  j/k ↑/↓   move          ENTER/l  read
  n         next unread   N        toggle read
  A         mark all read o        open in browser
  r         reload        q/h/Esc  back

Reading
  j/k ↑/↓   scroll        SPACE/PgDn/PgUp  page
  J / K     next / prev article
  n         next unread   N        toggle read
  o         open browser  q/h/Esc  back

Tap rows to open, tap the blue bar
buttons for commands. A Bluetooth or
hardware keyboard works like newsboat.
""".trimIndent(),
                    color = FG, fontFamily = Mono, fontSize = 12.sp
                )
            }
        },
        confirmButton = { TextButton(onClose) { Text("OK", color = BAR_FG, fontFamily = Mono) } }
    )
}
