#!/bin/bash
# =============================================================================
#  NAMO TV — Next Generation · device tool for macOS and Linux (bash 3.2+)
#  Connects to an Android TV box (built on an HK1 X3, Android 9) over ADB Wi-Fi,
#  diagnoses it, backs it up, installs the NAMO TV launcher, tunes the air mouse,
#  tests everything and rolls back.
#
#  Usage:  cd ~/Downloads/NAMO-TV          (the folder you unzipped)
#          bash namo.sh all        (first run asks for your box's IP address)
#          bash namo.sh help       (all commands)
#
#  Safety: never roots, flashes, factory-resets, disables ADB, removes the
#  original launcher or uninstalls system apps. Every ADB command it runs is
#  written to reports/session-*.log. System changes ask first.
# =============================================================================
set -u

VERSION="1.2.1"
HERE="$(cd "$(dirname "$0")" && pwd)"
DEVICE="${NAMO_DEVICE:-}"          # your box: NAMO_DEVICE=ip[:port], or asked once and saved in .namo-device
PKG="com.namo.tv.launcher"
NAMO_HOME="$PKG/.HomeActivity"
NAMO_SETTINGS="$PKG/.SettingsActivity"
APK="$HERE/NAMO-TV.apk"
BACKUP="$HERE/backup"
ORIG="$BACKUP/original"            # first backup = the untouched original state; never overwritten
REPORTS="$HERE/reports"
STAMP="$(date +%Y%m%d-%H%M%S)"
LOG="$REPORTS/session-$STAMP.log"
TMP="$(mktemp -d /tmp/namo.XXXXXX)"
trap 'rm -rf "$TMP"' EXIT
mkdir -p "$REPORTS" "$BACKUP"

# ---------------------------------------------------------------- output helpers
if [ -t 1 ]; then
  B=$'\033[1m'; D=$'\033[2m'; R=$'\033[31m'; G=$'\033[32m'; Y=$'\033[33m'; C=$'\033[36m'; M=$'\033[35m'; N=$'\033[0m'
else
  B=""; D=""; R=""; G=""; Y=""; C=""; M=""; N=""
fi
log()   { printf '%s %s\n' "$(date +%H:%M:%S)" "$*" >> "$LOG"; }
step()  { printf '\n%s▸ %s%s\n' "$B$M" "$*" "$N"; log "STEP $*"; }
say()   { printf '  %s\n' "$*"; log "     $*"; }
ok()    { printf '  %s✓%s %s\n' "$G" "$N" "$*"; log "  OK $*"; }
warn()  { printf '  %s!%s %s\n' "$Y" "$N" "$*"; log "WARN $*"; }
fail()  { printf '  %s✗%s %s\n' "$R" "$N" "$*"; log "FAIL $*"; }
dim()   { printf '  %s%s%s\n' "$D" "$*" "$N"; }
die()   { fail "$*"; exit 1; }

confirm() {  # confirm "question" [default y|n]
  local q="$1" def="${2:-n}" a hint="[y/N]"
  [ "$def" = "y" ] && hint="[Y/n]"
  if [ "${NAMO_YES:-0}" = "1" ]; then  # unattended: take the default answer (never a risky "yes")
    log "AUTO-DEFAULT $q -> $def"; [ "$def" = "y" ]; return; fi
  printf '  %s?%s %s %s ' "$C" "$N" "$q" "$hint"
  { read -r a </dev/tty; } 2>/dev/null || a=""
  [ -z "$a" ] && a="$def"
  log "ASK $q -> $a"
  case "$a" in y|Y|yes|YES|Yes) return 0 ;; *) return 1 ;; esac
}

pause() { printf '  %sPress Enter to continue…%s' "$C" "$N"; { read -r _ </dev/tty; } 2>/dev/null || true; }

# ---------------------------------------------------------------- adb helpers
find_adb() {
  local c
  for c in "${NAMO_ADB:-}" "$HOME/Downloads/platform-tools/adb" "$HOME/platform-tools/adb" "$HOME/Library/Android/sdk/platform-tools/adb" \
           "$HOME/Android/Sdk/platform-tools/adb" "$(command -v adb 2>/dev/null)"; do
    if [ -n "$c" ] && [ -x "$c" ]; then ADB="$c"; return 0; fi
  done
  die "adb not found. Put platform-tools in ~/Downloads (or run: NAMO_ADB=/path/to/adb bash namo.sh …)"
}

# hides Wi-Fi names, hardware addresses and the Android ID in anything written to reports/logs
redact() {
  sed -E 's/(SSID: )[^,]*/\1<hidden>/g; s/(MAC: )[^,]*/\1<hidden>/g; s/([0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}/<mac>/g; s/(android_id=).*/\1<hidden>/; s/(ro\.serialno[]]: [[]).*/\1<hidden>]/; s/(ro\.boot\.serialno[]]: [[]).*/\1<hidden>]/'
}

# a() runs adb against the box and logs the exact command, its exit code and (up to 40 lines of) output
a() {
  local out rc lines
  log "\$ adb -s $DEVICE $*"
  out="$("$ADB" -s "$DEVICE" "$@" 2>&1)"; rc=$?
  lines="$(printf '%s\n' "$out" | wc -l | tr -d ' ')"
  printf '%s\n' "$out" | tr -d '\r' | head -40 | redact | sed 's/^/      /' >> "$LOG"
  [ "$lines" -gt 40 ] && log "      … ($lines lines in total)"
  log "  exit=$rc"
  printf '%s' "$out" | tr -d '\r'
  return $rc
}

# aq() is a() for bulky backup data: the command and line count are logged, the content only goes to backup/
aq() {
  local out rc
  log "\$ adb -s $DEVICE $*   (output saved to backup, not logged)"
  out="$("$ADB" -s "$DEVICE" "$@" 2>&1)"; rc=$?
  log "  exit=$rc lines=$(printf '%s\n' "$out" | wc -l | tr -d ' ')"
  printf '%s\n' "$out" | tr -d '\r'
  return $rc
}
sh_() { a shell "$@"; }   # sh_ "command string"

# Which box? NAMO_DEVICE wins; otherwise the address saved in .namo-device; otherwise ask once.
pick_device() {
  local f="$HERE/.namo-device" ip=""
  if [ -z "$DEVICE" ] && [ -f "$f" ]; then DEVICE="$(head -1 "$f" | tr -d ' \r\n')"; fi
  if [ -z "$DEVICE" ]; then
    printf '\n  Your TV box IP address (on the box: Settings › Network, e.g. 192.168.1.50): '
    { read -r ip </dev/tty; } 2>/dev/null || ip=""
    DEVICE="$(printf '%s' "$ip" | tr -d ' \r\n')"
    [ -n "$DEVICE" ] || die "no IP address given. You can also run:  NAMO_DEVICE=192.168.1.50 bash namo.sh all"
    SAVE_DEVICE=1
  fi
  case "$DEVICE" in *[!0-9a-zA-Z.:-]*) die "'$DEVICE' doesn't look like an IP address" ;; esac
  case "$DEVICE" in *:*) ;; *) DEVICE="$DEVICE:5555" ;; esac
}

