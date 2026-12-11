# ADR 0004: Android Markdown Presentation

Status: Accepted for Phase 2 and Phase 3

## Decision

Use Markwon behind interfaces in `markdown-android`. Compose hosts mature Android text widgets through `AndroidView`: a text view for rendered Markdown and an editable text widget with Markwon editor spans for source editing.

The concrete Markwon artifacts will be selected and license-checked when Markdown work begins. Portable preprocessing and internal-link parsing remain in `core`.

## Consequences

- Rendering and editor highlighting can evolve independently.
- Highlighting cannot alter source text, cursor position, or selection.
- Android widget behavior does not enter the portable core.
- The application theme must stay a `Theme.AppCompat` descendant, because the hosted AppCompat widgets take their default styles from AppCompat theme attributes. A framework-only theme leaves the editor without `focusableInTouchMode` and makes typing impossible.
- The hosted widgets are styled from two independent sources, so Compose colors must be passed into them explicitly.
- Anything that marks up a note for the reader, such as finding text in it, works on the rendered text. Rendering removes the source markers and shifts every offset, so source offsets cannot address the rendered note.
- A rendered note is held in a `SpannableString`, which has no watchers. Spans added to it after rendering must invalidate the view explicitly or they stay invisible.
- The rendered note is selectable text. A text view only offers selection when its movement method reports that it can select arbitrarily, which `LinkMovementMethod` does not, and that method also clears the selection on any touch outside a link. Link tapping is therefore built on top of a selection-capable movement method instead of the other way round.
- A tap on a decoded rendered image reports the image's bitmap and description to the app, which shows it in its own Compose viewer. The viewer reuses that bounded decode rather than reloading the image or opening its destination in another app, so authenticated attachment addresses stay private. A tap on an image that has not loaded does nothing, and does not open a link that wraps the image.
- A tapped image also reports which inline Markdown image it was rendered from, found by tagging the source and asking the renderer's parser, so image syntax inside code, reference-style images, and images in tables are never mistaken for it. Without a certain match the image can be annotated and copied, but not saved back into the note. Saving an annotated image edits the note only if that image's source text is still unchanged.
- Editor device tests must inject real key events, because setting widget text directly bypasses input focus.
- Note embeds are parsed and expanded for preview only. The app observes referenced note bodies
  in the current account, and the renderer gives each embedded tree its source’s link and media
  context. Task controls and image write-back targets must map only to the host’s own source.
