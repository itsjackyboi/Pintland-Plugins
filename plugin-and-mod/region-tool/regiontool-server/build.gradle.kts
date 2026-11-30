plugins {
    java
}

val junit = providers.gradleProperty("junit_version").get()
val gson = providers.gradleProperty("gson_version").get()
val wg = providers.gradleProperty("worldguard_version").get()
val we = providers.gradleProperty("worldedit_version").get()

repositories {
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://maven.enginehub.org/repo/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:${providers.gradleProperty("paper_api_version").get()}")
    compileOnly("com.sk89q.worldguard:worldguard-bukkit:$wg") { isTransitive = false }
    compileOnly("com.sk89q.worldguard:worldguard-core:$wg") { isTransitive = false }
    compileOnly("com.sk89q.worldedit:worldedit-core:$we") { isTransitive = false }
    compileOnly("com.sk89q.worldedit:worldedit-bukkit:$we") { isTransitive = false }
    implementation(project(":regiontool-common"))

    // The tests check our copy of WorldGuard's "is this block inside" rule against the real classes.
    testImplementation("com.sk89q.worldguard:worldguard-core:$wg") { isTransitive = false }
    testImplementation("com.sk89q.worldedit:worldedit-core:$we") { isTransitive = false }
    testImplementation("com.sk89q.worldedit.worldedit-libs:core:$we") { isTransitive = false } // WorldEdit's text classes
    testImplementation("com.google.guava:guava:${providers.gradleProperty("guava_version").get()}")
    testImplementation("com.google.code.gson:gson:$gson")
    testImplementation("org.junit.jupiter:junit-jupiter:$junit")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.processResources {
    val tokens = mapOf("version" to project.version.toString())
    inputs.properties(tokens)
    filesMatching("plugin.yml") { expand(tokens) }
    from("../CREDITS.md")
}

tasks.jar {
    archiveBaseName = "PintlandRegionTool"
    archiveClassifier = ""
    dependsOn(":regiontool-common:jar")
    from(project(":regiontool-common").sourceSets.main.get().output)
}
