plugins {
    java
}

group = "com.pintland"
version = "1.1.0"

val paperVersion = project.property("paperVersion") as String
val javaRelease = project.property("javaRelease") as String

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://maven.maxhenkel.de/repository/public")
}

dependencies {
    // Versions live in gradle.properties.
    compileOnly("io.papermc.paper:paper-api:$paperVersion")
    // Simple Voice Chat is optional (softdepend). 2.5.0 is the oldest API with everything we use.
    compileOnly("de.maxhenkel.voicechat:voicechat-api:2.5.0")

    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed", "skipped")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = javaRelease.toInt()
    options.encoding = "UTF-8"
}

// The resource pack is zipped into the jar as pack.zip, so the plugin can host it itself.
val packZip = tasks.register<Zip>("packZip") {
    from("resourcepack") {
        exclude("README.md")
    }
    archiveFileName = "pack.zip"
    destinationDirectory = layout.buildDirectory.dir("pack")
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

tasks.processResources {
    val tokens = mapOf("version" to project.version.toString())
    inputs.properties(tokens)
    filesMatching("plugin.yml") {
        expand(tokens)
    }
    from(packZip)
}

tasks.jar {
    archiveBaseName = "PintlandHorror"
    archiveClassifier = ""
}
