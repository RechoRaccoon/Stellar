package com.mediaviewer.util.oauth

/** Android: the system browser opens the server's page, and its redirect
 *  (io.github.rechoraccoon:/oauth/callback) comes back to MainActivity
 *  through the manifest's intent filter. */
actual object OAuthPlatform {
    actual val clientId: String = AtprotoOAuth.CLIENT_ID_NATIVE

    actual fun redirectUri(): String = AtprotoOAuth.NATIVE_REDIRECT

    actual fun open(url: String) {
        val ctx = com.mediaviewer.ui.compat.AndroidToastHost.appContext ?: return
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(intent) }
    }
}
