package org.qownnotes.mobile

import android.app.Activity
import android.content.Intent
import androidx.room.Room
import com.nextcloud.android.sso.model.SingleSignOnAccount
import java.util.ArrayDeque
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.qownnotes.mobile.core.Account
import org.qownnotes.mobile.core.BackendCapabilities
import org.qownnotes.mobile.core.BackendException
import org.qownnotes.mobile.core.DeckBoard
import org.qownnotes.mobile.core.DeckCard
import org.qownnotes.mobile.core.DeckCardDetails
import org.qownnotes.mobile.core.DeckCardDoneResult
import org.qownnotes.mobile.core.DeckCardDraft
import org.qownnotes.mobile.core.DeckCardLink
import org.qownnotes.mobile.core.DeckStack
import org.qownnotes.mobile.core.DeckStackTarget
import org.qownnotes.mobile.core.ImageShrinkSettings
import org.qownnotes.mobile.core.InsertDateFormats
import org.qownnotes.mobile.core.Note
import org.qownnotes.mobile.core.NoteArchiveBackend
import org.qownnotes.mobile.core.NoteBackend
import org.qownnotes.mobile.core.NoteDeckBackend
import org.qownnotes.mobile.core.NoteFolderCandidates
import org.qownnotes.mobile.core.NoteFolderDiscovery
import org.qownnotes.mobile.core.NoteFolderDiscoveryBackend
import org.qownnotes.mobile.core.NoteSettings
import org.qownnotes.mobile.core.NoteSettingsBackend
import org.qownnotes.mobile.core.NoteShare
import org.qownnotes.mobile.core.NoteShareBackend
import org.qownnotes.mobile.core.NoteShareChange
import org.qownnotes.mobile.core.NoteShareStatus
import org.qownnotes.mobile.core.NoteSharing
import org.qownnotes.mobile.core.NoteSharingPolicy
import org.qownnotes.mobile.core.PhotoResolution
import org.qownnotes.mobile.core.PullCheckpoint
import org.qownnotes.mobile.core.PullResult
import org.qownnotes.mobile.core.RemoteFolderListing
import org.qownnotes.mobile.core.RemoteNote
import org.qownnotes.mobile.core.RemoteNoteFolder
import org.qownnotes.mobile.core.RemoteNoteVersion
import org.qownnotes.mobile.core.TrashedNote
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
import org.qownnotes.mobile.data.QOwnNotesDatabase

class TestQOwnNotesApplication : QOwnNotesApplication() {
    val fakeBackend = FakePullBackend()
    val fakeAccountImporter = FakeAccountImportGateway()
    val fakeSyncScheduler = FakeSyncScheduler()

    /** Page titles by URL, served instead of downloading pages for new bookmarks. */
    val fakePageTitles = java.util.concurrent.ConcurrentHashMap<String, String>()
    val pageTitleRequests = java.util.concurrent.CopyOnWriteArrayList<String>()

    @Volatile var pageTitleDelayMillis = 0L

    override fun createComponent(): ApplicationComponent {
        val database =
            Room.databaseBuilder(this, QOwnNotesDatabase::class.java, TEST_DATABASE)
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
                .allowMainThreadQueries()
                .build()
        // A dedicated preference file keeps device tests from reading or writing real user
        // settings, and lets `reset` restore defaults without touching the production store.
        val component = ApplicationComponent(
            this,
            database,
            fakeBackend,
            settings = AppSettings(this, TEST_SETTINGS),
            syncScheduler = fakeSyncScheduler,
            draftCheckpointIntervalMillis = 100,
            avatarFetcher = { null },
            pageTitleFetcher = { url ->
                pageTitleRequests += url
                delay(pageTitleDelayMillis)
                fakePageTitles[url]
            }
        )
        fakeSyncScheduler.bind(component::refresh)
        return component
    }

    override fun createAccountImportGateway(): AccountImportGateway = fakeAccountImporter

