package app.isle.settings.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.isle.R
import kotlin.math.roundToInt

private val PageMaxWidth = 640.dp
private val PageMargin = 16.dp
private val Fade = 14.dp

/**
 * Frame of every settings page.
 *
 * A [pinned] part stays in view above the list, and the title makes room for it. Where the window is
 * too short for that, it scrolls with everything else.
 */
@Composable
fun SettingsPage(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    pinned: (@Composable () -> Unit)? = null,
    spacing: Dp = 20.dp,
    content: LazyListScope.() -> Unit,
) {
    val fixed = pinned?.takeUnless { isShortWindow() }
    val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val back: @Composable () -> Unit = {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
            }
        }
    }
    Scaffold(
        modifier = if (pinned == null) modifier.nestedScroll(scroll.nestedScrollConnection) else modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            val colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            )
            if (pinned == null) {
                LargeFlexibleTopAppBar(
                    title = { Text(title) },
                    navigationIcon = back,
                    windowInsets = sides,
                    colors = colors,
                    scrollBehavior = scroll,
                )
            } else {
                TopAppBar(title = { Text(title) }, navigationIcon = back, windowInsets = sides, colors = colors)
            }
        },
    ) { insets ->
        val direction = LocalLayoutDirection.current
        val start = insets.calculateStartPadding(direction)
        val end = insets.calculateEndPadding(direction)
        Column(
            Modifier.fillMaxWidth().padding(top = insets.calculateTopPadding(), start = start, end = end),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (fixed != null) {
                Box(Modifier.widthIn(max = PageMaxWidth).padding(horizontal = PageMargin)) { fixed() }
            }
            LazyColumn(
                Modifier.widthIn(max = PageMaxWidth).fillMaxWidth().fadingEdges(top = Fade, bottom = 0.dp),
                contentPadding = PaddingValues(
                    start = PageMargin, end = PageMargin, top = Fade, bottom = insets.calculateBottomPadding() + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(spacing),
            ) {
                if (pinned != null && fixed == null) item { Box(Modifier.padding(bottom = 12.dp)) { pinned() } }
                content()
            }
        }
    }
}

/** Lets scrolling content fade out at its edges instead of being cut off. */
fun Modifier.fadingEdges(top: Dp, bottom: Dp = top): Modifier =
    if (top == 0.dp && bottom == 0.dp) this
    else graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val from = top.toPx()
        val to = bottom.toPx()
        if (from > 0f) drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), 0f, from), size = Size(size.width, from), blendMode = BlendMode.DstIn)
        if (to > 0f) {
            drawRect(
                Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - to, size.height),
                Offset(0f, size.height - to), Size(size.width, to), blendMode = BlendMode.DstIn,
            )
        }
    }

/** Phones in landscape and small split-screen windows. */
@Composable
fun isShortWindow(): Boolean {
    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    return height < 560.dp
}

/** A few words between groups. */
@Composable
fun Note(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

// region Groups

/** Collects the rows of a [Group], which need to know their position to get the right corners. */
class GroupScope @PublishedApi internal constructor() {
    @PublishedApi
    internal val rows = ArrayList<@Composable (ListItemShapes) -> Unit>()

    fun row(content: @Composable (ListItemShapes) -> Unit) {
        rows += content
    }
}

/**
 * Rows that belong together, drawn as one connected shape.
 *
 * Inline, so that whatever [build] reads belongs to the caller and the rows are always collected anew.
 */
@Composable
inline fun Group(title: String? = null, build: @Composable GroupScope.() -> Unit) {
    val scope = GroupScope()
    scope.build()
    ConnectedRows(title, scope.rows)
}

@PublishedApi
@Composable
internal fun ConnectedRows(title: String?, rows: List<@Composable (ListItemShapes) -> Unit>) {
    Column {
        if (title != null) {
            Text(
                title,
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp).semantics { heading() },
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleSmall,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            rows.forEachIndexed { index, row -> row(ListItemDefaults.segmentedShapes(index, rows.size)) }
        }
    }
}

@Composable
private fun rowColors() = ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceBright)

/** Symbol in a tinted circle. */
@Composable
fun RowIcon(
    @DrawableRes icon: Int,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    tint: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Box(Modifier.size(40.dp).background(container, CircleShape), Alignment.Center) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(22.dp), tint = tint)
    }
}

