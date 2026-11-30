// The pairing screen.
//
// v1.0 needed a pintland:// deep link, OS protocol registration the installer
// never performed, and an http bounce page because Minecraft cannot open custom
// schemes. All of that is gone: the plugin copies a code to the clipboard and
// this watches for it.
//
// The clipboard is read in the MAIN process, never here -- the renderer only
// ever asks for the watch to start and stop. Three rules make that acceptable
// rather than creepy, and they are enforced by this module owning the lifecycle:
//
//   1. Watch only while the pairing screen is actually visible.
//   2. Stop the moment pairing succeeds.
//   3. Say so on screen, in plain words.
//
// The paste box is not a hidden fallback. Under Wayland clipboard reads are
// commonly restricted to the focused window, and Bedrock players via Geyser get
// no clickable chat at all, so for some players it IS the pairing flow.

export function createPairing({ panel, input, button, error, note, onPaired }) {
  let watching = false;

  function showError(text) {
    error.textContent = text || '';
    error.hidden = !text;
  }

  function start() {
    if (watching) return;
    watching = true;
    note.hidden = false;
    window.pintland.startClipboardWatch();
  }

  function stop() {
    if (!watching) return;
    watching = false;
    note.hidden = true;
    window.pintland.stopClipboardWatch();
  }

  /** Called whenever the paired/unpaired state changes. */
  function setVisible(unpaired) {
    if (unpaired) start();
    else stop();
  }

  async function submit(raw) {
    const text = (raw || '').trim();
    if (!text) {
      showError('Paste your code first.');
      return;
    }
    showError('');
    button.disabled = true;
    try {
      const result = await window.pintland.submitPairingCode(text);
      if (result && result.ok) {
        input.value = '';
        stop();
        if (onPaired) onPaired();
      } else if (result && result.error) {
        showError(result.error);
      }
      // A null error means the player cancelled the confirmation dialog; saying
      // anything there would be nagging them about their own choice.
    } catch (e) {
      showError('Could not link: ' + (e && e.message ? e.message : 'unknown error'));
    } finally {
      button.disabled = false;
    }
  }

  button.addEventListener('click', () => submit(input.value));
  input.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') submit(input.value);
  });
  // Clear a stale complaint as soon as they start fixing it.
  input.addEventListener('input', () => showError(''));

  // Belt and braces: if the window is closed to tray while unpaired, stop
  // reading the clipboard even though the panel is technically still "shown".
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) stop();
    else if (!panel.hidden) start();
  });

  return { setVisible, stop, showError };
}
