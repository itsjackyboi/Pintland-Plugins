# Pintland Audio: setup guide (Mac)

This app plays background music while you're on the Pintland Minecraft server.
Walk into a new area and the music changes to match it.

You set this up **once**. After that it starts with your Mac and looks after itself.

**Time needed:** about 5 minutes.

**You'll need:** macOS 12 (Monterey) or newer, the right file for your Mac, and to
be able to join the Minecraft server.

> **Already have an older Pintland Audio?** Install this one, then drag the old
> **Pintland Audio 1.2** from Applications to the Bin. You stay linked with your
> volume and music kept, so you can skip Steps 2 and 3.

---

## Which file do I want?

Click the Apple menu → **About This Mac**, and look at the line called **Chip** or
**Processor**.

| It says | Use this file |
|---|---|
| Apple M1, M2, M3 or newer | `Pintland-Audio-1.4.0-macOS-AppleSilicon.zip` |
| Intel | `Pintland-Audio-1.4.0-macOS-Intel.zip` |

---

## Step 1: Install it

**1.** Double-click the `.zip` file to unzip it.

**2.** Drag **Pintland Audio** into your **Applications** folder.

**3.** Open Applications, **right-click** (or Control-click) **Pintland Audio**, and
choose **Open**. Then click **Open** in the box that appears.

Double-clicking won't work the first time. The app doesn't have a paid Apple
certificate, so macOS asks you to confirm it this way once. After that it opens
normally.

> **If macOS says the app "is damaged" or there's no Open button:** open the
> **Terminal** app, paste this line, press Return, and try again:
> ```bash
> xattr -cr "/Applications/Pintland Audio.app"
> ```

**What you should see:** a small window with **Pintland** at the top and the words
*"This app isn't linked to your Minecraft account yet."*

---

## Step 2: Link it to your Minecraft account

Leave the app open for this part.

**1.** Open Minecraft and join the Pintland server.

**2.** Look in the chat for this message and click it:

> **♫ Pintland Audio: [Click to copy your link code]**

**3.** Switch back to the Pintland Audio app. Within a second or two, a box asks
**"Connect to 203.0.113.10?"** Click **Connect**.

**What you should see:** the window shows an area name, and the bar at the bottom
turns green and says **Connected**.

### If nothing happened after 5 seconds

**1.** In Minecraft chat, type `/pa code` and press Return.

**2.** Select the whole code it prints, starting with `pintland1:`, and copy it.

**3.** Paste it into the box in the app and click **Link**.

---

## Step 3: Check it works

Walk into an area that has music. The app shows the area's name and a song title,
and the music fades in. Walk to another area and the music changes over smoothly.

Set your volume with the slider. It only affects your Mac, and it's remembered.

---

## That's it

You can close the window. The app keeps playing from the menu bar, near the clock.
Click its icon there to bring the window back, or to quit.

---

## If something isn't right

| The bar at the bottom says | What to do |
|---|---|
| **Connected** | All fine. Walk into an area with music; some are deliberately silent |
| **Connecting…** | Wait a minute, it retries by itself. If it never connects, tell an admin |
| **Not linked** | Do Step 2 again |
| **Playing elsewhere** | You're linked on another computer. Use **Reconnect** from the menu bar icon |

If nothing helps, click **Copy diagnostics** at the bottom of the window and paste
it into a message to an admin. It leaves out your link code, so it's safe to share.
