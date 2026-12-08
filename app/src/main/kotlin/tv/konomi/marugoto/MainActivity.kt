package tv.konomi.marugoto

import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.tv.material3.MaterialTheme

@OptIn(markerClass = [UnstableApi::class])
class MainActivity : ComponentActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private val hideOverlays = Runnable {
        if (!pinned && ready && !settingsOpen) overlaysVisible = false
    }
    private val reconnect = Runnable { startPlayback(recovering = true) }
    private val resetReconnects = Runnable { reconnects = 0 }

    private lateinit var preferences: SharedPreferences
    private var connection by mutableStateOf<Connection?>(null)
    private var playback: MosaicPlayback? = null
    private var player by mutableStateOf<Player?>(null)
    private var stations by mutableStateOf<List<MosaicPlayback.Station?>>(emptyList())
    private var selectedTile by mutableIntStateOf(-1)
    private var status by mutableStateOf<PlaybackStatus?>(null)
    private var pinned by mutableStateOf(true)
    private var zoomMode by mutableStateOf(ZoomMode.OFF)
    private var surfaceReset = SurfaceReset.RELOAD
    // Set when zooming was turned on; applied once the new TextureView reports its size.
    private var pendingSurfaceReset: SurfaceReset? = null
    private var overlaysVisible by mutableStateOf(true)
    private var settingsOpen by mutableStateOf(false)
    private var active by mutableStateOf(false)
    private var ready = false
    private var reconnects = 0
    private var suppressedKey = KeyEvent.KEYCODE_UNKNOWN
    private val playbackListener = object : MosaicPlayback.Listener {
        override fun onStationsChanged(stations: List<MosaicPlayback.Station?>, selectedTile: Int) {
            this@MainActivity.stations = stations
            this@MainActivity.selectedTile = selectedTile
        }

        override fun onPlaybackStateChanged(state: Int) = handlePlaybackState(state)

        override fun onPlaybackError(error: PlaybackException) = handlePlaybackError(error)

        override fun onSurfaceSizeChanged(width: Int, height: Int) {
            if (width <= 0 || height <= 0) return
            val method = pendingSurfaceReset ?: return
            pendingSurfaceReset = null
            val current = playback ?: return
            Log.i(TAG, "Redrawing the video by ${method.key} on a ${width}x$height surface")
            when (method) {
                SurfaceReset.TRACK -> current.resetVideoTrack()
                SurfaceReset.SEEK -> current.resetBySeek()
                SurfaceReset.RELOAD, SurfaceReset.NONE -> Unit
            }
            Toast.makeText(
                this@MainActivity, getString(R.string.surface_reset_done, getString(method.label)), Toast.LENGTH_SHORT,
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        preferences = getSharedPreferences("viewer", MODE_PRIVATE)
        val ip = preferences.getString("ip", null)
        if (ip != null) {
            val quality = if (preferences.getString("quality", null) == "720p") {
                Connection.Quality.HD
            } else {
                Connection.Quality.FULL_HD
            }
            connection = Connection(ip, preferences.getInt("port", Connection.DEFAULT_PORT), quality)
        }
        pinned = preferences.getBoolean("pinned", true)
        // "zoom" was an on/off switch for the selection zoom before the focus mode was added.
        zoomMode = ZoomMode.fromKey(preferences.getString("zoomMode", null))
            ?: if (preferences.getBoolean("zoom", false)) ZoomMode.SELECTION else ZoomMode.OFF
        surfaceReset = SurfaceReset.fromKey(preferences.getString("surfaceReset", null))
        settingsOpen = connection == null || savedInstanceState?.getBoolean("settingsOpen") == true
        setContent {
            MaterialTheme(colorScheme = ViewerColors) {
                val origin = connection?.origin()
                val guide by rememberProgramGuide(origin, active && !settingsOpen)
                if (settingsOpen) {
                    BackHandler(enabled = connection != null, onBack = ::closeSettings)
                    SettingsScreen(connection, zoomMode, surfaceReset, ::saveSettings, ::closeSettings)
                } else {
                    MosaicScreen(
                        player = player,
                        quality = connection?.quality() ?: Connection.Quality.FULL_HD,
                        origin = origin,
                        guide = guide,
                        stations = stations,
                        preferredStation = playback?.preferredStation(),
                        selectedTile = selectedTile,
                        overlaysVisible = overlaysVisible,
                        pinned = pinned,
                        zoomMode = zoomMode,
                        status = status,
                        onSelect = ::selectStation,
                        onSettings = ::openSettings,
                        onPin = ::togglePin,
                        onRetry = ::retryPlayback,
                        onKey = ::handleViewerKey,
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("settingsOpen", settingsOpen)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        active = true
        if (connection != null && !settingsOpen) retryPlayback()
    }

    override fun onStop() {
        active = false
        releasePlayback()
        handler.removeCallbacks(hideOverlays)
        super.onStop()
    }

    private fun openSettings() {
        settingsOpen = true
        suppressedKey = KeyEvent.KEYCODE_UNKNOWN
        revealOverlays()
    }

    private fun closeSettings() {
        settingsOpen = false
        revealOverlays()
        if (playback == null) retryPlayback()
    }

    private fun saveSettings(updated: Connection, zoom: ZoomMode, reset: SurfaceReset) {
        val changed = updated != connection
        // Turning zooming on or off swaps the video between a SurfaceView and a TextureView. Swapping the
        // surface under a running decoder leaves the picture broken until the next key frame, so the
        // stream is loaded again from scratch instead.
        val surfaceChanged = (zoom == ZoomMode.OFF) != (zoomMode == ZoomMode.OFF)
        // Only moving onto the TextureView broke the picture, so the lighter methods under test run then.
        val toTexture = zoomMode == ZoomMode.OFF && zoom != ZoomMode.OFF
        connection = updated
        zoomMode = zoom
        surfaceReset = reset
        pendingSurfaceReset = reset.takeIf { toTexture && it != SurfaceReset.RELOAD }
        preferences.edit {
            putString("ip", updated.ip())
            putInt("port", updated.port())
            putString("quality", updated.quality().label)
            putString("zoomMode", zoom.key)
            putString("surfaceReset", reset.key)
            remove("zoom")
        }
        settingsOpen = false
        val reload = surfaceChanged && reset == SurfaceReset.RELOAD
        if (changed || reload || !ready || playback == null) retryPlayback()
        else revealOverlays()
    }

    private fun selectStation(station: MosaicPlayback.Station) {
        val current = playback ?: return
        val origin = connection?.origin() ?: return
        // Pressing Enter on the station being heard deselects it and leaves every station silent.
        val deselect = selectedTile >= 0 && stations.getOrNull(selectedTile) == station
        preferences.edit {
            putString("station:$origin", station.name())
            putBoolean("muted:$origin", deselect)
        }
        if (deselect) current.deselect() else current.select(station)
        revealOverlays()
    }

    private fun togglePin() {
        pinned = !pinned
        preferences.edit { putBoolean("pinned", pinned) }
        revealOverlays()
    }

    private fun retryPlayback() {
        reconnects = 0
        startPlayback(recovering = false)
    }

    private fun startPlayback(recovering: Boolean) {
        val current = connection ?: return
        if (!active) return
        releasePlayback()
        pendingSurfaceReset = null
        ready = false
        stations = emptyList()
        selectedTile = -1
        status = PlaybackStatus(if (recovering) R.string.reconnecting else R.string.connecting)
        revealOverlays()
        val newPlayback = MosaicPlayback(
            this, current, preferences.getString("station:${current.origin()}", null),
            preferences.getBoolean("muted:${current.origin()}", false), playbackListener,
        )
        playback = newPlayback
        player = newPlayback.player()
        newPlayback.start()
    }

    private fun releasePlayback() {
        handler.removeCallbacks(reconnect)
        handler.removeCallbacks(resetReconnects)
        player = null
        playback?.release()
        playback = null
        ready = false
    }

    private fun handlePlaybackState(state: Int) {
        when (state) {
            Player.STATE_READY -> {
                val wasReady = ready
                ready = true
                status = null
                handler.removeCallbacks(resetReconnects)
                handler.postDelayed(resetReconnects, 30_000)
                if (!wasReady) revealOverlays()
            }
            Player.STATE_ENDED -> scheduleReconnect(R.string.playback_failed, recoverable = true)
        }
    }

    private fun handlePlaybackError(error: PlaybackException) {
        Log.w(TAG, "Mosaic HLS playback failed", error)
        var message = R.string.playback_failed
        var recoverable = when (error.errorCode) {
            PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> true
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> {
                message = R.string.network_failed
                true
            }
            else -> false
        }
        val response = generateSequence(error.cause) { it.cause }
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()
        if (response != null) {
            when {
                response.responseCode == 404 -> {
                    recoverable = response.dataSpec.uri.lastPathSegment != "master.m3u8"
                    if (!recoverable) message = R.string.hls_missing
                }
                response.responseCode >= 500 -> {
                    recoverable = true
                    message = R.string.hls_unavailable
                }
            }
        }
        scheduleReconnect(message, recoverable)
    }

    private fun scheduleReconnect(errorMessage: Int, recoverable: Boolean) {
        ready = false
        handler.removeCallbacks(resetReconnects)
        handler.removeCallbacks(reconnect)
        revealOverlays()
        if (recoverable && reconnects < 3) {
            status = PlaybackStatus(R.string.reconnecting)
            handler.postDelayed(reconnect, 1_500L shl reconnects++)
        } else {
            status = PlaybackStatus(errorMessage, failed = true)
        }
    }

    private fun revealOverlays() {
        overlaysVisible = true
        handler.removeCallbacks(hideOverlays)
        if (!pinned && ready && !settingsOpen) handler.postDelayed(hideOverlays, OverlayTimeoutMs)
    }

    private fun handleViewerKey(event: KeyEvent): Boolean {
        val key = event.keyCode
        if (event.action == KeyEvent.ACTION_UP && key == suppressedKey) {
            suppressedKey = KeyEvent.KEYCODE_UNKNOWN
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && isViewerKey(key)) {
            if (!overlaysVisible) {
                suppressedKey = key
                revealOverlays()
                return true
            }
            if (key == suppressedKey) return true
            revealOverlays()
        }
        return false
    }

    private companion object {
        const val TAG = "MarugotoViewer"
    }
}

internal data class PlaybackStatus(val message: Int, val failed: Boolean = false)
