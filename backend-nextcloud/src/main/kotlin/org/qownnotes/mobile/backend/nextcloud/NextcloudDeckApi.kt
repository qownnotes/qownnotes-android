package org.qownnotes.mobile.backend.nextcloud

import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.annotations.SerializedName
import com.nextcloud.android.sso.api.ParsedResponse
import io.reactivex.Observable
import java.net.HttpURLConnection
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.qownnotes.mobile.core.BackendException
import org.qownnotes.mobile.core.DeckBoard
import org.qownnotes.mobile.core.DeckCard
import org.qownnotes.mobile.core.DeckCardDetails
import org.qownnotes.mobile.core.DeckCardDoneResult
import org.qownnotes.mobile.core.DeckCardDraft
import org.qownnotes.mobile.core.DeckCardLink
import org.qownnotes.mobile.core.DeckStack
import org.qownnotes.mobile.core.DeckStackTarget
import org.qownnotes.mobile.core.NextcloudDeck
import retrofit2.Call
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path

internal const val DECK_ENDPOINT = "/index.php/apps/deck/api/v1.1/"

/**
 * The Deck REST API requires `OCS-APIRequest: true` and JSON bodies. Nextcloud Files adds that
 * header to every Single Sign-On request itself and rejects a request that already carries it, so
 * it must not be declared here.
 */
internal interface DeckApi {
    @Headers("Accept: application/json")
    @GET("boards?details=true")
    fun getBoards(): Call<List<DeckBoardDto>>

    @Headers("Accept: application/json")
    @GET("boards/{boardId}/stacks")
    fun getStacks(@Path("boardId") boardId: Long): Call<List<DeckStackDto>>

    @Headers("Accept: application/json")
    @GET("boards/{boardId}")
    fun getBoard(@Path("boardId") boardId: Long): Call<DeckBoardDto>

    @Headers("Accept: application/json")
    @GET("boards/{boardId}/stacks/archived")
    fun getArchivedStacks(@Path("boardId") boardId: Long): Call<List<DeckStackDto>>

    @Headers("Accept: application/json")
    @PUT("boards/{boardId}/stacks/{stackId}/cards/{cardId}/archive")
    fun archiveCard(
        @Path("boardId") boardId: Long,
        @Path("stackId") stackId: Long,
        @Path("cardId") cardId: Long
    ): Call<DeckCardDto>

    @Headers("Accept: application/json")
    @GET("boards/{boardId}/stacks/{stackId}/cards/{cardId}")
    fun getCard(
        @Path("boardId") boardId: Long,
        @Path("stackId") stackId: Long,
        @Path("cardId") cardId: Long
    ): Call<DeckCardDto>

    @Headers("Accept: application/json", "Content-Type: application/json")
    @PUT("boards/{boardId}/stacks/{stackId}/cards/{cardId}")
    fun updateCard(
        @Path("boardId") boardId: Long,
        @Path("stackId") stackId: Long,
        @Path("cardId") cardId: Long,
        @Body request: JsonObject
    ): Call<DeckCardDto>

    @Headers("Accept: application/json", "Content-Type: application/json")
    @POST("boards/{boardId}/stacks/{stackId}/cards")
    fun createCard(
        @Path("boardId") boardId: Long,
        @Path("stackId") stackId: Long,
        @Body request: DeckCardWriteDto
    ): Call<DeckCardDto>

    /** Moves the card to [stackId] of the body. Deck responds with the list's cards. */
    @Headers("Accept: application/json", "Content-Type: application/json")
    @PUT("boards/{boardId}/stacks/{stackId}/cards/{cardId}/reorder")
    fun reorderCard(
        @Path("boardId") boardId: Long,
        @Path("stackId") stackId: Long,
        @Path("cardId") cardId: Long,
        @Body request: JsonObject
    ): Call<JsonElement>

    /** Deck moves deleted cards to its trash, from where they can be restored. */
    @Headers("Accept: application/json")
    @DELETE("boards/{boardId}/stacks/{stackId}/cards/{cardId}")
    fun deleteCard(
        @Path("boardId") boardId: Long,
        @Path("stackId") stackId: Long,
        @Path("cardId") cardId: Long
    ): Call<JsonElement>
}

