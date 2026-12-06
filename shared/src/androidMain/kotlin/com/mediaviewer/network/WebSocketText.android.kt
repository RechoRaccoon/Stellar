package com.mediaviewer.network

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener

private val socketClient by lazy { OkHttpClient.Builder().build() }

actual fun webSocketTexts(url: String): Flow<String> = callbackFlow {
    val socket = socketClient.newWebSocket(
        Request.Builder().url(url).header("User-Agent", "Stellar/1.0").build(),
        object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) { trySend(text) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: okhttp3.Response?) { close(t) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { close() }
        }
    )
    awaitClose { socket.cancel() }
}.buffer(Channel.UNLIMITED)
