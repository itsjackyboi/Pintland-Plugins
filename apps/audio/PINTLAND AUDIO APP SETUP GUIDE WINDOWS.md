# Pintland Audio — setup guide (Windows)

This app plays background music while you're on the Pintland Minecraft server.
Walk into a new area and the music changes to match it.

You set this up **once**. After that it starts with your PC and looks after
itself — you never have to open it again.

**Time needed:** about 5 minutes.

**You'll need:** the installer file (`INSTALL-Pintland-Audio-1.4.0.exe`), and to be
able to join the Minecraft server.

> **Already have an older Pintland Audio?** Just run the new installer. It replaces
> the old version, and you stay linked with your volume and music kept, so you can
> skip Steps 2 to 4. If you're asked to close the running app, say yes.

---

## Step 1 — Install it

**1.** Double-click **`INSTALL-Pintland-Audio-1.4.0.exe`**.

**2.** Windows will show a blue box saying **"Windows protected your PC"**.

This is normal and expected. It appears because the app doesn't have a paid
signing certificate — not because anything is wrong with it.

- Click **More info**
- Then click **Run anyway**

**3.** Click through the installer. The default options are fine.

**4.** When it finishes, the app opens by itself.

**What you should see:** a small window with **Pintland** at the top and the
words *"This app isn't linked to your Minecraft account yet."*

---

## Step 2 — Link it to your Minecraft account

Leave the app open for this part.

**1.** Open Minecraft and join the Pintland server.

**2.** Look in the chat. You'll see a message like:

> **♫ Pintland Audio — [Click to copy your link code]**

**3.** Click that message. Minecraft copies a code for you. Nothing visible
happens — that's fine.

**4.** Switch back to the Pintland Audio app (Alt+Tab).

**5.** Within a second or two, a box appears asking **"Connect to
203.0.113.10?"** — click **Connect**.

**What you should see:** the window changes to show an area name, and the bar at
the bottom turns green and says **Connected**.

---

### If nothing happened after 5 seconds

No problem — there's a manual way that always works.

**1.** In Minecraft chat, type this and press Enter:

```
/pa code
```

**2.** The server prints a long code starting with `pintland1:`.

**3.** Select the whole code and copy it (Ctrl+C).

**4.** In the app, paste it into the box (Ctrl+V) and click **Link**.

> **"That code looks incomplete"** means you didn't get all of it — it's long and
> easy to miss the end. Select it again from `pintland1:` right through to the
> last character.

---

## Step 3 — Check it works

**1.** In Minecraft, walk into an area that has music.

**What you should see and hear:** the app shows the area's name and a track
title, and music fades in. It won't start abruptly — a gentle fade is correct.

**2.** Walk to a different area. The music should smoothly change over to the new
area's music, with no gap or silence in between.

---

## Step 4 — Set your volume

The slider in the app is **your** volume, on **your** PC only. It doesn't affect
anyone else and it doesn't change the server's settings.

Drag it until the music sits nicely under the game. It's remembered, so you only
do this once.

---

## That's it

You can close the window. The app keeps running in the background and carries on
playing — that's intended.

You'll find it as a small icon in the system tray, near the clock (you may need
to click the **^** arrow to see hidden icons). Right-click it for:

- **Show** — bring the window back
- **Reconnect** — if music ever stops
- **Run on startup** — already on; leave it
- **Unlink this account** — stop using the app
- **Quit** — close it properly

It starts automatically with your PC from now on, so next time you play there's
nothing to do at all.

---

## If something isn't right

### The music doesn't start

Check the bar at the bottom of the app window.

| It says | What it means | What to do |
|---|---|---|
| **Connected** | All fine | Walk into an area that has music. Some areas are deliberately silent |
| **Connecting…** | Can't reach the server | Wait a minute, it retries by itself. If it never connects, tell an admin |
| **Not linked** | Step 2 didn't finish | Do Step 2 again |
| **Playing elsewhere** | You're linked on another PC or window | Right-click the tray icon → **Reconnect** |
| **Out of date** | Your app is too old for the server | Ask an admin for the current installer |

### The window is gone

That's normal — it hides to the tray when closed. Click the **^** arrow near the
clock, then click the Pintland icon.

### It's playing but I can't hear anything

1. Check the volume slider in the app isn't at zero.
2. Check Windows' own volume mixer (right-click the speaker icon near the clock
   → **Open Volume mixer**) and make sure **Pintland Audio** isn't muted or
   turned down there.

### Nothing above helped

The app can write out everything needed to work out what's wrong.

1. Open the app window (tray icon → **Show**).
2. Click **Copy diagnostics** at the bottom.
3. Paste that into a message to an admin.

It deliberately leaves out your account link code, so it's safe to share.
