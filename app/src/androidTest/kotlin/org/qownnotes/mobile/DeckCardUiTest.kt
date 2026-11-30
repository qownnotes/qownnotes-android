package org.qownnotes.mobile

import android.view.InputDevice
import android.view.MotionEvent
import android.widget.TextView
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.GeneralClickAction
import androidx.test.espresso.action.Press
import androidx.test.espresso.action.Tap
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nextcloud.android.sso.model.SingleSignOnAccount
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.qownnotes.mobile.core.BackendException
import org.qownnotes.mobile.core.DeckBoard
import org.qownnotes.mobile.core.DeckCardDetails
import org.qownnotes.mobile.core.DeckCardDraft
import org.qownnotes.mobile.core.DeckStack
import org.qownnotes.mobile.core.DeckStackTarget
import org.qownnotes.mobile.core.PullResult
import org.qownnotes.mobile.core.RemoteNote

@RunWith(AndroidJUnit4::class)
class DeckCardUiTest {
    @get:Rule val composeRule = createAndroidComposeRule<MainActivity>()
    private val application get() = composeRule.activity.application as TestQOwnNotesApplication
    private val card = DeckCardDetails(
        42, 2, 11, "Call Alice", "Report", null, "alice", 7, "plain", false,
        editable = true
    )

    @Before
    fun reset() {
        runBlocking { application.reset() }
        waitForTag("onboarding")
    }

    @Test
    fun linkedCardChooserRemembersPerAccountAndSettingsResetRestoresIt() {
        val account = importLinkedNote()
        tapCardLink()
        waitForTag("deck-opening-dialog")
        composeRule.onNodeWithTag("deck-remember-opening").performClick()
        composeRule.onNodeWithTag("deck-open-in-app").performClick()
        waitForTag("deck-edit-title")
        composeRule.onNodeWithTag("deck-edit-title").assertTextContains("Call Alice")
        composeRule.onNodeWithTag("deck-edit-close").performClick()
        assertEquals(
            DeckLinkOpening.QOWNNOTES,
            application.component.settings.deckLinkOpening(account.localAccountId())
        )
        assertNull(application.component.settings.deckLinkOpening("another-account"))
        tapCardLink()
        waitForTag("deck-edit-title")
        composeRule.onNodeWithTag("deck-opening-dialog").assertDoesNotExist()
        composeRule.onNodeWithTag("deck-edit-close").performClick()
        composeRule.onNodeWithTag("back-to-note-list").performClick()
        application.component.settings.setDeckLinkOpening("another-account", DeckLinkOpening.DECK)
        composeRule.onNodeWithTag("note-list-menu").performClick()
        composeRule.onNodeWithTag("settings").performClick()
        composeRule.onNodeWithTag("reset-deck-opening").performScrollTo().performClick()
        assertNull(application.component.settings.deckLinkOpening(account.localAccountId()))
        assertNull(application.component.settings.deckLinkOpening("another-account"))
        composeRule.onNodeWithTag("close-settings").performClick()
        composeRule.onNodeWithText("Linked note").performClick()
        tapCardLink()
        waitForTag("deck-opening-dialog")
    }

    @Test
    fun cardSaveFailureKeepsInputAndRetryUpdatesOnlyTheCard() {
        val account = importLinkedNote()
        openEditor()
        composeRule.onNodeWithTag("deck-edit-title").performTextReplacement("Edited card")
        composeRule.onNodeWithTag("deck-edit-description").performTextReplacement("New description")
        application.fakeBackend.updateDeckCardFailure = BackendException.Permission()
        composeRule.onNodeWithTag("deck-edit-save").performClick()
        waitForTag("deck-edit-error")
        composeRule.onNodeWithTag("deck-edit-title").assertTextContains("Edited card")
        assertTrue(application.fakeBackend.updatedDeckCards.isEmpty())
        composeRule.onNodeWithTag("deck-edit-save").performClick()
        waitUntilGone("deck-edit-dialog")
        assertEquals(
            listOf(DeckCardDraft("Edited card", "New description", null)),
            application.fakeBackend.updatedDeckCards
        )
        runBlocking {
            val note = application.component.noteRepository.get(
                application.component.noteRepository.observeNotes(
                    account.localAccountId()
                ).first().single().localId
            )!!
            assertEquals(linkMarkdown, note.content)
        }
        tapCardLink()
        waitForTag("deck-opening-dialog") // An unremembered choice is asked again.
    }

