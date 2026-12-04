plugins {
    java
}

group = "com.pintland"
version = "1.6.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://maven.maxhenkel.de/repository/public")
}

// Game Night API (src/gameNightApi): compiled against but never packaged. When Game Night is installed the
// real classes come from its jar; without it the hook class is never loaded.
val gameNightApi: SourceSet by sourceSets.creating

dependencies {
    "gameNightApiCompileOnly"("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    compileOnly(gameNightApi.output)
    compileOnly("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    // Optional: only used when the Simple Voice Chat plugin is installed. Never Citizens.
    compileOnly("de.maxhenkel.voicechat:voicechat-api:2.6.0")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(21)
}

tasks.jar {
    archiveBaseName.set("PintlandMoleHunt")
}

tasks.processResources {
    val props = mapOf("version" to project.version)
    inputs.properties(props)
    filesMatching("plugin.yml") {
        expand(props)
    }
}
