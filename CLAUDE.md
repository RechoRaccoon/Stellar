# Stellar — notes for working on this repo

Kotlin Multiplatform + Compose Multiplatform app (Android, iOS, Desktop JVM, Web wasm).
Shared UI lives in `shared/src/commonMain/kotlin/com/mediaviewer/ui/`.

## Design language (read before writing ANY new UI — the owner checks every one of these)

Stellar has two looks, picked in Settings → Appearance (v2: UI
Customization) → **UI Version** (`UiToggles.v3Ui`, on by default):

- **v3** is the look all new UI is designed for. The rules below are v3's.
- **v2** is the old glass look. It must keep working exactly as it did:
  never delete or restyle v2 UI, put v3's version beside it
  (`if (UiToggles.v3Ui) … else …`). Its own rules are at the end.
- **v3 has no browser, loading animations or making of polls.**
- **Nothing v3 doesn't show may run in v3**: no glass being recorded, no
  row, feed or poll loaded for a v2 page. Gate the loading, not only the
  drawing, and start it again in `MainViewModel.onUiVersionChanged`.

Before writing new UI, find the nearest existing v3 equivalent and copy it.

### v3

1. **Every page is one dark shade of its color, with stars** (`SpaceSky`,
   `v3SpaceColor`): your color on your pages, a profile's or a post's own on
   theirs, far from the shade buttons have. A DM fades from their color at the
   top to yours at the bottom (`bottomColor`), the only gradient there is. What
   lies on a page (the dock, bars, rows, cells, popups) is plain black.
   A color has to be there at once: whoever a list of posts is by is asked for
   together (`ProfileColorStore.learnBanners`), never one request each.