    @Test
    fun concurrentCardChangeKeepsDraftUntilConfirmedReload() {
        importLinkedNote()
        openEditor()
        composeRule.onNodeWithTag("deck-edit-title").performTextReplacement("My edit")
        application.fakeBackend.existingDeckCards[42] = card.copy(title = "Server edit")
        composeRule.activityRule.scenario.recreate()
        waitForTag("deck-edit-title")
        composeRule.onNodeWithTag("deck-edit-title").assertTextContains("My edit")
        composeRule.onNodeWithTag("deck-edit-save").performClick()
        waitForTag("deck-edit-error")
        composeRule.onNodeWithTag("deck-edit-title").assertTextContains("My edit")
        composeRule.onNodeWithTag("deck-edit-reload").performScrollTo().performClick()
        composeRule.onNodeWithTag("deck-edit-confirm-reload").performClick()
        waitForTag("deck-edit-title")
        composeRule.onNodeWithTag("deck-edit-title").assertTextContains("Server edit")
        assertTrue(application.fakeBackend.updatedDeckCards.isEmpty())
    }

    @Test
    fun readOnlyCardCanBeViewedButNotSaved() {
        importLinkedNote()
        application.fakeBackend.existingDeckCards[42] = card.copy(editable = false)
        openEditor()
        composeRule.onNodeWithTag("deck-edit-title").assertIsNotEnabled()
        composeRule.onNodeWithTag("deck-edit-save").assertIsNotEnabled()
    }

    @Test
    fun missingCardReportsACardSpecificErrorAndCanRetry() {
        importLinkedNote()
        application.fakeBackend.loadDeckCardFailure = BackendException.RemoteMissing()
        tapCardLink()
        composeRule.onNodeWithTag("deck-open-in-app").performClick()
        waitForTag("deck-edit-load-error")
        composeRule.onNodeWithTag(
            "deck-edit-load-error"
        ).assertTextContains("This card no longer exists", substring = true)
        composeRule.onNodeWithTag("deck-edit-retry").performClick()
        waitForTag("deck-edit-title")
    }

    @Test
    fun preferencesPersistAndAccountRemovalDoesNotClearAnotherAccount() {
        val context = composeRule.activity
        val settings = AppSettings(context, "deck-opening-test")
        settings.resetDeckLinkOpening()
        settings.setNextcloudDeckTarget("alice", DeckStackTarget(2, 11))
        settings.setDeckLinkOpening("alice", DeckLinkOpening.DECK)
        settings.setDeckLinkOpening("bob", DeckLinkOpening.QOWNNOTES)
        val recreated = AppSettings(context, "deck-opening-test")
        assertEquals(DeckLinkOpening.DECK, recreated.deckLinkOpening("alice"))
        recreated.removeNextcloudDeck("alice")
        assertNull(recreated.deckLinkOpening("alice"))
        assertEquals(DeckLinkOpening.QOWNNOTES, recreated.deckLinkOpening("bob"))
        recreated.setNextcloudDeckTarget("bob", DeckStackTarget(3, 31))
        recreated.resetDeckLinkOpening()
        assertEquals(DeckStackTarget(3, 31), recreated.nextcloudDeckTarget("bob"))
    }

    @Test
    fun browserSearchesEditsAndShowsOnlyArchivesOfTheSelectedList() {
        importLinkedNote()
        application.fakeBackend.existingDeckCards[43] = card.copy(
            id = 43,
            title = "Archived report",
            archived = true
        )
        application.fakeBackend.existingDeckCards[44] = card.copy(
            id = 44,
            title = "Other list archive",
            stackId = 12,
            archived = true
        )
        openBrowser()
        waitForTag("deck-browser-card-42")
        composeRule.onNodeWithTag("deck-browser-card-43").assertDoesNotExist()
        composeRule.onNodeWithTag("deck-browser-show-archived").performClick()
        waitForTag("deck-browser-card-43")
        composeRule.onNodeWithTag("deck-browser-card-44").assertDoesNotExist()
        composeRule.onNodeWithTag("deck-browser-search").performTextReplacement("REPORT")
        waitForTag("deck-browser-card-43")
        // Search matches descriptions as well as titles.
        composeRule.onNodeWithTag("deck-browser-card-42").assertExists()
        composeRule.onNodeWithTag("deck-browser-search").performTextReplacement("Archived")
        composeRule.onNodeWithTag("deck-browser-card-42").assertDoesNotExist()
        composeRule.onNodeWithTag("deck-browser-card-43").performClick()
        waitForTag("deck-edit-title")
        composeRule.onNodeWithTag("deck-edit-archive").assertDoesNotExist()
        composeRule.onNodeWithTag("deck-edit-title").performTextReplacement("Renamed archive")
        composeRule.onNodeWithTag("deck-edit-save").performClick()
        waitUntilGone("deck-edit-dialog")
        composeRule.onNodeWithTag("deck-browser-search").performTextReplacement("Renamed")
        waitForTag("deck-browser-card-43")
        composeRule.onNodeWithTag(
            "deck-browser-card-43"
        ).assertTextContains("Renamed archive", substring = true)
        composeRule.onNodeWithTag("deck-browser-target").performClick()
        composeRule.onNodeWithTag("deck-browser-target-2-12").performClick()
        composeRule.onNodeWithTag("deck-browser-search").performTextReplacement("")
        waitForTag("deck-browser-card-44")
        composeRule.onNodeWithTag("deck-browser-card-43").assertDoesNotExist()
    }

