# Deploying PintlandSeasons 1.1.0 (host panel)

Files to upload, both in this project:

- `build/libs/PintlandSeasons-1.1.0.jar`
- `deploy/config.yml`: your live config with the join/quit section added. Don't use `src/main/resources/config.yml`, which has a different timezone and title timing.

## 1. Back up (nothing gets deleted)

In the panel's file manager:

1. `plugins/PintlandSeasons-1.0.0.jar` → rename to `PintlandSeasons-1.0.0.jar.bak`. Paper only loads `*.jar`, so the backup is ignored.
2. `plugins/PintlandSeasons/config.yml` → rename to `config.yml.bak`.
3. `plugins/Essentials/config.yml` → download a copy, or duplicate it as `config.yml.bak`.

## 2. Upload

1. Upload `PintlandSeasons-1.1.0.jar` into `plugins/`.
2. Upload `deploy/config.yml` into `plugins/PintlandSeasons/`.

## 3. Turn off Essentials' join message

In `plugins/Essentials/config.yml`, change

```yaml
custom-join-message: "Happy Drinking!"
```

to

```yaml
custom-join-message: "none"
```

Use `"none"`, not `""`, because an empty string hides every join message, this plugin's too. `custom-quit-message` should already be `"none"`.

## 4. Restart

Do a full restart from the panel. Don't use `/reload` for a jar swap.

## 5. Check

- [ ] Console: `PintlandSeasons v1.1.0` enables, and there's **no** "Essentials has custom-join-message" warning.
- [ ] `/pintland messages` a few times: lines are random, never the same one twice in a row, and your name shows in place of `{player}`.
- [ ] Rejoin, or have a friend join: the chat line comes from the list, not "Happy Drinking!" or "joined the game".
- [ ] Leave: a quit line from the list shows.
- [ ] The date title card still shows on join.

## Rolling back

Remove the `.bak` suffixes (and move the 1.1.0 jar aside), then restart.
