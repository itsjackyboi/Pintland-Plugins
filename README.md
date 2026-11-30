# Pintland Minigames

A home for Minecraft (Paper) plugin projects. Every plugin is its own self-contained project under `plugins/`, and they all share one Gradle build so versions and conventions only live in one place.

## Layout

```
Pintland-minigames/
├─ build-logic/                      shared build conventions (Java 21, Paper API, plugin.yml version filtering)
│  └─ src/main/kotlin/pintland.paper-plugin.gradle.kts
├─ plugins/
│  └─ shootordie/                    one folder = one plugin (own package, plugin.yml, config, README)
├─ gradle.properties                 default Paper API version for every plugin
├─ settings.gradle.kts               auto-includes every plugins/<name>/ that has a build.gradle.kts
└─ gradlew / gradlew.bat
```

## Plugins

| Plugin | MC version | What it is |
|---|---|---|
| [Shoot or Die](plugins/shootordie/README.md) | Paper 1.21.11 | Last-player-standing "shoot or die" trident minigame |

## Building (Windows)

You need JDK 21 or newer installed (`java -version`).

```bat
gradlew.bat :shootordie:build       :: one plugin -> plugins\shootordie\build\libs\
gradlew.bat dist                    :: every plugin -> dist\
```

On Linux/macOS use `./gradlew` instead.

## Adding a new plugin

1. Create `plugins/<name>/build.gradle.kts`:
   ```kotlin
   plugins { id("pintland.paper-plugin") }
   group = "com.pintland"
   version = "1.0.0"
   ```
2. Add `src/main/java/com/pintland/<name>/...` and `src/main/resources/plugin.yml` (use `version: '${version}'`).
3. It's picked up automatically. Run `gradlew :<name>:build`.

To pin a plugin to a different Paper version, add `pintland { paperVersion.set("1.21.4-R0.1-SNAPSHOT") }` to its build file.
