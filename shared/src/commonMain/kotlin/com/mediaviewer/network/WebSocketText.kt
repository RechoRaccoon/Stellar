package com.mediaviewer.network

import kotlinx.coroutines.flow.Flow

/** The text messages of a WebSocket at [url], as they arrive. Collecting
 *  opens the socket; cancelling the collection closes it. Used to read
 *  Jetstream (the AT Protocol's network-wide stream of record changes). */
expect fun webSocketTexts(url: String): Flow<String>
