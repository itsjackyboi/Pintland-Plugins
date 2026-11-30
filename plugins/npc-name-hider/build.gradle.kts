plugins {
    java
}

group = "com.pintland"
version = "1.3.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://maven.citizensnpcs.co/repo")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    // The Citizens API classes live in "citizensapi" (citizens-main depends on it rather than bundling it).
    // 2.0.44-SNAPSHOT is the current Citizens build line and still supports 1.21.11 (v1_21_R7).
    compileOnly("net.citizensnpcs:citizensapi:2.0.44-SNAPSHOT") {
        isTransitive = false
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(21)
}

tasks.processResources {
    val props = mapOf("version" to project.version)
    inputs.properties(props)
    filesMatching("plugin.yml") {
        expand(props)
    }
}
