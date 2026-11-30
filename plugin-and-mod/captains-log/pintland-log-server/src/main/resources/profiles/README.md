# Liquor King profiles

The real profiles are **private** and not in this repo (see `PRIVATE-ASSETS.md` at the project root).
To run the plugin with profiles, put them here:

```
profiles/
├─ events.yml          the server's Concepts, in order, with each King's report
└─ kings/
   └─ <id>.yml         one file per Liquor King
```

With no `kings/` folder the plugin runs with no claimable Kings, and the `shippedLiquorKingProfilesLoad`
test is skipped.

## `kings/<id>.yml`

See [`example_captain.yml.example`](example_captain.yml.example) for a complete, fictional profile.

| Key | Meaning |
|---|---|
| `id` | Unique id, also the file name |
| `name` | Character name shown in the journal |
| `blurb` | One line shown when choosing a King |
| `order` | Position in the claim list |
| `pages` | Seed pages written into the journal on claim (`key`, `section`, `title`, `text`) |
| `log` | Seed log entries (`key`, `type`, `region`, `section`, `text`); `type: first-visit` marks the region as seen |

Profiles can also carry a field naming the person who plays the character. Never commit that: it links a
real person to a character.

## `events.yml`

```yaml
blank-pages-per-event: 2
events:
  - id: founding-feast
    kind: concept          # concept | mini
    title: "Concept I: The Founding Feast"
    summary: One line about what happened.
    reports:
      example_captain: Their own report of the event.
```

Each event adds a summary page plus `blank-pages-per-event` blank pages to every King's journal; a King's
report, when present, is printed on their summary page.