connect() {
  pick_device
  step "Connecting to the box at $DEVICE"
  find_adb
  say "adb: $ADB ($("$ADB" version 2>/dev/null | head -1))"
  "$ADB" start-server >/dev/null 2>&1
  local i state out
  for i in 1 2 3; do
    out="$("$ADB" connect "$DEVICE" 2>&1 | tr -d '\r')"
    log "\$ adb connect $DEVICE -> $out"
    state="$("$ADB" -s "$DEVICE" get-state 2>/dev/null | tr -d '\r')"
    if [ "$state" = "device" ]; then ok "connected ($out)"; break; fi
    if printf '%s' "$out" | grep -qi unauthorized || [ "$state" = "unauthorized" ]; then
      warn "The box is asking for permission. On the TV choose 'Always allow from this computer' → OK."
      sleep 6
    else
      warn "attempt $i: ${out:-no answer}"
      "$ADB" disconnect "$DEVICE" >/dev/null 2>&1
      sleep 2
    fi
  done
  state="$("$ADB" -s "$DEVICE" get-state 2>/dev/null | tr -d '\r')"
  if [ "$state" != "device" ]; then
    fail "Could not connect (state: ${state:-none})."
    say "Check: this computer and the box are on the same network · the box's IP is still ${DEVICE%%:*}"
    say "(TV: Settings › Network › your Wi-Fi) · USB/ADB debugging is on in Developer options."
    say "If the IP changed:  rm .namo-device   (you'll be asked again)   or   NAMO_DEVICE=192.168.x.y bash namo.sh"
    exit 1
  fi
  if [ "${SAVE_DEVICE:-0}" = 1 ]; then
    printf '%s\n' "$DEVICE" > "$HERE/.namo-device"
    dim "(box address saved in .namo-device — delete that file to use another box)"
  fi
  "$ADB" devices -l 2>/dev/null | tr -d '\r' | sed 's/^/      /' >> "$LOG"
  HAS_TIMEOUT=0
  if [ -n "$(sh_ 'command -v timeout' 2>/dev/null)" ]; then HAS_TIMEOUT=1; fi
}

refresh_rate() {  # active refresh rate in Hz, e.g. 60.00
  local r
  r="$(sh_ "dumpsys SurfaceFlinger" | grep -m1 -iE 'refresh-rate' | grep -oE '[0-9]+(\.[0-9]+)?' | head -1)"
  [ -z "$r" ] && r="$(sh_ "dumpsys display" | grep -m1 -oE 'fps=[0-9.]+' | grep -oE '[0-9.]+')"
  [ -n "$r" ] && awk -v x="$r" 'BEGIN{printf "%.2f", x}'
}

get_setting() { local v; v="$(sh_ "settings get $1 $2" 2>/dev/null | tail -1)"; printf '%s' "${v:-null}"; }

home_component() {  # prints the component Android would open for HOME right now
  sh_ "cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME" 2>/dev/null \
    | grep '/' | tail -1 | tr -d ' '
}

home_list() {  # all installed HOME activities
  sh_ "cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME" 2>/dev/null \
    | grep -E '^[[:space:]]*[A-Za-z0-9_.]+/' | tr -d ' ' | sort -u
}

namo_installed() { sh_ "pm path $PKG" 2>/dev/null | grep -q '^package:'; }

shot() {  # shot name  → reports/screens/STAMP-name.png
  mkdir -p "$REPORTS/screens"
  local f="$REPORTS/screens/$STAMP-$1.png"
  log "\$ adb exec-out screencap -p > $f"
  "$ADB" -s "$DEVICE" exec-out screencap -p > "$f" 2>/dev/null
  if [ -s "$f" ]; then dim "screenshot → reports/screens/$(basename "$f")"; else rm -f "$f"; warn "screenshot failed"; fi
}

key() { sh_ "input keyevent $1" >/dev/null; sleep "${2:-0.6}"; }

focused_window() {  # e.g. com.namo.tv.launcher/com.namo.tv.launcher.HomeActivity
  sh_ "dumpsys window windows" 2>/dev/null | grep -m1 'mCurrentFocus' | sed 's/.*{//; s/}.*//' | awk '{print $NF}'
}

# ---------------------------------------------------------------- 1. diagnose
diagnose() {
  step "Full diagnostic (read-only — nothing is changed)"
  local R="$REPORTS/diagnostic-$STAMP.txt"
  : > "$R"
  sec() { printf '\n==== %s ====\n' "$1" >> "$R"; }
  rcmd() { printf '$ %s\n' "$1" >> "$R"; sh_ "$1" >> "$R" 2>&1; printf '\n' >> "$R"; }

  sec "NAMO TV diagnostic · $(date) · tool v$VERSION"
  printf 'device=%s\nadb=%s\n' "$DEVICE" "$("$ADB" version | head -1)" >> "$R"
  sec "Identity & build"
  rcmd "getprop ro.product.manufacturer; getprop ro.product.model; getprop ro.product.device; getprop ro.product.board; getprop ro.hardware"
  rcmd "getprop ro.build.version.release; getprop ro.build.version.sdk; getprop ro.build.display.id; getprop ro.build.version.security_patch; getprop ro.build.type"
  rcmd "getprop ro.product.cpu.abilist; getprop ro.product.cpu.abi"
  sec "CPU"
  rcmd "grep -E 'Hardware|processor|CPU part|CPU implementer|model name|Features' /proc/cpuinfo | sort | uniq -c"
  rcmd "for c in /sys/devices/system/cpu/cpu[0-9]*; do echo \$c \$(cat \$c/cpufreq/scaling_cur_freq 2>/dev/null) \$(cat \$c/cpufreq/scaling_max_freq 2>/dev/null) \$(cat \$c/cpufreq/scaling_governor 2>/dev/null); done"
  rcmd "cat /proc/loadavg"
  sec "GPU"
  rcmd "dumpsys SurfaceFlinger | grep -iE 'GLES|EGL implementation' | head -5"
  sec "Memory"
  rcmd "head -6 /proc/meminfo"
  rcmd "dumpsys meminfo | grep -E 'Total RAM|Free RAM|Used RAM|Lost RAM|ZRAM'"
  rcmd "dumpsys meminfo | sed -n '/Total PSS by process/,/Total PSS by OOM/p' | head -22"
  sec "Storage"
  rcmd "df -h /data /storage/emulated/0 2>/dev/null || df /data"
  sec "Display"
  rcmd "wm size; wm density"
  rcmd "cat /sys/class/display/mode 2>/dev/null; echo; cat /sys/class/display/vinfo 2>/dev/null | head -8"
  rcmd "dumpsys display | grep -E 'mDefaultModeId|mActiveModeId|DisplayModeRecord|fps=|refreshRate' | head -12"
  rcmd "dumpsys SurfaceFlinger | grep -iE 'refresh-rate|vsync|fps' | head -6"
  sec "Launcher"
  rcmd "cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME"
  rcmd "cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME"
  rcmd "cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER | grep / | head -60"
  rcmd "dumpsys window windows | grep -E 'mCurrentFocus|mFocusedApp'"
  sec "Installed packages"
  rcmd "echo system: \$(pm list packages -s | wc -l)  third-party: \$(pm list packages -3 | wc -l)  disabled: \$(pm list packages -d | wc -l)"
  rcmd "pm list packages -3 | sort"
  rcmd "pm list packages -d | sort"
  sec "Background processes (top memory / CPU)"
  rcmd "ps -A -o PID,RSS,NAME | sort -k2 -n -r | head -20"
  rcmd "top -b -n 1 -m 15"
  rcmd "dumpsys cpuinfo | head -25"
  sec "What the ADB shell may do (permissions)"
  rcmd "id"
  rcmd "cmd package help 2>&1 | grep -E 'set-home-activity|resolve-activity|query-activities' | head -5"
  rcmd "for b in screencap getevent input settings appops timeout; do printf '%s: ' \$b; command -v \$b || echo missing; done"
  sec "Root (checked passively — su is NOT executed)"
  rcmd "ls -l /system/xbin/su /system/bin/su /sbin/su /su/bin/su 2>&1"
  rcmd "getprop ro.debuggable; getprop ro.secure; getprop service.adb.root"
  sec "Pointer & air mouse"
  rcmd "settings get system pointer_speed; settings get system pointer_location; settings get system show_touches"
  rcmd "getprop | grep -iE 'mouse|pointer|cursor' | head -20"
  rcmd "cat /proc/bus/input/devices"
  rcmd "dumpsys input | grep -iE 'VelocityControlParameters|PointerSpeed|PointerGesture|Mode: pointer' | head -12"
  rcmd "dumpsys input | sed -n '/Input Reader State/,/Input Dispatcher State/p' | grep -E 'Device [0-9]+:|Sources|Classes|Is external' | head -60"
  sec "Animations"
  rcmd "settings get global window_animation_scale; settings get global transition_animation_scale; settings get global animator_duration_scale"
  sec "Network & radios"
  rcmd "dumpsys wifi | grep -m1 'mWifiInfo'"
  rcmd "ip -4 addr 2>/dev/null | grep -E 'inet |^[0-9]+:' | head -10"
  rcmd "settings get global bluetooth_on; settings get global wifi_on"
  sec "Thermal"
  rcmd "for z in /sys/class/thermal/thermal_zone*; do echo \$z \$(cat \$z/type 2>/dev/null) \$(cat \$z/temp 2>/dev/null); done"
  rcmd "cat /proc/uptime"

  # privacy: the report may be uploaded for analysis — hide network names and hardware addresses
  redact < "$R" > "$R.tmp" && mv "$R.tmp" "$R"
  ok "saved reports/$(basename "$R")"
  summary
}

