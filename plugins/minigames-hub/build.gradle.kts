// Standalone Paper plugin build.
plugins {
    java
}

group = "com.pintland"
version = "2.5.0"

val paperVersion = providers.gradleProperty("paperVersion").getOrElse("1.21.11-R0.1-SNAPSHOT")

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://maven.maxhenkel.de/repository/public")
}

// The Region Tool's play area types, only to compile against: on the server they come from the Region Tool itself.
val regionToolApi: SourceSet = sourceSets.create("regionToolApi")

dependencies {
    "regionToolApiCompileOnly"("io.papermc.paper:paper-api:$paperVersion")
    compileOnly(regionToolApi.output)
    // Optional: only used when the Simple Voice Chat plugin is installed.
    compileOnly("de.maxhenkel.voicechat:voicechat-api:2.6.0")
    compileOnly("io.papermc.paper:paper-api:$paperVersion")
    testImplementation("io.papermc.paper:paper-api:$paperVersion")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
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
    archiveFileName.set("PintlandMinigamesHub-${project.version}.jar")
}
