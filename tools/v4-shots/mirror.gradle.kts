// Local only: Maven Central rate-limits this machine, so use Google's mirror of it.
val mirror = "https://maven-central.storage-download.googleapis.com/maven2"
fun org.gradle.api.artifacts.dsl.RepositoryHandler.mirrorFirst() {
    if (findByName("gmirror") == null) {
        val r = maven { name = "gmirror"; url = uri(mirror) }
        remove(r); addFirst(r)
    }
}
settingsEvaluated {
    pluginManagement.repositories.mirrorFirst()
    dependencyResolutionManagement.repositories.mirrorFirst()
}
allprojects {
    buildscript.repositories.mirrorFirst()
    afterEvaluate {
        // (Only where the project has repositories of its own: adding one
        // to an empty list would hide the settings' ones.)
        if (repositories.isNotEmpty()) { repositories.mirrorFirst(); if (repositories.findByName("Google") == null) repositories.google() }
    }
}
