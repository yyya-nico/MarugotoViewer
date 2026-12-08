package tv.konomi.marugoto

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_SURFACE_VIEW
import androidx.tv.material3.Button
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import org.json.JSONException
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt

private val TilePanel = Color(0xD916181C)
private val ProgramPanel = Color(0xAA101114)
private val FocusColor = Color(0xFFE0EDFF)
private val ControlSize = 40.dp
private val ControlGap = 6.dp
private val ControlInset = 4.dp
private val ControlRowWidth = ControlSize * 2 + ControlGap + ControlInset * 2
private const val PlaybackGridSize = MosaicPlayback.TILE_COUNT
private const val SettingsTarget = PlaybackGridSize
private const val PinTarget = PlaybackGridSize + 1
private const val ProgramDetailsTimeoutMs = 4_000L
/** How long overlays stay after the last key press when they hide by themselves. */
internal const val OverlayTimeoutMs = 5_000L

@Composable
internal fun rememberProgramGuide(origin: String?, viewing: Boolean): State<Map<String, GuideChannel>> {
    val channels = remember(origin) { mutableStateOf<Map<String, GuideChannel>>(emptyMap()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, origin, viewing) {
        if (origin == null || !viewing) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val start = SystemClock.elapsedRealtime()
                try {
                    channels.value = runInterruptible(Dispatchers.IO) { ProgramGuide.fetch(origin) }
                } catch (error: IOException) {
                    Log.w("ProgramGuide", "Could not refresh the channel guide", error)
                } catch (error: JSONException) {
                    Log.w("ProgramGuide", "Could not read the channel guide", error)
                }
                delay((ProgramGuide.REFRESH_INTERVAL_MS - (SystemClock.elapsedRealtime() - start))
                    .coerceAtLeast(1_000L))
            }
        }
    }
    return channels
}

