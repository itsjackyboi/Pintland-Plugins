pluginManagement {
    repositories {
        maven("https://maven.fabricmc.net/") { name = "Fabric" }
        gradlePluginPortal()
        mavenCentral()
    }
}

rootProject.name = "PintlandRegionTool"

include("regiontool-common")
include("regiontool-server")
include("regiontool")
include("regiontool-probe") // for the test server only
