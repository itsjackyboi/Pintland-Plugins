plugins {
    id("pintland.paper-plugin")
}

group = "com.pintland"
version = "1.0.0"

tasks.jar {
    archiveFileName.set("HotTrident-${project.version}.jar")
}