internal fun loadDeckCardWithApi(deckApi: DeckApi, link: DeckCardLink): DeckCardDetails {
    val board = deckApi.getBoard(link.boardId).execute().deckBody("board")
    if (board.id != link.boardId || board.deletedAt != 0L) throw BackendException.RemoteMissing()
    val stacks = deckApi.getStacks(link.boardId).execute().deckBody("lists")
    val stack = stacks.firstOrNull { stack ->
        stack.deletedAt == 0L && stack.cards.orEmpty().any { it.id == link.cardId }
    } ?: deckApi.getArchivedStacks(link.boardId).execute().deckBody("archived lists")
        .firstOrNull { stack ->
            stack.deletedAt == 0L && stack.cards.orEmpty().any { it.id == link.cardId }
        } ?: throw BackendException.RemoteMissing()
    val stackId = stack.id ?: throw BackendException.Protocol("Deck list is missing its id")
    val response = deckApi.getCard(link.boardId, stackId, link.cardId).execute()
    return response.deckBody("card").details(
        link.boardId,
        stackId,
        editable = !board.archived && board.permissions?.edit == true,
        etag = response.headers()["ETag"]
    ).also {
        if (it.id != link.cardId || it.stackId != stackId) throw BackendException.RemoteMissing()
    }
}

internal fun updateDeckCardWithApi(
    deckApi: DeckApi,
    original: DeckCardDetails,
    draft: DeckCardDraft
): DeckCardDetails {
    val current = reviewedDeckCardForWrite(deckApi, original, draft)
    return writeDeckCard(deckApi, current, draft, current.done)
}

internal fun setDeckCardDoneWithApi(
    deckApi: DeckApi,
    original: DeckCardDetails,
    draft: DeckCardDraft,
    done: Boolean,
    now: Instant = Instant.now()
): DeckCardDoneResult {
    if (original.archived) throw BackendException.Permission()
    val current = reviewedDeckCardForWrite(deckApi, original, draft)
    if (!current.doneSupported) throw BackendException.FeatureUnavailable(DONE_UNAVAILABLE)
    val updated = writeDeckCard(
        deckApi,
        current,
        draft,
        if (done) current.done ?: now.truncatedTo(ChronoUnit.SECONDS).toString() else null
    )
    if (updated.isDone != done) throw BackendException.FeatureUnavailable(DONE_UNAVAILABLE)
    val movedTo = if (done) moveToDoneStack(deckApi, updated) else null
    // The editor stays open, so later edits must be checked against the card as Deck now has it.
    val reloaded = loadDeckCardWithApi(deckApi, DeckCardLink(updated.boardId, updated.id))
    return DeckCardDoneResult(reloaded, movedTo)
}

/**
 * Deck moves a card to the board's done list only through its internal web route. The REST API
 * sets the done date without moving the card, so mirror the move here.
 */
private fun moveToDoneStack(deckApi: DeckApi, card: DeckCardDetails): DeckStack? {
    val doneStack = deckApi.getStacks(card.boardId).execute().deckBody("lists")
        .firstOrNull { it.deletedAt == 0L && it.isDoneColumn }
        ?: return null
    val doneStackId = doneStack.id ?: throw BackendException.Protocol("Deck list is missing its id")
    if (doneStackId == card.stackId) return null
    val request = JsonObject().apply {
        addProperty("stackId", doneStackId)
        addProperty("order", 0)
    }
    deckApi.reorderCard(card.boardId, doneStackId, card.id, request).execute().deckBody("card")
    return DeckStack(
        doneStackId,
        doneStack.title?.takeIf(String::isNotBlank) ?: "List $doneStackId"
    )
}

internal fun deleteDeckCardWithApi(deckApi: DeckApi, original: DeckCardDetails) {
    if (!original.editable) throw BackendException.Permission()
    val current = try {
        loadDeckCardWithApi(deckApi, DeckCardLink(original.boardId, original.id))
    } catch (missing: BackendException.RemoteMissing) {
        return
    }
    if (!current.editable) throw BackendException.Permission()
    if (current != original) throw BackendException.Conflict()
    val response = deckApi.deleteCard(current.boardId, current.stackId, current.id).execute()
    // A card deleted concurrently already has the requested outcome.
    if (response.isSuccessful || response.code() == HttpURLConnection.HTTP_NOT_FOUND) return
    response.deckBody("card")
}

