plugins {
    id("net.fabricmc.fabric-loom-remap")
}

val mc = providers.gradleProperty("minecraft_version").get()

base { archivesName = "pintland-log" }

repositories {
    maven("https://maven.fabricmc.net/")
}

dependencies {
    minecraft("com.mojang:minecraft:$mc")
    mappings(loom.officialMojangMappings())
    modImplementation("net.fabricmc:fabric-loader:${providers.gradleProperty("loader_version").get()}")
    modImplementation("net.fabricmc.fabric-api:fabric-api:${providers.gradleProperty("fabric_api_version").get()}")

    // Shared protocol, nested inside the mod jar (jar-in-jar).
    implementation(project(":pintland-log-common"))
    include(project(":pintland-log-common"))
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString(), "minecraft_version" to mc,
        "loader_version" to providers.gradleProperty("loader_version").get())
    inputs.properties(props)
    filesMatching("fabric.mod.json") { expand(props) }
}

loom {
    runs {
        named("client") {
            // Dev client name, so it is easy to spot in the test server's console.
            programArgs("--username", "LogTester")
        }
        // End-to-end check: joins the local test server (run/testserver, port 25566),
        // writes a note, opens the book, takes screenshots and quits. See TESTING.md.
        create("testClient") {
            client()
            configName = "Test Client (autopilot)"
            runDir("run-test")
            programArgs("--username", "LogTester", "--quickPlayMultiplayer", "localhost:25566")
            vmArgs("-Dpintland.log.autopilot=true", "-Dpintland.log.autopilot.quit=true",
                    "-Dpintland.log.autopilot.upload=" + rootProject.file("tools/testserver/fixtures/upload-test.png").absolutePath)
        }
        // Art preview: screenshots of the book with the test server's current art (see tools/preview).
        // -PpreviewLabel=name and -PpreviewItems=true pick the screenshot names and item tab icons.
        create("testPreview") {
            client()
            configName = "Test Client (art preview)"
            runDir("run-test")
            programArgs("--username", "LogTester", "--quickPlayMultiplayer", "localhost:25566", "--width", "1600", "--height", "900")
            vmArgs("-Dpintland.log.autopilot=true", "-Dpintland.log.autopilot.quit=true",
                    "-Dpintland.log.autopilot.preview=" + (project.findProperty("previewLabel") ?: "preview"),
                    "-Dpintland.log.autopilot.items=" + (project.findProperty("previewItems") ?: "false"))
        }
        // Captures daylight scenes (a village, trees, a creature) as test pictures for the sketch looks.
        create("testScenes") {
            client()
            configName = "Test Client (scene capture)"
            runDir("run-test")
            programArgs("--username", "LogTester", "--quickPlayMultiplayer", "localhost:25566", "--width", "1600", "--height", "900")
            vmArgs("-Dpintland.log.autopilot=true", "-Dpintland.log.autopilot.scenes=true", "-Dpintland.log.autopilot.quit=true")
        }
    }
}
