# ADR 0003: Nextcloud Integration

Status: Accepted for Phase 2

## Decision

The first remote backend uses the Nextcloud Android Single Sign-On library and accounts supplied by the installed Nextcloud Files application. It does not collect or store a user's normal password.

The backend adapter owns SSO, Notes REST API, and optional QOwnNotesAPI details. It exposes only `core` models and contracts to the rest of the application. Notes API 1.2 or newer is required so updates can use ETag-based optimistic concurrency. QOwnNotesAPI is an optional companion used for on-demand note versions and remote trash; its absence must not affect normal note synchronization.

The implementation uses Android Single Sign-On 1.3.4 and its Retrofit/Gson transport. The database stores only the SSO account name and public account metadata; credentials remain owned by the SSO library and Nextcloud Files app. Pulls use collection ETags, `pruneBefore`, and chunk cursors, and the local checkpoint advances only inside the transaction that applies a completed response.

QOwnNotes for Nextcloud is preferred when its `qownnotes` capability advertises a supported Notes
API version and a safe app-relative `api_base`. The resolved base is persisted per account and
used for notes, settings, versions, trash, images and attachments. Without a compatible capability,
the legacy Notes and QOwnNotesAPI endpoints remain unchanged. Discovery is refreshed during each
sync and reconnect. A changed base clears only the collection ETag and incremental timestamp before
the next pull; it does not discard local notes, edits, deletions or conflict snapshots. Tag sync
continues to use WebDAV and does not opt in to server-side relinking.

Account management reads and writes the per-user `notesPath` and `fileSuffix` through Notes API
`/settings`. A folder change is serialized with synchronization, requires all local work to be
synchronized, and transactionally clears the old synchronized cache and pull checkpoint before the
remote setting can change, ensuring that interruption cannot apply an old checkpoint to the new
collection. A full pull follows a successful change. The canonical settings returned by the server
are authoritative. An extension change affects only files created afterward and does not invalidate
the collection checkpoint.

The folder can be picked from the user's files through depth-1 WebDAV `PROPFIND` listings, which
the backend parses itself and refuses when they declare a document type. To catch a localized
Nextcloud Notes folder next to the QOwnNotes desktop `Notes` folder, the backend probes a bounded
number of top-level folders named like a Nextcloud Notes default folder and reports the ones that
hold notes. The app offers them, in note settings and once after adding an account, but never
changes the setting without the user's choice.

Nextcloud Deck is a second optional companion, exposed through the `NoteDeckBackend` contract.
The app detects Deck from the server capabilities instead of an opt-in setting.
The adapter lists boards, creates cards, and loads/edits linked cards through the Deck REST API
v1.1 on demand. Card links first offer the in-app editor or the external Deck app/browser, with
an optional remembered choice per account and a global reset in Settings. Card updates preserve
owner, order, type, archive state, and start date, and explicitly clear a removed due date.
Deck-specific Gson serializer includes JSON nulls for date removal with both Retrofit and SSO;
SSO serializes `@Body` values itself, so Deck update bodies are JSON objects, not `RequestBody`.
Detailed card owners may be UID strings or resolved user objects; writes always preserve the UID.
SSO-wrapped JSON conversion failures (HTTP 900) are classified as protocol errors for Deck,
not as an unavailable Files app.
A fresh server snapshot is compared before updating; Deck's card update controller does not enforce
`If-Match`, so this detects stale edits but cannot guarantee atomic protection against a
simultaneous external write. Failed saves keep input; reloading explicitly confirms discarding it.
The Deck browser loads readable boards and list-scoped cards, optionally merging archived cards
from that same list. It opens the shared card editor with a fresh server snapshot. Archiving uses
the REST archive endpoint after the same snapshot check and explicit confirmation, and never
modifies note content. Existing card links enter the ordinary editor insertion/undo path.
Marking a card as done uses the REST update endpoint with a `done` date and then, mirroring Deck's
own done action, the REST reorder endpoint to move the card to the board's done list. Updates
always send the current `done` value where Deck reports it, because Deck clears it when omitted.
Deleting uses the REST delete endpoint, which moves the card to Deck's trash; both actions use the
same snapshot check and never modify note content.
Deck data is
not cached in Room and Deck requests never read or write notes; only the card link inserted into
the note's Markdown enters the normal note-write path.

Public note links are a third optional capability, exposed through the `NoteShareBackend`
contract and implemented with the OCS Share API v1 (JSON) on demand. The note file is addressed by
the Notes API `internalPath`; share state is not cached in Room and sharing requests never read or
write notes. Creation reuses an existing public link of the note so that retries do not duplicate
links. OCS rejections are classified as `BackendException.Rejected` with the server's
`ocs.meta.message`; SSO delivers that body after an exception name, so only the parsed message is
shown. Share passwords are sent only in request bodies and are never stored.

## Consequences

- Initial account setup requires Nextcloud Files for Android.
- Standalone Login Flow v2 remains a later backend/authentication option.
- Screen code remains independent of account and HTTP APIs.
- Changing the notes folder repoints Nextcloud Notes and every other client for that user; it does
  not move files. The account-management UI must state this consequence before saving.
- Note versions and remote trash remain network-backed, on-demand views rather than a second local
  source of truth. Restoring a version enters the normal guarded note-write path, while restoring a
  trashed note on the server is followed by a normal Notes API refresh.
