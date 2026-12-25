package com.example.mutqan.ui.recite

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.mutqan.R
import com.example.mutqan.data.SurahData
import com.example.mutqan.domain.recite.Recitation
import com.example.mutqan.domain.recite.ReciteEngine
import com.example.mutqan.quran.AyahIndex
import com.example.mutqan.quran.PaperLoading
import com.example.mutqan.quran.QuranRepository
import com.example.mutqan.ui.components.EmptyStateCard
import com.example.mutqan.ui.components.Hairline
import com.example.mutqan.ui.components.PaperHeader
import com.example.mutqan.ui.components.PaperLink
import com.example.mutqan.ui.components.PaperSpace
import com.example.mutqan.ui.components.PaperTabs
import com.example.mutqan.ui.components.PrimaryButton
import com.example.mutqan.ui.mushaf.ReciteSheetFrame
import com.example.mutqan.ui.theme.FolioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What the app heard when the user recited from memory: the mistakes still open and those corrected since, each by surah, and
 * the recitations themselves. A mistake leaves the first list by itself once its words are recited without it.
 */
@Composable
fun ReciteHistoryScreen(
    onBack: () -> Unit,
    onOpenMushaf: (page: Int, ayahId: Int) -> Unit,
    /** Opens the Mushaf at a page to recite the open mistakes aloud, one after the other. */
    onReciteMistakes: (page: Int) -> Unit
) {
    val context = LocalContext.current
    val canRecite = remember(context) { ReciteEngine.isSupported(context) }
    val viewModel: ReciteHistoryViewModel = viewModel()
    val state by viewModel.state.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Which surahs the user opened or closed, by tab; the others go by how many there are.
    val toggled = remember { mutableStateMapOf<Pair<Int, Int>, Boolean>() }
    var openId by rememberSaveable { mutableStateOf<Int?>(null) }

    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val undo = stringResource(R.string.group_undo)
    val mistakeRemoved = stringResource(R.string.recite_mistake_removed)
    val recitationRemoved = stringResource(R.string.recite_recitation_removed)
    fun removed(message: String, take: suspend () -> (suspend () -> Unit)) {
        scope.launch {
            val putBack = take()
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(message, actionLabel = undo) == SnackbarResult.ActionPerformed) putBack()
        }
    }

    Scaffold(
        topBar = { PaperHeader(title = stringResource(R.string.recite_history_title), onBack = onBack) },
        snackbarHost = {
            SnackbarHost(snackbar) { data ->
                Snackbar(
                    snackbarData = data,
                    shape = FolioTheme.shapes.card,
                    containerColor = FolioTheme.colors.folio,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    actionColor = MaterialTheme.colorScheme.primary
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            PaperTabs(
                labels = listOf(
                    stringResource(R.string.recite_tab_open),
                    stringResource(R.string.recite_tab_corrected),
                    stringResource(R.string.recite_tab_recitations)
                ),
                selectedIndex = tab,
                onSelect = { tab = it },
                modifier = Modifier.padding(horizontal = PaperSpace.Gutter, vertical = 4.dp)
            )
            if (!state.isLoaded) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    PaperLoading(color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                return@Column
            }
            LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
                if (tab == RECITATIONS) {
                    recitations(state.recitations) { openId = it.id }
                } else {
                    val surahs = if (tab == OPEN) state.open else state.corrected
                    mistakes(
                        surahs = surahs,
                        corrected = tab == CORRECTED,
                        isOpen = { surah -> toggled[tab to surah] ?: (surahs.size <= FEW_SURAHS) },
                        onToggle = { surah, open -> toggled[tab to surah] = open },
                        onOpen = { onOpenMushaf(it.place.page, it.place.ayahId) },
                        onRecite = if (canRecite && tab == OPEN) onReciteMistakes else null,
                        onRemove = { row ->
                            removed(mistakeRemoved) {
                                viewModel.remove(row.mistake)
                                val back: suspend () -> Unit = { viewModel.putBack(row.mistake) }
                                back
                            }
                        }
                    )
                }
            }
        }
    }

    val opened = state.recitations.firstOrNull { it.id == openId }
    if (opened != null) {
        val rows by produceState(emptyList<NotedRow>(), opened, state) {
            value = withContext(Dispatchers.IO) { viewModel.placesOf(opened, state) }
        }
        HeardSheet(
            recitation = opened,
            rows = rows,
            onGo = { openId = null; onOpenMushaf(it.place.page, it.place.ayahId) },
            onRemove = {
                openId = null
                removed(recitationRemoved) {
                    val mistakes = viewModel.remove(opened)
                    val back: suspend () -> Unit = { viewModel.putBack(opened, mistakes) }
                    back
                }
            },
            onDismiss = { openId = null }
        )
    }
}

