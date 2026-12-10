package com.adham.iptv.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.PopupMenu
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackParameters
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TrackSelectionDialogBuilder
import com.adham.iptv.R
import com.adham.iptv.data.PlaybackTracker
import com.adham.iptv.databinding.ActivityPlayerBinding
import com.adham.iptv.downloads.Downloads
import android.media.AudioManager
import kotlin.math.roundToInt

class PlayerActivity : AppCompatActivity() {
    companion object {
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_URLS = "urls"
        private const val EXTRA_LOCAL = "local"
        private const val EXTRA_MEDIA_KEY = "mediaKey"
        private const val EXTRA_IMAGE = "image"
        private const val EXTRA_RESUMABLE = "resumable"

        fun startRemote(
            context: Context,
            title: String,
            urls: List<String>,
            mediaKey: String = urls.firstOrNull().orEmpty(),
            image: String = "",
            resumable: Boolean = false
        ) {
            val intent = Intent(context, PlayerActivity::class.java)
            intent.putExtra(EXTRA_TITLE, title)
            intent.putStringArrayListExtra(EXTRA_URLS, ArrayList(urls))
            intent.putExtra(EXTRA_MEDIA_KEY, mediaKey)
            intent.putExtra(EXTRA_IMAGE, image)
            intent.putExtra(EXTRA_RESUMABLE, resumable)
            context.startActivity(intent)
        }

        fun startLocal(
            context: Context,
            title: String,
            path: String,
            image: String = "",
            mediaKey: String = path
        ) {
            val intent = Intent(context, PlayerActivity::class.java)
            intent.putExtra(EXTRA_TITLE, title)
            intent.putExtra(EXTRA_LOCAL, path)
            intent.putExtra(EXTRA_MEDIA_KEY, mediaKey)
            intent.putExtra(EXTRA_IMAGE, image)
            intent.putExtra(EXTRA_RESUMABLE, true)
            context.startActivity(intent)
        }
    }

    private lateinit var binding: ActivityPlayerBinding
    private var player: ExoPlayer? = null
    private lateinit var mediaSourceFactory: DefaultMediaSourceFactory
    private var urls: List<String> = emptyList()
    private var index = 0
    private var localPath: String? = null
    private var trackingKey = ""
    private var imageUrl = ""
    private var trackingEnabled = false
    private var resumePosition = 0L
    private var resumeApplied = false
    private lateinit var gestureDetector: GestureDetector
    private var controllerVisible = true
    private var gestureStartY = 0f
    private var gestureStartVolume = 0
    private var gestureStartBrightness = 0.5f
    private var gestureControlsVolume = true
    private var gestureLastPercent = -1
    private val audioManager: AudioManager by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
    private val hideGestureFeedback = Runnable { binding.gestureFeedback.isVisible = false }

    private fun currentBrightness(): Float {
        val configured = window.attributes.screenBrightness
        if (configured >= 0f) return configured
        val system = Settings.System.getInt(
            contentResolver,
            Settings.System.SCREEN_BRIGHTNESS,
            128
        )
        return (system / 255f).coerceIn(0.1f, 1f)
    }

    private fun mediaKey(): String = trackingKey.ifBlank { localPath ?: urls.getOrNull(index).orEmpty() }

    private fun showGestureFeedback(icon: Int, text: String, progress: Int? = null) {
        binding.gestureIcon.setImageResource(icon)
        binding.gestureText.text = text
        binding.gestureProgress.isVisible = progress != null
        if (progress != null) binding.gestureProgress.progress = progress
        binding.gestureFeedback.isVisible = true
        binding.gestureFeedback.removeCallbacks(hideGestureFeedback)
        binding.gestureFeedback.postDelayed(hideGestureFeedback, 700)
    }

    private fun saveProgress() {
        if (!trackingEnabled) return
        val current = player ?: return
        PlaybackTracker.savePosition(
            this,
            mediaKey(),
            current.currentPosition,
            current.duration,
            title = intent.getStringExtra(EXTRA_TITLE).orEmpty(),
            image = imageUrl,
            path = localPath,
            url = urls.getOrNull(index)
        )
    }

