# Installing Pintland Audio v1.1 — step by step
> **Upgrading an existing server?** See [RELEASE-1.4.md](RELEASE-1.4.md). This guide is for a first-time install
> (written for v1.1; use the 1.4 file names from the release folder).

This is the first time v1.1 runs on the real server. Follow it in order. Each
step says what to do and **what you should see** — if you don't see that, stop
and say so rather than continuing.

Example values (use your own server's address; `203.0.113.10` is a documentation-only placeholder):

| | |
|---|---|
| Server address | `203.0.113.10` |
| Control port | `8064` |
| Media port | `8101` |

**Nothing here removes v1.0.** The old plugin and the old app keep working until
you deliberately switch over in Part 5. If anything goes wrong, you can stop at
any point and players keep the music they have now.

---

## Part 1 — Find your real region names

The music folder names have to match your WorldGuard regions **exactly**. This is
the single most likely thing to go wrong, so do it first.

**1.** Join your server.

**2.** Type this in chat:

```
/rg list
```

**3.** Write down the names exactly as shown. They will be lowercase, with no
spaces — something like `barbastion` or `bar_bastion`.

> Your sample music is currently in folders called `Bar Bastion` and
> `Cliffs of Aleforge`. **Those names cannot work** — WorldGuard region names
> can't contain spaces, so both regions would be completely silent. You'll rename
> them in Part 2 to whatever `/rg list` actually shows.

---

## Part 2 — Prepare the music on your PC

**1.** Make a new folder on your Desktop called `music`.

**2.** Inside it, make one folder per region, named **exactly** as `/rg list`
showed. For example:

```
Desktop/music/barbastion/
Desktop/music/cliffsofaleforge/
```

**3.** Copy the MP3s from `Desktop/P MUSIC/Bar Bastion` into the `barbastion`
folder, and the ones from `Cliffs of Aleforge` into `cliffsofaleforge`.

**4.** Optional but recommended — in each region folder, make a text file called
`CREDITS.md` listing where each track came from. The app shows this while that
region plays.

**5.** Check it. Open a terminal in the project folder and run:

```bash
node desktop/scripts/check-library.mjs "path/to/your/music"
```

**What you should see:** every region listed with a green `ok` and a track count,
and `0 errors` at the bottom.

**If you see red ERROR lines**, fix them before going any further — a folder name
it rejects is a region that will be silent, and you will not get any other warning
about it.

---

## Part 3 — Open the ports

You already created ports **8064** and **8101** in your host's control panel, so this
is just a check.

**1.** Open your host's control panel.

**2.** Click **Additional Ports** in the left sidebar.

**3.** Confirm **8064** and **8101** are both listed.


---

## Part 4 — Install the plugin

**1.** In your host's control panel, click **File Manager**.

**2.** Go into the `plugins` folder.

**3.** Upload this file:

```
dist-out/pintland-audio-1.1.0.jar   (in this project folder, after building)
```

**4.** **Do not delete the old `PintlandAudio` jar yet.** Instead, rename it to
end in `.jar.disabled` so the server ignores it but you can put it back
instantly:

- find the old jar (something like `pintland-audio-1.0.0.jar`)
- rename it to `pintland-audio-1.0.0.jar.disabled`

**5.** Restart the server from the panel's **Console** tab.

**What you should see in the console:**

```
[PintlandAudio] config loaded from: /home/container/plugins/PintlandAudio/config.yml
[PintlandAudio] control socket listening on port 8064
[PintlandAudio] media server listening on port 8101
[PintlandAudio] status endpoint on http://127.0.0.1:8102/status
```

You will **also** see two red SEVERE warnings about `public-ws-url` and
`media-base-url` still being placeholders. **That is expected** — you set them in
the next part.

---

## Part 5 — Point the plugin at your server

**1.** In File Manager, go to `plugins` → `PintlandAudio`.

**2.** Open `config.yml` (click it to edit).

**3.** Find these two lines:

```yaml
  public-ws-url: "ws://change-me.example.com:8064/ctl"
  media-base-url: "http://change-me.example.com:8101/media"
```

**4.** Change them to:

```yaml
  public-ws-url: "ws://203.0.113.10:8064/ctl"
  media-base-url: "http://203.0.113.10:8101/media"
```

**5.** Save, then restart the server.

**What you should see:** the same startup lines as before, and **no more red
SEVERE warnings**. If the warnings are still there, the file you edited isn't the
one being read — the console line `config loaded from:` tells you the exact path
it used.

---

## Part 6 — Upload the music

**1.** In File Manager, go to `plugins` → `PintlandAudio`.

**2.** There is now a `music` folder. Open it.

**3.** Upload your region folders from Part 2 into it. The result should look
like:

```
plugins/PintlandAudio/music/barbastion/Berserkir.mp3
plugins/PintlandAudio/music/barbastion/Mt. Gelmir.mp3
plugins/PintlandAudio/music/cliffsofaleforge/01 Niandou.mp3
...
```

**4.** In game, type:

```
/pa music
```

**What you should see:** each region with its track count, for example
`barbastion  4 tracks  19 MB`. No lines starting with `!` and no `rejected:`
lines.

> You do **not** need to restart after adding music. Files dropped into these
> folders are picked up within a few seconds.

---

## Part 7 — Install the app on your PC

**1.** Build the installer. In a terminal in the project folder:

```bash
cd desktop && npm install && npm run dist:win:here
```

**2.** The installer lands in `%LOCALAPPDATA%\pintland-build`. Run
**`Pintland Audio 1.1 Setup 1.1.0.exe`**.

> Check the version in the filename. An earlier build was numbered `1.0.0` and
> shared v1.0's settings folder, so it started up already "paired" to the old
> relay and showed the now-playing screen with no way to enter a code. If you
> installed that one, install this one over the top — it uses its own settings
> folder and will start unpaired.

**3.** Windows will show a blue **"Windows protected your PC"** box. This is
expected — the app isn't code-signed. Click **More info**, then **Run anyway**.

**4.** The app installs as **Pintland Audio 1.1**, separate from your existing
v1.0 app. Both can sit on the machine at once, which is what makes rolling back
possible.

---

## Part 8 — Link the app

**1.** Open **Pintland Audio 1.1**. It will say *"This app isn't linked to your
Minecraft account yet."*

**2.** Join the Minecraft server.

**3.** In chat you'll see **♫ Pintland Audio — [Click to copy your link code]**.
Click it.

**4.** Switch to the app. Within a second it should ask *"Connect to
203.0.113.10:8064?"* — click **Connect**.

**What you should see:** the app switches to the now-playing screen and the
status bar says **Connected to Pintland**.

**If nothing happens after 5 seconds:** type `/pa code` in chat, copy the line it
prints, and paste it into the box in the app. That path always works.

---

## Part 9 — Check it actually plays

**1.** Walk into one of your music regions in game.

**What you should see:** the app shows the region name, a track title, and
plays music. It fades in rather than starting abruptly.

**2.** Walk into the other region. The music should crossfade — the old track
fading down as the new one comes up, with no gap and no jump in volume.

**3.** If it's too loud or too quiet, use the **Volume** slider in the app. That
only affects your machine.

---

## Part 10 — Prove it end to end

Two checks that tell you it's genuinely working rather than looking like it is.

**Check A — the music is really playing.**

In the app, click **Copy diagnostics**, wait five seconds, click it again. Paste
both somewhere and compare. The numbers after `t=` and the playing position
(`47.2/183.0s`) must both have gone **up**. If they haven't, the app thinks it's
playing but nothing is moving.

**Check B — the server agrees.**

In game:

```
/pa status
```

**What you should see:** your name, the region you're standing in, the region
last sent to you, `app: connected`, and the track currently playing.

---

## If something goes wrong

Do this first, always:

```
/pa status
```

It answers the one question every problem starts with: is the app connected, and
does the server think you're somewhere different from where you are?

| Symptom | Likely cause |
|---|---|
| A region is silent, others work | Folder name doesn't match the region. Run `/pa music` — unmatched folders are flagged with `!` |
| App says "Connecting…" forever | Port 8064 not open, or `public-ws-url` wrong in config.yml |
| Music never starts, region shows correctly | Port 8101 not open, or `media-base-url` wrong |
| App says "Playing elsewhere" | The same account is linked in another window. Use tray → **Reconnect** |
| No text box on the unpaired screen | You're on the now-playing screen, so the app thinks it's already linked. Tray → **Unlink this account** |
| Chat link does nothing | Use `/pa code` and the paste box instead |
| A track is skipped | `/pa music` will list it under `rejected:` with a reason |

---

## Rolling back

If v1.1 misbehaves and you want the old system back:

**1.** In File Manager, rename `pintland-audio-1.1.0.jar` to
`pintland-audio-1.1.0.jar.disabled`.

**2.** Rename `pintland-audio-1.0.0.jar.disabled` back to
`pintland-audio-1.0.0.jar`.

**3.** Restart the server.

**4.** Players open their old **Pintland Audio** app instead of **1.1**.

Keep the old jar and the old Render service **suspended, not deleted**, for 30
days. Deleting either turns a two-minute rollback into a rebuild.
