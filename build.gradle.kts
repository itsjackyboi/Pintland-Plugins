// Root project: no code lives here. Each plugin is a subproject under plugins/.
tasks.register<Copy>("dist") {
    group = "distribution"
    description = "Builds every plugin and copies the jars into ./dist"
    subprojects.forEach { sp -> dependsOn("${sp.path}:jar") }
    from(subprojects.map { it.layout.buildDirectory.dir("libs") })
    into(layout.projectDirectory.dir("dist"))
}
