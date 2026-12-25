package com.example.mutqan.ui.mushaf

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.mutqan.R
import com.example.mutqan.domain.recite.NotedPlace
import com.example.mutqan.domain.recite.ReciteEngine
import com.example.mutqan.domain.recite.ReciteFiles
import com.example.mutqan.quran.QuranRepository
import com.example.mutqan.ui.components.FolioSheetInsets
import com.example.mutqan.ui.components.PaperChoice
import com.example.mutqan.ui.components.PaperLink
import com.example.mutqan.ui.components.PaperProgress
import com.example.mutqan.ui.components.PaperSpace
import com.example.mutqan.ui.components.PaperSwitch
import com.example.mutqan.ui.components.PrimaryButton
import com.example.mutqan.ui.recite.PlaceEntry
import com.example.mutqan.ui.recite.PlaceWords
import com.example.mutqan.ui.recite.label
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun megabytes(bytes: Long): Int = ((bytes + 500_000) / 1_000_000).toInt()

/** Reciting aloud: what it does and its one download; once that is here, what the page shows and how the phone tells of a mistake. */
@Composable
internal fun ReciteSheet(
    engine: ReciteEngine.State,
    filesHere: Boolean,
    covered: Boolean,
    onCovered: (Boolean) -> Unit,
    buzz: Boolean,
    onBuzz: (Boolean) -> Unit,
    knock: Boolean,
    onKnock: (Boolean) -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onStart: () -> Unit,
    onHistory: () -> Unit,
    onDismiss: () -> Unit
) {
    ReciteSheetFrame(onDismiss) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = PaperSpace.Gutter)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.recite_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (filesHere) {
                Column {
                    PaperChoice(
                        title = stringResource(R.string.recite_mode_show),
                        description = stringResource(R.string.recite_mode_show_hint),
                        selected = !covered,
                        onClick = { onCovered(false) }
                    )
                    PaperChoice(
                        title = stringResource(R.string.recite_mode_cover),
                        description = stringResource(R.string.recite_mode_cover_hint),
                        selected = covered,
                        onClick = { onCovered(true) }
                    )
                }
                Column {
                    SignalSwitch(stringResource(R.string.recite_buzz), stringResource(R.string.recite_buzz_hint), buzz, onBuzz)
                    SignalSwitch(stringResource(R.string.recite_knock), stringResource(R.string.recite_knock_hint), knock, onKnock)
                }
                Fact(Icons.Filled.Info, stringResource(R.string.recite_limits))
            } else {
                Text(
                    text = stringResource(R.string.recite_what),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Fact(Icons.Filled.Lock, stringResource(R.string.recite_private))
                    Fact(Icons.Filled.Info, stringResource(R.string.recite_limits))
                    Fact(Icons.Filled.Download, stringResource(R.string.recite_download_once))
                }
            }
            val total = megabytes(ReciteFiles.totalBytes)
            when {
                engine is ReciteEngine.State.Downloading -> {
                    PaperProgress(fraction = engine.bytes.toFloat() / ReciteFiles.totalBytes, modifier = Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = stringResource(R.string.recite_downloading, megabytes(engine.bytes), total),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        PaperLink(text = stringResource(R.string.btn_cancel), onClick = onCancel, soft = true)
                    }
                }
                filesHere -> {
                    PrimaryButton(
                        text = stringResource(R.string.recite_start),
                        onClick = onStart,
                        icon = Icons.Filled.Mic,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Column {
                        PaperLink(text = stringResource(R.string.recite_history_open), onClick = onHistory)
                        PaperLink(text = stringResource(R.string.recite_delete, total), onClick = onDelete, soft = true)
                    }
                }
                else -> {
                    if (engine is ReciteEngine.State.Failed && engine.downloading) {
                        Text(
                            text = stringResource(R.string.recite_download_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    PrimaryButton(
                        text = stringResource(R.string.recite_download, total),
                        onClick = onDownload,
                        icon = Icons.Filled.Download,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun SignalSwitch(title: String, hint: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = on, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        PaperSwitch(checked = on, onCheckedChange = null)
    }
}

@Composable
private fun Fact(icon: ImageVector, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** How a recitation went: how much was heard, and the places to look at again. It never says that a word was wrong. */
@Composable
internal fun ReciteReviewSheet(
    wordsRead: Int,
    places: List<NotedPlace>,
    onGo: (page: Int, ayahId: Int) -> Unit,
    onHistory: () -> Unit,
    onDismiss: () -> Unit
) {
    ReciteSheetFrame(onDismiss) {
        LazyColumn(contentPadding = PaddingValues(start = PaperSpace.Gutter, end = PaperSpace.Gutter, bottom = 16.dp)) {
            item {
                Text(
                    text = stringResource(if (places.isEmpty()) R.string.recite_review_none else R.string.recite_review_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
                // «Nothing noticed» must not be taken for more than it says.
                val note = stringResource(if (places.isEmpty()) R.string.recite_none_note else R.string.recite_review_note)
                Text(
                    text = pluralStringResource(R.plurals.recite_heard, wordsRead, wordsRead) + " " + note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
                )
            }
            items(places) { ReviewRow(it, onGo) }
            item { PaperLink(text = stringResource(R.string.recite_history_open), onClick = onHistory) }
        }
    }
}

@Composable
private fun ReviewRow(noted: NotedPlace, onGo: (page: Int, ayahId: Int) -> Unit) {
    val context = LocalContext.current
    val place by produceState<PlaceWords?>(null, noted.item) {
        value = withContext(Dispatchers.IO) { PlaceWords.of(noted.item, QuranRepository.getInstance(context)) }
    }
    val found = place ?: return
    val label = noted.item.kind.label() + if (noted.putRight) " · " + stringResource(R.string.recite_put_right) else ""
    PlaceEntry(found, label, onGo = { onGo(found.page, found.ayahId) })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReciteSheetFrame(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        contentWindowInsets = FolioSheetInsets,
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding(), content = content)
    }
}
