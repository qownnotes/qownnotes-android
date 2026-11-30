package org.qownnotes.mobile.backend.nextcloud

import android.content.Context
import android.net.Uri
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonParseException
import com.google.gson.annotations.SerializedName
import com.google.gson.stream.MalformedJsonException
import com.nextcloud.android.sso.AccountImporter
import com.nextcloud.android.sso.aidl.NextcloudRequest
import com.nextcloud.android.sso.api.EmptyResponse
import com.nextcloud.android.sso.api.NextcloudAPI
import com.nextcloud.android.sso.api.ParsedResponse
import com.nextcloud.android.sso.exceptions.NextcloudApiNotRespondingException
import com.nextcloud.android.sso.exceptions.NextcloudFilesAppAccountNotFoundException
import com.nextcloud.android.sso.exceptions.NextcloudFilesAppAccountPermissionNotGrantedException
import com.nextcloud.android.sso.exceptions.NextcloudHttpRequestFailedException
import com.nextcloud.android.sso.exceptions.NextcloudNetworkException
import com.nextcloud.android.sso.exceptions.TokenMismatchException
import io.reactivex.Observable
import java.io.IOException
import java.net.HttpURLConnection
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.qownnotes.mobile.core.Account
import org.qownnotes.mobile.core.BackendCapabilities
import org.qownnotes.mobile.core.BackendException
import org.qownnotes.mobile.core.DeckBoard
import org.qownnotes.mobile.core.DeckCard
import org.qownnotes.mobile.core.DeckCardDetails
import org.qownnotes.mobile.core.DeckCardDoneResult
import org.qownnotes.mobile.core.DeckCardDraft
import org.qownnotes.mobile.core.DeckCardLink
import org.qownnotes.mobile.core.DeckStackTarget
import org.qownnotes.mobile.core.Note
import org.qownnotes.mobile.core.NoteArchiveBackend
import org.qownnotes.mobile.core.NoteBackend
import org.qownnotes.mobile.core.NoteDeckBackend
import org.qownnotes.mobile.core.NoteFolderBackend
import org.qownnotes.mobile.core.NoteFolderDiscovery
import org.qownnotes.mobile.core.NoteFolderDiscoveryBackend
import org.qownnotes.mobile.core.NoteMediaBackend
import org.qownnotes.mobile.core.NoteSettings
import org.qownnotes.mobile.core.NoteSettingsBackend
import org.qownnotes.mobile.core.NoteShare
import org.qownnotes.mobile.core.NoteShareBackend
import org.qownnotes.mobile.core.NoteShareChange
import org.qownnotes.mobile.core.NoteShareStatus
import org.qownnotes.mobile.core.NoteTagFileBackend
import org.qownnotes.mobile.core.NoteTagFileDownload
import org.qownnotes.mobile.core.PullCheckpoint
import org.qownnotes.mobile.core.PullResult
import org.qownnotes.mobile.core.RemoteFolderListing
import org.qownnotes.mobile.core.RemoteNote
import org.qownnotes.mobile.core.RemoteNoteVersion
import org.qownnotes.mobile.core.TrashedNote
import org.qownnotes.mobile.core.noteMediaFolder
import retrofit2.Call
import retrofit2.NextcloudRetrofitApiBuilder
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

