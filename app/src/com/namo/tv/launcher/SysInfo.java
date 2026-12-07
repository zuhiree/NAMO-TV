package com.namo.tv.launcher;

import android.Manifest;
import android.app.ActivityManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Debug;
import android.os.Process;
import android.os.StatFs;
import android.provider.Settings;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.net.Inet4Address;
import java.util.Locale;

/** Read-only device facts, plus the two settings NAMO may change when ADB has granted permission. */
final class SysInfo {
    private SysInfo() {}

    static long[] memory(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return new long[]{mi.totalMem, mi.availMem, mi.threshold, mi.lowMemory ? 1 : 0};
    }

    static long[] storage(File f) {
        try {
            StatFs s = new StatFs(f.getPath());
            return new long[]{s.getTotalBytes(), s.getAvailableBytes()};
        } catch (Throwable t) {
            return new long[]{0, 0};
        }
    }

    static String size(long b) {
        if (b <= 0) return "0 GB";
        double gb = b / 1073741824.0;
        if (gb >= 1) return String.format(Locale.US, gb >= 10 ? "%.0f GB" : "%.1f GB", gb);
        return String.format(Locale.US, "%.0f MB", b / 1048576.0);
    }

    static final class Net {
        boolean connected;
        String type = "Offline";
        String ip = "—";
        int freqMhz, linkMbps, rssi;

        String band() {
            if (freqMhz <= 0) return "";
            return freqMhz < 3000 ? "2.4 GHz" : freqMhz < 5900 ? "5 GHz" : "6 GHz";
        }

        boolean wifi() { return "Wi-Fi".equals(type); }

        String shortLabel() {
            if (!connected) return "Offline";
            return wifi() && freqMhz > 0 ? "Wi-Fi " + band() : type;
        }
    }

    static Net net(Context c) {
        Net n = new Net();
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network active = cm.getActiveNetwork();
            if (active == null) return n;
            NetworkCapabilities caps = cm.getNetworkCapabilities(active);
            n.connected = true;
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) n.type = "Ethernet";
            else if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) n.type = "Wi-Fi";
            else n.type = "Connected";
            LinkProperties lp = cm.getLinkProperties(active);
            if (lp != null) for (LinkAddress la : lp.getLinkAddresses()) {
                if (la.getAddress() instanceof Inet4Address) { n.ip = la.getAddress().getHostAddress(); break; }
            }
            if (n.wifi()) {
                WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                WifiInfo wi = wm == null ? null : wm.getConnectionInfo();
                if (wi != null) {
                    n.freqMhz = wi.getFrequency();
                    n.linkMbps = wi.getLinkSpeed();
                    n.rssi = wi.getRssi();
                }
            }
        } catch (Throwable ignored) { }
        return n;
    }

    static String readLine(String path) {
        BufferedReader r = null;
        try {
            r = new BufferedReader(new FileReader(path));
            String s = r.readLine();
            return s == null ? null : s.trim();
        } catch (Throwable t) {
            return null;
        } finally {
            if (r != null) try { r.close(); } catch (Exception ignored) { }
        }
    }

    /** CPU temperature in °C from the first thermal zone that looks like the SoC, or NaN. */
    static float cpuTemp() {
        float fallback = Float.NaN;
        for (int i = 0; i < 8; i++) {
            String v = readLine("/sys/class/thermal/thermal_zone" + i + "/temp");
            if (v == null) continue;
            try {
                float t = Float.parseFloat(v);
                if (t > 1000) t /= 1000f;
                if (t <= 0 || t > 130) continue;
                String type = readLine("/sys/class/thermal/thermal_zone" + i + "/type");
                if (type != null && (type.contains("cpu") || type.contains("soc"))) return t;
                if (Float.isNaN(fallback)) fallback = t;
            } catch (NumberFormatException ignored) { }
        }
        return fallback;
    }

    static String cpuFreqs() {
        StringBuilder b = new StringBuilder();
        int cores = Runtime.getRuntime().availableProcessors();
        for (int i = 0; i < cores; i++) {
            String v = readLine("/sys/devices/system/cpu/cpu" + i + "/cpufreq/scaling_cur_freq");
            String digits = v == null ? "" : v.replaceAll("[^0-9]", "");
            if (b.length() > 0) b.append("  ");
            b.append(digits.isEmpty() || digits.length() > 12 ? "—" : String.valueOf(Long.parseLong(digits) / 1000));
        }
        return b.append(" MHz").toString();
    }

    static long ownPssKb(Context c) {
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            Debug.MemoryInfo[] mi = am.getProcessMemoryInfo(new int[]{Process.myPid()});
            return mi.length > 0 ? mi[0].getTotalPss() : 0;
        } catch (Throwable t) {
            return 0;
        }
    }

    // --------------------------------------------------------------- settings

    static boolean canWriteSecure(Context c) {
        return c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED;
    }

    static int pointerSpeed(Context c) {
        try {
            return Settings.System.getInt(c.getContentResolver(), "pointer_speed", 0);
        } catch (Throwable t) {
            return 0;
        }
    }

    /**
     * Android 9 only lets the shell, the system or privileged apps write "pointer_speed"; for a normal
     * app it throws. We try (some firmwares allow it) and report honestly when it is refused, in which
     * case the computer tool sets it over ADB.
     */
    static boolean setPointerSpeed(Context c, int v) {
        try {
            v = Math.max(-7, Math.min(7, v));
            boolean ok = Settings.System.putInt(c.getContentResolver(), "pointer_speed", v);
            return ok && pointerSpeed(c) == v;
        } catch (Throwable t) {
            return false;
        }
    }

    static float globalFloat(Context c, String key, float def) {
        try {
            return Settings.Global.getFloat(c.getContentResolver(), key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    static final String[] ANIM_KEYS = {"window_animation_scale", "transition_animation_scale", "animator_duration_scale"};

    /** Works once ADB has granted WRITE_SECURE_SETTINGS to NAMO (the computer tool does this). */
    static boolean setAnimationScale(Context c, float v) {
        if (!canWriteSecure(c)) return false;
        try {
            ContentResolver cr = c.getContentResolver();
            for (String k : ANIM_KEYS) Settings.Global.putFloat(cr, k, v);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    static String uptime() {
        long s = android.os.SystemClock.elapsedRealtime() / 1000;
        long d = s / 86400, h = (s % 86400) / 3600, m = (s % 3600) / 60;
        return d > 0 ? d + "d " + h + "h " + m + "m" : h + "h " + m + "m";
    }
}