    suspend fun reset() {
        component.accountRepository.observeAccounts().first().forEach { account ->
            component.removeLocalData(account.id)
        }
        component.cancelAccountImport()
        // A share left waiting by a previous test would become a note in the next test's account.
        component.takePendingShare()
        component.dismissFileShare()
        component.settings.resetNoteTextSize()
        component.settings.setShowNotePreview(true)
        component.settings.setRefreshOnOpen(true)
        component.settings.setSwipeNoteActions(false)
        component.settings.setHideCreateButtonOnScroll(true)
        component.settings.setCompactNoteList(false)
        component.settings.setAskForNewNoteName(false)
        component.settings.setShowEditorToolbarLabels(false)
        component.settings.setRemoveEditedTrailingSpaces(false)
        // The first-use hint would shift the editor below the toolbar in unrelated tests.
        component.settings.setEditorToolbarHintDismissed(true)
        component.settings.setAppearance(AppAppearance())
        component.settings.setPhotoResolution(PhotoResolution())
        component.settings.setImageShrink(ImageShrinkSettings())
        component.settings.setInsertDateFormats(InsertDateFormats())
        component.settings.resetDeckLinkOpening()
        component.settings.resetAudioLinkOpening()
        fakePageTitles.clear()
        pageTitleDelayMillis = 0
        pageTitleRequests.clear()
        fakeBackend.reset()
        fakeAccountImporter.reset()
        fakeSyncScheduler.reset()
    }

    private companion object {
        const val TEST_DATABASE = "qownnotes-device-test.db"
        const val TEST_SETTINGS = "qownnotes-device-test-settings"
    }
}

class FakeSyncScheduler : SyncScheduler {
    val scheduled = mutableListOf<Pair<String, Long>>()
    val ensured = mutableListOf<String>()
    val cancelled = mutableListOf<String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = mutableMapOf<String, Job>()
    private var synchronize: suspend (String) -> Unit = {}
    private var executeScheduledWork = true

    fun bind(synchronize: suspend (String) -> Unit) {
        this.synchronize = synchronize
    }

    override fun schedule(accountId: String, delayMillis: Long) {
        scheduled += accountId to delayMillis
        if (!executeScheduledWork) return
        jobs.remove(accountId)?.cancel()
        jobs[accountId] = scope.launch {
            delay(delayMillis)
            jobs.remove(accountId)
            synchronize(accountId)
        }
    }

    override fun ensureScheduled(accountId: String) {
        ensured += accountId
        if (executeScheduledWork && jobs[accountId] == null) schedule(accountId, 0)
    }

    override fun cancel(accountId: String) {
        cancelled += accountId
        jobs.remove(accountId)?.cancel()
    }

    fun reset() {
        jobs.values.forEach(Job::cancel)
        jobs.clear()
        scheduled.clear()
        ensured.clear()
        cancelled.clear()
        executeScheduledWork = true
    }

    fun pause() {
        jobs.values.forEach(Job::cancel)
        jobs.clear()
        executeScheduledWork = false
    }
}

class FakeAccountImportGateway : AccountImportGateway {
    private val results = ArrayDeque<Result<SingleSignOnAccount>>()

    fun enqueue(account: SingleSignOnAccount) {
        results.add(Result.success(account))
    }

    fun enqueueFailure(error: Throwable) {
        results.add(Result.failure(error))
    }

    fun reset() = results.clear()

    override fun begin(activity: Activity, onAccount: (SingleSignOnAccount) -> Unit) {
        check(results.isNotEmpty()) { "No account import result was queued" }
        results.removeFirst().fold(onAccount) { throw it }
    }

    override fun handleActivityResult(
        activity: Activity,
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
        onAccount: (SingleSignOnAccount) -> Unit
    ) = Unit
}

