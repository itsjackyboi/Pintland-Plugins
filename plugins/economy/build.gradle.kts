plugins {
    java
}

group = "com.pintland"
version = "1.0.0"

val paperVersion = project.property("paperVersion") as String
val javaRelease = project.property("javaRelease") as String
val vaultVersion = project.property("vaultVersion") as String
val worldGuardVersion = project.property("worldGuardVersion") as String
val worldEditVersion = project.property("worldEditVersion") as String
val citizensVersion = project.property("citizensVersion") as String
val esguiApiVersion = project.property("esguiApiVersion") as String

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://maven.enginehub.org/repo/")
    maven("https://maven.citizensnpcs.co/repo")
    maven("https://jitpack.io")
}

dependencies {
    // Everything is provided by the server at runtime; nothing is shaded.
    compileOnly("io.papermc.paper:paper-api:$paperVersion")
    compileOnly("com.github.MilkBowl:VaultAPI:$vaultVersion") { isTransitive = false }
    compileOnly("com.sk89q.worldguard:worldguard-bukkit:$worldGuardVersion") { isTransitive = false }
    compileOnly("com.sk89q.worldguard:worldguard-core:$worldGuardVersion") { isTransitive = false }
    compileOnly("com.sk89q.worldedit:worldedit-bukkit:$worldEditVersion") { isTransitive = false }
    compileOnly("com.sk89q.worldedit:worldedit-core:$worldEditVersion") { isTransitive = false }
    compileOnly("net.citizensnpcs:citizens-main:$citizensVersion") { isTransitive = false }
    compileOnly("com.github.Gypopo:EconomyShopGUI-API:$esguiApiVersion") { isTransitive = false }

    // Paper bundles the SQLite JDBC driver at runtime; tests need their own copy.
    testImplementation("org.xerial:sqlite-jdbc:3.46.1.3")
    // YamlConfiguration for roster/ESGUI file tests (pure Java, no server needed).
    testImplementation("io.papermc.paper:paper-api:$paperVersion")
    // Vault's Economy interface, implemented by a fake in-memory economy in the simulation.
    testImplementation("com.github.MilkBowl:VaultAPI:$vaultVersion") { isTransitive = false }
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
    archiveBaseName = "PintEcon"
    archiveClassifier = ""
}
