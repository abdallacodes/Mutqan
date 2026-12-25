package com.example.mutqan.ui.mushaf

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.mutqan.R
import com.example.mutqan.ui.components.FrostedPanel
import com.example.mutqan.ui.components.GlassBackdrop
import com.example.mutqan.ui.components.GlassLook
import kotlinx.coroutines.flow.StateFlow

/**
 * One of the tools in the capsule at the bottom of the page: a word under an icon, and what a screen reader says. [lit]: it
 * offers itself now, on a ground of this colour.
 */
internal class MushafTool(
    val icon: ImageVector,
    val label: String,
    val description: String,
    val active: Boolean,
    val lit: Color? = null,
    val onClick: () -> Unit
)

/**
 * Whether the controls float over something dark rather than over the page: the desk of the book view, or the room
 * under the reading lamp. Through thin glass the dark would take the contrast from the controls' text, so there the
 * glass is tinted more ([DARK_COVER]), still glass.
 */
internal val LocalMushafGlassSolid = staticCompositionLocalOf { false }

/** How much of the page colour covers the blur over the dark desk or room: enough for the text, the blur still showing. */
internal const val DARK_COVER = 0.74f

/**
 * A pane of the controls floating over the page: the glass of the app's dock (see GlassLook), in the page's own colour;
 * tinted where the phone cannot blur.
 */
@Composable
internal fun MushafGlass(
    backdrop: GlassBackdrop,
    colors: MushafColors,
    shape: Shape,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val solid = LocalMushafGlassSolid.current
    FrostedPanel(
        backdrop = backdrop,
        shape = shape,
        tint = GlassLook.tint(colors.bg, backdrop.blurs, if (solid) DARK_COVER else GlassLook.COVER),
        sheen = GlassLook.sheen(colors.dark),
        rim = GlassLook.rim(colors.dark),
        shadow = if (colors.dark) Color.Black else colors.ink,
        modifier = modifier,
        content = content
    )
}

/**
 * The capsule at the top: back, the name of the surah with the place under it (a tap opens the jump sheet), the search
 * and the menu.
 * [placeLine] draws the line under the name, so the page's memory dots and text stay with the screen that knows them.
 * [compact] is for a screen held sideways, short for the page: the place goes beside the name, on one line, and the
 * capsule is only as wide as that line.
 */
@Composable
internal fun MushafTopCapsule(
    backdrop: GlassBackdrop,
    colors: MushafColors,
    title: String,
    onBack: () -> Unit,
    onTitle: () -> Unit,
    onSearch: () -> Unit,
    onMenu: () -> Unit,
    placeLine: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    if (compact) {
        MushafGlass(backdrop, colors, RoundedCornerShape(COMPACT_HEIGHT / 2), modifier) {
            Row(modifier = Modifier.padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.size(COMPACT_HEIGHT)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                        tint = colors.ink
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .heightIn(min = COMPACT_HEIGHT)
                        .clip(RoundedCornerShape(COMPACT_HEIGHT / 2))
                        .clickable(role = Role.Button, onClick = onTitle)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = null,
                        tint = colors.muted,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.weight(1f, fill = false)) { placeLine() }
                }
                IconButton(onClick = onSearch, modifier = Modifier.size(COMPACT_HEIGHT)) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = stringResource(R.string.nav_search),
                        tint = colors.ink
                    )
                }
                IconButton(onClick = onMenu, modifier = Modifier.size(COMPACT_HEIGHT)) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.mushaf_cd_menu),
                        tint = colors.ink
                    )
                }
            }
        }
        return
    }
    MushafGlass(backdrop, colors, RoundedCornerShape(28.dp), modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(CAPSULE_BUTTON)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    tint = colors.ink
                )
            }
            // The arrow says the name is a button, and the height keeps it a full finger tall however little text there is.
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(role = Role.Button, onClick = onTitle)
                    // No room at the end: the search button has its own, and on a narrow phone the place needs it all.
                    .padding(start = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = null,
                        tint = colors.muted,
                        modifier = Modifier.size(20.dp)
                    )
                }
                placeLine()
            }
            IconButton(onClick = onSearch, modifier = Modifier.size(CAPSULE_BUTTON)) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = stringResource(R.string.nav_search),
                    tint = colors.ink
                )
            }
            IconButton(onClick = onMenu, modifier = Modifier.size(CAPSULE_BUTTON)) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = stringResource(R.string.mushaf_cd_menu),
                    tint = colors.ink
                )
            }
        }
    }
}

