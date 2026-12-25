package com.example.mutqan.ui.mushaf

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mutqan.R
import com.example.mutqan.quran.MushafSpan
import com.example.mutqan.quran.QuranRepository
import com.example.mutqan.ui.components.Hairline
import com.example.mutqan.ui.components.MushafText
import com.example.mutqan.ui.components.PaperLink
import com.example.mutqan.ui.components.PaperSmallButton
import com.example.mutqan.ui.components.PaperSpace
import com.example.mutqan.ui.components.PrimaryButton
import com.example.mutqan.ui.components.localizedLabel
import com.example.mutqan.ui.recite.PlaceLine
import com.example.mutqan.ui.recite.PlaceText
import com.example.mutqan.ui.recite.PlaceWords
import com.example.mutqan.ui.recite.label
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What can be done with a place in the list at the end. */
internal class EndActions(
    val onGo: (page: Int, ayahId: Int) -> Unit,
    /** Plays its verses, or stops them. */
    val onListen: (EndPlace) -> Unit,
    val onAgain: (EndPlace) -> Unit,
    /** The reader says whether it was a slip; null takes that back. */
    val onSettle: (EndPlace, slip: Boolean?) -> Unit
)

/**
 * How a recitation went: how much was heard, and the places to look at again, each with what can be done about it. Those only
 * the app saw stand apart, for the reader to say how it was. At the bottom its pages are logged as revised, with a result that
 * is only suggested. It never says that a word was wrong.
 */
@Composable
internal fun ReciteEndSheet(
    end: ReciteEnd,
    /** Whether the verses of a place are sounding. */
    isPlaying: (EndPlace) -> Boolean,
    actions: EndActions,
    onLog: () -> Unit,
    onHistory: () -> Unit,
    onDismiss: () -> Unit
) {
    // Of a round, those still to be corrected first.
    val (unsure, sure) = end.places.sortedBy { end.isRound && it.verdict == Verdict.RECITED }.partition { it.isUnsure }
    ReciteSheetFrame(onDismiss) {
        LazyColumn(
            modifier = Modifier.weight(1f, fill = false),
            contentPadding = PaddingValues(start = PaperSpace.Gutter, end = PaperSpace.Gutter, bottom = 8.dp)
        ) {
            item { EndHead(end) }
            items(sure, key = { it.key }) { EndRow(it, isPlaying(it), actions) }
            if (unsure.isNotEmpty()) {
                item(key = "unsure") {
                    Column(Modifier.padding(top = if (sure.isEmpty()) 8.dp else 24.dp)) {
                        Text(
                            text = stringResource(R.string.recite_unsure_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(
                            text = stringResource(R.string.recite_unsure_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                items(unsure, key = { it.key }) { EndRow(it, isPlaying(it), actions) }
            }
            item(key = "history") { PaperLink(text = stringResource(R.string.recite_history_open), onClick = onHistory, soft = true) }
        }
        if (end.pages.isNotEmpty()) LogPages(end, onLog)
    }
}

private val EndPlace.key: String get() = "${item.kind} ${item.firstWordId}"

@Composable
private fun EndHead(end: ReciteEnd) {
    val none = end.places.isEmpty()
    val recited = if (end.isRound) end.recitedPlaces else 0
    Text(
        text = when {
            none -> stringResource(R.string.recite_review_none)
            recited == 0 -> stringResource(R.string.recite_review_title)
            recited == end.places.size -> stringResource(R.string.recite_round_all)
            else -> stringResource(R.string.recite_round_some, recited, end.places.size)
        },
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.onBackground
    )
    // «Nothing noticed» must not be taken for more than it says.
    val note = stringResource(if (none) R.string.recite_none_note else R.string.recite_review_note)
    Text(
        text = when {
            recited > 0 -> stringResource(R.string.recite_round_note)
            end.isRound -> note
            else -> pluralStringResource(R.plurals.recite_heard, end.take.wordsRead, end.take.wordsRead) + " " + note
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun EndRow(place: EndPlace, playing: Boolean, actions: EndActions) {
    val context = LocalContext.current
    val words by produceState<Pair<PlaceWords, MushafSpan?>?>(null, place.item) {
        value = withContext(Dispatchers.IO) {
            val quran = QuranRepository.getInstance(context)
            val heard = if (place.heard == 0) emptyList() else quran.wordsByIds(listOf(place.heard))
            PlaceWords.of(place.item, quran)?.let { it to if (heard.isEmpty()) null else MushafSpan.of(heard) }
        }
    }
    val (found, heard) = words ?: return
    val label = place.item.kind.label() + if (place.noted.putRight) " · " + stringResource(R.string.recite_put_right) else ""
    Column(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.open_in_mushaf)) { actions.onGo(found.page, found.ayahId) }
                .padding(top = 12.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PlaceLine(found, label)
            PlaceText(found)
            if (heard != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.recite_heard_like),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                MushafText(span = heard, modifier = Modifier, size = 22.sp, maxLines = 1)
            }
        }
        when {
            place.verdict == Verdict.RECITED -> Settled(stringResource(R.string.recite_again_right))
            place.verdict == Verdict.RIGHT -> Settled(stringResource(R.string.recite_not_counted)) { actions.onSettle(place, null) }
            place.isUnsure && place.verdict == null -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PaperSmallButton(stringResource(R.string.recite_act_slipped), onClick = { actions.onSettle(place, true) })
                PaperSmallButton(stringResource(R.string.recite_act_read_right), onClick = { actions.onSettle(place, false) })
            }
            else -> {
                if (place.tried) Text(
                    text = stringResource(R.string.recite_again_not_yet),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    PaperSmallButton(stringResource(R.string.recite_act_again), onClick = { actions.onAgain(place) })
                    PaperLink(
                        text = stringResource(if (playing) R.string.recite_act_stop_verse else R.string.peek_act_listen),
                        onClick = { actions.onListen(place) }
                    )
                    if (place.item.kind.isSlip) {
                        PaperLink(stringResource(R.string.recite_act_not_wrong), onClick = { actions.onSettle(place, false) }, soft = true)
                    }
                }
            }
        }
        Hairline(Modifier.padding(top = 8.dp))
    }
}

/** What became of the place, in the room its actions had; [onUndo] takes it back. */
@Composable
private fun Settled(text: String, onUndo: (() -> Unit)? = null) {
    Row(
        modifier = Modifier.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground)
        if (onUndo != null) PaperLink(stringResource(R.string.group_undo), onClick = onUndo, soft = true)
    }
}

/** Always in sight under the list: the pages recited, to be logged as revised. */
@Composable
private fun LogPages(end: ReciteEnd, onLog: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = PaperSpace.Gutter).padding(top = 8.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (end.logged) {
            Settled(stringResource(R.string.mushaf_revised_saved))
            return
        }
        val count = end.pages.size
        PrimaryButton(
            text = if (count == 1) stringResource(R.string.recite_log_page, end.pages.first())
            else pluralStringResource(R.plurals.recite_log_pages, count, count),
            onClick = onLog,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = stringResource(R.string.recite_log_suggested, end.outcome.localizedLabel()),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