class NextcloudBackend(context: Context) :
    NoteBackend,
    NoteArchiveBackend,
    NoteMediaBackend,
    NoteSettingsBackend,
    NoteFolderDiscoveryBackend,
    NoteFolderBackend,
    NoteTagFileBackend,
    NoteDeckBackend,
    NoteShareBackend {
    private val applicationContext = context.applicationContext
    private val gson = GsonBuilder().create()
    private val deckGson = GsonBuilder().serializeNulls().create()

    override val capabilities =
        BackendCapabilities(
            categories = true,
            // The server derives categories from the path below the notes root at any depth.
            nestedCategories = true,
            favorites = true,
            attachments = true,
            readOnlyNotes = true
        )

    override suspend fun validateAccount(account: Account): String = withContext(Dispatchers.IO) {
        try {
            withApis(account) { capabilitiesApi, _, _ ->
                validateCapabilities(capabilitiesApi.getCapabilities())
            }
        } catch (error: Throwable) {
            throw error.asBackendException()
        }
    }

    override suspend fun discoverAccount(account: Account): Account = withContext(Dispatchers.IO) {
        try {
            withApis(account) { capabilitiesApi, _, _ ->
                val discovered = resolveCapabilities(capabilitiesApi.getCapabilities())
                account.copy(apiVersion = discovered.version, apiBasePath = discovered.basePath)
            }
        } catch (error: Throwable) {
            throw error.asBackendException()
        }
    }

    override suspend fun pull(account: Account, checkpoint: PullCheckpoint): PullResult =
        withContext(Dispatchers.IO) {
            try {
                withApis(account) { _, notesApi, _ -> pullFromApi(notesApi, checkpoint) }
            } catch (error: Throwable) {
                throw error.asBackendException()
            }
        }

    override suspend fun get(account: Account, remoteId: Long): RemoteNote =
        withContext(Dispatchers.IO) {
            try {
                withApis(account) { _, notesApi, _ -> getNoteFromApi(notesApi, remoteId) }
            } catch (error: Throwable) {
                throw error.asBackendException()
            }
        }

    override suspend fun create(account: Account, note: Note): RemoteNote =
        withContext(Dispatchers.IO) {
            try {
                withApis(account) { _, notesApi, _ -> createWithApi(notesApi, note) }
            } catch (error: Throwable) {
                throw error.asBackendException()
            }
        }

    override suspend fun update(account: Account, note: Note): RemoteNote =
        withContext(Dispatchers.IO) {
            try {
                withApis(account) { _, notesApi, _ -> updateWithApi(notesApi, note) }
            } catch (error: Throwable) {
                throw error.asBackendException()
            }
        }

    override suspend fun delete(account: Account, remoteId: Long) = withContext(Dispatchers.IO) {
        try {
            withApis(account) { _, notesApi, _ -> deleteWithApi(notesApi, remoteId) }
        } catch (error: Throwable) {
            throw error.asBackendException()
        }
    }

    override suspend fun uploadMedia(
        account: Account,
        notesPath: String,
        fileName: String,
        mimeType: String,
        content: ByteArray
    ): String = withContext(Dispatchers.IO) {
        try {
            withMediaClient(account, notesPath) { client, endpoint ->
                uploadImageWithClient(client, endpoint, fileName, mimeType, content)
            }
        } catch (error: Throwable) {
            throw error.asBackendException()
        }
    }

    override suspend fun downloadTagFile(account: Account, etag: String?): NoteTagFileDownload =
        withContext(Dispatchers.IO) {
            try {
                withWebDav(account) { client, endpoint ->
                    downloadTagFileWithClient(client, endpoint, etag)
                }
            } catch (error: Throwable) {
                throw error.asBackendException()
            }
        }

    override suspend fun uploadTagFile(
        account: Account,
        content: ByteArray,
        etag: String
    ): String? = withContext(Dispatchers.IO) {
        try {
            withWebDav(account) { client, endpoint ->
                uploadTagFileWithClient(client, endpoint, content, etag)
            }
        } catch (error: Throwable) {
            throw error.asBackendException()
        }
    }

    override suspend fun settings(account: Account): NoteSettings = withContext(Dispatchers.IO) {
        try {
            withApis(account) { _, notesApi, _ -> loadSettingsFromApi(notesApi) }
        } catch (error: Throwable) {
            throw error.asBackendException()
        }
    }

    override suspend fun updateSettings(
        account: Account,
        notesPath: String?,
        fileSuffix: String?
    ): NoteSettings = withContext(Dispatchers.IO) {
        try {
            if (fileSuffix != null && fileSuffix !in STANDARD_FILE_SUFFIXES &&
                !NextcloudProtocol.isAtLeast(account.apiVersion.orEmpty(), "1.3")
            ) {
                throw BackendException.FeatureUnavailable(
                    "Custom file extensions require Nextcloud Notes API 1.3 or newer"
                )
            }
            withApis(account) { _, notesApi, _ ->
                updateSettingsWithApi(notesApi, notesPath, fileSuffix)
            }
        } catch (error: Throwable) {
            throw error.asBackendException()
        }
    }

    override suspend fun discoverNoteFolders(account: Account): NoteFolderDiscovery =
        withContext(Dispatchers.IO) {
            try {
                withNextcloudApi(account) { api ->
                    val notesApi = NextcloudRetrofitApiBuilder(
                        api,
                        account.apiBasePath ?: NOTES_ENDPOINT
                    ).create(NotesApi::class.java)
                    discoverNoteFoldersWithClient(
                        NextcloudWebDavRequestClient(api),
                        loadSettingsFromApi(notesApi)
                    ) { path -> webDavEndpoint(account, path) }
                }
            } catch (error: Throwable) {
                throw error.asBackendException()
            }
        }

    override suspend fun browseFolder(
        account: Account,
        path: String,
        fileSuffix: String
    ): RemoteFolderListing? = withContext(Dispatchers.IO) {
        try {
            withNextcloudApi(account) { api ->
                browseFolderWithClient(NextcloudWebDavRequestClient(api), path, fileSuffix) {
                    webDavEndpoint(account, it)
                }
            }
        } catch (error: Throwable) {
            throw error.asBackendException()
        }
    }

    override suspend fun createFolder(account: Account, path: String) =
        withContext(Dispatchers.IO) {
            try {
                withWebDav(account) { client, endpoint ->
                    createFolderWithClient(client, path) { endpoint.withFolder(it) }
                }
            } catch (error: Throwable) {
                throw error.asBackendException()
            }
        }

    override suspend fun removeEmptyFolder(account: Account, path: String): Boolean =
        withContext(Dispatchers.IO) {
            try {
                withWebDav(account) { client, endpoint ->
                    removeEmptyFolderWithClient(client, path) { endpoint.withFolder(it) }
                }
            } catch (error: Throwable) {
                throw error.asBackendException()
            }
        }

    override suspend fun versions(account: Account, note: Note): List<RemoteNoteVersion> =
        withContext(Dispatchers.IO) {
            try {
                withApis(account) { _, notesApi, archiveApi ->
                    loadVersionsFromApis(notesApi, archiveApi, note)
                }
            } catch (error: Throwable) {
                throw error.asBackendException()
            }
        }

    override suspend fun trashedNotes(
        account: Account,
        categories: Set<String>
    ): List<TrashedNote> = withContext(Dispatchers.IO) {
        try {
            withApis(account) { _, notesApi, archiveApi ->
                loadTrashedNotesFromApis(notesApi, archiveApi, categories)
            }
        } catch (error: Throwable) {
            throw error.asBackendException()
        }
    }

    override suspend fun restoreTrashedNote(account: Account, note: TrashedNote) =
        withContext(Dispatchers.IO) {
            try {
                withApis(account) { _, notesApi, archiveApi ->
                    val settings = notesApi.getSettings().execute().requiredBody("settings")
                    verifyArchiveSupport(archiveApi, settings, requireVersions = false)
                    restoreTrashedNoteWithApi(archiveApi, note)
                }
            } catch (error: Throwable) {
                throw error.asBackendException()
            }
        }

    override suspend fun supportsDeck(account: Account): Boolean = withContext(Dispatchers.IO) {
        try {
            withApis(account) { capabilitiesApi, _, _ ->
                supportsDeckApi(capabilitiesApi.getCapabilities())
            }
        } catch (error: Throwable) {
            throw error.asBackendException()
        }
    }

    override suspend fun deckBoards(account: Account): List<DeckBoard> =
        withContext(Dispatchers.IO) {
            try {
                withDeckApi(account) { loadDeckBoardsWithApi(it) }
            } catch (error: Throwable) {
                throw error.asBackendException()
            }
        }

    override suspend fun createDeckCard(
        account: Account,
        target: DeckStackTarget,
        card: DeckCardDraft
    ): DeckCard = withContext(Dispatchers.IO) {
        try {
            withDeckApi(account) { deckApi -> createDeckCardWithApi(deckApi, target, card) }
        } catch (error: Throwable) {
            throw error.asBackendException()
        }
    }

    override suspend fun deckCard(account: Account, link: DeckCardLink): DeckCardDetails =
        withContext(Dispatchers.IO) {
            try {
                withDeckApi(account) { loadDeckCardWithApi(it, link) }
            } catch (error: Throwable) {
                throw error.asBackendException()
            }
        }

    override suspend fun deckBrowseBoards(account: Account): List<DeckBoard> =
        withContext(Dispatchers.IO) {
            try {
                withDeckApi(account) { loadDeckBoardsWithApi(it, writableOnly = false) }
            } catch (error: Throwable) {
                throw error.asBackendException()
            }
        }

    override suspend fun deckCards(
        account: Account,
        target: DeckStackTarget,
        includeArchived: Boolean
    ): List<DeckCardDetails> = withContext(Dispatchers.IO) {
        try {
            withDeckApi(account) { loadDeckCardsWithApi(it, target, includeArchived) }
        } catch (error: Throwable) {
            throw error.asBackendException()
        }
    }

    override suspend fun archiveDeckCard(account: Account, original: DeckCardDetails) =
        withContext(Dispatchers.IO) {
            try {
                withDeckApi(account) { archiveDeckCardWithApi(it, original) }
            } catch (error: Throwable) {
                throw error.asBackendException()
            }
        }

    override suspend fun setDeckCardDone(
        account: Account,
        original: DeckCardDetails,
        draft: DeckCardDraft,
        done: Boolean
    ): DeckCardDoneResult = withContext(Dispatchers.IO) {
        try {
            withDeckApi(account) { setDeckCardDoneWithApi(it, original, draft, done) }
        } catch (error: Throwable) {
            throw error.asBackendException()
        }
    }

    override suspend fun deleteDeckCard(account: Account, original: DeckCardDetails) =
        withContext(Dispatchers.IO) {
            try {
                withDeckApi(account) { deleteDeckCardWithApi(it, original) }
            } catch (error: Throwable) {
                throw error.asBackendException()
            }
        }

    override suspend fun updateDeckCard(
        account: Account,
        original: DeckCardDetails,
        draft: DeckCardDraft
    ): DeckCardDetails = withContext(Dispatchers.IO) {
        try {
            withDeckApi(account) { updateDeckCardWithApi(it, original, draft) }
        } catch (error: Throwable) {
            throw error.asBackendException()
        }
    }

    override suspend fun noteShare(account: Account, note: Note): NoteShareStatus =
        withContext(Dispatchers.IO) {
            try {
                withShareApis(account) { capabilitiesApi, notesApi, shareApi ->
                    loadNoteShareWithApis(capabilitiesApi, notesApi, shareApi, note)
                }
            } catch (error: Throwable) {
                throw error.asBackendException()
            }
        }

    override suspend fun createNoteShare(
        account: Account,
        note: Note,
        password: String?
    ): NoteShare = withContext(Dispatchers.IO) {
        try {
            withShareApis(account) { _, notesApi, shareApi ->
                createNoteShareWithApis(notesApi, shareApi, note, password)
            }
        } catch (error: Throwable) {
            throw error.asBackendException()
        }
    }

    override suspend fun updateNoteShare(
        account: Account,
        share: NoteShare,
        change: NoteShareChange
    ): NoteShare = withContext(Dispatchers.IO) {
        try {
            withShareApis(account) { _, _, shareApi ->
                updateNoteShareWithApi(shareApi, share, change)
            }
        } catch (error: Throwable) {
            throw error.asBackendException()
        }
    }

    override suspend fun deleteNoteShare(account: Account, share: NoteShare) =
        withContext(Dispatchers.IO) {
            try {
                withShareApis(account) { _, _, shareApi -> deleteNoteShareWithApi(shareApi, share) }
            } catch (error: Throwable) {
                throw error.asBackendException()
            }
        }

    private fun <T> withShareApis(
        account: Account,
        block: (CapabilitiesApi, NotesApi, ShareApi) -> T
    ): T = withNextcloudApi(account) { api ->
        block(
            NextcloudRetrofitApiBuilder(api, OCS_ENDPOINT).create(CapabilitiesApi::class.java),
            NextcloudRetrofitApiBuilder(api, account.apiBasePath ?: NOTES_ENDPOINT)
                .create(NotesApi::class.java),
            NextcloudRetrofitApiBuilder(api, SHARE_ENDPOINT).create(ShareApi::class.java)
        )
    }

    private fun <T> withDeckApi(account: Account, block: (DeckApi) -> T): T =
        withNextcloudApi(account, deckGson) { api ->
            block(NextcloudRetrofitApiBuilder(api, DECK_ENDPOINT).create(DeckApi::class.java))
        }

    private fun <T> withApis(
        account: Account,
        block: (CapabilitiesApi, NotesApi, QOwnNotesApi) -> T
    ): T {
        if (AccountImporter.getAccountForName(applicationContext, account.ssoAccountName) == null) {
            throw BackendException.AccountRemoved()
        }
        val ssoAccount = try {
            AccountImporter.getSingleSignOnAccount(applicationContext, account.ssoAccountName)
        } catch (error: NextcloudFilesAppAccountNotFoundException) {
            throw BackendException.AuthorizationRequired(error)
        }
        val api = NextcloudAPI(applicationContext, ssoAccount, gson)
        return try {
            block(
                NextcloudRetrofitApiBuilder(api, OCS_ENDPOINT).create(CapabilitiesApi::class.java),
                NextcloudRetrofitApiBuilder(
                    api,
                    account.apiBasePath ?: NOTES_ENDPOINT
                ).create(NotesApi::class.java),
                NextcloudRetrofitApiBuilder(api, account.apiBasePath ?: QOWNNOTES_API_ENDPOINT)
                    .create(QOwnNotesApi::class.java)
            )
        } finally {
            api.close()
        }
    }

    private fun <T> withMediaClient(
        account: Account,
        notesPath: String,
        block: (MediaRequestClient, String) -> T
    ): T = withNextcloudApi(account) { api ->
        block(NextcloudMediaRequestClient(api), webDavEndpoint(account, notesPath))
    }

    /** Resolves the Notes folder and runs [block] with WebDAV access to it in one SSO session. */
    private fun <T> withWebDav(account: Account, block: (WebDavRequestClient, String) -> T): T =
        withNextcloudApi(account) { api ->
            val notesApi =
                NextcloudRetrofitApiBuilder(
                    api,
                    account.apiBasePath ?: NOTES_ENDPOINT
                ).create(NotesApi::class.java)
            val settings = loadSettingsFromApi(notesApi)
            block(NextcloudWebDavRequestClient(api), webDavEndpoint(account, settings.notesPath))
        }

    private fun <T> withNextcloudApi(
        account: Account,
        requestGson: com.google.gson.Gson = gson,
        block: (NextcloudAPI) -> T
    ): T {
        if (AccountImporter.getAccountForName(applicationContext, account.ssoAccountName) == null) {
            throw BackendException.AccountRemoved()
        }
        val ssoAccount = try {
            AccountImporter.getSingleSignOnAccount(applicationContext, account.ssoAccountName)
        } catch (error: NextcloudFilesAppAccountNotFoundException) {
            throw BackendException.AuthorizationRequired(error)
        }
        val api = NextcloudAPI(applicationContext, ssoAccount, requestGson)
        return try {
            block(api)
        } finally {
            api.close()
        }
    }

    private fun webDavEndpoint(account: Account, notesPath: String): String = buildString {
        append("/remote.php/dav/files/")
        append(Uri.encode(account.userId))
        append('/')
        notesPath.trim('/').split('/').filter(String::isNotBlank).forEach { segment ->
            append(Uri.encode(segment))
            append('/')
        }
    }

    /** The WebDAV URL of a category below this notes folder URL. */
    private fun String.withFolder(category: String): String = buildString {
        append(this@withFolder.trimEnd('/'))
        append('/')
        category.split('/').filter(String::isNotEmpty).forEach { segment ->
            append(Uri.encode(segment))
            append('/')
        }
    }

    private companion object {
        const val OCS_ENDPOINT = "/ocs/v2.php/cloud/"
        const val NOTES_ENDPOINT = "/index.php/apps/notes/api/v1/"
        const val QOWNNOTES_API_ENDPOINT = "/index.php/apps/qownnotesapi/api/v1/"
    }
}