2. **A profile color has one shade**, `v3Fill(tint)`: never a lighter,
   darker or see-through version of it (but for `v3Glass`, rule 4), and no
   gradient, blur or rim.
   Buttons, bars and rows are filled with it (posts aren't, rule 5); text and icons on them
   are white. A list with one row per person (the chats, the
   notifications) isn't filled: its rows are black, from edge to edge,
   outlined in that person's color, thicker for something new
   (`v3ListRow`, `LIST_ROW_GAP`). Lists of feeds, lists, packs and folders
   (`CollectionRow`) are black too, touching, one hairline between them, with
   a square picture filling the start and one icon button at the end. What isn't picked or is off (a tab, a chip, a switch) is black
   with a 1dp outline in the color. An icon that's on (liked, saved) is in
   the color on a white cell (`v3LitCell` + `v3LitIcon`); the owner loves
   that look, keep it. Build from
   `LiquidGlassSurface`, `glassPanel`, `popupButtonFill` or `v3Panel`, which
   already do this; code shared with v2 mixes colors only through `shade`,
   `shadeText`, `wash` and `solidOr`. Your color on your own pages; a
   profile's or post's author's on theirs.
3. **One corner.** Everything rounded has the Launchpad buttons' corner:
   12dp, a third of the height on anything smaller. `RoundedCornerShape`
   and `CircleShape` from `ui.theme` give it whatever size they're asked
   for. Only profile pictures (`AvatarShape`) are round, and a profile that
   picked a square one has this corner too (`profileIconShape`; inside a
   frame `insideFrame`, for a video `cornerPercentOf`). The other choice is
   fully square, for anything that touches the screen's edges.
   **Every profile picture** is an `IconPicture` in its `iconShape` (or
   `profileIconShape`), so a moving or square one is that everywhere. Who has
   one comes from one list the AppView keeps (`/icons`), read once a start:
   never look an author up for it.
4. **Compact, edge to edge.** Bars fill the width and touch the edge or the
   bar next to them, with square corners. They don't float with a gap
   around them. Neighbouring cells are 1dp apart.
   A post in the Timeline is between two of them, as tall as each other
   (`TIMELINE_BAR`): the poster's (picture, name, Follow) from the top of the
   screen to below the camera, and its text, standing on the dock, which opens
   with a tap or by pulling it. The post is centered between the two. Its
   buttons are a column at the bottom right (Like, Repost, Save, Share, More),
   with the text's one free corner rounded beside them. More turns them all
   around to its own actions (`FlippingButtons`), one after the other from the
   bottom, moving up to let any extra ones in. They're filled
   like the text bar, 1dp apart, their icons white, or in the color on a
   white cell once they're on.
   **See-through is only for what lies over a picture**, like that text bar,
   and there is one amount of it: `v3Glass(tint)`, which lets a third
   of the picture through, with its words in `v3GlassText()`. Never another
   alpha, and never on something over plain black.
5. **Posts touch** each other and the screen's edges in every feed and grid,
   and so do the images of one post: no gap, corner or outline (`postGap`).
   In the Timeline a post's images each have the one corner and a 1dp outline
   in its author's color, `PROFILE_EDGE` apart (`MultiImageGrid`).
   A text post is black, with a hairline in its author's color between it
   and the next (`v3PostFill`). In the Timeline it's a card filled with the
   color; polls and quotes there are black with a 1dp outline in it
   (`postCardTint`).
   A profile is the exception: it has no tabs, just a grid of stacks two
   across (`ui/PlaylistGrid.kt`, `ProfileStacks.kt`), one for each kind of
   thing (Posts, Reposts, Reviews…), then its playlists. A stack is the
   newest 3 with the ones behind leaning to the right, each outlined in the
   color, the name centered underneath. Every stack fills the same square:
   square cards pile up, thin ones (posters) spread sideways, wide ones
   (vods) spread upwards (`StackShape`). The whole stack is centered, not
   its front card. Only the few posts a stack shows are loaded until it's
   opened, and those are kept for the next start (`SavedStacks`). A picture
   shown again somewhere bigger is asked for with `pictureAt(url)`, so it's
   never blank meanwhile; one that isn't loaded yet has its tiny one there
   (`SoonPicture`, `TinyPicture`), never black. **Opening one**, every post
   on screen flies from the stack to its place on the page it opens while the
   rest of the screen fades, and back again on leaving it (`StackFlight`).
   So the page has to start with those very posts, and a new kind of thing in
   a stack needs its `StackCard.id` on its tile (`Modifier.flightTile`).
   **A post opened from a grid does the same**: its tile grows into its place
   in the Timeline, each picture of it into its own (`Modifier.flightPart` on
   whatever draws a kind of post there). Nothing else moves or slides
   meanwhile, and what lies over a post in the Timeline (`Modifier.flightOver`:
   its bars and buttons) stays in front of it.
   **Pulling down refreshes** a profile, Saved Posts and History
   (`ui/PullRefresh.kt`), and what's new goes on top. Other feeds opened over
   a page close that way.
6. **The dock** (`BottomDock`) is at the bottom of every page, under a line
   in the color of the page or post that's open (`DockWears` for a page
   inside another): Home, DMs, Create, Inbox,
   Profile (your own icon, moving if yours does). Icons are white; the open tab's, or one
   being pressed, is the profile color. Pages are laid out above it
   (`aboveDock`, and `navBarSpace` is 0 there), and slide behind it, never
   over it. A page the dock opens has no Back button of its own.
   **Each tab stays where it was left** (`MainViewModel.TabPlace`): its page,
   post and scroll. Something new that a tab can have open has to be kept
   there too. Tapping the open tab does nothing. A list that a tab opens on
   uses `Dock.listState`.
   **A message box takes the dock's place** (`DockGivesWay`, `MessageInputBox`):
   the dock's own shape, with the text and plain icons in it, for a Status
   too. Not in part of a wide window. Its emoji and
   GIF menus are exactly as tall as the keyboard (`MenuPlace`), so swapping
   between them never moves it.
   **On its side** the phone keeps the dock on the same edge of the phone
   (`DockEdge`), and only its icons turn. A profile is split then: who it is
   at the left, its stacks at the right.
   A profile's left side is drawn smaller, as an upright phone would have it
   (`ProfileSideScale`).
   **Holding Profile** brings your other accounts up out of your icon, to slide
   onto (`AccountFan`), with a plus on top of them that adds one.
   **No page has a second bar** on top of it. Picking posts turns the dock
   itself into what can be done with them (`SelectionDock`), filled cells 1dp
   apart, until it's done. Don't repeat the dock's buttons on a page.
