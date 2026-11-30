pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/") { name = "Fabric" }
        gradlePluginPortal()
        mavenCentral()
    }
}

rootProject.name = "PintlandTitles"

include("pintland-titles-common")
include("pintland-titles-server")
include("pintland-titles")
