package org.qownnotes.mobile

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.room.Room
import com.google.gson.GsonBuilder
import com.nextcloud.android.sso.AccountImporter
import com.nextcloud.android.sso.aidl.NextcloudRequest
import com.nextcloud.android.sso.api.NextcloudAPI
import com.nextcloud.android.sso.model.SingleSignOnAccount
import java.io.ByteArrayInputStream
import java.time.Clock
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.qownnotes.mobile.backend.localfolder.DirectoryNoteFolderFiles
import org.qownnotes.mobile.backend.localfolder.DocumentTreeNoteFolderFiles
import org.qownnotes.mobile.backend.localfolder.LocalFolderBackend
import org.qownnotes.mobile.backend.localfolder.NoteFolderFiles
import org.qownnotes.mobile.backend.nextcloud.NextcloudBackend
import org.qownnotes.mobile.core.Account
import org.qownnotes.mobile.core.BackendCapabilities
import org.qownnotes.mobile.core.BackendException
import org.qownnotes.mobile.core.DeckBoard
import org.qownnotes.mobile.core.DeckCardDetails
import org.qownnotes.mobile.core.DeckCardDoneResult
import org.qownnotes.mobile.core.DeckCardDraft
import org.qownnotes.mobile.core.DeckCardLink
import org.qownnotes.mobile.core.DeckStackTarget
import org.qownnotes.mobile.core.ImageOrigin
import org.qownnotes.mobile.core.ImageShrinking
import org.qownnotes.mobile.core.LOCAL_FOLDER_ACCOUNT_ID_PREFIX
import org.qownnotes.mobile.core.NextcloudDeck
import org.qownnotes.mobile.core.Note
import org.qownnotes.mobile.core.NoteArchiveBackend
import org.qownnotes.mobile.core.NoteBackend
import org.qownnotes.mobile.core.NoteCategories
import org.qownnotes.mobile.core.NoteConflict
import org.qownnotes.mobile.core.NoteDeckBackend
import org.qownnotes.mobile.core.NoteFactory
import org.qownnotes.mobile.core.NoteFolder
import org.qownnotes.mobile.core.NoteFolderBackend
import org.qownnotes.mobile.core.NoteFolderChanges
import org.qownnotes.mobile.core.NoteFolderDiscovery
import org.qownnotes.mobile.core.NoteFolderDiscoveryBackend
import org.qownnotes.mobile.core.NoteFolders
import org.qownnotes.mobile.core.NoteListItem
import org.qownnotes.mobile.core.NoteMediaBackend
import org.qownnotes.mobile.core.NoteNames
import org.qownnotes.mobile.core.NoteSettings
import org.qownnotes.mobile.core.NoteSettingsBackend
import org.qownnotes.mobile.core.NoteShare
import org.qownnotes.mobile.core.NoteShareBackend
import org.qownnotes.mobile.core.NoteShareChange
import org.qownnotes.mobile.core.NoteShareStatus
import org.qownnotes.mobile.core.NoteTagFileBackend
import org.qownnotes.mobile.core.NoteTagState
import org.qownnotes.mobile.core.NoteTags
import org.qownnotes.mobile.core.NoteWhitespace
import org.qownnotes.mobile.core.PullCheckpoint
import org.qownnotes.mobile.core.QOwnNotesNamingPolicy
import org.qownnotes.mobile.core.RemoteFolderListing
import org.qownnotes.mobile.core.RemoteNoteVersion
import org.qownnotes.mobile.core.SharedText
import org.qownnotes.mobile.core.SyncDiagnostic
import org.qownnotes.mobile.core.SyncDiagnosticSource
import org.qownnotes.mobile.core.SyncOutcome
import org.qownnotes.mobile.core.SyncState
import org.qownnotes.mobile.core.TrashedNote
import org.qownnotes.mobile.core.appendSharedAttachment
import org.qownnotes.mobile.core.attachmentApiPath
import org.qownnotes.mobile.core.cleanBookmarkName
import org.qownnotes.mobile.core.inlineMarkdownImages
import org.qownnotes.mobile.core.insertMarkdownImageAfter
import org.qownnotes.mobile.core.isLocalFolder
import org.qownnotes.mobile.core.isLocalFolderAccountId
import org.qownnotes.mobile.core.isShrinkableImagePath
import org.qownnotes.mobile.core.mediaImagePath
import org.qownnotes.mobile.core.mergeNoteConflict
import org.qownnotes.mobile.core.noteMediaPath
import org.qownnotes.mobile.core.parseBookmarksSource
import org.qownnotes.mobile.core.parseRelativeAttachmentLink
import org.qownnotes.mobile.core.replaceMarkdownImage
import org.qownnotes.mobile.core.sharedAttachmentFileName
import org.qownnotes.mobile.core.uniqueMediaImageFileName
import org.qownnotes.mobile.core.withDiscoveredApi
import org.qownnotes.mobile.data.MIGRATION_10_11
import org.qownnotes.mobile.data.MIGRATION_1_2
import org.qownnotes.mobile.data.MIGRATION_2_3
import org.qownnotes.mobile.data.MIGRATION_3_4
import org.qownnotes.mobile.data.MIGRATION_4_5
import org.qownnotes.mobile.data.MIGRATION_5_6
import org.qownnotes.mobile.data.MIGRATION_6_7
import org.qownnotes.mobile.data.MIGRATION_7_8
import org.qownnotes.mobile.data.MIGRATION_8_9
import org.qownnotes.mobile.data.MIGRATION_9_10
import org.qownnotes.mobile.data.PendingCaptureStore
import org.qownnotes.mobile.data.PendingSharedAttachments
import org.qownnotes.mobile.data.QOwnNotesDatabase
import org.qownnotes.mobile.data.RoomAccountRepository
import org.qownnotes.mobile.data.RoomNoteRepository
import org.qownnotes.mobile.data.RoomNoteTagRepository
import org.qownnotes.mobile.data.RoomPullStore
import org.qownnotes.mobile.data.RoomPushStore
import org.qownnotes.mobile.data.RoomSyncDiagnosticRepository
import org.qownnotes.mobile.data.SharedAttachmentTooLargeException
import org.qownnotes.mobile.markdown.MarkdownRenderer
import org.qownnotes.mobile.markdown.NextcloudAttachmentHttpClient

open class QOwnNotesApplication : Application() {
    open fun createComponent() = ApplicationComponent(this)

    open fun createAccountImportGateway(): AccountImportGateway = NextcloudAccountImportGateway()

    val component by lazy(::createComponent)
    val accountImportGateway by lazy(::createAccountImportGateway)
}

/** The note folder of a newly added account, with the other folders that already hold notes. */
data class NoteFolderReview(
    val accountId: String,
    val settings: NoteSettings,
    val discovery: NoteFolderDiscovery
)

sealed interface SyncUiState {
    data object Idle : SyncUiState

    data object Refreshing : SyncUiState

    data class Failed(val message: String, val diagnostic: String? = null) : SyncUiState

    data class AuthenticationRequired(val message: String) : SyncUiState

    data class AccountRemoved(val message: String) : SyncUiState
}

sealed interface FolderRenameResult {
    data class Renamed(val path: String) : FolderRenameResult

    /** A folder with the new name already exists next to the renamed one. */
    data object AlreadyExists : FolderRenameResult

    /** [notes] notes cannot be moved, such as unresolved conflicts or read-only notes. */
    data class Blocked(val notes: Int) : FolderRenameResult

    data object Invalid : FolderRenameResult
}

/** Where an account keeps its bookmarks. */
sealed interface BookmarksNote {
    /** The configured path cannot name a note. */
    data object InvalidPath : BookmarksNote

    /** The note at [path], or null while it does not exist yet. */
    data class Resolved(val path: String, val note: Note?) : BookmarksNote
}

sealed interface BookmarkAddResult {
    data class Added(val localId: String, val createdNote: Boolean) : BookmarkAddResult

    /** The URL was already bookmarked, and its entry was updated. */
    data class Updated(val localId: String) : BookmarkAddResult

    data object InvalidPath : BookmarkAddResult

    /** The bookmark's fields cannot be written as a bookmark line. */
    data object Invalid : BookmarkAddResult

    /** The bookmarks note is read-only, encrypted, in conflict, or waiting to be deleted. */
    data object NotEditable : BookmarkAddResult

    /** The bookmarks note has unsaved changes in an open editor. */
    data object BeingEdited : BookmarkAddResult

    data object Failed : BookmarkAddResult
}

private val BOOKMARK_WRITABLE_STATES = setOf(
    SyncState.SYNCHRONIZED,
    SyncState.LOCALLY_CREATED,
    SyncState.LOCALLY_MODIFIED
)

/** The paths of this folder and of every folder below it. */
private fun NoteFolder.subtreePaths(): List<String> = listOf(path) + children.flatMap {
    it.subtreePaths()
}

