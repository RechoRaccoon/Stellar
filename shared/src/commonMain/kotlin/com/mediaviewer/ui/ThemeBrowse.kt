package com.mediaviewer.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.mediaviewer.i18n.Text
import com.mediaviewer.network.AppView
import com.mediaviewer.ui.compat.BackHandler
import com.mediaviewer.ui.compat.navBarSpace
import com.mediaviewer.ui.theme.PlainText
import com.mediaviewer.ui.theme.background
import com.mediaviewer.util.Moderation
import com.mediaviewer.util.ThemeCloud
import com.mediaviewer.util.ThemeStore
import com.mediaviewer.util.rememberHapticTap
import com.mediaviewer.viewmodel.MainViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Settings → Appearance → Themes → Browse: what people published, newest
 *  first, each worn in your own color. (v3 only, like themes.) */
internal object ThemeBrowse {
    var open by mutableStateOf(false)
        private set
    val all = mutableStateListOf<AppView.Theme>()
    var next by mutableStateOf<String?>(null)
        private set
    var asked by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    private var asking = false
    /** The one that was tapped. */
    var picked by mutableStateOf<AppView.Theme?>(null)
    var place = LazyGridState()
        private set

    fun go() = PageSlide.go(forward = true) { all.clear(); next = null; asked = false; failed = false; place = LazyGridState(); open = true }
    fun back() = PageSlide.go(forward = false) { leave() }
    fun leave() { open = false; picked = null; ThemeCloud.forgetLooks() }

    suspend fun more() {
        if (asking || asked && next == null) return
        asking = true
        try {
            val found = (ThemeCloud.remote ?: error("Not ready")).browse(next, null)
            all += found.themes.filter { t -> all.none { it.uri == t.uri } }
            next = found.cursor; asked = true; failed = false
            Moderation.learn(found.themes.map { it.did })
        } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true } finally { asking = false }
    }
}

@Composable
internal fun ThemeBrowseHost(viewModel: MainViewModel, tint: Color, dockShown: Boolean) {
    val reporting = viewModel.reportTarget.collectAsState().value?.takeIf { it.isTheme }
    if (ThemeBrowse.open) CompositionLocalProvider(LocalDockBelow provides (dockShown && rememberDockEdge() == DockEdge.BOTTOM)) {
        Box(Modifier.fillMaxSize().zIndex(10.555f).then(if (dockShown) Modifier.aboveDock() else Modifier).movedByPageSlide().pageBlur(if (ThemeBrowse.picked != null || reporting != null) 18.dp else 0.dp)) { BrowsePage(tint) }
    }
    FadingPopupHost(ThemeBrowse.picked, Modifier.zIndex(10.6f)) { PickedTheme(it, viewModel, tint) }
    FadingPopupHost(reporting, Modifier.zIndex(10.6f)) { target ->
        ReportDialog(
            target, viewModel.reportSubmitting.collectAsState().value, liquidGlass = true, tint = tint, onSubmit = viewModel::submitReport,
            onModerate = { viewModel.dismissReport(); ModPages.go(ModPage.Act(target.author, target.postUri, null)) }, onDismiss = viewModel::dismissReport
        )
    }
}

@Composable
private fun BrowsePage(tint: Color) {
    BackHandler { ThemeBrowse.back() }
    LaunchedEffect(Unit) { ThemeBrowse.more() }
    val fill = v3Fill(tint)
    Box(Modifier.fillMaxSize().background(dimSpaceColor(tint)).blockClicksBehind()) {
        SpaceSky(tint, Modifier.matchParentSize())
        LazyVerticalGrid(
            GridCells.Fixed(if (rememberLandscape()) 4 else 2), Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navBarSpace), state = ThemeBrowse.place,
            contentPadding = PaddingValues(top = rememberTopCutoutClearance() + 6.dp), verticalArrangement = Arrangement.spacedBy(1.dp), horizontalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            item(key = "title", span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ProfileBackBubble(liquidGlass = true, tint = tint, backdrop = null) { ThemeBrowse.back() }
                    Text("Browse Themes", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            items(ThemeBrowse.all, key = { it.uri }) { theme ->
                val tap = rememberHapticTap()
                Column(Modifier.background(v3Bar(tint)).border(1.dp, fill).clickable { tap(); ThemeBrowse.picked = theme }) {
                    PublishedCard(theme, tint, Modifier.fillMaxWidth().aspectRatio(0.62f))
                    ThemeWords(theme, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp))
                }
            }
            if (ThemeBrowse.next != null) item(key = "more${ThemeBrowse.next}", span = { GridItemSpan(maxLineSpan) }) { LaunchedEffect(Unit) { ThemeBrowse.more() } }
            val nothing = if (ThemeBrowse.all.isNotEmpty()) null else if (ThemeBrowse.failed) "Couldn't reach Stellar" else if (ThemeBrowse.asked) "Nothing yet" else null
            if (nothing != null) item(key = "nothing", span = { GridItemSpan(maxLineSpan) }) {
                Text(nothing, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(32.dp))
            }
        }
    }
}