internal object NextcloudProtocol {
    fun parseVersions(element: JsonElement?): List<String> = when {
        element == null || element.isJsonNull -> emptyList()
        element.isJsonArray -> element.asJsonArray.mapNotNull {
            it.takeIf(JsonElement::isJsonPrimitive)?.asString
        }
        element.isJsonPrimitive -> listOf(element.asString)
        else -> emptyList()
    }

    fun selectSupportedVersion(versions: List<String>): String? =
        versions.filter(::isSupported).maxWithOrNull(::compareVersions)

    fun isAtLeast(version: String, minimum: String): Boolean =
        version.isNotBlank() && compareVersions(version, minimum) >= 0

    private fun isSupported(version: String): Boolean {
        val parts = versionParts(version)
        return parts.firstOrNull() == 1 && parts.getOrElse(1) { 0 } >= 2
    }

    private fun versionParts(version: String) = version.split('.').map { it.toIntOrNull() ?: 0 }

    private fun compareVersions(left: String, right: String): Int {
        val leftParts = versionParts(left)
        val rightParts = versionParts(right)
        repeat(maxOf(leftParts.size, rightParts.size)) { index ->
            val comparison =
                leftParts.getOrElse(index) { 0 }.compareTo(rightParts.getOrElse(index) { 0 })
            if (comparison != 0) return comparison
        }
        return 0
    }
}

