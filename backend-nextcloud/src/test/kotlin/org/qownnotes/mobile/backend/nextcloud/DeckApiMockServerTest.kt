package org.qownnotes.mobile.backend.nextcloud

import com.google.gson.JsonParser
import java.net.HttpURLConnection
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.qownnotes.mobile.core.BackendException
import org.qownnotes.mobile.core.DeckBoard
import org.qownnotes.mobile.core.DeckCard
import org.qownnotes.mobile.core.DeckCardDraft
import org.qownnotes.mobile.core.DeckCardLink
import org.qownnotes.mobile.core.DeckStack
import org.qownnotes.mobile.core.DeckStackTarget
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

class DeckApiMockServerTest {
    private lateinit var server: MockWebServer
    private lateinit var deckApi: DeckApi

    @Before
    fun startServer() {
        server = MockWebServer()
        server.start()
        deckApi = Retrofit.Builder()
            .baseUrl(server.url(DECK_ENDPOINT))
            .addConverterFactory(
                GsonConverterFactory.create(com.google.gson.GsonBuilder().serializeNulls().create())
            )
            .build()
            .create(DeckApi::class.java)
    }

    @After
    fun stopServer() = server.close()

    @Test
    fun loadsWritableBoardsWithTheirListsInOrder() {
        server.enqueue(
            jsonResponse(
                """
                [
                  {"id":2,"title":"work","archived":false,"deletedAt":0,
                   "owner":{"uid":"alice"},
                   "permissions":{"PERMISSION_READ":true,"PERMISSION_EDIT":true},
                   "stacks":[
                     {"id":12,"title":"Done","order":2,"deletedAt":0},
                     {"id":11,"title":"To do","order":0,"deletedAt":0},
                     {"id":13,"title":"Old","order":1,"deletedAt":1700000000}
                   ]},
                  {"id":3,"title":"Archived","archived":true,"deletedAt":0,"stacks":[]},
                  {"id":4,"title":"Deleted","archived":false,"deletedAt":1700000000,"stacks":[]},
                  {"id":5,"title":"Read only","archived":false,"deletedAt":0,
                   "permissions":{"PERMISSION_READ":true,"PERMISSION_EDIT":false},"stacks":[]},
                  {"id":1,"title":"Alpha","archived":false,"deletedAt":0,"stacks":[]}
                ]
                """.trimIndent()
            )
        )

        val boards = loadDeckBoardsWithApi(deckApi)

        assertEquals(
            listOf(
                DeckBoard(1, "Alpha", emptyList()),
                DeckBoard(2, "work", listOf(DeckStack(11, "To do"), DeckStack(12, "Done")))
            ),
            boards
        )
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/index.php/apps/deck/api/v1.1/boards", request.requestUrl!!.encodedPath)
        assertEquals("true", request.requestUrl!!.queryParameter("details"))
        assertNull(request.getHeader("OCS-APIRequest"))
    }

    @Test
    fun loadsListsSeparatelyWhenABoardOmitsThem() {
        server.enqueue(jsonResponse("""[{"id":7,"title":"Plain"}]"""))
        server.enqueue(jsonResponse("""[{"id":70,"title":"Inbox","order":0,"deletedAt":0}]"""))

        val boards = loadDeckBoardsWithApi(deckApi)

        assertEquals(listOf(DeckBoard(7, "Plain", listOf(DeckStack(70, "Inbox")))), boards)
        server.takeRequest()
        val stacksRequest = server.takeRequest()
        assertEquals(
            "/index.php/apps/deck/api/v1.1/boards/7/stacks",
            stacksRequest.requestUrl!!.encodedPath
        )
        assertNull(stacksRequest.getHeader("OCS-APIRequest"))
    }

    @Test
    fun missingDeckAppIsReportedAsUnavailable() {
        server.enqueue(MockResponse().setResponseCode(HttpURLConnection.HTTP_NOT_FOUND))

        val error = assertThrows(BackendException.FeatureUnavailable::class.java) {
            loadDeckBoardsWithApi(deckApi)
        }
        assertEquals("Install and enable the Deck app on Nextcloud", error.message)
    }

