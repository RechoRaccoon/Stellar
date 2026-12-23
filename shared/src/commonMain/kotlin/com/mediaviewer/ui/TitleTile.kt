package com.mediaviewer.ui

import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import com.mediaviewer.ui.theme.Icon
import com.mediaviewer.ui.theme.PlainText as Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mediaviewer.json.StellarJson
import com.mediaviewer.network.AppView
import com.mediaviewer.util.rememberHapticTap
import kotlinx.serialization.encodeToString

/** Something with reviews, in Search's Titles: its cover, touching the ones
 *  beside it, its name on it until there's one, and a bar with its rating. With [review],
 *  the bar is that review's: who wrote it, and their own rating. */
@Composable
internal fun TitleTile(title: AppView.Title, tint: Color, review: com.mediaviewer.model.FriendPopfeedReview? = null, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    val ids = remember(title) { StellarJson.default.encodeToString<Map<String, String>>(title.ids) }
    val cover = rememberTitleCover(title.coverUrl, title.title, title.kind, ids, title.year?.toString(), imdbId = title.ids["imdbId"])
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().background(Color.Black).clickable { tap(); onClick() }) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f), contentAlignment = Alignment.Center) {
            Text(
                listOfNotNull(title.title, title.year?.toString()).joinToString("\n"), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, maxLines = 6, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(8.dp)
            )
            if (cover != null) AsyncImage(model = pictureAt(cover), contentDescription = title.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().background(Color.Black))
        }
        Row(
            Modifier.fillMaxWidth().height(28.dp).background(v3Fill(tint)), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
        ) {
            if (review != null) BlockedAvatar(review.author, 18.dp)
            // (Out of 10, as an average is.)
            val stars = if (review == null) title.rating else review.review.ratingOutOf5.takeIf { it > 0f }?.let { it * 2 }
            stars?.let { rating ->
                Icon(Icons.Default.Star, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                val tenths = kotlin.math.round(rating * 5).toInt()
                Text("${tenths / 10}.${tenths % 10}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            if (review == null) Text("(${title.reviews})", color = Color.White, fontSize = 12.sp)
        }
    }
}
