package org.qownnotes.mobile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext
import org.qownnotes.mobile.core.Note
import org.qownnotes.mobile.core.NoteListItem
import org.qownnotes.mobile.core.noteEmbedMarkup
import org.qownnotes.mobile.markdown.NoteEmbedSource
import org.qownnotes.mobile.markdown.PreparedNoteEmbeds
import org.qownnotes.mobile.markdown.noteEmbedHeadings

internal class NoteEmbedPreview(val embeds: PreparedNoteEmbeds?)

/** Observe only referenced bodies, including nested notes and changes outside list excerpts. */
internal fun ApplicationComponent.observeNoteEmbeds(host: Note, candidates: List<NoteListItem>) =
    flow {
        while (true) {
            val loaded = mutableMapOf<String, Note?>()
            val preview = markdownRenderer.prepareNoteEmbeds(host, candidates) { id ->
                val note = noteRepository.get(id)?.takeIf { it.accountId == host.accountId }
                loaded[id] = note
                note?.let { NoteEmbedSource(it, pendingImages(it) + pendingSharedImages(it)) }
            }
            emit(NoteEmbedPreview(preview))
            if (loaded.isEmpty()) break
            // A Room Flow emits its current value on subscription, covering changes made while
            // preparing the preview as well as subsequent edits, deletions, and pulls.
            merge(
                *loaded.map { (id, original) ->
                    noteRepository.observeNote(id).map { current ->
                        current?.takeIf { it.accountId == host.accountId } != original
                    }
                }.toTypedArray()
            ).first { it }
        }
    }.flowOn(Dispatchers.Default)

@Composable
internal fun NoteEmbedPicker(
    host: Note,
    notes: List<NoteListItem>,
    loadNote: suspend (String) -> Note?,
    onInsert: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val candidates = remember(host.localId, notes) {
        notes.filter { it.localId != host.localId && it.accountId == host.accountId }
            .filter { noteEmbedMarkup(it) != null }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
    }
    val selected = candidates.firstOrNull { it.localId == selectedId }
    var headings by remember(selected) { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(selected) {
        if (selected != null) {
            withContext(UiDispatcher) {
                headings = withContext(Dispatchers.Default) {
                    loadNote(selected.localId)?.takeIf { it.accountId == host.accountId }
                        ?.let { noteEmbedHeadings(it.content) }.orEmpty()
                }
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.insert_note_embed)) },
        text = {
            if (selected == null) {
                Column {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text(stringResource(R.string.note_embed_search)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("note-embed-search")
                    )
                    val matching = remember(candidates, query) {
                        candidates.filter {
                            it.title.contains(query, ignoreCase = true) ||
                                it.category.contains(query, ignoreCase = true)
                        }
                    }
                    if (matching.isEmpty()) {
                        Text(stringResource(R.string.note_embed_no_matches))
                    }
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(matching, key = { it.localId }) { note ->
                            ListItem(
                                modifier = Modifier.clickable { selectedId = note.localId },
                                supportingContent = if (note.category.isNotEmpty()) {
                                    { Text(note.category) }
                                } else {
                                    null
                                }
                            ) { Text(note.title) }
                        }
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                    item { Text(selected.title) }
                    item {
                        ListItem(
                            modifier = Modifier.clickable {
                                noteEmbedMarkup(selected)?.let(onInsert)
                            }
                        ) { Text(stringResource(R.string.note_embed_entire_note)) }
                    }
                    items(headings) { heading ->
                        val markup = noteEmbedMarkup(selected, heading)
                        if (markup != null) {
                            ListItem(
                                modifier = Modifier.clickable { onInsert(markup) }
                            ) { Text(heading) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
        dismissButton = if (selected != null) {
            {
                TextButton(onClick = { selectedId = null }) {
                    Text(stringResource(R.string.note_embed_choose_another))
                }
            }
        } else {
            null
        }
    )
}