    @Test
    fun archivingRequiresConfirmationKeepsInputOnFailureAndRefreshesBrowser() {
        val account = importLinkedNote()
        openBrowser()
        waitForTag("deck-browser-card-42")
        composeRule.onNodeWithTag("deck-browser-card-42").performClick()
        waitForTag("deck-edit-title")
        composeRule.onNodeWithTag("deck-edit-title").performTextReplacement("Unsaved edit")
        composeRule.onNodeWithTag("deck-edit-archive").performScrollTo().performClick()
        composeRule.onNodeWithTag("deck-cancel-archive").performClick()
        assertTrue(application.fakeBackend.archivedDeckCards.isEmpty())
        application.fakeBackend.archiveDeckCardFailure =
            BackendException.Retryable(Exception("offline"))
        composeRule.onNodeWithTag("deck-edit-archive").performScrollTo().performClick()
        composeRule.onNodeWithTag("deck-confirm-archive").performClick()
        waitForTag("deck-edit-error")
        composeRule.onNodeWithTag("deck-edit-title").assertTextContains("Unsaved edit")
        composeRule.onNodeWithTag("deck-edit-archive").performScrollTo().performClick()
        composeRule.onNodeWithTag("deck-confirm-archive").performClick()
        waitUntilGone("deck-edit-dialog")
        waitForTag("deck-browser-empty")
        assertEquals(listOf(42L), application.fakeBackend.archivedDeckCards)
        assertEquals("Call Alice", application.fakeBackend.existingDeckCards[42]!!.title)
        composeRule.onNodeWithTag("deck-browser-show-archived").performClick()
        waitForTag("deck-browser-card-42")
        composeRule.onNodeWithTag("deck-browser-card-42").performClick()
        waitForTag("deck-edit-title")
        composeRule.onNodeWithTag("deck-edit-archive").assertDoesNotExist()
        runBlocking {
            val localId = application.component.noteRepository.observeNotes(
                account.localAccountId()
            ).first().single().localId
            assertEquals(linkMarkdown, application.component.noteRepository.get(localId)!!.content)
        }
    }

