plugins {
    java
}

group = "com.pintland"
version = "1.0.0"

val paperVersion = rootProject.property("paperVersion") as String
val javaRelease = rootProject.property("javaRelease") as String

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    // Provided at runtime by the server and by the PintEcon plugin; nothing is shaded.
    compileOnly("io.papermc.paper:paper-api:$paperVersion")
    compileOnly(project(":"))

    testImplementation("io.papermc.paper:paper-api:$paperVersion")
    testImplementation(project(":"))
    testImplementation(platform("org.junit:junit-bom:5.11.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.release = javaRelease.toInt()
    options.encoding = "UTF-8"
}

tasks.test {
    useJUnitPlatform()
}

tasks.processResources {
    val tokens = mapOf("version" to project.version.toString())
    inputs.properties(tokens)
    filesMatching("plugin.yml") {
        expand(tokens)
    }
}

tasks.jar {
    archiveBaseName = "PintEconDashboard"
    archiveClassifier = ""
}
