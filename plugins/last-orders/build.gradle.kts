// Standalone build. Needs the minigames hub next to it (../minigames-hub) to compile against.
plugins {
    java
}

group = "com.pintland"
version = "1.0.0"

val paperVersion = providers.gradleProperty("paperVersion").getOrElse("1.21.11-R0.1-SNAPSHOT")

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://maven.maxhenkel.de/repository/public")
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
    // Optional: only used when the Simple Voice Chat plugin is installed.
    compileOnly("de.maxhenkel.voicechat:voicechat-api:2.6.0")
    testImplementation("io.papermc.paper:paper-api:$paperVersion")
    testImplementation(minigamesHub.output)
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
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
    archiveFileName.set("PintlandLastOrders-${project.version}.jar")
}
