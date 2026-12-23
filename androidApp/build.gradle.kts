// Thin Android app shell: applicationId, manifest, bundled assets and APK
// packaging. All Kotlin code and Android resources live in :shared
// (shared/src/androidMain for now; commonMain as the iOS port proceeds).
plugins {
    id("com.android.application")
}

// The version, from the one place it's kept (shared/.../AppVersion.kt).
val stellarVersion: String = Regex("NAME = \"([0-9.]+)\"")
    .find(rootProject.file("shared/src/commonMain/kotlin/com/mediaviewer/AppVersion.kt").readText())
    ?.groupValues?.get(1) ?: "1.0"
// Which build of that version (every v3 release is called 3.0.0.0).
val stellarBuild: Int = Regex("BUILD = ([0-9]+)")
    .find(rootProject.file("shared/src/commonMain/kotlin/com/mediaviewer/AppVersion.kt").readText())
    ?.groupValues?.get(1)?.toInt() ?: 0

android {
    namespace = "rechoraccoon.stellar"
    compileSdk = 35

    defaultConfig {
        applicationId = "rechoraccoon.stellar"
        minSdk = 26
        targetSdk = 34
        // A.B.C.D (see CLAUDE.md) → A·1000000 + B·10000 + C·100 + D, e.g.
        // 2.14.0.1 → 2140001: always higher for a newer release or alpha, so
        // the in-app update installs over the old one. (The 3.0.0.0 alpha,
        // numbered 300 by the old 2.8 → 208 scheme, can't block 2.14 as a
        // "downgrade".)
        // + 1000: the 2.14 test builds were numbered 2.14.4.0–2.14.6.0
        // (2140600) before 2.14 went back to 2.14.0.x on main, so without
        // it 2.14.0.2 (2140002) counted as older and phones that had a test
        // build refused to install it. Adding the same amount to every
        // version keeps the order between all later ones.
        // + the build: 3.0.0.0's builds would otherwise share one number.
        versionCode = stellarVersion.split('.').map { it.toIntOrNull() ?: 0 }.let { p ->
            p.getOrElse(0) { 1 } * 1_000_000 + p.getOrElse(1) { 0 } * 10_000 + p.getOrElse(2) { 0 } * 100 + p.getOrElse(3) { 0 }
        } + 1000 + stellarBuild
        versionName = stellarVersion
        // Size: only phone processors. The x86/x86_64 copies of every
        // native library (ONNX Runtime, MediaPipe, Filament, ML Kit …) are
        // for emulators and Chromebooks and made up a large share of the
        // APK; no Android phone uses them.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    buildTypes {
        release {
            // Size + speed: R8 drops library code the app never uses — most
            // of all the ~2,000 Material icons it doesn't draw. Stellar's own
            // classes and the native-backed libraries are kept whole and
            // nothing is renamed (proguard-rules.pro), so nothing that's
            // looked up by name can go missing. If a release build ever
            // misbehaves where a debug one doesn't, set this to false.
            isMinifyEnabled = true
            // (The "optimize" one lets R8 also make the code it keeps faster:
            // short calls are written out where they're made, and Compose's
            // notes for its own debugging tools, made in every single piece
            // of UI there is, are left out.)
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    // lifecycle 2.9's bundled lint checks were compiled against a newer lint
    // than AGP 8.7 ships and crash lintVital (IncompatibleClassChangeError in
    // NonNullableMutableLiveDataDetector). Lint never changes the APK, so
    // skip the release-time lint pass and that detector.
    lint {
        disable += "NullSafeMutableLiveData"
        checkReleaseBuilds = false
        abortOnError = false
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }

    // MediaPipe's native loader mmaps these asset files directly; if AAPT
    // compresses them (its default for any extension it doesn't
    // recognize), that mmap fails silently and FaceLandmarker/
    // HandLandmarker/PoseLandmarker.createFromOptions() all fail — which
    // reads as "tracking never starts, everything reports 0" with no
    // visible crash, since VrmModeScreen's helpers catch and log that
    // failure instead of throwing.
    androidResources {
        noCompress += listOf("task", "tflite")
    }
}

dependencies {
    implementation(project(":shared"))
}
