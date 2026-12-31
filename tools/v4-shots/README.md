# v4 screenshots (local tool)

Draws Stellar's real pages offscreen (no phone, no window) with stand-in data,
in v2, v3 and v4, so they can be compared side by side. Used while v4 is built.
Nothing here is part of the app.

## Once per machine

1. Gradle 8.x and a JDK 21. Copy `mirror.gradle.kts` and `cp.gradle.kts` into
   `~/.gradle/init.d/` (Maven Central rate-limits cloud machines: the first
   uses Google's mirror of it; the second adds a `printCp` task).
2. Android SDK, only to compile the Android code: `local.properties` with
   `sdk.dir=…` (git ignores it).
3. Test pictures: any folder with `avatar.png`, `banner.png`, `post0.png` …
   `post11.png` (and `pattern.png` for the themed page).

## Each time

```bash
cp tools/v4-shots/Shot.kt.txt desktopApp/src/main/kotlin/com/mediaviewer/desktop/Shot.kt
```

Keep that copy out of git (`echo desktopApp/src/main/kotlin/com/mediaviewer/desktop/Shot.kt >> .git/info/exclude`).

```bash
gradle :desktopApp:compileKotlin --no-daemon -q
```

```bash
CP_OUT=/tmp/cp.txt gradle :desktopApp:printCp --no-daemon -q
```

```bash
SHOT_IMG=/path/to/pictures SHOT_OUT=/path/to/out SHOT_VERSIONS=2,3,4 SHOT_PAGES=own,other,home java -Djava.awt.headless=true -cp "$(cat /tmp/cp.txt)" com.mediaviewer.desktop.ShotKt
```

Pages: `own`, `other`, `themed` (a made-up light theme), `ownscroll`, `home`,
`homescroll` (and `ownscroll`: `SHOT_SCROLL` steps), `timeline`, `comments`, `blog`, `create`, `bench-glass` and `bench-profile` (frame times, appended to
`bench.txt`). `SHOT_BLUR=5` draws glass with a 5dp blur. Network errors in the
output are expected (the stand-in account doesn't exist).
