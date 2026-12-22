package com.mediaviewer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mediaviewer.i18n.Text
import com.mediaviewer.i18n.tr
import com.mediaviewer.model.AuthorInfo
import com.mediaviewer.ui.theme.AvatarShape
import com.mediaviewer.util.rememberHapticTap

/*
 * Search in v3: Home's own search bar, opened up, over rows that run from one
 * edge of the screen to the other.
 */

internal object SearchBarV3 {
    val HEIGHT = 44.dp
    /** Where Home's bar was when it was tapped: the page's own starts there. */
    var from: Float? = null
}

/**
 * Home's search bar, opened: the button that goes Back slides in from its
 * left end, and the one that searches from its right one. [open] is 0 while
 * it's still Home's. Black goes on above it, to the screen's edge.
 */
@Composable
internal fun OpenedSearchBar(
    open: () -> Float, tint: Color, modifier: Modifier = Modifier, onBack: () -> Unit, onSearch: () -> Unit, field: @Composable () -> Unit
) {
    val tap = rememberHapticTap()
    val fill = v3Fill(tint)
    val cell = SearchBarV3.HEIGHT
    Box(
        modifier.fillMaxWidth().background(Color.Black).padding(top = rememberTopCutoutClearance()).height(cell).drawBehind {
            // Its bottom edge, and the lines that close the two buttons off.
            val line = 1.dp.toPx()
            val at = cell.toPx() * open()
            drawRect(fill, Offset(0f, size.height - line), Size(size.width, line))
            drawRect(fill, Offset(at - line, 0f), Size(line, size.height))
            drawRect(fill, Offset(size.width - at, 0f), Size(line, size.height))
        }.clipToBounds()
    ) {
        Box(
            Modifier.fillMaxSize().padding(start = cell, end = cell).graphicsLayer { translationX = 12.dp.toPx() * open() }
                // (So what's typed ends before the line it's moved towards.)
                .padding(end = 14.dp),
            contentAlignment = Alignment.CenterStart
        ) { field() }
        Box(Modifier.size(cell).graphicsLayer { translationX = (open() - 1f) * size.width }.clickable { tap(); onBack() }, contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Back"), tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Box(
            Modifier.align(Alignment.CenterEnd).size(cell).graphicsLayer { translationX = (1f - open()) * size.width }.clickable { tap(); onSearch() },
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Default.Search, contentDescription = tr("Search"), tint = Color.White, modifier = Modifier.size(20.dp)) }
        // (Home's own magnifying glass, gone with the first of it.)
        Icon(
            Icons.Default.Search, contentDescription = null, tint = Color.White,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 14.dp).size(20.dp).graphicsLayer { alpha = (1f - open() * 3).coerceIn(0f, 1f) }
        )
    }
}

/** The name of a part of the results, and the way to all of them: the whole
 *  line opens it. */
@Composable
internal fun SearchHeaderV3(title: String, sub: String?, tint: Color, onAll: (() -> Unit)?) {
    val tap = rememberHapticTap()
    Row(
        Modifier.fillMaxWidth().height(44.dp).then(if (onAll != null) Modifier.clickable { tap(); onAll() } else Modifier).padding(start = 14.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        androidx.compose.material3.Text(
            sub.orEmpty(), color = v3Fill(tint), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
        )
        if (onAll != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = tr("See all"), tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

/** A row of the page: black, square, from edge to edge, outlined. */
@Composable
internal fun SearchRowV3(
    title: String, detail: String, tint: Color, icon: ImageVector? = null, number: String? = null,
    modifier: Modifier = Modifier, onRemove: (() -> Unit)? = null, onClick: () -> Unit
) {
    val tap = rememberHapticTap()
    Row(
        modifier.fillMaxWidth().height(if (detail.isBlank()) 44.dp else 56.dp).v3ListRow(tint).clickable { tap(); onClick() }.padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.padding(end = 10.dp).size(20.dp))
        if (number != null) androidx.compose.material3.Text(number, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(30.dp))
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            androidx.compose.material3.Text(title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) androidx.compose.material3.Text(detail, color = DETAIL, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onRemove != null) RemoveCell(onRemove)
    }
}

private val DETAIL = Color.White.copy(alpha = 0.6f)

@Composable
private fun RemoveCell(onRemove: () -> Unit) {
    val tap = rememberHapticTap()
    Box(Modifier.fillMaxHeight().width(44.dp).clickable { tap(); onRemove() }, contentAlignment = Alignment.Center) {
        Icon(Icons.Default.Close, contentDescription = tr("Remove"), tint = Color.White, modifier = Modifier.size(18.dp))
    }
}

/** Someone found, or looked for before: a row in their color. */
@Composable
internal fun SearchAccountV3(author: AuthorInfo, bio: String?, following: Boolean, onRemove: (() -> Unit)?, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val color = rememberAuthorProfileTint(author.did, author.avatarUrl)
    Row(
        Modifier.fillMaxWidth().height(60.dp).v3ListRow(color).clickable { tap(); onClick() }.padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        PersonPicture(author, Modifier.size(44.dp))
        Column(Modifier.weight(1f)) {
            NameAndHandle {
                androidx.compose.material3.Text(author.displayName.ifBlank { author.handle }, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                androidx.compose.material3.Text("@${author.handle}", color = DETAIL, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val line = bio?.replace('\n', ' ')?.trim().orEmpty()
            if (line.isNotEmpty()) androidx.compose.material3.Text(line, color = DETAIL, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (following) Text("Following", color = v3Fill(color), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        if (onRemove != null) RemoveCell(onRemove) else Spacer(Modifier.width(2.dp))
    }
}

@Composable
private fun PersonPicture(author: AuthorInfo, modifier: Modifier) {
    Box(modifier.clip(AvatarShape).background(Color.White.copy(alpha = 0.1f)), contentAlignment = Alignment.Center) {
        if (!author.avatarUrl.isNullOrBlank()) AsyncImage(model = author.avatarUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(Icons.Default.Person, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
    }
}

/** People as cells next to each other, each in their own color, from the
 *  screen's edge on. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun SearchPeopleV3(people: List<AuthorInfo>, onHold: ((AuthorInfo) -> Unit)?, onOpen: (AuthorInfo) -> Unit) {
    val tap = rememberHapticTap()
    com.mediaviewer.ui.compat.LazyRow(contentPadding = PaddingValues(0.dp), horizontalArrangement = Arrangement.spacedBy(LIST_ROW_GAP)) {
        items(people, key = { it.did }) { author ->
            val color = rememberAuthorProfileTint(author.did, author.avatarUrl)
            Column(
                Modifier.width(104.dp).v3ListRow(color)
                    .combinedClickable(onLongClick = onHold?.let { hold -> { hold(author) } }) { tap(); onOpen(author) }
                    .padding(horizontal = 6.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PersonPicture(author, Modifier.size(64.dp))
                Spacer(Modifier.height(7.dp))
                // (People's own words: shrunk to fit, never translated.)
                FitText(author.displayName.ifBlank { author.handle }, modifier = Modifier.fillMaxWidth().height(18.dp), maxSize = 13.sp, minSize = 10.sp, singleLine = true, shadow = false)
                FitText("@" + author.handle, modifier = Modifier.fillMaxWidth().height(15.dp), maxSize = 11.sp, minSize = 9.sp, color = DETAIL, fontWeight = FontWeight.Normal, singleLine = true, shadow = false)
            }
        }
    }
}