/** What it looks like, square: whatever it's on has its own corners. */
@Composable
private fun PublishedCard(theme: AppView.Theme, tint: Color, modifier: Modifier, size: Float = 1.4f, every: Boolean = true, beside: Boolean = false) {
    val look by produceState(ThemeCloud.lookAt(theme), theme) { value = ThemeCloud.look(theme) }
    ThemeLook(remember(theme) { ThemeCloud.themeOf(theme) }, tint, look?.icons, look?.background, modifier, size, every, beside)
}

/** Its name and whose it is. (Never translated.) */
@Composable
private fun ThemeWords(theme: AppView.Theme, modifier: Modifier, center: Boolean = false) {
    val who = rememberPerson(theme.did)
    Column(modifier, horizontalAlignment = if (center) Alignment.CenterHorizontally else Alignment.Start) {
        PlainText(theme.name, color = Color.White, fontSize = if (center) 17.sp else 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        PlainText(if (who.handle.isBlank()) " " else "@${who.handle}", color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PickedTheme(theme: AppView.Theme, viewModel: MainViewModel, tint: Color) {
    val scope = rememberCoroutineScope()
    val tap = rememberHapticTap()
    val who = rememberPerson(theme.did)
    val wide = rememberLandscape()
    var busy by remember { mutableStateOf(false) }
    fun close() { ThemeBrowse.picked = null }
    BackHandler { close() }
    Box(
        Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) { close() }
            .padding(top = rememberTopCutoutClearance()).windowInsetsPadding(WindowInsets.navBarSpace).padding(12.dp),
        contentAlignment = Alignment.Center
    ) {
        PopupSheetSurface(liquidGlass = true, tint = tint, backdrop = null, modifier = Modifier.widthIn(max = if (wide) 460.dp else 380.dp).fillMaxWidth()) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().padding(10.dp)) {
                    PopupCloseBubble(true, tint, null, ::close, Modifier.align(Alignment.CenterStart))
                    ThemeWords(theme, Modifier.align(Alignment.Center).padding(horizontal = 44.dp).clickable(interactionSource = null, indication = null) {
                        if (who.handle.isNotBlank()) { tap(); ThemeBrowse.leave(); LocalOverlays.openProfile?.invoke(who) }
                    }, center = true)
                }
                PublishedCard(theme, tint, Modifier.fillMaxWidth().aspectRatio(if (wide) 2.4f else 0.76f), size = if (wide) 1.6f else 2f, beside = wide)
                Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (ThemeCloud.mine(theme.uri)) UnpublishButton(theme.uri, tint, Modifier.weight(1f)) { ThemeBrowse.all.removeAll { it.uri == theme.uri }; close() }
                    else LocalPillButton("Report", true, tint, { close(); viewModel.openReportForTheme(who, theme.uri) }, Modifier.weight(1f), height = 44.dp)
                    val have = ThemeStore.made.firstOrNull { it.uri == theme.uri }
                    LocalPillButton(if (have != null) "Use" else "Install", true, tint, {
                        if (have != null) { ThemeStore.select(have.id); close() }
                        else scope.launch { busy = true; if (ThemeCloud.install(theme.uri)) close(); busy = false }
                    }, Modifier.weight(1f), enabled = !busy && (have == null || have.id != ThemeStore.selectedId), height = 44.dp)
                }
            }
        }
    }
}

/** Takes two taps. */
@Composable
internal fun UnpublishButton(uri: String, tint: Color, modifier: Modifier, onGone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val key = remember(uri) { Any() }
    var busy by remember { mutableStateOf(false) }
    LocalPillButton(if (ReallyPrompt.isArmed(key)) "Really?" else "Unpublish", true, tint, {
        ReallyPrompt.tap(key) { scope.launch { busy = true; if (ThemeCloud.unpublish(uri)) onGone(); busy = false } }
    }, modifier.reallyTarget(key), enabled = !busy, height = 44.dp)
}

internal fun isTheme(uri: String?): Boolean = uri != null && "/${ThemeCloud.COLLECTION}/" in uri

/** The theme a report or an action is about, if it's still there. */
@Composable
internal fun ThemeOf(uri: String, tint: Color) {
    val theme by produceState<AppView.Theme?>(null, uri) {
        value = try { ThemeCloud.remote?.browse(null, uri)?.themes?.firstOrNull() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }
    theme?.let {
        Row(Modifier.border(1.dp, v3Fill(tint)).padding(1.dp), verticalAlignment = Alignment.CenterVertically) {
            PublishedCard(it, tint, Modifier.height(120.dp).aspectRatio(0.9f), size = 0.8f, every = false)
            PlainText(it.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp))
        }
    }
}