internal data class NotesPage(
    val notes: List<RemoteNote>,
    val etag: String? = null,
    val lastModifiedEpochSeconds: Long? = null,
    val cursor: String? = null,
    val pending: String? = null
)

internal fun collectPull(
    checkpoint: PullCheckpoint,
    loadPage: (cursor: String?) -> NotesPage
): PullResult {
    val notes = mutableListOf<RemoteNote>()
    val seenCursors = mutableSetOf<String>()
    var cursor: String? = null
    var etag = checkpoint.collectionEtag
    var modified = checkpoint.lastModifiedEpochSeconds

    do {
        val page = loadPage(cursor)
        notes += page.notes
        etag = page.etag ?: etag
        modified = page.lastModifiedEpochSeconds ?: modified

        val nextCursor = page.cursor?.takeUnless(String::isBlank)
        val pending = page.pending?.toLongOrNull()
        if (page.pending != null && pending == null) {
            throw BackendException.Protocol("Invalid X-Notes-Chunk-Pending header")
        }
        if (nextCursor == null && pending != null && pending > 0) {
            throw BackendException.Protocol("Chunked response is missing its continuation cursor")
        }
        if (nextCursor != null && pending != null && pending <= 0) {
            throw BackendException.Protocol("Chunked response has an inconsistent pending count")
        }
        if (nextCursor != null && !seenCursors.add(nextCursor)) {
            throw BackendException.Protocol("Chunked response repeated a continuation cursor")
        }
        cursor = nextCursor
    } while (cursor != null)

    return PullResult(notes, etag, modified)
}

internal fun pullFromApi(notesApi: NotesApi, checkpoint: PullCheckpoint): PullResult {
    var pageRequests = 0
    return try {
        collectPull(checkpoint) { cursor ->
            pageRequests++
            val response =
                if (cursor == null) {
                    notesApi.getNotes(
                        checkpoint.lastModifiedEpochSeconds,
                        checkpoint.collectionEtag,
                        NOTES_CHUNK_SIZE
                    ).execute()
                } else {
                    notesApi.getNotesChunk(
                        checkpoint.lastModifiedEpochSeconds,
                        checkpoint.collectionEtag,
                        NOTES_CHUNK_SIZE,
                        cursor
                    ).execute()
                }
            response.toNotesPage()
        }
    } catch (error: Throwable) {
        val cause = error.unwrap()
        if (cause is CancellationException) throw cause
        if (cause is NotesHttpException &&
            cause.statusCode == HttpURLConnection.HTTP_NOT_MODIFIED &&
            pageRequests == 1
        ) {
            PullResult(
                emptyList(),
                checkpoint.collectionEtag,
                checkpoint.lastModifiedEpochSeconds,
                true
            )
        } else {
            throw cause.toBackendException()
        }
    }
}

internal fun createWithApi(notesApi: NotesApi, note: Note): RemoteNote =
    notesApi.createNote(note.toWriteDto()).execute().toCanonicalRemoteNote()

internal fun getNoteFromApi(notesApi: NotesApi, remoteId: Long): RemoteNote =
    notesApi.getNote(remoteId).execute().toCanonicalRemoteNote()

internal fun updateWithApi(notesApi: NotesApi, note: Note): RemoteNote {
    val remoteId = note.remoteId
        ?: throw BackendException.Protocol("Cannot update a note without a remote id")
    val etag = note.remoteEtag
        ?: throw BackendException.Protocol("Cannot update a note without an etag")
    require(etag.none { it == '"' || it == '\r' || it == '\n' }) { "Invalid note etag" }
    val remote = notesApi.updateNote(remoteId, "\"$etag\"", note.toWriteDto())
        .execute()
        .toCanonicalRemoteNote()
    if (remote.id != remoteId) {
        throw BackendException.Protocol("Nextcloud update returned a different note id")
    }
    return remote
}

internal fun deleteWithApi(notesApi: NotesApi, remoteId: Long) {
    val response = notesApi.deleteNote(remoteId).execute()
    if (response.isSuccessful || response.code() == HttpURLConnection.HTTP_NOT_FOUND) return
    throw backendExceptionForHttpStatus(response.code(), NotesHttpException(response.code()))
}