    @Test
    fun boardErrorsKeepTheirClassification() {
        server.enqueue(MockResponse().setResponseCode(HttpURLConnection.HTTP_UNAUTHORIZED))
        assertThrows(BackendException.Authentication::class.java) {
            loadDeckBoardsWithApi(deckApi)
        }
        server.enqueue(MockResponse().setResponseCode(HttpURLConnection.HTTP_UNAVAILABLE))
        assertThrows(BackendException.Retryable::class.java) { loadDeckBoardsWithApi(deckApi) }
    }

    @Test
    fun createsAPlainCardWithDescriptionAndUtcDueDate() {
        server.enqueue(
            jsonResponse("""{"id":42,"stackId":11,"title":"Call Alice","owner":"alice"}""")
        )

        val card = createDeckCardWithApi(
            deckApi,
            DeckStackTarget(boardId = 2, stackId = 11),
            DeckCardDraft(
                title = "  Call Alice\n",
                description = "About the *report*",
                dueAtEpochSeconds = 1_790_000_000
            )
        )

        assertEquals(DeckCard(id = 42, boardId = 2, stackId = 11, title = "Call Alice"), card)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals(
            "/index.php/apps/deck/api/v1.1/boards/2/stacks/11/cards",
            request.requestUrl!!.encodedPath
        )
        assertNull(request.getHeader("OCS-APIRequest"))
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))
        val body = JsonParser.parseString(request.body.readUtf8()).asJsonObject
        assertEquals("Call Alice", body["title"].asString)
        assertEquals("plain", body["type"].asString)
        assertEquals(0, body["order"].asInt)
        assertEquals("About the *report*", body["description"].asString)
        assertEquals("2026-09-21T14:13:20Z", body["duedate"].asString)
    }

    @Test
    fun createsACardWithoutDueDate() {
        server.enqueue(jsonResponse("""{"id":43}"""))

        val card = createDeckCardWithApi(
            deckApi,
            DeckStackTarget(boardId = 2, stackId = 11),
            DeckCardDraft(title = "Later")
        )

        assertEquals(DeckCard(id = 43, boardId = 2, stackId = 11, title = "Later"), card)
        val body = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertFalse(body.has("duedate") && !body["duedate"].isJsonNull)
        assertEquals("", body["description"].asString)
    }

    @Test
    fun missingListIsReportedAsUnavailable() {
        server.enqueue(MockResponse().setResponseCode(HttpURLConnection.HTTP_NOT_FOUND))

        assertThrows(BackendException.FeatureUnavailable::class.java) {
            createDeckCardWithApi(deckApi, DeckStackTarget(2, 99), DeckCardDraft("Card"))
        }
    }

    @Test
    fun rejectedCardIsAProtocolErrorAndForbiddenIsAPermissionError() {
        server.enqueue(
            jsonResponse("""{"status":400,"message":"title must be provided"}""")
                .setResponseCode(HttpURLConnection.HTTP_BAD_REQUEST)
        )
        assertThrows(BackendException.Protocol::class.java) {
            createDeckCardWithApi(deckApi, DeckStackTarget(2, 11), DeckCardDraft("Card"))
        }
        server.enqueue(MockResponse().setResponseCode(HttpURLConnection.HTTP_FORBIDDEN))
        assertThrows(BackendException.Permission::class.java) {
            createDeckCardWithApi(deckApi, DeckStackTarget(2, 11), DeckCardDraft("Card"))
        }
    }

    @Test
    fun blankTitleIsRejectedBeforeAnyRequest() {
        assertThrows(IllegalArgumentException::class.java) {
            createDeckCardWithApi(deckApi, DeckStackTarget(2, 11), DeckCardDraft(" \n "))
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun resolvesTheCardsCurrentListAndLoadsItsDetails() {
        enqueueCardLoad()
        val card = loadDeckCardWithApi(deckApi, DeckCardLink(2, 42))
        assertEquals(11L, card.stackId)
        assertEquals("alice", card.owner)
        assertEquals(7, card.order)
        assertEquals(1_790_000_000L, card.dueAtEpochSeconds)
        assertTrue(card.editable)
        assertEquals("2026-09-20T10:00:00Z", card.startDate)
        server.takeRequest()
        server.takeRequest()
        assertEquals(
            "/index.php/apps/deck/api/v1.1/boards/2/stacks/11/cards/42",
            server.takeRequest().path
        )
    }

    @Test
    fun findsArchivedCardsAndFailsClosedForUnknownPermissions() {
        server.enqueue(jsonResponse("""{"id":2}"""))
        server.enqueue(jsonResponse("[]"))
        server.enqueue(jsonResponse("""[{"id":12,"cards":[{"id":42}]}]"""))
        server.enqueue(
            jsonResponse(
                fullCard.replace(
                    "\"stackId\":11",
                    "\"stackId\":12"
                ).replace("\"archived\":false", "\"archived\":true")
            )
        )
        val card = loadDeckCardWithApi(deckApi, DeckCardLink(2, 42))
        assertTrue(card.archived)
        assertFalse(card.editable)
        assertEquals(12L, card.stackId)
        assertThrows(BackendException.Permission::class.java) {
            updateDeckCardWithApi(deckApi, card, DeckCardDraft("No"))
        }
        assertEquals(4, server.requestCount)
    }

    @Test
    fun updatingPreservesMetadataAndExplicitlyClearsDueDate() {
        enqueueCardLoad()
        val original = loadDeckCardWithApi(deckApi, DeckCardLink(2, 42))
        repeat(3) { server.takeRequest() }
        enqueueCardLoad()
        server.enqueue(jsonResponse(fullCard))
        updateDeckCardWithApi(deckApi, original, DeckCardDraft("Edited", "New description"))
        repeat(3) { server.takeRequest() }
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/index.php/apps/deck/api/v1.1/boards/2/stacks/11/cards/42", request.path)
        assertNull(request.getHeader("OCS-APIRequest"))
        val body = JsonParser.parseString(request.body.readUtf8()).asJsonObject
        assertEquals("Edited", body["title"].asString)
        assertEquals("New description", body["description"].asString)
        assertEquals("alice", body["owner"].asString)
        assertEquals(7, body["order"].asInt)
        assertEquals("plain", body["type"].asString)
        assertFalse(body["archived"].asBoolean)
        assertTrue(body["duedate"].isJsonNull)
        assertEquals("2026-09-20T10:00:00Z", body["startdate"].asString)
        assertFalse(body.has("done"))
        assertFalse(body.has("labels"))
    }

    @Test
    fun changedCardStopsBeforeWriting() {
        enqueueCardLoad()
        val original = loadDeckCardWithApi(deckApi, DeckCardLink(2, 42))
        enqueueCardLoad(etag = "new-etag")
        assertThrows(BackendException.Conflict::class.java) {
            updateDeckCardWithApi(deckApi, original, DeckCardDraft("Edited"))
        }
        assertEquals(6, server.requestCount)
    }

    @Test
    fun missingCardsAreNotRecreatedAndForbiddenIsNotReportedAsMissing() {
        server.enqueue(jsonResponse("""{"id":2}"""))
        server.enqueue(jsonResponse("[]"))
        server.enqueue(jsonResponse("[]"))
        assertThrows(BackendException.RemoteMissing::class.java) {
            loadDeckCardWithApi(deckApi, DeckCardLink(2, 42))
        }
        server.enqueue(MockResponse().setResponseCode(403))
        assertThrows(BackendException.Permission::class.java) {
            loadDeckCardWithApi(deckApi, DeckCardLink(2, 42))
        }
    }

    @Test
    fun browsingIncludesReadOnlyBoardsWithoutEnablingEdits() {
        server.enqueue(
            jsonResponse(
                """[{"id":2,"title":"Shared",
            "permissions":{"PERMISSION_EDIT":false},"stacks":[{"id":11,"title":"Inbox"}]}]"""
            )
        )
        val board = loadDeckBoardsWithApi(deckApi, writableOnly = false).single()
        assertFalse(board.editable)
        assertEquals("Shared", board.title)
    }

    @Test
    fun archivedCardsRemainScopedToTheChosenListAndDeletedCardsAreHidden() {
        server.enqueue(jsonResponse("""{"id":2,"permissions":{"PERMISSION_EDIT":true}}"""))
        server.enqueue(jsonResponse("""[{"id":11,"cards":[$fullCard]}]"""))
        val archived = fullCard.replace("\"id\":42", "\"id\":43")
            .replace("\"archived\":false", "\"archived\":true")
        val deleted = fullCard.replace("\"id\":42", "\"id\":44")
            .replace("\"title\":", "\"deletedAt\":100,\"title\":")
        server.enqueue(
            jsonResponse(
                """[
            {"id":11,"cards":[$archived,$deleted]},
            {"id":12,"cards":[$archived]}
        ]"""
            )
        )
        val cards = loadDeckCardsWithApi(deckApi, DeckStackTarget(2, 11), true)
        assertEquals(listOf(42L, 43L), cards.map { it.id })
        assertTrue(cards.last().archived)
        repeat(2) { server.takeRequest() }
        assertEquals(
            "/index.php/apps/deck/api/v1.1/boards/2/stacks/archived",
            server.takeRequest().path
        )
    }

    @Test
    fun activeListingDoesNotFetchArchives() {
        server.enqueue(jsonResponse("""{"id":2,"permissions":{"PERMISSION_EDIT":false}}"""))
        server.enqueue(jsonResponse("""[{"id":11,"cards":[$fullCard]}]"""))
        val cards = loadDeckCardsWithApi(deckApi, DeckStackTarget(2, 11), false)
        assertFalse(cards.single().editable)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun archiveUsesRestEndpointAndChecksTheReviewedSnapshot() {
        enqueueCardLoad()
        val original = loadDeckCardWithApi(deckApi, DeckCardLink(2, 42))
        repeat(3) { server.takeRequest() }
        enqueueCardLoad()
        server.enqueue(jsonResponse(fullCard.replace("\"archived\":false", "\"archived\":true")))
        archiveDeckCardWithApi(deckApi, original)
        repeat(3) { server.takeRequest() }
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals(
            "/index.php/apps/deck/api/v1.1/boards/2/stacks/11/cards/42/archive",
            request.path
        )
        assertNull(request.getHeader("OCS-APIRequest"))
        enqueueCardLoad("new-etag")
        assertThrows(BackendException.Conflict::class.java) {
            archiveDeckCardWithApi(deckApi, original)
        }
        assertEquals(10, server.requestCount)
    }

    @Test
    fun updatingKeepsTheDoneStateBecauseDeckClearsItWhenOmitted() {
        val doneCard = fullCard.replace("\"archived\":false", "\"archived\":false,\"done\":$DONE")
        enqueueCardLoad(card = doneCard)
        val original = loadDeckCardWithApi(deckApi, DeckCardLink(2, 42))
        assertEquals("2026-11-30T09:15:00+00:00", original.done)
        assertTrue(original.doneSupported)
        repeat(3) { server.takeRequest() }
        enqueueCardLoad(card = doneCard)
        server.enqueue(jsonResponse(doneCard))
        updateDeckCardWithApi(deckApi, original, DeckCardDraft("Edited"))
        repeat(3) { server.takeRequest() }
        var body = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertEquals("2026-11-30T09:15:00+00:00", body["done"].asString)

        val openCard = fullCard.replace("\"archived\":false", "\"archived\":false,\"done\":null")
        enqueueCardLoad(card = openCard)
        val open = loadDeckCardWithApi(deckApi, DeckCardLink(2, 42))
        assertNull(open.done)
        assertTrue(open.doneSupported)
        repeat(3) { server.takeRequest() }
        enqueueCardLoad(card = openCard)
        server.enqueue(jsonResponse(openCard))
        updateDeckCardWithApi(deckApi, open, DeckCardDraft("Edited"))
        repeat(3) { server.takeRequest() }
        body = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertTrue(body.has("done"))
        assertTrue(body["done"].isJsonNull)
    }

    @Test
    fun markingDoneSavesTheDraftAndMovesTheCardToTheBoardsDoneList() {
        val openCard = fullCard.replace("\"archived\":false", "\"archived\":false,\"done\":null")
        val doneCard = fullCard.replace("\"archived\":false", "\"archived\":false,\"done\":$DONE")
        enqueueCardLoad(card = openCard)
        val original = loadDeckCardWithApi(deckApi, DeckCardLink(2, 42))
        repeat(3) { server.takeRequest() }
        enqueueCardLoad(card = openCard)
        server.enqueue(jsonResponse(doneCard))
        server.enqueue(
            jsonResponse(
                """[{"id":11,"title":"Inbox","isDoneColumn":false},
                {"id":13,"title":"Old done","deletedAt":100,"isDoneColumn":true},
                {"id":12,"title":"Done","isDoneColumn":true}]"""
            )
        )
        server.enqueue(jsonResponse("""[{"id":42,"stackId":12}]"""))
        server.enqueue(jsonResponse("""{"id":2,"permissions":{"PERMISSION_EDIT":true}}"""))
        server.enqueue(jsonResponse("""[{"id":12,"cards":[{"id":42}]}]"""))
        server.enqueue(jsonResponse(doneCard.replace("\"stackId\":11", "\"stackId\":12")))

        val result = setDeckCardDoneWithApi(
            deckApi,
            original,
            DeckCardDraft("Called Alice", "Report"),
            done = true,
            now = java.time.Instant.parse("2026-11-30T12:34:56.789Z")
        )

        assertEquals(DeckStack(12, "Done"), result.movedTo)
        assertEquals(12L, result.card.stackId)
        assertTrue(result.card.isDone)
        repeat(3) { server.takeRequest() }
        val update = server.takeRequest()
        assertEquals("PUT", update.method)
        assertEquals("/index.php/apps/deck/api/v1.1/boards/2/stacks/11/cards/42", update.path)
        val body = JsonParser.parseString(update.body.readUtf8()).asJsonObject
        assertEquals("Called Alice", body["title"].asString)
        assertEquals("2026-11-30T12:34:56Z", body["done"].asString)
        assertEquals("/index.php/apps/deck/api/v1.1/boards/2/stacks", server.takeRequest().path)
        val move = server.takeRequest()
        assertEquals("PUT", move.method)
        assertEquals(
            "/index.php/apps/deck/api/v1.1/boards/2/stacks/12/cards/42/reorder",
            move.path
        )
        val moveBody = JsonParser.parseString(move.body.readUtf8()).asJsonObject
        assertEquals(12, moveBody["stackId"].asInt)
        assertEquals(0, moveBody["order"].asInt)
    }

    @Test
    fun markingDoneWithoutADoneListAndMarkingNotDoneDoNotMoveTheCard() {
        val openCard = fullCard.replace("\"archived\":false", "\"archived\":false,\"done\":null")
        val doneCard = fullCard.replace("\"archived\":false", "\"archived\":false,\"done\":$DONE")
        enqueueCardLoad(card = openCard)
        val open = loadDeckCardWithApi(deckApi, DeckCardLink(2, 42))
        enqueueCardLoad(card = openCard)
        server.enqueue(jsonResponse(doneCard))
        server.enqueue(jsonResponse("""[{"id":11,"title":"Inbox"},{"id":12,"title":"Done"}]"""))
        enqueueCardLoad(etag = "after-done", card = doneCard)
        val done = setDeckCardDoneWithApi(deckApi, open, DeckCardDraft("Call Alice"), true)
        assertNull(done.movedTo)
        assertEquals(11L, done.card.stackId)
        // The returned card is reloaded, so that the open editor can keep saving changes.
        assertEquals("after-done", done.card.etag)
        assertEquals(11, server.requestCount)

        enqueueCardLoad(card = doneCard)
        val reloaded = loadDeckCardWithApi(deckApi, DeckCardLink(2, 42))
        enqueueCardLoad(card = doneCard)
        server.enqueue(jsonResponse(openCard))
        enqueueCardLoad(card = openCard)
        val undone = setDeckCardDoneWithApi(deckApi, reloaded, DeckCardDraft("Call Alice"), false)
        assertNull(undone.movedTo)
        assertTrue(!undone.card.isDone)
        assertEquals(21, server.requestCount)
        repeat(17) { server.takeRequest() }
        val body = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertTrue(body["done"].isJsonNull)
    }

    @Test
    fun markingDoneOnDeckWithoutDoneSupportStopsBeforeWriting() {
        enqueueCardLoad()
        val original = loadDeckCardWithApi(deckApi, DeckCardLink(2, 42))
        assertTrue(!original.doneSupported)
        enqueueCardLoad()
        assertThrows(BackendException.FeatureUnavailable::class.java) {
            setDeckCardDoneWithApi(deckApi, original, DeckCardDraft("Call Alice"), true)
        }
        assertEquals(6, server.requestCount)
    }

    @Test
    fun deletingUsesTheRestEndpointChecksTheSnapshotAndIsIdempotent() {
        enqueueCardLoad()
        val original = loadDeckCardWithApi(deckApi, DeckCardLink(2, 42))
        repeat(3) { server.takeRequest() }
        enqueueCardLoad()
        server.enqueue(jsonResponse(fullCard.replace("\"title\":", "\"deletedAt\":100,\"title\":")))
        deleteDeckCardWithApi(deckApi, original)
        repeat(3) { server.takeRequest() }
        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("/index.php/apps/deck/api/v1.1/boards/2/stacks/11/cards/42", request.path)

        enqueueCardLoad()
        server.enqueue(MockResponse().setResponseCode(HttpURLConnection.HTTP_NOT_FOUND))
        deleteDeckCardWithApi(deckApi, original)

        // A card that is already gone is not looked up any further.
        server.enqueue(jsonResponse("""{"id":2}"""))
        server.enqueue(jsonResponse("[]"))
        server.enqueue(jsonResponse("[]"))
        deleteDeckCardWithApi(deckApi, original)
        assertEquals(14, server.requestCount)

        enqueueCardLoad("new-etag")
        assertThrows(BackendException.Conflict::class.java) {
            deleteDeckCardWithApi(deckApi, original)
        }
        enqueueCardLoad()
        server.enqueue(MockResponse().setResponseCode(HttpURLConnection.HTTP_FORBIDDEN))
        assertThrows(BackendException.Permission::class.java) {
            deleteDeckCardWithApi(deckApi, original)
        }
    }

    private val fullCard = """{"id":42,"stackId":11,"title":"Call Alice","description":"Report",
        "owner":"alice","order":7,"type":"plain","archived":false,
        "duedate":"2026-09-21T14:13:20Z","startdate":"2026-09-20T10:00:00Z"}
    """.trimIndent()

    private fun enqueueCardLoad(etag: String = "card-etag", card: String = fullCard) {
        server.enqueue(jsonResponse("""{"id":2,"permissions":{"PERMISSION_EDIT":true}}"""))
        server.enqueue(jsonResponse("""[{"id":11,"cards":[{"id":42}]}]"""))
        server.enqueue(jsonResponse(card).setHeader("ETag", etag))
    }

    private companion object {
        const val DONE = "\"2026-11-30T09:15:00+00:00\""
    }

    @Test
    fun detailedOwnerObjectsLoadAndUpdateUsingTheirUidNotTheirDisplayName() {
        val detailed = fullCard.replace(
            "\"owner\":\"alice\"",
            """"owner":{"uid":"alice","primaryKey":"alice","displayname":"Alice Example"}"""
        )
        server.enqueue(jsonResponse("""{"id":2,"permissions":{"PERMISSION_EDIT":true}}"""))
        server.enqueue(jsonResponse("""[{"id":11,"cards":[$detailed]}]"""))
        assertEquals(
            "alice",
            loadDeckCardsWithApi(deckApi, DeckStackTarget(2, 11), false).single().owner
        )
        server.enqueue(jsonResponse("""{"id":2,"permissions":{"PERMISSION_EDIT":true}}"""))
        server.enqueue(jsonResponse("""[{"id":11,"cards":[{"id":42}]}]"""))
        server.enqueue(jsonResponse(detailed))
        val original = loadDeckCardWithApi(deckApi, DeckCardLink(2, 42))
        assertEquals("alice", original.owner)
        repeat(5) { server.takeRequest() }
        server.enqueue(jsonResponse("""{"id":2,"permissions":{"PERMISSION_EDIT":true}}"""))
        server.enqueue(jsonResponse("""[{"id":11,"cards":[{"id":42}]}]"""))
        server.enqueue(jsonResponse(detailed))
        server.enqueue(jsonResponse(detailed))
        updateDeckCardWithApi(deckApi, original, DeckCardDraft("Edited"))
        repeat(3) { server.takeRequest() }
        val body = JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertEquals("alice", body["owner"].asString)
        assertTrue(body["duedate"].isJsonNull)
    }

    @Test
    fun ownerUidFallbackAndInvalidOwnerShapesAreHandledConservatively() {
        assertEquals("alice", deckCardOwner(JsonParser.parseString("""{"primaryKey":"alice"}""")))
        for (invalid in listOf("null", "42", "[]", "{}", """{"displayname":"Alice"}""")) {
            assertThrows(BackendException.Protocol::class.java) {
                deckCardOwner(JsonParser.parseString(invalid))
            }
        }
    }

    @Test
    fun ssoWrappedParsingErrorsAreNotReportedAsFilesUnavailable() {
        server.enqueue(
            MockResponse().setResponseCode(900)
                .setBody(
                    "com.google.gson.JsonSyntaxException: Expected a string but was BEGIN_OBJECT"
                )
        )
        val failure = assertThrows(BackendException.Protocol::class.java) {
            loadDeckCardsWithApi(deckApi, DeckStackTarget(2, 11), false)
        }
        assertEquals("Nextcloud Deck returned malformed JSON", failure.message)
        server.enqueue(
            MockResponse().setResponseCode(900)
                .setBody("com.nextcloud.android.sso.exceptions.NextcloudApiNotRespondingException")
        )
        assertThrows(BackendException.FilesAppUnavailable::class.java) {
            loadDeckCardsWithApi(deckApi, DeckStackTarget(2, 11), false)
        }
    }

    @Test
    fun archiveFailuresKeepTheirClassificationAndIncompleteArchivesAreNotReturned() {
        enqueueCardLoad()
        val original = loadDeckCardWithApi(deckApi, DeckCardLink(2, 42))
        enqueueCardLoad()
        server.enqueue(MockResponse().setResponseCode(403))
        assertThrows(BackendException.Permission::class.java) {
            archiveDeckCardWithApi(deckApi, original)
        }
        server.enqueue(jsonResponse("""{"id":2}"""))
        server.enqueue(jsonResponse("""[{"id":11,"cards":[$fullCard]}]"""))
        server.enqueue(MockResponse().setResponseCode(503))
        assertThrows(BackendException.Retryable::class.java) {
            loadDeckCardsWithApi(deckApi, DeckStackTarget(2, 11), true)
        }
    }

    private fun jsonResponse(body: String) = MockResponse()
        .setResponseCode(HttpURLConnection.HTTP_OK)
        .setHeader("Content-Type", "application/json")
        .setBody(body)
}
