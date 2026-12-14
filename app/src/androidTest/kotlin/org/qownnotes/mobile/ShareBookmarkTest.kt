package org.qownnotes.mobile

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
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
    fun offersASeparateShareTargetForWebAddressesOnly() {
        val context = application
        fun targets(type: String) = context.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_SEND).setType(type).setPackage(context.packageName),
            0
        ).map { it.activityInfo.name }

        assertTrue(ShareBookmarkActivity::class.java.name in targets("text/plain"))
        assertTrue(MainActivity::class.java.name in targets("text/plain"))
        assertTrue(ShareBookmarkActivity::class.java.name !in targets("image/png"))
    }

    @Test
    fun readsTheAddressAndTitleABrowserShares() {
        assertEquals(
            SharedBookmark("https://example.com/a", "Example page"),
            sharedBookmarkOf(share("https://example.com/a", subject = "Example page"))
        )
        assertEquals(
            SharedBookmark("https://example.com/b", null),
            sharedBookmarkOf(share("Look at this: https://example.com/b.", "https://example.com/b"))
        )
        assertEquals(
            SharedBookmark(null, "Just a note"),
            sharedBookmarkOf(share("no link", "Just a note"))
        )
        assertEquals(SharedBookmark(null, null), sharedBookmarkOf(Intent(Intent.ACTION_MAIN)))
    }

    @Test
    fun createsTheBookmarksNoteWithTheFetchedPageTitle() {
        application.fakePageTitles["https://example.com/article"] = "An [example] article"
        ActivityScenario.launch<ShareBookmarkActivity>(
            share("https://example.com/article")
        ).use { scenario ->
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
        ActivityScenario.launch<ShareBookmarkActivity>(
            share("https://example.com/a", subject = "Shared title")
        ).use { scenario ->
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
    fun asksForAnAddressWhenTheShareHasNone() {
        ActivityScenario.launch<ShareBookmarkActivity>(share("Only words")).use {
            waitForTag("add-bookmark-url")
            compose.onNodeWithText(application.getString(R.string.bookmark_add_no_link))
                .assertIsDisplayed()
            compose.onNodeWithTag("add-bookmark-save").performScrollTo().assertIsNotEnabled()
            compose.onNodeWithTag("add-bookmark-url").performTextInput("example.com")
            compose.onNodeWithTag("add-bookmark-save").assertIsNotEnabled()
            compose.onNodeWithTag(
                "add-bookmark-url"
            ).performTextReplacement("https://example.com/x")
            // Without a fetched title the host names the bookmark.
            compose.waitUntil(10_000) {
                runCatching {
                    compose.onNodeWithTag("add-bookmark-save").assertIsEnabled()
                }.isSuccess
            }
        }
        assertNull(bookmarksNote())
    }

    private fun bookmarksNote(): Note? = runBlocking {
        application.component.noteRepository.observeNoteAt(ACCOUNT, "", "Bookmarks").first()
    }

    private fun share(text: String, subject: String? = null) =
        Intent(application, ShareBookmarkActivity::class.java)
            .setAction(Intent.ACTION_SEND)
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
