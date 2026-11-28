@file:OptIn(ExperimentalForeignApi::class, ExperimentalComposeUiApi::class, BetaInteropApi::class)

package com.edith.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitView
import androidx.compose.ui.viewinterop.UIKitViewController
import com.edith.app.blink.hls.HlsLiveSession
import com.edith.app.blink.hls.LocalHlsServer
import com.edith.app.home.StreamLiveFeed
import com.edith.app.home.ui.LiveUi
import com.edith.app.ring.PeerLiveFeed
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.AVFoundation.AVPlayerItemErrorLogEvent
import platform.AVFoundation.errorLog
import platform.AVFoundation.presentationSize
import kotlinx.coroutines.delay
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.setActive
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.currentItem
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVKit.AVPlayerViewController
import platform.Foundation.NSURL

/**
 * The live view's dialog on the iPhone (K4.17): the camera's picture while it runs, or why there is none. Closing it stops the stream, so the camera and the
 * radio are not left running. Only Blink's stream feeds exist on the iPhone; Ring's live view needs WebRTC, which is not here.
 */
@Composable
fun IosLiveDialog(live: LiveUi, onClose: () -> Unit) {
    val feed = live.feed
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("${live.name} — live", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                when {
                    live.error != null -> Text(live.error!!)
                    live.endedBecause != null -> Text(live.endedBecause!!)
                    feed == null -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    feed is StreamLiveFeed -> IosLivePlayer(feed)
                    feed is PeerLiveFeed -> IosRtcPlayer(feed)
                    else -> Text("Live view for this camera isn't available on this phone yet.")
                }
                Text(
                    "Battery cameras limit how long a live view lasts.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

/** A camera's live picture inside a card (the Today tab's Cameras card, K8.2): no controls, no sound, no diagnostics; the dialog above is where those are. */
@Composable
fun IosLiveTile(live: LiveUi) {
    when (val feed = live.feed) {
        is StreamLiveFeed -> IosLivePlayer(feed, tile = true)
        is PeerLiveFeed -> IosRtcPlayer(feed, tile = true)
        else -> {}
    }
}

/**
 * Plays a [StreamLiveFeed] with Apple's player, as HLS made from the feed's transport stream and served from this phone's own loopback address (K4.17).
 * Under the picture it shows what the camera sent and what the player asked for and said, because this has not run on a phone before: when the picture
 * does not come, those lines say which part failed. Written without a Mac to try it on: CI compiles it; the owner's phone is the first real run.
 */
@Composable
private fun IosLivePlayer(feed: StreamLiveFeed, tile: Boolean = false) {
    // One audio stream goes to the player (Blink's indoor cameras send two, and the player never started on them); when the picture still has not started after
    // 15 s the view restarts with the picture alone, so at worst there is no sound.
    var audio by remember(feed) { mutableStateOf(if (tile) com.edith.app.blink.hls.AudioKeep.None else com.edith.app.blink.hls.AudioKeep.One) }   // a tile has no sound: the picture alone
    var stuck by remember(feed) { mutableStateOf(false) }
    val session = remember(feed, audio) { HlsLiveSession(feed, audio) }
    val server = remember(session) { LocalHlsServer(session) }
    val started = remember(server) { server.start() }
    var report by remember { mutableStateOf("") }
    if (!started) {
        Text("Edith couldn't start the player's local connection on this phone.")
        DisposableEffect(session) { onDispose { session.close() } }
        return
    }
    val player = remember(server) {
        val asset = AVURLAsset.URLAssetWithURL(NSURL.URLWithString("http://127.0.0.1:${server.port}/live.m3u8")!!, null)
        AVPlayer(playerItem = AVPlayerItem(asset = asset))
    }
    DisposableEffect(player) {
        // A tile on the Today tab has no sound and leaves the phone's audio session alone.
        val sound = if (tile) null else AVAudioSession.sharedInstance().also { it.setCategory(AVAudioSessionCategoryPlayback, null); it.setActive(true, null) }
        player.play()
        onDispose {
            player.pause()
            player.replaceCurrentItemWithPlayerItem(null)
            server.stop()
            session.close()
            sound?.setActive(false, null)
        }
    }
    LaunchedEffect(player) {
        val begun = kotlin.time.TimeSource.Monotonic.markNow()
        while (true) {
            val item = player.currentItem
            val error = item?.error
            val line = when {
                error != null -> "Player: ${error.localizedDescription} (${error.domain} ${error.code})"
                item?.status == AVPlayerItemStatusReadyToPlay -> "Player: ready"
                else -> "Player: waiting"
            }
            // The status line was built but never shown (the report printed the player object instead). Now it is, with the picture size and what the player itself logged.
            val size = item?.presentationSize?.useContents { "${width.toInt()}x${height.toInt()}" } ?: "?"
            val logged = (item?.errorLog()?.events?.lastOrNull() as? AVPlayerItemErrorLogEvent)?.let { "\nPlayer log: ${it.errorComment ?: "-"} (${it.errorDomain} ${it.errorStatusCode})" }.orEmpty()
            stuck = size == "0x0" && begun.elapsedNow().inWholeSeconds >= 15
            if (audio == com.edith.app.blink.hls.AudioKeep.One && size == "0x0" && begun.elapsedNow().inWholeSeconds >= 15) audio = com.edith.app.blink.hls.AudioKeep.None
            val note = if (audio == com.edith.app.blink.hls.AudioKeep.None) "\nNo sound: the picture did not start with it." else ""
            report = "${session.status()}\n$line, picture $size$logged$note\nAsked for: ${server.requests().ifEmpty { "nothing yet" }}"
            delay(500)
        }
    }
    if (tile) {
        Box(Modifier.fillMaxSize()) {
            UIKitViewController(
                factory = { AVPlayerViewController().also { it.player = player; it.showsPlaybackControls = false } },
                modifier = Modifier.fillMaxSize(),
            )
            if (stuck) Text("No picture yet. Open the Home tab's live view for details.", color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.align(Alignment.Center).padding(8.dp))
        }
        return
    }
    UIKitViewController(
        factory = { AVPlayerViewController().also { it.player = player } },
        modifier = Modifier.fillMaxWidth().height(220.dp),
    )
    Text(report, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
}

/**
 * Ring's live picture (K4.18): the WebRTC view Swift made for this call. Only Ring has this kind of feed; ending the dialog ends the call through the feed.
 * Under the picture: the connection's own words (state, candidates, Ring's answer, the picture's size), because this has not run on a phone before: when no picture comes, they say which step stopped.
 */
@Composable
private fun IosRtcPlayer(feed: PeerLiveFeed, tile: Boolean = false) {
    val bridged = feed.peer as? BridgedRingPeer
    if (bridged == null) {
        Text("Live view for this camera isn't available on this phone yet.")
        return
    }
    var report by remember { mutableStateOf("") }
    LaunchedEffect(bridged) {
        while (true) {
            report = listOfNotNull(bridged.status().ifEmpty { null }, feed.peer.lost.value?.let { "Lost: $it" }).joinToString("\n")
            delay(500)
        }
    }
    if (tile) {
        UIKitView(factory = { bridged.swift.makeVideoView() }, modifier = Modifier.fillMaxSize())
        return
    }
    UIKitView(
        factory = { bridged.swift.makeVideoView() },
        modifier = Modifier.fillMaxWidth().height(220.dp),
    )
    if (report.isNotEmpty()) Text(report, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
}
