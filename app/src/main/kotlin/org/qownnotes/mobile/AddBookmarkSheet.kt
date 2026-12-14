package org.qownnotes.mobile

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sell
import androidx.compose.material.icons.filled.Title
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.qownnotes.mobile.core.Account
import org.qownnotes.mobile.core.Bookmark
import org.qownnotes.mobile.core.PageTitles
import org.qownnotes.mobile.core.cleanBookmarkName
import org.qownnotes.mobile.core.normalizeBookmarkUrl
import org.qownnotes.mobile.core.parseBookmarkTags
import org.qownnotes.mobile.core.parseBookmarks

private enum class TitleLookup { IDLE, LOADING, FOUND, FAILED }

private val bookmarkUrlPattern = Regex("""[\w-]+://\S+""")

/**
 * A bottom sheet that saves a web address as a bookmark, looking up the page title on its own.
 *
 * [initialName] is a name the sharing application already offered; with one, the title is only
 * looked up on request. [onSaved] is told about the saved bookmark; when [showConfirmation] is set
 * the sheet first shows that it was saved and then closes itself.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddBookmarkSheet(
    component: ApplicationComponent,
    accounts: List<Account>,
    initialAccountId: String?,
    initialUrl: String,
    initialName: String?,
    canChooseAccount: Boolean,
    showConfirmation: Boolean,
    onDismiss: () -> Unit,
    onSaved: (accountId: String, result: BookmarkAddResult) -> Unit = { _, _ -> },
    onViewBookmarks: ((accountId: String) -> Unit)? = null,
    missingLinkNotice: Boolean = false
) {
    val sheetState = rememberExpandedSheetState()
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    // The confirmation closes the sheet on its own, so a button tapped at the same moment must
    // not close it a second time.
    val hideThen: (() -> Unit) -> Unit = { then ->
        if (!closing) {
            closing = true
            scope.launch { sheetState.hide() }.invokeOnCompletion { then() }
        }
    }
    val close: () -> Unit = { hideThen(onDismiss) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetGesturesEnabled = !saving,
        modifier = Modifier.testTag("add-bookmark-sheet")
    ) {
        AddBookmarkContent(
            component = component,
            accounts = accounts,
            initialAccountId = initialAccountId,
            initialUrl = initialUrl,
            initialName = initialName,
            canChooseAccount = canChooseAccount,
            showConfirmation = showConfirmation,
            missingLinkNotice = missingLinkNotice,
            onSavingChange = { saving = it },
            onClose = close,
            onSaved = { accountId, result ->
                onSaved(accountId, result)
                if (!showConfirmation) close()
            },
            onViewBookmarks = onViewBookmarks?.let { view ->
                { accountId: String -> hideThen { view(accountId) } }
            }
        )
    }
}

@Composable
private fun AddBookmarkContent(
    component: ApplicationComponent,
    accounts: List<Account>,
    initialAccountId: String?,
    initialUrl: String,
    initialName: String?,
    canChooseAccount: Boolean,
    showConfirmation: Boolean,
    missingLinkNotice: Boolean,
    onSavingChange: (Boolean) -> Unit,
    onClose: () -> Unit,
    onSaved: (String, BookmarkAddResult) -> Unit,
    onViewBookmarks: ((String) -> Unit)?
) {
    var accountId by rememberSaveable {
        mutableStateOf(
            accounts.firstOrNull { it.id == initialAccountId }?.id ?: accounts.first().id
        )
    }
    val account = accounts.firstOrNull { it.id == accountId } ?: accounts.first()
    var savedKind by rememberSaveable { mutableStateOf<String?>(null) }

    AnimatedContent(
        targetState = savedKind,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "add-bookmark-state"
    ) { kind ->
        if (kind == null) {
            AddBookmarkForm(
                component = component,
                accounts = accounts,
                account = account,
                canChooseAccount = canChooseAccount,
                initialUrl = initialUrl,
                initialName = initialName,
                missingLinkNotice = missingLinkNotice,
                onSelectAccount = { accountId = it },
                onSavingChange = onSavingChange,
                onCancel = onClose,
                onSaved = { result ->
                    onSaved(account.id, result)
                    if (showConfirmation) {
                        savedKind = if (result is BookmarkAddResult.Updated) "updated" else "added"
                    }
                }
            )
        } else {
            val path by remember(component, account.id) {
                component.settings.bookmarksPath(account.id)
            }.collectAsStateWithLifecycle(context = UiDispatcher)
            BookmarkSavedConfirmation(
                updated = kind == "updated",
                path = path,
                accountName = account.displayName.takeIf { accounts.size > 1 },
                onDone = onClose,
                onViewBookmarks = onViewBookmarks?.let { { it(account.id) } }
            )
            LaunchedEffect(Unit) {
                delay(CONFIRMATION_MILLIS)
                onClose()
            }
        }
    }
}

@Composable
private fun AddBookmarkForm(
    component: ApplicationComponent,
    accounts: List<Account>,
    account: Account,
    canChooseAccount: Boolean,
    initialUrl: String,
    initialName: String?,
    missingLinkNotice: Boolean,
    onSelectAccount: (String) -> Unit,
    onSavingChange: (Boolean) -> Unit,
    onCancel: () -> Unit,
    onSaved: (BookmarkAddResult) -> Unit
) {
    var url by rememberSaveable { mutableStateOf(initialUrl) }
    var editingUrl by rememberSaveable { mutableStateOf(initialUrl.isBlank()) }
    var name by rememberSaveable { mutableStateOf(initialName.orEmpty()) }
    // A name the user typed, or the sharing application offered, is never replaced on its own.
    var nameChosen by rememberSaveable { mutableStateOf(!initialName.isNullOrBlank()) }
    var tags by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var titleRequest by rememberSaveable { mutableIntStateOf(0) }
    var lookedUp by rememberSaveable { mutableStateOf<String?>(null) }
    var lookup by rememberSaveable { mutableStateOf(TitleLookup.IDLE) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val clipboard = LocalClipboardManager.current

    val bookmarkUrl = normalizeBookmarkUrl(url)
    val urlValid = bookmarkUrlPattern.matches(bookmarkUrl)
    val fetchable = PageTitles.isFetchable(bookmarkUrl)
    val host = PageTitles.hostOf(bookmarkUrl)

    // Looks the title up whenever the address changes, unless a name was already chosen, and
    // again whenever the user asks for it.
    LaunchedEffect(bookmarkUrl, titleRequest) {
        val key = "$titleRequest|$bookmarkUrl"
        if (lookedUp == key && lookup != TitleLookup.LOADING) return@LaunchedEffect
        if (!fetchable || nameChosen) {
            lookup = TitleLookup.IDLE
            return@LaunchedEffect
        }
        // Waits for typing to pause, and lets the sheet settle before the first request.
        delay(if (lookedUp == null) 150 else 500)
        lookup = TitleLookup.LOADING
        val title = try {
            component.fetchPageTitle(bookmarkUrl)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        lookedUp = key
        lookup = when {
            nameChosen -> TitleLookup.IDLE
            title == null -> TitleLookup.FAILED
            else -> {
                name = title
                TitleLookup.FOUND
            }
        }
    }

    val sourceFlow = remember(component, account.id) { component.observeBookmarksNote(account.id) }
    val source by sourceFlow.collectAsStateWithLifecycle(
        initialValue = null as BookmarksNote?,
        context = UiDispatcher
    )
    val resolved = source as? BookmarksNote.Resolved
    val note = resolved?.note
    val existingBookmarks = remember(note?.content) {
        note?.content?.let(::parseBookmarks).orEmpty()
    }
    val duplicate = existingBookmarks.firstOrNull { it.url == bookmarkUrl }
    val selectedTags = parseBookmarkTags(tags)
    val tagSuggestions = remember(existingBookmarks, duplicate) {
        existingBookmarks.flatMap(Bookmark::tags).groupingBy { it }.eachCount()
            .entries.sortedWith(
                compareByDescending<Map.Entry<String, Int>> {
                    it.value
                }.thenBy { it.key }
            )
            .map { it.key }
    }
    val blocked = when {
        source is BookmarksNote.InvalidPath -> R.string.bookmarks_invalid_path
        note != null && !component.canChangeBookmarks(note) -> R.string.bookmark_add_not_editable
        else -> null
    }

    val finalName = cleanBookmarkName(name).ifEmpty { host.orEmpty() }
    val bookmark = Bookmark(
        url = bookmarkUrl,
        name = finalName,
        tags = selectedTags,
        description = description.replace(Regex("""\s+"""), " ").trim()
    )
    val descriptionHasTag = bookmark.description.contains('#')
    val tagsInvalid = selectedTags.any { it.contains('#') }
    val canSave = !saving && source != null && blocked == null && urlValid &&
        finalName.isNotEmpty() && !descriptionHasTag && !tagsInvalid

    val save = {
        focusManager.clearFocus()
        saving = true
        onSavingChange(true)
        error = null
        scope.launch {
            val result = try {
                component.addBookmark(account.id, bookmark)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                BookmarkAddResult.Failed
            } finally {
                saving = false
                onSavingChange(false)
            }
            when (result) {
                is BookmarkAddResult.Added, is BookmarkAddResult.Updated -> {
                    component.settings.setLastBookmarkAccountId(account.id)
                    onSaved(result)
                }
                BookmarkAddResult.InvalidPath -> error = R.string.bookmarks_invalid_path
                BookmarkAddResult.Invalid -> error = R.string.bookmark_add_invalid
                BookmarkAddResult.NotEditable -> error = R.string.bookmark_add_not_editable
                BookmarkAddResult.BeingEdited -> error = R.string.bookmark_add_being_edited
                BookmarkAddResult.Failed -> error = R.string.bookmark_add_failed
            }
        }
        Unit
    }
    val nextField = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) })

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, bottom = 24.dp)
    ) {
        SheetHeader(
            accounts = accounts,
            account = account,
            path = resolved?.path,
            canChooseAccount = canChooseAccount && accounts.size > 1 && !saving,
            onSelectAccount = onSelectAccount
        )

        if (missingLinkNotice && initialUrl.isBlank()) {
            DialogNotice(stringResource(R.string.bookmark_add_no_link))
        }

        Crossfade(
            targetState = editingUrl || !urlValid,
            label = "add-bookmark-url"
        ) { editing ->
            if (editing) {
                OutlinedTextField(
                    value = url,
                    onValueChange = {
                        url = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.bookmarks_edit_url)) },
                    placeholder = { Text("https://") },
                    leadingIcon = { Icon(Icons.Filled.Link, contentDescription = null) },
                    trailingIcon = if (url.isEmpty()) {
                        {
                            IconButton(
                                onClick = {
                                    clipboard.getText()?.text
                                        ?.let { PageTitles.findUrl(it) ?: it.trim() }
                                        ?.let { url = it }
                                },
                                modifier = Modifier.testTag("add-bookmark-paste")
                            ) {
                                Icon(
                                    Icons.Filled.ContentPaste,
                                    contentDescription = stringResource(R.string.bookmark_add_paste)
                                )
                            }
                        }
                    } else {
                        null
                    },
                    isError = url.isNotBlank() && !urlValid,
                    supportingText = if (url.isNotBlank() && !urlValid) {
                        { Text(stringResource(R.string.bookmark_add_invalid_url)) }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next
                    ),
                    keyboardActions = nextField,
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth().testTag("add-bookmark-url")
                )
            } else {
                LinkPreview(
                    host = host ?: bookmarkUrl,
                    url = bookmarkUrl,
                    enabled = !saving,
                    onEdit = { editingUrl = true }
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = {
                    // Long page titles wrap, but a bookmark name stays on one line.
                    name = it.replace(Regex("[\r\n]+"), " ")
                    nameChosen = name.isNotBlank()
                    error = null
                },
                label = { Text(stringResource(R.string.bookmarks_edit_name)) },
                placeholder = host?.let { { Text(it) } },
                leadingIcon = { Icon(Icons.Filled.Title, contentDescription = null) },
                trailingIcon = {
                    TitleLookupAction(
                        lookup = lookup,
                        enabled = fetchable && !saving,
                        onLookup = {
                            nameChosen = false
                            titleRequest++
                        }
                    )
                },
                supportingText = {
                    TitleLookupStatus(lookup = lookup, host = host.takeIf { name.isBlank() })
                },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Next
                ),
                keyboardActions = nextField,
                maxLines = 3,
                enabled = !saving,
                modifier = Modifier.fillMaxWidth().testTag("add-bookmark-name")
            )
            OutlinedTextField(
                value = tags,
                onValueChange = { tags = it },
                label = { Text(stringResource(R.string.bookmarks_edit_tags)) },
                placeholder = { Text(stringResource(R.string.bookmark_add_tags_placeholder)) },
                leadingIcon = { Icon(Icons.Filled.Sell, contentDescription = null) },
                isError = tagsInvalid,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    imeAction = ImeAction.Next
                ),
                keyboardActions = nextField,
                singleLine = true,
                enabled = !saving,
                modifier = Modifier.fillMaxWidth().testTag("add-bookmark-tags")
            )
            if (tagSuggestions.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .testTag("add-bookmark-tag-suggestions")
                ) {
                    tagSuggestions.forEach { tag ->
                        val selected = tag in selectedTags
                        FilterChip(
                            selected = selected,
                            enabled = !saving,
                            onClick = {
                                val next = if (selected) selectedTags - tag else selectedTags + tag
                                tags = next.joinToString(" ") { "#$it" }
                            },
                            leadingIcon = if (selected) {
                                {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(FilterChipDefaults.IconSize)
                                    )
                                }
                            } else {
                                null
                            },
                            label = { Text("#$tag") },
                            modifier = Modifier.testTag("add-bookmark-tag-$tag")
                        )
                    }
                }
            }
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text(stringResource(R.string.bookmarks_edit_description)) },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Notes, contentDescription = null) },
                isError = descriptionHasTag,
                supportingText = if (descriptionHasTag) {
                    { Text(stringResource(R.string.bookmark_add_description_tags)) }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = {
                    if (canSave) save() else focusManager.clearFocus()
                }),
                singleLine = true,
                enabled = !saving,
                modifier = Modifier.fillMaxWidth().testTag("add-bookmark-description")
            )
        }

        AnimatedVisibility(
            visible = duplicate != null && blocked == null,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            duplicate?.let {
                SheetPanel(
                    icon = Icons.Filled.BookmarkAdded,
                    text = stringResource(
                        R.string.bookmark_add_duplicate,
                        it.name.ifBlank { it.url }
                    ),
                    tag = "add-bookmark-duplicate"
                )
            }
        }
        if (resolved != null && note == null && blocked == null) {
            DialogNotice(stringResource(R.string.bookmark_add_creates_note, resolved.path))
        }
        (error ?: blocked)?.let { message ->
            DialogErrorPanel(message = stringResource(message), messageTag = "add-bookmark-error")
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            TextButton(onClick = onCancel, enabled = !saving) {
                Text(stringResource(R.string.ui_cancel))
            }
            Button(
                onClick = save,
                enabled = canSave,
                modifier = Modifier.testTag("add-bookmark-save")
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.action_saving))
                } else {
                    IconLabel(
                        if (duplicate !=
                            null
                        ) {
                            Icons.Filled.BookmarkAdded
                        } else {
                            Icons.Filled.BookmarkAdd
                        },
                        stringResource(
                            if (duplicate != null) {
                                R.string.bookmark_add_update
                            } else {
                                R.string.bookmarks_edit_save
                            }
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun SheetHeader(
    accounts: List<Account>,
    account: Account,
    path: String?,
    canChooseAccount: Boolean,
    onSelectAccount: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(48.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.BookmarkAdd, contentDescription = null)
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(R.string.bookmark_add_title),
                style = MaterialTheme.typography.titleLarge
            )
            val destination = listOfNotNull(
                path,
                account.displayName.takeIf { accounts.size > 1 }
            ).joinToString(" · ")
            Box {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.testTag("add-bookmark-account")
                ) {
                    Text(
                        destination,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (canChooseAccount) {
                        IconButton(onClick = { expanded = true }, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Filled.ExpandMore,
                                contentDescription = stringResource(R.string.bookmark_add_account),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    accounts.forEach { item ->
                        DropdownMenuItem(
                            text = { Text(item.displayName) },
                            leadingIcon = if (item.id == account.id) {
                                { Icon(Icons.Filled.Check, contentDescription = null) }
                            } else {
                                null
                            },
                            onClick = {
                                expanded = false
                                onSelectAccount(item.id)
                            },
                            modifier = Modifier.testTag("add-bookmark-account-${item.id}")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LinkPreview(host: String, url: String, enabled: Boolean, onEdit: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().testTag("add-bookmark-link")
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp)
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.Public,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    host,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onEdit,
                enabled = enabled,
                modifier = Modifier.testTag("add-bookmark-edit-url")
            ) {
                Icon(
                    Icons.Filled.Edit,
                    contentDescription = stringResource(R.string.bookmark_add_edit_url),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun TitleLookupAction(lookup: TitleLookup, enabled: Boolean, onLookup: () -> Unit) {
    Crossfade(targetState = lookup == TitleLookup.LOADING, label = "title-lookup") { loading ->
        if (loading) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp)) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp).testTag("add-bookmark-title-loading")
                )
            }
        } else {
            IconButton(
                onClick = onLookup,
                enabled = enabled,
                modifier = Modifier.testTag("add-bookmark-fetch-title")
            ) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = stringResource(R.string.bookmark_add_fetch_title)
                )
            }
        }
    }
}

@Composable
private fun TitleLookupStatus(lookup: TitleLookup, host: String?) {
    val text = when (lookup) {
        TitleLookup.LOADING -> stringResource(R.string.bookmark_add_fetching)
        TitleLookup.FOUND -> stringResource(R.string.bookmark_add_fetched)
        TitleLookup.FAILED -> stringResource(R.string.bookmark_add_fetch_failed)
        TitleLookup.IDLE -> null
    } ?: host?.let { stringResource(R.string.bookmark_add_name_fallback, it) }
    Text(
        text.orEmpty(),
        modifier = Modifier.testTag("add-bookmark-title-status")
            .semantics { liveRegion = LiveRegionMode.Polite }
    )
}

@Composable
private fun SheetPanel(icon: ImageVector, text: String, tag: String) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag(tag)
            )
        }
    }
}

@Composable
private fun BookmarkSavedConfirmation(
    updated: Boolean,
    path: String,
    accountName: String?,
    onDone: () -> Unit,
    onViewBookmarks: (() -> Unit)?
) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val scale by animateFloatAsState(
        targetValue = if (shown) 1f else 0.4f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "saved-check"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 32.dp)
            .testTag("add-bookmark-success")
    ) {
        AnimatedVisibility(visible = shown, enter = fadeIn() + scaleIn()) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(72.dp).scale(scale)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(
                if (updated) R.string.bookmark_add_updated else R.string.bookmark_add_saved
            ),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
        Text(
            listOfNotNull(path, accountName).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (onViewBookmarks != null) {
                OutlinedButton(
                    onClick = onViewBookmarks,
                    modifier = Modifier.testTag("add-bookmark-view")
                ) {
                    Text(stringResource(R.string.bookmark_add_view))
                }
            }
            Button(onClick = onDone, modifier = Modifier.testTag("add-bookmark-done")) {
                Text(stringResource(R.string.bookmark_add_done))
            }
        }
    }
}

/** A modal sheet state that opens fully expanded, without a half-open stop. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberExpandedSheetState(): SheetState = rememberBottomSheetState(
    initialValue = SheetValue.Hidden,
    enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
)

private const val CONFIRMATION_MILLIS = 2_500L
