// Local only: prints the desktop app's run classpath.
allprojects {
    if (name == "desktopApp") afterEvaluate {
        tasks.register("printCp") {
            val cp = project.extensions.getByType(org.gradle.api.tasks.SourceSetContainer::class.java).getByName("main").runtimeClasspath
            dependsOn(cp)
            doLast { File(System.getenv("CP_OUT")).writeText(cp.asPath) }
        }
    }
}
