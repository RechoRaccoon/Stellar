package com.mediaviewer.util.oauth

/**
 * Computers: the default browser opens the server's page, and the server
 * sends it back to a local address (http://127.0.0.1:<port>/oauth/callback,
 * RFC 8252's way for desktop apps), which this answers with a short "you
 * can go back to Stellar" page.
 */
actual object OAuthPlatform {
    actual val clientId: String = AtprotoOAuth.CLIENT_ID_NATIVE

    private var server: java.net.ServerSocket? = null

    actual fun redirectUri(): String {
        val s = server?.takeIf { !it.isClosed } ?: java.net.ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1")).also {
            server = it
            Thread({ listen(it) }, "stellar-oauth").apply { isDaemon = true }.start()
        }
        return "http://127.0.0.1:${s.localPort}/oauth/callback"
    }

    private fun listen(s: java.net.ServerSocket) {
        while (!s.isClosed) {
            val socket = runCatching { s.accept() }.getOrNull() ?: break
            runCatching {
                socket.soTimeout = 10_000
                val line = socket.getInputStream().bufferedReader().readLine().orEmpty()
                // "GET /oauth/callback?code=…&state=… HTTP/1.1"
                val target = line.split(' ').getOrNull(1).orEmpty()
                val ours = target.startsWith("/oauth/callback")
                val page = if (ours) "<!doctype html><meta charset=utf-8><title>Stellar</title>" +
                    "<body style=\"background:#000;color:#fff;font-family:sans-serif;display:flex;align-items:center;justify-content:center;height:100vh;margin:0\">" +
                    "<p>You can go back to Stellar now.</p><script>setTimeout(()=>window.close(),800)</script>"
                else "Not found"
                val bytes = page.toByteArray()
                socket.getOutputStream().apply {
                    write(("HTTP/1.1 ${if (ours) "200 OK" else "404 Not Found"}\r\nContent-Type: text/html; charset=utf-8\r\n" +
                        "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray())
                    write(bytes); flush()
                }
                if (ours) {
                    val url = "http://127.0.0.1:${s.localPort}$target"
                    // (Into the app on its own thread, like the other platforms' redirects.)
                    javax.swing.SwingUtilities.invokeLater { OAuthCallbacks.deliver(url) }
                }
            }
            runCatching { socket.close() }
        }
    }

    actual fun open(url: String) {
        com.mediaviewer.ui.compat.DesktopLinks.open(url)
    }
}
