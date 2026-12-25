package com.example.mutqan.ui.mushaf

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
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

/** One of the tools in the capsule at the bottom of the page: a word under an icon, and what a screen reader says. */
internal class MushafTool(
    val icon: ImageVector,
    val label: String,
    val description: String,
    val active: Boolean,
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
                tools.forEach { tool ->
                    val tint = if (tool.active) accentOn(colors) else colors.ink
                    Row(
                        modifier = Modifier
                            .heightIn(min = COMPACT_HEIGHT)
                            .clip(RoundedCornerShape(COMPACT_HEIGHT / 2))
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
                }
            }
        }
        return
    }
    MushafGlass(backdrop, colors, RoundedCornerShape(32.dp), modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)) {
            tools.forEach { tool ->
                val tint = if (tool.active) accentOn(colors) else colors.ink
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(24.dp))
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
        }
    }
}

/**
 * While the text is covered, a glass pill over the bottom of the page: the microphone to recite aloud (or the mode's mark on
 * a phone that cannot), what to do (or, once verses are shown, how many) with how reciting is set, a button to cover them all again (only when there is something to cover), the way out, and one
 * that tucks it away. [compact] is for a screen held sideways: one line, no hint, only as wide as it needs.
 */
@Composable
internal fun MushafCoverBar(
    backdrop: GlassBackdrop,
    colors: MushafColors,
    hint: String,
    shownCount: Int,
    onCoverAll: () -> Unit,
    onEnd: () -> Unit,
    onTuck: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    /** Starts or ends listening to the recitation; null on a phone that cannot. */
    onRecite: (() -> Unit)? = null,
    recite: RecitePhase = RecitePhase.OFF,
    /** Places to look at again after a recitation, and the way to them. */
    toReview: Int = 0,
    onReview: () -> Unit = {},
    recited: Boolean = false,
    /** How reciting aloud is set, in a few words under the hint, and the way to change it. */
    setting: String? = null,
    onSetting: () -> Unit = {}
) {
    val accent = accentOn(colors)
    val height = if (compact) COMPACT_HEIGHT else 40.dp
    val shape = RoundedCornerShape(if (compact) COMPACT_HEIGHT / 2 else 26.dp)
    val listening = recite != RecitePhase.OFF
    val reviewing = toReview > 0 && !listening
    val settable = setting != null && !listening && !reviewing
    val settingLabel = stringResource(R.string.recite_settings)
    MushafGlass(backdrop, colors, shape, if (compact) modifier.widthIn(max = 520.dp) else modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .then(if (compact) Modifier else Modifier.fillMaxWidth())
                .padding(start = 8.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onRecite != null) {
                // What the bar is for now: the one filled button in it.
                IconButton(onClick = onRecite, modifier = Modifier.size(if (compact) COMPACT_HEIGHT else 48.dp)) {
                    Box(
                        modifier = Modifier.size(if (compact) 32.dp else 40.dp).background(accent, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (listening) Icons.Filled.Stop else Icons.Filled.Mic,
                            contentDescription = stringResource(if (listening) R.string.recite_cd_stop else R.string.recite_cd_start),
                            tint = colors.bg,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(if (compact) 28.dp else 32.dp)
                        .background(accent.copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Filled.VisibilityOff, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(
                modifier = Modifier
                    .then(if (compact) Modifier.weight(1f, fill = false) else Modifier.weight(1f))
                    .then(
                        when {
                            reviewing -> Modifier.clickable(role = Role.Button, onClick = onReview)
                            settable -> Modifier.heightIn(min = height).clip(RoundedCornerShape(12.dp))
                                .clickable(role = Role.Button, onClickLabel = settingLabel, onClick = onSetting)
                            else -> Modifier
                        }
                    ),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = when {
                        recite == RecitePhase.STARTING -> stringResource(R.string.recite_preparing)
                        listening -> stringResource(R.string.recite_listening)
                        toReview > 0 -> pluralStringResource(R.plurals.recite_to_review, toReview, toReview)
                        shownCount == 0 -> stringResource(R.string.mushaf_cover_title)
                        else -> pluralStringResource(R.plurals.mushaf_cover_shown, shownCount, shownCount)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!compact) {
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (settable) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Filled.Tune, contentDescription = null, tint = accent, modifier = Modifier.size(14.dp))
                        Text(
                            text = setting.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if ((shownCount > 0 || recited) && !listening) {
                IconButton(onClick = onCoverAll, modifier = Modifier.size(height)) {
                    Icon(
                        imageVector = Icons.Filled.Replay,
                        contentDescription = stringResource(R.string.mushaf_cover_again),
                        tint = colors.ink,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            // While it listens the bar has one thing to do: to stop.
            val endDescription = stringResource(R.string.mushaf_cd_uncover)
            if (!listening) Row(
                modifier = Modifier
                    .padding(start = 2.dp)
                    .heightIn(min = if (compact) 32.dp else 36.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f))
                    .clickable(role = Role.Button, onClick = onEnd)
                    .semantics { contentDescription = endDescription }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Filled.Visibility, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                Text(
                    text = stringResource(R.string.mushaf_tool_uncover),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    maxLines = 1
                )
            }
            IconButton(onClick = onTuck, modifier = Modifier.size(height)) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.mushaf_cd_hide_bars),
                    tint = colors.muted
                )
            }
        }
    }
}

/** The app's accent, lightened on a dark page so it stays readable on it. */
@Composable
internal fun accentOn(colors: MushafColors): Color {
    val accent = MaterialTheme.colorScheme.primary
    return if (colors.dark) lerp(accent, colors.ink, 0.6f) else accent
}

private val CAPSULE_BUTTON = 44.dp

/** The height of the controls on a screen held sideways, where the page has little height to spare. */
internal val COMPACT_HEIGHT = 40.dp