summary() {
  step "Summary"
  local model andr sdk abi ram st res den hz mode home ps w t an wifi freq root mice
  model="$(sh_ 'getprop ro.product.manufacturer') $(sh_ 'getprop ro.product.model')"
  andr="$(sh_ 'getprop ro.build.version.release')"; sdk="$(sh_ 'getprop ro.build.version.sdk')"
  abi="$(sh_ 'getprop ro.product.cpu.abilist')"
  ram="$(sh_ "grep MemTotal /proc/meminfo" | awk '{printf "%.1f GB", $2/1048576}')"
  st="$(sh_ 'df /data' | tail -1 | awk '{printf "%.1f GB free of %.1f GB", $4/1048576, $2/1048576}')"
  res="$(sh_ 'wm size' | tail -1 | sed 's/.*: //')"; den="$(sh_ 'wm density' | tail -1 | sed 's/.*: //')"
  hz="$(refresh_rate)"
  mode="$(sh_ 'cat /sys/class/display/mode 2>/dev/null')"
  home="$(home_component)"
  ps="$(get_setting system pointer_speed)"
  w="$(get_setting global window_animation_scale)"; t="$(get_setting global transition_animation_scale)"; an="$(get_setting global animator_duration_scale)"
  wifi="$(sh_ "dumpsys wifi" | grep -m1 'mWifiInfo')"
  freq="$(printf '%s' "$wifi" | grep -oE 'Frequency: [0-9]+' | grep -oE '[0-9]+')"
  root="no su binary found"; [ -n "$(sh_ 'ls /system/xbin/su /system/bin/su /sbin/su 2>/dev/null')" ] && root="su binary present (not used)"
  mice="$(sh_ 'cat /proc/bus/input/devices' | awk '/^N: Name=/{n=$0; sub(/^N: Name=/,"",n)} /^H: Handlers=/{ if ($0 ~ /mouse/) print n }' | tr '\n' ';' | sed 's/;$//')"
  printf '  %-22s %s\n' "Device" "$model" "Android" "$andr (API $sdk)" "CPU ABIs" "$abi" "RAM" "$ram" "Storage (/data)" "$st" \
    "Resolution" "$res · ${den} dpi" "Refresh" "${hz:-?} Hz ${mode:+(output mode $mode)}" "Current launcher" "${home:-unknown}" \
    "Pointer speed" "$ps   (range -7…7, default 0)" "Animations" "window $w · transition $t · animator $an" \
    "Wi-Fi" "${freq:+$freq MHz }$( [ -n "$freq" ] && [ "$freq" -lt 3000 ] && echo '(2.4 GHz — shares band with air mouse)')" \
    "Root" "$root" "Pointer devices" "${mice:-none found}"
  printf '  %-22s %s\n' "Device" "$model" "Android" "$andr" "Launcher" "$home" "Pointer" "$ps" >> "$LOG"
}

# ---------------------------------------------------------------- 2. backup
backup() {
  step "Backing up the current state"
  local dir="$BACKUP/$STAMP" first=0
  if [ ! -d "$ORIG" ]; then dir="$ORIG"; first=1; fi
  mkdir -p "$dir"
  home_component > "$dir/original_home.txt"
  home_list > "$dir/home_activities.txt"
  {
    printf 'pointer_speed=%s\n' "$(get_setting system pointer_speed)"
    printf 'window_animation_scale=%s\n' "$(get_setting global window_animation_scale)"
    printf 'transition_animation_scale=%s\n' "$(get_setting global transition_animation_scale)"
    printf 'animator_duration_scale=%s\n' "$(get_setting global animator_duration_scale)"
  } > "$dir/key_settings.env"
  aq shell "settings list system" > "$dir/settings_system.txt" 2>&1
  aq shell "settings list secure" > "$dir/settings_secure.txt" 2>&1
  aq shell "settings list global" > "$dir/settings_global.txt" 2>&1
  aq shell "pm list packages -f" | sort > "$dir/packages_all.txt" 2>&1
  aq shell "pm list packages -s" | sort > "$dir/packages_system.txt" 2>&1
  aq shell "pm list packages -3" | sort > "$dir/packages_third_party.txt" 2>&1
  aq shell "pm list packages -d" | sort > "$dir/packages_disabled.txt" 2>&1
  aq shell "getprop" > "$dir/getprop.txt" 2>&1
  local home pkgname p n=0
  home="$(cat "$dir/original_home.txt")"
  pkgname="${home%%/*}"
  if [ -n "$pkgname" ] && [ "$pkgname" != "android" ] && [ "$pkgname" != "$PKG" ]; then
    mkdir -p "$dir/launcher-apk"
    for p in $(sh_ "pm path $pkgname" | sed 's/^package://'); do
      if "$ADB" -s "$DEVICE" pull "$p" "$dir/launcher-apk/" >> "$LOG" 2>&1; then n=$((n+1)); fi
    done
    [ $n -gt 0 ] && ok "launcher APK backed up ($pkgname, $n file(s))" || warn "launcher APK could not be pulled (read-protected) — not needed for rollback"
  fi
  ok "original launcher: ${home:-unknown}"
  ok "key settings: $(tr '\n' ' ' < "$dir/key_settings.env")"
  ok "package lists: $(wc -l < "$dir/packages_all.txt" | tr -d ' ') packages recorded"
  if [ $first = 1 ]; then ok "saved as backup/original  (the untouched state rollback returns to)"
  else ok "saved as backup/$STAMP  (backup/original from the first run is kept unchanged)"; fi
}

need_backup() { [ -f "$ORIG/key_settings.env" ] || backup; }
orig_value() { grep "^$1=" "$ORIG/key_settings.env" 2>/dev/null | head -1 | cut -d= -f2; }

