package com.mediaviewer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.i18n.Text
import com.mediaviewer.i18n.tr

/** Stellar's Terms of Service, by their parts' names: the one copy of them, which
 *  the login page's popup and Transparency's tab both show. The words are the
 *  owner's. What they say is public or private has to stay true (LEXICON.md,
 *  appview/src/mod.js). */
internal val STELLAR_TERMS = listOf(
    "What data is public" to
        "Your profile, posts, comments, likes, reposts, follows, blocks, blogs, reviews, public folders, custom emoji, published themes, tags and votes on tags are public. Anyone can see that they're yours, including people using other apps.",
    "What data is private" to
        "Your private folders and drafts are hidden from the public, but the server your account is on may be able to read them (like Bluesky for example). DMs are hidden from people outside the chat, but they're not encrypted, so Bluesky can read them. AI tags are shared without your name. Only admins can see who sent a report.",
    "Moderation" to
        "Adding false tags on purpose could result in moderation action. You're also responsible for the pictures and fonts in themes you publish. Admins can restrict or ban your account in Stellar. The action will be public, and will publicly display your name, profile icon, the reason, and related post(s). You can appeal it."
)

/** A part of the terms, written out. */
@Composable
internal fun TermsPart(part: Pair<String, String>) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(part.first, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    Text(part.second, color = Color.White, fontSize = 13.sp, lineHeight = 18.sp)
}

/** All of them, over the page that asked. */
@Composable
internal fun TermsPopup(liquidGlass: Boolean, tint: Color, onClose: () -> Unit) =
    LocalPopup("Terms of Service", liquidGlass, tint, onClose) {
        Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            STELLAR_TERMS.forEach { TermsPart(it) }
        }
    }

/** "By using Stellar, you agree to its Terms of Service", its last words a link. */
@Composable
internal fun TermsLine(tint: Color, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    val line = tr("By using Stellar, you agree to its Terms of Service")
    val name = tr("Terms of Service")
    // (Where the name is in the sentence is up to the language. A translation
    // without it still has to have something to tap: all of it, then.)
    val at = line.indexOf(name)
    val from = if (at < 0) 0 else at
    val to = if (at < 0) line.length else at + name.length
    Text(
        buildAnnotatedString {
            append(line)
            addLink(
                LinkAnnotation.Clickable("terms", TextLinkStyles(SpanStyle(color = tint, fontWeight = FontWeight.SemiBold, textDecoration = TextDecoration.Underline))) { onOpen() },
                from, to
            )
        },
        modifier = modifier, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, lineHeight = 17.sp, textAlign = TextAlign.Center
    )
}
