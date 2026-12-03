package lk.myfinance.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import lk.myfinance.R
import lk.myfinance.data.ThemeMode
import lk.myfinance.domain.Strength

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun variable(res: Int, w: Int) = Font(res, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

val Inter = FontFamily(variable(R.font.inter, 400), variable(R.font.inter, 500), variable(R.font.inter, 600), variable(R.font.inter, 700))
val Grotesk = FontFamily(variable(R.font.space_grotesk, 500), variable(R.font.space_grotesk, 600), variable(R.font.space_grotesk, 700))

/** Status colours that Material's scheme has no slot for. */
@Immutable
data class ExtColors(
    val muted: Color, val track: Color, val raised: Color,
    val accentSoft: Color, val accentBorder: Color,
    val warn: Color, val warnBar: Color, val warnSoft: Color, val warnBorder: Color, val warnText: Color, val onWarn: Color,
    val locked: Color, val lockedSoft: Color, val lockedBorder: Color,
    val info: Color, val bubble: Color,
    /** Chart marks: validated as a pair for colour-blind separation and contrast on the card surface. */
    val chartIncome: Color, val chartExpense: Color,
)

private val DarkExt = ExtColors(
    muted = Color(0xFFA1A1AA), track = Color(0xFF2A2A2A), raised = Color(0xFF1C1C1E),
    accentSoft = Color(0xFF0F2E22), accentBorder = Color(0xFF1F5A42),
    warn = Color(0xFFFBBF24), warnBar = Color(0xFFFBBF24), warnSoft = Color(0xFF2A2108), warnBorder = Color(0xFF5C4710),
    warnText = Color(0xFFFCD34D), onWarn = Color(0xFF1F1600),
    locked = Color(0xFFA78BFA), lockedSoft = Color(0xFF21183A), lockedBorder = Color(0xFF5B3B8C),
    info = Color(0xFF60A5FA), bubble = Color(0xFF1E2B45),
    chartIncome = Color(0xFF10B981), chartExpense = Color(0xFF3B82F6),
)
private val LightExt = ExtColors(
    muted = Color(0xFF52525B), track = Color(0xFFE4E4E7), raised = Color(0xFFE4E4E7),
    accentSoft = Color(0xFFD1FAE5), accentBorder = Color(0xFF6EE7B7),
    warn = Color(0xFFB45309), warnBar = Color(0xFFD97706), warnSoft = Color(0xFFFEF3C7), warnBorder = Color(0xFFFCD34D),
    warnText = Color(0xFF78350F), onWarn = Color(0xFFFFFFFF),
    locked = Color(0xFF6D28D9), lockedSoft = Color(0xFFEDE9FE), lockedBorder = Color(0xFFC4B5FD),
    info = Color(0xFF2563EB), bubble = Color(0xFFDBEAFE),
    chartIncome = Color(0xFF047857), chartExpense = Color(0xFF2563EB),
)

private val DarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFF34D399), onPrimary = Color(0xFF052E1C),
    primaryContainer = Color(0xFF0F2E22), onPrimaryContainer = Color(0xFFFAFAFA),
    secondary = Color(0xFFFAFAFA), onSecondary = Color(0xFF000000),
    background = Color(0xFF000000), onBackground = Color(0xFFFAFAFA),
    surface = Color(0xFF121212), onSurface = Color(0xFFFAFAFA),
    surfaceVariant = Color(0xFF1C1C1E), onSurfaceVariant = Color(0xFFA1A1AA),
    surfaceContainer = Color(0xFF0A0A0A), surfaceContainerHigh = Color(0xFF161616),
    surfaceContainerHighest = Color(0xFF1C1C1E), surfaceContainerLow = Color(0xFF0A0A0A),
    outline = Color(0xFF262626), outlineVariant = Color(0xFF333333),
    error = Color(0xFFF87171), onError = Color(0xFF000000),
)
private val LightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF047857), onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD1FAE5), onPrimaryContainer = Color(0xFF09090B),
    secondary = Color(0xFF09090B), onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFFFFFFF), onBackground = Color(0xFF09090B),
    surface = Color(0xFFF4F4F5), onSurface = Color(0xFF09090B),
    surfaceVariant = Color(0xFFE4E4E7), onSurfaceVariant = Color(0xFF52525B),
    surfaceContainer = Color(0xFFFFFFFF), surfaceContainerHigh = Color(0xFFF4F4F5),
    surfaceContainerHighest = Color(0xFFE4E4E7), surfaceContainerLow = Color(0xFFFAFAFA),
    outline = Color(0xFFE4E4E7), outlineVariant = Color(0xFFD4D4D8),
    error = Color(0xFFB91C1C), onError = Color(0xFFFFFFFF),
)

private val LocalExt = staticCompositionLocalOf { DarkExt }

val MaterialTheme.ext: ExtColors
    @Composable @ReadOnlyComposable get() = LocalExt.current