internal fun loadSettingsFromApi(notesApi: NotesApi): NoteSettings =
    notesApi.getSettings().execute().requiredBody<NotesSettingsDto>("settings").toDomain()

internal fun updateSettingsWithApi(
    notesApi: NotesApi,
    notesPath: String?,
    fileSuffix: String?
): NoteSettings = notesApi.updateSettings(NotesSettingsWriteDto(notesPath, fileSuffix))
    .execute()
    .requiredBody<NotesSettingsDto>("settings")
    .toDomain()

internal fun loadVersionsFromApis(
    notesApi: NotesApi,
    archiveApi: QOwnNotesApi,
    note: Note
): List<RemoteNoteVersion> {
    val remoteId = note.remoteId
    if (remoteId == null) {
        throw BackendException.FeatureUnavailable("Versions are available after the note is synced")
    }
    val settings = notesApi.getSettings().execute().requiredBody("settings")
    verifyArchiveSupport(archiveApi, settings, requireVersions = true)
    val remotePath = notesApi.getNote(remoteId).execute().requiredBody("note").internalPath
        ?.validatedRemotePath()
        ?: throw BackendException.Protocol("Nextcloud note is missing its internal path")
    val response = archiveApi.getVersions(remotePath).execute()
        .requiredBody("note versions", missingArchiveIsUnavailable = true)
    if (response.errorMessages.isNotEmpty()) {
        throw BackendException.Protocol(response.errorMessages.joinToString("\n"))
    }
    return response.versions.map { version ->
        RemoteNoteVersion(
            timestamp = version.timestamp
                ?: throw BackendException.Protocol("QOwnNotesAPI version is missing its timestamp"),
            displayTimestamp = version.humanReadableTimestamp
                ?.takeIf(String::isNotBlank)
                ?: version.timestamp.toString(),
            content = version.data
                ?: throw BackendException.Protocol("QOwnNotesAPI version is missing its content")
        )
    }
}

internal fun loadTrashedNotesFromApis(
    notesApi: NotesApi,
    archiveApi: QOwnNotesApi,
    categories: Set<String>
): List<TrashedNote> {
    val settings = notesApi.getSettings().execute().requiredBody("settings")
    verifyArchiveSupport(archiveApi, settings, requireVersions = false)
    val directories = (categories + "").map { settings.remoteDirectory(it) }.distinct()
    return directories.flatMap { directory ->
        archiveApi.getTrashedNotes(
            directory,
            (NOTES_FILE_EXTENSIONS + settings.validatedSuffix().removePrefix("."))
                .distinct()
        ).execute()
            .requiredBody("trashed notes", missingArchiveIsUnavailable = true)
            .notes.map { note -> note.toDomain(directory) }
    }.distinctBy { it.fileName to it.timestamp }.sortedByDescending(TrashedNote::timestamp)
}

internal fun restoreTrashedNoteWithApi(archiveApi: QOwnNotesApi, note: TrashedNote) {
    val result = archiveApi.restoreTrashedNote(note.remotePath, note.timestamp).execute()
        .requiredBody<RestoreTrashedNoteDto>("trash restore", missingArchiveIsUnavailable = true)
    if (!result.result) {
        throw BackendException.Protocol(
            "Nextcloud did not restore the trashed note"
        )
    }
}

private fun verifyArchiveSupport(
    archiveApi: QOwnNotesApi,
    settings: NotesSettingsDto,
    requireVersions: Boolean
) {
    val info = archiveApi.getAppInfo(settings.remoteDirectory("")).execute()
        .requiredBody<QOwnNotesAppInfoDto>(
            "QOwnNotesAPI app info",
            missingArchiveIsUnavailable = true
        )
    if (!NextcloudProtocol.isAtLeast(info.appVersion.orEmpty(), MIN_QOWNNOTES_API_VERSION)) {
        throw BackendException.FeatureUnavailable(
            "QOwnNotesAPI $MIN_QOWNNOTES_API_VERSION or newer is required"
        )
    }
    if (!info.notesPathExists) {
        throw BackendException.FeatureUnavailable(
            "The configured Nextcloud notes folder was not found"
        )
    }
    if (requireVersions && (!info.versioning || !info.versionsApp)) {
        throw BackendException.FeatureUnavailable(
            "Enable the Nextcloud Versions app to access note versions"
        )
    }
    if (!requireVersions && !info.trashApp) {
        throw BackendException.FeatureUnavailable(
            "Enable the Nextcloud Deleted files app to access trashed notes"
        )
    }
}

private fun NotesSettingsDto.remoteDirectory(category: String): String =
    "/" + listOf(notesPath, category).flatMap { path ->
        path.trim('/').split('/').filter(String::isNotEmpty).map {
            safePathPart(it, "notes path")
        }
    }.joinToString("/")

private fun NotesSettingsDto.validatedSuffix(): String {
    val suffix = fileSuffix
    if (suffix.isBlank() || !suffix.startsWith('.') || '/' in suffix || '\\' in suffix) {
        throw BackendException.Protocol("Nextcloud returned an invalid note file suffix")
    }
    return suffix
}

private fun NotesSettingsDto.toDomain(): NoteSettings =
    NoteSettings(notesPath = notesPath, fileSuffix = validatedSuffix())

private fun safePathPart(value: String, description: String): String {
    if (value.isBlank() || value == "." || value == ".." || '/' in value || '\\' in value) {
        throw BackendException.Protocol("Nextcloud returned an invalid $description")
    }
    return value
}

private fun String.validatedRemotePath(): String {
    if (!startsWith('/') || endsWith('/')) {
        throw BackendException.Protocol("Nextcloud returned an invalid note path")
    }
    split('/').drop(1).forEach { safePathPart(it, "note path") }
    return this
}

private fun TrashedNoteDto.toDomain(directory: String): TrashedNote {
    val name = noteName?.takeIf(String::isNotBlank)
        ?: throw BackendException.Protocol("QOwnNotesAPI trashed note is missing its name")
    val remoteFileName = fileName?.let { safePathPart(it, "trashed note file name") }
        ?: throw BackendException.Protocol("QOwnNotesAPI trashed note is missing its file name")
    val deletedAt = timestamp
        ?: throw BackendException.Protocol("QOwnNotesAPI trashed note is missing its timestamp")
    return TrashedNote(
        name = name,
        fileName = remoteFileName,
        timestamp = deletedAt,
        displayTimestamp = dateString?.takeIf(String::isNotBlank) ?: deletedAt.toString(),
        content = data
            ?: throw BackendException.Protocol("QOwnNotesAPI trashed note is missing its content"),
        remotePath = "$directory/$remoteFileName"
    )
}

