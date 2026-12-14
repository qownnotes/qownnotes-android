package org.qownnotes.mobile

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.qownnotes.mobile.core.Account
import org.qownnotes.mobile.core.PageTitles
import org.qownnotes.mobile.core.SharedText
import org.qownnotes.mobile.core.cleanBookmarkName

/** Routes shares and offers a choice over the sharing app when the text contains a web address. */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val share = intent
        if (share.action != Intent.ACTION_SEND) {
            finish()
            return
        }

        val file = sharedFileUri(share)
        if (file != null || share.type?.startsWith("text/") != true) {
            if (savedInstanceState == null) openSharedFile(share, file) else finish()
            return
        }

        val shared = sharedTextOf(share)
        if (shared == null) {
            finish()
            return
        }
        val bookmark = sharedBookmarkOf(shared)
        if (bookmark == null) {
            if (savedInstanceState == null) openNote(shared) else finish()
            return
        }

        enableEdgeToEdge()
        val component = (applicationContext as QOwnNotesApplication).component
        setContent {
            QOwnNotesTheme {
                var savingBookmark by rememberSaveable { mutableStateOf(false) }
                if (savingBookmark) {
                    SharedBookmarkSheet(
                        component = component,
                        bookmark = bookmark,
                        onDismiss = ::finish,
                        onOpenApp = { openApp(Intent(Intent.ACTION_MAIN)) },
                        onViewBookmarks = { accountId ->
                            component.receiveWidgetRequest(WidgetRequest.OpenBookmarks(accountId))
                            openApp(Intent(Intent.ACTION_MAIN))
                        }
                    )
                } else {
                    SharedLinkDialog(
                        bookmark = bookmark,
                        onNewNote = { openNote(shared) },
                        onSaveBookmark = { savingBookmark = true },
                        onDismiss = ::finish
                    )
                }
            }
        }
    }

    private fun openSharedFile(share: Intent, file: Uri?) {
        if (
            file?.scheme == "content" &&
            share.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0 &&
            hasSharedFileReadGrant(file)
        ) {
            // MainActivity needs its own temporary grant to keep reading after this window closes.
            val forwarded = Intent(Intent.ACTION_SEND)
                .setType(share.type)
                .putExtra(Intent.EXTRA_STREAM, file)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .apply { clipData = ClipData.newRawUri(null, file) }
            try {
                openApp(forwarded)
                return
            } catch (_: SecurityException) {
                // The original app can revoke the grant before it is forwarded.
            }
        }
        // An empty file share tells MainActivity to show its existing unreadable-file message.
        openApp(Intent(Intent.ACTION_SEND))
    }

    private fun openNote(shared: SharedText) = openApp(
        Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, shared.text)
            .putExtra(Intent.EXTRA_SUBJECT, shared.subject)
    )

    private fun openApp(intent: Intent) {
        if (isFinishing) return
        startActivity(
            intent.setClass(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finish()
    }
}

/** The web address and name a share offers for a bookmark. */
internal data class SharedBookmark(val url: String, val name: String?)

/**
 * Reads a bookmark from a share. Browsers send the address as the text and the page title as the
 * subject; other applications mention the address within a message.
 */
internal fun sharedBookmarkOf(shared: SharedText): SharedBookmark? {
    val url = PageTitles.findUrl(shared.text) ?: shared.subject?.let(PageTitles::findUrl)
        ?: return null
    // Some applications send the address again as the subject, which is no name for it.
    val name = shared.subject
        ?.takeIf { PageTitles.findUrl(it) == null }
        ?.let(::cleanBookmarkName)
        ?.takeIf(String::isNotEmpty)
    return SharedBookmark(url, name)
}

@Composable
private fun SharedBookmarkSheet(
    component: ApplicationComponent,
    bookmark: SharedBookmark,
    onDismiss: () -> Unit,
    onOpenApp: () -> Unit,
    onViewBookmarks: (String) -> Unit
) {
    val accountsFlow = remember(component) { component.accountRepository.observeAccounts() }
    val accounts by accountsFlow.collectAsStateWithLifecycle(
        initialValue = null as List<Account>?,
        context = UiDispatcher
    )
    val loaded = accounts ?: return
    if (loaded.isEmpty()) {
        NoAccountSheet(onOpenApp = onOpenApp, onDismiss = onDismiss)
    } else {
        AddBookmarkSheet(
            component = component,
            accounts = loaded,
            initialAccountId = component.settings.lastBookmarkAccountId(),
            initialUrl = bookmark.url,
            initialName = bookmark.name,
            canChooseAccount = true,
            showConfirmation = true,
            onDismiss = onDismiss,
            onViewBookmarks = onViewBookmarks
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoAccountSheet(onOpenApp: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberExpandedSheetState(),
        modifier = Modifier.testTag("add-bookmark-no-account")
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 32.dp)
        ) {
            Icon(
                Icons.Filled.BookmarkAdd,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(48.dp)
            )
            Text(
                stringResource(R.string.bookmark_add_title),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                stringResource(R.string.bookmark_add_no_account),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(onClick = onOpenApp) { Text(stringResource(R.string.bookmark_add_open_app)) }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.ui_cancel)) }
        }
    }
}
