plugins {
    id("net.fabricmc.fabric-loom-remap")
}

val mc = providers.gradleProperty("minecraft_version").get()

base { archivesName = "pintland-regiontool" }

repositories {
    maven("https://maven.fabricmc.net/")
}

dependencies {
    minecraft("com.mojang:minecraft:$mc")
    mappings(loom.officialMojangMappings())
    modImplementation("net.fabricmc:fabric-loader:${providers.gradleProperty("loader_version").get()}")
    modImplementation("net.fabricmc.fabric-api:fabric-api:${providers.gradleProperty("fabric_api_version").get()}")

    // Shared protocol and geometry, nested inside the mod jar (jar-in-jar).
    implementation(project(":regiontool-common"))
    include(project(":regiontool-common"))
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
    accessWidenerPath = file("src/main/resources/pintland_regiontool.accesswidener")
    runs {
        named("client") {
            programArgs("--username", "RegionTester")
        }
        // End-to-end check: joins the local test server (run/testserver, port 25568), draws a polygon
        // and a box, resizes, snaps against a neighbour, sends and defines. See TESTING.md.
        create("testClient") {
            client()
            configName = "Test Client (autopilot)"
            runDir(providers.gradleProperty("testDir").getOrElse("run-test"))
            programArgs("--username", "RegionTester", "--quickPlayMultiplayer", "localhost:${providers.gradleProperty("testPort").getOrElse("25568")}", "--width", "1280", "--height", "720")
            vmArgs("-Dpintland.regiontool.autopilot.part=${providers.gradleProperty("testPart").getOrElse("regions")}")
            vmArgs("-Dpintland.regiontool.autopilot=true", "-Dpintland.regiontool.autopilot.quit=true")
        }
    }
}