private fun <T> Response<T>.requiredBody(
    description: String,
    missingArchiveIsUnavailable: Boolean = false
): T {
    if (!isSuccessful) {
        if (missingArchiveIsUnavailable && code() == HttpURLConnection.HTTP_NOT_FOUND) {
            throw BackendException.FeatureUnavailable(
                "Install and enable the QOwnNotesAPI app on Nextcloud"
            )
        }
        throw backendExceptionForHttpStatus(code(), NotesHttpException(code()))
    }
    return body() ?: throw BackendException.Protocol("Nextcloud returned empty $description")
}

private fun Note.toWriteDto() =
    NoteWriteDto(title, content, category, modifiedAtEpochSeconds, favorite)

private fun Response<RemoteNoteDto>.toCanonicalRemoteNote(): RemoteNote {
    if (!isSuccessful) {
        throw when (code()) {
            HttpURLConnection.HTTP_PRECON_FAILED -> BackendException.Conflict()
            HttpURLConnection.HTTP_NOT_FOUND -> BackendException.RemoteMissing()
            HTTP_INSUFFICIENT_STORAGE -> BackendException.InsufficientStorage()
            else -> backendExceptionForHttpStatus(code(), NotesHttpException(code()))
        }
    }
    return (body() ?: throw BackendException.Protocol("Nextcloud returned an empty response"))
        .toCanonicalRemote()
}

private fun Response<List<RemoteNoteDto>>.toNotesPage(): NotesPage {
    if (!isSuccessful) throw NotesHttpException(code())
    val notes = body() ?: throw BackendException.Protocol("Nextcloud returned an empty response")
    return NotesPage(
        notes = notes.map(RemoteNoteDto::toDomain),
        etag = headers()["ETag"],
        lastModifiedEpochSeconds = headers()["Last-Modified"]?.toEpochSeconds(),
        cursor = headers()["X-Notes-Chunk-Cursor"],
        pending = headers()["X-Notes-Chunk-Pending"]
    )
}

