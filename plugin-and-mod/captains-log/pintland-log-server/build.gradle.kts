plugins {
    java
}

val junit = providers.gradleProperty("junit_version").get()
val sqlite = providers.gradleProperty("sqlite_version").get()
val gson = providers.gradleProperty("gson_version").get()

repositories {
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://maven.enginehub.org/repo/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:${providers.gradleProperty("paper_api_version").get()}")
    compileOnly("com.sk89q.worldguard:worldguard-bukkit:${providers.gradleProperty("worldguard_version").get()}") {
        isTransitive = false
    }
    compileOnly("com.sk89q.worldguard:worldguard-core:${providers.gradleProperty("worldguard_version").get()}") {
        isTransitive = false
    }
    compileOnly("com.sk89q.worldedit:worldedit-core:7.3.9") { isTransitive = false }
    compileOnly("com.sk89q.worldedit:worldedit-bukkit:7.3.9") { isTransitive = false }
    // Downloaded by Paper at startup through plugin.yml "libraries", so not bundled.
    compileOnly("org.xerial:sqlite-jdbc:$sqlite")
    implementation(project(":pintland-log-common"))

    testImplementation("org.xerial:sqlite-jdbc:$sqlite")
    testImplementation("com.google.code.gson:gson:$gson")
    testImplementation("org.yaml:snakeyaml:2.3")
    testImplementation("org.junit.jupiter:junit-jupiter:$junit")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.processResources {
    val tokens = mapOf("version" to project.version.toString(), "sqlite_version" to sqlite)
    inputs.properties(tokens)
    filesMatching("plugin.yml") { expand(tokens) }
}

tasks.jar {
    archiveBaseName = "PintlandLog"
    archiveClassifier = ""
    // Bundle the shared protocol classes into the plugin jar.
    dependsOn(":pintland-log-common:jar")
    from(project(":pintland-log-common").sourceSets.main.get().output)
}

// A test build: the same plugin plus test-overrides.yml, which unlocks everything in memory.
// Builds build/libs/PintlandLog-<version>-test.jar; never put it on the live server.
tasks.register<Jar>("testJar") {
    group = "build"
    description = "Plugin jar with every unlockable unlocked, for testing."
    archiveBaseName = "PintlandLog"
    archiveClassifier = "test"
    dependsOn(tasks.jar)
    from(zipTree(tasks.jar.flatMap { it.archiveFile }))
    from("src/testbuild") { include("test-overrides.yml") }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
