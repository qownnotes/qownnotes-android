package org.qownnotes.mobile

import android.text.format.DateFormat
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.qownnotes.mobile.core.Account
import org.qownnotes.mobile.core.BackendException
import org.qownnotes.mobile.core.DeckCardDetails
import org.qownnotes.mobile.core.DeckCardDraft
import org.qownnotes.mobile.core.DeckCardLink
import org.qownnotes.mobile.core.NextcloudDeck

/** The same external route as before, including the browser fallback when Deck is not installed. */
internal fun openDeckCardExternally(
    context: android.content.Context,
    component: ApplicationComponent,
    account: Account,
    url: String
) {
    if (!component.deckCardOpener.open(url, account)) {
        openSafeExternalUrl(context, url)
    }
}

@Composable
internal fun DeckCardLinkDialog(
    component: ApplicationComponent,
    account: Account,
    url: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val link = NextcloudDeck.parseCardLink(url, account.serverUrl) ?: return
    val remembered = remember(account.id, url) { component.settings.deckLinkOpening(account.id) }
    var editing by rememberSaveable(account.id, url) {
        mutableStateOf(remembered == DeckLinkOpening.QOWNNOTES)
    }
    var rememberChoice by rememberSaveable(account.id, url) { mutableStateOf(false) }
    LaunchedEffect(account.id, url) {
        if (remembered == DeckLinkOpening.DECK) {
            openDeckCardExternally(context, component, account, url)
            onDismiss()
        }
    }
    if (editing) {
        DeckCardEditorDialog(component, account, link, onDismiss = onDismiss)
    } else if (remembered != DeckLinkOpening.DECK) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.deck_open_card)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.deck_open_card_question))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .toggleable(
                                value = rememberChoice,
                                role = Role.Checkbox,
                                onValueChange = { rememberChoice = it }
                            )
                            .padding(vertical = 8.dp)
                            .testTag("deck-remember-opening")
                    ) {
                        Checkbox(checked = rememberChoice, onCheckedChange = null)
                        Text(stringResource(R.string.deck_remember_choice))
                    }
                    FilledTonalButton(
                        onClick = {
                            if (rememberChoice) {
                                component.settings.setDeckLinkOpening(
                                    account.id,
                                    DeckLinkOpening.QOWNNOTES
                                )
                            }
                            editing = true
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                            .testTag("deck-open-in-app")
                    ) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.IconSize)
                        )
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(stringResource(R.string.deck_edit_in_app))
                    }
                    OutlinedButton(
                        onClick = {
                            if (rememberChoice) {
                                component.settings.setDeckLinkOpening(
                                    account.id,
                                    DeckLinkOpening.DECK
                                )
                            }
                            openDeckCardExternally(context, component, account, url)
                            onDismiss()
                        },
                        modifier = Modifier.fillMaxWidth().testTag("deck-open-external")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.IconSize)
                        )
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(stringResource(R.string.deck_open_external))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_cancel)) }
            },
            modifier = Modifier.testTag("deck-opening-dialog")
        )
    }
}