private fun String.toEpochSeconds(): Long = try {
    ZonedDateTime.parse(this, DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond()
} catch (error: RuntimeException) {
    throw BackendException.Protocol("Invalid Last-Modified header", error)
}

private tailrec fun Throwable.unwrap(): Throwable =
    if (this::class == RuntimeException::class && cause != null) {
        cause!!.unwrap()
    } else {
        this
    }

private fun Throwable.asBackendException(): BackendException {
    val cause = unwrap()
    if (cause is CancellationException) throw cause
    return cause.toBackendException()
}

internal fun Throwable.toBackendException(): BackendException = when (this) {
    is BackendException -> this
    is NotesHttpException -> backendExceptionForHttpStatus(statusCode, this)
    is NextcloudHttpRequestFailedException -> backendExceptionForHttpStatus(statusCode, this)
    is TokenMismatchException -> BackendException.Authentication(this)
    is NextcloudFilesAppAccountPermissionNotGrantedException ->
        BackendException.AuthorizationRequired(this)
    is NextcloudFilesAppAccountNotFoundException -> BackendException.AccountRemoved(this)
    is NextcloudApiNotRespondingException -> BackendException.FilesAppUnavailable(this)
    is NextcloudNetworkException -> BackendException.Retryable(this)
    is JsonParseException -> BackendException.Protocol("Nextcloud returned malformed JSON", this)
    is MalformedJsonException -> BackendException.Protocol(
        "Nextcloud returned malformed JSON",
        this
    )
    is IOException -> BackendException.Retryable(this)
    else -> BackendException.Protocol(message ?: "Nextcloud request failed", this)
}

internal fun backendExceptionForHttpStatus(statusCode: Int, cause: Throwable): BackendException =
    when (statusCode) {
        HttpURLConnection.HTTP_UNAUTHORIZED -> BackendException.Authentication(cause)
        HttpURLConnection.HTTP_FORBIDDEN -> BackendException.Permission(cause)
        HTTP_INSUFFICIENT_STORAGE -> BackendException.InsufficientStorage(cause)
        SSO_TRANSPORT_ERROR -> BackendException.FilesAppUnavailable(cause)
        HTTP_LOCKED, HTTP_TOO_MANY_REQUESTS,
        HttpURLConnection.HTTP_CLIENT_TIMEOUT,
        HttpURLConnection.HTTP_UNAVAILABLE, in 500..506, in 508..599 ->
            BackendException.Retryable(cause)
        else -> BackendException.Protocol("Nextcloud returned HTTP $statusCode", cause)
    }

private class NotesHttpException(val statusCode: Int) :
    Exception("Nextcloud returned HTTP $statusCode")

private const val NOTES_CHUNK_SIZE = 200
private const val SSO_TRANSPORT_ERROR = 900
private const val HTTP_LOCKED = 423
internal const val HTTP_METHOD_NOT_ALLOWED = 405
private const val HTTP_TOO_MANY_REQUESTS = 429
private const val HTTP_INSUFFICIENT_STORAGE = 507
private const val MIN_QOWNNOTES_API_VERSION = "0.4.4"
private val NOTES_FILE_EXTENSIONS = listOf("md", "txt", "org", "markdown", "note")
private val STANDARD_FILE_SUFFIXES = setOf(".md", ".txt")

internal interface CapabilitiesApi {
    @GET("capabilities?format=json")
    fun getCapabilities(): Observable<ParsedResponse<OcsResponse>>
}

internal data class DiscoveredNotesApi(val version: String, val basePath: String? = null)

internal fun validateCapabilities(observable: Observable<ParsedResponse<OcsResponse>>): String =
    resolveCapabilities(observable).version

internal fun resolveCapabilities(
    observable: Observable<ParsedResponse<OcsResponse>>
): DiscoveredNotesApi {
    val response = observable.blockingSingle().response
        ?: throw BackendException.Protocol("Nextcloud returned an empty capabilities response")
    val capabilities = response.ocs?.data?.capabilities
        ?: throw BackendException.Protocol("Nextcloud returned a malformed capabilities response")
    val qownnotes = capabilities.get("qownnotes")?.takeIf { it.isJsonObject }?.asJsonObject
    if (qownnotes != null) {
        val versions = NextcloudProtocol.parseVersions(qownnotes.get("notes_api_version"))
        val version = NextcloudProtocol.selectSupportedVersion(versions)
        if (version != null) {
            val base = qownnotes.get("api_base")?.takeIf { it.isJsonPrimitive }?.asString
            if (base == null ||
                !Regex("^/(?:index\\.php/)?apps/qownnotes/api/v1/$").matches(base)
            ) {
                throw BackendException.Protocol("Nextcloud returned an unsafe QOwnNotes API base")
            }
            return DiscoveredNotesApi(version, base)
        }
        if (!capabilities.has("notes")) throw BackendException.UnsupportedApi(versions)
    }
    val notesElement = capabilities.get("notes") ?: throw BackendException.NotesAppMissing()
    if (!notesElement.isJsonObject) {
        throw BackendException.Protocol("Nextcloud returned a malformed Notes capability")
    }
    val notes = notesElement.asJsonObject
    val versions = NextcloudProtocol.parseVersions(notes.get("api_version"))
    return DiscoveredNotesApi(
        NextcloudProtocol.selectSupportedVersion(versions)
            ?: throw BackendException.UnsupportedApi(versions)
    )
}

internal interface NotesApi {
    @GET("settings")
    fun getSettings(): Call<NotesSettingsDto>

    @PUT("settings")
    fun updateSettings(@Body request: NotesSettingsWriteDto): Call<NotesSettingsDto>

    @GET("notes/{id}")
    fun getNote(@Path("id") id: Long): Call<RemoteNoteDto>

    @POST("notes")
    fun createNote(@Body request: NoteWriteDto): Call<RemoteNoteDto>

    @PUT("notes/{id}")
    fun updateNote(
        @Path("id") id: Long,
        @Header("If-Match") ifMatch: String,
        @Body request: NoteWriteDto
    ): Call<RemoteNoteDto>

    @DELETE("notes/{id}")
    fun deleteNote(@Path("id") id: Long): Call<EmptyResponse>

    @GET("notes")
    fun getNotes(
        @Query("pruneBefore") pruneBefore: Long,
        @Header("If-None-Match") etag: String?,
        @Query("chunkSize") chunkSize: Int
    ): Call<List<RemoteNoteDto>>

    @GET("notes")
    fun getNotesChunk(
        @Query("pruneBefore") pruneBefore: Long,
        @Header("If-None-Match") etag: String?,
        @Query("chunkSize") chunkSize: Int,
        @Query("chunkCursor") chunkCursor: String
    ): Call<List<RemoteNoteDto>>
}

internal fun interface MediaRequestClient {
    /** Returns an HTTP error status, or null after a successful request. */
    fun execute(request: NextcloudRequest): Int?

    /** Confirm an uncertain previous PUT without overwriting a different server file. */
    fun matches(url: String, content: ByteArray): Boolean = false
}

private class NextcloudMediaRequestClient(private val api: NextcloudAPI) : MediaRequestClient {
    override fun matches(url: String, content: ByteArray): Boolean {
        val request = NextcloudRequest.Builder().setMethod("GET").setUrl(url).build()
        return api.performNetworkRequestV2(request).body?.use {
            it.readBounded(content.size + 1, "The existing image is larger than the captured photo")
                .contentEquals(content)
        } ?: false
    }

    override fun execute(request: NextcloudRequest): Int? = try {
        api.performNetworkRequestV2(request).body.use { }
        null
    } catch (error: NextcloudHttpRequestFailedException) {
        error.statusCode
    }
}

internal fun uploadImageWithClient(
    client: MediaRequestClient,
    endpoint: String,
    fileName: String,
    mimeType: String,
    content: ByteArray
): String {
    require(fileName.isNotBlank() && '/' !in fileName && '\\' !in fileName)
    val mediaEndpoint = "${endpoint.trimEnd('/')}/${noteMediaFolder(mimeType)}"
    val directoryStatus = client.execute(
        NextcloudRequest.Builder()
            .setMethod("MKCOL")
            .setUrl(mediaEndpoint)
            .build()
    )
    if (directoryStatus != null && directoryStatus != HTTP_METHOD_NOT_ALLOWED) {
        throw backendExceptionForHttpStatus(
            directoryStatus,
            NotesHttpException(directoryStatus)
        )
    }
    val uploadStatus = client.execute(
        NextcloudRequest.Builder()
            .setMethod("PUT")
            .setUrl("$mediaEndpoint/$fileName")
            .setHeader(
                mapOf(
                    "Content-Type" to listOf(mimeType),
                    "If-None-Match" to listOf("*")
                )
            )
            .setRequestBodyAsStream(content.inputStream())
            .build()
    )
    if (uploadStatus == 412 && client.matches("$mediaEndpoint/$fileName", content)) {
        return fileName
    }
    if (uploadStatus != null) {
        throw backendExceptionForHttpStatus(uploadStatus, NotesHttpException(uploadStatus))
    }
    return fileName
}

internal class WebDavResponse(val etag: String?, val body: ByteArray?)

/** Thrown by a [WebDavRequestClient] for any non-success HTTP status. */
internal class WebDavStatusException(val statusCode: Int) :
    Exception("Nextcloud returned HTTP $statusCode")

internal fun interface WebDavRequestClient {
    /**
     * Returns the response of a successful request or throws [WebDavStatusException]. The body is
     * read up to [maxBodyBytes] and discarded when that is zero.
     */
    fun execute(request: NextcloudRequest, maxBodyBytes: Int): WebDavResponse
}

private class NextcloudWebDavRequestClient(private val api: NextcloudAPI) : WebDavRequestClient {
    override fun execute(request: NextcloudRequest, maxBodyBytes: Int): WebDavResponse = try {
        val response = api.performNetworkRequestV2(request)
        val etag = response.plainHeaders.orEmpty()
            .firstOrNull { it.name.equals("ETag", ignoreCase = true) }?.value
            ?: response.plainHeaders.orEmpty()
                .firstOrNull { it.name.equals("OC-ETag", ignoreCase = true) }?.value
        val body = response.body?.use { stream ->
            if (maxBodyBytes > 0) stream.readBounded(maxBodyBytes) else null
        }
        WebDavResponse(etag, body)
    } catch (error: NextcloudHttpRequestFailedException) {
        throw WebDavStatusException(error.statusCode)
    }
}

private fun java.io.InputStream.readBounded(
    maxBytes: Int,
    overflowMessage: String = "notes.sqlite is larger than supported"
): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        output.write(buffer, 0, read)
        if (output.size() > maxBytes) {
            throw BackendException.Protocol(overflowMessage)
        }
    }
    return output.toByteArray()
}

