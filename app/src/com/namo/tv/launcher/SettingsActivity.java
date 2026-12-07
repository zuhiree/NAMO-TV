package com.namo.tv.launcher;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.hardware.input.InputManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Display;
import android.view.FocusFinder;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** NAMO TV Settings Center: one place for display, air mouse, remote, look, apps and system health. */
public final class SettingsActivity extends Activity {
    static final String EXTRA_SECTION = "section";

    private static final String[][] SECTIONS = {
            {"display", "display", "Display"},
            {"mouse", "mouse", "Air Mouse"},
            {"remote", "remote", "Remote & Keys"},
            {"wallpaper", "image", "Wallpaper"},
            {"home", "layout", "Home Screen"},
            {"media", "film", "Movies & Series"},
            {"apps", "apps", "Applications"},
            {"network", "network", "Network"},
            {"storage", "storage", "Storage"},
            {"performance", "speed", "Performance"},
            {"restore", "restore", "Restore Launcher"},
            {"about", "info", "About NAMO TV"},
    };

    private AppRepo repo;
    private SharedPreferences sp;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<String, Pill> navItems = new LinkedHashMap<>();
    private ScrollView contentScroll;
    private LinearLayout content;
    private String current;
    private boolean resumed;

    // live views
    private final List<Runnable> live = new ArrayList<>();
    private final Runnable liveTick = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            for (Runnable r : new ArrayList<>(live)) r.run();
            if (!live.isEmpty()) ui.postDelayed(this, 1500);
        }
    };

    // remote tester
    private final Set<String> seenKeys = new HashSet<>();
    private final LinkedList<String> keyLog = new LinkedList<>();
    private final Map<String, TextView> keyChips = new LinkedHashMap<>();
    private TextView keyLogView;
    private boolean backArmed;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        repo = new AppRepo(this);
        sp = repo.sp;
        applyWallpaper();

        LinearLayout root = new LinearLayout(this);
        root.setPadding(Ui.dp(48), Ui.dp(30), 0, Ui.dp(30));
        root.setClipChildren(false);

        GlassCard navPanel = new GlassCard(this, false);
        navPanel.setFill(0x33070B16);
        navPanel.setClipChildren(false);
        navPanel.addView(new LogoView(this));
        navPanel.addView(Ui.text(this, "Settings Center", 20, Ui.TEXT, Ui.bold), Ui.lp(Ui.WRAP, Ui.WRAP, 0, Ui.dp(18), 0, Ui.dp(14)));
        ScrollView navScroll = new ScrollView(this);
        navScroll.setVerticalScrollBarEnabled(false);
        navScroll.setClipChildren(false);
        navScroll.setClipToPadding(false);
        navScroll.setPadding(Ui.dp(4), Ui.dp(4), Ui.dp(4), Ui.dp(4));
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.VERTICAL);
        nav.setClipChildren(false);
        for (final String[] s : SECTIONS) {
            Pill p = Dialogs.item(this, s[1], s[2]);
            p.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override public void onFocusChange(View v, boolean has) { if (has) show(s[0]); }
            });
            p.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { focusContent(); }
            });
            nav.addView(p, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, Ui.dp(6)));
            navItems.put(s[0], p);
        }
        navScroll.addView(nav, new ViewGroup.LayoutParams(Ui.MATCH, Ui.WRAP));
        navPanel.addView(navScroll, Ui.lp(Ui.MATCH, 0));
        ((LinearLayout.LayoutParams) navScroll.getLayoutParams()).weight = 1;
        root.addView(navPanel, Ui.lp(Ui.dp(270), Ui.MATCH));

        contentScroll = new ScrollView(this);
        contentScroll.setVerticalScrollBarEnabled(false);
        contentScroll.setClipChildren(false);
        contentScroll.setClipToPadding(false);
        contentScroll.setPadding(Ui.dp(28), Ui.dp(6), Ui.dp(48), Ui.dp(24));
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        contentScroll.addView(content, new ViewGroup.LayoutParams(Ui.MATCH, Ui.WRAP));
        root.addView(contentScroll, Ui.lp(0, Ui.MATCH));
        ((LinearLayout.LayoutParams) contentScroll.getLayoutParams()).weight = 1;
        setContentView(root);

        String start = getIntent().getStringExtra(EXTRA_SECTION);
        if (start == null || !navItems.containsKey(start)) start = "display";
        show(start);
        navItems.get(start).requestFocus();
    }

    private void applyWallpaper() {
        Point size = new Point();
        getWindowManager().getDefaultDisplay().getRealSize(size);
        Bitmap bmp = Wallpapers.load(this, sp.getString("wallpaper", Wallpapers.DEFAULT), Math.max(640, size.x / 2), Math.max(360, size.y / 2));
        getWindow().setBackgroundDrawable(Wallpapers.windowBackground(this, bmp));
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        ui.removeCallbacks(liveTick);
        if (!live.isEmpty()) ui.post(liveTick);
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        ui.removeCallbacks(liveTick);
    }

    // ------------------------------------------------------------------ navigation

    private int showGen;

    private void show(String id) {
        if (id.equals(current)) return;
        current = id;
        showGen++;
        backArmed = false;
        live.clear();
        ui.removeCallbacks(liveTick);
        for (Map.Entry<String, Pill> e : navItems.entrySet()) e.getValue().setSelectedItem(e.getKey().equals(id));
        content.removeAllViews();
        contentScroll.scrollTo(0, 0);
        switch (id) {
            case "display": buildDisplay(); break;
            case "mouse": buildMouse(); break;
            case "remote": buildRemote(); break;
            case "wallpaper": buildWallpaper(); break;
            case "home": buildHome(); break;
            case "media": buildMedia(); break;
            case "apps": buildApps(); break;
            case "network": buildNetwork(); break;
            case "storage": buildStorage(); break;
            case "performance": buildPerformance(); break;
            case "restore": buildRestore(); break;
            default: buildAbout();
        }
        if (!live.isEmpty() && resumed) ui.postDelayed(liveTick, 1500);
    }

    private void rebuild() {
        String id = current;
        current = null;
        show(id);
    }

    private void focusContent() {
        View first = FocusFinder.getInstance().findNextFocus(content, null, View.FOCUS_DOWN);
        if (first != null) first.requestFocus();
    }

    private boolean inContent(View v) {
        while (v != null) {
            if (v == content) return true;
            ViewParent p = v.getParent();
            v = p instanceof View ? (View) p : null;
        }
        return false;
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if ("remote".equals(current) && e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) logKey(e);
        View f = getCurrentFocus();
        if ("remote".equals(current) && f != null && "capture".equals(f.getTag()) && !passThrough(e.getKeyCode())) {
            return true; // captured by the key test area
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT && f != null && inContent(f)) {
            View next = FocusFinder.getInstance().findNextFocus(content, f, View.FOCUS_LEFT);
            if (next == null) {
                Pill p = navItems.get(current);
                if (p != null) { p.requestFocus(); return true; }
            }
        }
        return super.dispatchKeyEvent(e);
    }

    @Override public void onBackPressed() {
        if ("remote".equals(current) && !backArmed) {
            backArmed = true;
            Toast.makeText(this, "Back works ✓ — press Back again to leave", Toast.LENGTH_SHORT).show();
            return;
        }
        View f = getCurrentFocus();
        if (f != null && inContent(f)) {
            Pill p = navItems.get(current);
            if (p != null) { p.requestFocus(); return; }
        }
        super.onBackPressed();
    }

    // ------------------------------------------------------------------ builders

    private void header(String title, String sub) {
        content.addView(Ui.text(this, title, 30, Ui.TEXT, Ui.bold), Ui.lp(Ui.WRAP, Ui.WRAP, 0, Ui.dp(14), 0, 0));
        if (sub != null) content.addView(Ui.text(this, sub, 15, Ui.TEXT_DIM, Ui.regular), Ui.lp(Ui.WRAP, Ui.WRAP, 0, Ui.dp(8), 0, Ui.dp(8)));
    }

    private LinearLayout card(String title) {
        GlassCard c = new GlassCard(this, false);
        c.setClipChildren(false);
        if (title != null) c.addView(Ui.text(this, title, 17, Ui.TEXT, Ui.medium), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, 0, Ui.dp(12)));
        content.addView(c, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(16), 0, 0));
        return c;
    }

    private TextView row(LinearLayout parent, String label, String value) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        TextView l = Ui.text(this, label, 14, Ui.TEXT_DIM, Ui.regular);
        r.addView(l, Ui.lp(Ui.dp(210), Ui.WRAP));
        TextView v = Ui.text(this, value, 15, Ui.TEXT, Ui.medium);
        r.addView(v, Ui.lp(0, Ui.WRAP));
        ((LinearLayout.LayoutParams) v.getLayoutParams()).weight = 1;
        parent.addView(r, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(5), 0, Ui.dp(5)));
        return v;
    }

    private TextView note(LinearLayout parent, String text, int color) {
        TextView t = Ui.text(this, text, 14, color, Ui.regular);
        t.setLineSpacing(Ui.dp(3), 1f);
        parent.addView(t, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(10), 0, 0));
        return t;
    }

    private LinearLayout buttons(LinearLayout parent) {
        LinearLayout r = new LinearLayout(this);
        r.setClipChildren(false);
        r.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(r, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(14), 0, 0));
        return r;
    }

    private Pill button(LinearLayout row, String icon, String text, View.OnClickListener l) {
        Pill p = new Pill(this, icon, text, false);
        p.setOnClickListener(l);
        row.addView(p, Ui.lp(Ui.WRAP, Ui.WRAP, row.getChildCount() == 0 ? 0 : Ui.dp(12), 0, 0, 0));
        return p;
    }

    private void systemButton(LinearLayout parent, String text, final String... actions) {
        button(buttons(parent), "settings", text, new View.OnClickListener() {
            @Override public void onClick(View v) { Launch.system(SettingsActivity.this, actions); }
        });
    }

    // ------------------------------------------------------------------ Display

    private void buildDisplay() {
        header("Display", "What your TV output is doing right now");
        LinearLayout c = card("Output");
        Display d = getWindowManager().getDefaultDisplay();
        Point p = new Point();
        d.getRealSize(p);
        float hz = d.getRefreshRate();
        row(c, "Resolution", p.x + " × " + p.y);
        row(c, "Density", getResources().getDisplayMetrics().densityDpi + " dpi");
        row(c, "Refresh rate", String.format(Locale.US, "%.2f Hz", hz));
        String mode = SysInfo.readLine("/sys/class/display/mode");
        if (mode != null) row(c, "Amlogic output mode", mode);
        StringBuilder modes = new StringBuilder();
        Set<String> seen = new HashSet<>();
        for (Display.Mode m : d.getSupportedModes()) {
            String s = m.getPhysicalWidth() + "×" + m.getPhysicalHeight() + "@" + Math.round(m.getRefreshRate());
            if (seen.add(s)) { if (modes.length() > 0) modes.append("   "); modes.append(s); }
        }
        if (modes.length() > 0) row(c, "Modes Android reports", modes.toString());
        if (hz < 59f) note(c, String.format(Locale.US, "Your output runs at %.0f Hz. A 60 Hz mode redraws the cursor 20%% more often, "
                + "so it moves in smaller, smoother steps. Choose 1080p 60Hz in Android Settings › Display.", hz), Ui.WARN);
        else note(c, "60 Hz output — the best setting for smooth cursor movement.", Ui.GOOD);
        systemButton(c, "Open Android display settings", Settings.ACTION_DISPLAY_SETTINGS, Settings.ACTION_SETTINGS);
    }

    // ------------------------------------------------------------------ Air mouse

    private void buildMouse() {
        header("Air Mouse", "Measure first, then tune. Speed and smoothness are separate problems.");

        LinearLayout lab = card("Cursor lab");
        note(lab, "Move the pointer continuously inside the box: left↔right for 5 seconds, then up↕down. "
                + "Every dot is one position report from your remote.", Ui.TEXT_DIM);
        final CursorTestView pad = new CursorTestView(this);
        lab.addView(pad, Ui.lp(Ui.MATCH, Ui.dp(240), 0, Ui.dp(12), 0, 0));
        final TextView rate = row(lab, "Report rate", "—");
        final TextView gaps = row(lab, "Interval  median / 95% / max", "—");
        final TextView drops = row(lab, "Mid-motion dropouts (> 40 ms)", "—");
        final TextView hv = row(lab, "Horizontal vs vertical", "—");
        final TextView dev = row(lab, "Pointer device", "—");
        final TextView verdict = note(lab, new CursorTestView.Stats().verdict(), Ui.ACCENT2);
        pad.setListener(new CursorTestView.Listener() {
            @Override public void onStats(CursorTestView.Stats s) {
                if (s.samples == 0) {
                    rate.setText("—"); gaps.setText("—"); drops.setText("—"); hv.setText("—");
                } else {
                    rate.setText(String.format(Locale.US, "%.0f Hz   (%d samples, %.0f px/s)", s.rateHz, s.samples, s.pxPerSec));
                    gaps.setText(String.format(Locale.US, "%.0f / %.0f / %.0f ms", s.medianMs, s.p95Ms, s.maxGapMs));
                    drops.setText(s.dropouts == 0 ? "none" : String.format(Locale.US, "%d  (longest %.0f ms)", s.dropouts, s.maxDropMs));
                    hv.setText(String.format(Locale.US, "95%%: %.0f ms vs %.0f ms   ·   dropouts: %d vs %d", s.hP95, s.vP95, s.hDrops, s.vDrops));
                }
                if (s.device.length() > 0) dev.setText(s.device);
                verdict.setText(s.verdict());
            }
        });
        button(buttons(lab), "restore", "Reset measurement", new View.OnClickListener() {
            @Override public void onClick(View v) { pad.reset(); }
        });

        LinearLayout speed = card("Pointer speed");
        final LevelBar bar = new LevelBar(this);
        final TextView val = Ui.text(this, "", 15, Ui.TEXT, Ui.medium);
        speed.addView(val);
        speed.addView(bar, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(12), 0, 0));
        final TextView status = note(speed, "Android's range is −7 (slowest) to +7 (fastest); 0 is the default. "
                + "Faster than about +4 makes precise clicks harder.", Ui.TEXT_DIM);
        final Runnable refresh = new Runnable() {
            @Override public void run() {
                int v = SysInfo.pointerSpeed(SettingsActivity.this);
                val.setText(String.format(Locale.US, "Current pointer speed: %+d", v));
                bar.set((v + 7) / 14f, Ui.ACCENT);
            }
        };
        refresh.run();
        LinearLayout br = buttons(speed);
        View.OnClickListener change = new View.OnClickListener() {
            @Override public void onClick(View v) {
                int cur = SysInfo.pointerSpeed(SettingsActivity.this);
                int target = "minus".equals(v.getTag()) ? cur - 1 : "plus".equals(v.getTag()) ? cur + 1 : 0;
                target = Math.max(-7, Math.min(7, target));
                if (SysInfo.setPointerSpeed(SettingsActivity.this, target)) {
                    status.setTextColor(Ui.GOOD);
                    status.setText(String.format(Locale.US, "Pointer speed set to %+d.", target));
                } else {
                    status.setTextColor(Ui.WARN);
                    status.setText(String.format(Locale.US, "Android only lets the system change this setting. On your computer run:\n"
                            + "bash namo.sh pointer %d      (or: bash namo.sh mouse  for the guided comparison)", target));
                }
                refresh.run();
            }
        };
        button(br, "minus", "Slower", change).setTag("minus");
        button(br, "plus", "Faster", change).setTag("plus");
        button(br, "restore", "Default (0)", change).setTag("zero");

        LinearLayout causes = card("Other things that affect the cursor");
        Display d = getWindowManager().getDefaultDisplay();
        float hz = d.getRefreshRate();
        check(causes, hz >= 59f, String.format(Locale.US, "Display output %.0f Hz", hz),
                hz >= 59f ? "Good — 60 Hz redraws the pointer every 16.7 ms." : "Below 60 Hz the pointer moves in bigger steps. Switch to a 60 Hz mode.");
        SysInfo.Net n = SysInfo.net(this);
        boolean band24 = n.wifi() && n.freqMhz > 0 && n.freqMhz < 3000;
        check(causes, !band24, n.wifi() ? "Wi-Fi on " + n.band() : "Network: " + n.type,
                band24 ? "2.4 GHz Wi-Fi shares the radio band with most air-mouse receivers. Use your router's 5 GHz network if the box sees it."
                        : "No 2.4 GHz Wi-Fi traffic competing with the receiver.");
        long[] m = SysInfo.memory(this);
        float free = m[0] > 0 ? (float) m[1] / m[0] : 1;
        check(causes, free >= 0.2f, String.format(Locale.US, "Free memory %.0f%%", free * 100),
                free >= 0.2f ? "Enough headroom." : "Low memory makes Android stall while it frees RAM. Close heavy background apps.");
        StringBuilder devs = new StringBuilder();
        for (int id : inputDeviceIds()) {
            InputDevice dv = InputDevice.getDevice(id);
            if (dv == null || dv.isVirtual()) continue;
            if ((dv.getSources() & InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE) {
                if (devs.length() > 0) devs.append('\n');
                devs.append("• ").append(dv.getName()).append(String.format(Locale.US, "   (USB %04x:%04x)", dv.getVendorId(), dv.getProductId()));
            }
        }
        row(causes, "Pointer devices", devs.length() > 0 ? devs.toString() : "None connected");
    }

    private int[] inputDeviceIds() {
        try {
            InputManager im = (InputManager) getSystemService(Context.INPUT_SERVICE);
            return im.getInputDeviceIds();
        } catch (Throwable t) {
            return InputDevice.getDeviceIds();
        }
    }

    private void check(LinearLayout parent, boolean ok, String title, String detail) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.TOP);
        r.addView(new IconView(this, ok ? "check" : "info", ok ? Ui.GOOD : Ui.WARN, Ui.dp(20)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(this, title, 15, Ui.TEXT, Ui.medium));
        TextView dt = Ui.text(this, detail, 13, Ui.TEXT_DIM, Ui.regular);
        col.addView(dt, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(4), 0, 0));
        r.addView(col, Ui.lp(0, Ui.WRAP, Ui.dp(12), 0, 0, 0));
        ((LinearLayout.LayoutParams) col.getLayoutParams()).weight = 1;
        parent.addView(r, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(8), 0, Ui.dp(8)));
    }

    // ------------------------------------------------------------------ Remote

    private static final String[][] KEYS = {
            {"Up", "KEYCODE_DPAD_UP"}, {"Down", "KEYCODE_DPAD_DOWN"}, {"Left", "KEYCODE_DPAD_LEFT"}, {"Right", "KEYCODE_DPAD_RIGHT"},
            {"OK", "KEYCODE_DPAD_CENTER|KEYCODE_ENTER|KEYCODE_NUMPAD_ENTER|KEYCODE_BUTTON_A"}, {"Back", "KEYCODE_BACK|KEYCODE_ESCAPE"},
            {"Menu", "KEYCODE_MENU"}, {"Vol +", "KEYCODE_VOLUME_UP"}, {"Vol −", "KEYCODE_VOLUME_DOWN"}, {"Mute", "KEYCODE_VOLUME_MUTE|KEYCODE_MUTE"},
            {"Play/Pause", "KEYCODE_MEDIA_PLAY_PAUSE|KEYCODE_MEDIA_PLAY|KEYCODE_MEDIA_PAUSE"},
    };

    private void buildRemote() {
        header("Remote & Keys", "Press buttons on your remote, air mouse or keyboard — each one lights up when Android receives it.");
        LinearLayout c = card("Buttons received");
        keyChips.clear();
        LinearLayout line = null;
        for (int i = 0; i < KEYS.length; i++) {
            if (i % 6 == 0) { line = new LinearLayout(this); c.addView(line, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(6), 0, Ui.dp(6))); }
            TextView chip = Ui.text(this, KEYS[i][0], 14, Ui.TEXT, Ui.medium);
            chip.setPadding(Ui.dp(14), Ui.dp(8), Ui.dp(14), Ui.dp(8));
            line.addView(chip, Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, Ui.dp(10), 0));
            keyChips.put(KEYS[i][0], chip);
            paintChip(chip, seenKeys.contains(KEYS[i][0]));
        }
        note(c, "Home is reserved by Android and never reaches apps — press it to check: you should land on the NAMO TV home screen. "
                + "Back is caught once here so you can test it; press Back again to leave. "
                + "Volume keys may be handled by the system before apps see them.", Ui.TEXT_DIM);
        // While this card has focus every button is captured (only logged), so arrows don't move away.
        GlassCard capture = new GlassCard(this, true);
        capture.setTag("capture");
        capture.addView(Ui.text(this, "Key test area", 17, Ui.TEXT, Ui.medium));
        capture.addView(Ui.text(this, "Select this card, then press any button. Arrows and OK are captured here; "
                + "press Back twice to return to the menu.", 13, Ui.TEXT_DIM, Ui.regular), Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(6), 0, Ui.dp(12)));
        keyLogView = Ui.text(this, keyLog.isEmpty() ? "Waiting for a key…" : TextUtils.join("\n", keyLog), 14, Ui.TEXT, Ui.regular);
        keyLogView.setTypeface(android.graphics.Typeface.MONOSPACE);
        keyLogView.setLineSpacing(Ui.dp(4), 1f);
        capture.addView(keyLogView);
        content.addView(capture, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(16), 0, 0));
        button(buttons(content), "restore", "Clear results", new View.OnClickListener() {
            @Override public void onClick(View v) {
                seenKeys.clear();
                keyLog.clear();
                rebuild();
            }
        });
    }

    private static boolean passThrough(int code) {
        return code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_HOME || code == KeyEvent.KEYCODE_VOLUME_UP
                || code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_VOLUME_MUTE || code == KeyEvent.KEYCODE_POWER;
    }

    private void paintChip(TextView chip, boolean on) {
        chip.setBackground(Ui.glass(100, on ? 0x4034D399 : Ui.GLASS, on ? Ui.GOOD : Ui.GLASS_STROKE));
        chip.setTextColor(on ? Ui.TEXT : Ui.TEXT_DIM);
    }

    private void logKey(KeyEvent e) {
        String name = KeyEvent.keyCodeToString(e.getKeyCode());
        for (String[] k : KEYS) {
            for (String code : k[1].split("\\|")) {
                if (code.equals(name)) {
                    seenKeys.add(k[0]);
                    TextView chip = keyChips.get(k[0]);
                    if (chip != null) paintChip(chip, true);
                }
            }
        }
        InputDevice d = e.getDevice();
        String line = String.format(Locale.US, "%-26s %s", name.replace("KEYCODE_", ""), d == null ? "" : d.getName());
        keyLog.addFirst(line);
        while (keyLog.size() > 8) keyLog.removeLast();
        if (keyLogView != null) keyLogView.setText(TextUtils.join("\n", keyLog));
    }

    // ------------------------------------------------------------------ Wallpaper

    private void buildWallpaper() {
        header("Wallpaper", "The live Liquid 3D background, original NAMO light-field wallpapers, or your own photos");
        String cur = sp.getString("wallpaper", "live");
        int tw = Ui.dp(192), th = Ui.dp(108);
        LinearLayout lv = card("Live");
        LinearLayout lvLine = new LinearLayout(this);
        lvLine.setClipChildren(false);
        lvLine.setGravity(Gravity.CENTER_VERTICAL);
        lv.addView(lvLine, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(8), 0, Ui.dp(8)));
        lvLine.addView(thumb(Wallpapers.renderBuiltin("ocean", tw, th), "Liquid 3D · live", "live", "live".equals(cur)));
        TextView lvNote = Ui.text(this, "A glossy 3D water surface that flows slowly and changes colour every 5 seconds "
                + "(Aurora, Ocean, Nebula, Ember, Emerald, Royal). Drawn at low resolution on the GPU, 30 frames per second, "
                + "and it freezes while the air-mouse pointer moves so the cursor stays smooth.", 13, Ui.TEXT_DIM, Ui.regular);
        lvNote.setLineSpacing(Ui.dp(3), 1f);
        lvLine.addView(lvNote, Ui.lp(0, Ui.WRAP, Ui.dp(24), 0, 0, 0));
        ((LinearLayout.LayoutParams) lvNote.getLayoutParams()).weight = 1;
        LinearLayout c = card("Still");
        LinearLayout line = null;
        for (int i = 0; i < Wallpapers.IDS.length; i++) {
            if (i % 3 == 0) { line = new LinearLayout(this); line.setClipChildren(false); c.addView(line, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(8), 0, Ui.dp(8))); }
            String pref = "builtin:" + Wallpapers.IDS[i];
            line.addView(thumb(Wallpapers.renderBuiltin(Wallpapers.IDS[i], tw, th), Wallpapers.NAMES[i], pref, pref.equals(cur)),
                    Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, Ui.dp(20), 0));
        }
        LinearLayout own = card("Your images");
        List<String> files = Wallpapers.customFiles(this);
        File dir = Wallpapers.dir(this);
        if (files.isEmpty()) {
            note(own, "No images yet. Add one from your computer:\nbash namo.sh wallpaper ~/Pictures/your-photo.jpg"
                    + (dir != null ? "\n(images live in " + dir.getPath() + ")" : ""), Ui.TEXT_DIM);
        } else {
            line = null;
            for (int i = 0; i < files.size() && i < 12; i++) {
                if (i % 3 == 0) { line = new LinearLayout(this); line.setClipChildren(false); own.addView(line, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(8), 0, Ui.dp(8))); }
                String f = files.get(i);
                Bitmap b = null;
                try { b = dir == null ? null : Wallpapers.decodeFile(new File(dir, f), tw); } catch (Throwable ignored) { }
                if (b == null) continue;
                b = Wallpapers.cropTo(b, 16, 9);
                String pref = "file:" + f;
                line.addView(thumb(b, f, pref, pref.equals(cur)), Ui.lp(Ui.WRAP, Ui.WRAP, 0, 0, Ui.dp(20), 0));
            }
        }
    }

    private View thumb(final Bitmap bmp, String name, final String pref, final boolean selected) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setClipChildren(false);
        final WallThumb t = new WallThumb(this, bmp, selected);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                sp.edit().putString("wallpaper", pref).apply();
                applyWallpaper();
                rebuild();
                View again = findThumb(pref);
                if (again != null) again.requestFocus();
            }
        });
        t.setTag(pref);
        cell.addView(t);
        TextView l = Ui.text(this, name, 13, selected ? Ui.TEXT : Ui.TEXT_MUTED, Ui.medium);
        l.setSingleLine(true);
        l.setEllipsize(TextUtils.TruncateAt.END);
        cell.addView(l, Ui.lp(Ui.dp(192), Ui.WRAP, 0, Ui.dp(8), 0, 0));
        return cell;
    }

    private View findThumb(String pref) { return content.findViewWithTag(pref); }

    static final class WallThumb extends View {
        private final Bitmap bmp;
        private final boolean selected;
        private final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect dst = new Rect();
        private final RectF rf = new RectF();

        WallThumb(Context c, Bitmap b, boolean selected) {
            super(c);
            bmp = b;
            this.selected = selected;
            setFocusable(true);
            setClickable(true);
            Ui.noDefaultHighlight(this);
            Widgets.roundOutline(this, Ui.dp(12));
            setClipToOutline(true);
            ring.setStyle(Paint.Style.STROKE);
        }

        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(Ui.dp(192), Ui.dp(108)); }

        @Override protected void onDraw(Canvas c) {
            dst.set(0, 0, getWidth(), getHeight());
            c.drawBitmap(bmp, null, dst, p);
            boolean on = isFocused() || isHovered();
            float sw = on ? Ui.dp(3) : selected ? Ui.dp(2.5f) : Math.max(1, Ui.dp(1));
            ring.setStrokeWidth(sw);
            ring.setColor(on ? 0xFFFFFFFF : selected ? Ui.ACCENT2 : 0x33FFFFFF);
            rf.set(sw / 2, sw / 2, getWidth() - sw / 2, getHeight() - sw / 2);
            c.drawRoundRect(rf, Ui.dp(12), Ui.dp(12), ring);
            if (selected) {
                float r = Ui.dp(13), cx = getWidth() - Ui.dp(20), cy = Ui.dp(20);
                ring.setStyle(Paint.Style.FILL);
                ring.setColor(Ui.ACCENT2);
                c.drawCircle(cx, cy, r, ring);
                ring.setStyle(Paint.Style.STROKE);
                Icons.draw(c, "check", Ui.INK, cx - r * 0.75f, cy - r * 0.75f, r * 1.5f);
            }
        }

        @Override protected void drawableStateChanged() { super.drawableStateChanged(); invalidate(); }

        @Override protected void onFocusChanged(boolean g, int d, Rect prev) {
            super.onFocusChanged(g, d, prev);
            Widgets.lift(this, g, 1.07f, Ui.dp(10));
        }

        @Override public void onHoverChanged(boolean h) {
            super.onHoverChanged(h);
            if (!isFocused()) Widgets.lift(this, h, 1.04f, Ui.dp(5));
        }
    }

    // ------------------------------------------------------------------ Home screen

    private void buildHome() {
        header("Home Screen", "Home shows the featured section and exactly two rows of apps.");
        LinearLayout rows = card("Your two rows");
        row(rows, "Row 1 · My Apps", "your favorites in your order (topped up with recent apps)");
        row(rows, "Row 2 · All Apps", "every other app, grouped by category, then A–Z");
        note(rows, "Pin an app: select it, press Menu (or hold OK) › Add to Favorites. Move to front of Favorites changes the order. "
                + "Movies and series have their own tabs at the top of the screen.", Ui.TEXT_DIM);

        LinearLayout look = card("Look & feel");
        LinearLayout sizes = buttons(look);
        String[] names = {"Compact cards", "Standard cards", "Large cards"};
        int cur = sp.getInt("card_size", 1);
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            Pill p = button(sizes, i == cur ? "check" : "apps", names[i], new View.OnClickListener() {
                @Override public void onClick(View v) {
                    sp.edit().putInt("card_size", idx).apply();
                    // (the card size applies to the two app rows)
                    repo.bump();
                    rebuildKeepingFocus("size:" + idx);
                }
            });
            p.setSelectedItem(i == cur);
            p.setTag("size:" + i);
        }
        LinearLayout toggles = buttons(look);
        final boolean rotate = sp.getBoolean("hero_rotate", true);
        Pill rp = button(toggles, rotate ? "check" : "minus", "Rotate featured apps: " + (rotate ? "on" : "off"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                sp.edit().putBoolean("hero_rotate", !rotate).apply();
                repo.bump();
                rebuildKeepingFocus("rotate");
            }
        });
        rp.setTag("rotate");
        final boolean h24 = sp.getBoolean("clock24", android.text.format.DateFormat.is24HourFormat(this));
        Pill cp = button(toggles, "clock", h24 ? "24-hour clock" : "12-hour clock", new View.OnClickListener() {
            @Override public void onClick(View v) {
                sp.edit().putBoolean("clock24", !h24).apply();
                rebuildKeepingFocus("clock");
            }
        });
        cp.setTag("clock");

        LinearLayout cats = card("Your categories");
        note(cats, "Categories decide the order of the All Apps row: your own categories come first (for example “Kids” or “Sports”). "
                + "Move apps with Menu › Move to category.", Ui.TEXT_DIM);
        LinearLayout cr = buttons(cats);
        button(cr, "plus", "New category", new View.OnClickListener() {
            @Override public void onClick(View v) {
                Dialogs.prompt(SettingsActivity.this, "New category", "Name, e.g. Kids", new Dialogs.TextResult() {
                    @Override public void onText(String s) {
                        if (!repo.addCustomCategory(s)) Toast.makeText(SettingsActivity.this, "Use a new name of 1–28 characters", Toast.LENGTH_SHORT).show();
                        rebuild();
                    }
                });
            }
        });
        for (final String id : repo.customCategories()) {
            LinearLayout r = buttons(cats);
            r.addView(Ui.text(this, AppRepo.title(id), 16, Ui.TEXT, Ui.medium), Ui.lp(Ui.dp(220), Ui.WRAP));
            button(r, "trash", "Delete", new View.OnClickListener() {
                @Override public void onClick(View v) { repo.removeCustomCategory(id); rebuild(); }
            });
        }
    }

    private void rebuildKeepingFocus(String tag) {
        rebuild();
        View v = content.findViewWithTag(tag);
        if (v == null) v = content.findViewWithTag("row:" + tag);
        if (v != null) v.requestFocus();
    }

    // ------------------------------------------------------------------ Movies & Series

    private void buildMedia() {
        header("Movies & Series", "Netflix and Apple TV+ lists with ratings. NAMO shows what's on — the Netflix and Apple TV apps play it.");

        // ---- TMDB key: unlocks the full Netflix / Apple TV+ catalogues for the chosen country
        final boolean has = MediaRepo.hasKey(this);
        String k = MediaRepo.key(this);
        LinearLayout key = card("TMDB key (free)");
        check(key, has, has ? "Key saved  ·  ••••" + k.substring(Math.max(0, k.length() - 4)) : "No key yet",
                has ? "Popular and top-rated Netflix and Apple TV+ movies and series are listed for your country, with ratings, stories and trailers."
                        : "Without a key you still get the official Netflix Top 10 (series with TVmaze ratings) and free YouTube movies.");
        if (!has) {
            note(key, "1  On a phone or computer, create a free account at themoviedb.org\n"
                    + "2  Open Settings › API and request a free developer key (personal use)\n"
                    + "3  Copy the “API Key” (short) or “API Read Access Token” (long) and enter it here —\n"
                    + "    easier from your computer:  bash namo.sh tmdb YOUR_KEY", Ui.TEXT_DIM);
        }
        LinearLayout kr = buttons(key);
        Pill enter = button(kr, "keyboard", has ? "Change key" : "Enter key", new View.OnClickListener() {
            @Override public void onClick(View v) {
                Dialogs.prompt(SettingsActivity.this, "TMDB API key", "API Key or Read Access Token", new Dialogs.TextResult() {
                    @Override public void onText(String s) { saveKey(s == null ? "" : s.trim()); }
                });
            }
        });
        enter.setTag("tmdb_enter");
        if (has) {
            button(kr, "check", "Test key", new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Toast.makeText(SettingsActivity.this, "Checking with TMDB…", Toast.LENGTH_SHORT).show();
                    MediaRepo.testKey(MediaRepo.key(SettingsActivity.this), new MediaRepo.Callback<String>() {
                        @Override public void done(String err, String e2) {
                            if (isDestroyed()) return;
                            Toast.makeText(SettingsActivity.this, err == null ? "The key works ✓" : "Key problem: " + err, Toast.LENGTH_LONG).show();
                        }
                    });
                }
            });
            button(kr, "trash", "Remove key", new View.OnClickListener() {
                @Override public void onClick(View v) {
                    MediaRepo.setKey(SettingsActivity.this, "");
                    rebuildKeepingFocus("tmdb_enter");
                }
            });
        }

        // ---- country and language
        LinearLayout reg = card("Your country");
        note(reg, "Netflix and Apple TV+ offer different titles in each country. Availability data: JustWatch, via TMDB.", Ui.TEXT_DIM);
        final String region = MediaRepo.region(this);
        LinearLayout rr = null;
        for (int i = 0; i < MediaRepo.REGIONS.length; i++) {
            final String[] r = MediaRepo.REGIONS[i];
            if (i % 4 == 0) rr = buttons(reg); // four per line so the pills fit any TV density
            Pill p = button(rr, region.equals(r[0]) ? "check" : null, r[1], new View.OnClickListener() {
                @Override public void onClick(View v) {
                    sp.edit().putString("tmdb_region", r[0]).apply();
                    MediaRepo.clearRows();
                    rebuildKeepingFocus("region:" + r[0]);
                }
            });
            p.setTag("region:" + r[0]);
            p.setSelectedItem(region.equals(r[0]));
        }
        LinearLayout lang = card("Language of titles and stories");
        final String l = MediaRepo.language(this);
        LinearLayout lr = buttons(lang);
        String[][] langs = {{"en-US", "English"}, {"ar", "العربية"}, {"fr-FR", "Français"}, {"de-DE", "Deutsch"}};
        for (final String[] x : langs) {
            Pill p = button(lr, l.equals(x[0]) ? "check" : null, x[1], new View.OnClickListener() {
                @Override public void onClick(View v) {
                    sp.edit().putString("tmdb_lang", x[0]).apply();
                    MediaRepo.clearRows();
                    rebuildKeepingFocus("lang:" + x[0]);
                }
            });
            p.setTag("lang:" + x[0]);
            p.setSelectedItem(l.equals(x[0]));
        }
        note(lang, "Needs the TMDB key. Titles without a translation stay in English.", Ui.TEXT_MUTED);

        // ---- apps that play the titles
        LinearLayout apps = card("Apps that play them");
        boolean nf = DetailsActivity.installed(this, DetailsActivity.NETFLIX_TV) || DetailsActivity.installed(this, DetailsActivity.NETFLIX_PHONE);
        boolean atv = DetailsActivity.installed(this, DetailsActivity.APPLE_TV);
        check(apps, nf, nf ? "Netflix app installed" : "Netflix app not installed",
                nf ? "“Open in Netflix” jumps to the title when its Netflix ID is known (from Wikidata), otherwise opens Netflix."
                        : "Install Netflix from Google Play on this box to play Netflix titles (a Netflix subscription is needed).");
        check(apps, atv, atv ? "Apple TV app installed" : "Apple TV app not installed",
                atv ? "“Open in Apple TV” opens the Apple TV app; search for the title there."
                        : "Install Apple TV from Google Play to play Apple TV+ titles (an Apple TV+ subscription is needed).");

        // ---- sources and credits
        LinearLayout src = card("Where the lists come from");
        check(src, true, "Netflix Top 10 (official, weekly)",
                "Netflix's own global Top 10 for films and series, updated every Tuesday. No key needed.");
        check(src, has, "TMDB — ratings, posters, stories, trailers",
                "This product uses the TMDB API but is not endorsed or certified by TMDB. Streaming availability by JustWatch.");
        check(src, true, "TVmaze — series ratings without a key", "Posters, ratings and summaries for Top 10 series (CC BY-SA).");
        check(src, true, "Wikidata — Netflix / Apple TV IDs", "Used to open a title directly in the Netflix app.");
        check(src, true, "YouTube · official channels",
                "Free full movies uploaded by FilmRise Movies and Popcornflix themselves. They open in the YouTube app (or SmartTube).");
        note(src, "Ratings are TMDB / TVmaze community scores out of 10, not Netflix or Apple ratings. "
                + "NAMO stores no account data and plays nothing itself.", Ui.TEXT_MUTED);

        final boolean fam = sp.getBoolean("family_filter", true);
        LinearLayout ff = card("Family filter");
        note(ff, "Hides titles TMDB marks as adult, plus YouTube uploads with adult or very violent themes.", Ui.TEXT_DIM);
        LinearLayout fr = buttons(ff);
        Pill fp = button(fr, fam ? "check" : "minus", fam ? "Family filter: on" : "Family filter: off", new View.OnClickListener() {
            @Override public void onClick(View v) {
                sp.edit().putBoolean("family_filter", !fam).apply();
                MediaRepo.clearRows();
                rebuildKeepingFocus("family");
            }
        });
        fp.setTag("family");
        fp.setSelectedItem(fam);
        LinearLayout cache = card("Storage");
        note(cache, "Lists refresh every 6 hours (Top 10 every 12 h) and stay available offline; posters are cached (up to 80 MB).", Ui.TEXT_DIM);
        button(buttons(cache), "trash", "Clear movie cache", new View.OnClickListener() {
            @Override public void onClick(View v) {
                MediaRepo.clearCaches(SettingsActivity.this);
                Toast.makeText(SettingsActivity.this, "Lists and posters will be downloaded again", Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** Saves a TMDB key only after TMDB accepts it, so a typo never empties the Movies tab. */
    private void saveKey(final String k) {
        if (k.length() < 20) {
            Toast.makeText(this, "That doesn't look like a TMDB key (32 characters, or a long token)", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "Checking the key with TMDB…", Toast.LENGTH_SHORT).show();
        MediaRepo.testKey(k, new MediaRepo.Callback<String>() {
            @Override public void done(String err, String e2) {
                if (isDestroyed()) return;
                if (err != null) {
                    Toast.makeText(SettingsActivity.this, "Not saved — " + err, Toast.LENGTH_LONG).show();
                    return;
                }
                MediaRepo.setKey(SettingsActivity.this, k);
                Toast.makeText(SettingsActivity.this, "Key saved ✓ — the Movies and Series tabs now show the full lists", Toast.LENGTH_LONG).show();
                rebuildKeepingFocus("tmdb_enter");
            }
        });
    }

    // ------------------------------------------------------------------ Applications

    private void buildApps() {
        header("Applications", "Pin, categorize, hide or uninstall. Select an app for options.");
        final LinearLayout list = card(null);
        final TextView loading = note(list, "Loading apps…", Ui.TEXT_DIM);
        final int token = showGen;
        new Thread(new Runnable() {
            @Override public void run() {
                final List<AppEntry> apps = repo.load();
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (token != showGen || isDestroyed()) return;
                        Set<String> hidden = repo.hidden();
                        List<String> favs = repo.favorites();
                        loading.setText(apps.size() + " apps  ·  " + hidden.size() + " hidden");
                        for (final AppEntry a : apps) {
                            String sub = AppRepo.title(repo.category(a)) + (favs.contains(a.pkg) ? "  ·  ★ favorite" : "")
                                    + (hidden.contains(a.pkg) ? "  ·  hidden" : "") + (a.system ? "  ·  system" : "");
                            View r = appRow(a, sub);
                            r.setOnClickListener(new View.OnClickListener() {
                                @Override public void onClick(View v) {
                                    Dialogs.appOptions(SettingsActivity.this, repo, a, new Runnable() {
                                        @Override public void run() { rebuild(); }
                                    });
                                }
                            });
                            list.addView(r, Ui.lp(Ui.MATCH, Ui.WRAP, 0, 0, 0, Ui.dp(6)));
                        }
                    }
                });
            }
        }, "namo-settings-apps").start();
    }

    /** Focusable list row: app icon, name and details; turns white with dark text when focused or hovered. */
    static final class AppRow extends LinearLayout {
        private final android.graphics.drawable.GradientDrawable bg = Ui.glass(14, 0x00000000, 0);
        private final TextView title, detail;

        AppRow(Context c, AppEntry a, String sub) {
            super(c);
            setFocusable(true);
            setClickable(true);
            Ui.noDefaultHighlight(this);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(Ui.dp(12), Ui.dp(8), Ui.dp(12), Ui.dp(8));
            setBackground(bg);
            ImageView iv = new ImageView(c);
            iv.setImageDrawable(a.icon);
            addView(iv, Ui.lp(Ui.dp(36), Ui.dp(36)));
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(VERTICAL);
            title = Ui.text(c, a.label, 16, Ui.TEXT, Ui.medium);
            detail = Ui.text(c, sub, 12, Ui.TEXT_MUTED, Ui.regular);
            col.addView(title);
            col.addView(detail, Ui.lp(Ui.WRAP, Ui.WRAP, 0, Ui.dp(4), 0, 0));
            addView(col, Ui.lp(0, Ui.WRAP, Ui.dp(14), 0, 0, 0));
            ((LayoutParams) col.getLayoutParams()).weight = 1;
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            if (title == null) return; // called once from the super constructor
            boolean on = isFocused() || isHovered();
            bg.setColor(on ? 0xFFFFFFFF : 0x00000000);
            title.setTextColor(on ? Ui.INK : Ui.TEXT);
            detail.setTextColor(on ? 0xFF475569 : Ui.TEXT_MUTED);
        }
    }

    private View appRow(AppEntry a, String sub) { return new AppRow(this, a, sub); }

    // ------------------------------------------------------------------ Network

    private void buildNetwork() {
        header("Network", null);
        LinearLayout c = card("Connection");
        SysInfo.Net n = SysInfo.net(this);
        row(c, "Status", n.connected ? "Connected" : "Offline");
        row(c, "Type", n.type);
        row(c, "IP address", n.ip);
        if (n.wifi()) {
            row(c, "Wi-Fi band", n.band().length() > 0 ? n.band() + "  (" + n.freqMhz + " MHz)" : "—");
            row(c, "Link speed", n.linkMbps > 0 ? n.linkMbps + " Mbps" : "—");
            row(c, "Signal", n.rssi != 0 ? n.rssi + " dBm  (" + (n.rssi > -60 ? "strong" : n.rssi > -70 ? "good" : "weak") + ")" : "—");
            if (n.freqMhz > 0 && n.freqMhz < 3000) {
                note(c, "This box is on 2.4 GHz Wi-Fi — the same band most air-mouse receivers use. Heavy streaming can crowd the "
                        + "receiver and make the cursor stutter. If your router offers a 5 GHz network, connect to that.", Ui.WARN);
            }
        }
        systemButton(c, "Open network settings", Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_SETTINGS);
    }

    // ------------------------------------------------------------------ Storage

    private void buildStorage() {
        header("Storage", null);
        storageCard("Internal storage", Environment.getDataDirectory());
        File[] vols = new File("/storage").listFiles();
        if (vols != null) for (File v : vols) {
            String nm = v.getName();
            if (nm.equals("emulated") || nm.equals("self") || !v.isDirectory()) continue;
            long[] s = SysInfo.storage(v);
            if (s[0] > 0) storageCard("External drive  " + nm, v);
        }
        LinearLayout c = card(null);
        systemButton(c, "Open storage settings", Settings.ACTION_INTERNAL_STORAGE_SETTINGS, Settings.ACTION_SETTINGS);
    }

    private void storageCard(String title, File path) {
        LinearLayout c = card(title);
        long[] s = SysInfo.storage(path);
        row(c, "Free", SysInfo.size(s[1]));
        row(c, "Total", SysInfo.size(s[0]));
        LevelBar bar = new LevelBar(this);
        float used = s[0] > 0 ? 1f - (float) s[1] / s[0] : 0;
        bar.set(used, used > 0.9f ? Ui.BAD : Ui.ACCENT2);
        c.addView(bar, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(10), 0, 0));
    }

    // ------------------------------------------------------------------ Performance

    private void buildPerformance() {
        header("Performance", "Live view — refreshes every 1.5 seconds while this page is open");
        LinearLayout c = card("System");
        final TextView mem = row(c, "Memory in use", "");
        final LevelBar memBar = new LevelBar(this);
        c.addView(memBar, Ui.lp(Ui.MATCH, Ui.WRAP, 0, Ui.dp(4), 0, Ui.dp(8)));
        final TextView avail = row(c, "Available", "");
        final TextView namo = row(c, "NAMO TV itself", "");
        final TextView cpu = row(c, "CPU clock per core", "");
        final TextView temp = row(c, "SoC temperature", "");
        final TextView up = row(c, "Uptime", "");
        Runnable tick = new Runnable() {
            @Override public void run() {
                long[] m = SysInfo.memory(SettingsActivity.this);
                float used = m[0] > 0 ? 1f - (float) m[1] / m[0] : 0;
                mem.setText(String.format(Locale.US, "%s of %s  (%.0f%%)", SysInfo.size(m[0] - m[1]), SysInfo.size(m[0]), used * 100));
                memBar.set(used, used > 0.85f ? Ui.WARN : Ui.ACCENT);
                avail.setText(SysInfo.size(m[1]) + (m[3] == 1 ? "  — Android reports LOW MEMORY" : ""));
                long pss = SysInfo.ownPssKb(SettingsActivity.this);
                namo.setText(pss > 0 ? String.format(Locale.US, "%.0f MB", pss / 1024f) : "—");
                cpu.setText(Runtime.getRuntime().availableProcessors() + " cores   " + SysInfo.cpuFreqs());
                float t = SysInfo.cpuTemp();
                temp.setText(Float.isNaN(t) ? "not exposed by this firmware" : String.format(Locale.US, "%.0f °C", t));
                up.setText(SysInfo.uptime());
            }
        };
        tick.run();
        live.add(tick);

        LinearLayout a = card("Animation speed");
        float w = SysInfo.globalFloat(this, "window_animation_scale", 1f);
        float tr = SysInfo.globalFloat(this, "transition_animation_scale", 1f);
        float an = SysInfo.globalFloat(this, "animator_duration_scale", 1f);
        row(a, "Window / transition / animator", String.format(Locale.US, "%.1f× / %.1f× / %.1f×", w, tr, an));
        note(a, "0.5× halves every system animation, so menus and app switches feel twice as quick while keeping motion cues. "
                + "Off removes them completely.", Ui.TEXT_DIM);
        LinearLayout br = buttons(a);
        final TextView status = note(a, SysInfo.canWriteSecure(this) ? "" :
                "NAMO needs a one-time permission for this. The computer tool grants it during install (bash namo.sh install).", Ui.TEXT_MUTED);
        float[] values = {1f, 0.5f, 0f};
        String[] labels = {"1× (Android default)", "0.5× (recommended)", "Off"};
        for (int i = 0; i < 3; i++) {
            final float v = values[i];
            Pill p = button(br, Math.abs(w - v) < 0.01f ? "check" : "speed", labels[i], new View.OnClickListener() {
                @Override public void onClick(View view) {
                    if (SysInfo.setAnimationScale(SettingsActivity.this, v)) {
                        rebuild();
                    } else {
                        status.setTextColor(Ui.WARN);
                        status.setText(String.format(Locale.US, "Not permitted yet. On your computer run:  bash namo.sh animations %s", v == 0.5f ? "0.5" : v == 0f ? "0" : "1"));
                    }
                }
            });
            p.setSelectedItem(Math.abs(w - v) < 0.01f);
        }
    }

    // ------------------------------------------------------------------ Restore

    private void buildRestore() {
        header("Restore Launcher", "Go back to the original Android TV home screen at any time. Nothing was removed.");
        LinearLayout c = card("Other home screens on this box");
        File f = new File(getExternalFilesDir(null), "original_home.txt");
        String original = f.exists() ? SysInfo.readLine(f.getPath()) : null;
        if (original != null) row(c, "Original (recorded at install)", original);
        List<ResolveInfo> homes = getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0);
        int count = 0;
        for (final ResolveInfo ri : homes) {
            if (ri.activityInfo == null || ri.activityInfo.packageName.equals(getPackageName())) continue;
            final ComponentName cn = new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name);
            String label = String.valueOf(ri.loadLabel(getPackageManager()));
            boolean isOriginal = original != null && original.contains(ri.activityInfo.packageName);
            button(buttons(c), isOriginal ? "star_fill" : "home", "Open " + label + (isOriginal ? "  (original)" : ""), new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try {
                        startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setComponent(cn)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    } catch (Exception e) {
                        Toast.makeText(SettingsActivity.this, "Couldn't open " + cn.flattenToShortString(), Toast.LENGTH_SHORT).show();
                    }
                }
            });
            count++;
        }
        if (count == 0) note(c, "No other home app was found.", Ui.WARN);

        LinearLayout d = card("Stop using NAMO TV as the default home");
        note(d, "This clears NAMO TV's “always” choice. The next time you press Home, Android asks which home app to use — "
                + "pick the original and choose “Always”. NAMO TV stays installed so you can switch back later.", Ui.TEXT_DIM);
        button(buttons(d), "restore", "Stop using NAMO TV as default", new View.OnClickListener() {
            @Override public void onClick(View v) {
                getPackageManager().clearPackagePreferredActivities(getPackageName());
                Toast.makeText(SettingsActivity.this, "NAMO TV is no longer the default home", Toast.LENGTH_LONG).show();
                try {
                    startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception ignored) { }
                finish();
            }
        });
        note(d, "Full rollback from your computer (home app, pointer speed and animations exactly as they were):\nbash namo.sh rollback", Ui.ACCENT2);
    }

    // ------------------------------------------------------------------ About

    private void buildAbout() {
        header("About NAMO TV", "Next Generation");
        LinearLayout c = card(null);
        String version = "?";
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            version = pi.versionName + " (" + pi.versionCode + ")";
        } catch (Exception ignored) { }
        row(c, "NAMO TV", "Version " + version);
        row(c, "Package", getPackageName());
        row(c, "Device", Build.MANUFACTURER + " " + Build.MODEL);
        row(c, "Board / hardware", Build.BOARD + " / " + Build.HARDWARE);
        row(c, "Android", Build.VERSION.RELEASE + "  (API " + Build.VERSION.SDK_INT + ")");
        row(c, "Build", Build.DISPLAY);
        row(c, "CPU ABIs", TextUtils.join(", ", Build.SUPPORTED_ABIS));
        row(c, "Kernel", String.valueOf(System.getProperty("os.version")));
        note(c, "Original NAMO TV design: interface, icons, wallpapers and logo are drawn in code — no third-party UI assets. "
                + "Lightweight by design: no live blur, no background services, no continuous animation.", Ui.TEXT_DIM);
    }

}
