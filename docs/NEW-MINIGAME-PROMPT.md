# Prompt for a new minigame

Fill in the blanks and paste this into a new Claude session in this repo.

---

Build a new minigame for Pintland.

- **Name:** ____
- **Idea:** ____
- **How you win:** ____
- **Where:** towns / the wild / both
- **Players:** at least ____, at most ____ (or no limit)
- **Things to vote on, if any** (modes, styles): ____
- **Can players build in the wild?** no / yes

Read `CLAUDE.md` and `docs/MINIGAMES-API.md` first. Start from a copy of `templates/minigame` in `plugins/<name>/`.
Use the minigames hub API for everything it covers: never write your own town protection, player saving, borders or
cleanup, and don't change `plugins/minigames-hub`. If the game can't be made without changing it, stop and tell me why.

Ask me about anything in the idea that's unclear, show me a short plan, and wait for my OK.

When it's built, test it on a local Paper server: `/minigames test <game>`, a full match with 2 players through
`/minigames start`, leaving mid-match, and killing the server mid-match. Check that the town is exactly the same
afterwards and that everyone has their things back. Tell me plainly what you couldn't test.

Then update the README table, changelog and the game table in `CLAUDE.md`, run the privacy scan, and commit. Finish with
the exact steps to install it.
