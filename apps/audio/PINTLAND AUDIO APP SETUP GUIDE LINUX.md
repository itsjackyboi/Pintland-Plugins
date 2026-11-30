# Pintland Audio — setup guide (Linux)

This app plays background music while you're on the Pintland Minecraft server.
Walk into a new area and the music changes to match it.

You set this up **once**. After that it starts with your session and looks after
itself.

**Time needed:** about 5 minutes.

**You'll need:** one of the two files below, and to be able to join the Minecraft
server.

> **Already have an older Pintland Audio?** Install the new file below. The `.deb`
> removes the old version for you; with an AppImage, delete the old file yourself
> after the new one is working. Either way you stay linked with your volume and
> music kept, so you can skip Steps 2 to 5.

---

## Which file do I want?

| Your distro | Use this |
|---|---|
| Ubuntu, Debian, Linux Mint, Pop!_OS | **the `.deb`** — simplest, integrates properly |
| Fedora, Arch, openSUSE, anything else | **the `.AppImage`** — works everywhere, no install needed |

If you're not sure, take the **AppImage**. It runs on everything.

---

# Option A — Ubuntu / Debian / Mint (the .deb)

## Step 1 — Install it

**1.** Open a terminal in the folder where you downloaded the file.

**2.** Run this, all on one line:

```bash
sudo apt install ./pintland-audio-1.4.0-amd64.deb
```

Type your password when it asks. (You won't see the characters as you type —
that's normal.)

> Using `apt install ./file.deb` rather than `dpkg -i` matters: apt pulls in any
> libraries the app needs, `dpkg` doesn't and leaves you to chase them yourself.

**3.** Open **Pintland Audio** from your applications menu.

**What you should see:** a small window with **Pintland** at the top and the
words *"This app isn't linked to your Minecraft account yet."*

Now go to **Step 2** below.

---

# Option B — Any other distro (the AppImage)

## Step 1 — Make it runnable and start it

An AppImage isn't installed — it's a single file you run directly. Linux won't
run a downloaded file until you say it's allowed to.

**1.** Open a terminal in the folder where you downloaded it.

**2.** Mark it executable:

```bash
chmod +x "Pintland-Audio-1.4.0.AppImage"
```

**3.** Run it:

```bash
./"Pintland-Audio-1.4.0.AppImage"
```

**What you should see:** a small window with **Pintland** at the top and the
words *"This app isn't linked to your Minecraft account yet."*

> **If it doesn't start** and mentions FUSE, your system is missing a library
> AppImages need. On Ubuntu 22.04 and newer:
> ```bash
> sudo apt install libfuse2
> ```
> Then try step 3 again.

**4.** Keep the file somewhere sensible — your home folder is fine. Don't leave
it in Downloads, because deleting it later would remove the app.

---

## Step 2 — Link it to your Minecraft account

Leave the app open for this part.

**1.** Open Minecraft and join the Pintland server.

**2.** Look in the chat. You'll see a message like:

> **♫ Pintland Audio — [Click to copy your link code]**

**3.** Click that message. Minecraft copies a code for you.

**4.** Switch back to the Pintland Audio app.

**5.** If a box appears asking **"Connect to 203.0.113.10?"** — click
**Connect**. You're done; go to Step 3.

---

### If nothing happens — this is common on Linux, and expected

Many Linux desktops (anything running **Wayland**, which is now the default on
Ubuntu, Fedora and most GNOME systems) deliberately stop apps reading the
clipboard unless they're the window you're actively using. That's a privacy
feature working correctly, not a bug.

So do it by hand instead — this always works:

**1.** In Minecraft chat, type this and press Enter:

```
/pa code
```

**2.** The server prints a long code starting with `pintland1:`.

**3.** Select the whole code and copy it.

**4.** In the app, paste it into the box and click **Link**.

> **"That code looks incomplete"** means you didn't get all of it — it's long and
> easy to miss the end. Select it again from `pintland1:` right through to the
> last character.

---

## Step 3 — Check it works

**1.** In Minecraft, walk into an area that has music.

**What you should see and hear:** the app shows the area's name and a track
title, and music fades in.

**2.** Walk to a different area. The music should change over smoothly, with no
gap or silence in between.

---

## Step 4 — Set your volume

The slider in the app is **your** volume, on **your** machine only. Drag it until
the music sits nicely under the game. It's remembered.

---

## Step 5 — Make it start automatically

The app sets this up itself when you link it. To confirm it worked:

```bash
ls ~/.config/autostart/pintland-audio.desktop
```

If that prints the filename, you're set — it'll start with your session from now
on.

If it says **No such file or directory**, open the app, right-click its tray icon
and tick **Run on startup**. If you have no tray icon, see below.

---

## That's it

Next time you play there's nothing to do.

---

## If something isn't right

### There's no tray icon

Some desktops — GNOME in particular — don't show tray icons without an
extension. The app copes with this: if it can't create a tray icon, **closing the
window minimises it instead of hiding it**, so you can always get it back from
your taskbar or window switcher.

If you'd like a proper tray icon on GNOME, install the AppIndicator extension:

```bash
sudo apt install gnome-shell-extension-appindicator
```

Then log out and back in.

### The music doesn't start

Check the bar at the bottom of the app window.

| It says | What it means | What to do |
|---|---|---|
| **Connected** | All fine | Walk into an area that has music. Some are deliberately silent |
| **Connecting…** | Can't reach the server | Wait a minute, it retries by itself. If it never connects, tell an admin |
| **Not linked** | Step 2 didn't finish | Do Step 2 again, using `/pa code` |
| **Playing elsewhere** | You're linked on another machine | Tray icon → **Reconnect**, or reopen the app |
| **Out of date** | Your app is too old for the server | Ask an admin for the current file |

### It says it's playing but there's no sound

Open your system's volume control and look for a **Pintland Audio** entry in
the applications tab — check it isn't muted or turned down there. On most
desktops:

```bash
pavucontrol
```

(install with `sudo apt install pavucontrol` if you don't have it), then look
under **Playback**.

### Clicking the chat message never works

Use `/pa code` and paste instead. On Wayland this is the normal path, not a
workaround — see Step 2.

### Nothing above helped

1. Open the app window.
2. Click **Copy diagnostics** at the bottom.
3. Paste that into a message to an admin.

It deliberately leaves out your account link code, so it's safe to share.

If the app won't open at all, run it from a terminal and send whatever it prints:

```bash
./"Pintland-Audio-1.4.0.AppImage"
```

or, for the .deb install:

```bash
pintland-audio
```
