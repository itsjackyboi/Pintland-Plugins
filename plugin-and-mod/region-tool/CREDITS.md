# Credits

Pintland Region Tool is made for the Pintland Isles, a private, non-commercial server. It builds on
the work of others, credited here.

## Code we adapted

- **WorldGuard** by EngineHub and contributors, GPL-3.0. `WgRules.polygonContains` in
  `regiontool-common` is a line-for-line port of WorldGuard's `ProtectedPolygonalRegion.contains`
  (version 7.0.16). We copied it so the mod decides "inside or outside" exactly as WorldGuard does.
  **That file is not in the public repo** (it is GPL-3.0); see [PRIVATE-ASSETS.md](PRIVATE-ASSETS.md).
  https://github.com/EngineHub/WorldGuard
- **Pintland Titles** (our own project): the wire format (`Envelope`, `VarInt`, `Json`, `Chunks`,
  `ProtocolException`), the plugin-channel handshake and the autopilot test approach.

## Libraries and tools we build against

- **WorldEdit** by EngineHub and contributors, GPL-3.0. The plugin sets and reads selections through
  its API. https://github.com/EngineHub/WorldEdit
- **WorldGuard** (see above). The plugin reads regions through its API and runs its commands.
- **Paper API** by PaperMC, GPL-3.0 and MIT. https://papermc.io
- **Fabric Loader** and **Fabric API** by FabricMC, Apache-2.0. https://fabricmc.net
- **Fabric Loom** by FabricMC, MIT. The Gradle plugin that builds the mod.
- **Minecraft** by Mojang Studios. Mapped with Mojang's official mappings, used under Mojang's
  mapping licence. The mod contains no Minecraft code.
- **Gson** by Google, Apache-2.0. Ships with both Minecraft and Paper; not bundled.
- **Guava** by Google, Apache-2.0. Tests only.
- **JUnit 5**, EPL-2.0. Tests only.
- **Gradle** and its wrapper, Apache-2.0.

## Inspiration

- **Axiom** by Moulberry. The feel of dragging a box in the world with long reach and face handles,
  and the editor's docked-panel layout, come from Axiom. Axiom is All Rights Reserved, so no Axiom
  code, icons or other assets are used: the editor is drawn with Minecraft's own GUI calls, and every
  icon is original, drawn by `tools/icons/make_icons.py`.
- **Dear ImGui** (MIT) inspired the dark, flat panel colours. No ImGui code is used.
- Block counts for polygons use **Pick's theorem** (Georg Alexander Pick, 1899).
