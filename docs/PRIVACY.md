# Privacy and security rules

This repo is **public**. Pintland is a private server for a small group of friends, so anything that
identifies a player, exposes the live server, or belongs to someone else stays out.

## Never committed

| What | Why | How it's kept out |
|---|---|---|
| Real names, gamertags, player UUIDs, "played by" links between characters and people | Players never agreed to be named publicly | Local denylist + UUID pattern in the scan; profiles that map characters to players stay local |
| Private session reports, chat logs, screenshots, skins | Show players, chat and builds | Left out of each project (see its `PRIVATE-ASSETS.md`) |
| Live server IP, host provider, panel links, SSH or deploy paths | Make the server a target | IPv4 pattern in the scan; docs use `203.0.113.10` (a documentation-only address) |
| Passwords, RCON passwords, API tokens, webhook URLs, signing keys (`*.pem`, except `*public*.pem`) | Would let anyone control the server or ship fake app updates | `.gitignore` + secret/token/private-key patterns in the scan |
| Server data: `usercache.json`, `ops.json`, `whitelist.json`, `banned-*.json`, `server.properties`, worlds, logs, databases | Full of player names and UUIDs | `.gitignore` + the scan's file checks |
| Personal file paths (Windows user profile and cloud-sync folders) | Reveal the owner's name | User-path pattern in the scan |
| **Any third-party asset**: fonts, sounds, music, textures, photos, icons, or code under someone else's licence (even CC0, OFL or GPL) | The repo carries no licensed content at all | `.gitignore` blocks font/audio files; each project lists what it left out in `PRIVATE-ASSETS.md` |
| Jars (except `gradle/wrapper/gradle-wrapper.jar`), zips, build output | Binaries, and may bundle third-party code | `.gitignore` |

Allowed to stay public: the Pintland name and in-world place names (except player-named ones),
`pintland.gg` / `play.pintland.net`, and the test-only RCON password `pintlandtest` used by local test servers.

## Private assets

Assets that can't be public live only on the owner's PC. Each project that needs some has a
`PRIVATE-ASSETS.md` listing every missing path and where it came from, so the full build can be
restored locally by copying those files back in.

## The scan

`scripts/privacy-scan.ps1` checks staged files (or `-All` for everything) against:

- `.privacy-denylist.txt` at the repo root. It is **local and gitignored**: it holds the real names it
  looks for, so it must never be committed. Lines starting with `?` are review-only whole-word terms.
- Generic patterns: IPv4 addresses, UUIDs, private-key headers, user-profile paths, webhook URLs,
  common API token formats, and `password =` / `token:` style assignments (review).
- File rules: fonts/audio, jars, zips, keys, databases, server data files, anything over 5 MB.

It exits 1 on any FAIL hit. Fix the hit (or move the file to private assets) before committing.
Images can't be scanned for content: look at every new image before committing it.
