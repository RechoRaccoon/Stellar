package com.mediaviewer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.ui.theme.motion
import com.mediaviewer.util.BookmarkFolder
import com.mediaviewer.util.LocalData
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** What the stacks here are called among the homescreen's: this alone is the
 *  bookmarks, with a folder's id after it that folder. */
internal const val SAVED_STACK = "saved:"

/** (Kept while one is open, so coming back is to the same spot.) */
private val savedScroll = LazyGridState()

/** A folder being made: New Folder's stack becomes it where it stands, with its
 *  name being typed under it, and there's a new New Folder after it. It's only
 *  a folder once it has a name; without one it was never there. */
internal class FolderMaking {
    var naming by mutableStateOf<String?>(null)
        private set
    /** Which one the button becomes. */
    var next by mutableStateOf(LocalData.newFolderId())
        private set
    fun start() { naming = next; next = LocalData.newFolderId() }
    fun named(id: String, name: String): BookmarkFolder? {
        if (naming == id) naming = null
        return if (name.isBlank()) null else LocalData.createBookmarkFolder(name, id)
    }
}

/** Bluesky's own bookmarks, [folders], the one being made, and New Folder. */
internal fun LazyGridScope.folderStacks(
    folders: List<BookmarkFolder>, making: FolderMaking, stacks: Map<String, com.mediaviewer.viewmodel.MainViewModel.FeedStack>,
    liquidGlass: Boolean, tint: Color, sort: DragSort? = null, fly: Boolean = true,
    picked: (BookmarkFolder?) -> Boolean = { false }, onMade: (BookmarkFolder) -> Unit = {},
    /** How many folders come before Bookmarks (it's dragged like them). */
    bookmarksAt: Int = LocalData.bookmarksPlace,
    onOpen: (BookmarkFolder?) -> Unit
) {
    val new = making.naming?.takeIf { id -> folders.none { it.id == id } }?.let { BookmarkFolder(id = it) }
    val shown = folders.toMutableList<BookmarkFolder?>().apply { add(bookmarksAt.coerceIn(0, size), null) }
    items(shown + listOfNotNull(new), key = { SAVED_STACK + it?.id.orEmpty() }) { folder ->
        val uri = SAVED_STACK + folder?.id.orEmpty()
        val state = stacks[uri]
        val posts = state?.posts.orEmpty()
        val slide = Modifier.animateItem(placementSpec = motion())
        StackButton(
            ProfileStack(
                key = uri, name = if (folder == null) "Bookmarks" else folder.name, shape = StackShape.SQUARE,
                cards = postCards(posts, liquidGlass),
                // (Nothing to wait for in an empty one.)
                loading = folder?.posts?.isEmpty() != true && (state == null || (state.loading && posts.isEmpty())),
                failed = state?.failed == true && posts.isEmpty(), named = true, opensEmpty = true,
                mark = if (folder == null && !fly) Icons.Default.Bookmark else null,
                // (Read again whenever the page is opened: posts are
                // saved and filed all over the app.)
                load = { LaunchedEffect(uri, folder?.posts) { if (folder !== new || folder == null) LocalOverlays.loadFeedStack?.invoke(uri, true) } },
                onRetry = { LocalOverlays.loadFeedStack?.invoke(uri, true) },
                onNamed = if (new != null && folder === new) ({ name -> making.named(new.id, name)?.let(onMade) }) else null,
                onOpen = { onOpen(folder) }
            ),
            tint, if (sort != null && folder !== new) Modifier.dragSorted(sort, uri, slide) else slide,
            held = { sort?.held != null }, fly = fly, picked = picked(folder)
        )
    }
    item(key = SAVED_STACK + making.next) {
        Column(Modifier.fillMaxWidth().animateItem(placementSpec = motion())) {
            AddFolderStack(tint) { making.start() }
            Text(
                "New Folder", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp)
            )
        }
    }
}

/** The page ends where the keyboard starts. (Not simply its height: this may not
 *  reach the bottom of the screen, with the dock under it.) */
