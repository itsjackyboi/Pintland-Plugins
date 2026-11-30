plugins {
    id("pintland.paper-plugin")
}

group = "com.pintland"
version = "1.0.0"

tasks.jar {
    archiveFileName.set("ShootOrDie-${project.version}.jar")
}