@Composable
internal fun DeckCardEditorDialog(
    component: ApplicationComponent,
    account: Account,
    link: DeckCardLink,
    onDismiss: () -> Unit,
    onSaved: () -> Unit = onDismiss
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope { UiDispatcher }
    var original by rememberSaveable(account.id, link.idKey(), stateSaver = deckCardSnapshotSaver) {
        mutableStateOf<DeckCardDetails?>(null)
    }
    var loadRequest by remember { mutableIntStateOf(0) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var reloading by remember { mutableStateOf(false) }
    var confirmingArchive by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }
    var togglingDone by remember { mutableStateOf(false) }
    var doneChange by rememberSaveable { mutableStateOf(DeckDoneChange.NONE) }
    var movedToTitle by rememberSaveable { mutableStateOf<String?>(null) }
    // Whether the card already changed on the server, so that closing refreshes the caller.
    var changed by rememberSaveable { mutableStateOf(false) }
    val close = { if (changed) onSaved() else onDismiss() }
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var dueAt by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(account.id, link, loadRequest) {
        // Retain the reviewed snapshot as well as the input across recreation. Loading a newer
        // baseline underneath restored input would incorrectly authorize overwriting that version.
        if (original != null) return@LaunchedEffect
        loadError = null
        original = null
        try {
            val loaded = withContext(UiDispatcher) { component.deckCard(account.id, link) }
            original = loaded
            title = loaded.title
            description = loaded.description
            dueAt = loaded.dueAtEpochSeconds
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            loadError = deckErrorMessage(error, resources)
        }
    }
    val current = original
    AlertDialog(
        onDismissRequest = { if (!saving) close() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.deck_edit_card), modifier = Modifier.weight(1f))
                IconButton(
                    onClick = {
                        openDeckCardExternally(
                            context,
                            component,
                            account,
                            NextcloudDeck.cardUrl(account.serverUrl, link.boardId, link.cardId)
                        )
                    },
                    enabled = !saving,
                    modifier = Modifier.testTag("deck-edit-external")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = stringResource(R.string.deck_open_external)
                    )
                }
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())
            ) {
                if (current == null) {
                    if (loadError == null) {
                        DialogLoadingIndicator("deck-edit-loading")
                    } else {
                        DialogErrorPanel(
                            message = loadError.orEmpty(),
                            messageTag = "deck-edit-load-error",
                            onRetry = { loadRequest++ },
                            retryTag = "deck-edit-retry"
                        )
                    }
                } else {
                    val doneToggleShown =
                        current.editable && !current.archived && current.doneSupported
                    val doneBadgeShown = current.isDone && !doneToggleShown
                    if (!current.editable || current.archived || doneBadgeShown) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (doneBadgeShown) {
                                DeckBadge(
                                    icon = Icons.Filled.TaskAlt,
                                    text = stringResource(R.string.deck_done),
                                    container = MaterialTheme.colorScheme.primaryContainer,
                                    content = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.testTag("deck-edit-done-badge")
                                )
                            }
                            if (current.archived) {
                                DeckBadge(
                                    icon = Icons.Filled.Archive,
                                    text = stringResource(R.string.deck_archived),
                                    container = MaterialTheme.colorScheme.surfaceVariant,
                                    content = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!current.editable) {
                                DeckBadge(
                                    icon = Icons.Filled.Lock,
                                    text = stringResource(R.string.deck_read_only),
                                    container = MaterialTheme.colorScheme.tertiaryContainer,
                                    content = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }
                    AnimatedVisibility(
                        visible = doneChange != DeckDoneChange.NONE,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        DeckDoneChangeBanner(doneChange, movedToTitle)
                    }
                    if (doneToggleShown) {
                        DeckDoneToggle(
                            done = current.isDone,
                            doneAt = current.done,
                            busy = togglingDone,
                            enabled = !saving && NextcloudDeck.isValidCardTitle(title),
                            onToggle = {
                                val done = !current.isDone
                                saving = true
                                togglingDone = true
                                saveError = null
                                scope.launch {
                                    try {
                                        val result = component.setDeckCardDone(
                                            account.id,
                                            current,
                                            DeckCardDraft(title, description, dueAt),
                                            done
                                        )
                                        // Continue from the saved card, so that later edits are
                                        // checked against the version that includes this change.
                                        original = result.card
                                        title = result.card.title
                                        description = result.card.description
                                        dueAt = result.card.dueAtEpochSeconds
                                        movedToTitle = result.movedTo?.title
                                        doneChange = when {
                                            !result.card.isDone -> DeckDoneChange.REOPENED
                                            result.movedTo != null -> DeckDoneChange.DONE_AND_MOVED
                                            else -> DeckDoneChange.DONE
                                        }
                                        changed = true
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (error: Exception) {
                                        saveError = deckErrorMessage(error, resources)
                                    } finally {
                                        saving = false
                                        togglingDone = false
                                    }
                                }
                            }
                        )
                    }
                    val editable = current.editable && !saving
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text(stringResource(R.string.deck_card_title_label)) },
                            singleLine = true,
                            enabled = editable,
                            isError = !NextcloudDeck.isValidCardTitle(title),
                            supportingText =
                            if (title.length > NextcloudDeck.MAX_CARD_TITLE_LENGTH) {
                                {
                                    Text(
                                        stringResource(
                                            R.string.deck_card_title_too_long,
                                            NextcloudDeck.MAX_CARD_TITLE_LENGTH
                                        )
                                    )
                                }
                            } else {
                                null
                            },
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences
                            ),
                            modifier = Modifier.fillMaxWidth().testTag("deck-edit-title")
                        )
                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            label = { Text(stringResource(R.string.deck_card_description_label)) },
                            minLines = 4,
                            maxLines = 10,
                            enabled = editable,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences
                            ),
                            modifier = Modifier.fillMaxWidth().testTag("deck-edit-description")
                        )
                    }
                    DeckDueDateFields(dueAt, editable, "deck-edit", { dueAt = it })
                    saveError?.let {
                        DialogErrorPanel(
                            message = it,
                            messageTag = "deck-edit-error",
                            onRetry = { reloading = true },
                            retryTag = "deck-edit-reload",
                            retryLabel = stringResource(R.string.deck_reload_card),
                            retryEnabled = !saving
                        )
                    }
                }
                if (current != null && current.editable) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (!current.archived) {
                            DeckCardActionButton(
                                icon = Icons.Outlined.Archive,
                                text = stringResource(R.string.deck_archive),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                enabled = !saving,
                                onClick = { confirmingArchive = true },
                                modifier = Modifier.weight(1f).testTag("deck-edit-archive")
                            )
                        }
                        DeckCardActionButton(
                            icon = Icons.Filled.DeleteOutline,
                            text = stringResource(R.string.deck_delete),
                            color = MaterialTheme.colorScheme.error,
                            enabled = !saving,
                            onClick = { confirmingDelete = true },
                            modifier = Modifier.weight(1f).testTag("deck-edit-delete")
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val snapshot = original ?: return@TextButton
                    saving = true
                    saveError = null
                    scope.launch {
                        try {
                            component.updateDeckCard(
                                account.id,
                                snapshot,
                                DeckCardDraft(title, description, dueAt)
                            )
                            onSaved()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            saveError = deckErrorMessage(error, resources)
                        } finally {
                            saving = false
                        }
                    }
                },
                enabled =
                current?.editable == true && !saving && NextcloudDeck.isValidCardTitle(title),
                modifier = Modifier.testTag("deck-edit-save")
            ) { Text(stringResource(if (saving) R.string.deck_saving else R.string.deck_save)) }
        },
        dismissButton = {
            TextButton(
                onClick = close,
                enabled = !saving,
                modifier = Modifier.testTag("deck-edit-close")
            ) {
                Text(stringResource(R.string.action_close))
            }
        },
        modifier = Modifier.testTag("deck-edit-dialog")
    )
    if (confirmingArchive && current != null) {
        AlertDialog(
            onDismissRequest = { if (!saving) confirmingArchive = false },
            icon = { Icon(Icons.Filled.Archive, contentDescription = null) },
            title = { Text(stringResource(R.string.deck_archive_card)) },
            text = { Text(stringResource(R.string.deck_archive_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    saving = true
                    saveError = null
                    scope.launch {
                        try {
                            component.archiveDeckCard(account.id, current)
                            confirmingArchive = false
                            onSaved()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            confirmingArchive = false
                            saveError = deckErrorMessage(error, resources)
                        } finally {
                            saving = false
                        }
                    }
                }, enabled = !saving, modifier = Modifier.testTag("deck-confirm-archive")) {
                    Text(stringResource(R.string.deck_archive_card))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmingArchive = false },
                    enabled = !saving,
                    modifier = Modifier.testTag("deck-cancel-archive")
                ) {
                    Text(stringResource(R.string.ui_cancel))
                }
            }
        )
    }
    if (confirmingDelete && current != null) {
        AlertDialog(
            onDismissRequest = { if (!saving) confirmingDelete = false },
            icon = {
                Icon(
                    Icons.Filled.DeleteOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text(stringResource(R.string.deck_delete_card_question)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            current.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                        )
                    }
                    Text(stringResource(R.string.deck_delete_confirm))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        saving = true
                        saveError = null
                        scope.launch {
                            try {
                                component.deleteDeckCard(account.id, current)
                                confirmingDelete = false
                                Toast.makeText(
                                    context,
                                    R.string.deck_card_deleted,
                                    Toast.LENGTH_SHORT
                                ).show()
                                onSaved()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (error: Exception) {
                                confirmingDelete = false
                                saveError = deckErrorMessage(error, resources)
                            } finally {
                                saving = false
                            }
                        }
                    },
                    enabled = !saving,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.testTag("deck-confirm-delete")
                ) {
                    Text(stringResource(R.string.deck_delete_card))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmingDelete = false },
                    enabled = !saving,
                    modifier = Modifier.testTag("deck-cancel-delete")
                ) {
                    Text(stringResource(R.string.ui_cancel))
                }
            }
        )
    }
    if (reloading) {
        AlertDialog(
            onDismissRequest = { reloading = false },
            icon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
            title = { Text(stringResource(R.string.deck_reload_card)) },
            text = { Text(stringResource(R.string.deck_reload_discard)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        reloading = false
                        original = null
                        saveError = null
                        loadRequest++
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier.testTag("deck-edit-confirm-reload")
                ) {
                    Text(stringResource(R.string.ui_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    reloading = false
                }) { Text(stringResource(R.string.ui_cancel)) }
            }
        )
    }
}