private fun LazyListScope.mistakes(
    surahs: List<SurahMistakes>,
    corrected: Boolean,
    isOpen: (surah: Int) -> Boolean,
    onToggle: (surah: Int, open: Boolean) -> Unit,
    onOpen: (MistakeRow) -> Unit,
    onRecite: ((page: Int) -> Unit)?,
    onRemove: (MistakeRow) -> Unit
) {
    if (surahs.isEmpty()) {
        item {
            EmptyStateCard(
                icon = Icons.Filled.TaskAlt,
                title = stringResource(if (corrected) R.string.recite_corrected_none else R.string.recite_open_none),
                description = stringResource(if (corrected) R.string.recite_corrected_none_hint else R.string.recite_open_none_hint),
                modifier = Modifier.padding(PaperSpace.Gutter)
            )
        }
        return
    }
    item(key = "note") { Note(stringResource(if (corrected) R.string.recite_corrected_note else R.string.recite_open_note)) }
    if (onRecite != null) item(key = "recite") {
        PrimaryButton(
            text = stringResource(R.string.recite_mistakes_start),
            onClick = { onRecite(surahs.first().rows.first().place.page) },
            icon = Icons.Filled.Mic,
            modifier = Modifier.fillMaxWidth().padding(horizontal = PaperSpace.Gutter, vertical = 12.dp)
        )
    }
    surahs.forEach { surah ->
        val open = isOpen(surah.surah)
        item(key = "surah ${surah.surah}") {
            SurahHead(surah.surah, surah.rows.size, open, onToggle = { onToggle(surah.surah, !open) })
        }
        if (open) items(surah.rows, key = { it.mistake.id }) { row ->
            MistakeEntry(row, onOpen = { onOpen(row) }, onRemove = { onRemove(row) })
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = PaperSpace.Gutter, vertical = 8.dp)
    )
}

/** A surah's name and how many places it has; a tap folds them away or shows them. */
@Composable
private fun SurahHead(surah: Int, count: Int, open: Boolean, onToggle: () -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(
                    role = Role.Button,
                    onClickLabel = stringResource(if (open) R.string.recite_surah_fold else R.string.recite_surah_unfold),
                    onClick = onToggle
                )
                .padding(horizontal = PaperSpace.Gutter),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = SurahData.nameOf(surah),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = pluralStringResource(R.plurals.recite_places, count, count),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Icon(
                imageVector = if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Hairline(Modifier.fillMaxWidth().padding(horizontal = PaperSpace.Gutter))
    }
}

@Composable
private fun MistakeEntry(row: MistakeRow, onOpen: () -> Unit, onRemove: () -> Unit) {
    val m = row.mistake
    // Once is said by the day alone.
    val times = if (m.times > 1) pluralStringResource(R.plurals.recite_times, m.times, m.times) else null
    val day = when {
        m.isCorrected -> stringResource(R.string.recite_corrected_when, dayOf(m.correctedAt))
        times != null -> stringResource(R.string.recite_last_when, dayOf(m.lastAt))
        else -> dayOf(m.lastAt)
    }
    Column {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.open_in_mushaf), onClick = onOpen)
                    .padding(start = PaperSpace.Gutter, top = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PlaceLine(row.place, m.kind.label())
                PlaceText(row.place)
                Text(
                    text = listOfNotNull(times, day).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onRemove, modifier = Modifier.padding(horizontal = 4.dp)) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.recite_mistake_remove),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Hairline(Modifier.fillMaxWidth().padding(horizontal = PaperSpace.Gutter))
    }
}

