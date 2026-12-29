package com.lighttube.app.player

import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import com.lighttube.app.ui.actionButton
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import com.google.common.util.concurrent.ListenableFuture

@OptIn(UnstableApi::class)
class VideoPlaybackActivity : AppCompatActivity() {
    private lateinit var playerView: PlayerView
    private lateinit var retry: Button
    private lateinit var pip: Button
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var playlistIndex = -1
    private var pendingUri: Uri? = null
    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            pip.isEnabled = isPlaying
        }

        override fun onPlayerError(error: PlaybackException) {
            retry.visibility = android.view.View.VISIBLE
            Toast.makeText(this@VideoPlaybackActivity, "Could not play this media.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        playlistIndex = savedInstanceState?.getInt("playlistIndex", -1) ?: intent.getIntExtra("playlistIndex", -1)
        pendingUri = if (savedInstanceState == null) intent.data
            else savedInstanceState.getString("pendingMedia")?.let(Uri::parse)
        playerView = PlayerView(this).apply { setShowSubtitleButton(true) }
        title = "Media player"
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            pip = actionButton("Picture in picture") { enterPip() }
            pip.isEnabled = false
            if (!canUsePip()) pip.visibility = android.view.View.GONE
            retry = actionButton("Retry playback") {
                controller?.let { active ->
                    it.visibility = android.view.View.GONE
                    active.prepare()
                    active.play()
                }
            }
            retry.visibility = android.view.View.GONE
            addView(playerView, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, windowInsets ->
            val bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            windowInsets
        }
        setContentView(root)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("playlistIndex", playlistIndex)
        outState.putString("pendingMedia", pendingUri?.toString())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        playlistIndex = intent.getIntExtra("playlistIndex", -1)
        pendingUri = intent.data
        controller?.let(::openPendingMedia)
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, PlayerService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            if (controllerFuture !== future) return@addListener
            val active = runCatching { future.get() }.getOrNull()
            if (active != null) {
                controller = active
                active.addListener(listener)
                retry.visibility = if (active.playerError == null) android.view.View.GONE else android.view.View.VISIBLE
                pip.isEnabled = active.isPlaying
                playerView.player = active
                if (playlistIndex < 0 && pendingUri == null && active.mediaItemCount == 0) {
                    Toast.makeText(this, "Start playback from the playlist.", Toast.LENGTH_SHORT).show()
                    finish()
                } else openPendingMedia(active)
            } else Toast.makeText(this, "Could not start the player.", Toast.LENGTH_LONG).show()
        }, androidx.core.content.ContextCompat.getMainExecutor(this))
    }

    private fun openPendingMedia(active: MediaController) {
        if (playlistIndex >= 0) {
            val start = playlistIndex
            playlistIndex = -1
            val items = Playlist(this).tracks().map { track ->
                MediaItem.Builder().setUri(track.uri).setMediaId(track.uri.toString())
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).build())
                    .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(track.uri).build())
                    .build()
            }
            if (start !in items.indices) return
            retry.visibility = android.view.View.GONE
            active.setMediaItems(items, start, 0L)
            active.prepare()
            active.play()
            return
        }
        val uri = pendingUri ?: return
        pendingUri = null
        retry.visibility = android.view.View.GONE
        val item = MediaItem.Builder()
            .setUri(uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .build()
        active.setMediaItem(item)
        active.prepare()
        active.play()
    }

    private fun canUsePip(): Boolean = Build.VERSION.SDK_INT >= 26 &&
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private fun enterPip() {
        if (Build.VERSION.SDK_INT >= 26 && canUsePip() && controller?.isPlaying == true) {
            val entered = runCatching {
                enterPictureInPictureMode(PictureInPictureParams.Builder().build())
            }.getOrDefault(false)
            if (!entered) Toast.makeText(this, "Picture in picture is unavailable.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pip.visibility = if (isInPictureInPictureMode || !canUsePip()) android.view.View.GONE else android.view.View.VISIBLE
        playerView.useController = !isInPictureInPictureMode
    }

    override fun onStop() {
        playerView.player = null
        controller?.removeListener(listener)
        controller = null
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        super.onStop()
    }

    companion object {
        fun playPlaylist(context: Context, index: Int) {
            context.startActivity(Intent(context, VideoPlaybackActivity::class.java).putExtra("playlistIndex", index))
        }

        fun open(context: Context, uri: Uri) {
            val intent = Intent(context, VideoPlaybackActivity::class.java).setData(uri)
            if (uri.scheme == "content") intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(intent)
        }
    }
}
