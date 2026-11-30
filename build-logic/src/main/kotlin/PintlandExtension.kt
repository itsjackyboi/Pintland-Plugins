import org.gradle.api.provider.Property

/** Per-plugin overrides, e.g. `pintland { paperVersion.set("1.21.4-R0.1-SNAPSHOT") }`. */
interface PintlandExtension {
    val paperVersion: Property<String>
}
