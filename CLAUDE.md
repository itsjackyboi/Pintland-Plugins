# Notes for Claude

- This repo holds many unrelated Paper plugins. One plugin = one folder in `plugins/<name>/`, auto-included by `settings.gradle.kts`.
- Shared build setup lives in `build-logic/` (convention plugin `pintland.paper-plugin`). Don't duplicate repositories/Java settings in plugin build files.
- Packages: `com.pintland.<pluginname>`. Paper API only (no NMS) unless a project says otherwise.
- Every plugin gets its own README with setup steps and an in-game test checklist. Add new plugins to the table in the root README.
- Build one plugin: `./gradlew :<name>:build`; jar in `plugins/<name>/build/libs/`.
- The user receives the built jar in chat; source is committed to the repo.
