package com.mediaviewer

/**
 * Stellar's version — the one place it's kept. The Android and desktop
 * builds read it from this file (see their build.gradle.kts), and the
 * update check compares it with the newest GitHub release's tag (v2.8 →
 * "2.8").
 *
 * Bump it BEFORE building the files for a new release, to the same number
 * (and [BUILD]) as the release's tag — otherwise that build thinks it's out of date and
 * keeps offering the update it already is.
 */
object AppVersion {
    const val NAME = "4.0.0.0"

    /**
     * Which build of [NAME] this is. While v3 is being finished every
     * release is called 3.0.0.0, so this is what tells them apart: it goes
     * up by 1 with every push to main and is never shown. The release's tag
     * carries it after a dash (v3.0.0.0-2), and without it the update check
     * and Android's installer would see two releases with the same number
     * and never offer the newer one.
     */
    const val BUILD = 118

    /** What the update check compares with a release's tag. */
    const val FULL = "$NAME-$BUILD"
}