# ---------------------------------------------------------------- 3. install
install_namo() {
  step "Installing NAMO TV"
  [ -f "$APK" ] || die "NAMO-TV.apk not found next to this script"
  need_backup
  local out
  out="$(a install -r "$APK")"
  if printf '%s' "$out" | grep -q Success; then ok "installed $(basename "$APK")"
  else fail "install failed: $out"; return 1; fi
  sh_ "dumpsys package $PKG" | grep -m1 versionName | sed 's/^ */  /'

  # optional permissions that only ADB can grant (both are revoked by rollback)
  sh_ "pm grant $PKG android.permission.WRITE_SECURE_SETTINGS" >/dev/null
  if sh_ "dumpsys package $PKG" | grep -q 'WRITE_SECURE_SETTINGS: granted=true'; then
    ok "Settings Center may change animation speed (WRITE_SECURE_SETTINGS granted)"
  else warn "WRITE_SECURE_SETTINGS not granted — Settings Center will show the Mac command instead"; fi
  sh_ "appops set $PKG GET_USAGE_STATS allow" >/dev/null
  if sh_ "appops get $PKG GET_USAGE_STATS" | grep -q allow; then ok "'Recently used' can include apps opened from anywhere (usage access)"
  else warn "usage access not granted — 'Recently used' lists apps opened from NAMO"; fi

  # tell the app which launcher was the original (shown in Settings Center › Restore)
  local ext="/sdcard/Android/data/$PKG/files"
  sh_ "mkdir -p $ext" >/dev/null
  if grep -q ResolverActivity "$ORIG/original_home.txt" 2>/dev/null; then
    echo "none fixed (Android asked which home app to use)" > "$TMP/original_home.txt"
  else cp "$ORIG/original_home.txt" "$TMP/original_home.txt"; fi
  if a push "$TMP/original_home.txt" "$ext/original_home.txt" >/dev/null; then ok "original launcher recorded on the box"; fi

  local t
  t="$(sh_ "am start -W -n $NAMO_HOME" | grep -E 'TotalTime' | grep -oE '[0-9]+')"
  [ -n "$t" ] && ok "NAMO TV started in ${t} ms" || warn "could not measure start-up time"
  sleep 2
  shot "namo-first-start"
  set_home_namo
}

set_home_namo() {
  namo_installed || { fail "NAMO TV isn't installed yet (bash namo.sh install)"; return 1; }
  if confirm "Make NAMO TV the default Home screen? (the original stays installed; 'bash namo.sh rollback' undoes it)" y; then
    local out
    out="$(sh_ "cmd package set-home-activity $NAMO_HOME")"
    if [ "$(home_component)" = "$NAMO_HOME" ]; then ok "Home button now opens NAMO TV ($out)"
    else
      warn "Android didn't accept the shell command ($out)."
      say "Press the Home button on the remote, choose NAMO TV, then 'Always'."
    fi
  else
    say "Skipped. NAMO TV is still available as an app; run 'bash namo.sh home namo' later."
  fi
}

home_cmd() {
  case "${1:-}" in
    namo) set_home_namo ;;
    original) restore_home ;;
    *) say "usage: bash namo.sh home namo|original"; say "current: $(home_component)" ;;
  esac
}

restore_home() {
  local orig list n choice c
  orig="$(cat "$ORIG/original_home.txt" 2>/dev/null)"
  if [ -z "$orig" ] || printf '%s' "$orig" | grep -q ResolverActivity || [ "$orig" = "$NAMO_HOME" ]; then
    # no fixed default was recorded: pick the only other home app, or ask
    list="$(home_list | grep -v "^$PKG/" | grep -v FallbackHome)"
    n="$(printf '%s\n' "$list" | grep -c /)"
    if [ "$n" = "1" ]; then orig="$list"
    elif [ "$n" -gt 1 ]; then
      say "Home apps on the box:"; printf '%s\n' "$list" | nl -w3 -s'. ' | sed 's/^/    /'
      printf '  Number of the original launcher: '; { read -r choice </dev/tty; } 2>/dev/null || choice=1
      orig="$(printf '%s\n' "$list" | sed -n "${choice}p")"
    fi
  fi
  [ -n "$orig" ] || { fail "no other launcher found"; return 1; }
  c="$(sh_ "cmd package set-home-activity $orig")"
  if [ "$(home_component)" = "$orig" ]; then ok "Home button opens the original launcher again ($orig)"
  else warn "set-home-activity said: $c — press Home and choose your original launcher → Always"; fi
  sh_ "am start -a android.intent.action.MAIN -c android.intent.category.HOME" >/dev/null
}

