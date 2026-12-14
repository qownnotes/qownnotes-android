package org.qownnotes.mobile

import android.content.ClipData
import android.content.ContentValues
import android.content.Intent
import android.provider.MediaStore
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.qownnotes.mobile.core.Account
import org.qownnotes.mobile.core.Note
import org.qownnotes.mobile.core.SharedText
import org.qownnotes.mobile.core.SyncState

/** Saving a web address another application shared as a bookmark, in a sheet over that app. */
@RunWith(AndroidJUnit4::class)
class ShareBookmarkTest {
    @get:Rule val compose = createEmptyComposeRule()
    private lateinit var application: TestQOwnNotesApplication

    @Before
    fun setUp() = runBlocking {
        application = InstrumentationRegistry.getInstrumentation().targetContext
            .applicationContext as TestQOwnNotesApplication
        application.reset()
        application.fakeSyncScheduler.pause()
        application.component.accountRepository.save(
            Account(ACCOUNT, "Alice", "https://cloud.example", "alice", "alice", "1.3")
        )
    }

    @After
    fun tearDown() = runBlocking { application.reset() }

    @Test
    fun readsTheAddressAndTitleABrowserShares() {
        assertEquals(
            SharedBookmark("https://example.com/a", "Example page"),
            sharedBookmarkOf(SharedText(text = "https://example.com/a", subject = "Example page"))
        )
        assertEquals(
            SharedBookmark("https://example.com/b", null),
            sharedBookmarkOf(
                SharedText(
                    text = "Look at this: https://example.com/b.",
                    subject = "https://example.com/b"
                )
            )
        )
        assertEquals(
            SharedBookmark("https://example.com/c", null),
            sharedBookmarkOf(SharedText(text = "See this page", subject = "https://example.com/c"))
        )
        assertNull(sharedBookmarkOf(SharedText(text = "no link", subject = "Just a note")))
    }

    @Test
    fun createsTheBookmarksNoteWithTheFetchedPageTitle() {
        application.fakePageTitles["https://example.com/article"] = "An [example] article"
        ActivityScenario.launch<ShareActivity>(
            share("https://example.com/article")
        ).use { scenario ->
            chooseBookmark()
            waitForTag("add-bookmark-sheet")
            compose.onNodeWithTag("add-bookmark-link").assertIsDisplayed()
            compose.waitUntil(10_000) {
                runCatching {
                    compose.onNodeWithTag("add-bookmark-name")
                        .assertTextContains("An (example) article")
                }.isSuccess
            }
            compose.onNodeWithTag("add-bookmark-tags").performTextInput("read later")
            compose.onNodeWithTag("add-bookmark-save").performScrollTo().performClick()
            waitForTag("add-bookmark-success")

            val note = bookmarksNote()
            assertNotNull(note)
            assertEquals(
                "# Bookmarks\n\n- [An (example) article](https://example.com/article) #read #later\n",
                note!!.content
            )
            assertEquals(SyncState.LOCALLY_CREATED, note.syncState)
            assertEquals(ACCOUNT, application.component.settings.lastBookmarkAccountId())
            // The confirmation closes the sheet and returns to the sharing application by itself.
            compose.waitUntil(10_000) { scenario.state == Lifecycle.State.DESTROYED }
        }
    }

    @Test
    fun keepsTheSharedTitleAndUpdatesAnExistingBookmark() {
        runBlocking {
            application.component.noteRepository.save(
                Note(
                    localId = "bookmarks",
                    accountId = ACCOUNT,
                    remoteId = 7,
                    remoteEtag = "etag",
                    title = "Bookmarks",
                    content = "# Bookmarks\n\n- [Old](https://example.com/a) #keep\n",
                    modifiedAtEpochSeconds = 1,
                    syncState = SyncState.SYNCHRONIZED
                )
            )
        }
        application.fakePageTitles["https://example.com/a"] = "Fetched title"
        ActivityScenario.launch<ShareActivity>(
            share("https://example.com/a", subject = "Shared title")
        ).use { scenario ->
            chooseBookmark()
            waitForTag("add-bookmark-duplicate")
            compose.onNodeWithTag("add-bookmark-name").assertTextContains("Shared title")
            compose.onNodeWithTag("add-bookmark-tag-keep").assertIsDisplayed()
            compose.onNodeWithTag("add-bookmark-save").performScrollTo().performClick()
            waitForTag("add-bookmark-success")
            compose.onNodeWithTag("add-bookmark-done").performClick()
            compose.waitUntil(10_000) { scenario.state == Lifecycle.State.DESTROYED }
        }
        assertTrue(application.pageTitleRequests.isEmpty())
        assertEquals(
            "# Bookmarks\n\n- [Shared title](https://example.com/a) #keep\n",
            bookmarksNote()?.content
        )
    }