private const val DONE_UNAVAILABLE =
    "Marking cards as done requires a newer version of the Deck app on Nextcloud"

/** The current server card, when it still matches the snapshot the user reviewed. */
private fun reviewedDeckCardForWrite(
    deckApi: DeckApi,
    original: DeckCardDetails,
    draft: DeckCardDraft
): DeckCardDetails {
    NextcloudDeck.cardTitle(draft.title)
        ?.takeIf { it.length <= NextcloudDeck.MAX_CARD_TITLE_LENGTH }
        ?: throw IllegalArgumentException("Invalid Deck card title")
    if (!original.editable) throw BackendException.Permission()
    val current = loadDeckCardWithApi(deckApi, DeckCardLink(original.boardId, original.id))
    if (!current.editable) throw BackendException.Permission()
    if (current != original) throw BackendException.Conflict()
    return current
}

private fun writeDeckCard(
    deckApi: DeckApi,
    current: DeckCardDetails,
    draft: DeckCardDraft,
    done: String?
): DeckCardDetails {
    val title = requireNotNull(NextcloudDeck.cardTitle(draft.title))
    val request = JsonObject().apply {
        addProperty("title", title)
        addProperty("description", draft.description)
        addProperty("type", current.type)
        addProperty("owner", current.owner)
        addProperty("order", current.order)
        addProperty("archived", current.archived)
        add(
            "duedate",
            draft.dueAtEpochSeconds?.let {
                com.google.gson.JsonPrimitive(Instant.ofEpochSecond(it).toString())
            } ?: JsonNull.INSTANCE
        )
        add(
            "startdate",
            current.startDate?.let { com.google.gson.JsonPrimitive(it) }
                ?: JsonNull.INSTANCE
        )
        // Deck clears the done state of cards updated without it. Older versions do not know it.
        if (current.doneSupported) {
            add("done", done?.let { com.google.gson.JsonPrimitive(it) } ?: JsonNull.INSTANCE)
        }
    }
    // Deck Gson uses serializeNulls for both standard Retrofit and SSO, which serializes @Body
    // values directly through Gson. RequestBody would be serialized as an object by SSO.
    val response = deckApi.updateCard(
        current.boardId,
        current.stackId,
        current.id,
        request
    ).execute()
    return response.deckBody("card").details(
        current.boardId,
        current.stackId,
        current.editable,
        response.headers()["ETag"]
    ).also {
        if (it.id != current.id) throw BackendException.Protocol("Deck returned a different card")
    }
}

private fun DeckCardDto.details(
    boardId: Long,
    fallbackStackId: Long,
    editable: Boolean,
    etag: String?
): DeckCardDetails {
    if (deletedAt != 0L) throw BackendException.RemoteMissing()
    return DeckCardDetails(
        id = id ?: throw BackendException.Protocol("Deck card is missing its id"),
        boardId = boardId,
        stackId = stackId ?: fallbackStackId,
        title = title ?: throw BackendException.Protocol("Deck card is missing its title"),
        description = description.orEmpty(),
        dueAtEpochSeconds = duedate?.let {
            try {
                Instant.parse(it).epochSecond
            } catch (error: Exception) {
                throw BackendException.Protocol("Deck returned an invalid due date", error)
            }
        },
        owner = deckCardOwner(owner),
        order = order ?: throw BackendException.Protocol("Deck card is missing its order"),
        type = type ?: throw BackendException.Protocol("Deck card is missing its type"),
        archived = archived,
        startDate = startdate,
        etag = etag ?: this.etag,
        editable = editable,
        // Deck versions with done support always include the property, `null` while not done.
        done = done?.takeIf { it.isJsonPrimitive }?.asString,
        doneSupported = done != null
    )
}

/** Detailed Deck responses resolve owners to user objects; older responses use a UID string. */
internal fun deckCardOwner(owner: JsonElement?): String {
    val uid = when {
        owner == null || owner.isJsonNull -> null
        owner.isJsonPrimitive && owner.asJsonPrimitive.isString -> owner.asString
        owner.isJsonObject -> listOf("uid", "primaryKey").firstNotNullOfOrNull { key ->
            owner.asJsonObject.get(key)
                ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                ?.asString?.takeIf(String::isNotBlank)
        }
        else -> null
    }
    return uid?.takeIf(String::isNotBlank)
        ?: throw BackendException.Protocol("Deck card is missing its owner UID")
}