@Composable
private fun rememberGuideTime(channels: List<GuideChannel?>): State<Instant> =
    produceState(Instant.now(), channels) {
        while (true) {
            val now = Instant.now()
            value = now
            val next = channels.mapNotNull { it?.nextChangeAfter(now) }.minOrNull()
            val millis = next?.let { Duration.between(now, it).toMillis() }
            delay(millis?.coerceIn(1L, ProgramGuide.REFRESH_INTERVAL_MS)
                ?: ProgramGuide.REFRESH_INTERVAL_MS)
        }
    }

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun MosaicScreen(
    player: Player?,
    quality: Connection.Quality,
    origin: String?,
    guide: Map<String, GuideChannel>,
    stations: List<MosaicPlayback.Station?>,
    preferredStation: String?,
    selectedTile: Int,
    overlaysVisible: Boolean,
    pinned: Boolean,
    zoomMode: ZoomMode,
    status: PlaybackStatus?,
    onSelect: (MosaicPlayback.Station) -> Unit,
    onSettings: () -> Unit,
    onPin: () -> Unit,
    onRetry: () -> Unit,
    onKey: (KeyEvent) -> Boolean,
) {
    val focusTargets = remember { List(PlaybackGridSize + 2) { FocusRequester() } }
    val centers = remember { mutableMapOf<Int, Offset>() }
    val retryFocus = remember { FocusRequester() }
    var lastTile by remember(origin) { mutableIntStateOf(-1) }
    var focusedTarget by remember { mutableIntStateOf(-1) }
    var latestInput by remember { mutableIntStateOf(0) }
    var programDetails by remember { mutableStateOf(false) }
    var mainBarVisible by remember { mutableStateOf(true) }
    // Set while a confirm key press only brought the zoomed station's bar back, so its repeats and
    // release do not also click the tile (which would deselect the station).
    var confirmRevealsBar by remember { mutableStateOf(false) }
    var initialFocusPlaced by remember(origin) { mutableStateOf(false) }
    val occupied = remember(stations) { stations.indices.filter { stations[it] != null } }
    val channels = remember(stations, guide) { stations.map { station -> guide[station?.name()] } }
    val now by rememberGuideTime(channels)
    val failed = status?.failed == true
    val controlsVisible = overlaysVisible && !failed
    val candidates = if (controlsVisible) occupied + listOf(SettingsTarget, PinTarget) else occupied
    val showFocusedProgram = !failed && overlaysVisible && focusedTarget in occupied
    val preferredTile = preferredStation?.let { name ->
        stations.indexOfFirst { it?.name() == name }.takeIf { it >= 0 }
    }
    val firstTile = preferredTile ?: selectedTile.takeIf { it in occupied } ?: occupied.firstOrNull()
    val returnTile = lastTile.takeIf { it in occupied } ?: firstTile
    val returnFocus = returnTile?.let { focusTargets[it] }
    // Magnify the station being heard while it (or a control button) has focus. Moving to another
    // tile shows the whole mosaic again so its focus outline is never off screen.
    // In the focus mode the zoom stays while a station is heard and moves with the focused tile.
    val zoomTile = selectedTile.takeIf {
        !failed && it in occupied && when (zoomMode) {
            ZoomMode.OFF -> false
            ZoomMode.SELECTION -> focusedTarget == it || focusedTarget !in occupied
            ZoomMode.FOCUS -> true
        }
    }
    val zoomTarget = if (zoomMode == ZoomMode.FOCUS && focusedTarget in occupied) focusedTarget else zoomTile
    // The zoom switches at once, without an animation. The video's SurfaceView is moved by the system
    // compositor a few frames after the UI, so animating the zoom left the picture visibly trailing
    // the logos and outlines drawn over it.
    val zoomScale = if (zoomTile != null) SelectionZoom else 1f
    var zoomOrigin by remember { mutableStateOf(Offset(0.5f, 0.5f)) }
    if (zoomTarget != null) zoomOrigin = zoomPivot(quality, zoomTarget)
    val zoomOriginX = zoomOrigin.x
    val zoomOriginY = zoomOrigin.y

    fun focusModifier(target: Int): Modifier = Modifier
        .focusRequester(focusTargets[target])
        .focusProperties { canFocus = !failed && (target < PlaybackGridSize || controlsVisible) }
        .onFocusChanged {
            if (it.isFocused) {
                focusedTarget = target
                if (target < PlaybackGridSize) lastTile = target
            } else if (focusedTarget == target) {
                focusedTarget = -1
            }
        }
        .onGloballyPositioned {
            centers[target] = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f)
        }

    LaunchedEffect(origin, occupied, failed, controlsVisible) {
        when {
            failed -> retryFocus.requestFocus()
            !initialFocusPlaced && firstTile != null -> {
                focusTargets[firstTile].requestFocus()
                initialFocusPlaced = true
            }
            returnFocus != null -> returnFocus.requestFocus()
            controlsVisible -> focusTargets[SettingsTarget].requestFocus()
        }
    }

    // The zoomed station's top bar covers part of the enlarged picture, so it hides after the usual
    // delay even while the display is pinned. Any key brings it back, like the other overlays.
    LaunchedEffect(latestInput, zoomTile, pinned) {
        mainBarVisible = true
        if (pinned && zoomTile != null) {
            delay(OverlayTimeoutMs)
            mainBarVisible = false
        }
    }

    LaunchedEffect(focusedTarget, latestInput, showFocusedProgram) {
        programDetails = showFocusedProgram
        if (showFocusedProgram) {
            delay(ProgramDetailsTimeoutMs)
            programDetails = false
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent {
            val event = it.nativeKeyEvent
            val handled = onKey(event)
            if (isConfirmKey(event.keyCode) && !handled) {
                if (confirmRevealsBar) {
                    if (event.action == KeyEvent.ACTION_UP) confirmRevealsBar = false
                    return@onPreviewKeyEvent true
                }
                // The first confirm on the station being heard only shows its hidden top bar again;
                // confirming while the bar is shown deselects the station as usual.
                if (event.action == KeyEvent.ACTION_DOWN && overlaysVisible && !mainBarVisible &&
                    zoomTile != null && focusedTarget == zoomTile
                ) {
                    confirmRevealsBar = true
                    latestInput++
                    return@onPreviewKeyEvent true
                }
            }
            if (event.action != KeyEvent.ACTION_DOWN || !isViewerKey(event.keyCode)) {
                return@onPreviewKeyEvent handled
            }
            latestInput++
            val direction = ViewerDirection.fromKey(event.keyCode)
            if (handled || failed || direction == null ||
                focusedTarget !in candidates || focusedTarget !in centers
            ) return@onPreviewKeyEvent handled

            nearestFocus(centers, candidates, focusedTarget, direction)?.let { target ->
                focusTargets[target].requestFocus()
            }
            true
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.aspectRatio(16f / 9f).clipToBounds(),
            contentAlignment = Alignment.Center,
        ) {
            // The video always plays on a SurfaceView, whatever the zoom mode. A TextureView is drawn by
            // the app's own UI thread and GPU, which on TV hardware makes the picture judder and break up
            // (most of all while zooming). A SurfaceView ignores graphicsLayer scaling, so instead of
            // scaling it, it is laid out 1.5x larger and moved so it matches the zoomed layer below.
            ContentFrame(
                player = player,
                modifier = Modifier.layout { measurable, constraints ->
                    val width = constraints.maxWidth
                    val height = constraints.maxHeight
                    val scale = zoomScale
                    // graphicsLayer maps x to origin + (x - origin) * scale, so the frame starts at
                    // origin * (1 - scale) and is scale times as large.
                    val placeable = measurable.measure(
                        Constraints.fixed((width * scale).roundToInt(), (height * scale).roundToInt()),
                    )
                    layout(width, height) {
                        placeable.place(
                            (width * zoomOriginX * (1f - scale)).roundToInt(),
                            (height * zoomOriginY * (1f - scale)).roundToInt(),
                        )
                    }
                },
                surfaceType = SURFACE_TYPE_SURFACE_VIEW,
            )
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    scaleX = zoomScale
                    scaleY = zoomScale
                    transformOrigin = TransformOrigin(zoomOriginX, zoomOriginY)
                },
            ) {
                // Logos, titles and outlines are drawn inside the zoomed layer. Shrinking the density by
                // the zoom keeps them at their usual size on screen instead of growing 1.5x with the video.
                val density = LocalDensity.current
                MosaicTiles(quality) {
                    CompositionLocalProvider(
                        LocalDensity provides Density(density.density / zoomScale, density.fontScale),
                    ) {
                        repeat(PlaybackGridSize) { index ->
                            val station = stations.getOrNull(index)
                            val channel = channels.getOrNull(index)
                            if (station != null) {
                                StationTile(
                                    station = station,
                                    origin = origin,
                                    channel = channel,
                                    program = channel?.programAt(now),
                                    audible = index == selectedTile,
                                    main = index == zoomTile,
                                    mainBar = mainBarVisible,
                                    controlsInCorner = index == PlaybackGridSize - 1 && controlsVisible,
                                    decorations = overlaysVisible,
                                    focused = index == focusedTarget,
                                    showDetails = index == focusedTarget && programDetails,
                                    onClick = { onSelect(station) },
                                    modifier = focusModifier(index),
                                )
                            } else {
                                Box(Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = controlsVisible,
                modifier = Modifier.align(Alignment.BottomEnd).padding(ControlInset),
                enter = fadeIn(tween(170)) + slideInVertically(tween(170)) { it / 5 },
                exit = fadeOut(tween(130)) + slideOutVertically(tween(130)) { it / 5 },
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(ControlGap),
                ) {
                    ViewerIconButton(
                        R.drawable.ic_settings, stringResource(R.string.settings),
                        { if (controlsVisible) onSettings() },
                        focusModifier(SettingsTarget),
                    )
                    ViewerIconButton(
                        if (pinned) R.drawable.ic_pin else R.drawable.ic_pin_off,
                        stringResource(if (pinned) R.string.pin_on else R.string.pin_off),
                        { if (controlsVisible) onPin() },
                        focusModifier(PinTarget),
                    )
                }
            }
        }
        if (status != null) PlaybackMessage(status, retryFocus, onRetry, onSettings)
    }
}

@Composable
private fun MosaicTiles(quality: Connection.Quality, content: @Composable () -> Unit) {
    Layout(content = content, modifier = Modifier.fillMaxSize()) { tiles, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val leftEdges = intArrayOf(0, quality.tileWidth, quality.width - quality.tileWidth)
        val positions = tiles.mapIndexed { index, tile ->
            val row = index / 3
            val x = leftEdges[index % 3]
            val left = (width.toDouble() * x / quality.width).roundToInt()
            val right = (width.toDouble() * (x + quality.tileWidth) / quality.width).roundToInt()
            val top = height * row / 3
            val bottom = height * (row + 1) / 3
            Triple(tile.measure(Constraints.fixed(right - left, bottom - top)), left, top)
        }
        layout(width, height) {
            positions.forEach { (tile, left, top) -> tile.place(left, top) }
        }
    }
}

@Composable
private fun StationTile(
    station: MosaicPlayback.Station,
    origin: String?,
    channel: GuideChannel?,
    program: GuideProgram?,
    audible: Boolean,
    main: Boolean,
    mainBar: Boolean,
    controlsInCorner: Boolean,
    decorations: Boolean,
    focused: Boolean,
    showDetails: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val focusAlpha = animateFloatAsState(
        if (focused) 1f else 0f, tween(if (focused) 90 else 130), label = "Focus outline",
    )
    Box(
        modifier
            .fillMaxSize()
            .clipToBounds()
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = station.name()
                selected = audible
            },
    ) {
        AnimatedVisibility(
            visible = decorations,
            modifier = Modifier.matchParentSize(),
            enter = fadeIn(tween(170)),
            exit = fadeOut(tween(130)),
        ) {
            Box(Modifier.fillMaxSize()) {
                if (main) {
                    // Wholech's layout for the station being heard: one bar along the top with the
                    // channel, the program title and its airtime, which stays visible without focus.
                    // Sizes match the other tiles, and a long title wraps onto a second line.
                    AnimatedVisibility(
                        visible = mainBar,
                        modifier = Modifier.align(Alignment.TopStart).fillMaxWidth(),
                        enter = fadeIn(tween(170)),
                        exit = fadeOut(tween(130)),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().background(ProgramPanel)
                                .padding(horizontal = 6.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (channel != null && origin != null) {
                                ChannelBadge(
                                    channel, origin, numberSize = 12, logoWidth = 28.dp, logoHeight = 16.dp,
                                    modifier = Modifier,
                                )
                            }
                            if (audible) AudioBadge()
                            if (channel != null) {
                                Text(
                                    program?.title ?: stringResource(R.string.no_program_info),
                                    modifier = Modifier.weight(1f),
                                    color = Color.White, fontSize = 16.sp, lineHeight = 19.sp,
                                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                                if (program != null) {
                                    Text(
                                        program.airtime(),
                                        color = FocusColor, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        Modifier.align(Alignment.TopStart).padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (channel != null && origin != null) {
                            ChannelBadge(
                                channel, origin, numberSize = 12, logoWidth = 28.dp, logoHeight = 16.dp,
                                modifier = Modifier.background(TilePanel, RoundedCornerShape(3.dp))
                                    .padding(horizontal = 2.dp, vertical = 1.dp),
                            )
                        }
                        if (audible) AudioBadge()
                    }
                    if (channel != null) {
                        Column(
                            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                                .padding(end = if (controlsInCorner) ControlRowWidth else 0.dp)
                                .background(ProgramPanel)
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                        ) {
                            Text(
                                program?.title ?: stringResource(R.string.no_program_info),
                                modifier = Modifier.fillMaxWidth().animateContentSize(tween(160)),
                                color = Color.White,
                                fontSize = 16.sp,
                                lineHeight = 19.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = if (showDetails) 2 else 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (program != null) {
                                AnimatedVisibility(
                                    visible = showDetails,
                                    modifier = Modifier.align(Alignment.End),
                                    enter = fadeIn(tween(150)) + expandVertically(tween(160), expandFrom = Alignment.Bottom),
                                    exit = fadeOut(tween(110)) + shrinkVertically(tween(150), shrinkTowards = Alignment.Bottom),
                                ) {
                                    Text(
                                        program.airtime(), modifier = Modifier.padding(top = 3.dp),
                                        color = FocusColor, fontSize = 13.sp, lineHeight = 16.sp, maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
                Box(
                    Modifier.fillMaxSize().graphicsLayer { alpha = focusAlpha.value }.border(3.dp, FocusColor),
                )
            }
        }
    }
}

@Composable
private fun ChannelBadge(
    channel: GuideChannel,
    origin: String,
    numberSize: Int,
    logoWidth: Dp,
    logoHeight: Dp,
    modifier: Modifier,
) {
    val logo = remember(origin, channel.id) { "$origin/api/channels/${Uri.encode(channel.id)}/logo" }
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        channel.remoconId?.let { number ->
            Text(
                number.toString(),
                color = Color.White, fontSize = numberSize.sp, lineHeight = (numberSize + 4).sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
            )
        }
        AsyncImage(
            model = logo,
            contentDescription = null,
            modifier = Modifier.size(width = logoWidth, height = logoHeight).clip(RoundedCornerShape(2.dp)),
            alignment = Alignment.Center,
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
private fun AudioBadge() {
    Icon(
        painterResource(R.drawable.ic_audio),
        contentDescription = stringResource(R.string.playing_audio),
        tint = FocusColor,
        modifier = Modifier.size(24.dp).background(TilePanel, CircleShape).padding(4.dp),
    )
}

@Composable
private fun ViewerIconButton(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    IconButton(
        onClick,
        modifier.size(ControlSize).background(TilePanel, CircleShape)
            .semantics { contentDescription = label },
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(21.dp))
    }
}

@Composable
private fun PlaybackMessage(
    status: PlaybackStatus,
    retryFocus: FocusRequester,
    onRetry: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(
        Modifier.widthIn(max = 440.dp).background(TilePanel, RoundedCornerShape(16.dp))
            .padding(horizontal = 24.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = stringResource(status.message),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        if (status.failed) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onRetry, Modifier.focusRequester(retryFocus)) { Text(stringResource(R.string.retry)) }
                Button(onSettings) { Text(stringResource(R.string.settings)) }
            }
        }
    }
}