# ---------------------------------------------------------------- 4. air mouse
pointer_nodes() {  # prints "eventN|name|bus" for every input device with a mouse handler
  sh_ 'cat /proc/bus/input/devices' | awk '
    /^I: /{bus=$2; sub(/Bus=/,"",bus)}
    /^N: Name=/{n=$0; sub(/^N: Name=/,"",n); gsub(/"/,"",n)}
    /^H: Handlers=/{ if ($0 ~ /mouse/) { h=$0; sub(/^H: Handlers=/,"",h); k=split(h,p," ")
        for (i=1;i<=k;i++) if (p[i] ~ /^event[0-9]+$/) print p[i] "|" n "|" bus } }'
}

capture() {  # capture <eventN|all> <seconds> <outfile>
  local node="$1" secs="$2" out="$3" path=""
  [ "$node" != "all" ] && path="/dev/input/$node"
  log "\$ adb shell getevent -lt $path  (${secs}s)"
  if [ "$HAS_TIMEOUT" = 1 ]; then
    "$ADB" -s "$DEVICE" shell "timeout $secs getevent -lt $path" 2>/dev/null | tr -d '\r' > "$out"
  else
    "$ADB" -s "$DEVICE" shell "getevent -lt $path" 2>/dev/null | tr -d '\r' > "$out" &
    local pid=$!; sleep "$secs"; kill "$pid" 2>/dev/null; wait "$pid" 2>/dev/null
    sh_ "pkill getevent" >/dev/null 2>&1
  fi
}

analyze() {  # analyze <getevent file> <label>  → prints a result line, sets AN_* vars
  local f="$1" label="$2"
  awk '
    function same(a,b,c,d,   m1,m2) { m1=sqrt(a*a+b*b); m2=sqrt(c*c+d*d); return (m1>=2 && m2>=2 && (a*c+b*d) > 0.5*m1*m2) }
    function hex(s,   i,v,n,c) { s=tolower(s); v=0; n=length(s)
      for (i=1;i<=n;i++) { c=index("0123456789abcdef", substr(s,i,1)); if (c==0) return 0; v=v*16+c-1 }
      if (v>2147483647) v-=4294967296; return v }
    { line=$0; gsub(/\/dev\/input\/event[0-9]+:/,"",line); gsub(/[\[\]]/," ",line)
      n=split(line,f," "); if (n<4) next; t=f[1]+0
      if (f[2]=="EV_REL" && f[3]=="REL_X") { dx+=hex(f[4]); any=1 }
      else if (f[2]=="EV_REL" && f[3]=="REL_Y") { dy+=hex(f[4]); any=1 }
      else if (f[2]=="EV_SYN" && f[3]=="SYN_REPORT" && any) {
        if (pt>0) { dt=(t-pt)*1000
          if (dt>0 && dt<=250) { print "A", dt; ax=(dx<0?-dx:dx); ay=(dy<0?-dy:dy)
            if (ax>1.5*ay) print "H", dt; else if (ay>1.5*ax) print "V", dt
            # a dropout = the remote was clearly moving in one direction before AND after the gap
            # (pauses where you reverse direction are normal and are not counted)
            if (dt>40 && same(pdx,pdy,dx,dy)) print "D", dt
            sum+=dt; dist+=sqrt(dx*dx+dy*dy) } }
        pdx=dx; pdy=dy; pt=t; dx=0; dy=0; any=0 } }
    END { printf "S %.3f %.0f\n", sum, dist }' "$f" > "$f.dt"
  pct() {  # pct <class> → "n median p95 max drops"
    awk -v c="$1" '$1==c {print $2}' "$f.dt" | sort -n > "$f.$1"
    local n; n="$(wc -l < "$f.$1" | tr -d ' ')"
    if [ "$n" = 0 ]; then echo "0 0 0 0 0"; return; fi
    local p; p=$(( (n*95+99)/100 )); [ "$p" -lt 1 ] && p=1
    echo "$n $(sed -n "$((n/2+1))p" "$f.$1") $(sed -n "${p}p" "$f.$1") $(tail -1 "$f.$1") $(awk '$1>40' "$f.$1" | wc -l | tr -d ' ')"
  }
  set -- $(pct A); AN_N=$1; AN_MED=$2; AN_P95=$3; AN_MAX=$4
  set -- $(pct D); AN_DROP=$1; AN_DMAX=$4
  set -- $(pct H); AN_HN=$1; AN_HP95=$3
  set -- $(pct V); AN_VN=$1; AN_VP95=$3
  AN_RATE="$(awk -v m="$AN_MED" 'BEGIN{ if (m>0) printf "%.0f", 1000/m; else print 0 }')"
  printf '  %-12s %s reports · %s Hz · interval median %s / 95%% %s ms · mid-motion dropouts: %s (longest %s ms) · horiz/vert reports %s/%s\n' \
    "$label" "$AN_N" "$AN_RATE" "$(printf %.1f "$AN_MED")" "$(printf %.1f "$AN_P95")" "$AN_DROP" "$(printf %.0f "$AN_DMAX")" \
    "$AN_HN" "$AN_VN" | tee -a "$MOUSE_REPORT"
}

mouse() {
  step "Air Mouse investigation"
  MOUSE_REPORT="$REPORTS/mouse-$STAMP.txt"
  : > "$MOUSE_REPORT"
  need_backup
  local nodes node name bus
  nodes="$(pointer_nodes)"
  if [ -z "$nodes" ]; then
    warn "No input device with a mouse handler is connected. Plug in the air-mouse receiver and try again."
    return 1
  fi
  say "Pointer devices found:"
  printf '%s\n' "$nodes" | while IFS='|' read -r node name bus; do
    case "$bus" in 0003) bus="USB receiver";; 0005) bus="Bluetooth";; *) bus="bus $bus";; esac
    say "  • $name ($node, $bus)"
  done | tee -a "$MOUSE_REPORT"
  node="all"
  if [ "$(printf '%s\n' "$nodes" | grep -c .)" = 1 ]; then node="${nodes%%|*}"; fi
  printf 'capture node: %s\n' "$node" >> "$MOUSE_REPORT"

  say ""
  say "Part 1 — measuring what the remote actually sends (input side)."
  say "Point the air mouse at the TV. After you press Enter, keep moving the cursor"
  say "${B}LEFT ↔ RIGHT continuously for 8 seconds${N}, at the speed you normally use."
  pause
  ( sh_ "top -b -d 3 -n 2 -m 8" > "$TMP/top.txt" 2>&1 ) &
  capture "$node" 8 "$TMP/h.ev"
  wait
  say "Now ${B}UP ↕ DOWN continuously for 8 seconds${N}."
  pause
  capture "$node" 8 "$TMP/v.ev"
  printf '\n' | tee -a "$MOUSE_REPORT"
  analyze "$TMP/h.ev" "Left↔Right"; local hr="$AN_RATE" hd="$AN_DROP" hn="$AN_N" hmax="$AN_DMAX"
  analyze "$TMP/v.ev" "Up↕Down";    local vr="$AN_RATE" vd="$AN_DROP"
  cp "$TMP/h.ev" "$REPORTS/mouse-$STAMP-horizontal.getevent.txt"
  cp "$TMP/v.ev" "$REPORTS/mouse-$STAMP-vertical.getevent.txt"
  { printf '\nCPU while moving:\n'; cat "$TMP/top.txt"; } >> "$MOUSE_REPORT"

  # display + radio context
  local hz freq
  hz="$(refresh_rate)"
  freq="$(sh_ "dumpsys wifi" | grep -m1 'mWifiInfo' | grep -oE 'Frequency: [0-9]+' | grep -oE '[0-9]+')"
  printf 'display fps: %s\nwifi MHz: %s\n' "${hz:-?}" "${freq:-?}" >> "$MOUSE_REPORT"

  step "Findings"
  if [ "${hn:-0}" -lt 20 ]; then
    warn "Very few movement reports were captured ($hn). Was the cursor moving the whole time?"
  else
    if [ "${hr:-0}" -lt 50 ]; then
      warn "Low report rate: the remote sends only ~${hr} position updates per second. Android can only draw the"
      say  "  cursor where it is told; no Android setting can add missing updates (batteries / receiver position / remote)."
    else ok "Report rate is healthy (~${hr} Hz horizontally, ~${vr} Hz vertically)."; fi
    if [ "${hd:-0}" -ge 3 ] || awk -v m="$hmax" 'BEGIN{exit !(m>80)}'; then
      warn "Left↔right movement has $hd mid-motion dropouts (longest $(printf %.0f "$hmax") ms) — the stutter you feel."
      say  "  This happens before Android: radio interference or the remote's sensor. Fixes, in order:"
      say  "  1) USB extension cable so the receiver is ~30 cm from the box and in line of sight"
      say  "  2) connect the box's Wi-Fi to 5 GHz (the receiver uses 2.4 GHz)   3) fresh batteries"
    else ok "No meaningful dropouts while moving left↔right."; fi
    if [ "${hd:-0}" -ge 3 ] && [ "${hd:-0}" -gt $(( ${vd:-0} * 2 + 1 )) ]; then
      warn "Horizontal motion drops far more updates than vertical ($hd vs ${vd:-0}) → remote/receiver side, not Android."
    fi
  fi
  if [ -n "$freq" ] && [ "$freq" -lt 3000 ]; then warn "Wi-Fi is on 2.4 GHz ($freq MHz) — same band as the receiver."; fi
  if [ -n "$hz" ] && awk -v x="$hz" 'BEGIN{exit !(x<59)}'; then warn "Display runs at ${hz} Hz — choose a 60 Hz output mode for a smoother cursor."; fi

  say ""
  say "Part 2 — pointer speed. Android's range is -7…+7 (0 = default). We'll try several values;"
  say "for each one, move across the screen and try to stop on small icons, then rate it 1–5."
  local orig cur best=0 bestv="" v r results=""
  orig="$(get_setting system pointer_speed)"; [ "$orig" = "null" ] && orig=0
  for v in 0 2 3 4 5; do
    sh_ "settings put system pointer_speed $v" >/dev/null
    cur="$(get_setting system pointer_speed)"
    [ "$cur" = "$v" ] || { warn "could not set $v (got $cur)"; continue; }
    printf '  %sSpeed %+d%s is active — try it, then rate 1 (bad) … 5 (perfect), Enter to skip: ' "$B" "$v" "$N"
    { read -r r </dev/tty; } 2>/dev/null || r=""
    case "$r" in [1-5]) ;; *) r=0 ;; esac
    results="$results $v:$r"
    log "pointer_speed $v rated $r"
    if [ "$r" -gt "$best" ]; then best=$r; bestv=$v; fi   # ties keep the slower (more precise) value
  done
  printf '\npointer speed ratings:%s\n' "$results" >> "$MOUSE_REPORT"
  if [ -n "$bestv" ] && confirm "Keep pointer speed $bestv (rated $best/5)? (No = back to $orig)" y; then
    sh_ "settings put system pointer_speed $bestv" >/dev/null
    ok "pointer speed = $(get_setting system pointer_speed) (was $orig; rollback restores $(orig_value pointer_speed))"
  else
    sh_ "settings put system pointer_speed $orig" >/dev/null
    ok "pointer speed back to $(get_setting system pointer_speed)"
  fi
  ok "full measurements: reports/$(basename "$MOUSE_REPORT")"
  say "Tip: Settings Center › Air Mouse has a live cursor lab you can use with the remote any time."
}

