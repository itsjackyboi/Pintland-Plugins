plugins {
    java
}

group = "com.pintland"
version = "1.0.0"

val paperVersion = project.property("paperVersion") as String
val javaRelease = project.property("javaRelease") as String

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    // Paper is the only dependency. Versions live in gradle.properties.
    compileOnly("io.papermc.paper:paper-api:$paperVersion")
}

tasks.withType<JavaCompile>().configureEach {
    options.release = javaRelease.toInt()
    options.encoding = "UTF-8"
}

tasks.processResources {
    val tokens = mapOf("version" to project.version.toString())
    inputs.properties(tokens)
    filesMatching("plugin.yml") {
        expand(tokens)
    }
}

tasks.jar {
    archiveBaseName = "PintlandMinigames"
    archiveClassifier = ""
}