@Composable
internal fun Modifier.aboveKeyboard(): Modifier {
    var under by remember { mutableStateOf(0) }
    val keys = WindowInsets.ime.getBottom(LocalDensity.current)
    val room = with(LocalDensity.current) { (keys - under).coerceAtLeast(0).toDp() }
    return this.onGloballyPositioned { under = (it.findRootCoordinates().size.height - it.boundsInRoot().bottom).roundToInt().coerceAtLeast(0) }.padding(bottom = room)
}

/** The folder being named is in sight, over the keyboard. */
@Composable
internal fun KeepNamedInSight(making: FolderMaking, state: LazyGridState) {
    val up = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    LaunchedEffect(making.naming, up) {
        if (making.naming == null) return@LaunchedEffect
        delay(if (up) 250 else 60)
        runCatching { state.animateScrollToItem((state.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) }
    }
}

/** v3's Saved Posts: Bluesky's own bookmarks and each folder, as stacks. The
 *  folders are dragged into any order, or onto the trash, like Home's. */
@Composable
internal fun SavedStacksPage(liquidGlass: Boolean, tint: Color, onBack: () -> Unit) {
    val flow = LocalOverlays.feedStacks
    val stacks = if (flow != null) { val s by flow.collectAsState(); s } else emptyMap()
    val wide = rememberLandscapeWidthDp() > 0
    val making = remember { FolderMaking() }
    val byId = LocalData.bookmarkFolders.associateBy { it.id }
    // While one is held, the order it's being dragged into. ("" is
    // Bookmarks: it's dragged among the folders too.)
    var dragged by remember { mutableStateOf<List<String>?>(null) }
    val saved = byId.keys.toMutableList().apply { add(LocalData.bookmarksPlace.coerceIn(0, size), "") }
    val order = (dragged ?: saved).filter { it == "" || it in byId }.let { known -> known + (saved - known.toSet()) }
    val sort = rememberDragSort(savedScroll).also { it.overlaid = true }
    fun idOf(key: Any) = (key as? String)?.takeIf { it.startsWith(SAVED_STACK) }?.removePrefix(SAVED_STACK)?.takeIf { it == "" || it in byId }
    val pull = rememberPullRefresh(on = making.naming == null, refreshing = LocalOverlays.shownRefreshing) { LocalOverlays.refreshShown?.invoke() }
    KeepNamedInSight(making, savedScroll)
    Box(Modifier.fillMaxSize()) {
        SpaceSky(tint, Modifier.matchParentSize())
        PullRefreshMark(pull, Modifier.align(Alignment.TopCenter))
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (wide) 4 else 2), state = savedScroll,
            modifier = Modifier.fillMaxSize().aboveKeyboard().pullRefresh(pull).pulledDown(pull).dragSort(
                sort, canMove = { making.naming == null && idOf(it) != null },
                onMove = { from, to ->
                    val at = order.indexOf(idOf(to)); val id = idOf(from)
                    if (at >= 0 && id != null) dragged = order.toMutableList().apply { remove(id); add(at, id) }
                },
                onDone = { dragged?.let(LocalData::saveBookmarkFolderOrder); dragged = null },
                onTrash = { key ->
                    dragged?.let(LocalData::saveBookmarkFolderOrder); dragged = null
                    idOf(key)?.let { byId[it] }?.let { folder ->
                        LocalOverlays.confirm = ConfirmRequest("Delete \"${folder.name}\"?", "", "Delete", tint) { LocalData.deleteBookmarkFolder(folder.id) }
                    }
                }
            ),
            contentPadding = PaddingValues(start = PROFILE_EDGE, end = PROFILE_EDGE, top = rememberTopCutoutClearance(), bottom = 14.dp + dockRoom()),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "title", span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().height(BACK_BUBBLE_SIZE), contentAlignment = Alignment.Center) {
                    Text("Saved Posts", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            folderStacks(order.mapNotNull { byId[it] }, making, stacks, liquidGlass, tint, sort, bookmarksAt = order.indexOf("").coerceAtLeast(0)) { LocalOverlays.openSavedStack?.invoke(it?.id) }
        }
        Box(Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = rememberTopCutoutClearance())) {
            ProfileBackBubble(liquidGlass, tint, backdrop = null, onClick = onBack)
        }
        StackTrash(sort, tint)
        DragOverlay(sort, Modifier.fillMaxSize())
    }
}
