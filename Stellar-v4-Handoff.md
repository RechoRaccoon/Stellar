# Stellar v4: handoff

Everything a new chat needs to carry on building **UI Version v4**. Read
`CLAUDE.md` first: its rules still hold, and v4 is v3 with the changes below.

## How the owner works (follow these)

- **Never** look at old pull requests, or at anything the owner didn't give
  permission for, without asking first.
- **Never make a change that wasn't asked for.** If something can't be done, or
  a rule gets in the way, say so plainly; don't quietly work around it.
- Copy the files, edit, push. Pushing to `main` is allowed (the owner said so);
  bump `AppVersion.BUILD` by 1 with each push to `main` (CLAUDE.md). It's
  **54** now. Work happens on a `claude/…` branch, then `git push origin HEAD:main`.
- The owner wants **constant visual updates**: screenshots of the pages being
  changed, in v2, v3 and v4 side by side (see "Screenshots" below).
- Keep answers **short and simple**. When the owner asks a yes/no or "is it
  working", answer that first, plainly.
- Ask before guessing at an ambiguous request (e.g. "it shouldn't curve" meant
  the *shape* is flat edge to edge, not "no lens").

## What v4 is

Settings → Appearance → **UI Version**: v4 (default), v3, v2.
`UiToggles.uiVersion` (2/3/4), `UiToggles.v4Ui`, and `UiToggles.v3Ui` stays
**true** in v4 (v4 is built on v3). `UiToggles.glassLook` = v2 or v4. Whoever
had v2 picked keeps it; everyone else moved to v4. Switching versions calls
`MainViewModel.onUiVersionChanged`.

v4 = v3, plus what the owner liked of v2:

