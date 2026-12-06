package com.mediaviewer.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Whether a full-screen page (a profile, Search, the DMs, the Inbox — each
 * with its own solid background) is covering the feed right now.
 *
 * The Timeline and Explore stay alive underneath those pages so nothing
 * about where you were is lost, but there's no need for them to keep their
 * pictures or be drawn while nobody can see them: while [covered], Explore
 * lets go of its tiles (keeping its scroll state, so it comes back at the
 * same spot with the same columns) and both stop drawing. Set by AppRoot
 * only once the page on top has finished opening, and cleared the moment it
 * starts to close, so what's underneath is back before it can be seen.
 */
object PageCover {
    var covered by mutableStateOf(false)
}
