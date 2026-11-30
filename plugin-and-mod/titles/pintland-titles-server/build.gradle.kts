plugins {
    java
}

val junit = providers.gradleProperty("junit_version").get()
val gson = providers.gradleProperty("gson_version").get()
val wg = providers.gradleProperty("worldguard_version").get()

repositories {
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://maven.enginehub.org/repo/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:${providers.gradleProperty("paper_api_version").get()}")
    compileOnly("com.sk89q.worldguard:worldguard-bukkit:$wg") { isTransitive = false }
    compileOnly("com.sk89q.worldguard:worldguard-core:$wg") { isTransitive = false }
    compileOnly("com.sk89q.worldedit:worldedit-core:7.3.9") { isTransitive = false }
    compileOnly("com.sk89q.worldedit:worldedit-bukkit:7.3.9") { isTransitive = false }
    implementation(project(":pintland-titles-common"))

    testImplementation("com.google.code.gson:gson:$gson")
    testImplementation("org.junit.jupiter:junit-jupiter:$junit")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The card renderer lives in the plugin, so the looks, fonts and card art ship here, not in the mod.
// One copy of each on disk: shared/looks and the art folders the mockup tools write to.
val art = "../pintland-titles/src/main/resources/assets/pintland_titles"
tasks.processResources {
    val tokens = mapOf("version" to project.version.toString())
    inputs.properties(tokens)
    filesMatching("plugin.yml") { expand(tokens) }
    from("../shared/looks") { into("looks") }
    from("$art/font") { into("fonts") }
    from("$art/textures/card") { into("textures") }
    from("../licenses") { into("licenses") }  // the OFL must travel with the fonts
    from("../CREDITS.md")
}

tasks.jar {
    archiveBaseName = "PintlandTitles"
    archiveClassifier = ""
    dependsOn(":pintland-titles-common:jar")
    from(project(":pintland-titles-common").sourceSets.main.get().output)
}
