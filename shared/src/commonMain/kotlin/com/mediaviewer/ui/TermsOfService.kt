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

/** One part of the terms: its name, then its lines ([points]: with a dot). */
internal class TermsPart(val name: String, val lines: List<String>, val points: List<String> = emptyList(), val after: String? = null)

/** Stellar's Terms of Service, the one copy of them: the login page's popup and
 *  Transparency's tab both show this. What it says is public or private has to
 *  stay true (LEXICON.md, appview/src/mod.js), so change it along with that. */
internal val STELLAR_TERMS = listOf(
    TermsPart("Your account", listOf(
        "Stellar is a free, open-source app made by Recho Raccoon. You sign in with a Bluesky or other AT Protocol account. That service's own rules apply too, including its age rules."
    )),
    TermsPart("Your content", listOf(
        "What you make is yours. You're responsible for what you post, tag, publish and send, including having the rights to it. That includes the pictures and fonts in themes you publish. Don't use Stellar for anything illegal."
    )),
    TermsPart("What's public", emptyList(), listOf(
        "Posts, comments, likes, reposts, follows, blocks, blogs and reviews",
        "Your profile and its feeds, public folders, custom emoji and published themes",
        "Tags you add and your votes on tags, with your name on them",
        "Moderation actions: your name and icon, what was done, the reason, the post it was about, and how an appeal ended"
    ), after = "Other apps can read and copy public things, so deleting them may not remove every copy."),
    TermsPart("What isn't public", emptyList(), listOf(
        "Private folders, notes, drafts and settings",
        "AI tags are shared without your name",
        "Only Stellar's admins see who sent a report",
        "Only you and Stellar's admins see what your appeal says",
        "Nobody is shown how you voted on a moderation action"
    ), after = "Private doesn't mean encrypted. The server your account is on may be able to read private data unless you turn on encryption in Settings."),
    TermsPart("Tagging", listOf(
        "Tag what's really in the post. Adding false tags on purpose, spamming tags, or voting to mess with other people's tags can lose you tagging or voting."
    )),
    TermsPart("Moderation", listOf(
        "Anyone can report. Recho and Stellar's admins can remove themes, turn off things like posting or tagging, or ban an account from Stellar. This doesn't affect your Bluesky account. Every action is listed in Transparency with its reason, and you can appeal it."
    )),
    TermsPart("No guarantees", listOf(
        "Stellar comes as is. Things can break, change or go away. As far as the law allows, Recho isn't responsible for any loss from using it, or for what other people post."
    )),
    TermsPart("Changes", listOf(
        "These terms can change. The newest version is always in Settings, under Transparency."
    ))
)

/** A part of the terms, written out. */
@Composable
internal fun TermsPartText(part: TermsPart) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    @Composable
    fun Words(text: String) = Text(text, color = Color.White, fontSize = 13.sp, lineHeight = 18.sp)
    Text(part.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    part.lines.forEach { Words(it) }
    part.points.forEach { point ->
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            com.mediaviewer.ui.theme.PlainText("•", color = Color.White, fontSize = 13.sp, lineHeight = 18.sp)
            Words(point)
        }
    }
    part.after?.let { Words(it) }
}

/** All of them, over the page that asked. */
@Composable
internal fun TermsPopup(liquidGlass: Boolean, tint: Color, onClose: () -> Unit) =
    LocalPopup("Terms of Service", liquidGlass, tint, onClose) {
        Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            STELLAR_TERMS.forEach { TermsPartText(it) }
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
