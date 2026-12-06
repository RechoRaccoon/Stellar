package com.mediaviewer.network

import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow

actual fun webSocketTexts(url: String): Flow<String> = channelFlow {
    val client = HttpClient(Darwin) { install(WebSockets) }
    try {
        client.webSocket(url) {
            for (frame in incoming) {
                if (frame is Frame.Text) this@channelFlow.send(frame.readText())
            }
        }
    } finally {
        client.close()
    }
}.buffer(Channel.UNLIMITED)
