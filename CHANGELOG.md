# Changelog

All notable changes to QOwnNotes Mobile are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/). Releases from
`26.10.10` use QOwnNotes desktop-style calendar versioning (`YY.M.N`): year, unpadded month, and a
zero-based increasing release counter within the month. See [the release guide](docs/releasing.md).

## [Unreleased]

## [26.12.1] - 2026-12-15

### Added

- Share to **QOwnNotes** from a browser or another app. Text containing a web link offers
  a link preview and clear **New note** and **Save as bookmark** actions; plain text without a
  link creates a note directly.
  The bookmark sheet opens over the sharing app, fetches the page title automatically,
  suggests your existing tags, and updates a page you already bookmarked instead of adding it
  twice. The bookmark page also has an **Add bookmark** button for typing or pasting an address.
- Clear the **Find in note** search field with one tap while keeping the search bar open.

### Changed

- The editor’s **Code** button wraps multiline selections in a fenced Markdown code block and
  still applies inline code to single-line selections.

## [26.12.0] - 2026-12-11

### Added

- Render LaTeX math offline in note previews using `$…$` for inline formulas and `$$…$$` for
  display formulas, like QOwnNotes desktop. The editor highlights the formula source, and preview
  typesetting can be turned off in **Settings → Notes**.

- Embed another note or one of its heading sections in the preview with `![[Note]]` or
  `![[Note#Heading]]` on its own line. Use **Insert note embed** in the editor toolbar to pick a
  source. The preview links back to the original, and the editor stores only the embed markup.
  Embeds are on by default and can be turned off in **Settings → Notes**
  ([QOwnNotes #3886](https://github.com/pbek/QOwnNotes/issues/3886)).
- Empty a local note folder’s trash from the **Trash** dialog. Confirm the number of deleted notes
  before permanently removing them from this device. Live notes and Nextcloud trash are unchanged
  ([#60](https://github.com/qownnotes/qownnotes-android/issues/60)).
- Show note embeds and offline LaTeX rendering in the README and F-Droid galleries with
  automatically captured Android screenshots.

### Fixed

- Build the GitHub release APK separately from the app bundle so it can match the F-Droid build.

## [26.11.5] - 2026-11-30

### Added

- Rename, share, and duplicate notes right from the note list. Long-press a note to select it, then
  open the selection menu. **Rename** and **Share note** appear when one note is selected.
  **Duplicate** copies every selected note into its own folder under a numbered name, even without
  subfolders ([#40](https://github.com/qownnotes/qownnotes-android/issues/40)).
- Create, rename, and delete subfolders from the subfolder drawer. Tap the new-folder button at the
  top, or long-press a subfolder for **New subfolder**, **Rename**, and **Delete**. A new subfolder
  opens right away, even before it holds a note, and is created in the note folder on the server or
  on the device, so QOwnNotes desktop shows it too. Renaming moves every note in the subfolder with
  it, and is refused while a note in it is read-only or has an unresolved conflict. Deleting moves
  its notes to the trash after a confirmation that warns about unsynchronized changes.
- Choose the subfolder of a new note in the **New note** dialog. When **Ask for name of new notes**
  is on and subfolders are used, a chip below the name shows the subfolder the note is created in;
  tap it to pick another one or create a new one
  ([#34](https://github.com/qownnotes/qownnotes-android/issues/34)).
- Mark Nextcloud Deck cards as done, and delete them, right from the card editor. **Mark as done**
  also saves your card edits. When the board has a done list, the card moves there, just like in
  Deck, and the editor tells you which list it was moved to. **Reopen** marks it as not done again.
  Deleting asks for confirmation and moves the card to the Deck trash, where it can be restored.
  Done cards show a **Done** badge in the Deck cards browser.

### Fixed

- Saving a Nextcloud Deck card that is marked as done no longer marks it as not done again.

## [26.11.4] - 2026-11-24

### Added

- Share a screenshot or another file to QOwnNotes from Android. Create a note with the file or
  search for an existing note and attach it at the bottom. Files up to 32 MiB are saved on the
  device first and synchronized with the note ([#44](https://github.com/qownnotes/qownnotes-android/issues/44)).

## [26.11.3] - 2026-11-23

### Added

- Choose the formats that the editor's **Insert date** and **Insert date and time** tools use in
  the new **Date formats** settings. Pick a common format such as `dd.MM.yy`, `dd.MM.yyyy`, or
  `MM/dd/yyyy` with a live preview, or enter your own pattern with tappable building blocks.
  Mistakes like `YY` for the week-based year are pointed out. The default formats are unchanged.

### Changed

- Updated Jetpack Compose to 1.13 (Compose BOM `2026.11.01`) and raised the compile SDK to Android
  API 37.1. The minimum and target Android versions are unchanged.
- Updated the Gradle wrapper to `9.9.2`, the Android Gradle Plugin to `9.5.2`, and Kotlin Symbol
  Processing (KSP) to `2.3.14`.

### Fixed

- Tapping **Clear** or **Filter** in compact note search no longer expands the search field and
  moves the buttons
  ([fix commit](https://github.com/qownnotes/qownnotes-android/commit/6eb152b5aedc601ae1ef13090bf1afc165661cbe)).
- Reduced intermittent Android test failures by waiting for note imports and saves to finish before
  continuing.

## [26.11.2] - 2026-11-13

### Added

- Choose a Nextcloud account's note folder by browsing your Nextcloud files in **Note settings**;
  typing the path is now optional. The dialog also lists other folders that already hold notes,
  such as the localized folder Nextcloud Notes creates (for example `Notizen`) next to the `Notes`
  folder of QOwnNotes desktop, with their note counts and whether QOwnNotes desktop uses them
  ([#54](https://github.com/qownnotes/qownnotes-android/issues/54)).
- After adding a Nextcloud account whose note folder is empty, or when other folders already hold
  notes, the app shows which folder it synchronizes and offers to switch to another one, so that
  QOwnNotes desktop, the web, and Android show the same notes. Nothing changes without your choice,
  and no files are moved ([#54](https://github.com/qownnotes/qownnotes-android/issues/54)).
- Photos are now stored as WebP by default, which usually takes about a third less space than JPEG
  at a similar quality. **Save as WebP** can be turned off in the new **Images** section of the
  settings. Screenshots and graphics from PNG files are converted losslessly, and an image is kept
  as it is whenever converting or scaling it would not make it smaller.
- Choose which images are shrunk when they are added to a note: camera photos taken in a note or
  from a widget, images chosen from the gallery or files, and annotated copies each have their own
  switch, and all are on by default. While chosen images are shrunk, images up to 30 MB can be
  chosen. A preview card shows what the current settings save on a typical photo.
- Shrink an image that is already in a note from the full-screen image viewer: choose a resolution
  and whether to convert to WebP, compare the current size with the actual size of the shrunk copy,
  then replace the image or add the smaller copy after it. The original file stays in the media
  folder.
- Swipe sideways in the full-screen image viewer to move to the previous or next image of the
  note. Dots at the bottom show which image is open; zoomed images pan instead.
- The full-screen image viewer shows the image's file type, resolution, and file size at the
  bottom together with its other controls; tapping it opens the image details.
- See the details of an image from the information button in the full-screen image viewer: its
  file name, format, resolution in pixels and megapixels, aspect ratio, and file size, what the
  camera recorded (date taken, camera, lens, exposure, and location with a **Show on map**
  button), and the image's description and link in the note, which can be copied. Images on the
  web show the resolution loaded for viewing. The details are read from the original file, which is
  not changed.

### Changed

- The **Photos** settings are now called **Images**, and the photo resolution applies to every
  kind of image that is shrunk. Annotated images are now saved as WebP by default and scaled down to
  the chosen resolution.

- Expand the F-Droid and README screenshot gallery to showcase Nextcloud Deck browsing, editing
  and card creation, note trash, version search and restoration, desktop-compatible tags, and
  password-protected sharing alongside Nextcloud and local-folder setup.

### Fixed

- Entering the editor from a scrolled note no longer occasionally puts the cursor at the end of
  the note when reserving an edit triggers a preview rerender. This also fixes the reading-position
  device-test failure in CI.

## [26.11.1] - 2026-11-12

### Added

- Tap an image in a note to view it full screen
  ([#46](https://github.com/qownnotes/qownnotes-android/issues/46)). Pinch or double-tap to zoom,
  drag to pan, tap to hide the controls, and swipe a fitted image up or down to close it. The image
  description is shown as the title, and **Fit to screen** returns to the whole image. Nextcloud,
  local-folder, and remote images open from the copy already shown in the note, without loading
  them again or handing private addresses to another app.
- **Copy image** in the full-screen image viewer puts the image on the clipboard, so it can be
  pasted into other apps ([#46](https://github.com/qownnotes/qownnotes-android/issues/46)).
- **Annotate** in the full-screen image viewer lets you draw on an image with a pen, highlighter,
  arrows, rectangles, and text, in eight colors and three sizes, with an eraser and undo/redo. Use
  two fingers to zoom in for detail. When done, add the annotated image to the note after the
  original, replace the original in the note, or copy it. The original file is never overwritten,
  and the annotated copy is uploaded to the media folder like any other image
  ([#46](https://github.com/qownnotes/qownnotes-android/issues/46)).
- **Copy block** in the checkbox block actions of the note preview copies a task with its nested
  items and continuation text as Markdown, keeping the checkbox states
  ([#53](https://github.com/qownnotes/qownnotes-android/issues/53)).
- Selecting notes in the note list now shows a checkbox in front of every note, so that selected
  notes are recognizable by more than their highlight color
  ([#41](https://github.com/qownnotes/qownnotes-android/issues/41)). Tap a checkbox or a note to
  select or deselect it. Screen readers announce whether a note is selected and whether a tap
  selects or deselects it.
- **Take photo** in the editor toolbar takes a photo with the camera and inserts it into the note at
  the cursor ([#45](https://github.com/qownnotes/qownnotes-android/issues/45)). A progress bar
  above the toolbar shows while the photo or a chosen image is attached.
- **Reduce photo resolution** setting in a new **Photos** settings section, enabled by default.
  Photos taken in a note or from a widget are scaled down to at most 2,560 pixels on the longest
  side (about 1 MB), or to the **Small** (1,920) or **Large** (3,840) size. Turn it off to keep the
  camera's full resolution. Reduced photos are turned upright and keep only their capture time from
  the camera's metadata, so location data is not attached.

### Changed

- The checkbox block actions in the note preview now open by long-pressing a task's checkbox
  instead of its text ([#53](https://github.com/qownnotes/qownnotes-android/issues/53)).
  Long-pressing the text of a task now selects it like any other text in the note. The action row
  closes with an icon button instead of **Cancel**, so that all actions fit on narrow screens.

### Fixed

- Photos stored sideways by the camera are now shown upright in the note preview, and attached
  photos larger than 5 MB are no longer left blank once they were synchronized.
- Keep Deck card loading and error updates on the UI thread, including retrying a missing card.
- Copying a selection in the note preview that includes a table now copies the text of its cells,
  one row per line with the cells separated by tabs, instead of blank lines
  ([#53](https://github.com/qownnotes/qownnotes-android/issues/53)).

## [26.11.0] - 2026-11-10

### Added

- Use a local folder without Nextcloud
  ([#47](https://github.com/qownnotes/qownnotes-android/issues/47)). Choose **Use a local folder**
  on the first screen, or **Add local folder** in the account menu or account management, to keep
  notes as Markdown files in a folder laid out like a QOwnNotes desktop note folder, for example
  one synchronized with Syncthing. Notes are edited offline, written to the files without a network
  connection, and refreshed from changes made by other programs, which become conflicts instead of
  being overwritten. Subfolders, images, attachments, audio notes, favorites, `notes.sqlite` tags,
  and a restorable trash are supported. Nextcloud accounts are unchanged.
- **Refresh when opening the app** setting, enabled by default. Opening or returning to the app
  refreshes only the active account, skips synchronization already in progress, and waits five
  minutes between attempts, including failed attempts. Manual refresh remains immediate.

### Changed

- Development and release deployment automatically prefer the sole ready USB-connected physical
  device, with a numbered device selector when the target is ambiguous and `ANDROID_SERIAL` overrides.
- Update Gson and Android build, code-generation, formatting, and dependency-update tooling.
- The account menu now says **Add Nextcloud account** next to the new **Add local folder** action.
- The store listing and README show the setup screen with the choice between a Nextcloud account
  and a local folder, and describe local folders.
- Split CI device tests into three app shards and a separate library job, preserving independent
  reports and replacing full-suite retries with bounded runs. Avoid duplicate Dependabot CI runs.

### Fixed

- Nextcloud synchronization and account import failing with a `LinkedHashMap` cast error after the
  Gson update, by updating Nextcloud Single Sign-On to 1.3.5.

## [26.10.10] - 2026-10-30

### Added

- Search the text of trashed notes in the **Remote trash** dialog, not just their names. Matching
  notes show their match count and a highlighted excerpt, matches in note names are highlighted,
  and the preview highlights every match and lets you step between them. The filter menu limits
  the search to note names.

### Changed

- Releases use year, month, and a monthly release counter like QOwnNotes desktop
  (for example, `26.10.10`, `26.10.11`, then `26.11.0`). Android version codes continue increasing
  independently so existing installations can update normally.
  The counter includes the ten earlier October releases under the previous versioning scheme.

## [1.8.0] - 2026-10-29

### Added

- Search the text of all note versions from the note versions dialog. Only versions containing
  the search are listed, each with its match count and a highlighted excerpt; the preview
  highlights every match and lets you step between them.

## [1.7.0] - 2026-10-25

### Added

- Edit bookmark names, URLs, tags, and descriptions directly from the bookmark browser, with
  a polished dialog, offline saving, and protection against overwriting changed, read-only, or
  conflicted notes.
- Delete bookmarks directly from the bookmark browser with a confirmation dialog and clear
  feedback. Changes are saved offline to the source Markdown note; unrelated text is preserved,
  and read-only or conflicted notes are protected.
- Long-press a checkbox block in the note preview to show a compact action row. Delete the item
  together with all nested items and continuation text after confirmation; the selected block is
  highlighted, and read-only or conflicted notes stay protected.

## [1.6.1] - 2026-10-23

### Fixed

- Checkbox list items can be reordered by dragging in notes that also contain checkbox-like lines
  which are not shown as checkboxes, such as an empty `- [ ]` item or one inside an HTML comment
  or code block. Such lines previously hid the drag handles of the whole note.
- Tapping a checkbox in such a note now always toggles that checkbox instead of possibly toggling
  another item.

## [1.6.0] - 2026-10-23

### Added

- QOwnNotes Mobile is now available to download from
  [F-Droid](https://f-droid.org/en/packages/org.qownnotes.mobile/).
- Copy notes to an existing or new subfolder, or duplicate them in the same folder. Move and copy
  are also available for multiple selected notes; both folder actions are shown only when
  **Use subfolders** is enabled for the account
  ([#35](https://github.com/qownnotes/qownnotes-android/issues/35)).
- Share a note through a public Nextcloud link, as in the desktop app, from **Share note** in the
  note menu. Links can be password protected, allow editing, and be copied, sent, or opened, and
  the password can be changed or removed later
  ([#43](https://github.com/qownnotes/qownnotes-android/issues/43)).
- Reorder checkbox list items in the note preview by dragging the grip handle at the end of each
  item. Nested items move along with their parent, items move only within their own list, and
  the note scrolls automatically while dragging near its top or bottom.

## [1.5.0] - 2026-10-13

### Added

- Rename notes directly from the editor's menu without leaving edit mode, optionally updating
  the first heading while preserving the latest draft and editor undo history
  ([#32](https://github.com/qownnotes/qownnotes-android/issues/32)).

### Fixed

- Keep the note's scroll position when checking or unchecking a task in view mode.
- Clarify that account setup requires QOwnNotes or Notes on the Nextcloud server and Nextcloud
  Files on Android, not the Nextcloud Notes Android app. Localize the missing-server-app error
  and keep onboarding scrollable on smaller screens.
- Keep the **Refreshing** status as small as **Available offline**, without shifting the note list
  during refresh ([#31](https://github.com/qownnotes/qownnotes-android/issues/31)).
- Photo notes taken without a network connection show the captured picture from the device
  until it has been uploaded, instead of a red placeholder square
  ([#29](https://github.com/qownnotes/qownnotes-android/issues/29)).

## [1.4.0] - 2026-10-11

### Added

- Record audio notes from the app's note-list menu or home-screen note-list widget. Recordings
  are saved locally before synchronization and linked as M4A files in `attachments/`, leaving
  `media/` reserved for images
  ([#30](https://github.com/qownnotes/qownnotes-android/issues/30)).
- Listen to an audio recording on the recording screen before saving it, with play, pause, and
  seeking. The **Record audio note** menu item now has a microphone icon
  ([#30](https://github.com/qownnotes/qownnotes-android/issues/30)).
- Tapping an audio attachment link in a note asks whether to play it in QOwnNotes or open it with
  another app, with an optional remembered choice and a Settings action to reset it. The in-app
  player also plays recordings that have not been uploaded yet
  ([#30](https://github.com/qownnotes/qownnotes-android/issues/30)).
- Discover QOwnNotes for Nextcloud through server capabilities and use its Notes, versions,
  trash and attachment APIs, with automatic fallback to the existing Notes and QOwnNotesAPI apps.
  The API base is remembered per account; changes force a full pull without discarding pending edits.

### Fixed

- Widget photo notes save the note and picture locally before background synchronization,
  instead of waiting on a blank screen for Nextcloud. Failed uploads retain the picture for
  retry, and interrupted capture processing resumes after activity recreation
  ([#29](https://github.com/qownnotes/qownnotes-android/issues/29)).

### Changed

- The optional **Clean trailing spaces on save** setting (off by default) removes single
  trailing spaces only from edited lines, preserving untouched lines and two or more trailing
  spaces for Markdown hard line breaks.
- Recovery checkpoints no longer reintroduce trailing spaces after save-time cleanup, including
  when finishing editing releases the editor focus.

## [1.3.0] - 2026-10-10

### Added

- A Deck cards dialog browses and searches existing cards by board/list, including read-only
  shared boards, and can insert an existing card link while editing a note. Cards can be
  archived with confirmation, and **Show archived cards** includes archived cards from the
  selected list ([#27](https://github.com/qownnotes/qownnotes-android/issues/27)).
- Tapping a Deck card link offers editing in QOwnNotes or opening in Deck, with an optional
  remembered choice per account and a Settings action to reset all choices. The in-app editor
  updates the existing card's title, description, and due date without changing the note link
  ([#27](https://github.com/qownnotes/qownnotes-android/issues/27)).
- Tap the note-list widget's title bar to open its account's notes in the app for browsing and
  searching ([#28](https://github.com/qownnotes/qownnotes-android/issues/28)).
- Long-pressing the editor's heading button opens a menu to choose heading level 1 to 6 or
  normal text. Choosing a level replaces an existing heading marker instead of adding another,
  and the keyboard stays open.
- Long-press any editor toolbar icon to see its name. A **Help** button at the end of the toolbar
  lists every editor tool with its icon and what it does, a one-time hint points to both, and
  the optional **Show toolbar labels** setting shows a short name below each icon.

### Changed

- Moving several selected notes to trash now asks for confirmation first and shows how many
  notes will be moved.
- The Deck cards, Deck card editor, and new Deck card dialogs have a refreshed layout: a
  two-line board/list picker grouped by board, card tiles with due-date and archive badges,
  rounded search, consistent spacing, tinted error panels, and icon buttons for due dates and
  actions ([#27](https://github.com/qownnotes/qownnotes-android/issues/27)).
- The bookmarks page shows each bookmark as a card with a site icon, shortened address,
  description, and tag badges, with centered empty and error states. Links that cannot be
  opened are dimmed.
- The remote trash and note versions dialogs highlight the selected entry, show the preview on
  a tinted panel, and have icons for restoring. Loading and error dialogs are centered and use
  a tinted error panel.
- Settings are grouped into **Note list**, **Notes**, and **More** sections, use switches
  instead of checkboxes, and show **Appearance**, **Reset Deck link opening preferences**, and
  **Debug diagnostics** as rows with icons.
- The **Insert link** dialog has field icons, a refresh button inside the link text field to
  fetch the page title again, and a compact title lookup status.
- The remaining dialogs share one visual language: header icons, field icons, centered loading
  and empty states, tinted error and information panels, and warning-colored destructive
  actions. This covers account note settings and removal, appearance, diagnostics, sync error
  details, discarding edits, conflict and missing-note recovery, renaming, new notes, moving to
  a subfolder, tags and the tag filter, note information, and Deck archive and reload
  confirmations.
- The **About** menu entry has an icon, and the About dialog shows the QOwnNotes logo with
  links highlighted. The **Move note to trash?** confirmation shows a trash icon and a
  warning-colored confirm button.
- The editor toolbar is grouped into history, text, lists, insert, and Deck tools with
  dividers between groups. Heading uses an "H" icon, **Insert date and time** uses a clock
  icon, **Create Nextcloud Deck card** uses an add-card icon, and **Deck cards** uses the board
  icon instead of a magnifying glass.
- Long-pressing an icon button on the note screen, such as back, find, the note menu, or the
  find bar's previous, next, and close buttons, shows its name.
- Sync errors, conflicts, notes missing on the server, read-only notes, and the large-note
  highlighting notice are shown on tinted panels with an icon and their actions. Read-only
  notes explain why they cannot be edited, and the large-note notice can be dismissed.
- While editing, the top bar has **Cancel editing** on the left and a **Done** button on the
  right, replacing the separate row of text-size, cancel, and finish icons. Text size, tags,
  note information, and the editor tools help are in the editing menu, where text size can be
  stepped without closing the menu. The note title uses one line while editing.
- The formatting toolbar sits at the bottom of the editor, right above the keyboard, with the
  toolbar hint just above it.
- An **Edit** button at the bottom right of the note view replaces the pencil in the top bar.
  It shrinks to its icon while scrolling down and grows again when scrolling up.
- The note menu has icons and groups: text size (stepped without closing the menu) and a
  **Load images** switch, then tags, moving, and renaming, then information, versions, Deck
  cards, and retrying, with **Move to trash** last in red.
- Tapping a note's tag line opens the tag editor.
- Find in note uses a compact rounded field with the match count inside it, saving a line in
  the note view and the editor.
- The fast scroller is a slim rail and thumb, giving the note text most of the width it used to
  reserve, and it stays clear of the edit button.

### Fixed

- Deck menus have a board icon. Card loading accepts detailed Deck owner objects as well as
  owner IDs, and JSON parsing failures are no longer reported as an unavailable Nextcloud Files
  app. Card updates use SSO-compatible JSON serialization, including explicit date removal.
- Note conflicts show a plain-language explanation instead of exception details. **Resolve
  conflict** is available while editing and saves the latest draft before opening the version
  comparison and recovery dialog.
- Edits typed after a background sync reports a conflict are persisted without clearing the
  conflict, allowing recovery to open with the newest text.

## [1.2.0] - 2026-10-08

### Added

- The editor's **Insert link** toolbar button opens a dialog prefilled with a clipboard web URL
  and automatically uses the page title as the Markdown label. The URL and label can be edited,
  selected text is kept as the label, and title lookup can be retried or skipped when offline.
- The app is translated into German, Chinese (Simplified), Russian, Italian, Portuguese (Brazil),
  Polish, French, and Spanish. It follows the system language, and on Android 13 or newer the
  language can also be chosen per app in the system settings.
- Nested Nextcloud categories are shown as a subfolder tree in a drawer, opened from the folder
  button or the note-list menu. Each subfolder shows its note count and can be expanded and
  collapsed, and a per-account **Show notes from subfolders** switch decides whether a subfolder
  also lists the notes below it, as in QOwnNotes desktop. The previous **Undefined** and **All
  categories** choices are the root folder without and with subfolders.
- A per-account **Use subfolders** setting turns subfolders off, as the QOwnNotes desktop
  note-folder option does. The note list then shows and creates only notes in the root folder
  and hides subfolder navigation and **Move to subfolder**; notes in subfolders are still
  synchronized.
- Search stays within the listed subfolder and, in title and content mode, also matches subfolder
  names. **Search all folders** in the search filter widens a search to the whole account.

### Changed

- **Use subfolders** is now off by default for each account, matching QOwnNotes desktop.
- Nextcloud categories are now called subfolders throughout the app, as in QOwnNotes desktop:
  **Show subfolder**, **Highlight subfolders**, **Move to subfolder**, and **Root folder** for
  notes without one. Existing settings are kept.
- The **Move to subfolder** dialog lists subfolders as an indented tree, including parent folders
  that contain no notes of their own.
- Note-list widgets follow the app's note-list settings: "Show note preview", "Show subfolder"
  for the widget's account, and "Highlight subfolders" with its color, in addition to "Compact
  note list". Changing these settings updates placed widgets
  ([#24](https://github.com/qownnotes/qownnotes-android/issues/24)).

### Fixed

- Changing the URL in **Insert link** prevents an earlier page-title lookup from applying a
  stale title or changing the new lookup's status.
- Note-list widget previews now show plain text like the app list, without Markdown syntax and
  without repeating the note title.
- Note previews no longer drop characters that only look like Markdown markers in the middle of
  a line, such as `**Milk** and bread` showing as "Milkand bread" or `C# rocks` as "Crocks".

## [1.1.0] - 2026-10-04

### Added

- A search field in the tag-assignment dialog filters tags by name or parent path, ignoring case.
- Editor toolbar buttons to indent the current line or selected lines by four spaces and remove
  up to four leading spaces, with undo and redo support.
- Pressing Enter before an existing bullet, numbered, or checklist item creates an empty item
  above it and places the cursor after the new marker, ready to type.

### Changed

- The store description and privacy policy now explicitly describe automatic remote-image loading
  and the SSO account access token stored by the Nextcloud library in private preferences.
- Pressing Enter in the note editor removes a single trailing space from the previous line,
  while preserving two or more spaces used for Markdown hard line breaks.

### Fixed

- Nextcloud SSO account preferences are excluded from Android cloud backups and device transfers.
- Typing with "Find in note" still open after switching from View to Edit no longer jumps the
  cursor back to a search match or inserts characters in the wrong place.

## [1.0.0] - 2026-10-01

### Added

- Note tags shared with QOwnNotes desktop through the `notes.sqlite` file in the Nextcloud notes
  folder. The note list shows each note's tags and can filter by one or more tags. A note's
  "Tags" menu adds and removes existing or new tags, including offline. Changes are merged into
  the newest server version of the file and never overwrite concurrent desktop changes. Tagging
  stays off, with an explanation, when the notes folder has no `notes.sqlite`.
- Opening a note while the note list search is active now opens "Find in note" with the same
  text, highlighting the matches and scrolling to the first one without showing the keyboard.
- An "Ask for name of new notes" setting, off by default, makes the note list's create button ask
  for the new note's name first. The field starts with the name the note would otherwise get, the
  dated default or the search text, so accepting it keeps the previous behavior.
- Nextcloud Deck support, as in QOwnNotes desktop. When the account's server has the Deck app,
  which is detected automatically, the editor toolbar can create a Deck card, using the selected
  text as its title, with an optional description and due date, in a chosen board and list. A
  link to the card is inserted into the note. In the note view, tapping a card link of the note's
  account opens the card in the Nextcloud Deck Android app when it is installed (for
  [#16](https://github.com/qownnotes/qownnotes-android/issues/16)).

### Changed

- The account menu lists all accounts at the top, with the current one checked, so another account
  is one tap away. A divider separates them from "Add account" and "Manage accounts", replacing the
  "Switch account" item and its account chooser dialog.

## [0.10.0] - 2026-09-28

### Added

- A "Compact note list" setting reduces row spacing and limits previews to one line in the note
  list and the note-list widgets (for
  [#15](https://github.com/qownnotes/qownnotes-android/issues/15)).
- Note-list widgets can show all notes, uncategorized notes, or a single category. Their header now
  shows what is listed in bold with the account name below it (for
  [#15](https://github.com/qownnotes/qownnotes-android/issues/15)).
- Widgets have an appearance step during configuration: background color and opacity, header
  color, note-row color, and an optional frame. It applies to the note-list and single-note
  widgets, and text color adapts to the chosen colors for readability (for
  [#15](https://github.com/qownnotes/qownnotes-android/issues/15)).
- Settings now include an Appearance section for the note list: an optional two-line header with
  the listed category and account name, header color, note background color, and highlighted
  category labels with a configurable color (for
  [#15](https://github.com/qownnotes/qownnotes-android/issues/15)).
- The note list now shows each note as a bordered card with a small gap between notes, similar to
  Nextcloud Notes, and the whole card is the tap target. Turn off "Show notes as cards" in
  Settings → Appearance to return to flat rows (for
  [#15](https://github.com/qownnotes/qownnotes-android/issues/15)).

### Changed

- The app is now built with Gradle 9.8, Android Gradle Plugin 9.4, Kotlin 2.4, and KSP 2.3, using
  the Android Gradle Plugin's built-in Kotlin support.
- The app is now compiled against Android API 37 so current AndroidX, Compose, and OkHttp releases
  can be used. The target SDK remains API 36.

## [0.9.0] - 2026-09-27

### Fixed

- Editing medium-large notes with many links and tasks now stays responsive by switching to plain
  source editing above 32 KiB instead of waiting until 64 KiB.
- An uncertain note creation no longer gets queued for another upload when an editor checkpoint or
  another local change arrives after the failed request (for
  [#17](https://github.com/qownnotes/qownnotes-android/issues/17)).
- Nextcloud Files SSO transport failures now ask users to open the Files app and stop automatic
  retries that could leave dead service bindings behind (for
  [#18](https://github.com/qownnotes/qownnotes-android/issues/18)).

### Added

- Search text can be turned into a new note named after the query in the selected category.
- The Markdown editor toolbar can insert the local date at the cursor.
- The Markdown editor toolbar can insert the local date and time at the cursor.
- The Markdown editor's long-press menu can now turn a clipboard web URL into a Markdown link whose
  label is fetched from the page title.
- Note view now provides an information dialog with modified time, Markdown size, text statistics,
  category, account, synchronization, access, favorite, and remote ID details.

### Changed

- Note-list widget rows now use their full width as the open-note target without a redundant arrow
  (for [#13](https://github.com/qownnotes/qownnotes-android/issues/13)).

## [0.8.0] - 2026-09-21

### Added

- Long notes now show a draggable scrollbar in the note view for position feedback and fast
  navigation (for [#14](https://github.com/qownnotes/qownnotes-android/issues/14)).
- Added configurable home-screen widgets for an account's note list and for one selected note.
  Widget actions open cached notes, create a new offline-first note, or capture a photo into a new
  note (for [#13](https://github.com/qownnotes/qownnotes-android/issues/13)).
- Added an offline bookmark browser for QOwnNotes-style list bookmarks, with text search, tag
  filters, and an account-specific relative bookmarks file that defaults to `Bookmarks.md`.
- Images can now be selected while editing a note. JPEG, PNG, and WebP files up to 5 MB are stored
  under the account's QOwnNotes-compatible top-level `media/` folder with unique names, and the
  relative Markdown image link is inserted at the caret (for
  [#12](https://github.com/qownnotes/qownnotes-android/issues/12)).

### Changed

- Note creation is now available from a floating plus button at the bottom-right of the note list,
  which hides while scrolling down and returns while scrolling up. This behavior can be disabled
  in Settings.
- Note-list searches now remain active after opening a note and returning to the list.

### Fixed

- Moving a note to the server trash no longer reports a false connectivity error after a
  successful bodyless response from Nextcloud.

## [0.7.0] - 2026-09-17

### Added

- Persisted note changes now schedule account-scoped background synchronization through
  WorkManager, with network constraints and backoff for retryable failures.
- Notes deleted remotely while local changes are pending can now be recreated without losing their
  local identity or explicitly discarded.
- Local changes to a note that becomes read-only can now be preserved as a new writable note before
  adopting the server version.
- Settings now provides a durable, bounded synchronization diagnostic report with app and device
  information. Reports omit exception messages and account, server, and note identifiers, remain
  available after process restarts, and are copied only through an explicit user action.
- Conflicts now retain the exact server version for offline review alongside the local version and
  their common base. Independent title, content, category, and favorite changes can be merged
  automatically; overlapping changes remain unresolved for an explicit choice.

### Changed

- Large-note editing now prioritizes responsive, exact text entry: source highlighting is omitted
  above 64 KiB, while formatting, Find, undo/redo, and persistence remain available.

### Fixed

- Note-list items no longer shift horizontally when swipe actions are disabled.
- Late synchronization failures and successful updates can no longer replace a newer local edit or
  undo deletion intent.
- Conflict actions are bound to the server version shown in the review and are rejected if a newer
  pull refreshes that version before the action completes.
- Database startup now recovers safely from the earlier Phase 4 version-6 conflict snapshot layout.
- Completed pulls preserve local edits when the server note disappears or becomes read-only and
  expose an explicit recovery action instead of offering a retry that cannot succeed.
- Files returned by the Nextcloud Notes API from QOwnNotes' top-level `attachments/` and `media/`
  trees no longer appear as notes (for [#7](https://github.com/qownnotes/qownnotes-android/issues/7)).
- Large Markdown notes no longer lay out the editor as a document-height Android view. The bounded
  editor uses a cheaper text layout and drawing path while retaining inertial swipe and rail
  scrolling.
- Conflict and synchronization errors remain visible while the note body scrolls.

## [0.6.0] - 2026-09-14

### Added

- Relative `attachments/` and `media/` links in note previews can now download the linked file
  through the authenticated Nextcloud Notes API and open it in an installed Android app.
- Find in note now also searches the Markdown source while editing, highlights every match, and
  moves through matches without changing the note.

### Fixed

- Large Nextcloud accounts now prune stale local notes without exceeding older Android SQLite
  bind-variable limits, and malformed capabilities envelopes are reported as protocol errors
  (for [#6](https://github.com/qownnotes/qownnotes-android/issues/6)).
- Malformed Nextcloud update responses can no longer replace a local note's remote identity.

## [0.5.0] - 2026-09-13

### Added

- The remote trash dialog now has a search field that filters trashed notes by name.

### Changed

- Trashed notes in the remote trash dialog now show the deletion timestamp on a separate,
  smaller, muted line below the note name.

### Fixed

- Adding a Nextcloud account no longer crashes when the Nextcloud SSO response is empty or the
  OCS capabilities envelope is malformed. The app now reports a clear protocol error instead
  (for [#6](https://github.com/qownnotes/qownnotes-android/issues/6)).
- Note list and search queries now load only a lightweight note summary, avoiding the
  `SQLiteBlobTooBigException` that could occur when a single note's content exceeded the Android
  CursorWindow limit while reading many rows (for [#6](https://github.com/qownnotes/qownnotes-android/issues/6)).

## [0.4.0] - 2026-09-12

### Added

- Added a note-search filter for switching between title-and-content search and title-only search.
- Added note-list sorting by latest modification or by title in ascending or descending order.
- Added account management from the profile menu. It lists connected accounts, updates each
  account's shared Nextcloud Notes folder and new-file extension through the Notes API, and removes
  an account's local data without deleting its server notes or Nextcloud Files account.
- Added note-list swipe actions with visual markers: swipe right to toggle a note's favorite state
  and left to move it to trash. The gestures are enabled by default, and the new Settings dialog
  controls them and the existing note preview and category display preferences.

### Changed

- The note-list top bar now places search between the account profile image and an overflow menu.
  The profile menu contains only account actions; note creation, category filtering, trash,
  settings, and About are in the overflow menu. Search is more compact, and synchronization status
  remains visible while the note list scrolls. Focused search expands across the whole top bar and
  gains a back action that returns to the account and note actions while keeping the typed query.
- Account entries in the switch-account dialog now have clearer spacing around their profile images.
- The rename-note dialog now selects the current file name when opened, so typing replaces it.
- Web addresses written without Markdown link markers are now detected in note previews and the
  Markdown editor.
- Routine development builds and deployments now use Android's local debug key without requiring
  Vaultwarden access; explicit shared-key development recipes remain available.

## [0.3.3] - 2026-09-10

### Changed

- Account markers now use the user's Nextcloud profile picture, cached for offline use, instead of
  showing `user @ server` in the note-list app bar.
- Release APKs now use code and resource shrinking to reduce their download and installed size.

## [0.3.2] - 2026-09-08

### Changed

- Release packages no longer include the Android Gradle Plugin dependency-metadata signing block,
  allowing F-Droid to verify and publish the reproducible developer-signed APK.

## [0.3.1] - 2026-09-08

### Added

- Added GPL-3.0-only project licensing, F-Droid store metadata, privacy documentation, and an
  unsigned release-build check for F-Droid compatibility.
- Added deterministic F-Droid screenshot generation from fixed test data, with generated images
  retained as device-test CI artifacts.
- Added release-time signature-copy verification and deterministic full Git revision embedding to
  prepare the GitHub APK for reproducible F-Droid publication.

### Fixed

- The **Show category** note-list setting is now remembered independently for each account.

## [0.3.0] - 2026-09-07

### Added

- Conflicted notes can now load the current server version or preserve their local changes as a new
  note before loading the server version. Resolution fetches the note directly, so an unavailable
  server leaves the local conflict untouched.
- A per-account category selector filters the note list locally and offline. It defaults to
  **Undefined**, also offers **All categories**, remembers the selection, creates notes in the
  selected category, and hides QOwnNotes' internal `media` and `attachments` folder trees.
- Notes can be moved to the root, an existing category, or a new nested category from the note
  view's **Change category** menu action. Moves are saved offline and synchronized safely.
- Note edits are now checkpointed to local storage every five seconds during continuous typing, so
  an app crash cannot lose an indefinitely long in-memory editing session.
- An **About** menu item in the note list account menu shows the version number and short git
  commit hash. Both values link to the project's GitHub releases and commit page respectively.
- Renaming a note can optionally update the first Markdown heading to match the new file name.
  The rename dialog includes an **Update heading 1** checkbox that is enabled by default. The whole
  checkbox row is tappable, so the label is part of the target and screen readers announce one
  checked option instead of a box beside unrelated text.

### Changed

- Supplemental Markdown source highlighting now parses off the main thread and discards stale
  results, preventing whole-document regular-expression scans from blocking typing in large notes.
- Markdown images in the source editor are now highlighted as images rather than generic links.
- Remote images now load automatically in the note view. Local media images from Nextcloud notes
  are displayed using the Notes API attachment endpoint with SSO authentication. A **Load images**
  toggle in the note menu allows disabling image loading per note.

### Fixed

- Older asynchronous editor saves can no longer replace a newer draft after that newer draft has
  finished saving. Losing editor focus also checkpoints the current text locally.
- Opening and closing the editor without changing the note no longer leaves it pending or causes an
  unnecessary server update. The temporary edit reservation remains revision-guarded.
- The onscreen keyboard now closes reliably when leaving Markdown edit mode.
- Leaving edit mode no longer crashes. Editing is left after a note has been saved, and a coroutine
  resumes on whichever thread completed that save, so the keyboard and focus changes could reach
  the editor from a database thread and be rejected by the view hierarchy.
- Text shared from another application is now reliably opened after it becomes a note. Accepting
  the share cleared the state the accepting effect was keyed on, so the effect could be cancelled
  between writing the note and opening it, leaving the note in the list without showing it.
- Local `media/` images in Nextcloud notes now use the versioned Notes attachment endpoint instead
  of failing to load as red placeholders.
- Checkboxes in nested task lists can now be toggled in view mode; previously only top-level
  checkboxes responded to taps because the tap target was measured from the outermost list margin
  instead of the checkbox's actual position.

## [0.2.1] - 2026-09-04

### Fixed

- Stable GitHub releases now build directly with repository signing secrets, independently of the
  local Vaultwarden and SecretSpec signing workflow.
- Generated GitHub release notes no longer participate in source formatting checks.

## [0.2.0] - 2026-09-04

### Added

- Synchronized Nextcloud favorites with offline toggling, clickable stars, and favorites-first note
  and search-result ordering.
- A confirmed **Move to trash** action in the open note view.
- Automatic continuation for unordered, ordered, and task-list items when Return is pressed, with
  empty items ending the list.
- On-demand note version history and remote trash browsing through the optional Nextcloud
  QOwnNotesAPI app, including restoring versions and trashed notes.
- Continuous development APK publishing and versioned, signed GitHub release automation.

### Changed

- Switching accounts now opens an account chooser when more than two accounts are configured,
  while two-account switching remains a direct toggle.
- A newly added Nextcloud account now becomes the active account immediately.
- Unreachable-server errors in the note list and editor now offer a details dialog with
  local-server troubleshooting, sanitized exception text, and a copy action while confirming that
  local edits remain saved.
- Horizontal action bars now use recognizable icons with accessible descriptions; list and
  checkbox-list tools remain directly beside Undo and Redo in the editor.
- The note view now keeps Find and Edit as icon buttons and moves secondary actions into a compact
  three-dot menu.
- Existing note content is now syntax-highlighted immediately when edit mode opens, without waiting
  for the first text change.
- Continuous and stable release signing now validate missing GitHub secrets before installing the
  build environment, with documented commands for generating and configuring signing keys.
- Local development and release builds now retrieve their keystore and signing environment
  attachments from Vaultwarden and validate the variables through SecretSpec without retaining
  local copies.
- Newly created notes now open directly in edit mode with the cursor on a blank body line below the
  generated heading.
- The Markdown editor now scrolls as the cursor moves to keep the active line visible.
- Markdown source highlighting now explicitly covers headings, emphasis, strikethrough, lists,
  tasks, blockquotes, inline and fenced code, links, images, tables, wiki links, frontmatter, and
  HTML comments.
- Development and release build and deployment recipes now target their corresponding application
  variants.

### Fixed

- Pressing Return on an automatically opened empty list or checklist item now removes its marker
  even when the keyboard resets the caret after inserting the preceding line break.

## [0.1.0] - 2026-09-03

### Added

- Android 9 and newer support with a native Kotlin, Compose Material 3 interface and light and dark
  themes.
- Nextcloud account import through the Nextcloud Files Android app and Android Single Sign-On,
  including multiple accounts, account switching, reconnect handling, and local account-data
  removal.
- Nextcloud Notes API 1.2 or newer support with capability negotiation, incremental and chunked
  pulls, collection ETags, offline caching, and explicit authentication, permission, protocol,
  storage, conflict, and retryable error handling.
- Offline-first note creation and editing with stable local identities, debounced Room persistence,
  ETag-protected updates, canonical server response handling, and protection against stale network
  responses replacing newer local edits.
- QOwnNotes-compatible dated note names and initial Markdown headings.
- Note renaming with server filename sanitization support.
- Long-press multi-selection in the note list and durable deletion through the Nextcloud trash bin.
- Creation of a new note from text shared by another Android application, including shares received
  during onboarding or while the application is already open.
- Account-scoped offline search across note titles and content.
- Rendered Markdown with headings, lists, tables, strikethrough, task lists including the QOwnNotes
  indeterminate state, blockquotes, links, images, inline code, and syntax-highlighted fenced code.
- QOwnNotes wiki links, aliases, heading links, qualified paths, and legacy `note://` links with
  in-app navigation and broken-link styling.
- Fail-closed handling for raw HTML, unsafe links, remote images, private network addresses,
  oversized image responses, filesystem access, and QOwnNotes encrypted blocks.
- Selectable rendered note text with copy support while preserving link taps and scrolling.
- In-note text search with highlighted matches, next and previous navigation, and wraparound.
- Adjustable persisted note text size for both rendered and source views.
- Markdown source editing with asynchronous Markwon highlighting, supplemental QOwnNotes syntax,
  cursor and selection preservation, mobile formatting actions, and toolbar undo and redo.
- Read-only note presentation that prevents editing and renaming.
- Separate installable production and development applications named `QOwnNotes` and
  `QOwnNotes Dev`.
- JVM, MockWebServer, Room, Markdown widget, Compose, migration, and Android device test coverage.

[Unreleased]: https://github.com/qownnotes/qownnotes-android/compare/v26.12.1...HEAD
[26.12.1]: https://github.com/qownnotes/qownnotes-android/compare/v26.12.0...v26.12.1
[26.12.0]: https://github.com/qownnotes/qownnotes-android/compare/v26.11.5...v26.12.0
[26.11.5]: https://github.com/qownnotes/qownnotes-android/compare/v26.11.4...v26.11.5
[26.11.4]: https://github.com/qownnotes/qownnotes-android/compare/v26.11.3...v26.11.4
[26.11.3]: https://github.com/qownnotes/qownnotes-android/compare/v26.11.2...v26.11.3
[26.11.2]: https://github.com/qownnotes/qownnotes-android/compare/v26.11.1...v26.11.2
[26.11.1]: https://github.com/qownnotes/qownnotes-android/compare/v26.11.0...v26.11.1
[26.11.0]: https://github.com/qownnotes/qownnotes-android/compare/v26.10.10...v26.11.0
[26.10.10]: https://github.com/qownnotes/qownnotes-android/compare/v1.8.0...v26.10.10
[1.8.0]: https://github.com/qownnotes/qownnotes-android/compare/v1.7.0...v1.8.0
[1.7.0]: https://github.com/qownnotes/qownnotes-android/compare/v1.6.1...v1.7.0
[1.6.1]: https://github.com/qownnotes/qownnotes-android/compare/v1.6.0...v1.6.1
[1.6.0]: https://github.com/qownnotes/qownnotes-android/compare/v1.5.0...v1.6.0
[1.5.0]: https://github.com/qownnotes/qownnotes-android/compare/v1.4.0...v1.5.0
[1.4.0]: https://github.com/qownnotes/qownnotes-android/compare/v1.3.0...v1.4.0
[1.3.0]: https://github.com/qownnotes/qownnotes-android/compare/v1.2.0...v1.3.0
[1.2.0]: https://github.com/qownnotes/qownnotes-android/compare/v1.1.0...v1.2.0
[1.1.0]: https://github.com/qownnotes/qownnotes-android/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/qownnotes/qownnotes-android/compare/v0.10.0...v1.0.0
[0.10.0]: https://github.com/qownnotes/qownnotes-android/compare/v0.9.0...v0.10.0
[0.9.0]: https://github.com/qownnotes/qownnotes-android/compare/v0.8.0...v0.9.0
[0.8.0]: https://github.com/qownnotes/qownnotes-android/compare/v0.7.0...v0.8.0
[0.7.0]: https://github.com/qownnotes/qownnotes-android/compare/v0.6.0...v0.7.0
[0.6.0]: https://github.com/qownnotes/qownnotes-android/compare/v0.5.0...v0.6.0
[0.5.0]: https://github.com/qownnotes/qownnotes-android/compare/v0.4.0...v0.5.0
[0.4.0]: https://github.com/qownnotes/qownnotes-android/compare/v0.3.3...v0.4.0
[0.3.3]: https://github.com/qownnotes/qownnotes-android/compare/v0.3.2...v0.3.3
[0.3.2]: https://github.com/qownnotes/qownnotes-android/compare/v0.3.1...v0.3.2
[0.3.1]: https://github.com/qownnotes/qownnotes-android/compare/v0.3.0...v0.3.1
[0.3.0]: https://github.com/qownnotes/qownnotes-android/releases/tag/v0.3.0
[0.2.1]: https://github.com/qownnotes/qownnotes-android/compare/v0.2.0...v0.2.1
[0.2.0]: https://github.com/qownnotes/qownnotes-android/releases/tag/v0.2.0
[0.1.0]: https://github.com/qownnotes/qownnotes-android/releases/tag/v0.1.0