    @Test
    fun markingDoneSavesEditsReportsTheMoveToTheDoneListAndCanBeUndone() {
        importLinkedNote()
        application.fakeBackend.existingDeckCards[42] = card.copy(doneSupported = true)
        application.fakeBackend.deckDoneStack = DeckStack(12, "Done")
        openBrowser()
        waitForTag("deck-browser-card-42")
        composeRule.onNodeWithTag("deck-browser-card-42").performClick()
        waitForTag("deck-edit-title")
        composeRule.onNodeWithTag("deck-edit-done").assertIsOff()
        composeRule.onNodeWithTag("deck-edit-title").performTextReplacement("Called Alice")
        application.fakeBackend.setDeckCardDoneFailure =
            BackendException.Retryable(Exception("offline"))
        composeRule.onNodeWithTag("deck-edit-done").performScrollTo().performClick()
        waitForTag("deck-edit-error")
        composeRule.onNodeWithTag("deck-edit-title").assertTextContains("Called Alice")
        composeRule.onNodeWithTag("deck-edit-done-message").assertDoesNotExist()

        composeRule.onNodeWithTag("deck-edit-done").performScrollTo().performClick()
        waitForTag("deck-edit-done-message")
        composeRule.onNodeWithTag("deck-edit-done-message")
            .assertTextContains("Moved to “Done”", substring = true)
        composeRule.onNodeWithTag("deck-edit-done").assertIsOn()
        composeRule.onNodeWithTag("deck-edit-error").assertDoesNotExist()
        assertEquals(
            listOf(Triple(42L, DeckCardDraft("Called Alice", "Report", null), true)),
            application.fakeBackend.doneDeckCardChanges
        )
        assertEquals(12L, application.fakeBackend.existingDeckCards[42]!!.stackId)

        // The editor continues from the saved card, so further edits save without a conflict.
        composeRule.onNodeWithTag("deck-edit-description").performTextReplacement("Went well")
        composeRule.onNodeWithTag("deck-edit-save").performClick()
        waitUntilGone("deck-edit-dialog")
        assertEquals(
            listOf(DeckCardDraft("Called Alice", "Went well", null)),
            application.fakeBackend.updatedDeckCards
        )
        // The browser refreshed: the card left the Inbox list for the board's done list.
        waitForTag("deck-browser-empty")

        composeRule.onNodeWithTag("deck-browser-target").performClick()
        composeRule.onNodeWithTag("deck-browser-target-2-12").performClick()
        waitForTag("deck-browser-card-42")
        composeRule.onNodeWithTag("deck-browser-card-42").performClick()
        waitForTag("deck-edit-title")
        composeRule.onNodeWithTag("deck-edit-done").assertIsOn()
        composeRule.onNodeWithTag("deck-edit-done").performScrollTo().performClick()
        waitForTag("deck-edit-done-message")
        composeRule.onNodeWithTag("deck-edit-done-message")
            .assertTextContains("Marked as not done", substring = true)
        composeRule.onNodeWithTag("deck-edit-done").assertIsOff()
        assertEquals(false, application.fakeBackend.doneDeckCardChanges.last().third)
        // Marking a card as not done leaves it where it is, as Deck does.
        assertEquals(12L, application.fakeBackend.existingDeckCards[42]!!.stackId)
        composeRule.onNodeWithTag("deck-edit-close").performClick()
        waitUntilGone("deck-edit-dialog")
    }

    @Test
    fun deletingRequiresConfirmationKeepsInputOnFailureAndRefreshesBrowser() {
        importLinkedNote()
        openBrowser()
        waitForTag("deck-browser-card-42")
        composeRule.onNodeWithTag("deck-browser-card-42").performClick()
        waitForTag("deck-edit-title")
        // Deck versions without done support do not offer marking cards as done.
        composeRule.onNodeWithTag("deck-edit-done").assertDoesNotExist()
        composeRule.onNodeWithTag("deck-edit-title").performTextReplacement("Unsaved edit")
        composeRule.onNodeWithTag("deck-edit-delete").performScrollTo().performClick()
        composeRule.onNodeWithTag("deck-cancel-delete").performClick()
        assertTrue(application.fakeBackend.deletedDeckCards.isEmpty())
        application.fakeBackend.deleteDeckCardFailure = BackendException.Permission()
        composeRule.onNodeWithTag("deck-edit-delete").performScrollTo().performClick()
        composeRule.onNodeWithTag("deck-confirm-delete").performClick()
        waitForTag("deck-edit-error")
        composeRule.onNodeWithTag("deck-edit-title").assertTextContains("Unsaved edit")
        composeRule.onNodeWithTag("deck-edit-delete").performScrollTo().performClick()
        composeRule.onNodeWithTag("deck-confirm-delete").performClick()
        waitUntilGone("deck-edit-dialog")
        waitForTag("deck-browser-empty")
        assertEquals(listOf(42L), application.fakeBackend.deletedDeckCards)
        assertNull(application.fakeBackend.existingDeckCards[42])
    }

    @Test
    fun browserCanInsertAnExistingCardLinkWithUndo() {
        importLinkedNote()
        composeRule.onNodeWithTag("edit-note").performClick()
        waitForTag("markdown-editor")
        composeRule.onNodeWithTag("browse-editor-deck-cards").performScrollTo().performClick()
        waitForTag("deck-browser-insert-42")
        composeRule.onNodeWithTag("deck-browser-insert-42").performClick()
        waitUntilGone("deck-browser-dialog")
        composeRule.waitUntil(10_000) {
            composeRule.runOnIdle {
                composeRule.activity.findViewById<TextView>(R.id.markdown_editor).text.toString() ==
                    linkMarkdown + linkMarkdown
            }
        }
        composeRule.onNodeWithTag("undo-edit").performScrollTo().performClick()
        composeRule.waitUntil(10_000) {
            composeRule.runOnIdle {
                composeRule.activity.findViewById<TextView>(R.id.markdown_editor).text.toString() ==
                    linkMarkdown
            }
        }
    }