| Where | v4 | Files |
|---|---|---|
| Profile | v2's page of **tabs** (Posts/Reposts/Likes…) instead of stacks; tabs are v2's pills in v3's corner; v3's sub-filter cells (All/Media/Text/Sort), menu, dock, pull-to-refresh. `stackOpen` is always true in v4, so the VM loads whole tabs. Edit and Menu stay fixed and fade with scroll (as v3). | `ProfileOverlay.kt` (`v4` local), `MainViewModel` (openProfile, refreshProfile) |
| Profile links | v2's pills (`v3Links` false in v4) | `ProfileLinks.kt` |
| Look | **Glass with outlines** in v3's square shapes, instead of flat fills | `LiquidGlass.kt`, `V3Theme.kt`, `GlassTheme.kt` |
| Themes | The custom theme engine works exactly as in v3 (page shade, theme background, icons, font); v4's glass takes the theme's shades. The sky holds still as in v3 (`SpaceSkyControl.moving` is v2 only). | `SpaceSky.kt`, `glassTint()` |
| Dock | Glass over the pages, which run on **behind** it (`LocalDockBehind`, `glassDock`); bends only at its **top** edge | `Dock.kt`, `AppRoot.kt`, `compat/Compat.kt` (`navBarSpace` adds the dock's room) |
| Home | A **black bar** over the camera area (real cutout height, 30dp minimum) with "**12,481 users**" left and "● **63 online**" right, then the **search bar as its own flat, edge-to-edge glass bar**, bending at top and bottom, pinned while the stacks pass behind it. Counts hidden until the AppView answers. | `HomeFeeds.kt` (`GlassSearchHead`, `StellarCounts`) |
| Settings | **Glass Blur**: None (default) / Low / Medium / High | `UiToggles.glassBlur`, `SettingsPage.kt` |

## The glass engine (`ui/LiquidGlass.kt`)

Why v2 was slow: every glass panel drew the whole recorded page again,
magnified it, blurred it at 22dp, laid 3 more see-through layers on it, and
wrote its position into state every frame (recomposing pages while scrolling).
Recorded pages were also drawn twice.

v4's rules (keep them):
- **`Modifier.liquidGlass(backdrop, tint, shape, edges)`**: glass *over*
  something. One layer, one effect: optional blur, then one shader (compiled
  **once** for the app) that bends at the edges like a lens, splits colors a
  little, tints, dims for legibility, and draws a light line on top. Position
  is read at draw time, never kept in state. Only what's under the panel is
  drawn (clipped). `GlassEdges`: ALL, TOP (dock), TOP_AND_BOTTOM (bars across
  the screen).
- The effect sits in its **own layer under the content** (a `matchParentSize`
  box), never on the content, or icons/words get bent.
- **`Modifier.glassSheen(tint, shape)`**: glass on a plain page (tabs, pills,
  rows): a wash + v2's outline + light line, no capture at all. `glassRim` adds
  just the outline and light to something already see-through.
- **`Modifier.v3Surface(tint, filled, shape)`**: what v3 painted solid
  (`v3Fill` = filled, `v3Bar` = black). v3: unchanged. v4: filled → sheen;
  black → the bars' shade, see-through, a little of the color. About 60 places
  were switched to it. `v3Cell(on, tint)` does the same for joined cells.
- `recordBackdrop` in v4 draws the recorded layer instead of drawing the page a
  second time, and guards against a panel sampling a backdrop it sits inside
  (`LiquidGlass.recording`): that panel is frosted instead of looping.
- Shader platforms: Android 13+ AGSL (`androidMain/…/LiquidGlass.android.kt`),
  Skia SkSL on desktop/iOS (`…desktop.kt`, `…ios.kt`), none on the web.
  Without it (older Android, Performance Mode, web): frosted fallback.
- `LiteGlass.LIVE` is on in v4 (it was off in v3), so glass recording runs.
- Benchmark (CPU only, so only the comparisons mean anything): profile page
  while scrolling v2 59.5ms, v3 39.0ms, v4 41.3ms; ten glass panels v2 117ms,
  v4 36ms clear / 76ms with 5dp blur. The shader itself costs almost nothing;
  the blur is nearly all of it, which is why None is the default.

## Stellar's users and who's online

- **Record** `com.rechoraccoon.stellar.declaration`, key `self`, fields
  `createdAt`, `version: "1"` (LEXICON.md section 11, wording approved by the
  owner). Written at sign-in, or the next start for older accounts;
  each device checks once per account (`util/StellarDeclaration.kt`).
- **AppView** (`appview/`, Cloudflare Worker, free plan, deploys on push to
  `main` touching `appview/`): the reader follows `com.rechoraccoon.stellar.*`
  live and lists `declaration` holders, so they land in `users`. The total is
  the daily count (`Reader.countAll`), so new users show within a day.
- **`POST /online {"id"}`** → `{users, online, every}`. Who's online is the
  `Online` Durable Object (`appview/src/online.js`): a count in memory only,
  nothing written to D1. Keys are `hash(daily random salt, app's random id)`;
  **no IP address is used**. Each app waits `every` seconds between pings
  (longer as more are open) so a day stays under **15,000** pings; past
  **20,000** they're told to wait until tomorrow. The free plan stops the whole
  account (the owner's other sites too) at 100,000 worker requests or DO calls
  a day: keep it that way.
- App side: `MainViewModel.keepSayingOnline()` (v4 only, while the app is open
  and signed in; waits out a pending wait after coming back).
- Verified live: the AppView answered `{"users":10,"online":1,"every":300}`.

## Not done yet (next steps)

1. **Real refraction on the Timeline** (its bars and the button column over
   pictures). Today they're v3's see-through fill plus v2's outline and light
   (`v3Glass` + `glassRim`). They'd need the post's recorded backdrop, from
   *outside* the recorded box (see the recursion guard).
2. **Comments** and the **opened search page**: still v3 bars (now see-through
   via `v3Surface`), not `liquidGlass`.
3. **Popups**: v3's black panel became a see-through dark surface; the owner
   hasn't seen or approved popups yet.
4. The owner said "most of the UI isn't glass" on build 53. The `v3Surface`
   switch (build 54) is the answer to that; **check with the owner** which
   screens still look flat, with screenshots.
5. iOS hasn't been compiled here (desktop and Android have).
6. `CLAUDE.md` still describes v3's rules only. Updating it with v4's is the
   owner's call: ask before editing it.

## Building and screenshots here

- Cloud environment "**Stellar**" (personal) allows Maven, Google, Gradle and
  the AppView's host. Gradle is `/opt/gradle` (8.14); the repo has no wrapper
  jar. Copy `tools/v4-shots/*.gradle.kts` to `~/.gradle/init.d/` first.
- Desktop compile: `gradle :desktopApp:compileKotlin --no-daemon -q` (~4–8 min).
  Android: `gradle :shared:compileDebugKotlinAndroid` (needs the Android SDK and
  `local.properties`). **Never run two Gradle builds at once**: they block each other.
- AppView tests: `cd appview && npm ci && npm test`.
- Translations: add every new string to all 9 files with
  `python3 tools/i18n/add.py "Key" '{"de": …}'`, then
  `python3 tools/i18n/extract.py --check`.
- Screenshots: `tools/v4-shots/README.md` (renders real pages offscreen in v2,
  v3 and v4, with stand-in data).
