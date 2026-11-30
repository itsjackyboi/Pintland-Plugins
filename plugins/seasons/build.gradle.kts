plugins {
    java
}

group = "com.pintland"
version = "1.1.1"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    // Compiled against 1.21.4; the resulting jar loads on any 1.21.x Paper server.
    compileOnly("io.papermc.paper:paper-api:1.21.4-R0.1-SNAPSHOT")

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
    // Paper 1.21 runs on Java 21+. Built with whatever JDK Gradle is on, targeting 21.
    options.release = 21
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
    archiveBaseName = "PintlandSeasons"
    archiveClassifier = ""
}