private fun DeckCardLink.idKey() = "$boardId/$cardId"

private val deckCardSnapshotSaver = listSaver<DeckCardDetails?, Any>(
    save = { card ->
        if (card == null) {
            emptyList()
        } else {
            listOf(
                card.id, card.boardId, card.stackId, card.title, card.description,
                card.dueAtEpochSeconds ?: Long.MIN_VALUE, card.owner, card.order, card.type,
                card.archived, card.startDate.orEmpty(), card.etag.orEmpty(), card.editable,
                card.done.orEmpty(), card.doneSupported
            )
        }
    },
    restore = { values ->
        if (values.isEmpty()) {
            null
        } else {
            DeckCardDetails(
                values[0] as Long, values[1] as Long, values[2] as Long,
                values[3] as String, values[4] as String,
                (values[5] as Long).takeUnless { it == Long.MIN_VALUE },
                values[6] as String, values[7] as Int, values[8] as String,
                values[9] as Boolean, (values[10] as String).ifEmpty { null },
                (values[11] as String).ifEmpty { null }, values[12] as Boolean,
                (values[13] as String).ifEmpty { null }, values[14] as Boolean
            )
        }
    }
)

@Composable
private fun DeckCardActionButton(
    icon: ImageVector,
    text: String,
    color: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
        border = BorderStroke(
            1.dp,
            if (color == MaterialTheme.colorScheme.error) {
                color.copy(alpha = if (enabled) 0.5f else 0.12f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = modifier
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private enum class DeckDoneChange { NONE, DONE, DONE_AND_MOVED, REOPENED }

/** The completion state as a large checkbox tile, the most prominent action of a card. */
@Composable
private fun DeckDoneToggle(
    done: Boolean,
    doneAt: String?,
    busy: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    val container by animateColorAsState(
        if (done) colors.primaryContainer else colors.surfaceContainerLowest,
        label = "deck-done-container"
    )
    val outline by animateColorAsState(
        if (done) colors.primaryContainer else colors.outlineVariant,
        label = "deck-done-outline"
    )
    val content by animateColorAsState(
        if (done) colors.onPrimaryContainer else colors.onSurface,
        label = "deck-done-content"
    )
    val indicator by animateColorAsState(
        if (done) colors.primary else Color.Transparent,
        label = "deck-done-indicator"
    )
    val indicatorBorder by animateColorAsState(
        if (done) colors.primary else colors.outline,
        label = "deck-done-indicator-border"
    )
    val completedAt = doneAt?.let { formatDeckDoneDate(it, LocalResources.current) }
    Surface(
        color = container,
        contentColor = content,
        shape = shape,
        border = BorderStroke(1.dp, outline),
        modifier = Modifier.fillMaxWidth()
            .clip(shape)
            .toggleable(
                value = done,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onToggle() }
            )
            .alpha(if (enabled || busy) 1f else 0.6f)
            .testTag("deck-edit-done")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(28.dp)
                    .clip(CircleShape)
                    .background(indicator)
                    .border(2.dp, indicatorBorder, CircleShape)
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        color = if (done) colors.onPrimary else colors.primary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                } else {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = done,
                        enter = scaleIn() + fadeIn(),
                        exit = scaleOut() + fadeOut()
                    ) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            tint = colors.onPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f).animateContentSize()
            ) {
                Text(
                    stringResource(if (done) R.string.deck_done else R.string.deck_mark_done),
                    style = MaterialTheme.typography.titleMedium
                )
                val detail = if (done) completedAt else stringResource(R.string.deck_mark_done_hint)
                detail?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalContentColor.current.copy(alpha = 0.78f)
                    )
                }
            }
            if (done) {
                Text(
                    stringResource(R.string.deck_reopen),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.primary
                )
            }
        }
    }
}

