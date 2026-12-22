# Stellar — notes for working on this repo

Kotlin Multiplatform + Compose Multiplatform app (Android, iOS, Desktop JVM, Web wasm).
Shared UI lives in `shared/src/commonMain/kotlin/com/mediaviewer/ui/`.

## Design language (read before writing ANY new UI — the owner checks every one of these)

Stellar has two looks, switched by Settings → UI Customization → **v3 UI**
(`UiToggles.v3Ui`, on by default):

- **v3** is the look all new UI is designed for. The rules below are v3's.
- **v2** is the old glass look. It must keep working exactly as it did:
  never delete or restyle v2 UI, put v3's version beside it
  (`if (UiToggles.v3Ui) … else …`). Its own rules are at the end.

Before writing new UI, find the nearest existing v3 equivalent and copy it.

### v3

1. **Pages are black.** Plain OLED black (`Color.Black`, `dimSpaceColor`,
   `SpaceSky`), no tint, stars or gradient. (The login page, the loading
   animation and a profile's QR code keep their stars.)
2. **What sits on them is the solid profile color.** Buttons, bars, cards
   and rows use `v3Fill(tint)`: no gradient, blur, see-through tint or rim.
   The choice that isn't picked (a tab, a filter chip) is the same color
   darker (`v3Quiet`; a tint faded to 55% or less gives it). An icon that's
   on (liked, saved) is in the color on a white cell (`v3LitCell` +
   `v3LitIcon`). Build them from `LiquidGlassSurface`, `glassPanel`,
   `popupButtonFill` or `v3Panel`, which already do this. Yours on your own
   pages; a profile's or post's on theirs. Text and icons on it are white.
3. **One corner.** Everything rounded has the Launchpad buttons' corner:
   12dp, a third of the height on anything smaller. `RoundedCornerShape`
   and `CircleShape` from `ui.theme` give it whatever size they're asked
   for. Only profile pictures (`AvatarShape`) are round. The other choice is
   fully square, for anything that touches the screen's edges.
4. **Compact, edge to edge.** Bars fill the width and touch the edge or the
   bar next to them, with square corners. They don't float with a gap
   around them. Neighbouring cells are 1dp apart.
   A page's button bar is solid, 44dp tall, right on top of the dock.
5. **The dock** (`BottomDock`) is at the bottom of every page: Home,
   Explore, Create, Inbox, Profile. Icons are white; the open tab's, or one
   being pressed, is the profile color. Pages are laid out above it
   (`aboveDock`, and `navBarSpace` is 0 there), never under it. Don't repeat
   its buttons on a page.
6. **Popups are black** with a 1dp outline in the color and solid buttons.

### Both looks

7. **No unnecessary words.** No descriptions, subtitles, hints or helper
   lines under things that explain themselves (a toggle's name says what it
   does; a "Remove?" prompt needs no body text). When unsure, leave it out.
8. **Edges line up.** New UI starts and ends exactly where the UI around it
   does. Use the page's own edge, never a new number:
   - Profiles: `PROFILE_EDGE` (tabs, sub-filters, bio, Home rows).
   - Hub: 16dp (the search bar's edges); its pages too (Customize Hub).
   - Grids / Saved Posts / Explore: the filter chips' and tiles' edge.
   - Something centered in a wider slot (an avatar in a name column):
     offset the row so the *visible* thing lines up, not its slot.
9. **Spacing is consistent.** Gaps between stacked rows match the gaps
   already used on that page.
10. **Reuse the app's pieces**: `ProfileBackBubble` (Back, top left, title
    level with it), `ProfileSubFilterRow`/`FacetPill` (sub-filters and
    their Customize/Done style toggles), `LayoutRowsList` (draggable lists),
    `ConnectedChoice` (joined option buttons), `LayoutSectionDivider`
    (section names between lines), `PopupDeleteBubble` + `ReallyPrompt`
    (two-tap deletes that say "Really?", never red, reverting on a tap
    elsewhere), `FeedRowTitle` / `HubRowHeader` (row names, which follow the
    Hub / Home header settings).
11. **Text posts look the same everywhere**: the opened card's own layout
    (width, line breaks, letter size), scaled as a whole — never re-wrapped.

### v2 only

- Pages are a dim wash of the profile color with stars; buttons on them are
  clear glass (UI Customization → Gradient Buttons fills them).
- Popups are glass only while the Timeline is showing; everywhere else
  they're filled (`PopupStyle`).

## Popups (read before adding any popup, confirmation or dialog)

- Use `LocalPopup` / `PopupSheetSurface` / `ConfirmPopup`, or
  `Modifier.popupPanel` and `popupButtonFill`: they draw the right look for
  v3 and v2. Never a bare Box or a transparent panel.
- The page behind is blurred; a popup never dims the whole screen itself.
- Use `ConfirmPopup` (ui/ConfirmPopup.kt) for any "are you sure?" and pass it a
  real `backdrop` (the page's `GlassBackdrop`), never `backdrop = null`.
- Don't wrap new popups in `androidx.compose.ui.window.Dialog`: a Dialog is a
  separate window, so it dims everything and its glass can't blur the page.
  (New chat, Blocked Accounts and a few others still are.)
- From somewhere that can't draw over the whole app itself (a panel, a
  sheet, the emoji menu), set `LocalOverlays.confirm = ConfirmRequest(...)`;
  `LocalOverlayHost` shows it over the blurred app with the app backdrop.
- Bigger popups (sheets, pickers) go through `LocalOverlays` +
  `LocalOverlayHost` (see `FadingPopupHost`, `PopupSheetSurface`) and count
  toward `LocalOverlays.popupOpen`, which turns the app blur on.

## Version numbers (read before changing AppVersion.kt or tagging a release)

**While v3 is being built, every release is 3.0.0.0** (the owner's rule).
Don't change `AppVersion.NAME`; add 1 to `AppVersion.BUILD` with each push
to main instead. The build is never shown, but it's what makes updates work:

- The release tag is the version, a dash and the build: `v3.0.0.0-1`,
  `v3.0.0.0-2`, … The update check compares it with `AppVersion.FULL`, so a
  tag without the build (or with the wrong one) means the update is never
  offered, or offered forever. The release's title is just "Stellar 3.0.0.0".
- Android's versionCode includes the build (androidApp/build.gradle.kts), so
  each one installs over the last. Keep the + 1000 in it: it lifts 2.14.0.x
  above the old 2.14.4.0–2.14.6.0 test builds.

Once v3 is finished, versions go back to `A.B.C.D`, set in `AppVersion.NAME`:

- **A: overhaul.** A completely different app. Very rare: only when the
  owner says so.
- **B: update.** Big features and changes, e.g. 3.0.0.0 → 3.1.0.0.
- **C: fixes.** Bug fixes and optimization, nothing new. 3.1.0.0 → 3.1.1.0.
- **D: alpha builds only.** Goes up by 1 for each alpha/testing build.

## Conventions

- User-visible strings are English keys translated from
  `shared/src/commonMain/composeResources/files/i18n/*.json`; add every new
  string to all of them and run `python3 tools/i18n/extract.py --check`.
  (Exception: the calendar's long tail of fun days in util/HolidaysMore.kt
  is data, shown in English.)
- Shapes: use `com.mediaviewer.ui.theme.RoundedCornerShape` / `CircleShape`
  (they follow v3's one corner and Squared-Off Corners); `AvatarShape` /
  `TrueCircleShape` stay round.
- Settings are device-local; only the lists in `PrivateSyncSections` sync.
- PDS writes are debounced (`later(...)` in ProfileHome / PublicFolders) and
  counted against `PrivateSync.WriteBudget`; never write per keystroke or
  per drag step.
- Comments explain *why*, in plain words, matching the surrounding code.
