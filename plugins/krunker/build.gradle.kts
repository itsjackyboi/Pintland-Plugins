plugins {
    java
}

group = "com.pintland"
version = "1.0.1"

val paperVersion = providers.gradleProperty("paperVersion").getOrElse("1.21.11-R0.1-SNAPSHOT")

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

// The minigames hub's API and toolkit, only to compile against: on the server they come from the minigames hub itself.
val minigamesHub: SourceSet = sourceSets.create("minigamesHub") {
    java.srcDir("../minigames-hub/src/main/java")
    java.include("com/pintland/minigameshub/api/**", "com/pintland/minigameshub/kit/**")
}

// A tiny arena for bot tests on a throwaway server. Its own jar, never part of the plugin.
val arena: SourceSet by sourceSets.creating

dependencies {
    "minigamesHubCompileOnly"("io.papermc.paper:paper-api:$paperVersion")
    compileOnly(minigamesHub.output)
    testImplementation(minigamesHub.output)
    "arenaCompileOnly"("io.papermc.paper:paper-api:$paperVersion")
    "arenaCompileOnly"(sourceSets.main.get().output)
    compileOnly("io.papermc.paper:paper-api:$paperVersion")

    testImplementation("io.papermc.paper:paper-api:$paperVersion")
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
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

tasks.test {
    useJUnitPlatform()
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
    archiveFileName.set("PintlandKrunker-${project.version}.jar")
}

tasks.register<Jar>("arenaJar") {
    from(arena.output)
    archiveFileName.set("KrunkerTestArena.jar")
}