pointer() {
  local v="${1:-}"
  case "$v" in -7|-6|-5|-4|-3|-2|-1|0|1|2|3|4|5|6|7) ;; *) die "usage: bash namo.sh pointer <-7..7>" ;; esac
  need_backup
  sh_ "settings put system pointer_speed $v" >/dev/null
  [ "$(get_setting system pointer_speed)" = "$v" ] && ok "pointer speed = $v" || fail "pointer speed not applied"
}

# ---------------------------------------------------------------- 5. performance
animations() {
  local v="${1:-}"
  case "$v" in ''|*[!0-9.]*) die "usage: bash namo.sh animations 1|0.5|0" ;; esac
  need_backup
  local k
  for k in window_animation_scale transition_animation_scale animator_duration_scale; do sh_ "settings put global $k $v" >/dev/null; done
  ok "animations: window $(get_setting global window_animation_scale) · transition $(get_setting global transition_animation_scale) · animator $(get_setting global animator_duration_scale)"
}

gfx() {  # prints "frames janky% p90"
  sh_ "dumpsys gfxinfo $PKG" | awk '
    /Total frames rendered/ && f=="" {f=$NF} /Janky frames/ && j=="" {j=$4} /90th percentile/ && p=="" {p=$3}
    END { printf "%s %s %s", (f==""?0:f), (j==""?"n/a":j), (p==""?"n/a":p) }'
}

navigate() {  # a fixed D-pad route through the home screen
  local k
  for k in DPAD_DOWN DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_LEFT DPAD_DOWN DPAD_RIGHT DPAD_RIGHT DPAD_DOWN DPAD_DOWN DPAD_UP DPAD_UP DPAD_UP DPAD_UP; do
    key "KEYCODE_$k" 0.35
  done
}

perf() {
  step "Animation comparison (measured, then you choose)"
  namo_installed || die "install NAMO TV first (bash namo.sh install)"
  need_backup
  local orig scale i t sum res
  orig="$(get_setting global window_animation_scale)"
  printf '  %-10s %-22s %-28s\n' "scale" "Settings app start (ms)" "NAMO navigation frames/jank/p90" | tee -a "$LOG"
  for scale in 1 0.5; do
    animations "$scale" >/dev/null
    sum=0
    for i in 1 2 3; do
      t="$(sh_ "am start -W -a android.settings.SETTINGS" | grep TotalTime | grep -oE '[0-9]+')"
      sum=$((sum + ${t:-0})); sleep 1.5; key KEYCODE_HOME 1.5
    done
    sh_ "am start -n $NAMO_HOME" >/dev/null; sleep 2
    sh_ "dumpsys gfxinfo $PKG reset" >/dev/null
    navigate
    res="$(gfx)"
    printf '  %-10s %-22s %-28s\n' "${scale}x" "$((sum / 3))" "$res" | tee -a "$LOG"
  done
  say ""
  say "How to read this: animation speed doesn't change how fast apps load (first column stays similar);"
  say "it shortens the transitions you watch, so the box feels quicker. Jank % should not get worse."
  if confirm "Use 0.5× animations (recommended)?" y; then animations 0.5
  elif [ "$orig" != "null" ]; then animations "$orig"; else animations 1; fi
}

