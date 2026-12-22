// Standalone minigame build. Copy this folder to plugins/<your-game> and rename "FirstToThree" everywhere.
plugins {
    java
}

group = "com.pintland"
version = "1.0.0"

val paperVersion = providers.gradleProperty("paperVersion").getOrElse("1.21.11-R0.1-SNAPSHOT")

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

// The minigames hub's API and toolkit, only to compile against: on the server they come from the minigames hub itself.
val minigamesHub: SourceSet = sourceSets.create("minigamesHub") {
    java.srcDir("../../plugins/minigames-hub/src/main/java")
    java.include("com/pintland/minigameshub/api/**", "com/pintland/minigameshub/kit/**")
}

dependencies {
    "minigamesHubCompileOnly"("io.papermc.paper:paper-api:$paperVersion")
    compileOnly(minigamesHub.output)
    compileOnly("io.papermc.paper:paper-api:$paperVersion")
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(21)
    options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-Xlint:unchecked"))
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filteringCharset = "UTF-8"
    filesMatching(listOf("plugin.yml", "paper-plugin.yml")) {
        expand(props)
    }
}

tasks.jar {
    archiveFileName.set("PintlandFirstToThree-${project.version}.jar")
}