    @Test
    fun noteListBrowserRetriesBoardLoading() {
        importLinkedNote()
        composeRule.onNodeWithTag("back-to-note-list").performClick()
        application.fakeBackend.deckBoardsFailure = BackendException.Retryable(Exception("offline"))
        composeRule.onNodeWithTag("note-list-menu").performClick()
        waitForTag("browse-deck-cards")
        composeRule.onNodeWithTag("browse-deck-cards").performClick()
        waitForTag("deck-browser-boards-error")
        composeRule.onNodeWithTag("deck-browser-refresh").performClick()
        waitForTag("deck-browser-card-42")
    }

    private fun openBrowser() {
        composeRule.onNodeWithTag("note-menu").performClick()
        waitForTag("browse-note-deck-cards")
        composeRule.onNodeWithTag("browse-note-deck-cards").performClick()
    }

    private fun importLinkedNote(): SingleSignOnAccount {
        val account =
            SingleSignOnAccount(
                "alice",
                "alice",
                "test-token",
                "https://cloud.example",
                "nextcloud"
            )
        application.fakeBackend.existingDeckCards[42] = card
        application.fakeBackend.deckBoards = listOf(
            DeckBoard(2, "Work", listOf(DeckStack(11, "Inbox"), DeckStack(12, "Done")))
        )
        application.fakeAccountImporter.enqueue(account)
        application.fakeBackend.enqueue(
            account,
            PullResult(
                listOf(RemoteNote(100, "etag-1", "Linked note", linkMarkdown, "", 10)),
                "etag-1",
                10
            )
        )
        composeRule.onNodeWithTag("add-account").performClick()
        waitForTag("note-list-menu")
        // The list toolbar is ready before the asynchronous pull publishes its note rows.
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithText("Linked note").fetchSemanticsNodes().size == 1
        }
        composeRule.onNodeWithText("Linked note").performClick()
        waitForTag("edit-note")
        return account
    }

    private fun openEditor() {
        tapCardLink()
        waitForTag("deck-open-in-app")
        composeRule.onNodeWithTag("deck-open-in-app").performClick()
        waitForTag("deck-edit-title")
    }

    private fun tapCardLink() {
        // Dialog semantics disappear before the platform finishes removing its touch-blocking
        // window. Let its exit animation finish before injecting a new tap into the note.
        composeRule.waitForIdle()
        android.os.SystemClock.sleep(500)
        composeRule.waitUntil(10_000) {
            composeRule.runOnIdle { composeRule.activity.hasWindowFocus() }
        }
        composeRule.waitUntil(10_000) {
            composeRule.runOnIdle {
                composeRule.activity.findViewById<TextView>(
                    R.id.markdown_view
                )?.text?.contains("Call Alice") ==
                    true
            }
        }
        onView(withId(R.id.markdown_view)).check { view, _ ->
            val text = view as TextView
            assertTrue(
                "Unexpected selection ${text.selectionStart}..${text.selectionEnd}",
                !text.hasSelection()
            )
            assertTrue(
                "Unexpected movement method ${text.movementMethod}",
                text.movementMethod.javaClass.simpleName == "SelectableLinkMovementMethod"
            )
        }
        onView(withId(R.id.markdown_view)).perform(
            GeneralClickAction(Tap.SINGLE, { view ->
                val text = view as TextView
                val layout = text.layout
                val location = IntArray(2).also(view::getLocationOnScreen)
                floatArrayOf(
                    location[0] + text.totalPaddingLeft + layout.getPrimaryHorizontal(3),
                    location[1] + text.totalPaddingTop +
                        (layout.getLineTop(0) + layout.getLineBottom(0)) / 2f
                )
            }, Press.FINGER, InputDevice.SOURCE_UNKNOWN, MotionEvent.BUTTON_PRIMARY)
        )
    }

    private fun waitForTag(tag: String) = composeRule.waitUntil(10_000) {
        composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitUntilGone(tag: String) = composeRule.waitUntil(10_000) {
        composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty()
    }

    private val linkMarkdown = "[Call Alice](https://cloud.example/apps/deck/#/board/2/card/42)"
}