internal fun loadDeckBoardsWithApi(
    deckApi: DeckApi,
    writableOnly: Boolean = true
): List<DeckBoard> {
    val boards = deckApi.getBoards().execute().deckBody("boards", missingDeckIsUnavailable = true)
    return boards
        .filter { board ->
            !board.archived && board.deletedAt == 0L &&
                (!writableOnly || board.permissions?.edit != false)
        }
        .map { board ->
            val id = board.id ?: throw BackendException.Protocol("Deck board is missing its id")
            // Boards include their lists when details are requested; older servers may omit them.
            val stacks = board.stacks
                ?: deckApi.getStacks(
                    id
                ).execute().deckBody("lists", missingDeckIsUnavailable = true)
            DeckBoard(
                id = id,
                title = board.title?.takeIf(String::isNotBlank) ?: "Board $id",
                stacks = stacks
                    .filter { it.deletedAt == 0L }
                    .sortedWith(
                        compareBy<DeckStackDto> {
                            it.order ?: Int.MAX_VALUE
                        }.thenBy { it.id }
                    )
                    .map { stack ->
                        val stackId = stack.id
                            ?: throw BackendException.Protocol("Deck list is missing its id")
                        DeckStack(
                            stackId,
                            stack.title?.takeIf(String::isNotBlank) ?: "List $stackId"
                        )
                    },
                editable = if (writableOnly) {
                    board.permissions?.edit != false
                } else {
                    board.permissions?.edit == true
                }
            )
        }
        .sortedWith(
            compareBy(String.CASE_INSENSITIVE_ORDER, DeckBoard::title).thenBy(DeckBoard::id)
        )
}

internal fun loadDeckCardsWithApi(
    deckApi: DeckApi,
    target: DeckStackTarget,
    includeArchived: Boolean
): List<DeckCardDetails> {
    val board = deckApi.getBoard(target.boardId).execute().deckBody("board")
    if (board.id != target.boardId || board.deletedAt != 0L) throw BackendException.RemoteMissing()
    val active = deckApi.getStacks(target.boardId).execute().deckBody("lists")
    val archived = if (includeArchived) {
        deckApi.getArchivedStacks(target.boardId).execute().deckBody("archived lists")
    } else {
        emptyList()
    }
    val editable = !board.archived && board.permissions?.edit == true
    return (active + archived)
        .filter { it.id == target.stackId && it.deletedAt == 0L }
        .flatMap { stack -> stack.cards.orEmpty() }
        .filter { it.deletedAt == 0L && (includeArchived || !it.archived) }
        .map { it.details(target.boardId, target.stackId, editable, null) }
        .distinctBy(DeckCardDetails::id)
        .sortedWith(compareBy<DeckCardDetails> { it.order }.thenBy { it.id })
}

internal fun archiveDeckCardWithApi(deckApi: DeckApi, original: DeckCardDetails) {
    if (!original.editable || original.archived) throw BackendException.Permission()
    val current = loadDeckCardWithApi(deckApi, DeckCardLink(original.boardId, original.id))
    if (!current.editable) throw BackendException.Permission()
    if (current != original) throw BackendException.Conflict()
    deckApi.archiveCard(current.boardId, current.stackId, current.id).execute().deckBody("card")
}

internal fun createDeckCardWithApi(
    deckApi: DeckApi,
    target: DeckStackTarget,
    card: DeckCardDraft
): DeckCard {
    val title = NextcloudDeck.cardTitle(card.title)
        ?.takeIf { it.length <= NextcloudDeck.MAX_CARD_TITLE_LENGTH }
        ?: throw IllegalArgumentException(
            "Card titles must be 1 to ${NextcloudDeck.MAX_CARD_TITLE_LENGTH} characters"
        )
    val request = DeckCardWriteDto(
        title = title,
        type = "plain",
        order = 0,
        description = card.description,
        duedate = card.dueAtEpochSeconds?.let { Instant.ofEpochSecond(it).toString() }
    )
    val response = deckApi.createCard(target.boardId, target.stackId, request).execute()
    if (response.code() == HttpURLConnection.HTTP_NOT_FOUND) {
        throw BackendException.FeatureUnavailable(
            "The Deck list no longer exists, or the Deck app is not enabled on Nextcloud"
        )
    }
    val created = response.deckBody("card")
    return DeckCard(
        id = created.id ?: throw BackendException.Protocol("Deck card is missing its id"),
        boardId = target.boardId,
        stackId = created.stackId ?: target.stackId,
        title = created.title?.takeIf(String::isNotBlank) ?: title
    )
}

