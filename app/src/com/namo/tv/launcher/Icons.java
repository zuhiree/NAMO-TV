package com.namo.tv.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Original NAMO TV line-icon set, drawn as vectors on a 24-unit grid (no bitmap assets). */
final class Icons {
    private Icons() {}

    private static final Paint P = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path PATH = new Path();
    private static final RectF R = new RectF();

    static void draw(Canvas c, String name, int color, float left, float top, float size) {
        float s = size / 24f;
        c.save();
        c.translate(left, top);
        c.scale(s, s);
        P.reset();
        P.setAntiAlias(true);
        P.setColor(color);
        P.setStyle(Paint.Style.STROKE);
        P.setStrokeWidth(1.8f);
        P.setStrokeCap(Paint.Cap.ROUND);
        P.setStrokeJoin(Paint.Join.ROUND);
        switch (name == null ? "" : name) {
            case "search":
                c.drawCircle(10.5f, 10.5f, 6.5f, P); line(c, 15.5f, 15.5f, 20.5f, 20.5f); break;
            case "wifi":
                wifi(c); break;
            case "wifi_warn":
                wifi(c); dot(c, 20.5f, 20f, 1.6f); break;
            case "offline":
                wifi(c); line(c, 3.5f, 3.5f, 20.5f, 20.5f); break;
            case "ethernet":
                rrect(c, 5, 4, 19, 13, 2); line(c, 9, 13, 9, 16); line(c, 15, 13, 15, 16); rrect(c, 7.5f, 16, 16.5f, 20.5f, 1.5f); break;
            case "settings":
                c.drawCircle(12, 12, 3.2f, P); c.drawCircle(12, 12, 7f, P);
                P.setStrokeWidth(2.6f);
                for (int k = 0; k < 8; k++) {
                    double a = Math.toRadians(k * 45);
                    line(c, 12 + (float) Math.cos(a) * 7.4f, 12 + (float) Math.sin(a) * 7.4f,
                            12 + (float) Math.cos(a) * 9.8f, 12 + (float) Math.sin(a) * 9.8f);
                }
                break;
            case "display":
                rrect(c, 3, 4.5f, 21, 16, 2); line(c, 12, 16, 12, 19.5f); line(c, 8, 19.5f, 16, 19.5f); break;
            case "mouse":
                rrect(c, 7, 3, 17, 21, 5); line(c, 12, 3.5f, 12, 9); break;
            case "remote":
                rrect(c, 8, 2.5f, 16, 21.5f, 3); c.drawCircle(12, 8, 2.3f, P); dot(c, 12, 13.5f, 1.1f); dot(c, 12, 17f, 1.1f); break;
            case "image":
                rrect(c, 3, 5, 21, 19, 2.5f); c.drawCircle(8.5f, 9.5f, 1.6f, P);
                poly(c, 3.5f, 17, 9, 12, 13, 15.5f, 16, 13, 20.5f, 17); break;
            case "apps":
                rrect(c, 4, 4, 10.5f, 10.5f, 1.8f); rrect(c, 13.5f, 4, 20, 10.5f, 1.8f);
                rrect(c, 4, 13.5f, 10.5f, 20, 1.8f); rrect(c, 13.5f, 13.5f, 20, 20, 1.8f); break;
            case "network":
                c.drawCircle(12, 12, 8.8f, P); R.set(8.2f, 3.2f, 15.8f, 20.8f); c.drawOval(R, P); line(c, 3.2f, 12, 20.8f, 12); break;
            case "storage":
                rrect(c, 3, 7, 21, 17, 2.5f); line(c, 6.5f, 12, 12, 12); dot(c, 17, 12, 1.2f); break;
            case "speed":
                arc(c, 12, 14, 8.5f, 150, 240); line(c, 12, 14, 16.3f, 9.2f); dot(c, 12, 14, 1.4f); break;
            case "info":
                c.drawCircle(12, 12, 9, P); line(c, 12, 11, 12, 16.5f); dot(c, 12, 7.8f, 1.2f); break;
            case "restore":
                arc(c, 12, 12, 7.5f, -40, 280); poly(c, 18.2f, 3.2f, 17.75f, 7.4f, 13.6f, 7.0f); break;
            case "home":
                poly(c, 3.5f, 11.5f, 12, 4, 20.5f, 11.5f); poly(c, 6, 10, 6, 20, 18, 20, 18, 10); break;
            case "play":
                PATH.reset(); PATH.moveTo(8, 5); PATH.lineTo(19, 12); PATH.lineTo(8, 19); PATH.close();
                P.setStyle(Paint.Style.FILL_AND_STROKE); c.drawPath(PATH, P); break;
            case "star":
                star(c, false); break;
            case "star_fill":
                star(c, true); break;
            case "volume":
                PATH.reset(); PATH.moveTo(4, 9.5f); PATH.lineTo(8, 9.5f); PATH.lineTo(12.5f, 5.5f); PATH.lineTo(12.5f, 18.5f);
                PATH.lineTo(8, 14.5f); PATH.lineTo(4, 14.5f); PATH.close(); c.drawPath(PATH, P);
                arc(c, 13.5f, 12, 3.5f, -50, 100); arc(c, 13.5f, 12, 7f, -50, 100); break;
            case "layout":
                rrect(c, 3, 4, 21, 20, 2); line(c, 3, 10, 21, 10); line(c, 10, 10, 10, 20); break;
            case "plus":
                line(c, 12, 5, 12, 19); line(c, 5, 12, 19, 12); break;
            case "minus":
                line(c, 5, 12, 19, 12); break;
            case "keyboard":
                rrect(c, 2.5f, 6, 21.5f, 18, 2); dot(c, 6.5f, 10, 1); dot(c, 10, 10, 1); dot(c, 14, 10, 1); dot(c, 17.5f, 10, 1);
                line(c, 7.5f, 14.5f, 16.5f, 14.5f); break;
            case "chevron":
                poly(c, 9, 5, 16, 12, 9, 19); break;
            case "trash":
                line(c, 4.5f, 7, 19.5f, 7); poly(c, 6.5f, 7, 7.5f, 20, 16.5f, 20, 17.5f, 7); line(c, 10, 4, 14, 4);
                line(c, 10, 11, 10, 16.5f); line(c, 14, 11, 14, 16.5f); break;
            case "eye_off":
                PATH.reset(); PATH.moveTo(2.5f, 12); PATH.quadTo(12, 3, 21.5f, 12); PATH.quadTo(12, 21, 2.5f, 12); c.drawPath(PATH, P);
                c.drawCircle(12, 12, 3, P); line(c, 4, 4, 20, 20); break;
            case "folder":
                PATH.reset(); PATH.moveTo(3, 6.5f); PATH.lineTo(9.5f, 6.5f); PATH.lineTo(11.5f, 8.5f); PATH.lineTo(21, 8.5f);
                PATH.lineTo(21, 19); PATH.lineTo(3, 19); PATH.close(); c.drawPath(PATH, P); break;
            case "cpu":
                rrect(c, 6.5f, 6.5f, 17.5f, 17.5f, 2); rrect(c, 9.5f, 9.5f, 14.5f, 14.5f, 1);
                float[] pins = {9.5f, 12, 14.5f};
                for (float i : pins) { line(c, i, 3, i, 6.5f); line(c, i, 17.5f, i, 21); line(c, 3, i, 6.5f, i); line(c, 17.5f, i, 21, i); }
                break;
            case "check":
                poly(c, 5, 12.5f, 10, 17.5f, 19.5f, 7); break;
            case "dots":
                dot(c, 6, 12, 1.7f); dot(c, 12, 12, 1.7f); dot(c, 18, 12, 1.7f); break;
            case "back":
                poly(c, 10, 5, 3.5f, 12, 10, 19); line(c, 4, 12, 20.5f, 12); break;
            case "temp":
                rrect(c, 10, 3, 14, 15.5f, 2); c.drawCircle(12, 18, 3.2f, P); line(c, 12, 8, 12, 15.5f); break;
            case "film":
                rrect(c, 3, 5, 21, 19, 2); line(c, 7, 5, 7, 19); line(c, 17, 5, 17, 19);
                line(c, 3, 9.5f, 7, 9.5f); line(c, 3, 14.5f, 7, 14.5f); line(c, 17, 9.5f, 21, 9.5f); line(c, 17, 14.5f, 21, 14.5f); break;
            case "music":
                c.drawCircle(7.5f, 17.5f, 2.8f, P); c.drawCircle(17, 15.5f, 2.8f, P);
                poly(c, 10.3f, 17.5f, 10.3f, 5.5f, 19.8f, 3.5f, 19.8f, 15.5f); line(c, 10.3f, 9, 19.8f, 7); break;
            case "game":
                rrect(c, 2.5f, 7.5f, 21.5f, 17.5f, 5); line(c, 7, 10.5f, 7, 14.5f); line(c, 5, 12.5f, 9, 12.5f);
                dot(c, 16, 11, 1.2f); dot(c, 18.3f, 13.6f, 1.2f); break;
            case "tv":
                rrect(c, 3, 6.5f, 21, 19, 2.2f); poly(c, 8, 2.5f, 12, 6.5f, 16, 2.5f); break;
            case "clock":
                c.drawCircle(12, 12, 9, P); poly(c, 12, 7, 12, 12, 15.5f, 14); break;
            default:
                c.drawCircle(12, 12, 8, P);
        }
        c.restore();
    }

