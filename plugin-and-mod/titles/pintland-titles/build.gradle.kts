plugins {
    id("net.fabricmc.fabric-loom-remap")
}

val mc = providers.gradleProperty("minecraft_version").get()

base { archivesName = "pintland-titles" }

repositories {
    maven("https://maven.fabricmc.net/")
}

dependencies {
    minecraft("com.mojang:minecraft:$mc")
    mappings(loom.officialMojangMappings())
    modImplementation("net.fabricmc:fabric-loader:${providers.gradleProperty("loader_version").get()}")
    modImplementation("net.fabricmc.fabric-api:fabric-api:${providers.gradleProperty("fabric_api_version").get()}")

    // Shared protocol, nested inside the mod jar (jar-in-jar).
    implementation(project(":pintland-titles-common"))
    include(project(":pintland-titles-common"))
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
    // The plugin draws the cards, so fonts, looks and card art ship in the plugin jar, not here.
    // Their source files stay in this folder because the mockup tools and the plugin build read them.
    exclude("assets/pintland_titles/font/**", "assets/pintland_titles/textures/card/**")
}

loom {
    runs {
        named("client") {
            programArgs("--username", "TitleTester")
        }
        // End-to-end check: joins the local test server (run/testserver, port 25567), waits for the
        // first-visit card, screenshots it as it fades in, then quits. See TESTING.md.
        create("testClient") {
            client()
            configName = "Test Client (autopilot)"
            runDir("run-test")
            programArgs("--username", "TitleTester", "--quickPlayMultiplayer", "localhost:25567")
            vmArgs("-Dpintland.titles.autopilot=true", "-Dpintland.titles.autopilot.quit=true")
        }
    }
}
