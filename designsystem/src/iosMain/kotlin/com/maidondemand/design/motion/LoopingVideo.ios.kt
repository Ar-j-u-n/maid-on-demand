package com.maidondemand.design.motion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitViewController
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerLooper
import platform.AVFoundation.AVQueuePlayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.muted
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVKit.AVPlayerViewController
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.UIKit.UIColor

@Composable
actual fun rememberVideoAvailable(uri: String?): Boolean = remember(uri) {
    val path = uri?.let { NSURL.URLWithString(it)?.path }
    path != null && NSFileManager.defaultManager.fileExistsAtPath(path)
}

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun LoopingVideo(uri: String, modifier: Modifier) {
    // AVPlayerLooper keeps the queue player refilled with the same item; both must stay alive.
    val playback = remember(uri) {
        val player = AVQueuePlayer()
        player.muted = true
        val looper = AVPlayerLooper.playerLooperWithPlayer(player, AVPlayerItem(uRL = NSURL.URLWithString(uri)!!))
        player to looper
    }
    DisposableEffect(playback) {
        playback.first.play()
        onDispose { playback.first.pause() }
    }
    UIKitViewController(
        factory = {
            AVPlayerViewController().apply {
                player = playback.first
                showsPlaybackControls = false
                videoGravity = AVLayerVideoGravityResizeAspectFill
                view.backgroundColor = UIColor.clearColor
            }
        },
        modifier = modifier,
    )
}
