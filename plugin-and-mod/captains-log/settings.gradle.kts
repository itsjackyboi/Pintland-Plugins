pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/") { name = "Fabric" }
        gradlePluginPortal()
        mavenCentral()
    }
}

rootProject.name = "PintlandCaptainsLog"

include("pintland-log-common")
include("pintland-log-server")
include("pintland-log")
