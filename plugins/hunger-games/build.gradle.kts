plugins {
    java
}

group = "com.pintland"
version = "1.2.2"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://maven.maxhenkel.de/repository/public")
}

// The minigames hub API (src/minigamesApi): compiled against but never packaged. When the minigames hub is installed the
// real classes come from its jar; without it the hook class is never loaded.
val minigamesApi: SourceSet by sourceSets.creating

dependencies {
    "minigamesApiCompileOnly"("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    compileOnly(minigamesApi.output)
    compileOnly("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    // Optional: only used when the Simple Voice Chat plugin is installed. Never Citizens.
    compileOnly("de.maxhenkel.voicechat:voicechat-api:2.6.0")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(21)
}

tasks.jar {
    archiveBaseName.set("PintlandHungerGames")
}

tasks.processResources {
    val props = mapOf("version" to project.version)
    inputs.properties(props)
    filesMatching("plugin.yml") {
        expand(props)
    }
}
