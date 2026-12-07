package com.namo.tv.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

import java.util.Arrays;
import java.util.Locale;

/**
 * Air-mouse lab. Records every raw pointer sample Android delivers (including the batched
 * "historical" samples between frames) and measures the report rate and the gaps, separately for
 * horizontal and vertical motion. Steady samples + choppy-looking cursor = display/composition side;
 * gaps or a low rate = the remote/receiver side. Nothing here adds load while the pointer is still.
 */
final class CursorTestView extends View {
    interface Listener { void onStats(Stats s); }

    static final class Stats {
        int samples;
        float rateHz, medianMs, p95Ms, maxGapMs;
        /** Gaps > 40 ms while the remote was clearly moving the same way before and after (reversal pauses excluded). */
        int dropouts, hDrops, vDrops;
        float maxDropMs;
        float hRate, hP95, hMax, vRate, vP95, vMax;
        int hCount, vCount;
        float pxPerSec;
        String device = "";

        String verdict() {
            if (samples < 40) return "Move the cursor continuously inside the box — left↔right, then up↕down — for about 5 seconds.";
            if (rateHz < 50) return String.format(Locale.US,
                    "Low report rate (%.0f Hz). The air mouse/receiver itself sends few position updates, so Android has nothing to smooth. "
                            + "Try fresh batteries, a USB extension cable so the receiver has line of sight, or another remote.", rateHz);
            if (hDrops >= 3 && hDrops > 2 * vDrops + 1) return String.format(Locale.US,
                    "Horizontal motion drops far more updates than vertical (%d vs %d mid-motion gaps, longest %.0f ms). "
                            + "That pattern comes from the remote's sensor/receiver, before Android sees anything.", hDrops, vDrops, maxDropMs);
            if (dropouts >= 3 || maxDropMs > 80) return String.format(Locale.US,
                    "Dropouts: %d times the remote went silent for over 40 ms while moving (longest %.0f ms). Typical cause is "
                            + "2.4 GHz interference — put the receiver on a USB extension away from the box and connect the "
                            + "box's Wi-Fi to 5 GHz.", dropouts, maxDropMs);
            return String.format(Locale.US,
                    "Input is steady (%.0f Hz, no dropouts). If the pointer still looks choppy, the cause is on the display side: use a "
                            + "60 Hz output mode and keep background load low.", rateHz);
        }
    }

    private static final int CAP = 4096;
    private final long[] t = new long[CAP];
    private final float[] xs = new float[CAP], ys = new float[CAP];
    private int head, size;
    private Listener listener;
    private long lastReport;
    private String lastDevice = "";

    private final Paint grid = new Paint();
    private final Paint trail = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    CursorTestView(Context c) {
        super(c);
        grid.setColor(0x14FFFFFF);
        grid.setStrokeWidth(1);
        trail.setColor(Ui.ACCENT2);
        hint.setColor(Ui.TEXT_MUTED);
        hint.setTextSize(Ui.dp(15));
        hint.setTypeface(Ui.medium);
        hint.setTextAlign(Paint.Align.CENTER);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(Math.max(1, Ui.dp(1)));
        border.setColor(0x33FFFFFF);
        setBackground(Ui.glass(18, 0x14FFFFFF, 0));
    }

    void setListener(Listener l) { listener = l; }

    void reset() {
        head = 0;
        size = 0;
        invalidate();
        if (listener != null) listener.onStats(compute());
    }

    private void add(long time, float x, float y) {
        t[head] = time;
        xs[head] = x;
        ys[head] = y;
        head = (head + 1) % CAP;
        if (size < CAP) size++;
    }

    private void take(MotionEvent e) {
        if (!e.isFromSource(InputDevice.SOURCE_CLASS_POINTER)) return;
        int hs = e.getHistorySize();
        for (int i = 0; i < hs; i++) add(e.getHistoricalEventTime(i), e.getHistoricalX(i), e.getHistoricalY(i));
        add(e.getEventTime(), e.getX(), e.getY());
        InputDevice d = e.getDevice();
        if (d != null) lastDevice = d.getName();
        invalidate();
        long now = e.getEventTime();
        if (listener != null && now - lastReport > 250) {
            lastReport = now;
            listener.onStats(compute());
        }
    }