    private val savePositionRunnable: Runnable = Runnable {
        saveProgress()
        if (trackingEnabled) binding.root.postDelayed(savePositionRunnable, 4000)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.titleText.text = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        urls = intent.getStringArrayListExtra(EXTRA_URLS) ?: emptyList()
        localPath = intent.getStringExtra(EXTRA_LOCAL)
        trackingKey = intent.getStringExtra(EXTRA_MEDIA_KEY).orEmpty()
        imageUrl = intent.getStringExtra(EXTRA_IMAGE).orEmpty()
        trackingEnabled = intent.getBooleanExtra(EXTRA_RESUMABLE, false) &&
            (localPath != null || urls.isNotEmpty())
        resumePosition = if (trackingEnabled) {
            PlaybackTracker.getPosition(this, mediaKey()).takeIf { it > 0 }
                ?: localPath?.let { PlaybackTracker.getPosition(this, it) }
                ?: urls.firstOrNull()?.let { PlaybackTracker.getPosition(this, it) }
                ?: 0L
        } else {
            0L
        }

        binding.backBtn?.setOnClickListener { finish() }
        binding.topBar.setOnClickListener { binding.playerView.showController() }

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        // Player view config
        binding.playerView.controllerShowTimeoutMs = 3000
        binding.playerView.setControllerVisibilityListener(
            object : PlayerView.ControllerVisibilityListener {
                override fun onVisibilityChanged(visibility: Int) {
                    controllerVisible = visibility == View.VISIBLE
                    binding.gestureOverlay.isVisible = !controllerVisible
                    if (visibility == View.VISIBLE) {
                        binding.topBar.visibility = View.VISIBLE
                        binding.topBar.animate().alpha(1f).setDuration(150).start()
                    } else {
                        binding.topBar.animate().alpha(0f).setDuration(150)
                            .withEndAction { binding.topBar.visibility = View.GONE }.start()
                        hideSystemBars()
                    }
                }
            }
        )

        // Gesture handling
        gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                gestureStartY = e.y
                gestureStartVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                gestureStartBrightness = currentBrightness()
                gestureControlsVolume = e.x > binding.gestureOverlay.width / 2
                gestureLastPercent = -1
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (controllerVisible) {
                    binding.playerView.hideController()
                } else {
                    binding.playerView.showController()
                }
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                player?.let { it.seekTo(it.currentPosition + 10_000L) }
                showGestureFeedback(android.R.drawable.ic_media_ff, "+10 ثوانٍ")
                return true
            }

            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
                if (e1 == null) return false
                val height = binding.gestureOverlay.height
                    .takeIf { it > 0 }
                    ?: resources.displayMetrics.heightPixels
                val fraction = (gestureStartY - e2.y) / (height * 0.6f)
                if (gestureControlsVolume) {
                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    val target = (gestureStartVolume + fraction * maxVol)
                        .roundToInt()
                        .coerceIn(0, maxVol)
                    if (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) != target) {
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                    }
                    val percent = if (maxVol > 0) target * 100 / maxVol else 0
                    if (percent != gestureLastPercent) {
                        gestureLastPercent = percent
                        showGestureFeedback(R.drawable.ic_volume_up, "الصوت $percent%", percent)
                    }
                } else {
                    val minBrightness = 0.1f
                    val target = (gestureStartBrightness + fraction * (1f - minBrightness))
                        .coerceIn(minBrightness, 1f)
                    val percent = (target * 100).roundToInt()
                    if (percent != gestureLastPercent) {
                        gestureLastPercent = percent
                        window.attributes = window.attributes.apply {
                            screenBrightness = target
                        }
                        showGestureFeedback(R.drawable.ic_brightness, "الإضاءة $percent%", percent)
                    }
                }
                return true
            }
        })
        binding.gestureOverlay.isVisible = false
        binding.gestureOverlay.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            true
        }

        // Track selector button
        binding.trackBtn.setOnClickListener {
            player?.let {
                TrackSelectionDialogBuilder(this, "اختيار مسار", it, C.TRACK_TYPE_AUDIO).build().show()
            }
        }

        // Options button
        binding.optionsBtn.setOnClickListener { view ->
            val popup = PopupMenu(this, view)
            if (trackingEnabled) {
                popup.menu.add("تشغيل من البداية").setOnMenuItemClickListener {
                    PlaybackTracker.clearPosition(this, mediaKey())
                    player?.seekTo(0)
                    true
                }
            }
            popup.menu.add("مقاس الشاشة – Fit").setOnMenuItemClickListener {
                binding.playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT; true }
            popup.menu.add("مقاس الشاشة – Fill").setOnMenuItemClickListener {
                binding.playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL; true }
            popup.menu.add("مقاس الشاشة – Zoom").setOnMenuItemClickListener {
                binding.playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM; true }
            popup.menu.add("سرعة 0.5x").setOnMenuItemClickListener {
                player?.setPlaybackParameters(PlaybackParameters(0.5f)); true }
            popup.menu.add("سرعة 1x").setOnMenuItemClickListener {
                player?.setPlaybackParameters(PlaybackParameters(1f)); true }
            popup.menu.add("سرعة 1.5x").setOnMenuItemClickListener {
                player?.setPlaybackParameters(PlaybackParameters(1.5f)); true }
            popup.menu.add("سرعة 2x").setOnMenuItemClickListener {
                player?.setPlaybackParameters(PlaybackParameters(2f)); true }
            popup.show()
        }

        // Initialize ExoPlayer
        val dataSourceFactory = DefaultDataSource.Factory(this, DefaultHttpDataSource.Factory())
        mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
        player = ExoPlayer.Builder(this).build().also { exoPlayer ->
            exoPlayer.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (!trackingEnabled) return
                    if (state == Player.STATE_READY && !resumeApplied) {
                        resumeApplied = true
                        val duration = exoPlayer.duration
                        if (resumePosition > 0 && (duration <= 0 || resumePosition < duration - 15_000)) {
                            exoPlayer.seekTo(resumePosition)
                            Toast.makeText(
                                this@PlayerActivity,
                                "تم الاستئناف من ${PlaybackTracker.formatTime(resumePosition)}",
                                Toast.LENGTH_SHORT
                            ).show()
                        } else if (resumePosition > 0) {
                            PlaybackTracker.clearPosition(this@PlayerActivity, mediaKey())
                        }
                    }
                    if (state == Player.STATE_ENDED) {
                        PlaybackTracker.clearPosition(this@PlayerActivity, mediaKey())
                    }
                }
            })
        }
        binding.playerView.player = player

        val uri = when {
            localPath != null -> Downloads.toUri(localPath!!)
            urls.isNotEmpty() -> Uri.parse(urls[index])
            else -> null
        }
        uri?.let { player?.setMediaItem(MediaItem.fromUri(it)) }
        player?.prepare()
        player?.play()
    }

    private fun hideSystemBars() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    override fun onStart() {
        super.onStart()
        binding.root.removeCallbacks(savePositionRunnable)
        binding.root.post(savePositionRunnable)
    }

    override fun onStop() {
        saveProgress()
        binding.root.removeCallbacks(savePositionRunnable)
        super.onStop()
    }

    override fun onDestroy() {
        binding.root.removeCallbacks(savePositionRunnable)
        binding.gestureFeedback.removeCallbacks(hideGestureFeedback)
        saveProgress()
        player?.release()
        player = null
        super.onDestroy()
    }
}