private fun <T> Response<T>.deckBody(
    description: String,
    missingDeckIsUnavailable: Boolean = false
): T {
    if (!isSuccessful) {
        val status = code()
        // SSO wraps JSON conversion errors as HTTP 900 too. Do not mislabel those as an
        // unavailable Files app, or expose response content in the user-facing error.
        if (status == 900) {
            val detail = errorBody()?.string().orEmpty()
            if (detail.contains(
                    "JsonSyntaxException"
                ) || detail.contains("MalformedJsonException") ||
                detail.contains("JsonParseException") || detail.contains("Expected a string")
            ) {
                throw BackendException.Protocol("Nextcloud Deck returned malformed JSON")
            }
        }
        if (missingDeckIsUnavailable && status == HttpURLConnection.HTTP_NOT_FOUND) {
            throw BackendException.FeatureUnavailable(
                "Install and enable the Deck app on Nextcloud"
            )
        }
        if (status == HttpURLConnection.HTTP_BAD_REQUEST) {
            throw BackendException.Protocol("Nextcloud Deck rejected the $description")
        }
        if (status == HttpURLConnection.HTTP_NOT_FOUND) throw BackendException.RemoteMissing()
        throw backendExceptionForHttpStatus(status, DeckHttpException(status))
    }
    return body() ?: throw BackendException.Protocol("Nextcloud Deck returned empty $description")
}

private class DeckHttpException(statusCode: Int) :
    Exception("Nextcloud Deck returned HTTP $statusCode")

internal data class DeckBoardDto(
    val id: Long? = null,
    val title: String? = null,
    val archived: Boolean = false,
    val deletedAt: Long = 0,
    val permissions: DeckPermissionsDto? = null,
    val stacks: List<DeckStackDto>? = null
)

internal data class DeckPermissionsDto(@SerializedName("PERMISSION_EDIT") val edit: Boolean? = null)

internal data class DeckStackDto(
    val id: Long? = null,
    val title: String? = null,
    val order: Int? = null,
    val deletedAt: Long = 0,
    val cards: List<DeckCardDto>? = null,
    val isDoneColumn: Boolean = false
)

internal data class DeckCardWriteDto(
    val title: String,
    val type: String,
    val order: Int,
    val description: String,
    val duedate: String?
)

internal data class DeckCardDto(
    val id: Long? = null,
    val stackId: Long? = null,
    val title: String? = null,
    val description: String? = null,
    val duedate: String? = null,
    val startdate: String? = null,
    val owner: JsonElement? = null,
    val order: Int? = null,
    val type: String? = null,
    val archived: Boolean = false,
    val deletedAt: Long = 0,
    @SerializedName("ETag") val etag: String? = null,
    /** Missing on Deck versions without done support, and JSON `null` while not done. */
    val done: JsonElement? = null
)

internal const val DECK_API_VERSION = "1.1"

/**
 * Whether the capabilities list the Deck app with [DECK_API_VERSION]. Nextcloud omits the Deck
 * capability when the app is not installed, disabled, or not enabled for the user.
 */
internal fun supportsDeckApi(observable: Observable<ParsedResponse<OcsResponse>>): Boolean {
    val response = observable.blockingSingle().response
        ?: throw BackendException.Protocol("Nextcloud returned an empty capabilities response")
    val capabilities = response.ocs?.data?.capabilities
        ?: throw BackendException.Protocol("Nextcloud returned a malformed capabilities response")
    val deck = capabilities.get("deck")?.takeIf { it.isJsonObject }?.asJsonObject ?: return false
    val versions = deck.get("apiVersions")?.takeIf { it.isJsonArray }?.asJsonArray ?: return false
    return versions.any {
        it.isJsonPrimitive && it.asJsonPrimitive.isString && it.asString == DECK_API_VERSION
    }
}