/** Where a place is, and what was heard there. */
@Composable
internal fun PlaceLine(place: PlaceWords, label: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text = place.reference(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun LazyListScope.recitations(recitations: List<Recitation>, onOpen: (Recitation) -> Unit) {
    if (recitations.isEmpty()) {
        item {
            EmptyStateCard(
                icon = Icons.Filled.Mic,
                title = stringResource(R.string.recite_recitations_none),
                description = stringResource(R.string.recite_recitations_none_hint),
                modifier = Modifier.padding(PaperSpace.Gutter)
            )
        }
        return
    }
    items(recitations, key = { it.id }) { RecitationEntry(it, onOpen = { onOpen(it) }) }
}

@Composable
private fun RecitationEntry(recitation: Recitation, onOpen: () -> Unit) {
    val context = LocalContext.current
    val marked = recitation.places.size
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable(role = Role.Button, onClick = onOpen)
                .padding(horizontal = PaperSpace.Gutter, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = passagesOf(recitation),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = timeOf(recitation.startedAt, context),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = if (marked == 0) stringResource(R.string.recite_no_places) else pluralStringResource(R.plurals.recite_places, marked, marked),
                style = MaterialTheme.typography.labelLarge,
                color = if (marked == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Hairline(Modifier.fillMaxWidth().padding(horizontal = PaperSpace.Gutter))
    }
}

/** One recitation: what was recited, and the places marked in it with what became of each. */
@Composable
private fun HeardSheet(
    recitation: Recitation,
    rows: List<NotedRow>,
    onGo: (NotedRow) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    ReciteSheetFrame(onDismiss) {
        LazyColumn(contentPadding = PaddingValues(start = PaperSpace.Gutter, end = PaperSpace.Gutter, bottom = 16.dp)) {
            item {
                Text(
                    text = passagesOf(recitation),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = listOfNotNull(
                        timeOf(recitation.startedAt, context),
                        DateUtils.formatElapsedTime(recitation.millis / 1000).takeIf { recitation.millis >= 1000 },
                        pluralStringResource(R.plurals.recite_words, recitation.words, recitation.words)
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
                )
                if (recitation.places.isEmpty()) {
                    Text(
                        text = stringResource(R.string.recite_review_none),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            }
            items(rows) { row -> NotedEntry(row, onGo = { onGo(row) }) }
            item { PaperLink(text = stringResource(R.string.recite_recitation_remove), onClick = onRemove, soft = true) }
        }
    }
}

@Composable
private fun NotedEntry(row: NotedRow, onGo: () -> Unit) {
    val since = when {
        !row.noted.item.kind.isSlip -> null
        row.now == PlaceNow.CORRECTED -> stringResource(R.string.recite_corrected_since)
        row.noted.putRight -> stringResource(R.string.recite_put_right)
        else -> null
    }
    PlaceEntry(row.place, listOfNotNull(row.noted.item.kind.label(), since).joinToString(" · "), onGo)
}

/** A place in the list of one recitation; a tap goes to it in the Mushaf. */
@Composable
internal fun PlaceEntry(place: PlaceWords, label: String, onGo: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onGo)) {
        Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PlaceLine(place, label)
            PlaceText(place)
        }
        Hairline(Modifier.fillMaxWidth())
    }
}

/** The verses recited, by surah: the first two passages, and that there are more. */
@Composable
private fun passagesOf(recitation: Recitation): String {
    val context = LocalContext.current
    val index = remember(context) { QuranRepository.getInstance(context).ayahIndex }
    val shown = recitation.passages.filter { it.first in index && it.last in index }.take(MOST_PASSAGES).map { passageOf(it, index) }
    val more = if (recitation.passages.size > MOST_PASSAGES) "…" else ""
    return shown.joinToString(stringResource(R.string.recite_passages_and)) + more
}

@Composable
private fun passageOf(ayahs: IntRange, index: AyahIndex): String {
    val from = index.surahOf(ayahs.first)
    val to = index.surahOf(ayahs.last)
    return when {
        ayahs.first == ayahs.last -> stringResource(R.string.peek_group_ayah_ref, SurahData.nameOf(from), index.ayahOf(ayahs.first))
        from == to -> stringResource(R.string.recite_passage, SurahData.nameOf(from), index.ayahOf(ayahs.first), index.ayahOf(ayahs.last))
        else -> stringResource(
            R.string.saved_ref_range, SurahData.nameOf(from), index.ayahOf(ayahs.first), SurahData.nameOf(to), index.ayahOf(ayahs.last)
        )
    }
}

private fun dayOf(at: Long): String =
    DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString()

private fun timeOf(at: Long, context: Context): String = DateUtils.formatDateTime(
    context, at, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL
)

private const val OPEN = 0
private const val CORRECTED = 1
private const val RECITATIONS = 2

/** Up to so many surahs are open from the start; more would bury each other. */
private const val FEW_SURAHS = 3
private const val MOST_PASSAGES = 2
