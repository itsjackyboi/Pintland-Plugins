# Adding a project

Every project is **self-contained**: its own folder, its own Gradle wrapper (or `package.json`),
built from inside that folder. There is no root build.

## 1. Pick the folder

| Kind | Folder |
|---|---|
| Server-only Paper plugin | `plugins/<name>/` |
| Paper plugin plus Fabric client mod | `plugin-and-mod/<name>/` |
| Anything else (desktop app, tools, bots) | `apps/<name>/` |

Use lower-case kebab-case names (`quiet-updates`, not `QuietUpdates`).

## 2. Start from the template (Paper plugins)

```powershell
Copy-Item -Recurse templates\paper-plugin plugins\my-plugin
```

Then rename:
- `settings.gradle.kts`: `rootProject.name`
- `build.gradle.kts`: `version`, jar name
- `src/main/java/com/pintland/example/` → `com/pintland/<name>/`, and the class name
- `plugin.yml`: `name`, `main`, `description`

Build it with `gradlew.bat build` inside the folder.

For an existing project, copy its **working files only**: never its `.git` folder, `build/`,
`run/`, test servers, jars, logs or world data.

**Is it a minigame?** Copy `templates/minigame` instead. It must register with the minigames hub or it never shows up in the
vote. Follow "Minigames" in [CLAUDE.md](../CLAUDE.md) and [MINIGAMES-API.md](MINIGAMES-API.md), or paste
[NEW-MINIGAME-PROMPT.md](NEW-MINIGAME-PROMPT.md) into a new session.

## 3. Strip private material

Follow [PRIVACY.md](PRIVACY.md): no real names, no server details, no third-party assets.
If the project needs assets that can't be public, leave them out and list them in
`<project>/PRIVATE-ASSETS.md`.

## 4. Add the README row

Add a row to the table in the root `README.md` (project, type, version, MC version, status, jar, folder).

## 5. Run the scan and commit

```powershell
git add plugins/my-plugin README.md
powershell -ExecutionPolicy Bypass -File scripts/privacy-scan.ps1
```

Fix every FAIL, look at every REVIEW line and every new image, then commit with a message like
`Add plugins/my-plugin 0.1.0`.