/** The quarter being read, with the subject the user gave it if any; a tap opens that juz's map. */
@Composable
internal fun MushafQuarterChip(
    backdrop: GlassBackdrop,
    colors: MushafColors,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    MushafGlass(backdrop, colors, RoundedCornerShape(20.dp), modifier) {
        Row(
            modifier = Modifier
                .heightIn(min = COMPACT_HEIGHT)
                .clip(RoundedCornerShape(20.dp))
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val accent = accentOn(colors)
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * The capsule at the bottom, in reach of the thumb: the tools used while reading, each with its name under it. [compact]
 * is for a screen held sideways: each name beside its icon, on one low row only as wide as the tools.
 */
@Composable
internal fun MushafToolCapsule(
    backdrop: GlassBackdrop,
    colors: MushafColors,
    tools: List<MushafTool>,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    if (compact) {
        MushafGlass(backdrop, colors, RoundedCornerShape(COMPACT_HEIGHT / 2), modifier) {
            Row(modifier = Modifier.padding(horizontal = 2.dp)) {
                tools.forEach { ToolButton(it, colors, compact = true) }
            }
        }
        return
    }
    MushafGlass(backdrop, colors, RoundedCornerShape(32.dp), modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)) {
            tools.forEach { ToolButton(it, colors, compact = false, modifier = Modifier.weight(1f)) }
        }
    }
}

/** A tool with its name under its icon, or beside it when [compact]. */
@Composable
private fun ToolButton(tool: MushafTool, colors: MushafColors, compact: Boolean, modifier: Modifier = Modifier) {
    val accent = accentOn(colors)
    val ground by animateColorAsState(tool.lit ?: Color.Transparent, label = "lit")
    val tint = when {
        tool.lit != null -> if (contrast(colors.ink, tool.lit) > contrast(colors.bg, tool.lit)) colors.ink else colors.bg
        tool.active      -> accent
        else             -> colors.ink
    }
    if (compact) {
        Row(
            modifier = modifier
                .heightIn(min = COMPACT_HEIGHT)
                .clip(RoundedCornerShape(COMPACT_HEIGHT / 2))
                .background(ground)
                .clickable(role = Role.Button, onClick = tool.onClick)
                .semantics { contentDescription = tool.description }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(imageVector = tool.icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Text(
                text = tool.label,
                style = MaterialTheme.typography.labelMedium,
                color = tint,
                maxLines = 1
            )
        }
        return
    }
    Column(
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(ground)
            .clickable(role = Role.Button, onClick = tool.onClick)
            .semantics { contentDescription = tool.description }
            .padding(horizontal = 2.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(imageVector = tool.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Text(
            text = tool.label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * While the text is covered, a glass pill over the bottom of the page. One filled button leads it: to recite aloud, and
 * while the page listens, to end that ([onRecite] is null on a phone that cannot). Beside it are the [tools], or while it
 * listens one line, [status]: before it a sign that moves with the [voice], or a dot of the marks' colour when it speaks of
 * a [marked] place. [close] ends the covering and is always in the same place, but while it listens [prompt] stands there: to
 * close would lose the recitation, and it is ended first. The last button only tucks the bar away.
 * [compact] is for a screen held sideways: lower, and only as wide as it needs.
 */
@Composable
internal fun MushafCoverBar(
    backdrop: GlassBackdrop,
    colors: MushafColors,
    tools: List<MushafTool>,
    close: MushafTool,
    prompt: MushafTool,
    onTuck: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onRecite: (() -> Unit)? = null,
    recite: RecitePhase = RecitePhase.OFF,
    status: String = "",
    marked: Color? = null,
    voice: StateFlow<Float>? = null
) {
    val listening = recite != RecitePhase.OFF
    val shape = RoundedCornerShape(if (compact) COMPACT_HEIGHT / 2 else 32.dp)
    MushafGlass(backdrop, colors, shape, if (compact) modifier.widthIn(max = 560.dp) else modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .then(if (compact) Modifier else Modifier.fillMaxWidth().heightIn(min = 64.dp))
                .padding(start = if (compact) 0.dp else 8.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onRecite != null) {
                val description = stringResource(if (listening) R.string.recite_cd_stop else R.string.recite_cd_start)
                Row(
                    modifier = Modifier
                        .heightIn(min = if (compact) COMPACT_HEIGHT else 48.dp)
                        .clip(CircleShape)
                        .background(accentOn(colors))
                        .clickable(role = Role.Button, onClick = onRecite)
                        .semantics { contentDescription = description }
                        .padding(start = 14.dp, end = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (listening) Icons.Filled.Stop else Icons.Filled.Mic,
                        contentDescription = null,
                        tint = colors.bg,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = stringResource(if (listening) R.string.recite_finish else R.string.mushaf_tool_recite),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.bg,
                        maxLines = 1
                    )
                }
            }
            if (listening) {
                Row(
                    modifier = Modifier.weight(if (compact) 1f else 3f, fill = !compact).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (marked != null) Box(Modifier.size(10.dp).background(marked.copy(alpha = 1f), CircleShape))
                    else if (voice != null && recite != RecitePhase.ENDING && recite != RecitePhase.BETWEEN) VoiceSign(voice, accentOn(colors))
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink,
                        maxLines = if (compact) 1 else 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                tools.forEach { ToolButton(it, colors, compact, if (compact) Modifier else Modifier.weight(1f)) }
            }
            ToolButton(if (listening && recite != RecitePhase.STARTING) prompt else close, colors, compact, if (compact) Modifier else Modifier.weight(1f))
            IconButton(onClick = onTuck, modifier = Modifier.size(if (compact) COMPACT_HEIGHT else 44.dp)) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.mushaf_cd_hide_bars),
                    tint = colors.ink
                )
            }
        }
    }
}

/**
 * Three small bars that rise with the reader's voice and rest as dots when it is silent: the page hears them. The voice's
 * [level], 0 to 1, comes ten times a second, so it is read here and nothing around the sign is drawn again with it.
 */
@Composable
private fun VoiceSign(level: StateFlow<Float>, color: Color) {
    val now by level.collectAsState()
    val height = animateFloatAsState(now, tween(VOICE_MS, easing = LinearEasing), label = "voice")
    Canvas(Modifier.size(width = 15.dp, height = 18.dp)) {
        val bar = 3.dp.toPx()
        VOICE_BARS.forEachIndexed { i, share ->
            val tall = bar + (size.height - bar) * share * height.value
            drawRoundRect(
                color = color,
                topLeft = Offset((size.width - bar) / (VOICE_BARS.size - 1) * i, (size.height - tall) / 2),
                size = Size(bar, tall),
                cornerRadius = CornerRadius(bar / 2)
            )
        }
    }
}

private val VOICE_BARS = floatArrayOf(0.6f, 1f, 0.75f)
private const val VOICE_MS = 100

/** A line over the bar at the bottom, in a pill of its own; with [onClick] it leads somewhere, and an arrow says so. */
@Composable
internal fun MushafNotice(
    backdrop: GlassBackdrop,
    colors: MushafColors,
    text: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(24.dp)
    MushafGlass(backdrop, colors, shape, modifier) {
        Row(
            modifier = Modifier
                .clip(shape)
                .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp) else Modifier.heightIn(min = 40.dp))
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (onClick != null) FontWeight.SemiBold else null,
                color = colors.ink,
                textAlign = TextAlign.Center
            )
            if (onClick != null) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.ink,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/** A few [names] in a pill over the bar, one of them [chosen]. */
@Composable
internal fun MushafChoices(
    backdrop: GlassBackdrop,
    colors: MushafColors,
    names: List<String>,
    chosen: Int,
    onChoose: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    MushafGlass(backdrop, colors, CircleShape, modifier) {
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()).selectableGroup().padding(4.dp)) {
            names.forEachIndexed { i, name ->
                val on = i == chosen
                Box(
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .clip(CircleShape)
                        .background(if (on) accentOn(colors) else Color.Transparent)
                        .selectable(selected = on, role = Role.RadioButton, onClick = { onChoose(i) })
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (on) FontWeight.SemiBold else null,
                        color = if (on) colors.bg else colors.ink,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * The app's accent as it can be read on the page: lightened on a dark one, and on a light one darkened as far as it needs.
 * The page has its own colours, so a dark app, whose accent is light, can stand over a light page.
 */
@Composable
internal fun accentOn(colors: MushafColors): Color {
    val accent = MaterialTheme.colorScheme.primary
    return remember(accent, colors) { accentOn(colors, accent) }
}

internal fun accentOn(colors: MushafColors, accent: Color): Color {
    val start = if (colors.dark) lerp(accent, colors.ink, 0.6f) else accent
    // Drawn towards the ink no further than it takes to be read.
    return (0..10).map { lerp(start, colors.ink, it / 10f) }.firstOrNull { contrast(it, colors.bg) >= LEGIBLE } ?: colors.ink
}

internal fun contrast(a: Color, b: Color): Float {
    val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
    return (light + 0.05f) / (dark + 0.05f)
}

/** Small text needs 4.5 on a plain ground (WCAG AA); the glass lets some of the page through. */
private const val LEGIBLE = 5.5f

private val CAPSULE_BUTTON = 44.dp

/** The height of the controls on a screen held sideways, where the page has little height to spare. */
internal val COMPACT_HEIGHT = 40.dp
