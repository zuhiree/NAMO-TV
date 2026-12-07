# Rollback: back to the original Android TV experience

NAMO TV never removes, disables or modifies the original launcher or any system app, so going back
is always possible. Pick whichever way is easiest.

## 1. One command from your computer (complete)

```bash
cd ~/Downloads/NAMO-TV
bash namo.sh rollback
```

This restores, from `backup/original` (recorded the first time the tool ran, never overwritten):

- the original Home app as the default
- `pointer_speed` (system setting)
- `window_animation_scale`, `transition_animation_scale`, `animator_duration_scale` (global settings)
- removes the two optional permissions NAMO TV was given (WRITE_SECURE_SETTINGS, usage access)

At the end it asks whether to uninstall NAMO TV as well (default: no, it stays as a normal app).

## 2. On the TV, with the remote

Open **NAMO Settings › Restore Launcher** (also listed as an app in the original launcher):

- **Open <original launcher>** — jumps straight to it.
- **Stop using NAMO TV as default** — clears NAMO's "always" choice. Press Home, pick the original
  launcher, choose *Always*.

This switches the Home app only. Pointer and animation settings stay as they are (use option 1 or 3 for those).

## 3. By hand with ADB (if you ever need it)

```bash
ADB=~/Downloads/platform-tools/adb
$ADB connect YOUR_BOX_IP:5555

# the original Home component is in backup/original/original_home.txt, e.g.
cat ~/Downloads/NAMO-TV/backup/original/original_home.txt
$ADB shell cmd package set-home-activity <component from that file>

# original values are in backup/original/key_settings.env
$ADB shell settings put system pointer_speed <value>
$ADB shell settings put global window_animation_scale <value>
$ADB shell settings put global transition_animation_scale <value>
$ADB shell settings put global animator_duration_scale <value>
# (if a value in the file is "null", use: settings delete global <name> / settings delete system <name>)

# remove NAMO TV completely; Android then returns to the original Home by itself
$ADB uninstall com.namo.tv.launcher
```

## If something goes wrong

- ADB is never disabled by NAMO TV, so the commands above always work while the box is on the network.
- If NAMO TV ever misbehaved as the Home screen, `adb uninstall com.namo.tv.launcher` alone is enough:
  with NAMO gone, Android falls back to the original launcher.
- Nothing in this project touches the bootloader, firmware, root, partitions or kernel. A factory
  reset is never needed to undo it.
