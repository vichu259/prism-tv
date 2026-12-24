package tv.prism.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import coil.compose.SubcomposeAsyncImage
import java.text.DateFormat
import java.util.Date

object Palette {
    val Bg = Color(0xFF000000)
    val BgTop = Color(0xFF000000)
    val Panel = Color(0xFF111113)
    val PanelHi = Color(0xFF1F2024)
    val Hairline = Color(0x18FFFFFF)
    val Text = Color(0xFFFFFFFF)
    val Muted = Color(0xFF9498A3)
    // Original Prism identity: luminous electric cyan + spectral indigo on pure pitch black.
    val Accent = Color(0xFF00E5FF)
    val AccentWarm = Color(0xFF7C5CFF)
    val Fav = Color(0xFFFFC145)
    val Live = Color(0xFF22C55E)
    val Error = Color(0xFFFF5A5F)
}

/** Custom glass prism emblem rendered from the generated high-res icon asset. */
@Composable
fun PrismMark(size: Dp = 28.dp, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(tv.prism.app.R.drawable.prism_icon),
        contentDescription = "Prism",
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size).clip(RoundedCornerShape(6.dp)),
    )
}

/** Full Prism brand lockup: luminous glass prism icon + bold geometric PRISM wordmark. */
@Composable
fun PrismLogo(modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        PrismMark(size = 32.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            "PRISM",
            fontSize = 22.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 3.sp,
            color = Palette.Text,
        )
    }
}

/** Pure pitch-black backdrop for maximum contrast on OLED and local-dimming TVs. */
fun Modifier.appBackground(): Modifier = this.background(Palette.Bg)

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Palette.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp, modifier = modifier)
}

/** Small rounded pill tag used across hero headers, lists, and badges. */
@Composable
fun MetaPill(
    text: String,
    modifier: Modifier = Modifier,
    bg: Color = Color.White.copy(alpha = 0.09f),
    fg: Color = Palette.Text.copy(alpha = 0.88f),
) {
    Text(
        text = text,
        color = fg,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.4.sp,
        modifier = modifier.clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
fun PrismTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Accent,
            background = Palette.Bg,
            surface = Palette.Panel,
            onSurface = Palette.Text,
            onBackground = Palette.Text,
            inverseSurface = Palette.Text,
            inverseOnSurface = Palette.Bg,
            error = Palette.Error,
        ),
        content = content,
    )
}

/** Channel logo with a lettered fallback; portals often serve dead or missing logo URLs. */
@Composable
fun Logo(url: String?, name: String, size: Dp, modifier: Modifier = Modifier) {
    val fallback: @Composable () -> Unit = {
        Box(
            Modifier.size(size).clip(RoundedCornerShape(8.dp)).background(Palette.PanelHi),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name.trim().take(2).uppercase(),
                color = Palette.Muted,
                fontSize = (size.value * 0.34f).sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
        }
    }
    if (url == null) {
        Box(modifier) { fallback() }
        return
    }
    SubcomposeAsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size).clip(RoundedCornerShape(8.dp)),
        loading = { fallback() },
        error = { fallback() },
    )
}

@Composable
fun ProgressLine(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = Palette.Accent,
    buffered: Float = 0f,
) {
    val prog = fraction.coerceIn(0f, 1f)
    val buf = buffered.coerceIn(prog, 1f)
    Box(modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.14f))) {
        if (buf > prog) {
            Box(Modifier.fillMaxWidth(buf).height(4.dp).background(Color.White.copy(alpha = 0.30f)))
        }
        Box(Modifier.fillMaxWidth(prog).height(4.dp).background(color))
    }
}

/**
 * D-pad friendly text field. Moving focus over it only highlights it; OK opens the TV keyboard.
 * (On many TVs a raw text field pops the keyboard on mere focus, which then swallows the D-pad.)
 */
@Composable
fun TvTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Uri,
    autoEdit: Boolean = false,
    onDone: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(autoEdit) }
    var hadFieldFocus by remember { mutableStateOf(false) }
    val boxFocus = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // Own the cursor: when the caller reformats the text (e.g. inserts MAC colons), keep it at the end.
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (field.text != value) field = TextFieldValue(value, TextRange(value.length))

    LaunchedEffect(editing) {
        if (editing) {
            hadFieldFocus = false
            // Select everything so typing replaces a prefilled value (default URL, random MAC)
            // instead of appending to it; Backspace clears it in one press.
            field = field.copy(selection = TextRange(0, field.text.length))
            androidx.compose.runtime.withFrameNanos { }
            runCatching { fieldFocus.requestFocus() }
            keyboard?.show()
        }
    }

    Column(modifier) {
        if (label.isNotEmpty()) Text(label, color = Palette.Muted, fontSize = 14.sp, modifier = Modifier.padding(bottom = 4.dp, start = 4.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(if (focused) Palette.PanelHi else Palette.Panel)
                .border(2.dp, if (focused) Palette.Accent else Color.Transparent, RoundedCornerShape(10.dp))
                .focusRequester(boxFocus)
                .onFocusChanged { focused = it.hasFocus }
                .clickable { editing = true }
                .padding(horizontal = 16.dp, vertical = 11.dp),
        ) {
            if (value.isEmpty() && placeholder.isNotEmpty()) Text(placeholder, color = Palette.Muted.copy(alpha = 0.6f), fontSize = 18.sp)
            BasicTextField(
                value = field,
                onValueChange = { field = it; onValueChange(it.text) },
                singleLine = true,
                textStyle = TextStyle(color = Palette.Text, fontSize = 18.sp),
                cursorBrush = SolidColor(if (editing) Palette.Accent else Color.Transparent),
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (password) KeyboardType.Password else keyboardType,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = {
                    keyboard?.hide()
                    editing = false
                    runCatching { boxFocus.requestFocus() }
                    onDone?.invoke()
                }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(fieldFocus)
                    .focusProperties { canFocus = editing }
                    .onFocusChanged {
                        if (it.isFocused) hadFieldFocus = true
                        else if (hadFieldFocus && editing) editing = false
                    },
            )
        }
    }
}

private val timeFormat: DateFormat = DateFormat.getTimeInstance(DateFormat.SHORT)
fun clock(ms: Long): String = timeFormat.format(Date(ms))