7. **Home is your feeds as stacks** (`HomeFeeds.kt`), like a profile's, with
   their names underneath, and Search as a bar at the top of the page itself,
   edge to edge: black from the screen's very top edge down, behind the camera,
   with a line in the color only under it (an opened Search's too). Only Home scrolls behind the camera.
   It's the homescreen, not the Hub. Put
   nothing else on it unless the owner asks.
   **Dragging works one way everywhere** (`ui/DragSort.kt`): hold until it
   lifts, the rest make room, and what can be removed is dropped on the trash
   that comes up above the dock's Create, shrinking into its icon.
   **Making a feed**: a stack like the others, filled with the color, with a
   plus on its front card (`AddStack`), where the next stack would be, always on Home, on your profile while it's being
   edited (a tap on a playlist edits it then). It opens `FeedMaker`: a
   popup with a name and one box for tags and people, written like e621 does
   it (`wolf -cat ~dog @someone`, see `util/FeedQuery.kt`). No kinds, order,
   lists or anything else. What a word could be is right under the box:
   tags, or people once it has an "@" before it, never both. What a feed from before has that can't
   be typed (a list) stays, to be taken out with a tap.
   With only people in the box, it can also be made into a **Profile Stack**
   (`LocalFeed.isProfiles`, `ui/PeopleStack.kt`): their icons on the stack, and a
   page of them three to a line, which its owner drags into any order. That
   order is what everyone sees; whoever is added goes last. No tabs, no Sort. (On the stack each
   icon has its own shape, with no card around it: `StackShape.ICONS`.) With a tag added it's just a feed
   again, and editing either one with only people in it can save it as the other.
   **How a feed is laid out follows what it shows** (`LocalFeed.videoLayout`):
   only tall videos looks like TikTok, only wide ones like YouTube, nothing
   else has a layout of its own, and the square grid setting wins over both.
 **Create** (`NewPost.kt`) opens straight on a post: a page of what will be posted, as it
   will look, written right there: every post and
   every row of a blog is its own field on the page, with you beside it. Back
   and Next are at the top (`CreateHeader`), with what's being made between
   them (Post, Blog or Textshot), and what can be put in it
   is one row of plain icons in the dock's place (`CreateBar`), with what's left
   of a post's letters. A thread's posts each have an X. Textshot is one of
   the icons, and Blog (the blog icon) is right of it: tapped again, it's a
   post, and what's written in each is kept. A Textshot's caption ("Post
   Caption") is on top, as big as a blog's title, and its picture shows from
   the start, with the field's placeholder until something's written.
   The page of four squares that came before it (Post, Blog, VRM Cam, Editor:
   `CreateChoices`) is disabled, not deleted: VRM Cam and Editor are switched
   off (`Features`), and nothing opens it now. There are no modes, titles, statuses or polls: a post is whatever is put in
   it (one video or up to ten pictures), and one too long goes on in the next.
   What a thing on that page can have done to it is on it (ALT, Thumbnail, X).
   A tap on a picture shows it whole. Its Post is always Next, to the **Tags** page (`TagsPage.kt`): everything
   to pick is a cell that's there to be tapped, and Post is at the top there
   too, once five are picked (`PostTags.MIN_TAGS`; "3/5" until then; a post of only words, a Textshot or a blog needs none). They're
   typed in small letters with _ for spaces, right as they're typed. There are no tags of ours, only the user's own, in My Tags and
   categories they make (private data, synced; only the tags themselves are
   ever in a post's record). The + after them becomes the one being typed right
   where it is, growing with its words; Enter or a tap elsewhere adds it, there's
   no button for it. Edit, at the bottom right, turns them into fields the way
   More turns a post's buttons (`FlippingButtons`). The tags are written flat,
   without how the page groups them (`PostTags`, LEXICON.md section 5).
   What a stack shows stays until the new posts' pictures are ready
   (`loadPictures`), and what an open page shows never moves for new ones.
   **Search** is Home's own bar, opened (`OpenedSearchBar`): Back slides in whole
   from the left edge and the search button from the right one, with no lines between them: it's one bar. Tabs and
   filters are `EdgeCells`, here and on every page: cells from edge to edge
   sharing their lines. They're a part of the page and scroll away with it
   (`ScrolledHeader` where each tab has a list of its own); only the search
   bar stays. The kinds of post all fit without scrolling (`fit`): All,
   Media, Text and, at the far right, Sort (`SortCell`), which drops down its
   list. Media, tapped once it's picked, drops down Images and Videos
   (`DropCell`). Long rows (people, feeds, lists) are square, from
   edge to edge, a picture or a button at an end filling it.
   **e621** posts can be in any feed: go by the post (`item.e621PostId`), never
   by the mode the app is in. A feed whose posts need an account that isn't
   there keeps its stack (`e621Cards`), and says so when it's opened.
   **The Inbox has tabs** (`InboxTab`): Bluesky's own, by its names and in its
   order (but Post Alerts, which the owner doesn't want yet), and From Stellar, for what Stellar itself says to someone (a
   moderation action, an invitation), which All has too. A tab asks for
   nothing until it's opened. From Stellar never asks the AppView itself: it's
   what `Moderation.learnMe` and `check` were told anyway (`notes`).
   **DMs has Communities in it**: a row of your spaces at the top, your DMs
   first in it (`SpaceRow`), in Colibri's own shape (10px corners), not v3's.
   What's picked is shown underneath: the chats, or
   the space's banner (edge to edge, nothing around it) and its channels.
8. **Popups are black** with a 1dp outline in the color and solid buttons.
   Bigger ones with things lying on them (`PopupSheetSurface`: Add To, Share,
   Folders) have a page's dark shade instead, and their rows are `popupCell`s:
   black, filled with the color once picked.
   The page behind is dimmed, not blurred.
   **A page's own buttons** (New Chat, a title's or a blog's) are `PageActions`:
   the Timeline's column at the bottom right, with words if it needs them.
   **Dividers** on a profile are bands of its color from edge to edge, named in
   the middle, with stacks above and below (`util/BoardPlaces.kt`; kept in the
   `settings` record). While it's edited there's one with a plus at the bottom;
   a tap on one names it right there (`NameHere`).
   **A profile's stacks** are one board (`StackBoard`), so one that comes or
   goes only moves the others. In edit mode they're dragged into any order,
   an X deletes one you made, and the eye hides one: a hidden feed leaves your
   public repo for your private data (`ProfileHome.hide`). Posts, Reposts and
   Likes are always there. Homescreen feeds are private data, never public.
   Stacks compose front card first, and never wait for each other to load.
9. **Menus come in from the right** (`ProfileMenu`): as tall as the screen,
   85% of its width, black, a line in the color at their edge, icon + name
   rows. They push the page (dock and all) out of the way, not cover it.
   Everyone else's profile has one too, beside an icon Follow, with Message,
   Share, Report, Block and the rest (`ProfileMenuRow`).
   They follow the finger; a tap beside them, a pull to the right or Back
   closes them.
   Every page opened from one comes in from the right over it and leaves to
   the right, back to the open menu (`PageSlide.go`, `toMenu`); Back again
   closes that.
   **Saved Posts** opens on a stack for each folder (`SavedStacks.kt`),
   Bookmarks first until it's dragged elsewhere among them ("" in the order); Back goes from a folder to the stacks, then to the menu.
   Folders are private, always (`util/PublicFolders.kt` only takes down what's
   left of public ones), and have a name and nothing else: no cover, layout or
   privacy. They're dragged and trashed like Home's stacks, never sorted by
   themselves, and a new one is last. New Folder's own stack becomes the
   folder, with its name typed under it (`FolderMaking`, `NameHere`; the same in
   Add To). A folder is renamed in its page's header. Its posts follow Sort, and
   can't be dragged.
   **Editing happens where the thing is**, not in a popup: your profile's
   Edit (`ProfileEditMode.kt`) turns the page itself into fields. What can
   be tapped to change a picture has `UploadTint` over it, what can be typed
   in shows a typing mark, everything else dims (`LocalPageEdited`), and the
   dock swaps to that mode's own buttons. The Edit button becomes a
   checkmark that saves; Back asks before losing changes.
   **Settings** (`ui/SettingsHome.kt`) has no dock and no dropdown sections:
   a page of tiles, one for each `SettingsGroup`, each opening a page of its
   own; About and Support Recho are the row at the bottom, and Dev Tools
   (hold the "Settings" title for 10 seconds) goes below them. A new setting goes inside `On(SettingsGroup.X)`, has a picture in
   `settingIcon`, and shows its choices as cells (`SettingChoice`), never in
   a dropdown unless there are too many to show. What only changes another
   setting is in that one's block, with no line between them. How posts are laid out in
   grids is picked there (Appearance), not on the pages.
10. **One way of moving** (`ui/theme/Motion.kt`): fast, and easing into
    place. Import `tween` and `spring` from `ui.theme`, never Compose's own,
    and pass `motion()` where Compose has a default (`fadeIn(motion())`).
    - `Motion.QUICK` (100ms): something small changes where it is, like a
      press, a fade or an icon.
    - `Motion.STANDARD` (160ms): something moves or opens, like a popup, a
      menu, a tab or a row.
    - `Motion.LARGE` (220ms): something the size of the screen.
    - `Motion.FLIGHT` (280ms, on `Motion.GLIDE`): only posts flying to
      a page or the Timeline, which are meant to be seen going.
    - Sliding from post to post (and between a post's pictures) keeps the
      time it always had (`Motion.asGiven`), never one of the above.
    - One curve, `Motion.EASE`: at full speed from the first frame, then
      easing into place. Never one that starts slowly, it feels heavy.
      What's about to move is composed before it's asked for.
    - One spring, for what pops or follows a finger. Nothing waits longer
      than 40ms to start.
    - What shoots out from under a finger (the shortcuts wheel) uses
      `Motion.burst()`, with a haptic tick on each thing the finger crosses.
    - A post's buttons each play a move of their own when pressed
      (`PostButtonIcon`, `ButtonMove`): Like turns over once, Repost goes around, Save
      slides up, Share flips. A new one gets one too.
    - Nothing pretends to load: no shimmer where a stack will be, it's just
      there once it is.
    - What's pulled open by hand bounces as much as it was thrown
      (`Motion.bounce(force)`): one swing past the end, then a soft landing,
      never a wobble. A tap hardly bounces.
    - Things leave the way they came. Loops, progress and the big scenes
      (loading, shatter, message effects) keep their own time.

### Themes (v3 only)

Settings → Appearance → **Themes** (`util/Themes.kt`, `ui/ThemeMaker.kt`). A
theme changes the shade the profile color has on buttons, on bars and on
pages, the icons, the font, and the background behind every page. "Stellar"
changes none of them and has to stay exactly as it is.

- **What's black in v3 is `v3Bar(tint)`**, never `Color.Black`: the dock, bars,
  menus, popups, rows, posts of only words, whatever isn't picked. A theme can
  have a light shade there. What's black on something white is `v3Dark(tint)`,
  the picked one among black cells `v3Picked(tint)`, and a field sunk into a
  popup `sunken(alpha)`. Only what's behind a picture or video stays black.
- **Import `Icon`, `CircularProgressIndicator` and `background` from
  `ui.theme`**, never Compose's own, and
  `Text` from `i18n` (`PlainText` for words that aren't translated). That's
  all it takes: an icon becomes the theme's picture, and white words turn dark
  by themselves on a light color (`ThemeInk`). What's drawn by hand in white
  asks `rememberInk()`. Compose's own `Icon` (imported `as PlainIcon`) only
  where a theme's picture mustn't show (a label for NSFW, say).
- A `TextStyle` made from nothing has no font: merge it into
  `LocalTextStyle.current`, or a theme's font isn't used there.
- **A color that's kept or worked with is the plain one** (`ownSelfTint`,
  `ProfileColors.own`); what's drawn goes through `v3Fill` / `v3SpaceColor`.
- An icon that gets a picture is a slot in `ThemeStore.SLOTS`, by its Material
  name. A theme without a picture for it shows Material's.
- **Babyfur isn't built in**: it's the owner's own published theme. Its files are
  only still here for whoever wore it before that (`ThemeStore.keepBabyfur`).
- One `ThemeBackground` plays for every page at once. Nothing else animates it.
- **Published themes** (`util/ThemeCloud.kt`, `ui/ThemeBrowse.kt`, `appview/src/themes.js`,
  LEXICON.md section 7) are public records of their maker's, with their files;
  the AppView lists them and has only what a card shows. An installed one is a
  copy in `ThemeStore.made`, which stays whatever happens to the published one.
  They're listed at once, and moderated after (`ModLimit.THEME` takes one down).
  Something new that a theme can have goes in the record too, and what's read
  from someone else's is never trusted (`ThemeStore.install` opens it first).
- Making a theme is one page that never scrolls, and the app wears the theme
  while it's made (`ThemeDraft`).

### Both looks

11. **Existing words stay.** Redesigning something never rewords it (a field's
   preset text, a name) unless the owner asks.
   **No unnecessary words.** No descriptions, subtitles, hints or helper
   lines under things that explain themselves (a toggle's name says what it
   does; a "Remove?" prompt needs no body text). When unsure, leave it out.
12. **Edges line up.** New UI starts and ends exactly where the UI around it
   does. Use the page's own edge, never a new number:
   - Profiles: `PROFILE_EDGE` (stacks, sub-filters, bio).
   - Hub: 16dp (the search bar's edges); its pages too (Customize Hub).
   - Grids / Saved Posts / Explore: the filter chips' and tiles' edge.
   - Something centered in a wider slot (an avatar in a name column):
     offset the row so the *visible* thing lines up, not its slot.
13. **Spacing is consistent.** Gaps between stacked rows match the gaps
   already used on that page.
14. **Reuse the app's pieces**: `NameAndHandle` (a name with its handle beside
    it, never two weights), `ProfileBackBubble` (Back, top left, title
    level with it), `ProfileSubFilterRow`/`FacetPill` (sub-filters and
    their Customize/Done style toggles), `LayoutRowsList` (draggable lists),
    `ConnectedChoice` (joined option buttons), `LayoutSectionDivider`
    (section names between lines), `PopupDeleteBubble` + `ReallyPrompt`
    (two-tap deletes that say "Really?", never red, reverting on a tap
    elsewhere), `FeedRowTitle` / `HubRowHeader` (row names, which follow the
    Hub / Home header settings).
15. **Text posts look the same everywhere**: the opened card's own layout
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
- The page behind is blurred (v3: dimmed) by the page; a popup never dims
  the whole screen itself.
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

**Every release is 4.0.0.0 now** (the owner's rule: v4 is the default, and
the version stays there).
Don't change `AppVersion.NAME`; add 1 to `AppVersion.BUILD` with each push
to main instead. The build is never shown, but it's what makes updates work:

- The release tag is the version, a dash and the build: `v4.0.0.0-111`,
  `v4.0.0.0-112`, … The update check compares it with `AppVersion.FULL`, so a
  tag without the build (or with the wrong one) means the update is never
  offered, or offered forever. The release's title is just "Stellar 4.0.0.0".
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
- e621 answers posts in the format asked for by name (`E621Api.format`).
- The AppView (`appview/`, a Cloudflare Worker, `network/AppView.kt`) knows
  every Popfeed review, every post made in Stellar and everyone's tags: Search's
  Titles and Tagged tabs and a title's reviews ask it (v3 only), and whose
  icon moves or is square. It never
  holds pictures or links to them, only the id of a cover a review keeps on
  Bluesky (Wikipedia's is for titles without one). Its workflow deploys it.
  The owner's other sites share its Cloudflare account, so it keeps to a
  small daily budget (`appview/src/budget.js`): no query may read a whole
  table, and every new one is counted (`metered`).
- **Tags are everyone's** (`util/TagCloud.kt`, `appview/src/tags.js`,
  LEXICON.md section 6): what someone adds or votes on is a record of theirs,
  what the AI finds is private (a Space, then the AppView, which doesn't keep
  who sent it; never a public record, and no AI tagging without a Space) and goes out many posts at once, and
  the AppView adds it all up once a day. Search asks it, in v3 and v2; nobody
  downloads a dataset. No tag is kept on the device, by hand or by AI, only which posts the
  tagger looked at. What a device kept from before is never read, shown or searched;
  v2's Tag Datasets can still export it.
  Under a post they're a list of rows (`PostTagList`), a tag's own page has
  bubbles (`TagPage`), and many posts are tagged on one page (`ManyTagsPage`).
  What only an AI found is labeled "AI", under everything people said, and is
  only shown with **Show AI Tag Result** on (Settings → Tagging, off by default):
  search, and a post's Tags page.
  A tag is shown as it's written, underscores too, and typed like on Create's
  Tags page (`PostTags.asTyped`).
  Suggestions while typing are the AppView's own tags (`util/TagNames.kt`), never
  e621's list, but in the e621 tab. e621's posts can't be tagged.
- **Linked tags** (`appview/src/links.js`) are applied when a question is
  answered, never written into what people said. Only trusted taggers, admins and
  the owner link. Who can become trusted is `TRUST` in `tags.js`, how fast one can
  tag is `pace.js`; the Transparency page says both, keep them the same.
- **Moderation** (`appview/src/mod.js`, `util/Moderation.kt`,
  `ui/ModerationPages.kt`): the AppView checks who signed every request and
  decides; the app only knows which buttons to show. The owner's account is
  the Worker's secret `OWNER_DID`, never in the code. Anything that can be
  taken from someone asks `Moderation.stops(limit)` first, in v3 and v2.
  An invitation is only ever told by the signed `me` (`Moderation.learnMe`), and
  shows in the invited one's Inbox; every app asks that, so keep it rare.
  The Tags tab of Transparency says how votes count (`tagsOf` in `tags.js`), what
  trusted taggers can do and how old an account has to be (`born.js`): keep them
  the same.
  Every vote is one point. Whoever may link approves or removes instead of voting
  (`judge`), and the server alone checks who that is; who decided what
  (`judged`) is only ever told to them.
  Someone's accounts on one device vote on a tag once between them
  (`TagCloud.saidHere`): only the device knows which belong together, never tell
  the server.
  The Moderate page takes up to 100 posts at once. What it's opened with may be
  someone else's post (a tag's), what's typed in has to be theirs.
- **Blogs** made in Stellar are in the AppView too (`blogs`, LEXICON.md section 8),
  for a search later. Nothing shows them yet, and no post search has them.
- Settings are device-local; only the lists in `PrivateSyncSections` sync.
- PDS writes are debounced (`later(...)` in ProfileHome / PublicFolders) and
  counted against `PrivateSync.WriteBudget`; never write per keystroke or
  per drag step.
- Comments explain *why*, in plain words, matching the surrounding code.
