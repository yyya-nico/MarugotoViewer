package tv.konomi.marugoto

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme

private val SettingsBackground = Color(0xFF111316)
private val FieldBackground = Color(0xFF1F2227)
private val Accent = Color(0xFFCEE3FF)

internal val ViewerColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF142131),
    background = SettingsBackground,
    surface = FieldBackground,
    onSurface = Color(0xFFF4F5F7),
    onSurfaceVariant = Color(0xFFBFC6D0),
)

@Composable
internal fun SettingsScreen(
    connection: Connection?,
    zoomMode: ZoomMode,
    surfaceReset: SurfaceReset,
    onSave: (Connection, ZoomMode, SurfaceReset) -> Unit,
    onCancel: () -> Unit,
) {
    val firstRun = connection == null
    var ip by rememberSaveable { mutableStateOf(connection?.ip().orEmpty()) }
    var port by rememberSaveable { mutableStateOf((connection?.port() ?: Connection.DEFAULT_PORT).toString()) }
    var hd by rememberSaveable { mutableStateOf(connection?.quality() == Connection.Quality.HD) }
    var zoom by rememberSaveable { mutableStateOf(zoomMode) }
    var reset by rememberSaveable { mutableStateOf(surfaceReset) }
    var error by rememberSaveable { mutableIntStateOf(0) }
    val ipFocus = remember { FocusRequester() }
    val portFocus = remember { FocusRequester() }
    val fullHdFocus = remember { FocusRequester() }
    val hdFocus = remember { FocusRequester() }
    val zoomFocus = remember { ZoomMode.entries.associateWith { FocusRequester() } }
    val resetFocus = remember { SurfaceReset.entries.associateWith { FocusRequester() } }
    val saveFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val entrance = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        when {
            firstRun -> ipFocus.requestFocus()
            hd -> hdFocus.requestFocus()
            else -> fullHdFocus.requestFocus()
        }
        entrance.animateTo(1f, tween(200))
    }
    fun save() {
        val address = Connection.normalizeIp(ip)
        val number = Connection.parsePort(port)
        when {
            address == null -> {
                error = R.string.invalid_ip
                ipFocus.requestFocus()
            }
            number < 0 -> {
                error = R.string.invalid_port
                portFocus.requestFocus()
            }
            else -> {
                keyboard?.hide()
                onSave(Connection(address, number, if (hd) Connection.Quality.HD else Connection.Quality.FULL_HD), zoom, reset)
            }
        }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(SettingsBackground).imePadding()
            .padding(horizontal = 48.dp, vertical = 27.dp),
    ) {
        val wide = maxWidth >= 670.dp
        val form: @Composable () -> Unit = {
            Column(
                Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                AddressField(
                    stringResource(R.string.ip_label), ip, "192.168.1.100", decimal = true,
                    modifier = Modifier.focusRequester(ipFocus).focusProperties { down = portFocus },
                    focus = focus,
                    onChange = { text ->
                        ip = text.filter { it in '0'..'9' || it == '.' }.take(15)
                        error = 0
                    },
                )
                AddressField(
                    stringResource(R.string.port_label), port, Connection.DEFAULT_PORT.toString(),
                    decimal = false,
                    modifier = Modifier.focusRequester(portFocus).focusProperties {
                        up = ipFocus
                        down = if (hd) hdFocus else fullHdFocus
                    },
                    focus = focus,
                    onChange = { text ->
                        port = text.filter { it in '0'..'9' }.take(5)
                        error = 0
                    },
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(R.string.quality_label),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ChoiceButton(
                            Connection.Quality.FULL_HD.label, !hd, { hd = false },
                            Modifier.focusRequester(fullHdFocus).focusProperties {
                                up = portFocus
                                down = zoomFocus.getValue(zoom)
                                right = hdFocus
                            },
                        )
                        ChoiceButton(
                            Connection.Quality.HD.label, hd, { hd = true },
                            Modifier.focusRequester(hdFocus).focusProperties {
                                up = portFocus
                                down = zoomFocus.getValue(zoom)
                                left = fullHdFocus
                            },
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(R.string.zoom_label),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val modes = ZoomMode.entries
                        modes.forEachIndexed { index, mode ->
                            ChoiceButton(
                                stringResource(mode.label()), zoom == mode, { zoom = mode },
                                Modifier.focusRequester(zoomFocus.getValue(mode)).focusProperties {
                                    up = if (hd) hdFocus else fullHdFocus
                                    down = resetFocus.getValue(reset)
                                    modes.getOrNull(index - 1)?.let { left = zoomFocus.getValue(it) }
                                    modes.getOrNull(index + 1)?.let { right = zoomFocus.getValue(it) }
                                },
                            )
                        }
                    }
                    Text(
                        stringResource(zoom.description()),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(R.string.surface_reset_label),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        val methods = SurfaceReset.entries
                        methods.forEachIndexed { index, method ->
                            ChoiceButton(
                                stringResource(method.label), reset == method, { reset = method },
                                Modifier.focusRequester(resetFocus.getValue(method)).focusProperties {
                                    up = zoomFocus.getValue(zoom)
                                    down = saveFocus
                                    methods.getOrNull(index - 1)?.let { left = resetFocus.getValue(it) }
                                    methods.getOrNull(index + 1)?.let { right = resetFocus.getValue(it) }
                                },
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.surface_reset_description),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (error != 0) {
                    Text(
                        stringResource(error), color = Color(0xFFFFB4AB),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                ) {
                    if (!firstRun) {
                        OutlinedButton(onClick = {
                            keyboard?.hide()
                            onCancel()
                        }) { Text(stringResource(R.string.cancel)) }
                    }
                    Button(
                        ::save,
                        Modifier.focusRequester(saveFocus).focusProperties {
                            up = resetFocus.getValue(reset)
                        },
                    ) {
                        Text(stringResource(if (firstRun) R.string.start_watching else R.string.save))
                    }
                }
            }
        }
        val scroll = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .align(Alignment.Center).padding(vertical = 8.dp)
            .graphicsLayer {
                alpha = entrance.value
                translationY = 8.dp.toPx() * (1f - entrance.value)
            }
        if (wide) {
            Row(
                scroll, horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(Modifier.weight(0.85f).padding(top = 10.dp)) { SettingsHeading() }
                Box(Modifier.weight(1.15f)) { form() }
            }
        } else {
            Column(scroll, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                SettingsHeading()
                form()
            }
        }
    }
}

@Composable
private fun SettingsHeading() {
    Text(
        stringResource(R.string.settings_title),
        modifier = Modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun AddressField(
    label: String,
    value: String,
    hint: String,
    decimal: Boolean,
    modifier: Modifier,
    focus: FocusManager,
    onChange: (String) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(9.dp)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            modifier = modifier.fillMaxWidth()
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = label },
            textStyle = TextStyle(color = Color.White, fontSize = 20.sp),
            cursorBrush = SolidColor(Accent),
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number,
                imeAction = ImeAction.Next,
            ),
            keyboardActions = KeyboardActions(onNext = {
                focus.moveFocus(FocusDirection.Down)
            }),
            decorationBox = { input ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).background(FieldBackground, shape)
                        .border(if (focused) 2.dp else 1.dp, if (focused) Accent else Color(0xFF626A76), shape)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) Text(hint, color = Color(0xFFBFC6D0), fontSize = 20.sp)
                    input()
                }
            },
        )
    }
}

private fun ZoomMode.label(): Int = when (this) {
    ZoomMode.OFF -> R.string.zoom_off
    ZoomMode.SELECTION -> R.string.zoom_selection
    ZoomMode.FOCUS -> R.string.zoom_focus
}

private fun ZoomMode.description(): Int = when (this) {
    ZoomMode.OFF -> R.string.zoom_off_description
    ZoomMode.SELECTION -> R.string.zoom_selection_description
    ZoomMode.FOCUS -> R.string.zoom_focus_description
}

@Composable
private fun ChoiceButton(
    label: String,
    checked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    Button(
        onClick,
        modifier.semantics { selected = checked },
        colors = ButtonDefaults.colors(
            containerColor = if (checked) Accent else FieldBackground,
            contentColor = if (checked) ViewerColors.onPrimary else ViewerColors.onSurface,
        ),
    ) {
        Text(label)
    }
}