internal const val TAG_FILE_NAME = "notes.sqlite"
internal const val MAX_TAG_FILE_BYTES = 32 * 1024 * 1024

internal fun downloadTagFileWithClient(
    client: WebDavRequestClient,
    endpoint: String,
    etag: String?
): NoteTagFileDownload {
    val headers = etag?.let { mapOf("If-None-Match" to listOf(it.validatedEtag())) }.orEmpty()
    val response = try {
        client.execute(
            NextcloudRequest.Builder()
                .setMethod("GET")
                .setUrl("${endpoint.trimEnd('/')}/$TAG_FILE_NAME")
                .setHeader(headers)
                .build(),
            MAX_TAG_FILE_BYTES
        )
    } catch (error: WebDavStatusException) {
        return when (error.statusCode) {
            HttpURLConnection.HTTP_NOT_MODIFIED ->
                if (etag != null) {
                    NoteTagFileDownload.NotModified
                } else {
                    throw BackendException.Protocol("Unexpected HTTP 304 for notes.sqlite")
                }
            HttpURLConnection.HTTP_NOT_FOUND -> NoteTagFileDownload.Missing
            else -> throw backendExceptionForHttpStatus(error.statusCode, error)
        }
    }
    val body = response.body ?: throw BackendException.Protocol("notes.sqlite download was empty")
    return NoteTagFileDownload.Downloaded(body, response.etag?.takeIf(String::isNotBlank))
}

internal fun uploadTagFileWithClient(
    client: WebDavRequestClient,
    endpoint: String,
    content: ByteArray,
    etag: String
): String? {
    val response = try {
        client.execute(
            NextcloudRequest.Builder()
                .setMethod("PUT")
                .setUrl("${endpoint.trimEnd('/')}/$TAG_FILE_NAME")
                .setHeader(
                    mapOf(
                        "Content-Type" to listOf("application/vnd.sqlite3"),
                        "If-Match" to listOf(etag.validatedEtag())
                    )
                )
                .setRequestBodyAsStream(content.inputStream())
                .build(),
            0
        )
    } catch (error: WebDavStatusException) {
        throw when (error.statusCode) {
            HttpURLConnection.HTTP_PRECON_FAILED -> BackendException.Conflict(error)
            HttpURLConnection.HTTP_NOT_FOUND -> BackendException.RemoteMissing(error)
            else -> backendExceptionForHttpStatus(error.statusCode, error)
        }
    }
    return response.etag?.takeIf(String::isNotBlank)
}

private fun String.validatedEtag(): String {
    if (isBlank() || any { it == '\r' || it == '\n' }) {
        throw BackendException.Protocol("Invalid notes.sqlite ETag")
    }
    return this
}

internal interface QOwnNotesApi {
    @GET("note/app_info?format=json")
    fun getAppInfo(@Query("notes_path") notesPath: String): Call<QOwnNotesAppInfoDto>

    @GET("note/versions?format=json")
    fun getVersions(@Query("file_name") fileName: String): Call<NoteVersionsDto>

    @GET("note/trashed?format=json")
    fun getTrashedNotes(
        @Query("dir") directory: String,
        @Query("extensions[]") extensions: List<String>
    ): Call<TrashedNotesDto>

    @GET("note/restore_trashed?format=json")
    fun restoreTrashedNote(
        @Query("file_name") fileName: String,
        @Query("timestamp") timestamp: Long
    ): Call<RestoreTrashedNoteDto>
}

internal data class NotesSettingsDto(val notesPath: String, val fileSuffix: String)

internal data class NotesSettingsWriteDto(
    val notesPath: String? = null,
    val fileSuffix: String? = null
)

internal data class QOwnNotesAppInfoDto(
    @SerializedName("versions_app") val versionsApp: Boolean = false,
    @SerializedName("trash_app") val trashApp: Boolean = false,
    val versioning: Boolean = false,
    @SerializedName("app_version") val appVersion: String? = null,
    @SerializedName("notes_path_exists") val notesPathExists: Boolean = false
)

internal data class NoteVersionsDto(
    val versions: List<NoteVersionDto> = emptyList(),
    @SerializedName("error_messages") val errorMessages: List<String> = emptyList()
)

internal data class NoteVersionDto(
    val timestamp: Long? = null,
    val humanReadableTimestamp: String? = null,
    val data: String? = null
)

internal data class TrashedNotesDto(val notes: List<TrashedNoteDto> = emptyList())

internal data class TrashedNoteDto(
    val noteName: String? = null,
    val fileName: String? = null,
    val timestamp: Long? = null,
    val dateString: String? = null,
    val data: String? = null
)

internal data class RestoreTrashedNoteDto(val result: Boolean = false)

internal data class NoteWriteDto(
    val title: String,
    val content: String,
    val category: String,
    val modified: Long,
    val favorite: Boolean
)

internal data class OcsResponse(val ocs: OcsEnvelope?)

internal data class OcsEnvelope(val data: CapabilitiesData?)

internal data class CapabilitiesData(val capabilities: com.google.gson.JsonObject?)

internal data class RemoteNoteDto(
    val id: Long?,
    val etag: String? = null,
    val readonly: Boolean = false,
    val content: String? = null,
    val title: String? = null,
    val category: String? = null,
    val modified: Long? = null,
    val favorite: Boolean = false,
    val internalPath: String? = null
) {
    fun toDomain() = RemoteNote(
        id = id ?: throw BackendException.Protocol("Nextcloud note is missing its id"),
        etag = etag,
        title = title,
        content = content,
        category = category,
        modifiedAtEpochSeconds = modified,
        readOnly = readonly,
        favorite = favorite
    )

    fun toCanonicalRemote() = RemoteNote(
        id = id ?: throw BackendException.Protocol("Nextcloud note is missing its id"),
        etag = etag ?: throw BackendException.Protocol("Nextcloud note is missing its etag"),
        title = title ?: throw BackendException.Protocol("Nextcloud note is missing its title"),
        content = content
            ?: throw BackendException.Protocol("Nextcloud note is missing its content"),
        category = category
            ?: throw BackendException.Protocol("Nextcloud note is missing its category"),
        modifiedAtEpochSeconds = modified
            ?: throw BackendException.Protocol("Nextcloud note is missing its modified timestamp"),
        readOnly = readonly,
        favorite = favorite
    )
}

private fun ParsedResponse<*>.header(name: String): String? =
    headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
