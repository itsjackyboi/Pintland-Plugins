plugins {
    `java-library`
}

val gson = providers.gradleProperty("gson_version").get()
val junit = providers.gradleProperty("junit_version").get()

dependencies {
    // Gson ships with both Minecraft and Paper, so it is never bundled.
    compileOnly("com.google.code.gson:gson:$gson")

    testImplementation("com.google.code.gson:gson:$gson")
    testImplementation("org.junit.jupiter:junit-jupiter:$junit")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
