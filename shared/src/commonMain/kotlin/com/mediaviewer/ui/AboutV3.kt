package com.mediaviewer.ui

import com.mediaviewer.ui.theme.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Mail
import com.mediaviewer.ui.theme.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.util.rememberHapticTap
import com.mediaviewer.resources.stellar_logo_vector
import org.jetbrains.compose.resources.painterResource

private val FAINT = Color.White.copy(alpha = 0.6f)

/** v3: Settings → About. The app, who made it, then everything it's made
 *  with, each kind under its own name, and where to write at the end. */
@Composable
internal fun AboutV3(tint: Color) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val wide = rememberLandscape()
    fun open(url: String) { runCatching { uriHandler.openUri(url) } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // (The logo says the app's name itself.)
            androidx.compose.foundation.Image(
                painterResource(com.mediaviewer.resources.Res.drawable.stellar_logo_vector), contentDescription = "Stellar", modifier = Modifier.width(240.dp)
            )
            com.mediaviewer.ui.theme.PlainText(com.mediaviewer.AppVersion.NAME, color = Color.White, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp))
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).background(v3Bar(tint))) {
            Person("Recho Raccoon", "Created by", Color(0xFF00FF07), Modifier.weight(1f))
            Person("Rose (SomeDudeGT)", "Stellar logo, GitHub builds", Color(0xFFE0245E), Modifier.weight(1f))
        }
        Part("Agents")
        Names(
            listOf("Grok Bot", "Claude Opus 5.6", "Claude Opus 5.5", "Claude Sonnet", "Muse by Meta (RJ)"),
            if (wide) 4 else 2, tint,
            struck = setOf("Claude Opus 5.6", "Claude Opus 5.5", "Claude Sonnet", "Muse by Meta (RJ)")
        )
        Part("AT Protocol")
        Credits(
            listOf(
                "Bluesky" to "Accounts, posts and feeds", "Bluesky Go Live" to "Who's live on Twitch, YouTube and more", "Colibri" to "Communities",
                "Jetstream" to "Live statuses", "Leaflet / Standard.site" to "Blogs", "Moji.blue" to "Custom emoji (Bluemoji)",
                "OAuth" to "Signing in without app passwords", "Popfeed" to "Reviews, backlog and covers", "Private Spaces" to "Private data, synced only to you",
                "Rocksky" to "Music history, yearly stats, scrobbler design", "Streamplace" to "Livestreams"
            ), wide, tint
        )
        Part("Other services")
        Credits(
            listOf(
                "Wikipedia & Wikidata" to "Synopses (CC BY-SA 4.0), fallback covers", "e621" to "Art", "Cloudflare" to "Hosts Stellar's search",
                "DecAPI" to "Twitch live status", "Hugging Face" to "Hosts the tagging model"
            ), wide, tint
        )
        Part("On-device AI")
        Credits(
            listOf(
                "Z3D-E621-Convnext" to "Tagging, by Zack3D, via ONNX Runtime", "MediaPipe" to "VRM face, hand and pose tracking (Google)",
                "ML Kit" to "Translation and language ID (Google)"
            ), wide, tint
        )
        Part("Open source")
        Names(listOf("Jetpack Compose", "Media3 / ExoPlayer", "CameraX", "Filament", "Coil", "OkHttp", "Retrofit", "Gson", "ZXing"), if (wide) 5 else 3, tint)
        Credits(listOf("Audiowide" to "Font, by Astigmatic (SIL OFL)", "Darumadrop One" to "Babyfur's font, by Maniackers Design (SIL OFL)"), wide, tint)
        Row(Modifier.fillMaxWidth().padding(top = 26.dp), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            Way(Icons.Default.BugReport, "Bugs & Ideas", tint, Modifier.weight(1f)) { open(STELLAR_ISSUES_URL) }
            Way(Icons.Default.Mail, "Contact", tint, Modifier.weight(1f)) { open("mailto:$STELLAR_CONTACT_EMAIL") }
        }
        // (Written out too: not every phone has a mail app set up.)
        androidx.compose.foundation.text.selection.SelectionContainer(Modifier.fillMaxWidth().padding(top = 14.dp)) {
            com.mediaviewer.ui.theme.PlainText(STELLAR_CONTACT_EMAIL, color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
        Text(
            "All trademarks, logos and cover art belong to their respective owners. Stellar is independent and not affiliated with or endorsed by the services above.",
            color = FAINT, fontSize = 11.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp)
        )
        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
    }
}

@Composable
private fun Person(name: String, part: String, color: Color, modifier: Modifier) = Column(
    modifier.fillMaxHeight().border(1.dp, color).padding(horizontal = 6.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally
) {
    // (Each half of the row is narrow: the role stays on one line, the name on the next.)
    Text(part, color = FAINT, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
    com.mediaviewer.ui.theme.PlainText(name, color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false, modifier = Modifier.padding(top = 3.dp))
}

@Composable
private fun Part(name: String) =
    Text(name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 10.dp))

/** Things that are only a name: cells, [across] to a line, sharing their lines. */
@Composable
private fun Names(names: List<String>, across: Int, tint: Color, struck: Set<String> = emptySet()) = Column(Modifier.fillMaxWidth().background(v3Fill(tint)).padding(vertical = 1.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
    names.chunked(across).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            row.forEach { name ->
                Box(Modifier.weight(1f).height(44.dp).background(v3Bar(tint)).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                    com.mediaviewer.ui.theme.PlainText(
                        name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2,
                        textDecoration = if (name in struck) TextDecoration.LineThrough else null
                    )
                }
            }
            // (An odd last card keeps the others' width; the rest of the row stays empty.)
            repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** A name, and under it what it's there for: black rows with a line between. */
@Composable
private fun Credits(rows: List<Pair<String, String>>, wide: Boolean, tint: Color) = Column(
    Modifier.fillMaxWidth().background(v3Fill(tint)).padding(vertical = 1.dp), verticalArrangement = Arrangement.spacedBy(1.dp)
) {
    rows.chunked(if (wide) 2 else 1).forEach { line ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            line.forEach { (name, use) ->
                Column(Modifier.weight(1f).background(v3Bar(tint)).padding(horizontal = 16.dp, vertical = 9.dp)) {
                    com.mediaviewer.ui.theme.PlainText(name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(use, color = FAINT, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun Way(icon: ImageVector, name: String, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    val tap = rememberHapticTap()
    Row(
        modifier.height(56.dp).background(v3Fill(tint)).clickable { tap(); onClick() },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
        Text(name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}