    @Test
    fun sharesPlainTextDirectlyAsANote() {
        ActivityScenario.launch<ShareActivity>(share("Only words", "A quotation")).use {
            awaitNote("# A quotation\n\nOnly words\n")
        }
    }

    @Test
    fun offersToCreateANoteFromTheEntireSharedTextWithALink() {
        val text = "Look at https://example.com/a later"
        ActivityScenario.launch<ShareActivity>(share(text, "Reading list")).use { scenario ->
            waitForTag("shared-link-note")
            compose.onNodeWithText("Reading list").assertIsDisplayed()
            compose.onNodeWithText("https://example.com/a").assertIsDisplayed()
            compose.onNodeWithTag("shared-link-bookmark").assertIsDisplayed()
            assertTrue(notes().isEmpty())
            scenario.recreate()
            waitForTag("shared-link-note")
            compose.onNodeWithTag("shared-link-note").performClick()
            awaitNote("# Reading list\n\n$text\n")
        }
        assertTrue(application.pageTitleRequests.isEmpty())
    }

    @Test
    fun cancelsTheLinkChoiceWithoutSavingAnything() {
        ActivityScenario.launch<ShareActivity>(share("https://example.com/a")).use { scenario ->
            waitForTag("shared-link-note")
            compose.onNodeWithText(application.getString(R.string.ui_cancel)).performClick()
            compose.waitUntil(10_000) { scenario.state == Lifecycle.State.DESTROYED }
        }
        assertTrue(notes().isEmpty())
        assertTrue(application.pageTitleRequests.isEmpty())
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun sendsASharedTextFileToTheAttachmentPickerEvenWithALinkInItsCaption() {
        val resolver = application.contentResolver
        val file = requireNotNull(
            resolver.insert(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, "Reading list.txt")
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                }
            )
        )
        try {
            resolver.openOutputStream(file)!!.use { it.write("A list of links".toByteArray()) }
            val intent = share("See https://example.com/a")
                .putExtra(Intent.EXTRA_STREAM, file)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .apply { clipData = ClipData.newRawUri(null, file) }

            ActivityScenario.launch<ShareActivity>(intent).use { scenario ->
                waitForTag("save-shared-file")
                assertEquals(Lifecycle.State.DESTROYED, scenario.state)
                compose.onNodeWithTag("shared-link-bookmark").assertDoesNotExist()
                assertTrue(notes().isEmpty())
                val ready = application.component.fileShare.value as FileShareState.Ready
                assertEquals(
                    "A list of links",
                    ready.file.open().bufferedReader().use {
                        it.readText()
                    }
                )
            }
        } finally {
            resolver.delete(file, null, null)
        }
    }

    private fun chooseBookmark() {
        waitForTag("shared-link-bookmark")
        compose.onNodeWithTag("shared-link-bookmark").performClick()
    }

    private fun awaitNote(content: String) {
        compose.waitUntil(10_000) {
            val noteId = notes().singleOrNull()?.localId ?: return@waitUntil false
            runBlocking { application.component.noteRepository.get(noteId)?.content } == content
        }
    }

    private fun notes() = runBlocking {
        application.component.noteRepository.observeNotes(ACCOUNT).first()
    }

    private fun bookmarksNote(): Note? = runBlocking {
        application.component.noteRepository.observeNoteAt(ACCOUNT, "", "Bookmarks").first()
    }

    private fun share(text: String, subject: String? = null) = Intent(Intent.ACTION_SEND)
        .setPackage(application.packageName)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, text)
        .apply { subject?.let { putExtra(Intent.EXTRA_SUBJECT, it) } }

    private fun waitForTag(tag: String) = compose.waitUntil(10_000) {
        compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }

    private companion object {
        const val ACCOUNT = "share-bookmark-account"
    }
}