/** Confirms what marking a card as done or not done did, including Deck's automatic move. */
@Composable
private fun DeckDoneChangeBanner(change: DeckDoneChange, movedToTitle: String?) {
    if (change == DeckDoneChange.NONE) return
    val moved = change == DeckDoneChange.DONE_AND_MOVED && movedToTitle != null
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .testTag("deck-edit-done-message")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Icon(
                when {
                    moved -> Icons.AutoMirrored.Filled.DriveFileMove
                    change == DeckDoneChange.REOPENED -> Icons.Filled.Replay
                    else -> Icons.Filled.TaskAlt
                },
                contentDescription = null
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    when {
                        moved -> stringResource(R.string.deck_card_moved_to, movedToTitle.orEmpty())
                        change == DeckDoneChange.REOPENED ->
                            stringResource(R.string.deck_card_marked_not_done)
                        else -> stringResource(R.string.deck_card_marked_done)
                    },
                    style = MaterialTheme.typography.titleSmall
                )
                if (moved) {
                    Text(
                        stringResource(R.string.deck_card_moved_hint),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

/**
 * When the card was completed, relative to now. Deck reports ISO-8601 dates with an offset;
 * anything else is not shown rather than guessed.
 */
private fun formatDeckDoneDate(value: String, resources: android.content.res.Resources): String? {
    val instant = try {
        OffsetDateTime.parse(value).toInstant()
    } catch (error: DateTimeParseException) {
        try {
            Instant.parse(value)
        } catch (error: DateTimeParseException) {
            return null
        }
    }
    val now = System.currentTimeMillis()
    // A server clock slightly ahead of the device must not read as a completion in the future.
    if (now - instant.toEpochMilli() < DateUtils.MINUTE_IN_MILLIS) {
        return resources.getString(R.string.deck_done_just_now)
    }
    val relative = DateUtils.getRelativeTimeSpanString(
        instant.toEpochMilli(),
        now,
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE
    )
    return resources.getString(R.string.deck_done_since, relative)
}

internal fun deckErrorMessage(error: Exception, resources: android.content.res.Resources): String =
    when (error) {
        is BackendException.Conflict -> resources.getString(R.string.deck_card_changed)
        is BackendException.RemoteMissing -> resources.getString(R.string.deck_card_missing)
        else -> error.message ?: resources.getString(R.string.deck_card_request_failed)
    }

@Composable
private fun DeckDueButton(
    icon: ImageVector,
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        modifier = modifier
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeckDueDateFields(
    dueAt: Long?,
    enabled: Boolean,
    tag: String,
    onChange: (Long?) -> Unit
) {
    val context = LocalContext.current
    var fallbackDueAt by rememberSaveable {
        mutableStateOf(Instant.now().plusSeconds(3600).epochSecond / 60 * 60)
    }
    var choosingDate by remember { mutableStateOf(false) }
    var choosingTime by remember { mutableStateOf(false) }
    val dateTime = Instant.ofEpochSecond(dueAt ?: fallbackDueAt).atZone(ZoneId.systemDefault())
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
                .clip(MaterialTheme.shapes.small)
                .toggleable(
                    value = dueAt != null,
                    enabled = enabled,
                    role = Role.Checkbox,
                    onValueChange = { checked ->
                        if (checked) {
                            onChange(fallbackDueAt)
                        } else {
                            fallbackDueAt = dueAt ?: fallbackDueAt
                            onChange(null)
                        }
                    }
                )
                .padding(vertical = 8.dp)
                .testTag("$tag-due-toggle")
        ) {
            Checkbox(checked = dueAt != null, onCheckedChange = null, enabled = enabled)
            Text(
                stringResource(R.string.deck_due_date),
                style = MaterialTheme.typography.bodyLarge
            )
        }
        if (dueAt != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                DeckDueButton(
                    icon = Icons.Filled.Event,
                    text = dateTime.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
                    enabled = enabled,
                    onClick = { choosingDate = true },
                    modifier = Modifier.weight(1f).testTag("$tag-due-date")
                )
                DeckDueButton(
                    icon = Icons.Filled.Schedule,
                    text = dateTime.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)),
                    enabled = enabled,
                    onClick = { choosingTime = true },
                    modifier = Modifier.weight(1f).testTag("$tag-due-time")
                )
            }
        }
    }
    if (choosingDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = dateTime.toLocalDate()
                .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { choosingDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        onChange(
                            dateTime.with(
                                Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                            ).toEpochSecond()
                        )
                    }
                    choosingDate = false
                }) { Text(stringResource(R.string.ui_ok)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    choosingDate = false
                }) { Text(stringResource(R.string.ui_cancel)) }
            }
        ) { DatePicker(state = state) }
    }
    if (choosingTime) {
        val state =
            rememberTimePickerState(
                dateTime.hour,
                dateTime.minute,
                DateFormat.is24HourFormat(context)
            )
        AlertDialog(
            onDismissRequest = { choosingTime = false },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    onChange(
                        dateTime.withHour(
                            state.hour
                        ).withMinute(state.minute).withSecond(0).toEpochSecond()
                    )
                    choosingTime = false
                }) { Text(stringResource(R.string.ui_ok)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    choosingTime = false
                }) { Text(stringResource(R.string.ui_cancel)) }
            }
        )
    }
}
