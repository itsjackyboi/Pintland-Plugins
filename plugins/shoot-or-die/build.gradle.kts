// Standalone Paper plugin build (conventions inlined from the old pintland.paper-plugin).
plugins {
    java
}

group = "com.pintland"
version = "1.2.1"

val paperVersion = providers.gradleProperty("paperVersion").getOrElse("1.21.11-R0.1-SNAPSHOT")

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

// The minigames hub API (src/minigamesApi): compiled against but never packaged. When the minigames hub is installed the
// real classes come from its jar; without it the hook class is never loaded.
val minigamesApi: SourceSet by sourceSets.creating

dependencies {
    "minigamesApiCompileOnly"("io.papermc.paper:paper-api:$paperVersion")
    compileOnly(minigamesApi.output)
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
    archiveFileName.set("ShootOrDie-${project.version}.jar")
}
