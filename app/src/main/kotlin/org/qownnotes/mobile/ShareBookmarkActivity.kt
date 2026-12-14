package org.qownnotes.mobile

import android.content.Intent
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.qownnotes.mobile.core.Account
import org.qownnotes.mobile.core.PageTitles
import org.qownnotes.mobile.core.cleanBookmarkName

/**
 * The share target that saves a shared web address as a bookmark.
 *
 * It opens as a sheet over the sharing application, so a browser user stays on the page they were
 * reading, and finishes as soon as the bookmark is saved or the sheet is dismissed.
 */
class ShareBookmarkActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val shared = sharedBookmarkOf(intent)
        val component = (applicationContext as QOwnNotesApplication).component
        setContent {
            QOwnNotesTheme {
                val accountsFlow = remember(component) {
                    component.accountRepository.observeAccounts()
                }
                val accounts by accountsFlow.collectAsStateWithLifecycle(
                    initialValue = null as List<Account>?,
                    context = UiDispatcher
                )
                val loaded = accounts ?: return@QOwnNotesTheme
                if (loaded.isEmpty()) {
                    NoAccountSheet(onOpenApp = ::openApp, onDismiss = ::finish)
                } else {
                    AddBookmarkSheet(
                        component = component,
                        accounts = loaded,
                        initialAccountId = component.settings.lastBookmarkAccountId(),
                        initialUrl = shared.url.orEmpty(),
                        initialName = shared.name,
                        canChooseAccount = true,
                        showConfirmation = true,
                        missingLinkNotice = shared.url == null,
                        onDismiss = ::finish,
                        onViewBookmarks = { accountId ->
                            component.receiveWidgetRequest(WidgetRequest.OpenBookmarks(accountId))
                            openApp()
                        }
                    )
                }
            }
        }
    }

    private fun openApp() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .setAction(Intent.ACTION_MAIN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finish()
    }
}

/** The web address and name a share offers for a bookmark. */
internal data class SharedBookmark(val url: String?, val name: String?)

/**
 * Reads a bookmark from a share. Browsers send the address as the text and the page title as the
 * subject; other applications mention the address within a message.
 */
internal fun sharedBookmarkOf(intent: Intent?): SharedBookmark {
    val shared = sharedTextOf(intent) ?: return SharedBookmark(null, null)
    val url = PageTitles.findUrl(shared.text) ?: shared.subject?.let(PageTitles::findUrl)
    // Some applications send the address again as the subject, which is no name for it.
    val name = shared.subject
        ?.takeIf { PageTitles.findUrl(it) == null }
        ?.let(::cleanBookmarkName)
        ?.takeIf(String::isNotEmpty)
    return SharedBookmark(url, name)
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
