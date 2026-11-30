pluginManagement {
    includeBuild("build-logic")
}

rootProject.name = "pintland-minigames"

// Every folder under plugins/ that has a build.gradle.kts is picked up as a subproject automatically.
// Build one plugin with:  ./gradlew :<folder-name>:build   (jar lands in plugins/<folder-name>/build/libs)
file("plugins").listFiles()
    ?.filter { it.isDirectory && it.resolve("build.gradle.kts").exists() }
    ?.sortedBy { it.name }
    ?.forEach { dir ->
        include(":${dir.name}")
        project(":${dir.name}").projectDir = dir
    }
