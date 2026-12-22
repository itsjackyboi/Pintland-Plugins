# Changelog

## 0.3.0

- **Play areas for minigames.** A switch at the top of the editor (or the `\` key) goes between Regions and Play
  areas. Play areas are drawn with the same tools, in violet, and never touch a WorldGuard region, `towns.json`,
  `borders.yml` or your WorldEdit selection. Each side keeps its own drawing.
- **Use as play area** copies a real region's exact shape: parts, slopes and what is cut out for other towns.
- Name, town, games, on or off, copy, draw again, delete with a question first, and Recently deleted with Restore.
- Warnings for outlines that cross themselves, tiny ones, and ones with nowhere to stand.
- New permission `pintland.regiontool.arenas` (default op), and the commands `/regiontool arenas` and `/regiontool arena`.
- An interface for other plugins: [docs/ARENAS-API.md](docs/ARENAS-API.md).
- Works with 0.2.x on the other side; the switch is only there when both sides have it.
- Examples and tests use made-up town names.

## 0.2.1

- Setting a priority works in worlds with spaces in their name.

## 0.2.0

- Heights: typed, dragged or scrolled, for the whole shape or corner by corner, with sloping floors and ceilings.
- Towns made of several parts, and a choice of who keeps the blocks two towns both want (`towns.json`).
- Works in worlds up to about 4000 blocks tall. Click any border line to add a corner; scroll a wall to push it.

## 0.1.0

- First version: polygons and boxes, snapping to neighbours, Define and Redefine, the docked editor.
