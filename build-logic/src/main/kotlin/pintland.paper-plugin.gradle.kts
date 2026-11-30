// Shared conventions for every Paper plugin in this repo.
// Apply with:  plugins { id("pintland.paper-plugin") }
plugins {
    java
}

val pintland = extensions.create<PintlandExtension>("pintland").apply {
    paperVersion.convention(providers.gradleProperty("paperVersion").orElse("1.21.11-R0.1-SNAPSHOT"))
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly(pintland.paperVersion.map { "io.papermc.paper:paper-api:$it" })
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

tasks.named<ProcessResources>("processResources") {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filteringCharset = "UTF-8"
    filesMatching(listOf("plugin.yml", "paper-plugin.yml")) {
        expand(props)
    }
}