    private static void wifi(Canvas c) {
        arc(c, 12, 19.5f, 3.2f, 225, 90);
        arc(c, 12, 19.5f, 7.2f, 225, 90);
        arc(c, 12, 19.5f, 11.2f, 225, 90);
        dot(c, 12, 19.5f, 1.3f);
    }

    private static void star(Canvas c, boolean fill) {
        PATH.reset();
        for (int i = 0; i < 10; i++) {
            double a = Math.toRadians(-90 + i * 36);
            float r = (i % 2 == 0) ? 9.2f : 3.9f;
            float x = 12 + (float) Math.cos(a) * r, y = 12.6f + (float) Math.sin(a) * r;
            if (i == 0) PATH.moveTo(x, y); else PATH.lineTo(x, y);
        }
        PATH.close();
        if (fill) P.setStyle(Paint.Style.FILL_AND_STROKE);
        c.drawPath(PATH, P);
    }

    private static void line(Canvas c, float x1, float y1, float x2, float y2) { c.drawLine(x1, y1, x2, y2, P); }

    private static void rrect(Canvas c, float l, float t, float r, float b, float rad) { R.set(l, t, r, b); c.drawRoundRect(R, rad, rad, P); }

    private static void arc(Canvas c, float cx, float cy, float r, float start, float sweep) {
        R.set(cx - r, cy - r, cx + r, cy + r);
        c.drawArc(R, start, sweep, false, P);
    }

    private static void dot(Canvas c, float x, float y, float r) {
        Paint.Style old = P.getStyle();
        P.setStyle(Paint.Style.FILL);
        c.drawCircle(x, y, r, P);
        P.setStyle(old);
    }

    private static void poly(Canvas c, float... xy) {
        PATH.reset();
        PATH.moveTo(xy[0], xy[1]);
        for (int i = 2; i + 1 < xy.length; i += 2) PATH.lineTo(xy[i], xy[i + 1]);
        c.drawPath(PATH, P);
    }
}

/** A tiny view that renders one NAMO icon. */
final class IconView extends View {
    private String name;
    private int color;
    private final int size;

    IconView(Context c, String name, int color, int sizePx) {
        super(c);
        this.name = name;
        this.color = color;
        this.size = sizePx;
        setFocusable(false);
    }

    void setIcon(String n) { name = n; invalidate(); }

    void setColor(int c) { if (c != color) { color = c; invalidate(); } }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(size, size); }

    @Override protected void onDraw(Canvas c) { Icons.draw(c, name, color, 0, 0, getWidth()); }
}