@OptIn(ExperimentalCoroutinesApi::class)
class ApplicationComponent(
    private val application: Application,
    database: QOwnNotesDatabase =
        Room.databaseBuilder(application, QOwnNotesDatabase::class.java, "qownnotes.db")
            .addMigrations(
                MIGRATION_1_2,
                MIGRATION_2_3,
                MIGRATION_3_4,
                MIGRATION_4_5,
                MIGRATION_5_6,
                MIGRATION_6_7,
                MIGRATION_7_8,
                MIGRATION_8_9,
                MIGRATION_9_10,
                MIGRATION_10_11
            )
            .addCallback(QOwnNotesDatabase.CALLBACK)
            .build(),
    private val backend: NoteBackend = NextcloudBackend(application),
    private val archiveBackend: NoteArchiveBackend? = backend as? NoteArchiveBackend,
    private val mediaBackend: NoteMediaBackend? = backend as? NoteMediaBackend,
    private val noteSettingsBackend: NoteSettingsBackend? = backend as? NoteSettingsBackend,
    private val noteFolderDiscoveryBackend: NoteFolderDiscoveryBackend? =
        backend as? NoteFolderDiscoveryBackend,
    private val tagFileBackend: NoteTagFileBackend? = backend as? NoteTagFileBackend,
    private val deckBackend: NoteDeckBackend? = backend as? NoteDeckBackend,
    private val shareBackend: NoteShareBackend? = backend as? NoteShareBackend,
    private val folderBackend: NoteFolderBackend? = backend as? NoteFolderBackend,
    private val localFolderBackend: LocalFolderBackend = LocalFolderBackend(
        java.io.File(application.filesDir, "local-folders"),
        { account -> localFolderFiles(application, account) }
    ),
    val settings: AppSettings = AppSettings(application),
    private val syncScheduler: SyncScheduler = WorkManagerSyncScheduler(application),
    internal val draftCheckpointIntervalMillis: Long = 5_000,
    avatarFetcher: suspend (Account) -> ByteArray? = fetch@{ account ->
        if (account.isLocalFolder) return@fetch null
        fetchAttachment(
            "/index.php/avatar/${android.net.Uri.encode(account.userId)}/128",
            account.ssoAccountName,
            application
        )?.use { it.readBytes() }
    },
    private val pageTitleFetcher: suspend (String) -> String? = { PageTitleFetcher.fetch(it) }
) {
    private val attachmentHttpClient = NextcloudAttachmentHttpClient { url, accountName ->
        if (accountName.startsWith(LOCAL_ATTACHMENT_ACCOUNT_PREFIX)) {
            readLocalAttachment(url, accountName.removePrefix(LOCAL_ATTACHMENT_ACCOUNT_PREFIX))
        } else {
            fetchAttachment(url, accountName, application)
        }
    }
    val noteRepository = RoomNoteRepository(database.noteDao())
    val accountRepository = RoomAccountRepository(database.accountDao())
    val markdownRenderer = MarkdownRenderer(
        application,
        attachmentHttpClient
    )
    private val attachmentOpener = AttachmentOpener(application, attachmentHttpClient::fetch)
    internal val deckCardOpener = DeckCardOpener(application)

    // Accounts whose Deck support was checked in this application run.
    private val deckChecks = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val pullStore = RoomPullStore(database)
    private val pushStore = RoomPushStore(database)
    private val pendingCaptures = PendingCaptureStore(
        java.io.File(application.filesDir, "pending-captures")
    )
    private val pendingSharedFiles = PendingSharedAttachments(
        java.io.File(application.filesDir, "pending-shared-files")
    )
    private val sharedFileMutexes = ConcurrentHashMap<String, Mutex>()
    private val noteTagRepository = RoomNoteTagRepository(database)
    private val tagSynchronizer = tagFileBackend?.let {
        NoteTagSynchronizer(noteTagRepository, it, java.io.File(application.filesDir, "note-tags"))
    }
    private val localTagSynchronizer = NoteTagSynchronizer(
        noteTagRepository,
        localFolderBackend,
        java.io.File(application.filesDir, "note-tags"),
        missingMessage = application.getString(R.string.local_folder_tags_missing)
    )

    /**
     * Sends each account's requests to the backend that holds its notes, so synchronization treats
     * Nextcloud accounts and local folders alike.
     */
    private val accountBackend = object : NoteBackend {
        override val capabilities: BackendCapabilities
            get() = backend.capabilities

        override suspend fun validateAccount(account: Account) =
            backendFor(account).validateAccount(account)

        override suspend fun discoverAccount(account: Account) =
            backendFor(account).discoverAccount(account)

        override suspend fun pull(account: Account, checkpoint: PullCheckpoint) =
            backendFor(account).pull(account, checkpoint)

        override suspend fun get(account: Account, remoteId: Long) =
            backendFor(account).get(account, remoteId)

        override suspend fun create(account: Account, note: Note) =
            backendFor(account).create(account, note)

        override suspend fun update(account: Account, note: Note) =
            backendFor(account).update(account, note)

        override suspend fun delete(account: Account, remoteId: Long) =
            backendFor(account).delete(account, remoteId)
    }
    private val syncDiagnosticRepository =
        RoomSyncDiagnosticRepository(database.syncDiagnosticDao())
    private val clock = Clock.systemDefaultZone()
    private val noteFactory =
        NoteFactory(QOwnNotesNamingPolicy(application.getString(R.string.note_label), clock), clock)
    private val mutableSyncStates = MutableStateFlow<Map<String, SyncUiState>>(emptyMap())
    val syncStates: StateFlow<Map<String, SyncUiState>> = mutableSyncStates.asStateFlow()
    private val mutableNoteSyncDiagnostics = MutableStateFlow<Map<String, String>>(emptyMap())
    val noteSyncDiagnostics: StateFlow<Map<String, String>> =
        mutableNoteSyncDiagnostics.asStateFlow()
    private val mutableImportState = MutableStateFlow<SyncUiState>(SyncUiState.Idle)
    val importState: StateFlow<SyncUiState> = mutableImportState.asStateFlow()
    private val mutableNoteFolderReview = MutableStateFlow<NoteFolderReview?>(null)

    /** A newly added account whose note folder the user should confirm. */
    val noteFolderReview: StateFlow<NoteFolderReview?> = mutableNoteFolderReview.asStateFlow()
    private val syncCoordinator =
        AccountSyncCoordinator(
            accountRepository,
            noteRepository,
            pullStore,
            pushStore,
            accountBackend,
            onNoteFailure = ::recordNoteSyncDiagnostic,
            onNoteSuccess = { note ->
                pendingCaptures.remove(note.localId)
                withContext(Dispatchers.IO) {
                    pendingSharedFiles.entries(note.accountId)
                        .filter { it.uploaded && it.isLinkedIn(note.content) }
                        .forEach { it.remove() }
                }
                clearNoteSyncDiagnostic(note.localId)
            },
            synchronizeMedia = { account, note ->
                val content = pendingCaptures.read(note.localId)
                if (content != null) {
                    requireNoteMediaBackend(account).uploadMedia(
                        account,
                        mediaNotesPath(account),
                        pendingCaptures.fileName(note.localId),
                        pendingCaptures.mimeType(note.localId),
                        content
                    )
                    pendingCaptures.markUploaded(note.localId)
                }
                uploadPendingSharedFiles(account, note)
            },
            synchronizeTags = { account -> tagSynchronizerFor(account.id)?.synchronize(account) }
        )

    /**
     * Text another application shared that has not become a note yet. A share can arrive before
     * there is an account to hold the note, so it waits here instead of being dropped.
     */
    private val mutablePendingShare = MutableStateFlow<SharedText?>(null)
    val pendingShare: StateFlow<SharedText?> = mutablePendingShare.asStateFlow()
    private val mutableFileShare = MutableStateFlow<FileShareState?>(null)
    internal val fileShare = mutableFileShare.asStateFlow()
    private val mutableWidgetRequest = MutableStateFlow<WidgetRequest?>(null)
    val widgetRequest: StateFlow<WidgetRequest?> = mutableWidgetRequest.asStateFlow()
    private val refreshMutexes = ConcurrentHashMap<String, Mutex>()
    private val editMutexes = ConcurrentHashMap<String, Mutex>()
    private val editorDrafts = EditorDraftCache()
    private val editReservations = ConcurrentHashMap<String, EditReservation>()
    private val accountAvatars = AccountAvatarStore(application, avatarFetcher)
    private val selectedImageReader = SelectedImageReader(
        application.contentResolver,
        application.resources
    )
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        applicationScope.launch {
            val accountIds = accountRepository.observeAccounts().first().map(Account::id)
            settings.migrateShowCategory(accountIds)
            accountIds.forEach(syncScheduler::ensureScheduled)
        }
        applicationScope.launch {
            accountRepository.observeAccounts()
                .flatMapLatest { accounts ->
                    if (accounts.isEmpty()) {
                        flowOf(Unit)
                    } else {
                        combine(accounts.map { noteRepository.observeNotes(it.id) }) { Unit }
                    }
                }
                .collect { NoteWidgetUpdater.updateAll(application) }
        }
        applicationScope.launch {
            // Note-list widgets follow the app's list settings. The initial values are already
            // rendered; only later changes need widget rows rebuilt.
            accountRepository.observeAccounts()
                .flatMapLatest { accounts ->
                    val shared = listOf<Flow<Any?>>(
                        settings.compactNoteList,
                        settings.showNotePreview,
                        settings.appearance.map { it.highlightCategories to it.categoryHighlight }
                    )
                    combine(shared + accounts.map { settings.showCategory(it.id) }) {
                        it.toList()
                    }
                }
                .distinctUntilChanged()
                .drop(1)
                .collect { NoteWidgetUpdater.updateAll(application) }
        }
    }

    fun launchAccountImport(ssoAccount: SingleSignOnAccount, expectedAccountId: String? = null) {
        applicationScope.launch {
            try {
                importAccount(ssoAccount, expectedAccountId)
            } catch (error: CancellationException) {
                cancelAccountImport()
                throw error
            } catch (error: Exception) {
                reportImportError(error)
            }
        }
    }

    suspend fun importAccount(
        ssoAccount: SingleSignOnAccount,
        expectedAccountId: String? = null
    ): Account {
        mutableImportState.value = SyncUiState.Refreshing
        val id = ssoAccount.localAccountId()
        require(expectedAccountId == null || expectedAccountId == id) {
            application.getString(R.string.account_reconnect_different_account)
        }
        return accountMutex(id).withLock {
            importAccountLocked(id, ssoAccount, expectedAccountId != null)
        }
    }

    private suspend fun importAccountLocked(
        id: String,
        ssoAccount: SingleSignOnAccount,
        reconnecting: Boolean
    ): Account {
        val existing = accountRepository.get(id)
        if (existing != null) {
            require(existing.matches(ssoAccount)) {
                if (reconnecting) {
                    application.getString(R.string.account_reconnect_different_account)
                } else {
                    application.getString(R.string.account_identity_in_use)
                }
            }
        } else if (reconnecting) {
            error(application.getString(R.string.account_no_longer_configured))
        }
        val candidate =
            existing?.copy(
                displayName = ssoAccount.displayName(),
                serverUrl = ssoAccount.url,
                ssoAccountName = ssoAccount.name,
                userId = ssoAccount.userId,
                lastSyncError = null
            ) ?: Account(
                id = id,
                displayName = ssoAccount.displayName(),
                serverUrl = ssoAccount.url,
                ssoAccountName = ssoAccount.name,
                userId = ssoAccount.userId
            )
        val account = candidate.withDiscoveredApi(backend.discoverAccount(candidate))
        accountRepository.save(account)
        mutableImportState.value = SyncUiState.Idle
        updateSyncState(id, SyncUiState.Idle)
        if (existing != null) {
            refreshLocked(id)
        } else {
            scheduleSync(id, 0)
            reviewNoteFolderOf(id)
        }
        return accountRepository.get(id) ?: account
    }

    fun launchLocalFolderImport(folderUri: android.net.Uri, expectedAccountId: String? = null) {
        applicationScope.launch {
            try {
                if (expectedAccountId == null) {
                    addLocalFolder(folderUri)
                } else {
                    reconnectLocalFolder(expectedAccountId, folderUri)
                }
            } catch (error: CancellationException) {
                cancelAccountImport()
                throw error
            } catch (error: Exception) {
                reportImportError(error)
            }
        }
    }

    /**
     * Adds a folder on this device as an account. Its notes are files, laid out like a QOwnNotes
     * desktop note folder, so the folder can be shared with the desktop through any file
     * synchronizer. Access is granted through the system folder picker and kept across restarts.
     */
    suspend fun addLocalFolder(folderUri: android.net.Uri): Account {
        mutableImportState.value = SyncUiState.Refreshing
        val uri = folderUri.toString()
        require(accountRepository.observeAccounts().first().none { it.localFolderUri == uri }) {
            application.getString(R.string.local_folder_already_added)
        }
        persistFolderAccess(folderUri)
        val account = Account(
            id = LOCAL_FOLDER_ACCOUNT_ID_PREFIX + UUID.randomUUID(),
            displayName = localFolderName(folderUri),
            serverUrl = "",
            ssoAccountName = "",
            userId = "",
            localFolderUri = uri
        )
        try {
            localFolderBackend.discoverAccount(account)
        } catch (error: Exception) {
            releaseFolderAccess(uri)
            throw error
        }
        accountRepository.save(account)
        mutableImportState.value = SyncUiState.Idle
        updateSyncState(account.id, SyncUiState.Idle)
        scheduleSync(account.id, 0)
        return account
    }

    /** Restores access to a local folder after the grant was lost, for example after a restore. */
    suspend fun reconnectLocalFolder(accountId: String, folderUri: android.net.Uri): Account {
        mutableImportState.value = SyncUiState.Refreshing
        return accountMutex(accountId).withLock {
            val account = accountRepository.get(accountId)
                ?: error(application.getString(R.string.account_no_longer_configured))
            require(account.localFolderUri == folderUri.toString()) {
                application.getString(R.string.local_folder_reconnect_different_folder)
            }
            persistFolderAccess(folderUri)
            localFolderBackend.discoverAccount(account)
            mutableImportState.value = SyncUiState.Idle
            updateSyncState(accountId, SyncUiState.Idle)
            refreshLocked(accountId)
            accountRepository.get(accountId) ?: account
        }
    }

    private fun persistFolderAccess(folderUri: android.net.Uri) {
        if (folderUri.scheme != android.content.ContentResolver.SCHEME_CONTENT) return
        application.contentResolver.takePersistableUriPermission(
            folderUri,
            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
    }

    private suspend fun releaseFolderAccess(uri: String) {
        val folderUri = android.net.Uri.parse(uri)
        if (folderUri.scheme != android.content.ContentResolver.SCHEME_CONTENT) return
        if (accountRepository.observeAccounts().first().any { it.localFolderUri == uri }) return
        runCatching {
            application.contentResolver.releasePersistableUriPermission(
                folderUri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
    }

    private fun localFolderName(folderUri: android.net.Uri): String =
        if (folderUri.scheme == android.content.ContentResolver.SCHEME_CONTENT) {
            DocumentTreeNoteFolderFiles.displayName(application.contentResolver, folderUri)
        } else {
            folderUri.lastPathSegment
        } ?: application.getString(R.string.local_folder_default_name)

    suspend fun refresh(accountId: String) {
        accountMutex(accountId).withLock { refreshLocked(accountId) }
    }

    /** Only the visible account is refreshed. Do not queue another sync behind ongoing work. */
    fun refreshOnOpen(accountId: String) {
        applicationScope.launch { refreshOnOpenIfDue(accountId) }
    }

    internal suspend fun refreshOnOpenIfDue(accountId: String) {
        if (!settings.refreshOnOpen.value) return
        val mutex = accountMutex(accountId)
        if (!mutex.tryLock()) return
        try {
            if (accountRepository.get(accountId) == null) return
            if (foregroundRefreshDue(
                    settings.lastRefreshAttemptMillis(accountId),
                    clock.millis()
                )
            ) {
                refreshLocked(accountId)
            }
        } finally {
            mutex.unlock()
        }
    }

    internal suspend fun synchronizeFromWorker(accountId: String): SyncOutcome =
        accountMutex(accountId).withLock { refreshLocked(accountId) }

    suspend fun removeLocalData(accountId: String) {
        accountMutex(accountId).withLock {
            val localNoteIds =
                noteRepository.observeNotes(accountId).first().map { it.localId }
            val folderUri = accountRepository.get(accountId)?.localFolderUri
            sharedFileMutexes.getOrPut(accountId, ::Mutex).withLock {
                accountRepository.remove(accountId)
                pendingSharedFiles.clear(accountId)
            }
            if (folderUri != null) {
                localFolderBackend.forget(accountId)
                releaseFolderAccess(folderUri)
            }
            localNoteIds.forEach { pendingCaptures.remove(it) }
            editorDrafts.remove(localNoteIds)
            localNoteIds.forEach(editReservations::remove)
            settings.removeShowCategory(accountId)
            settings.removeRefreshAttempt(accountId)
            settings.removeUseSubfolders(accountId)
            settings.removeNoteFolderScope(accountId)
            settings.removeNoteFolderChanges(accountId)
            settings.removeBookmarksPath(accountId)
            settings.removeNextcloudDeck(accountId)
            deckChecks.remove(accountId)
            mutableNoteFolderReview.update {
                it?.takeUnless { review ->
                    review.accountId ==
                        accountId
                }
            }
            tagSynchronizerFor(accountId)?.forget(accountId)
            mutableSyncStates.update { it - accountId }
            mutableNoteSyncDiagnostics.update { it - localNoteIds }
            accountAvatars.remove(accountId)
            syncScheduler.cancel(accountId)
        }
    }

    suspend fun noteSettings(accountId: String): NoteSettings = accountMutex(accountId).withLock {
        val account = accountRepository.get(accountId) ?: error("The account no longer exists")
        requireNoteSettingsBackend(account).settings(account)
    }

    fun supportsNoteFolderDiscovery(accountId: String): Boolean =
        noteFolderDiscoveryBackend != null && supportsNoteSettings(accountId)

    /**
     * The account's note folder next to other folders that may already hold the user's notes.
     * Only reads the server, so it does not wait for synchronization.
     */
    suspend fun discoverNoteFolders(accountId: String): NoteFolderDiscovery {
        val account = accountRepository.get(accountId) ?: error("The account no longer exists")
        return requireNoteFolderDiscoveryBackend(account).discoverNoteFolders(account)
    }

    /** Lists a folder of the account's files for the note folder picker. */
    suspend fun browseNoteFolder(
        accountId: String,
        path: String,
        fileSuffix: String
    ): RemoteFolderListing? {
        val account = accountRepository.get(accountId) ?: error("The account no longer exists")
        return requireNoteFolderDiscoveryBackend(account).browseFolder(account, path, fileSuffix)
    }

    /**
     * Asks once whether a newly added account uses the right note folder, when its folder is
     * empty or other folders on the server already hold notes. Nextcloud Notes, for example,
     * creates a folder in the user's language, so it can differ from the folder QOwnNotes
     * desktop uses. The folder is never changed without the user's choice.
     */
    private fun reviewNoteFolderOf(accountId: String) {
        if (!supportsNoteFolderDiscovery(accountId)) return
        applicationScope.launch {
            try {
                val discovery = discoverNoteFolders(accountId)
                val currentEmpty = discovery.current?.isEmpty ?: true
                if (discovery.candidates.isEmpty() && !currentEmpty) return@launch
                val settings = noteSettings(accountId)
                if (settings.notesPath.trim('/') != discovery.currentPath) return@launch
                mutableNoteFolderReview.value = NoteFolderReview(accountId, settings, discovery)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The note folder stays reachable from the account's note settings.
            }
        }
    }

    fun dismissNoteFolderReview() {
        mutableNoteFolderReview.value = null
    }

    /**
     * Attaches an image chosen from the gallery or files, shrunk first when the image settings ask
     * for it. Shrinking lets larger images be chosen, as long as they end up small enough.
     */
    internal suspend fun importImage(localId: String, uri: android.net.Uri): ImportedImage {
        val shrinking = settings.imageShrinkingFor(ImageOrigin.CHOSEN)
        if (!shrinking.changesImages) return uploadImage(localId, selectedImageReader.read(uri))
        val selected = selectedImageReader.read(
            uri,
            SelectedImageReader.MAX_SHRINKABLE_IMAGE_BYTES
        )
        val shrunk = shrinkSelectedImage(selected, shrinking)
        require(shrunk.content.size <= SelectedImageReader.MAX_IMAGE_BYTES) {
            application.getString(R.string.image_too_large_after_shrinking)
        }
        return uploadImage(localId, shrunk)
    }

    /** [selected] shrunk as [shrinking] asks, or unchanged if it cannot be made smaller. */
    private suspend fun shrinkSelectedImage(
        selected: SelectedImage,
        shrinking: ImageShrinking
    ): SelectedImage = withContext(Dispatchers.IO) {
        val directory = java.io.File(application.cacheDir, SHRINKING_DIRECTORY).apply { mkdirs() }
        val id = java.util.UUID.randomUUID()
        val source = java.io.File(directory, "chosen-$id")
        val target = java.io.File(directory, "chosen-$id.shrunk")
        try {
            source.writeBytes(selected.content)
            keepingOriginalOnFailure(selected) {
                ImageShrinker.shrinkTo(source, shrinking, target)?.let { shrunk ->
                    selected.copy(mimeType = shrunk.mimeType, content = target.readBytes())
                } ?: selected
            }
        } finally {
            source.delete()
            target.delete()
        }
    }

    private inline fun <T> keepingOriginalOnFailure(original: T, shrink: () -> T): T = try {
        shrink()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        android.util.Log.w("QOwnNotes", "Keeping the image as it is", error)
        original
    } catch (error: OutOfMemoryError) {
        android.util.Log.w("QOwnNotes", "Keeping the image as it is", error)
        original
    }

    /** A new private file for the camera to write a photo for a note into. */
    internal fun newCameraPhotoFile(): java.io.File =
        java.io.File(application.filesDir, "camera/note-${java.util.UUID.randomUUID()}.jpg")
            .also { it.parentFile?.mkdirs() }

    /**
     * Shrinks a photo the camera wrote to [file] as the image settings ask, then attaches it to the
     * note. The file is removed afterwards, whether or not the photo could be attached.
     */
    internal suspend fun importCameraPhoto(localId: String, file: java.io.File): ImportedImage =
        try {
            val mimeType = prepareCameraPhoto(file)
            val content = withContext(Dispatchers.IO) {
                file.takeIf(java.io.File::isFile)?.readBytes()
            }
            require(content != null && content.isNotEmpty()) {
                application.getString(R.string.image_empty)
            }
            uploadImage(
                localId,
                SelectedImage(
                    description = application.getString(R.string.camera_photo_description),
                    mimeType = mimeType,
                    content = content
                )
            )
        } finally {
            withContext(Dispatchers.IO) { file.delete() }
        }

    /**
     * Shrinks a photo the camera wrote in place, as the image settings ask, and returns its type
     * afterwards. A photo that cannot be shrunk is kept as the camera wrote it rather than lost.
     * Shrinking twice is harmless: a shrunk photo already fits and is kept as it is.
     */
    internal suspend fun prepareCameraPhoto(file: java.io.File): String {
        val shrinking = settings.imageShrinkingFor(ImageOrigin.CAMERA)
        val mimeType = keepingOriginalOnFailure(null) {
            ImageShrinker.shrinkInPlace(file, shrinking)
        } ?: withContext(Dispatchers.IO) { ImageShrinker.inspect(file)?.mimeType }
        return mimeType?.takeIf { it in CAMERA_PHOTO_TYPES } ?: ImageShrinker.JPEG
    }

    /**
     * Uploads an annotated copy of the note image [imageIndex] of `inlineMarkdownImages`, as it
     * was written in [renderedContent], then either points that image at the copy or adds the
     * copy after it. The original file is never overwritten. Fails without changing the note if
     * the image was edited or moved since [renderedContent] was shown.
     */
    internal suspend fun saveAnnotatedImage(
        localId: String,
        renderedContent: String,
        imageIndex: Int,
        annotated: android.graphics.Bitmap,
        replace: Boolean
    ) {
        val shrinking = settings.imageShrinkingFor(ImageOrigin.ANNOTATED)
        val (mimeType, content) = withContext(Dispatchers.IO) {
            ImageShrinker.encode(annotated, shrinking)
        }
        saveDerivedImage(localId, renderedContent, imageIndex, mimeType, content, replace)
    }

    /**
     * The link of note image [imageIndex] of `inlineMarkdownImages`, as it was written in
     * [renderedContent], when it points to a file in the account's media folder that can be shrunk.
     */
    internal suspend fun shrinkableImagePath(
        localId: String,
        renderedContent: String,
        imageIndex: Int
    ): String? {
        val note = noteRepository.get(localId) ?: return null
        return noteImageLink(renderedContent, imageIndex)?.takeIf {
            org.qownnotes.mobile.core.parseRelativeAttachmentLink(it, note.category) != null &&
                isShrinkableImagePath(it)
        }
    }

    /** The link of note image [imageIndex] of `inlineMarkdownImages` in [renderedContent]. */
    internal fun noteImageLink(renderedContent: String, imageIndex: Int): String? =
        inlineMarkdownImages(renderedContent).getOrNull(imageIndex)?.let {
            renderedContent.substring(it.destinationStart, it.destinationEnd)
        }

    /**
     * Details of the original file behind the note image at [link], read from a private copy.
     * Returns `null` for images on the web, which are not downloaded again for this, and for files
     * that cannot be loaded.
     */
    internal suspend fun noteImageDetails(localId: String, link: String): ImageFileDetails? {
        val note = noteRepository.get(localId) ?: return null
        if (org.qownnotes.mobile.core.parseRelativeAttachmentLink(link, note.category) == null) {
            return null
        }
        return try {
            val file = originalNoteImage(localId, link)
            withContext(Dispatchers.IO) { ImageDetailsReader.read(file) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            android.util.Log.w("QOwnNotes", "Image details are unavailable", error)
            null
        }
    }

    /**
     * A private copy of the original file behind the note image at [path], at its full
     * resolution. A photo captured from a widget is read from the device until it is uploaded.
     */
    internal suspend fun originalNoteImage(localId: String, path: String): java.io.File {
        val note = noteRepository.get(localId) ?: error("The note no longer exists")
        pendingImages(note)[path]?.let { return it }
        return resolveAttachment(localId, path)
            ?: error(application.getString(R.string.image_shrink_original_unavailable))
    }

    /**
     * Shrinks the file behind a note image into the cache as [shrinking] asks, for a preview that
     * [saveShrunkImage] can attach. Returns `null` when the image would not get smaller.
     */
    internal suspend fun shrinkNoteImage(
        original: java.io.File,
        shrinking: ImageShrinking
    ): ShrunkNoteImage? = withContext(Dispatchers.IO) {
        val directory = java.io.File(application.cacheDir, SHRINKING_DIRECTORY).apply { mkdirs() }
        val target = java.io.File(directory, "preview-${java.util.UUID.randomUUID()}")
        try {
            ImageShrinker.shrinkTo(original, shrinking, target)?.let { ShrunkNoteImage(target, it) }
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }

    /**
     * Uploads a shrunk copy of note image [imageIndex], then points that image at the copy or adds
     * the copy after it. The original file is never overwritten or deleted.
     */
    internal suspend fun saveShrunkImage(
        localId: String,
        renderedContent: String,
        imageIndex: Int,
        shrunk: ShrunkNoteImage,
        replace: Boolean
    ) {
        val content = withContext(Dispatchers.IO) { shrunk.file.readBytes() }
        saveDerivedImage(
            localId,
            renderedContent,
            imageIndex,
            shrunk.info.mimeType,
            content,
            replace
        )
    }

    private suspend fun saveDerivedImage(
        localId: String,
        renderedContent: String,
        imageIndex: Int,
        mimeType: String,
        content: ByteArray,
        replace: Boolean
    ) {
        val changed = application.getString(R.string.image_annotation_note_changed)
        val image = inlineMarkdownImages(renderedContent).getOrNull(imageIndex) ?: error(changed)
        val original = renderedContent.substring(image.start, image.end)
        val description = renderedContent.substring(image.descriptionStart, image.descriptionEnd)
        val imported = uploadImage(localId, SelectedImage(description, mimeType, content))
        val saved = editMutexes.getOrPut(localId, ::Mutex).withLock {
            val current = noteRepository.get(localId)?.content ?: error(changed)
            val updated = if (replace) {
                replaceMarkdownImage(current, imageIndex, original, imported.markdownPath)
            } else {
                insertMarkdownImageAfter(current, imageIndex, original, imported.markdownPath)
            } ?: error(changed)
            saveDraftLocked(localId, updated).also { saved ->
                if (saved) {
                    editorDrafts.replaceWithPersisted(localId, updated)
                    editReservations.remove(localId)
                }
            }
        }
        check(saved) { application.getString(R.string.note_read_only_error) }
    }

    private suspend fun uploadImage(localId: String, selected: SelectedImage): ImportedImage {
        val fileName = uniqueMediaImageFileName(selected.mimeType)
        val note = noteRepository.get(localId) ?: error("The note no longer exists")
        require(!note.readOnly) { application.getString(R.string.note_read_only_error) }
        return accountMutex(note.accountId).withLock {
            val account = accountRepository.get(note.accountId)
                ?: error("The account no longer exists")
            val uploadedName = requireNoteMediaBackend(account).uploadMedia(
                account,
                mediaNotesPath(account),
                fileName,
                selected.mimeType,
                selected.content
            )
            ImportedImage(selected.description, mediaImagePath(note.category, uploadedName))
        }
    }

    suspend fun updateNoteSettings(
        accountId: String,
        expected: NoteSettings,
        notesPath: String,
        fileExtension: String
    ): NoteSettings = accountMutex(accountId).withLock {
        var account = accountRepository.get(accountId) ?: error("The account no longer exists")
        val settingsBackend = requireNoteSettingsBackend(account)
        val current = settingsBackend.settings(account)
        val normalizedPath = notesPath.trim().trim('/')
        require(normalizedPath.isNotEmpty()) {
            application.getString(R.string.note_settings_folder_empty)
        }
        val normalizedSuffix = fileExtension.trim().let { extension ->
            if (extension.startsWith('.')) extension else ".$extension"
        }
        require(
            normalizedSuffix.length > 1 &&
                normalizedSuffix.none { it == '/' || it == '\\' || it.isWhitespace() }
        ) { application.getString(R.string.note_settings_invalid_extension) }

        val requestedPath = normalizedPath.takeIf { it != expected.notesPath }
        val requestedSuffix = normalizedSuffix.takeIf { it != expected.fileSuffix }
        val pathChangedElsewhere = current.notesPath != expected.notesPath
        if ((requestedPath != null || requestedSuffix != null) && !pathChangedElsewhere) {
            refreshLocked(accountId, propagateFailure = true)
            account = accountRepository.get(accountId) ?: error("The account no longer exists")
        }
        val collectionWillChange = pathChangedElsewhere ||
            (requestedPath != null && requestedPath != current.notesPath)
        if (collectionWillChange || requestedSuffix != null) {
            val unsynchronized =
                noteRepository.observeNotes(accountId).first()
                    .any { it.syncState != SyncState.SYNCHRONIZED } ||
                    noteRepository.pendingDeletions(accountId).isNotEmpty()
            if (unsynchronized) {
                throw BackendException.FeatureUnavailable(
                    application.getString(R.string.note_settings_unsynchronized_notes)
                )
            }
        }

        suspend fun resetCachedCollection() {
            noteRepository.observeNotes(accountId).first().map { it.localId }.also {
                pullStore.resetCollection(accountId)
                // Folder changes belong to the previous note folder.
                settings.removeNoteFolderChanges(accountId)
                // Another folder has its own notes.sqlite; tag changes for this one are void.
                noteTagRepository.reset(accountId)
                tagSynchronizerFor(accountId)?.forget(accountId)
                editorDrafts.remove(it)
                it.forEach(editReservations::remove)
                mutableNoteSyncDiagnostics.update { diagnostics -> diagnostics - it }
            }
        }

        if (!collectionWillChange && requestedPath == null && requestedSuffix == null) {
            return@withLock current
        }

        if (collectionWillChange) {
            // Invalidate the old checkpoint before the remote collection can change. If the
            // request is interrupted, the next refresh safely performs a full pull.
            resetCachedCollection()
        }

        if (requestedPath == null && requestedSuffix == null) {
            if (collectionWillChange) refreshLocked(accountId)
            return@withLock current
        }

        val updated = settingsBackend.updateSettings(
            account,
            notesPath = requestedPath,
            fileSuffix = requestedSuffix
        )
        if (collectionWillChange) {
            refreshLocked(accountId)
        } else if (updated.notesPath != current.notesPath) {
            // The shared path changed between GET and PUT. Do not reuse its old checkpoint.
            resetCachedCollection()
            refreshLocked(accountId)
        }
        updated
    }

    suspend fun accountAvatar(account: Account) = accountAvatars.load(account)

    fun observeNoteTags(accountId: String): kotlinx.coroutines.flow.Flow<NoteTagState> =
        if (tagSynchronizerFor(accountId) == null) {
            flowOf(NoteTagState())
        } else {
            noteTagRepository.observe(accountId)
        }

    /**
     * Adds or removes the tag at [tagPath] on a note. The change is durable immediately and written
     * to `notes.sqlite` by the next synchronization.
     */
    suspend fun setNoteTag(localId: String, tagPath: List<String>, linked: Boolean): Boolean {
        val note = noteRepository.get(localId) ?: return false
        // Names of existing tags are passed through unchanged so that they still match.
        val path = tagPath.takeIf { names ->
            names.isNotEmpty() && names.all { it.isNotEmpty() && it.none(Char::isISOControl) }
        } ?: return false
        val key = NoteTags.keyOf(note)
        val changed = if (linked) {
            noteTagRepository.link(note.accountId, key, path)
        } else {
            noteTagRepository.unlink(note.accountId, key, path)
        }
        if (changed) scheduleSync(note.accountId)
        return changed
    }

    internal suspend fun openAttachment(localId: String, path: String): AttachmentOpenResult {
        val file = resolveAttachment(localId, path) ?: return AttachmentOpenResult.FETCH_FAILED
        return attachmentOpener.openFile(file)
    }

    /**
     * Returns a private cached copy of a note's attachment, using a pending audio recording that
     * has not been uploaded yet when the link points to it.
     */
    internal suspend fun resolveAttachment(localId: String, path: String): java.io.File? {
        val note = noteRepository.get(localId) ?: return null
        val relativePath = parseRelativeAttachmentLink(path, note.category) ?: return null
        withContext(Dispatchers.IO) {
            pendingSharedFiles.entries(note.accountId).firstOrNull {
                it.isLinkedIn(note.content) &&
                    noteMediaPath(note.category, it.file.name, it.mimeType) == relativePath
            }
        }?.let { entry ->
            attachmentOpener.cachePendingFile(entry.file)?.let { return it }
        }
        val account = accountRepository.get(note.accountId) ?: return null
        if (path == noteMediaPath(
                note.category,
                pendingCaptures.fileName(localId),
                pendingCaptures.mimeType(localId)
            )
        ) {
            pendingCaptures.readAudio(localId)?.let {
                return attachmentOpener.cacheAudio(localId, it)
            }
        }
        val remoteId = note.remoteId ?: return null
        return attachmentOpener.fetch(
            remoteId,
            path,
            account.attachmentAccountName(),
            account.attachmentApiPath()
        )
    }

    /** Image links the note view shows from local files, because they are not uploaded yet. */
    internal fun pendingImages(note: Note): Map<String, java.io.File> {
        val file = pendingCaptures.image(note.localId) ?: return emptyMap()
        return mapOf(mediaImagePath(note.category, file.name) to file)
    }

    internal suspend fun pendingSharedImages(note: Note): Map<String, java.io.File> =
        withContext(Dispatchers.IO) {
            pendingSharedFiles.entries(note.accountId)
                .filter { it.isLinkedIn(note.content) && it.mimeType.startsWith("image/") }
                .associate { noteMediaPath(note.category, it.file.name, it.mimeType) to it.file }
        }

    private suspend fun uploadPendingSharedFiles(account: Account, note: Note) {
        withContext(Dispatchers.IO) {
            val pending = pendingSharedFiles.entries(account.id)
                .filter { !it.uploaded && it.isLinkedIn(note.content) }
            if (pending.isEmpty()) return@withContext
            val backend = requireNoteMediaBackend(account)
            val notesPath = mediaNotesPath(account)
            for (entry in pending) {
                val name = backend.uploadSharedAttachment(
                    account,
                    notesPath,
                    entry.file.name,
                    entry.mimeType,
                    entry.file.readBytes()
                )
                check(name == entry.file.name) {
                    "The attachment was stored under a different name"
                }
                entry.markUploaded()
            }
        }
    }

    private suspend fun pruneSharedFiles(accountId: String) =
        sharedFileMutexes.getOrPut(accountId, ::Mutex).withLock {
            withContext(Dispatchers.IO) {
                pendingSharedFiles.discardIncomplete(accountId)
                for (entry in pendingSharedFiles.entries(accountId)) {
                    if (!noteRepository.hasAttachmentLink(
                            accountId,
                            "${entry.path})"
                        )
                    ) {
                        entry.remove()
                    }
                }
            }
        }

    internal fun receiveFileShare(uri: Uri?, type: String?) {
        if ((mutableFileShare.value as? FileShareState.Ready)?.saving == true) return
        val loading = FileShareState.Loading(UUID.randomUUID())
        mutableFileShare.value = loading
        applicationScope.launch {
            val state = try {
                val file = readSharedFile(application, requireNotNull(uri), type)
                if (file.size != null && file.size > SHARED_FILE_LIMIT) {
                    FileShareState.Unavailable(R.string.shared_file_too_large)
                } else {
                    FileShareState.Ready(loading.id, file)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                FileShareState.Unavailable(R.string.shared_file_read_failed)
            }
            mutableFileShare.compareAndSet(loading, state)
        }
    }

    internal fun dismissFileShare() {
        mutableFileShare.update { state ->
            state.takeIf { it is FileShareState.Ready && it.saving }
        }
    }

    internal fun consumeSavedFileShare(share: FileShareState.Saved): Boolean =
        mutableFileShare.compareAndSet(share, null)

    internal fun saveFileShare(accountId: String, localId: String?, newTitle: String) {
        val ready = mutableFileShare.value as? FileShareState.Ready ?: return
        if (ready.saving) return
        val saving = ready.copy(saving = true, error = null)
        if (!mutableFileShare.compareAndSet(ready, saving)) return
        applicationScope.launch {
            mutableFileShare.value = try {
                val note = attachSharedFile(accountId, localId, newTitle, ready.id, ready.file)
                FileShareState.Saved(note)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SharedAttachmentTooLargeException) {
                FileShareState.Unavailable(R.string.shared_file_too_large)
            } catch (_: ShareDestinationUnavailable) {
                ready.copy(error = R.string.shared_file_destination_unavailable)
            } catch (_: Exception) {
                ready.copy(error = R.string.shared_file_save_failed)
            }
        }
    }

    internal fun supportsSharedFiles(account: Account): Boolean =
        account.isLocalFolder || mediaBackend != null

    /** Save independently of in-flight network work, using a revision check for existing notes. */
    private suspend fun attachSharedFile(
        accountId: String,
        localId: String?,
        newTitle: String,
        id: UUID,
        file: SharedFile
    ): Note = sharedFileMutexes.getOrPut(accountId, ::Mutex).withLock {
        val account = accountRepository.get(accountId) ?: throw ShareDestinationUnavailable()
        if (!supportsSharedFiles(account)) throw ShareDestinationUnavailable()
        val target = if (localId == null) {
            noteFactory.createNamed(accountId, newTitle, "")
        } else {
            noteRepository.get(localId) ?: throw ShareDestinationUnavailable()
        }
        val staged = pendingSharedFiles.save(
            accountId,
            id,
            sharedAttachmentFileName(file.storageName, id),
            file.mimeType,
            SHARED_FILE_LIMIT,
            file.open
        )
        var committed = false
        try {
            editMutexes.getOrPut(target.localId, ::Mutex).withLock {
                val current = if (localId == null) {
                    target
                } else {
                    noteRepository.get(localId) ?: throw ShareDestinationUnavailable()
                }
                if (current.accountId != accountId || current.readOnly ||
                    current.syncState !in SHARED_FILE_WRITABLE_STATES ||
                    markdownRenderer.hasEncryptedContent(current.content) ||
                    editReservations.containsKey(current.localId) ||
                    draft(current.localId, current.content) != current.content
                ) {
                    throw ShareDestinationUnavailable()
                }
                val content = appendSharedAttachment(
                    current.content,
                    file.name,
                    current.category,
                    staged.file.name,
                    file.mimeType
                )
                if (localId == null) {
                    noteRepository.save(current.copy(content = content))
                } else if (!noteRepository.appendAttachment(
                        current,
                        content,
                        clock.instant().epochSecond
                    )
                ) {
                    throw ShareDestinationUnavailable()
                }
                committed = true
                editorDrafts.replaceWithPersisted(current.localId, content)
                scheduleSync(accountId, 0)
                current.copy(content = content)
            }
        } finally {
            if (!committed) withContext(Dispatchers.IO) { staged.remove() }
        }
    }

    suspend fun createNote(accountId: String, category: String = ""): Note =
        persistNewNote(noteFactory.create(accountId, category))

    /** No network or account sync lock: finish capture even while a refresh is blocked. */
    internal suspend fun createCapturedNote(
        accountId: String,
        localId: String,
        uri: android.net.Uri,
        audio: Boolean = false,
        category: String = "",
        imageMimeType: String = ImageShrinker.JPEG
    ): Note = editMutexes.getOrPut(localId, ::Mutex).withLock {
        noteRepository.get(localId)?.let {
            scheduleSync(accountId, 0)
            return@withLock it
        }
        check(accountRepository.get(accountId) != null) { "The account no longer exists" }
        val fileName = pendingCaptures.save(localId, if (audio) "audio/mp4" else imageMimeType) {
            application.contentResolver.openInputStream(uri)
                ?: error(application.getString(R.string.image_open_failed))
        }
        val note = noteFactory.create(accountId, category).let {
            it.copy(
                localId = localId,
                content = it.content + if (audio) {
                    "[${application.getString(
                        R.string.audio_recording
                    )}](${noteMediaPath(it.category, fileName, "audio/mp4")})\n"
                } else {
                    "![image](${mediaImagePath(it.category, fileName)})\n"
                }
            )
        }
        persistNewNote(note)
    }

    /** The name a new note would get now, from the search text when it holds a usable name. */
    fun defaultNoteName(searchText: String? = null): String = noteFactory.defaultName(searchText)

    /** Creates a note named by the search text or by the name the user was asked for. */
    suspend fun createNamedNote(accountId: String, name: String, category: String): Note =
        persistNewNote(noteFactory.createNamed(accountId, name, category))

    /** Creates the note that text shared by another application is put into. */
    suspend fun createSharedNote(accountId: String, shared: SharedText): Note =
        persistNewNote(noteFactory.createFromSharedText(accountId, shared))

    private suspend fun persistNewNote(note: Note): Note {
        noteRepository.save(note)
        scheduleSync(note.accountId, 0)
        return note
    }

    /**
     * Accepts text another application shared. The text is only held here: which account it
     * becomes a note in, and when, is decided by the screen that can also open that note.
     */
    fun receiveShare(shared: SharedText) {
        mutablePendingShare.value = shared
    }

    /**
     * Takes the shared text that is waiting for a note, if there is one.
     *
     * It is taken before the note is written rather than after, because taking a share twice would
     * leave a duplicate note behind. Text lost to that narrow window is still held by the
     * application that shared it.
     */
    fun takePendingShare(): SharedText? = mutablePendingShare.getAndUpdate { null }

    fun receiveWidgetRequest(request: WidgetRequest) {
        mutableWidgetRequest.value = request
    }

    fun takeWidgetRequest(): WidgetRequest? = mutableWidgetRequest.getAndUpdate { null }

    suspend fun beginEditing(localId: String): Note? =
        editMutexes.getOrPut(localId, ::Mutex).withLock {
            val reservation = editReservations[localId]
            val note = if (reservation == null) {
                val before = noteRepository.get(localId) ?: return@withLock null
                noteRepository.beginEditing(localId)?.also { editable ->
                    editorDrafts.beginEditing(localId, before.content)
                    editReservations[localId] =
                        EditReservation(before.content, editable.localRevision, before.syncState)
                }
            } else {
                noteRepository.get(localId)
            }
            note?.let { current ->
                current.copy(content = editorDrafts.restore(localId, current.content))
            }
        }

    suspend fun saveDraft(localId: String, content: String): Boolean =
        editMutexes.getOrPut(localId, ::Mutex).withLock {
            if (!editorDrafts.current(localId, content)) return@withLock true
            val reservation = editReservations[localId]
            if (reservation != null && reservation.content == content) {
                val released = noteRepository.releaseEditReservation(
                    localId,
                    reservation.revision,
                    reservation.syncState
                )
                editReservations.remove(localId, reservation)
                if (released) {
                    editorDrafts.markPersisted(localId, content)
                    if (
                        reservation.syncState == SyncState.LOCALLY_MODIFIED ||
                        reservation.syncState == SyncState.LOCALLY_CREATED
                    ) {
                        noteRepository.get(localId)?.let { scheduleSync(it.accountId) }
                    }
                    return@withLock true
                }
            }
            // Keep the editing baseline across saves and exact-text recovery checkpoints.
            val persistedContent = if (settings.removeEditedTrailingSpaces.value) {
                val original = editorDrafts.original(
                    localId,
                    noteRepository.get(localId)?.content ?: content
                )
                NoteWhitespace.removeSingleTrailingSpaces(original, content)
            } else {
                content
            }
            saveDraftLocked(
                localId,
                content,
                persistedContent
            ).also { saved ->
                if (saved) editReservations.remove(localId)
            }
        }

    suspend fun deleteBookmark(localId: String, expectedContent: String, url: String): Boolean =
        changeBookmark(localId, expectedContent) {
            org.qownnotes.mobile.core.removeBookmark(it, url)
        }

    suspend fun editBookmark(
        localId: String,
        expectedContent: String,
        url: String,
        replacement: org.qownnotes.mobile.core.Bookmark
    ): Boolean = changeBookmark(localId, expectedContent) {
        org.qownnotes.mobile.core.editBookmark(it, url, replacement)
    }

    /**
     * The note holding the account's bookmarks at the configured path, or null while that note does
     * not exist. An invalid path is reported as [BookmarksNote.InvalidPath].
     */
    fun observeBookmarksNote(accountId: String): Flow<BookmarksNote> =
        settings.bookmarksPath(accountId).flatMapLatest { path ->
            val source = parseBookmarksSource(path)
            if (source == null) {
                flowOf(BookmarksNote.InvalidPath)
            } else {
                noteRepository.observeNoteAt(accountId, source.category, source.title).map {
                    BookmarksNote.Resolved(path, it)
                }
            }
        }

    /** Whether bookmarks can be written into [note] without overwriting anything. */
    fun canChangeBookmarks(note: Note): Boolean = !note.readOnly &&
        note.syncState in BOOKMARK_WRITABLE_STATES &&
        !markdownRenderer.hasEncryptedContent(note.content)

    /** The title of the web page at [url], cleaned for a bookmark, or null when none was found. */
    suspend fun fetchPageTitle(url: String): String? {
        if (!org.qownnotes.mobile.core.PageTitles.isFetchable(url)) return null
        return pageTitleFetcher(url.trim())?.let(::cleanBookmarkName)
            ?.takeIf(String::isNotEmpty)
    }

    /**
     * Adds a bookmark to the account's bookmarks note, creating that note when it does not exist
     * yet. A URL that is already bookmarked is updated rather than added twice.
     */
    suspend fun addBookmark(
        accountId: String,
        bookmark: org.qownnotes.mobile.core.Bookmark
    ): BookmarkAddResult {
        val source = parseBookmarksSource(settings.bookmarksPath(accountId).value)
            ?: return BookmarkAddResult.InvalidPath
        return accountMutex(accountId).withLock {
            if (accountRepository.get(accountId) == null) return@withLock BookmarkAddResult.Failed
            val current = noteRepository.observeNoteAt(accountId, source.category, source.title)
                .first()
            if (current == null) {
                // A note's file name cannot hold every title, and a renamed note would not be
                // found at the configured path again.
                if (NoteNames.sanitize(source.title) != source.title) {
                    return@withLock BookmarkAddResult.InvalidPath
                }
                val note = noteFactory.createNamed(accountId, source.title, source.category)
                val content = org.qownnotes.mobile.core.addBookmark(note.content, bookmark)
                    ?: return@withLock BookmarkAddResult.Invalid
                val created = persistNewNote(note.copy(content = content))
                return@withLock BookmarkAddResult.Added(created.localId, createdNote = true)
            }
            editMutexes.getOrPut(current.localId, ::Mutex).withLock edit@{
                val note = noteRepository.get(current.localId)
                    ?: return@edit BookmarkAddResult.Failed
                if (!canChangeBookmarks(note)) return@edit BookmarkAddResult.NotEditable
                if (draft(note.localId, note.content) != note.content) {
                    return@edit BookmarkAddResult.BeingEdited
                }
                val exists = org.qownnotes.mobile.core.parseBookmarks(note.content)
                    .any { it.url == bookmark.url }
                val content = org.qownnotes.mobile.core.addBookmark(note.content, bookmark)
                    ?: return@edit BookmarkAddResult.Invalid
                if (content != note.content) {
                    if (!saveDraftLocked(note.localId, content)) {
                        return@edit BookmarkAddResult.NotEditable
                    }
                    editorDrafts.replaceWithPersisted(note.localId, content)
                    editReservations.remove(note.localId)
                }
                if (exists) {
                    BookmarkAddResult.Updated(note.localId)
                } else {
                    BookmarkAddResult.Added(note.localId, createdNote = false)
                }
            }
        }
    }

    private suspend fun changeBookmark(
        localId: String,
        expectedContent: String,
        transform: (String) -> String?
    ): Boolean {
        val accountId = noteRepository.get(localId)?.accountId ?: return false
        return accountMutex(accountId).withLock {
            editMutexes.getOrPut(localId, ::Mutex).withLock edit@{
                val note = noteRepository.get(localId) ?: return@edit false
                if (note.content != expectedContent || !canChangeBookmarks(note) ||
                    draft(localId, note.content) != note.content
                ) {
                    return@edit false
                }
                val content = transform(note.content) ?: return@edit false
                if (content == note.content) return@edit false
                saveDraftLocked(localId, content).also { saved ->
                    if (saved) {
                        editorDrafts.replaceWithPersisted(localId, content)
                        editReservations.remove(localId)
                    }
                }
            }
        }
    }

    suspend fun replaceNoteContent(localId: String, content: String): Boolean =
        editMutexes.getOrPut(localId, ::Mutex).withLock {
            saveDraftLocked(localId, content).also { saved ->
                if (saved) {
                    editorDrafts.replaceWithPersisted(localId, content)
                    editReservations.remove(localId)
                }
            }
        }

    private suspend fun saveDraftLocked(
        localId: String,
        content: String,
        persistedContent: String = content
    ): Boolean {
        val note = noteRepository.get(localId) ?: return false
        if (note.readOnly && note.syncState != SyncState.READ_ONLY_CONFLICT) return false
        if (note.content == persistedContent) {
            editorDrafts.markPersisted(localId, content)
            if (note.syncState == SyncState.LOCALLY_MODIFIED ||
                note.syncState == SyncState.LOCALLY_CREATED
            ) {
                scheduleSync(note.accountId)
            }
            return true
        }
        val saved = noteRepository.updateDraft(
            localId,
            persistedContent,
            clock.instant().epochSecond
        )
        if (saved) {
            editorDrafts.markPersisted(localId, content)
            scheduleSync(note.accountId)
        }
        return saved
    }

    /** Persists an editing checkpoint without coupling the local save cadence to network work. */
    suspend fun checkpointDraft(localId: String, content: String): Boolean =
        editMutexes.getOrPut(localId, ::Mutex).withLock {
            // A checkpoint captured before a newer text callback must never overwrite that text.
            if (!editorDrafts.current(localId, content)) return@withLock true
            // A completed save may have cleaned this exact editor snapshot. Focus-loss or
            // periodic checkpoints must not put its raw trailing spaces back into storage.
            if (editorDrafts.persisted(localId, content)) return@withLock true
            val note = noteRepository.get(localId) ?: return@withLock false
            if (note.readOnly && note.syncState != SyncState.READ_ONLY_CONFLICT) {
                return@withLock false
            }
            if (note.content == content) {
                editorDrafts.markPersisted(localId, content)
                return@withLock true
            }
            noteRepository.updateDraft(
                localId,
                content,
                clock.instant().epochSecond
            ).also { saved ->
                if (saved) editorDrafts.markPersisted(localId, content)
            }
        }

    /**
     * Renames the file holding the note. When [updateHeading] is true the first Markdown heading
     * in the content is replaced to match the new title. The server sanitizes the name once more
     * and may append a suffix when the folder already holds that name, which [pushPending] then
     * adopts. An active editor supplies [draftContent] so the title and its latest source are
     * persisted together, and older autosave checkpoints cannot undo a heading replacement.
     */
    suspend fun renameNote(
        localId: String,
        title: String,
        updateHeading: Boolean = false,
        draftContent: String? = null
    ): Boolean = editMutexes.getOrPut(localId, ::Mutex).withLock {
        val note = noteRepository.get(localId) ?: return@withLock false
        if (note.readOnly) return@withLock false
        if (draftContent != null && !editorDrafts.current(localId, draftContent)) {
            return@withLock false
        }
        val sanitized = NoteNames.sanitize(title)
        if (sanitized.isEmpty() || sanitized == note.title) return@withLock false
        val source = draftContent ?: note.content
        val newContent = if (updateHeading) {
            NoteNames.replaceFirstHeading(source, sanitized)
        } else {
            source
        }
        val renamed = if (updateHeading || draftContent != null) {
            noteRepository.updateTitleAndContent(
                localId,
                sanitized,
                newContent,
                clock.instant().epochSecond
            )
        } else {
            noteRepository.updateTitle(localId, sanitized, clock.instant().epochSecond)
        }
        if (renamed) {
            if (draftContent != null) {
                editorDrafts.replaceWithPersisted(localId, newContent)
                editReservations.remove(localId)
            }
            scheduleSync(note.accountId)
        }
        renamed
    }

    suspend fun setFavorite(localId: String, favorite: Boolean): Boolean =
        editMutexes.getOrPut(localId, ::Mutex).withLock {
            val note = noteRepository.get(localId) ?: return@withLock false
            val changed = noteRepository.updateFavorite(localId, favorite)
            if (changed) scheduleSync(note.accountId)
            changed
        }

    suspend fun transferNotes(
        accountId: String,
        localIds: List<String>,
        category: String,
        copy: Boolean
    ): Int {
        if (!settings.useSubfolders(accountId).value || localIds.isEmpty()) return 0
        val changed = accountMutex(accountId).withLock {
            noteRepository.transferNotes(
                accountId,
                localIds,
                category,
                copy,
                clock.instant().epochSecond
            )
        }
        if (changed > 0) scheduleSync(accountId)
        return changed
    }

    /** Copies each note beside itself, so this works with and without subfolders. */
    suspend fun duplicateNotes(accountId: String, localIds: List<String>): Int {
        if (localIds.isEmpty()) return 0
        val changed = accountMutex(accountId).withLock {
            noteRepository.duplicateNotes(accountId, localIds, clock.instant().epochSecond)
        }
        if (changed > 0) scheduleSync(accountId)
        return changed
    }

    /** Folders created in the app without notes, and folder changes not synchronized yet. */
    fun noteFolderChanges(accountId: String): StateFlow<NoteFolderChanges> =
        settings.noteFolderChanges(accountId)

    /**
     * Creates an empty folder. It is listed right away and created in the note folder by the next
     * synchronization, so QOwnNotes desktop sees it too. Returns the created folder's path.
     */
    suspend fun createFolder(accountId: String, path: String): String? {
        val folder = NoteCategories.normalize(path)
        if (folder.isEmpty() || NoteCategories.isInternal(folder)) return null
        accountMutex(accountId).withLock {
            accountRepository.get(accountId) ?: return null
            settings.updateNoteFolderChanges(accountId) { it.created(folder) }
        }
        scheduleSync(accountId, 0)
        return folder
    }

    /**
     * Renames the last segment of folder [from] to [newName] by moving every note at and below it,
     * atomically on the device. A note that cannot be moved, such as an unresolved conflict or a
     * read-only note, blocks the entire rename instead of leaving the folder split.
     */
    suspend fun renameFolder(accountId: String, from: String, newName: String): FolderRenameResult {
        val name = NoteCategories.normalize(newName)
        if (from.isEmpty() || name.isEmpty() || '/' in name) return FolderRenameResult.Invalid
        val to = NoteFolders.join(NoteFolders.parent(from), name)
        if (NoteCategories.isInternal(to) || NoteFolders.key(to) == NoteFolders.key(from)) {
            return FolderRenameResult.Invalid
        }
        val result = accountMutex(accountId).withLock {
            val notes = noteRepository.observeNotes(accountId).first()
            val tree = NoteFolders.tree(
                notes.map(NoteListItem::category),
                nestedFolders(accountId),
                settings.noteFolderChanges(accountId).value.emptyFolders
            )
            val folder = tree.find(from) ?: return@withLock FolderRenameResult.Invalid
            if (tree.find(to) != null) return@withLock FolderRenameResult.AlreadyExists
            val moving = notes.filter { NoteFolders.isWithin(it.category, from) }
            val blocked = moving.count { !it.isMovable }
            if (blocked > 0) return@withLock FolderRenameResult.Blocked(blocked)
            if (moving.isNotEmpty()) {
                val changed = noteRepository.recategorizeNotes(
                    accountId,
                    moving.associate { it.localId to NoteFolders.moved(it.category, from, to)!! }
                )
                if (changed == 0) return@withLock FolderRenameResult.Blocked(moving.size)
            }
            settings.updateNoteFolderChanges(accountId) {
                it.renamed(folder.path, to, folder.subtreePaths())
            }
            FolderRenameResult.Renamed(to)
        }
        if (result is FolderRenameResult.Renamed) scheduleSync(accountId, 0)
        return result
    }

    /**
     * Moves every note at and below folder [path] to the trash and removes the folder. Returns the
     * number of notes moved to the trash.
     */
    suspend fun deleteFolder(accountId: String, path: String): Int {
        if (path.isEmpty()) return 0
        val deleted = accountMutex(accountId).withLock {
            val notes = noteRepository.observeNotes(accountId).first()
            val tree = NoteFolders.tree(
                notes.map(NoteListItem::category),
                nestedFolders(accountId),
                settings.noteFolderChanges(accountId).value.emptyFolders
            )
            val folder = tree.find(path) ?: return@withLock 0
            val ids = notes.filter { NoteFolders.isWithin(it.category, path) }.map { it.localId }
            if (ids.isNotEmpty()) {
                noteRepository.moveToTrash(accountId, ids)
                pruneSharedFiles(accountId)
            }
            settings.updateNoteFolderChanges(accountId) {
                it.deleted(folder.path, folder.subtreePaths())
            }
            ids.size
        }
        scheduleSync(accountId, 0)
        return deleted
    }

    /**
     * Makes the folder changes recorded in the app in the note folder: creates new folders, then
     * removes those that renaming or deleting left behind, once nothing is left in them. A failure
     * that may pass keeps the change for the next synchronization.
     */
    private suspend fun synchronizeFolderChanges(accountId: String) {
        val account = accountRepository.get(accountId) ?: return
        val backend = folderBackendFor(account) ?: return
        val categories = noteRepository.observeNotes(accountId).first()
            .map(NoteListItem::category)
        val changes = settings.updateNoteFolderChanges(accountId) { it.withNotes(categories) }
        if (changes.pendingCreations.isEmpty() && changes.pendingRemovals.isEmpty()) return
        for (path in changes.creationOrder()) {
            if (!applyFolderChange(accountId) { backend.createFolder(account, path) }) return
            settings.updateNoteFolderChanges(accountId) { current ->
                current.copy(
                    pendingCreations = current.pendingCreations.filterNot {
                        NoteFolders.key(it) == NoteFolders.key(path)
                    }
                )
            }
        }
        for (path in changes.removalOrder()) {
            val current = settings.noteFolderChanges(accountId).value
            // A folder that holds notes again, or was created again, is in use and stays.
            val inUse = categories.any { NoteFolders.isWithin(it, path) } ||
                current.emptyFolders.any { NoteFolders.isWithin(it, path) }
            if (!inUse &&
                !applyFolderChange(accountId) { backend.removeEmptyFolder(account, path) }
            ) {
                return
            }
            settings.updateNoteFolderChanges(accountId) { latest ->
                latest.copy(
                    pendingRemovals = latest.pendingRemovals.filterNot {
                        NoteFolders.key(it) == NoteFolders.key(path)
                    }
                )
            }
        }
    }

    /**
     * Runs one folder change. Returns `false` to keep it for later when the failure may pass;
     * any other failure is recorded and the change dropped, since folders are only a convenience
     * that notes recreate as needed.
     */
    private suspend fun applyFolderChange(accountId: String, change: suspend () -> Unit): Boolean =
        try {
            change()
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: BackendException) {
            recordSyncDiagnosticSafely(accountId, SyncDiagnosticSource.ACCOUNT, error)
            error !is BackendException.Retryable &&
                error !is BackendException.Authentication &&
                error !is BackendException.AuthorizationRequired &&
                error !is BackendException.AccountRemoved &&
                error !is BackendException.FilesAppUnavailable &&
                error !is BackendException.InsufficientStorage
        } catch (error: Exception) {
            recordSyncDiagnosticSafely(accountId, SyncDiagnosticSource.ACCOUNT, error)
            true
        }

    private fun folderBackendFor(account: Account): NoteFolderBackend? =
        if (account.isLocalFolder) localFolderBackend else folderBackend

    fun cacheDraft(localId: String, content: String) {
        editorDrafts.cache(localId, content)
    }

    fun draft(localId: String, persistedContent: String): String =
        editorDrafts.restore(localId, persistedContent)

    fun saveDraftInBackground(localId: String, content: String) {
        applicationScope.launch { saveDraft(localId, content) }
    }

    fun checkpointDraftInBackground(localId: String, content: String) {
        applicationScope.launch { checkpointDraft(localId, content) }
    }

    suspend fun retryNote(localId: String) {
        val note = noteRepository.get(localId) ?: return
        if (noteRepository.retry(localId)) scheduleSync(note.accountId, 0)
    }

    suspend fun noteConflict(localId: String): NoteConflict? {
        pushStore.conflict(localId)?.let { return it }
        val accountId = noteRepository.get(localId)?.accountId ?: return null
        return accountMutex(accountId).withLock {
            pushStore.conflict(localId)?.let { return@withLock it }
            val note = noteRepository.get(localId) ?: return@withLock null
            if (note.syncState !in setOf(SyncState.CONFLICT, SyncState.READ_ONLY_CONFLICT)) {
                return@withLock null
            }
            val account = accountRepository.get(accountId) ?: return@withLock null
            val remote = accountBackend.get(account, requireNotNull(note.remoteId))
            if (!pushStore.captureConflict(localId, note.localRevision, remote)) {
                return@withLock null
            }
            pushStore.conflict(localId)
        }
    }

    suspend fun resolveNoteConflict(
        localId: String,
        expectedRevision: Long,
        expectedRemoteEtag: String,
        keepLocalCopy: Boolean,
        merge: Boolean = false
    ): Boolean {
        val accountId = noteRepository.get(localId)?.accountId ?: return false
        return accountMutex(accountId).withLock {
            val note = noteRepository.get(localId) ?: return@withLock false
            if (
                note.syncState !in setOf(SyncState.CONFLICT, SyncState.READ_ONLY_CONFLICT) ||
                note.localRevision != expectedRevision
            ) {
                return@withLock false
            }
            val conflict = pushStore.conflict(localId) ?: return@withLock false
            if (conflict.remote.etag != expectedRemoteEtag) return@withLock false
            val merged = if (merge) {
                mergeNoteConflict(conflict).takeIf { it.isClean }?.merged
                    ?: return@withLock false
            } else {
                null
            }
            val copyFields = when {
                merge && conflict.remote.readOnly -> merged
                keepLocalCopy -> org.qownnotes.mobile.core.MergedNoteFields(
                    note.title,
                    note.content,
                    note.category,
                    note.favorite
                )
                else -> null
            }
            val localCopy = copyFields?.let { fields ->
                note.copy(
                    localId = UUID.randomUUID().toString(),
                    remoteId = null,
                    title = NoteNames.sanitize("${fields.title.take(95)} (local conflict copy)"),
                    content = fields.content,
                    category = fields.category,
                    modifiedAtEpochSeconds = maxOf(
                        note.modifiedAtEpochSeconds,
                        conflict.remote.modifiedAtEpochSeconds ?: 0,
                        clock.instant().epochSecond
                    ),
                    remoteEtag = null,
                    readOnly = false,
                    favorite = fields.favorite,
                    syncState = SyncState.LOCALLY_CREATED,
                    lastSyncedTitle = null,
                    lastSyncedContent = null,
                    lastSyncedCategory = null,
                    lastSyncedFavorite = null,
                    lastSyncError = null,
                    localRevision = 0
                )
            }
            pushStore.resolveConflict(
                localId,
                expectedRevision,
                expectedRemoteEtag,
                clock.instant().epochSecond,
                merged.takeUnless { conflict.remote.readOnly },
                localCopy
            ).also { resolved ->
                if (resolved) {
                    val resolvedNote = noteRepository.get(localId) ?: return@also
                    editorDrafts.replaceWithPersisted(localId, resolvedNote.content)
                    editReservations.remove(localId)
                    clearNoteSyncDiagnostic(localId)
                    if (localCopy != null || resolvedNote.syncState == SyncState.LOCALLY_MODIFIED) {
                        scheduleSync(accountId, 0)
                    }
                }
            }
        }
    }

    suspend fun resolveRemoteMissing(localId: String, recreate: Boolean): Boolean {
        val note = noteRepository.get(localId) ?: return false
        return accountMutex(note.accountId).withLock {
            val current = noteRepository.get(localId) ?: return@withLock false
            if (current.syncState != SyncState.REMOTE_MISSING) return@withLock false
            pushStore.resolveRemoteMissing(
                localId,
                current.localRevision,
                recreate
            ).also { resolved ->
                if (resolved) {
                    editorDrafts.remove(listOf(localId))
                    editReservations.remove(localId)
                    clearNoteSyncDiagnostic(localId)
                    if (recreate) scheduleSync(current.accountId, 0)
                }
            }
        }
    }

    suspend fun moveNotesToTrash(accountId: String, localIds: List<String>) {
        if (localIds.isEmpty()) return
        accountMutex(accountId).withLock {
            noteRepository.moveToTrash(accountId, localIds)
            pruneSharedFiles(accountId)
        }
        scheduleSync(accountId, 0)
    }

    suspend fun noteVersions(localId: String): List<RemoteNoteVersion> {
        val accountId = noteRepository.get(localId)?.accountId ?: error("The note no longer exists")
        return accountMutex(accountId).withLock {
            val note = noteRepository.get(localId) ?: error("The note no longer exists")
            val account = accountRepository.get(accountId) ?: error("The account no longer exists")
            requireArchiveBackend(account).versions(account, note)
        }
    }

    suspend fun restoreNoteVersion(localId: String, version: RemoteNoteVersion): Boolean =
        replaceNoteContent(localId, version.content)

    suspend fun trashedNotes(accountId: String, categories: Set<String>): List<TrashedNote> =
        accountMutex(accountId).withLock {
            val account = accountRepository.get(accountId) ?: error("The account no longer exists")
            requireArchiveBackend(account).trashedNotes(account, categories)
        }

    suspend fun restoreTrashedNote(accountId: String, note: TrashedNote) {
        accountMutex(accountId).withLock {
            val account = accountRepository.get(accountId) ?: error("The account no longer exists")
            requireArchiveBackend(account).restoreTrashedNote(account, note)
            refreshLocked(accountId, propagateFailure = true)
        }
    }

    suspend fun emptyLocalTrash(accountId: String, entryIds: Set<String>): List<TrashedNote> =
        accountMutex(accountId).withLock {
            val account = accountRepository.get(accountId) ?: error("The account no longer exists")
            check(account.isLocalFolder)
            localFolderBackend.emptyTrash(account, entryIds)
            localFolderBackend.trashedNotes(account, emptySet())
        }

    /** Whether the account's categories nest, so the note list can offer a folder tree. */
    fun nestedFolders(accountId: String): Boolean = if (isLocalFolderAccountId(accountId)) {
        localFolderBackend.capabilities.nestedCategories
    } else {
        backend.capabilities.nestedCategories
    }

    /** Whether the account backend can create Nextcloud Deck cards at all. */
    fun supportsNextcloudDeck(accountId: String): Boolean =
        deckBackend != null && !isLocalFolderAccountId(accountId)

    /** Whether the account keeps earlier versions of its notes. */
    fun supportsNoteVersions(accountId: String): Boolean = !isLocalFolderAccountId(accountId)

    /** Whether the account's server can change where its notes are stored. */
    fun supportsNoteSettings(accountId: String): Boolean =
        noteSettingsBackend != null && !isLocalFolderAccountId(accountId)

    /**
     * Whether the account's server supports Nextcloud Deck, as last detected. Starts from the
     * stored result so the editor can offer Deck offline; see [refreshDeckAvailability].
     */
    fun nextcloudDeckAvailable(accountId: String): StateFlow<Boolean> =
        if (supportsNextcloudDeck(accountId)) {
            settings.nextcloudDeckAvailable(accountId)
        } else {
            MutableStateFlow(false).asStateFlow()
        }

    /**
     * Asks the server once per application run whether it supports Deck and stores the answer.
     * A failed check, for example while offline, keeps the stored answer and is retried later.
     */
    suspend fun refreshDeckAvailability(accountId: String) {
        if (!supportsNextcloudDeck(accountId)) return
        val backend = deckBackend ?: return
        if (!deckChecks.add(accountId)) return
        try {
            val account = accountRepository.get(accountId)
            if (account == null) {
                deckChecks.remove(accountId)
                return
            }
            settings.setNextcloudDeckAvailable(accountId, backend.supportsDeck(account))
        } catch (cancelled: CancellationException) {
            deckChecks.remove(accountId)
            throw cancelled
        } catch (_: Exception) {
            deckChecks.remove(accountId)
        }
    }

    // Deck requests do not read or write notes, so they do not wait for the account's
    // synchronization lock; a long sync must not block the card dialog.
    suspend fun deckBoards(accountId: String): List<DeckBoard> {
        val account = accountRepository.get(accountId) ?: error("The account no longer exists")
        return requireDeckBackend().deckBoards(account)
    }

    /**
     * Creates a card in [target], remembers that list for the account's next card, and returns
     * the Markdown link to insert into the note.
     */
    suspend fun createDeckCard(
        accountId: String,
        target: DeckStackTarget,
        card: DeckCardDraft
    ): String {
        require(NextcloudDeck.isValidCardTitle(card.title)) {
            application.getString(
                R.string.deck_card_title_invalid,
                NextcloudDeck.MAX_CARD_TITLE_LENGTH
            )
        }
        val account = accountRepository.get(accountId) ?: error("The account no longer exists")
        val created = requireDeckBackend().createDeckCard(account, target, card)
        settings.setNextcloudDeckTarget(accountId, target)
        return NextcloudDeck.cardMarkdownLink(account.serverUrl, created)
    }

    suspend fun deckCard(accountId: String, link: DeckCardLink): DeckCardDetails {
        val account = accountRepository.get(accountId) ?: error("The account no longer exists")
        return requireDeckBackend().deckCard(account, link)
    }

    suspend fun deckBrowseBoards(accountId: String): List<DeckBoard> {
        val account = accountRepository.get(accountId) ?: error("The account no longer exists")
        return requireDeckBackend().deckBrowseBoards(account)
    }

    suspend fun deckCards(
        accountId: String,
        target: DeckStackTarget,
        includeArchived: Boolean
    ): List<DeckCardDetails> {
        val account = accountRepository.get(accountId) ?: error("The account no longer exists")
        return requireDeckBackend().deckCards(account, target, includeArchived)
    }

    suspend fun archiveDeckCard(accountId: String, original: DeckCardDetails) {
        val account = accountRepository.get(accountId) ?: error("The account no longer exists")
        requireDeckBackend().archiveDeckCard(account, original)
    }

    suspend fun setDeckCardDone(
        accountId: String,
        original: DeckCardDetails,
        draft: DeckCardDraft,
        done: Boolean
    ): DeckCardDoneResult {
        val account = accountRepository.get(accountId) ?: error("The account no longer exists")
        return requireDeckBackend().setDeckCardDone(account, original, draft, done)
    }

    suspend fun deleteDeckCard(accountId: String, original: DeckCardDetails) {
        val account = accountRepository.get(accountId) ?: error("The account no longer exists")
        requireDeckBackend().deleteDeckCard(account, original)
    }

    suspend fun updateDeckCard(
        accountId: String,
        original: DeckCardDetails,
        draft: DeckCardDraft
    ): DeckCardDetails {
        val account = accountRepository.get(accountId) ?: error("The account no longer exists")
        return requireDeckBackend().updateDeckCard(account, original, draft)
    }

    /** Whether the account backend can create public links to notes. */
    fun supportsNoteSharing(accountId: String): Boolean =
        shareBackend != null && !isLocalFolderAccountId(accountId)

    // Like Deck requests, sharing requests never read or write note content, so they do not wait
    // for the account's synchronization lock.
    suspend fun noteShare(localId: String): NoteShareStatus = withSharedNote(localId) { a, n ->
        requireShareBackend().noteShare(a, n)
    }

    suspend fun createNoteShare(localId: String, password: String?): NoteShare =
        withSharedNote(localId) { account, note ->
            requireShareBackend().createNoteShare(account, note, password)
        }

    suspend fun updateNoteShare(
        localId: String,
        share: NoteShare,
        change: NoteShareChange
    ): NoteShare = withSharedNote(localId) { account, _ ->
        requireShareBackend().updateNoteShare(account, share, change)
    }

    suspend fun deleteNoteShare(localId: String, share: NoteShare) =
        withSharedNote(localId) { account, _ ->
            requireShareBackend().deleteNoteShare(account, share)
        }

    private suspend fun <T> withSharedNote(
        localId: String,
        block: suspend (Account, Note) -> T
    ): T {
        val note = noteRepository.get(localId) ?: error("The note no longer exists")
        if (note.remoteId == null) {
            throw BackendException.FeatureUnavailable(
                application.getString(R.string.share_note_not_synced)
            )
        }
        val account = accountRepository.get(note.accountId)
            ?: error("The account no longer exists")
        return block(account, note)
    }

    private fun scheduleSync(accountId: String, delayMillis: Long = 1_500) {
        syncScheduler.schedule(accountId, delayMillis)
    }

    private suspend fun refreshLocked(
        accountId: String,
        propagateFailure: Boolean = false
    ): SyncOutcome {
        settings.recordRefreshAttempt(accountId, clock.millis())
        updateSyncState(accountId, SyncUiState.Refreshing)
        val outcome = try {
            syncCoordinator.synchronize(accountId)
        } catch (error: CancellationException) {
            updateSyncState(accountId, SyncUiState.Idle)
            throw error
        }
        when (outcome) {
            SyncOutcome.Success -> {
                pruneSharedFiles(accountId)
                synchronizeFolderChanges(accountId)
                updateSyncState(accountId, SyncUiState.Idle)
            }
            is SyncOutcome.RetryableFailure -> reportSyncFailure(accountId, outcome.error)
            is SyncOutcome.UserActionRequired -> reportSyncFailure(accountId, outcome.error)
            is SyncOutcome.PermanentFailure -> reportSyncFailure(accountId, outcome.error)
        }
        if (propagateFailure && outcome is SyncOutcome.RetryableFailure) throw outcome.error
        if (propagateFailure && outcome is SyncOutcome.UserActionRequired) throw outcome.error
        if (propagateFailure && outcome is SyncOutcome.PermanentFailure) throw outcome.error
        return outcome
    }

    private suspend fun reportSyncFailure(accountId: String, error: Throwable) {
        val message = error.message ?: application.getString(R.string.sync_failed)
        recordSyncDiagnosticSafely(accountId, SyncDiagnosticSource.ACCOUNT, error)
        updateSyncState(
            accountId,
            if (error is Exception) {
                error.toSyncUiState(message)
            } else {
                SyncUiState.Failed(message, error.toSyncDiagnosticText())
            }
        )
    }

    private suspend fun recordNoteSyncDiagnostic(localId: String, error: Throwable) {
        mutableNoteSyncDiagnostics.update { it + (localId to error.toSyncDiagnosticText()) }
        try {
            noteRepository.get(localId)?.let { note ->
                recordSyncDiagnosticSafely(note.accountId, SyncDiagnosticSource.NOTE, error)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            android.util.Log.w("QOwnNotes", "Could not persist synchronization diagnostics")
        }
    }

    private fun clearNoteSyncDiagnostic(localId: String) {
        mutableNoteSyncDiagnostics.update { it - localId }
    }

    private suspend fun recordSyncDiagnosticSafely(
        accountId: String,
        source: SyncDiagnosticSource,
        error: Throwable
    ) {
        try {
            if (accountRepository.get(accountId) == null) return
            syncDiagnosticRepository.record(
                SyncDiagnostic(
                    accountId = accountId,
                    occurredAtEpochSeconds = clock.instant().epochSecond,
                    source = source,
                    category = error.syncDiagnosticCategory(),
                    // Arbitrary exception messages can contain private user data that cannot be
                    // reliably recognized. Keep only the useful exception type chain on disk.
                    details = error.toSyncDiagnosticTypeChain()
                )
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            android.util.Log.w("QOwnNotes", "Could not persist synchronization diagnostics")
        }
    }

    suspend fun syncDiagnosticReport(): String {
        val diagnostics = syncDiagnosticRepository.list()
        val apiVersions = accountRepository.observeAccounts().first().mapNotNull(
            Account::apiVersion
        )
            .distinct().sorted()
        return buildSyncDiagnosticReport(
            appVersion = application.packageManager
                .getPackageInfo(application.packageName, 0).versionName.orEmpty(),
            commit = BuildConfig.GIT_COMMIT,
            androidVersion = android.os.Build.VERSION.RELEASE,
            androidApi = android.os.Build.VERSION.SDK_INT,
            device = listOf(android.os.Build.MANUFACTURER, android.os.Build.MODEL)
                .filter(String::isNotBlank).joinToString(" "),
            notesApiVersions = apiVersions,
            diagnostics = diagnostics
        )
    }

    suspend fun clearSyncDiagnostics() = syncDiagnosticRepository.clear()

    fun beginAccountImport() {
        mutableImportState.value = SyncUiState.Refreshing
    }

    fun reportImportError(error: Throwable) {
        mutableImportState.value = SyncUiState.Failed(
            if (error is BackendException.NotesAppMissing) {
                application.getString(R.string.account_import_notes_app_missing)
            } else {
                error.message ?: application.getString(R.string.account_import_failed)
            }
        )
    }

    fun cancelAccountImport() {
        mutableImportState.value = SyncUiState.Idle
    }

    private fun updateSyncState(accountId: String, state: SyncUiState) {
        mutableSyncStates.update { it + (accountId to state) }
    }

    private fun accountMutex(accountId: String): Mutex = refreshMutexes.getOrPut(accountId, ::Mutex)

    private data class EditReservation(
        val content: String,
        val revision: Long,
        val syncState: SyncState
    )

    private fun backendFor(account: Account): NoteBackend =
        if (account.isLocalFolder) localFolderBackend else backend

    private fun tagSynchronizerFor(accountId: String): NoteTagSynchronizer? =
        if (isLocalFolderAccountId(accountId)) localTagSynchronizer else tagSynchronizer

    /** Local folders keep media at their top level; a server keeps them below its notes path. */
    private suspend fun mediaNotesPath(account: Account): String = if (account.isLocalFolder) {
        ""
    } else {
        requireNoteSettingsBackend(
            account
        ).settings(account).notesPath
    }

    /** Reads an image or attachment that a local-folder note links to. Blocks. */
    private fun readLocalAttachment(url: String, accountId: String): java.io.InputStream? {
        val (remoteId, path) = parseAttachmentUrl(url) ?: return null
        val account = kotlinx.coroutines.runBlocking { accountRepository.get(accountId) }
            ?.takeIf(Account::isLocalFolder) ?: return null
        return localFolderBackend.readAttachment(account, remoteId, path)
            ?.let(::ByteArrayInputStream)
    }

    private fun requireArchiveBackend(account: Account): NoteArchiveBackend =
        (if (account.isLocalFolder) localFolderBackend else archiveBackend)
            ?: throw BackendException.FeatureUnavailable(
                application.getString(R.string.backend_no_archive)
            )

    private fun requireNoteFolderDiscoveryBackend(account: Account): NoteFolderDiscoveryBackend =
        noteFolderDiscoveryBackend?.takeUnless { account.isLocalFolder }
            ?: throw BackendException.FeatureUnavailable(
                application.getString(R.string.backend_no_note_settings)
            )

    private fun requireNoteSettingsBackend(account: Account): NoteSettingsBackend =
        noteSettingsBackend?.takeUnless { account.isLocalFolder }
            ?: throw BackendException.FeatureUnavailable(
                application.getString(R.string.backend_no_note_settings)
            )

    private fun requireNoteMediaBackend(account: Account): NoteMediaBackend =
        (if (account.isLocalFolder) localFolderBackend else mediaBackend)
            ?: throw BackendException.FeatureUnavailable(
                application.getString(R.string.backend_no_image_uploads)
            )

    private fun requireDeckBackend(): NoteDeckBackend = deckBackend
        ?: throw BackendException.FeatureUnavailable(
            application.getString(R.string.backend_no_deck)
        )

    private fun requireShareBackend(): NoteShareBackend = shareBackend
        ?: throw BackendException.FeatureUnavailable(
            application.getString(R.string.backend_no_sharing)
        )
}

/** Cache folder for images while they are shrunk. */
private const val SHRINKING_DIRECTORY = "shrinking-images"

/** Formats a camera photo can be attached in; anything else is attached as the camera's JPEG. */
private val CAMERA_PHOTO_TYPES = setOf(ImageShrinker.JPEG, ImageShrinker.WEBP)

/** Marks an attachment request of a local-folder account, which the folder serves itself. */
private const val LOCAL_ATTACHMENT_ACCOUNT_PREFIX = "local-folder-attachments:"

/** The account name the Markdown renderer passes back when it loads one of the note's images. */
internal fun Account.attachmentAccountName(): String =
    if (isLocalFolder) LOCAL_ATTACHMENT_ACCOUNT_PREFIX + id else ssoAccountName

/** Splits an attachment request URL into its note ID and the link inside the note. */
internal fun parseAttachmentUrl(url: String): Pair<Long, String>? {
    val path = url.substringBefore('?')
    val remoteId = path.substringAfterLast('/').toLongOrNull() ?: return null
    val link = url.substringAfter('?', "").split('&')
        .firstOrNull { it.startsWith("path=") }
        ?.removePrefix("path=")
        ?.let { java.net.URLDecoder.decode(it, java.nio.charset.StandardCharsets.UTF_8.name()) }
        ?: return null
    return remoteId to link
}

private fun localFolderFiles(context: Context, account: Account): NoteFolderFiles {
    val uri = android.net.Uri.parse(requireNotNull(account.localFolderUri))
    return if (uri.scheme == android.content.ContentResolver.SCHEME_FILE) {
        DirectoryNoteFolderFiles(java.io.File(requireNotNull(uri.path)))
    } else {
        DocumentTreeNoteFolderFiles(context.contentResolver, uri)
    }
}

private fun SingleSignOnAccount.displayName(): String =
    "$userId @ ${url.removePrefix("https://").trimEnd('/')}"

fun SingleSignOnAccount.localAccountId(): String =
    UUID.nameUUIDFromBytes(name.toByteArray()).toString()

private fun fetchAttachment(
    url: String,
    accountName: String,
    context: Context
): java.io.InputStream? {
    return try {
        val ssoAccount = AccountImporter.getSingleSignOnAccount(context, accountName)
            ?: return null
        val gson = GsonBuilder().create()
        val api = NextcloudAPI(context, ssoAccount, gson)
        // The SSO library resolves relative paths against the account's server URL.
        // Read the full response body eagerly because closing the API invalidates the stream.
        val bytes = try {
            // Split path and query string manually to avoid Uri.parse issues with relative URLs.
            val queryIndex = url.indexOf('?')
            val path = if (queryIndex >= 0) url.substring(0, queryIndex) else url
            val queryString = if (queryIndex >= 0) url.substring(queryIndex + 1) else ""
            val queryParams = queryString.split('&')
                .filter { it.isNotBlank() }
                .map { param ->
                    val eq = param.indexOf('=')
                    if (eq >= 0) {
                        com.nextcloud.android.sso.QueryParam(
                            java.net.URLDecoder.decode(
                                param.substring(0, eq),
                                java.nio.charset.StandardCharsets.UTF_8.name()
                            ),
                            java.net.URLDecoder.decode(
                                param.substring(eq + 1),
                                java.nio.charset.StandardCharsets.UTF_8.name()
                            )
                        )
                    } else {
                        com.nextcloud.android.sso.QueryParam(param, "")
                    }
                }
            val request = NextcloudRequest.Builder()
                .setMethod("GET")
                .setUrl(path)
                .setParameter(queryParams)
                .build()
            val response = api.performNetworkRequestV2(request)
            val body = response.body
            body?.use { stream ->
                stream.readBytes()
            }
        } finally {
            api.close()
        }
        bytes?.let { java.io.ByteArrayInputStream(it) }
    } catch (error: Exception) {
        android.util.Log.w("QOwnNotes", "Failed to fetch attachment: $url", error)
        null
    }
}

private fun Account.matches(ssoAccount: SingleSignOnAccount): Boolean =
    ssoAccountName == ssoAccount.name &&
        userId == ssoAccount.userId &&
        serverUrl.trimEnd('/') == ssoAccount.url.trimEnd('/')

private fun Exception.toSyncUiState(message: String): SyncUiState = when (this) {
    is BackendException.Authentication, is BackendException.AuthorizationRequired ->
        SyncUiState.AuthenticationRequired(message)
    is BackendException.AccountRemoved -> SyncUiState.AccountRemoved(message)
    else -> SyncUiState.Failed(message, toSyncDiagnosticText())
}

internal fun Throwable.toSyncDiagnosticText(): String {
    val diagnostics = buildList {
        val seen = java.util.Collections.newSetFromMap(
            java.util.IdentityHashMap<Throwable, Boolean>()
        )
        var current: Throwable? = this@toSyncDiagnosticText
        var depth = 0
        while (current != null && depth < MAX_DIAGNOSTIC_CAUSES && seen.add(current)) {
            val prefix = if (depth == 0) "" else "Caused by: "
            val message = current.message?.sanitizeDiagnosticText()?.trim().orEmpty()
            add(prefix + current.javaClass.name + if (message.isEmpty()) "" else ": $message")
            current = current.cause
            depth++
        }
        if (current != null) add("Caused by: <additional causes omitted>")
    }.joinToString("\n")
    return if (diagnostics.length <= MAX_DIAGNOSTIC_LENGTH) {
        diagnostics
    } else {
        diagnostics.take(MAX_DIAGNOSTIC_LENGTH - 14) + "\n<truncated>"
    }
}

internal fun Throwable.toSyncDiagnosticTypeChain(): String = buildList {
    val seen = java.util.Collections.newSetFromMap(
        java.util.IdentityHashMap<Throwable, Boolean>()
    )
    var current: Throwable? = this@toSyncDiagnosticTypeChain
    var depth = 0
    while (current != null && depth < MAX_DIAGNOSTIC_CAUSES && seen.add(current)) {
        add((if (depth == 0) "" else "Caused by: ") + current.javaClass.name)
        current = current.cause
        depth++
    }
    if (current != null) add("Caused by: <additional causes omitted>")
}.joinToString("\n")

internal fun buildSyncDiagnosticReport(
    appVersion: String,
    commit: String,
    androidVersion: String,
    androidApi: Int,
    device: String,
    notesApiVersions: List<String>,
    diagnostics: List<SyncDiagnostic>
): String = buildString {
    appendLine("QOwnNotes Mobile diagnostic report")
    appendLine("Generated: ${Instant.now()}")
    appendLine("App: $appVersion (${commit.take(7)})")
    appendLine("Android: $androidVersion (API $androidApi)")
    appendLine("Device: $device")
    appendLine("Notes API: ${notesApiVersions.ifEmpty { listOf("unknown") }.joinToString()}")
    appendLine("Telemetry: disabled; this report is only shared by explicit user action")
    appendLine()
    if (diagnostics.isEmpty()) {
        appendLine("No synchronization diagnostics have been recorded.")
    } else {
        diagnostics.forEachIndexed { index, diagnostic ->
            if (index > 0) appendLine()
            appendLine("[${Instant.ofEpochSecond(diagnostic.occurredAtEpochSeconds)}]")
            appendLine("Scope: ${diagnostic.source.name.lowercase()}")
            appendLine("Category: ${diagnostic.category}")
            appendLine(diagnostic.details)
        }
    }
}.trimEnd()

private fun Throwable.syncDiagnosticCategory(): String = when (this) {
    is BackendException.Retryable -> "Connectivity"
    is BackendException.Authentication -> "Authentication"
    is BackendException.AuthorizationRequired -> "Authorization"
    is BackendException.AccountRemoved -> "Account removed"
    is BackendException.Permission -> "Permission"
    is BackendException.Conflict -> "Conflict"
    is BackendException.RemoteMissing -> "Remote note missing"
    is BackendException.InsufficientStorage -> "Storage"
    is BackendException.Protocol -> "Protocol"
    else -> "Unexpected failure"
}

private fun String.sanitizeDiagnosticText(): String {
    val printable = filter { it == '\n' || it == '\t' || !Character.isISOControl(it) }
    return DIAGNOSTIC_NAMED_SECRET.replace(
        DIAGNOSTIC_BEARER_SECRET.replace(printable, "Bearer <redacted>")
    ) {
        "${it.groupValues[1]}${it.groupValues[2]}<redacted>"
    }
}

private val DIAGNOSTIC_NAMED_SECRET = Regex(
    "(?i)\\b(authorization|cookie|set-cookie|access[_-]?token|refresh[_-]?token|" +
        "requesttoken|password|passwd|secret|session(?:id)?|api[_-]?key)" +
        "(\\s*[:=]\\s*)(?:\\\"[^\\\"]*\\\"|'[^']*'|[^\\s,;]+)"
)
private val DIAGNOSTIC_BEARER_SECRET = Regex("(?i)Bearer\\s+[^\\s,;]+")
private const val MAX_DIAGNOSTIC_CAUSES = 8
private const val MAX_DIAGNOSTIC_LENGTH = 8_192
