// A throwaway plugin for the test server only: it uses the play areas the way a minigame plugin would.
// Never put it on a real server.
plugins {
    java
}

repositories {
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://maven.enginehub.org/repo/")
}

dependencies {
    val wg = providers.gradleProperty("worldguard_version").get()
    val we = providers.gradleProperty("worldedit_version").get()
    compileOnly("io.papermc.paper:paper-api:${providers.gradleProperty("paper_api_version").get()}")
    compileOnly("com.sk89q.worldguard:worldguard-bukkit:$wg") { isTransitive = false }
    compileOnly("com.sk89q.worldguard:worldguard-core:$wg") { isTransitive = false }
    compileOnly("com.sk89q.worldedit:worldedit-core:$we") { isTransitive = false }
    compileOnly("com.sk89q.worldedit:worldedit-bukkit:$we") { isTransitive = false }
    compileOnly(project(":regiontool-server")) // only com.pintland.regiontool.api is used
}

tasks.jar {
    archiveBaseName = "ArenaProbe"
}