@Composable
fun AppTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val base = Typography()
    fun TextStyle.inter() = copy(fontFamily = Inter)
    val typography = Typography(
        displayLarge = base.displayLarge.copy(fontFamily = Grotesk), displayMedium = base.displayMedium.copy(fontFamily = Grotesk),
        displaySmall = base.displaySmall.copy(fontFamily = Grotesk), headlineLarge = base.headlineLarge.copy(fontFamily = Grotesk),
        headlineMedium = base.headlineMedium.copy(fontFamily = Grotesk, fontWeight = FontWeight.SemiBold),
        headlineSmall = base.headlineSmall.copy(fontFamily = Grotesk, fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontFamily = Grotesk, fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.inter().copy(fontWeight = FontWeight.SemiBold), titleSmall = base.titleSmall.inter(),
        bodyLarge = base.bodyLarge.inter(), bodyMedium = base.bodyMedium.inter(), bodySmall = base.bodySmall.inter(),
        labelLarge = base.labelLarge.inter().copy(fontWeight = FontWeight.SemiBold), labelMedium = base.labelMedium.inter(),
        labelSmall = base.labelSmall.inter(),
    )
    CompositionLocalProvider(LocalExt provides if (dark) DarkExt else LightExt) {
        val scheme = if (dark) DarkScheme else LightScheme
        MaterialTheme(colorScheme = scheme, typography = typography) {
            // Plain Text outside a Surface would otherwise default to black, which vanishes on the black theme.
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides scheme.onBackground, content = content)
        }
    }
}

// ---------- Shared components ----------

@Composable
fun KCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    background: Color = MaterialTheme.colorScheme.surface,
    border: Color = MaterialTheme.colorScheme.outline,
    radius: Dp = 20.dp,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Column(
        modifier.fillMaxWidth().clip(shape).background(background).border(1.dp, border, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
fun Bar(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    val track = MaterialTheme.ext.track
    Canvas(modifier.fillMaxWidth().height(height)) {
        val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        val w = size.width * fraction.coerceIn(0f, 1f)
        if (w > 0) drawRoundRect(color, size = Size(maxOf(w, size.height), size.height), cornerRadius = r)
    }
}

@Composable
fun Ring(fraction: Float, color: Color, modifier: Modifier = Modifier, stroke: Dp = 12.dp, content: @Composable () -> Unit) {
    val track = MaterialTheme.ext.track
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val s = stroke.toPx()
            val d = size.minDimension - s
            val tl = Offset((size.width - d) / 2, (size.height - d) / 2)
            drawArc(track, 0f, 360f, false, tl, Size(d, d), style = Stroke(s))
            drawArc(color, -90f, 360f * fraction.coerceIn(0f, 1f), false, tl, Size(d, d), style = Stroke(s, cap = StrokeCap.Round))
        }
        content()
    }
}

@Composable
fun Badge(text: String, fg: Color, bg: Color, border: Color? = null) {
    val shape = RoundedCornerShape(6.dp)
    Text(
        text.uppercase(),
        modifier = Modifier.clip(shape).background(bg).then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp,
    )
}

@Composable
fun StrengthBadge(s: Strength) {
    val e = MaterialTheme.ext
    when (s) {
        Strength.SOFT -> Badge("Soft", e.muted, e.raised)
        Strength.FIRM -> Badge("Firm", e.warnText, e.warnSoft)
        Strength.HARD -> Badge("Hard", MaterialTheme.colorScheme.onBackground, e.lockedSoft, e.lockedBorder)
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color? = null) {
    Button(
        onClick, modifier.heightIn(min = 52.dp), enabled = enabled, shape = RoundedCornerShape(16.dp),
        colors = if (color != null) ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.Black) else ButtonDefaults.buttonColors(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    ) { Text(text, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedButton(
        onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = RoundedCornerShape(16.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground),
    ) { Text(text, maxLines = 1, softWrap = false, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), modifier, color = MaterialTheme.ext.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
}

@Composable
fun Amount(text: String, modifier: Modifier = Modifier, size: Int = 16, color: Color = Color.Unspecified, weight: FontWeight = FontWeight.SemiBold) {
    Text(text, modifier, fontFamily = Grotesk, fontSize = size.sp, fontWeight = weight, color = color, maxLines = 1)
}

/** Text field for money, in major units. */
@Composable
fun MoneyField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, prefix: String = "LKR") {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> if (v.isEmpty() || Regex("""[0-9,]*\.?[0-9]{0,2}""").matches(v)) onChange(v) },
        label = { Text(label) },
        prefix = { Text("$prefix ") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
fun ChoiceChips(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val shape = RoundedCornerShape(18.dp)
            Box(
                Modifier.clip(shape)
                    .background(if (on) MaterialTheme.colorScheme.onBackground else Color.Transparent)
                    .border(1.dp, if (on) Color.Transparent else MaterialTheme.colorScheme.outlineVariant, shape)
                    .clickable { onSelect(i) }
                    .heightIn(min = 40.dp)
                    .padding(PaddingValues(horizontal = 14.dp, vertical = 10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onBackground)
            }
        }
    }
}

@Composable
fun Dot(color: Color, size: Dp = 8.dp) = Box(Modifier.size(size).clip(RoundedCornerShape(size)).background(color))
