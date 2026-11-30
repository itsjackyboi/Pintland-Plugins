plugins {
    id("net.fabricmc.fabric-loom-remap") version "1.19.4" apply false  // keep in step with loom_version in gradle.properties
}

allprojects {
    group = providers.gradleProperty("project_group").get()
    version = providers.gradleProperty("project_version").get()
}

subprojects {
    repositories {
        mavenCentral()
    }
    tasks.withType<JavaCompile>().configureEach {
        // Paper 1.21 and Minecraft 1.21.11 run on Java 21. Built with any newer JDK, targeting 21.
        options.release = 21
        options.encoding = "UTF-8"
    }
    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        testLogging { events("passed", "failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    }
}