fun GroupScope.toggle(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    detail: String? = null,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
) = row { shapes ->
    SegmentedListItem(
        onClick = { onChange(!checked) },
        shapes = shapes,
        modifier = Modifier.semantics {
            role = Role.Switch
            toggleableState = ToggleableState(checked)
        },
        enabled = enabled,
        leadingContent = icon?.let { { RowIcon(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        supportingContent = detail?.let { { Text(it) } },
        colors = rowColors(),
    ) { Text(title) }
}

fun GroupScope.link(
    title: String,
    onClick: () -> Unit,
    detail: String? = null,
    value: String? = null,
    leading: (@Composable () -> Unit)? = null,
) = row { shapes ->
    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        leadingContent = leading,
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (value != null) {
                    Text(
                        value,
                        Modifier.widthIn(max = 150.dp),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.End,
                    )
                } else {
                    Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null)
                }
            }
        },
        supportingContent = detail?.let { { Text(it) } },
        colors = rowColors(),
    ) { Text(title) }
}

/** One of several, marked by colour and shape as well as by a tick. */
fun GroupScope.choice(
    title: String,
    selected: Boolean,
    onSelect: () -> Unit,
    detail: String? = null,
    leading: (@Composable () -> Unit)? = null,
) = row { shapes ->
    SegmentedListItem(
        selected = selected,
        onClick = onSelect,
        shapes = shapes,
        modifier = Modifier.semantics { role = Role.RadioButton },
        leadingContent = leading,
        trailingContent = {
            if (selected) Icon(painterResource(R.drawable.ic_check), contentDescription = null)
        },
        supportingContent = detail?.let { { Text(it) } },
        colors = rowColors(),
    ) { Text(title) }
}

/** Anything else that should sit in a group. */
fun GroupScope.panel(content: @Composable ColumnScope.() -> Unit) = row { shapes ->
    Surface(Modifier.fillMaxWidth(), shape = shapes.shape, color = MaterialTheme.colorScheme.surfaceBright) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

/** A slider with buttons for single steps, for precision and for people who cannot drag. */
fun GroupScope.slider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    label: (Float) -> String,
    onChange: (Float) -> Unit,
    enabled: Boolean = true,
) = panel {
    fun move(to: Float) {
        val next = ((to / step).roundToInt() * step).coerceIn(range)
        if (next != value) onChange(next)
    }
    val shown = label(value)
    // The setting is the truth, the slider only follows it.
    val state = remember(range) { SliderState(value, trackRange = range) }
    state.value = value.coerceIn(range)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(shown, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { move(value - step) }, enabled = enabled && value > range.start) {
            Icon(painterResource(R.drawable.ic_remove), stringResource(R.string.less, title))
        }
        Slider(
            state = state,
            onValueChange = ::move,
            modifier = Modifier.weight(1f).semantics {
                contentDescription = title
                stateDescription = shown
            },
            enabled = enabled,
        )
        IconButton(onClick = { move(value + step) }, enabled = enabled && value < range.endInclusive) {
            Icon(painterResource(R.drawable.ic_add), stringResource(R.string.more, title))
        }
    }
}

// endregion

/** A few connected buttons, one of which is on. With very large text they can be scrolled sideways. */
@Composable
fun <T> Choices(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isLargeText = LocalDensity.current.fontScale > 1.3f
    Row(
        modifier.fillMaxWidth().then(if (isLargeText) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { index, option ->
            ToggleButton(
                checked = option == selected,
                onCheckedChange = { onSelect(option) },
                modifier = Modifier
                    .then(if (isLargeText) Modifier else Modifier.weight(1f))
                    .heightIn(min = 48.dp)
                    .semantics { role = Role.RadioButton },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceBright),
                contentPadding = PaddingValues(horizontal = if (isLargeText) 20.dp else 8.dp, vertical = 10.dp),
            ) { Text(label(option), softWrap = false, maxLines = 1) }
        }
    }
}

/** Coloured pill with a word in it, such as "On". */
@Composable
fun StatusPill(text: String, good: Boolean, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text,
        modifier
            .clip(CircleShape)
            .background(if (good) scheme.primaryContainer else scheme.errorContainer)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        color = if (good) scheme.onPrimaryContainer else scheme.onErrorContainer,
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1,
    )
}

/** Large card for something that needs attention. */
@Composable
fun Banner(
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.primaryContainer,
    content: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    cornerSize: Dp = 28.dp,
    buttons: (@Composable RowScope.() -> Unit)? = null,
) {
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerSize),
        color = container,
        contentColor = content,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (buttons != null) Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp), content = buttons)
        }
    }
}