# ---------------------------------------------------------------- 6. tests
test_all() {
  step "Real-device test of NAMO TV"
  namo_installed || die "NAMO TV isn't installed (bash namo.sh install)"
  say "For about two minutes the tool will press buttons on the box (it also opens a movie and a series)."
  say "Please don't use the remote, and make sure the box is online."
  confirm "Start the test?" y || return 0
  local TR="$REPORTS/test-$STAMP.txt" pass=0 failn=0 out t cold mem home_ok orig
  : > "$TR"
  res() { if [ "$1" = ok ]; then ok "$2"; pass=$((pass+1)); printf 'PASS  %s\n' "$2" >> "$TR"
          else fail "$2"; failn=$((failn+1)); printf 'FAIL  %s\n' "$2" >> "$TR"; fi; }
  sh_ "logcat -c" >/dev/null 2>&1

  out="$(sh_ "dumpsys package $PKG" | grep -m1 versionName | tr -d ' ')"
  res ok "installed: $out"
  sh_ "am force-stop $PKG" >/dev/null
  cold="$(sh_ "am start -W -n $NAMO_HOME" | grep TotalTime | grep -oE '[0-9]+')"
  [ -n "$cold" ] && res ok "cold start ${cold} ms" || res fail "NAMO TV did not start"
  sleep 3; shot "01-home"
  case "$(focused_window)" in *"$PKG"*) res ok "home screen in front";; *) res fail "home screen not in front ($(focused_window))";; esac

  sh_ "dumpsys gfxinfo $PKG reset" >/dev/null
  key KEYCODE_DPAD_DOWN 1; shot "02-row-focus"
  navigate
  out="$(gfx)"; res ok "D-pad navigation: frames/janky/p90 = $out"
  printf 'gfx %s\n' "$out" >> "$TR"

  key KEYCODE_HOME 1.5
  key KEYCODE_DPAD_DOWN 1
  key KEYCODE_MENU 1.5; shot "03-app-options"
  case "$(focused_window)" in *"$PKG"*) res ok "Menu key opens app options";; *) res fail "app options dialog";; esac
  key KEYCODE_BACK 1
  sh_ "input text k" >/dev/null; sleep 1.5; shot "04-search"
  key KEYCODE_BACK 0.8; key KEYCODE_BACK 0.8
  key KEYCODE_DPAD_UP 0.5; key KEYCODE_DPAD_UP 0.5

  sh_ "am start -n $NAMO_SETTINGS --es section mouse" >/dev/null; sleep 2; shot "05-settings-airmouse"
  case "$(focused_window)" in *SettingsActivity*) res ok "Settings Center opens";; *) res fail "Settings Center";; esac
  sh_ "am start -n $NAMO_SETTINGS --es section performance" >/dev/null; sleep 2; shot "06-settings-performance"
  key KEYCODE_BACK 0.8; key KEYCODE_BACK 0.8; key KEYCODE_BACK 0.8

  # open an app from the home screen and come back with Home
  key KEYCODE_HOME 1.5
  key KEYCODE_DPAD_DOWN 1
  key KEYCODE_DPAD_CENTER 5
  out="$(focused_window)"; shot "07-app-opened"
  case "$out" in *"$PKG"*|"") res fail "OK on a card did not open an app ($out)";; *) res ok "OK opens an app: ${out%% *}";; esac
  key KEYCODE_HOME 2
  home_ok="$(focused_window)"
  if [ "$(home_component)" = "$NAMO_HOME" ]; then
    case "$home_ok" in *"$PKG"*) res ok "Home button returns to NAMO TV";; *) res fail "Home went to: $home_ok";; esac
  else
    say "  (NAMO TV is not the default Home yet — Home-button test skipped)"
  fi
  shot "08-back-home"

  # live background: is it running, and at what frame rate (designed for ~30 fps)?
  local layer fps
  sleep 3
  layer="$(sh_ "dumpsys SurfaceFlinger --list" | grep -m1 'SurfaceView.*namo.*HomeActivity')"
  if [ -n "$layer" ]; then
    # median frame interval of the live layer (pauses don't skew it)
    fps="$(sh_ "dumpsys SurfaceFlinger --latency '$layer'" | awk 'NR>1 && $2>0 && $2<9e18 { if (p>0 && $2>p) print $2-p; p=$2 }' \
      | sort -n | awk '{ a[NR]=$1 } END { if (NR>3) printf "%.0f", 1e9/a[int(NR/2)+1] }')"
    [ -n "$fps" ] && res ok "live background running (~${fps} fps)" || res ok "live background layer present (no recent frames — paused or still)"
  elif sh_ "logcat -d" 2>/dev/null | grep -q "live background disabled"; then
    res fail "live background refused by the GPU — fell back to a still wallpaper (details in the test report)"
    sh_ "logcat -d" 2>/dev/null | grep "live background disabled" >> "$TR"
  else
    say "  (live background is switched off — still wallpaper in use)"
  fi

  # Movies tab → Netflix Top 10 → details page, then Series tab → details page
  key KEYCODE_HOME 1.5
  key KEYCODE_DPAD_UP 0.8
  key KEYCODE_DPAD_RIGHT 8; shot "09-movies-tab"
  key KEYCODE_DPAD_DOWN 0.8; key KEYCODE_DPAD_DOWN 1.5; shot "10-netflix-top10-row"
  key KEYCODE_DPAD_CENTER 6
  case "$(focused_window)" in *DetailsActivity*) res ok "movie page opens (rating, story, Open in Netflix)";; *) res fail "movie page ($(focused_window))";; esac
  shot "11-movie-details"
  key KEYCODE_BACK 1.5
  key KEYCODE_DPAD_UP 0.6; key KEYCODE_DPAD_UP 0.6
  key KEYCODE_DPAD_RIGHT 8; shot "12-series-tab"
  key KEYCODE_DPAD_DOWN 0.8; key KEYCODE_DPAD_DOWN 1.5
  key KEYCODE_DPAD_CENTER 6
  case "$(focused_window)" in *DetailsActivity*) res ok "series page opens";; *) res fail "series page ($(focused_window))";; esac
  shot "13-series-details"
  key KEYCODE_BACK 1.5
  key KEYCODE_HOME 1.5
  # which apps can play the titles (information only — NAMO never installs or signs in to them)
  local app_nf app_atv
  app_nf="$(sh_ "pm list packages com.netflix" | grep -oE 'com\.netflix\.(ninja|mediaclient)' | head -1)"
  app_atv="$(sh_ "pm list packages com.apple.atve" | grep -c 'com.apple.atve.androidtv.appletv')"
  [ -n "$app_nf" ] && say "  Netflix app: installed ($app_nf)" || say "  Netflix app: not installed - the Open in Netflix button will ask you to install it"
  [ "${app_atv:-0}" -gt 0 ] && say "  Apple TV app: installed" || say "  Apple TV app: not installed - the Open in Apple TV button will ask you to install it"

  mem="$(sh_ "dumpsys meminfo $PKG" | grep -m1 'TOTAL' | awk '{print $2}')"
  [ -n "$mem" ] && res ok "memory: $((mem / 1024)) MB PSS" || res fail "memory reading"
  printf 'meminfo:\n%s\n' "$(sh_ "dumpsys meminfo $PKG" | grep -E 'TOTAL|Java Heap|Native Heap|Graphics|Views:' )" >> "$TR"

  out="$(sh_ "logcat -d -b crash" 2>/dev/null; sh_ "logcat -d -s AndroidRuntime:E" 2>/dev/null)"
  if printf '%s' "$out" | grep -q "$PKG"; then
    res fail "crash found — details in the test report"; printf '\n--- crash log ---\n%s\n' "$out" >> "$TR"
  else res ok "no crashes logged"; fi
  [ -n "$(sh_ "pidof $PKG")" ] && res ok "NAMO TV process alive" || res fail "NAMO TV process not running"

  orig="$(cat "$ORIG/original_home.txt" 2>/dev/null)"; orig="${orig%%/*}"
  if [ -n "$orig" ] && [ "$orig" != "android" ] && [ "$orig" != "$PKG" ]; then
    if sh_ "pm path $orig" | grep -q package: && ! sh_ "pm list packages -d" | grep -q "package:$orig\$"; then
      res ok "original launcher still installed and enabled ($orig)"
    else res fail "original launcher missing or disabled ($orig)"; fi
  fi
  sh_ "logcat -d -v time -t 400 | grep -iE 'namo|AndroidRuntime'" >> "$TR" 2>/dev/null
  step "Result: $pass passed, $failn failed"
  ok "details: reports/$(basename "$TR") · screenshots: reports/screens/"
}

# ---------------------------------------------------------------- 7. rollback
rollback() {
  step "Rollback to the original Android TV experience"
  [ -f "$ORIG/key_settings.env" ] || die "backup/original not found — nothing was changed by this tool"
  say "This restores: original Home app, pointer speed and animation speeds as recorded in backup/original,"
  say "and removes NAMO's extra permissions. NAMO TV itself is only uninstalled if you say so."
  confirm "Roll back now?" y || return 0
  restore_home
  local k v
  for k in pointer_speed window_animation_scale transition_animation_scale animator_duration_scale; do
    v="$(orig_value $k)"
    local ns=global; [ "$k" = pointer_speed ] && ns=system
    if [ -z "$v" ] || [ "$v" = "null" ]; then sh_ "settings delete $ns $k" >/dev/null; ok "$k → Android default (was unset)"
    else sh_ "settings put $ns $k $v" >/dev/null; ok "$k → $(get_setting $ns $k)"; fi
  done
  if namo_installed; then
    sh_ "pm revoke $PKG android.permission.WRITE_SECURE_SETTINGS" >/dev/null 2>&1
    sh_ "appops set $PKG GET_USAGE_STATS default" >/dev/null 2>&1
    ok "NAMO TV's extra permissions removed"
    if confirm "Also uninstall NAMO TV? (No keeps it as a normal app you can open from the original launcher)" n; then
      out="$(a uninstall "$PKG")"; printf '%s' "$out" | grep -q Success && ok "NAMO TV uninstalled" || fail "uninstall: $out"
    fi
  fi
  ok "Home is now: $(home_component)"
  shot "after-rollback"
}

# ---------------------------------------------------------------- extras
wallpaper() {
  local f="${1:-}"; [ -f "$f" ] || die "usage: bash namo.sh wallpaper /path/to/image.jpg"
  namo_installed || die "install NAMO TV first"
  local d="/sdcard/Android/data/$PKG/files/wallpapers"
  sh_ "mkdir -p $d" >/dev/null
  a push "$f" "$d/" >/dev/null && ok "added — choose it in NAMO Settings › Wallpaper" || fail "push failed"
}