class FakePullBackend :
    NoteBackend,
    NoteArchiveBackend,
    NoteSettingsBackend,
    NoteFolderDiscoveryBackend,
    org.qownnotes.mobile.core.NoteFolderBackend,
    org.qownnotes.mobile.core.NoteMediaBackend,
    org.qownnotes.mobile.core.NoteTagFileBackend,
    NoteDeckBackend,
    NoteShareBackend {
    override val capabilities =
        BackendCapabilities(
            categories = true,
            nestedCategories = true,
            favorites = true,
            readOnlyNotes = true
        )
    private val pulls = mutableMapOf<String, ArrayDeque<Result<PullResult>>>()
    val checkpoints = mutableListOf<Pair<String, PullCheckpoint>>()
    val validatedAccountIds = mutableListOf<String>()
    val discoveredAccountIds = mutableListOf<String>()
    val pushedNotes = mutableListOf<Note>()
    val deletedRemoteIds = mutableListOf<Long>()
    var noteVersions = emptyList<RemoteNoteVersion>()
    var trash = emptyList<TrashedNote>()
    val trashCategoryRequests = mutableListOf<Set<String>>()
    val restoredTrash = mutableListOf<TrashedNote>()
    val settingsByAccount = mutableMapOf<String, NoteSettings>()
    val settingsUpdates = mutableListOf<Pair<String, NoteSettings>>()

    /** The server's folders by path, where the empty path is the files root. */
    val remoteFolders = mutableMapOf<String, RemoteFolderListing>()

    /** Other folders that hold notes; none by default, so imports do not ask about the folder. */
    var noteFolderCandidates = emptyList<RemoteNoteFolder>()

    /** Folders created or removed in the note folder, in request order. */
    val createdFolders = mutableListOf<String>()
    val removedFolders = mutableListOf<String>()

    /** Folders that still hold something, which are therefore not removed. */
    val occupiedFolders = mutableSetOf<String>()
    var folderFailure: Throwable? = null

    override suspend fun createFolder(account: Account, path: String) {
        folderFailure?.let { throw it }
        createdFolders += path
    }

    override suspend fun removeEmptyFolder(account: Account, path: String): Boolean {
        folderFailure?.let { throw it }
        if (path in occupiedFolders) return false
        removedFolders += path
        return true
    }
    var validationGate: CompletableDeferred<Unit>? = null
    var pullGate: CompletableDeferred<Unit>? = null
    var createFailure: Throwable? = null
    var imageUploadFailure: Throwable? = null
    val uploadedImages = mutableListOf<Pair<String, ByteArray>>()
    val uploadedMediaTypes = mutableListOf<String>()

    override suspend fun uploadMedia(
        account: Account,
        notesPath: String,
        fileName: String,
        mimeType: String,
        content: ByteArray
    ): String {
        imageUploadFailure?.let { throw it }
        uploadedImages += fileName to content
        uploadedMediaTypes += mimeType
        return fileName
    }
    var getFailure: Throwable? = null
    var updateFailure: Throwable? = null
    var nextCanonicalTitle: String? = null
    val remoteNotes = mutableMapOf<Long, RemoteNote>()

    /** The note folder's `notes.sqlite`; null means the folder has none. */
    var tagFile: ByteArray? = null
        set(value) {
            field = value
            tagFileVersion++
        }
    var tagFileVersion = 0
        private set
    val tagFileUploads = mutableListOf<ByteArray>()
    var deckSupported = true
    var deckSupportFailure: Throwable? = null
    val deckSupportChecks = mutableListOf<String>()
    var deckBoards = emptyList<DeckBoard>()
    var deckBoardsFailure: Throwable? = null
    var createDeckCardFailure: Throwable? = null
    val createdDeckCards = mutableListOf<Pair<DeckStackTarget, DeckCardDraft>>()
    val existingDeckCards = mutableMapOf<Long, DeckCardDetails>()
    var loadDeckCardFailure: Throwable? = null
    var updateDeckCardFailure: Throwable? = null
    val updatedDeckCards = mutableListOf<DeckCardDraft>()
    var archiveDeckCardFailure: Throwable? = null
    val archivedDeckCards = mutableListOf<Long>()
    var setDeckCardDoneFailure: Throwable? = null

    /** The board's done list; marking a card in another list as done moves it there. */
    var deckDoneStack: DeckStack? = null
    val doneDeckCardChanges = mutableListOf<Triple<Long, DeckCardDraft, Boolean>>()
    var deleteDeckCardFailure: Throwable? = null
    val deletedDeckCards = mutableListOf<Long>()
    val deckCardListRequests = mutableListOf<Pair<DeckStackTarget, Boolean>>()

    var sharingPolicy = NoteSharingPolicy(linkSharingEnabled = true)
    val noteShares = mutableMapOf<Long, NoteShare>()
    val sharePasswords = mutableMapOf<String, String?>()
    var createShareFailure: Throwable? = null
    private var nextShareId = 40

    override suspend fun noteShare(account: Account, note: Note): NoteShareStatus =
        NoteShareStatus(sharingPolicy, noteShares[requireNotNull(note.remoteId)])

    override suspend fun createNoteShare(
        account: Account,
        note: Note,
        password: String?
    ): NoteShare {
        createShareFailure?.let {
            createShareFailure = null
            throw it
        }
        val id = (nextShareId++).toString()
        sharePasswords[id] = password
        return NoteShare(id, "https://cloud.example/s/share$id", 17, password != null)
            .also { noteShares[requireNotNull(note.remoteId)] = it }
    }

    override suspend fun updateNoteShare(
        account: Account,
        share: NoteShare,
        change: NoteShareChange
    ): NoteShare {
        val entry = noteShares.entries.firstOrNull { it.value.id == share.id }
            ?: throw BackendException.RemoteMissing()
        val updated = when (change) {
            is NoteShareChange.EditAllowed -> share.copy(
                permissions = NoteSharing.permissionsWithEdit(share.permissions, change.allowed)
            )
            is NoteShareChange.Password -> share.copy(passwordProtected = true)
                .also { sharePasswords[share.id] = change.password }
            NoteShareChange.RemovePassword -> share.copy(passwordProtected = false)
                .also { sharePasswords[share.id] = null }
        }
        noteShares[entry.key] = updated
        return updated
    }

    override suspend fun deleteNoteShare(account: Account, share: NoteShare) {
        noteShares.entries.removeAll { it.value.id == share.id }
    }

    override suspend fun deckBrowseBoards(account: Account): List<DeckBoard> = deckBoards(account)

    override suspend fun deckCards(
        account: Account,
        target: DeckStackTarget,
        includeArchived: Boolean
    ): List<DeckCardDetails> {
        deckCardListRequests += target to includeArchived
        return existingDeckCards.values.filter {
            it.boardId == target.boardId && it.stackId == target.stackId &&
                (includeArchived || !it.archived)
        }.sortedBy { it.order }
    }

    override suspend fun archiveDeckCard(account: Account, original: DeckCardDetails) {
        archiveDeckCardFailure?.let {
            archiveDeckCardFailure = null
            throw it
        }
        if (!original.editable || original.archived) throw BackendException.Permission()
        if (existingDeckCards[original.id] != original) throw BackendException.Conflict()
        archivedDeckCards += original.id
        existingDeckCards[original.id] = original.copy(archived = true)
    }

    override suspend fun setDeckCardDone(
        account: Account,
        original: DeckCardDetails,
        draft: DeckCardDraft,
        done: Boolean
    ): DeckCardDoneResult {
        setDeckCardDoneFailure?.let {
            setDeckCardDoneFailure = null
            throw it
        }
        if (!original.editable || original.archived) throw BackendException.Permission()
        if (existingDeckCards[original.id] != original) throw BackendException.Conflict()
        doneDeckCardChanges += Triple(original.id, draft, done)
        val moveTo = deckDoneStack?.takeIf { done && it.id != original.stackId }
        val updated = original.copy(
            title = draft.title,
            description = draft.description,
            dueAtEpochSeconds = draft.dueAtEpochSeconds,
            done = if (done) original.done ?: java.time.Instant.now().toString() else null,
            stackId = moveTo?.id ?: original.stackId
        )
        existingDeckCards[updated.id] = updated
        return DeckCardDoneResult(updated, moveTo)
    }

    override suspend fun deleteDeckCard(account: Account, original: DeckCardDetails) {
        deleteDeckCardFailure?.let {
            deleteDeckCardFailure = null
            throw it
        }
        if (!original.editable) throw BackendException.Permission()
        val current = existingDeckCards[original.id] ?: return
        if (current != original) throw BackendException.Conflict()
        deletedDeckCards += original.id
        existingDeckCards.remove(original.id)
    }

    override suspend fun deckCard(account: Account, link: DeckCardLink): DeckCardDetails {
        loadDeckCardFailure?.let {
            loadDeckCardFailure = null
            throw it
        }
        return existingDeckCards[link.cardId]?.takeIf { it.boardId == link.boardId }
            ?: throw BackendException.RemoteMissing()
    }

    override suspend fun updateDeckCard(
        account: Account,
        original: DeckCardDetails,
        draft: DeckCardDraft
    ): DeckCardDetails {
        updateDeckCardFailure?.let {
            updateDeckCardFailure = null
            throw it
        }
        if (!original.editable) throw BackendException.Permission()
        if (existingDeckCards[original.id] != original) throw BackendException.Conflict()
        updatedDeckCards += draft
        return original.copy(
            title = draft.title,
            description = draft.description,
            dueAtEpochSeconds = draft.dueAtEpochSeconds
        ).also { existingDeckCards[it.id] = it }
    }

    override suspend fun supportsDeck(account: Account): Boolean {
        deckSupportChecks += account.id
        deckSupportFailure?.let {
            deckSupportFailure = null
            throw it
        }
        return deckSupported
    }

    override suspend fun deckBoards(account: Account): List<DeckBoard> {
        deckBoardsFailure?.let {
            deckBoardsFailure = null
            throw it
        }
        return deckBoards
    }

    override suspend fun createDeckCard(
        account: Account,
        target: DeckStackTarget,
        card: DeckCardDraft
    ): DeckCard {
        createDeckCardFailure?.let {
            createDeckCardFailure = null
            throw it
        }
        createdDeckCards += target to card
        return DeckCard(
            id = nextDeckCardId++,
            boardId = target.boardId,
            stackId = target.stackId,
            title = card.title.trim()
        )
    }

    override suspend fun downloadTagFile(
        account: Account,
        etag: String?
    ): org.qownnotes.mobile.core.NoteTagFileDownload {
        val content = tagFile ?: return org.qownnotes.mobile.core.NoteTagFileDownload.Missing
        val current = "\"tags-$tagFileVersion\""
        return if (etag == current) {
            org.qownnotes.mobile.core.NoteTagFileDownload.NotModified
        } else {
            org.qownnotes.mobile.core.NoteTagFileDownload.Downloaded(content.copyOf(), current)
        }
    }

    override suspend fun uploadTagFile(account: Account, content: ByteArray, etag: String): String {
        if (tagFile == null) throw BackendException.RemoteMissing()
        if (etag != "\"tags-$tagFileVersion\"") throw BackendException.Conflict()
        tagFileUploads += content.copyOf()
        tagFile = content.copyOf()
        return "\"tags-$tagFileVersion\""
    }

    override suspend fun discoverAccount(account: Account): Account {
        discoveredAccountIds += account.id
        return super<NoteBackend>.discoverAccount(account)
    }

    override suspend fun validateAccount(account: Account): String {
        validatedAccountIds += account.id
        validationGate?.await()
        return "1.4"
    }

    override suspend fun pull(account: Account, checkpoint: PullCheckpoint): PullResult {
        checkpoints += account.id to checkpoint
        pullGate?.await()
        val result = pulls[account.id]?.pollFirst()
        return result?.getOrThrow()
            ?: PullResult(
                emptyList(),
                checkpoint.collectionEtag,
                checkpoint.lastModifiedEpochSeconds,
                notModified = true
            )
    }

    override suspend fun get(account: Account, remoteId: Long): RemoteNote {
        getFailure?.let {
            getFailure = null
            throw it
        }
        return remoteNotes[remoteId] ?: error("No remote note $remoteId was configured")
    }

    override suspend fun create(account: Account, note: Note): RemoteNote {
        createFailure?.let {
            createFailure = null
            throw it
        }
        pushedNotes += note
        return canonical(note, remoteId = nextRemoteId++)
    }

    override suspend fun update(account: Account, note: Note): RemoteNote {
        updateFailure?.let {
            updateFailure = null
            throw it
        }
        pushedNotes += note
        return canonical(note, remoteId = requireNotNull(note.remoteId))
    }

    override suspend fun delete(account: Account, remoteId: Long) {
        deletedRemoteIds += remoteId
    }

    override suspend fun settings(account: Account): NoteSettings =
        settingsByAccount.getOrPut(account.id) { NoteSettings("Notes", ".md") }

    override suspend fun updateSettings(
        account: Account,
        notesPath: String?,
        fileSuffix: String?
    ): NoteSettings {
        val current = settings(account)
        val updated = current.copy(
            notesPath = notesPath ?: current.notesPath,
            fileSuffix = fileSuffix ?: current.fileSuffix
        )
        settingsByAccount[account.id] = updated
        settingsUpdates += account.id to updated
        return updated
    }

    override suspend fun discoverNoteFolders(account: Account): NoteFolderDiscovery {
        val path = settings(account).notesPath
        return NoteFolderDiscovery(
            currentPath = path,
            current = remoteFolders[path]?.folder ?: RemoteNoteFolder(path, 1, 0, false),
            candidates = noteFolderCandidates
        )
    }

    override suspend fun browseFolder(
        account: Account,
        path: String,
        fileSuffix: String
    ): RemoteFolderListing? = remoteFolders[NoteFolderCandidates.normalize(path)]

    override suspend fun versions(account: Account, note: Note): List<RemoteNoteVersion> =
        noteVersions

    override suspend fun trashedNotes(
        account: Account,
        categories: Set<String>
    ): List<TrashedNote> {
        trashCategoryRequests += categories
        return trash
    }

    override suspend fun restoreTrashedNote(account: Account, note: TrashedNote) {
        restoredTrash += note
        trash = trash - note
    }

    fun enqueue(account: SingleSignOnAccount, result: PullResult) {
        queue(account).add(Result.success(result))
    }

    fun enqueue(accountId: String, result: PullResult) {
        pulls.getOrPut(accountId) { ArrayDeque() }.add(Result.success(result))
    }

    fun enqueueFailure(account: SingleSignOnAccount, error: Throwable) {
        queue(account).add(Result.failure(error))
    }

    fun enqueueFailure(accountId: String, error: Throwable) {
        pulls.getOrPut(accountId) { ArrayDeque() }.add(Result.failure(error))
    }

    fun reset() {
        pulls.clear()
        checkpoints.clear()
        validatedAccountIds.clear()
        discoveredAccountIds.clear()
        pushedNotes.clear()
        deletedRemoteIds.clear()
        noteVersions = emptyList()
        trash = emptyList()
        trashCategoryRequests.clear()
        restoredTrash.clear()
        settingsByAccount.clear()
        settingsUpdates.clear()
        remoteFolders.clear()
        noteFolderCandidates = emptyList()
        createdFolders.clear()
        removedFolders.clear()
        occupiedFolders.clear()
        folderFailure = null
        validationGate?.cancel()
        validationGate = null
        pullGate?.cancel()
        pullGate = null
        createFailure = null
        imageUploadFailure = null
        uploadedImages.clear()
        uploadedMediaTypes.clear()
        getFailure = null
        updateFailure = null
        nextCanonicalTitle = null
        remoteNotes.clear()
        tagFile = null
        tagFileUploads.clear()
        deckSupported = true
        deckSupportFailure = null
        deckSupportChecks.clear()
        deckBoards = emptyList()
        deckBoardsFailure = null
        createDeckCardFailure = null
        createdDeckCards.clear()
        existingDeckCards.clear()
        loadDeckCardFailure = null
        updateDeckCardFailure = null
        updatedDeckCards.clear()
        archiveDeckCardFailure = null
        archivedDeckCards.clear()
        setDeckCardDoneFailure = null
        deckDoneStack = null
        doneDeckCardChanges.clear()
        deleteDeckCardFailure = null
        deletedDeckCards.clear()
        deckCardListRequests.clear()
        nextDeckCardId = 500L
        sharingPolicy = NoteSharingPolicy(linkSharingEnabled = true)
        noteShares.clear()
        sharePasswords.clear()
        createShareFailure = null
        nextShareId = 40
    }

    private fun queue(account: SingleSignOnAccount) =
        pulls.getOrPut(account.localAccountId()) { ArrayDeque() }

    private fun canonical(note: Note, remoteId: Long): RemoteNote {
        val title = nextCanonicalTitle ?: note.title
        nextCanonicalTitle = null
        return RemoteNote(
            id = remoteId,
            etag = "write-etag-${note.localRevision}",
            title = title,
            content = note.content,
            category = note.category,
            modifiedAtEpochSeconds = note.modifiedAtEpochSeconds,
            readOnly = false,
            favorite = note.favorite
        )
    }

    private var nextRemoteId = 1_000L
    private var nextDeckCardId = 500L
}