    @Override public boolean onHoverEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_HOVER_MOVE || a == MotionEvent.ACTION_HOVER_ENTER) take(e);
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        // air mice that only report while a button is held arrive as drags
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE || e.getActionMasked() == MotionEvent.ACTION_DOWN) take(e);
        return true;
    }

    /** Statistics over the last 4 seconds of samples; pauses longer than 250 ms split strokes. */
    Stats compute() {
        Stats s = new Stats();
        s.device = lastDevice;
        if (size < 3) return s;
        int start = (head - size + CAP) % CAP;
        long newest = t[(head - 1 + CAP) % CAP];
        float[] all = new float[size], hor = new float[size], ver = new float[size];
        int na = 0, nh = 0, nv = 0;
        double dist = 0, moveMs = 0;
        int prev = -1;
        float pdx = 0, pdy = 0;
        for (int k = 0; k < size; k++) {
            int i = (start + k) % CAP;
            if (newest - t[i] > 4000) continue;
            if (prev >= 0) {
                long dt = t[i] - t[prev];
                if (dt > 0 && dt <= 250) {
                    float dx = xs[i] - xs[prev], dy = ys[i] - ys[prev];
                    all[na++] = dt;
                    boolean horizontal = Math.abs(dx) > 1.5f * Math.abs(dy);
                    if (horizontal) hor[nh++] = dt;
                    else if (Math.abs(dy) > 1.5f * Math.abs(dx)) ver[nv++] = dt;
                    double m1 = Math.hypot(pdx, pdy), m2 = Math.hypot(dx, dy);
                    if (dt > 40 && m1 >= 2 && m2 >= 2 && pdx * dx + pdy * dy > 0.5 * m1 * m2) {
                        s.dropouts++;
                        if (horizontal) s.hDrops++; else s.vDrops++;
                        s.maxDropMs = Math.max(s.maxDropMs, dt);
                    }
                    dist += m2;
                    moveMs += dt;
                    pdx = dx;
                    pdy = dy;
                } else {
                    pdx = 0;
                    pdy = 0;
                }
            }
            prev = i;
        }
        s.samples = na;
        if (na == 0) return s;
        Arrays.sort(all, 0, na);
        s.medianMs = all[na / 2];
        s.p95Ms = all[Math.min(na - 1, (int) (na * 0.95f))];
        s.maxGapMs = all[na - 1];
        s.rateHz = s.medianMs > 0 ? 1000f / s.medianMs : 0;
        s.pxPerSec = moveMs > 0 ? (float) (dist * 1000 / moveMs) : 0;
        s.hCount = nh;
        s.vCount = nv;
        if (nh > 0) {
            Arrays.sort(hor, 0, nh);
            s.hRate = 1000f / Math.max(1, hor[nh / 2]);
            s.hP95 = hor[Math.min(nh - 1, (int) (nh * 0.95f))];
            s.hMax = hor[nh - 1];
        }
        if (nv > 0) {
            Arrays.sort(ver, 0, nv);
            s.vRate = 1000f / Math.max(1, ver[nv / 2]);
            s.vP95 = ver[Math.min(nv - 1, (int) (nv * 0.95f))];
            s.vMax = ver[nv - 1];
        }
        return s;
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        int step = Ui.dp(40);
        for (int x = step; x < w; x += step) c.drawLine(x, 0, x, h, grid);
        for (int y = step; y < h; y += step) c.drawLine(0, y, w, y, grid);
        r.set(0, 0, w, h);
        c.drawRoundRect(r, Ui.dp(18), Ui.dp(18), border);
        if (size == 0) {
            c.drawText("Move the air-mouse cursor here", w / 2f, h / 2f, hint);
            return;
        }
        // trail of the latest 90 samples: evenly spaced dots = smooth input, clumps/jumps = dropouts
        int n = Math.min(90, size);
        float rad = Ui.dp(3);
        for (int k = 0; k < n; k++) {
            int i = (head - n + k + CAP) % CAP;
            trail.setAlpha(40 + (215 * k) / n);
            c.drawCircle(xs[i], ys[i], rad, trail);
        }
    }
}