icon() {
  local p="${1:-}" f="${2:-}"
  [ -n "$p" ] && [ -f "$f" ] || die "usage: bash namo.sh icon <package.name> /path/to/image.png   (wide images become banners)"
  namo_installed || die "install NAMO TV first"
  local ext="${f##*.}" d="/sdcard/Android/data/$PKG/files/icons"
  sh_ "mkdir -p $d" >/dev/null
  a push "$f" "$d/$p.$ext" >/dev/null && ok "custom icon set for $p — it appears after NAMO TV reloads (press Home)" || fail "push failed"
  sh_ "am force-stop $PKG" >/dev/null
}

# Saves the user's free TMDB key on the box so the Movies / Series tabs list the full Netflix and Apple TV+
# catalogues with ratings. The key is checked with TMDB first and never written to the session log.
tmdb() {
  local k="${1:-}" code tmp
  if [ -z "$k" ]; then
    say "Get a free key: themoviedb.org → create an account → Settings › API → request a developer key."
    say "Then run:  bash namo.sh tmdb YOUR_API_KEY      (the short API Key or the long Read Access Token)"
    say "Remove it: bash namo.sh tmdb remove"
    return 1
  fi
  namo_installed || die "install NAMO TV first:  bash namo.sh install"
  local d="/sdcard/Android/data/$PKG/files"
  if [ "$k" = remove ]; then
    sh_ "rm -f $d/tmdb_key.txt" >/dev/null
    warn "key file removed — to forget a key already saved inside NAMO, use Settings › Movies & Series › Remove key"
    return 0
  fi
  step "Checking the TMDB key"
  command -v curl >/dev/null 2>&1 || die "curl is missing"
  # the key goes to curl on stdin (not the command line) and is never logged
  if [ "${#k}" -gt 40 ]; then
    code="$(printf 'url = "https://api.themoviedb.org/3/configuration"\nheader = "Authorization: Bearer %s"\n' "$k" | curl -s -o /dev/null -w '%{http_code}' -m 15 -K -)"
  else
    code="$(printf 'url = "https://api.themoviedb.org/3/configuration?api_key=%s"\n' "$k" | curl -s -o /dev/null -w '%{http_code}' -m 15 -K -)"
  fi
  case "$code" in
    200) ok "TMDB accepted the key" ;;
    401) die "TMDB rejected this key (401) — copy it again from themoviedb.org › Settings › API" ;;
    000) warn "couldn't reach TMDB from this Mac — saving the key anyway; NAMO checks it again on the TV" ;;
    *) warn "TMDB answered HTTP $code — saving the key anyway" ;;
  esac
  tmp="$(mktemp "${TMPDIR:-/tmp}/namo-tmdb.XXXXXX")" || die "mktemp failed"
  chmod 600 "$tmp"; printf '%s\n' "$k" > "$tmp"
  sh_ "mkdir -p $d" >/dev/null
  if a push "$tmp" "$d/tmdb_key.txt" >/dev/null; then
    ok "key saved on the box — NAMO moves it into its private settings on first use"
  else
    fail "push failed"
  fi
  rm -f "$tmp"
  sh_ "am force-stop $PKG" >/dev/null
  sh_ "am start -n $PKG/.HomeActivity" >/dev/null
  say "Open the Movies or Series tab: the Netflix and Apple TV+ lists now load for your country (Settings › Movies & Series)."
}

status() {
  step "Status"
  printf '  %-18s %s\n' "Home app" "$(home_component)" "NAMO TV" "$(namo_installed && echo installed || echo 'not installed')" \
    "Pointer speed" "$(get_setting system pointer_speed)" "Animations" "$(get_setting global window_animation_scale) / $(get_setting global transition_animation_scale) / $(get_setting global animator_duration_scale)" \
    "Original backup" "$( [ -d "$ORIG" ] && echo "backup/original ($(cat "$ORIG/original_home.txt" 2>/dev/null))" || echo none)"
}

pack_report() {
  step "Packing a report you can upload for analysis"
  local z="$REPORTS/NAMO-report-$STAMP.zip"
  ( cd "$HERE" && zip -q -r "$z" reports -x 'reports/*.zip' && \
    [ -d "$ORIG" ] && zip -q "$z" backup/original/key_settings.env backup/original/original_home.txt backup/original/home_activities.txt ) 2>/dev/null
  [ -f "$z" ] && ok "reports/$(basename "$z")  ← upload this file in the chat" || fail "zip failed"
  dim "(contains diagnostics, test results and screenshots — no passwords; Wi-Fi names and MAC addresses are hidden)"
}

all() {
  connect; diagnose; backup; install_namo || exit 1; test_all
  if confirm "Run the guided air-mouse investigation now (about 2 minutes)?" y; then mouse; fi
  pack_report
  step "Done"
  say "Undo everything any time:  bash namo.sh rollback"
}

usage() {
  cat <<EOF

  ${B}NAMO TV device tool v$VERSION${N}   (box: ${DEVICE:-asked on first run})

  bash namo.sh all            connect → diagnose → backup → install → test → air mouse → report
  bash namo.sh diagnose       full read-only diagnostic report
  bash namo.sh backup         record launcher, settings, package lists, launcher APK
  bash namo.sh install        install/update NAMO TV and (optionally) make it the Home app
  bash namo.sh test           automated remote-control test with screenshots
  bash namo.sh mouse          guided air-mouse measurement + pointer-speed comparison
  bash namo.sh pointer N      set pointer speed (-7…7, Android default 0)
  bash namo.sh perf           compare 1× vs 0.5× animations, then choose
  bash namo.sh animations X   set animation speed (1, 0.5 or 0)
  bash namo.sh home namo|original   switch the Home app
  bash namo.sh wallpaper FILE add your own wallpaper image
  bash namo.sh icon PKG FILE  custom artwork for an app
  bash namo.sh tmdb KEY       free TMDB key → full Netflix & Apple TV+ lists with ratings
  bash namo.sh status         what's active right now
  bash namo.sh report         zip reports for upload
  bash namo.sh rollback       restore the original launcher and settings

  Box IP:   asked on the first run and saved in .namo-device
            (or: NAMO_DEVICE=192.168.1.50 bash namo.sh …   ·   rm .namo-device to change it)
  Every ADB command is logged in reports/session-*.log
EOF
}

menu() {
  usage
  printf '  Run everything now? [Y/n] '; local x; { read -r x </dev/tty; } 2>/dev/null || x=n
  case "$x" in ""|y|Y) all ;; *) exit 0 ;; esac
}

# ---------------------------------------------------------------- main
case "${1:-}" in tmdb) log "namo.sh v$VERSION tmdb <key hidden>" ;; *) log "namo.sh v$VERSION $*" ;; esac
cmd="${1:-menu}"; [ $# -gt 0 ] && shift
case "$cmd" in
  help|-h|--help) usage ;;
  menu) menu ;;
  all) all ;;
  connect) connect; summary ;;
  diagnose|diag) connect; diagnose ;;
  backup) connect; backup ;;
  install) connect; install_namo ;;
  test) connect; test_all; pack_report ;;
  mouse) connect; mouse ;;
  pointer) connect; pointer "$@" ;;
  perf) connect; perf ;;
  animations|anim) connect; animations "$@" ;;
  home) connect; home_cmd "$@" ;;
  wallpaper) connect; wallpaper "$@" ;;
  icon) connect; icon "$@" ;;
  tmdb) [ $# -gt 0 ] || { tmdb; exit 1; }; connect; tmdb "$@" ;;
  status) connect; status ;;
  report) pack_report ;;
  rollback) connect; rollback ;;
  *) usage; exit 1 ;;
esac
