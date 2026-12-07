package com.namo.tv.launcher;

import android.content.Context;
import android.graphics.PixelFormat;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.SystemClock;
import android.view.Choreographer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * NAMO "Liquid 3D" live background: a glossy, slowly flowing water surface lit like 3D glass.
 *
 * Built to stay out of the air mouse's way:
 *  - rendered into a small 640×360 buffer that the display hardware scales to full screen,
 *  - 30 frames per second, drawn only on demand,
 *  - frozen while the pointer is moving (and for 1.2 s after) so the cursor never competes with it,
 *  - stopped completely when the home screen is not visible.
 * The colour scene changes every 5 seconds with a 1.4 s cross-fade.
 * If the GPU refuses the shader, {@link Listener#onLiveBackgroundFailed()} is called and the home
 * screen falls back to the static wallpaper.
 */
final class LiveBackground extends GLSurfaceView implements GLSurfaceView.Renderer, Choreographer.FrameCallback {
    interface Listener { void onLiveBackgroundFailed(); }

    static final int BUFFER_W = 640, BUFFER_H = 360;
    static final float SCENE_SECONDS = 5f, FADE_SECONDS = 1.4f;

    /** Scene palettes: deep, mid, highlight, glow (RGB 0..1). */
    static final float[][] SCENES = {
            {0.024f, 0.043f, 0.122f, 0.231f, 0.169f, 0.722f, 0.624f, 0.910f, 1.000f, 0.176f, 0.831f, 0.933f}, // Aurora
            {0.008f, 0.071f, 0.110f, 0.055f, 0.455f, 0.565f, 0.812f, 0.980f, 0.996f, 0.133f, 0.827f, 0.933f}, // Ocean
            {0.051f, 0.020f, 0.094f, 0.557f, 0.106f, 0.659f, 1.000f, 0.820f, 0.969f, 0.957f, 0.447f, 0.714f}, // Nebula
            {0.078f, 0.031f, 0.024f, 0.706f, 0.255f, 0.059f, 1.000f, 0.886f, 0.722f, 0.984f, 0.573f, 0.235f}, // Ember
            {0.012f, 0.078f, 0.059f, 0.059f, 0.463f, 0.431f, 0.820f, 0.980f, 0.898f, 0.204f, 0.827f, 0.600f}, // Emerald
            {0.027f, 0.039f, 0.102f, 0.114f, 0.306f, 0.847f, 0.878f, 0.906f, 1.000f, 0.545f, 0.424f, 1.000f}, // Royal
    };
    static final String[] SCENE_NAMES = {"Aurora", "Ocean", "Nebula", "Ember", "Emerald", "Royal"};

    /** Wave speeds in radians per second (6 waves) and the two domain-warp speeds. */
    private static final double[] SPEEDS = {0.22, -0.31, 0.43, 0.67, -0.90, 1.30, 0.13, -0.17};

    static final String VERTEX =
            "attribute vec2 aPos;\n"
            + "varying vec2 vUv;\n"
            + "void main() {\n"
            + "  vUv = aPos * 0.5 + 0.5;\n"
            + "  gl_Position = vec4(aPos, 0.0, 1.0);\n"
            + "}\n";

    static final String FRAGMENT =
            "#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
            + "precision highp float;\n"
            + "#else\n"
            + "precision mediump float;\n"
            + "#endif\n"
            + "varying vec2 vUv;\n"
            + "uniform vec2 uAspect;\n"
            + "uniform vec4 uPhA;\n"
            + "uniform vec4 uPhB;\n"
            + "uniform float uAngle;\n"
            + "uniform vec3 uDeep;\n"
            + "uniform vec3 uMid;\n"
            + "uniform vec3 uHigh;\n"
            + "uniform vec3 uGlow;\n"
            + "float field(vec2 p) {\n"
            + "  vec2 q = p + 0.28 * vec2(sin(p.y * 1.6 + uPhB.z), cos(p.x * 1.25 + uPhB.w));\n"
            + "  float c = cos(uAngle);\n"
            + "  float s = sin(uAngle);\n"
            + "  vec2 r = vec2(c * q.x - s * q.y, s * q.x + c * q.y);\n"
            + "  float h = 0.55 * sin(r.x * 1.35 + uPhA.x);\n"
            + "  h += 0.42 * sin(dot(r, vec2(0.62, 0.79)) * 1.9 + uPhA.y);\n"
            + "  h += 0.30 * sin(dot(r, vec2(-0.83, 0.55)) * 2.7 + uPhA.z);\n"
            + "  h += 0.16 * sin(dot(r, vec2(0.25, -0.97)) * 4.3 + uPhA.w);\n"
            + "  h += 0.09 * sin(dot(r, vec2(0.95, 0.31)) * 7.1 + uPhB.x);\n"
            + "  h += 0.05 * sin(dot(r, vec2(-0.45, -0.89)) * 11.3 + uPhB.y);\n"
            + "  return h;\n"
            + "}\n"
            + "void main() {\n"
            + "  vec2 p = (vUv * 2.0 - 1.0) * uAspect;\n"
            + "  float e = 0.01;\n"
            + "  float h = field(p);\n"
            + "  float hx = field(p + vec2(e, 0.0));\n"
            + "  float hy = field(p + vec2(0.0, e));\n"
            + "  vec3 n = normalize(vec3(-(hx - h) / e * 0.35, -(hy - h) / e * 0.35, 1.0));\n"
            + "  vec3 L = normalize(vec3(-0.45, 0.55, 0.70));\n"
            + "  vec3 H = normalize(L + vec3(0.0, 0.0, 1.0));\n"
            + "  float diff = max(dot(n, L), 0.0);\n"
            + "  float spec = pow(max(dot(n, H), 0.0), 60.0);\n"
            + "  float fres = pow(1.0 - max(n.z, 0.0), 2.0);\n"
            + "  float t = clamp(0.5 + 0.32 * h + 0.25 * vUv.y, 0.0, 1.0);\n"
            + "  vec3 base = mix(uDeep, uMid, smoothstep(0.15, 0.95, t));\n"
            + "  vec3 col = base * (0.45 + 0.75 * diff) + uHigh * spec * 0.75 + uGlow * fres * 1.4;\n"
            + "  col += uGlow * pow(max(sin(h * 7.0 + uPhA.x), 0.0), 18.0) * 0.10;\n"
            + "  float v = smoothstep(1.55, 0.25, length(p * vec2(0.62, 1.0)));\n"
            + "  col *= mix(0.45, 1.0, v);\n"
            + "  col *= mix(0.62, 1.0, smoothstep(0.0, 0.7, vUv.y));\n"
            + "  gl_FragColor = vec4(col, 1.0);\n"
            + "}\n";

    private final Listener listener;
    private final FloatBuffer quad;
    private int program, aPos, uAspect, uPhA, uPhB, uAngle, uDeep, uMid, uHigh, uGlow;
    private volatile boolean failed;

    // animation clock: advances only while the background is actually running
    private double animTime;
    private long lastFrameNanos;
    private volatile double frameTime;
    private boolean visible, enabled = true, scheduled;
    private long pointerUntil;
    private boolean oddFrame;

    LiveBackground(Context c, Listener l) {
        super(c);
        listener = l;
        setEGLContextClientVersion(2);
        setEGLConfigChooser(8, 8, 8, 0, 0, 0);
        getHolder().setFormat(PixelFormat.RGBX_8888);
        getHolder().setFixedSize(BUFFER_W, BUFFER_H);
        setPreserveEGLContextOnPause(true);
        setRenderer(this);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
        setFocusable(false);
        quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}).position(0);
    }

    boolean hasFailed() { return failed; }

    /** Home screen visible or not. */
    void setVisible(boolean v) {
        visible = v;
        if (v) onResume(); else onPause();
        schedule();
    }

    void setLiveEnabled(boolean e) { enabled = e; schedule(); }

    /** Called for every air-mouse / mouse movement: freeze for 1.2 s so the cursor gets the GPU. */
    void pointerMoved() {
        pointerUntil = SystemClock.uptimeMillis() + 1200;
        schedule();
    }

    private boolean running() {
        return visible && enabled && !failed;
    }

    private void schedule() {
        if (running() && !scheduled) {
            scheduled = true;
            lastFrameNanos = 0;
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    @Override public void doFrame(long nanos) {
        scheduled = false;
        if (!running()) return;
        boolean pointerBusy = SystemClock.uptimeMillis() < pointerUntil;
        if (lastFrameNanos != 0 && !pointerBusy) {
            double dt = (nanos - lastFrameNanos) / 1e9;
            if (dt > 0 && dt < 0.25) animTime += dt;
        }
        lastFrameNanos = nanos;
        oddFrame = !oddFrame;
        if (!pointerBusy && oddFrame) { // every other vsync → 30 fps
            frameTime = animTime;
            requestRender();
        }
        scheduled = true;
        Choreographer.getInstance().postFrameCallback(this);
    }

    // ------------------------------------------------------------------ GL thread

    @Override public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        try {
            int vs = compile(GLES20.GL_VERTEX_SHADER, VERTEX);
            int fs = compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT);
            program = GLES20.glCreateProgram();
            GLES20.glAttachShader(program, vs);
            GLES20.glAttachShader(program, fs);
            GLES20.glBindAttribLocation(program, 0, "aPos");
            GLES20.glLinkProgram(program);
            int[] ok = new int[1];
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, ok, 0);
            if (ok[0] == 0) throw new IllegalStateException("link: " + GLES20.glGetProgramInfoLog(program));
            aPos = 0;
            uAspect = GLES20.glGetUniformLocation(program, "uAspect");
            uPhA = GLES20.glGetUniformLocation(program, "uPhA");
            uPhB = GLES20.glGetUniformLocation(program, "uPhB");
            uAngle = GLES20.glGetUniformLocation(program, "uAngle");
            uDeep = GLES20.glGetUniformLocation(program, "uDeep");
            uMid = GLES20.glGetUniformLocation(program, "uMid");
            uHigh = GLES20.glGetUniformLocation(program, "uHigh");
            uGlow = GLES20.glGetUniformLocation(program, "uGlow");
        } catch (Throwable t) {
            android.util.Log.w("NAMO", "live background disabled: " + t.getMessage());
            fail();
        }
    }

    private static int compile(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException("compile: " + GLES20.glGetShaderInfoLog(s));
        return s;
    }

    private void fail() {
        failed = true;
        post(new Runnable() {
            @Override public void run() { if (listener != null) listener.onLiveBackgroundFailed(); }
        });
    }

    @Override public void onSurfaceChanged(GL10 unused, int w, int h) {
        GLES20.glViewport(0, 0, w, h);
    }

    @Override public void onDrawFrame(GL10 unused) {
        if (failed) {
            GLES20.glClearColor(0.04f, 0.055f, 0.1f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            return;
        }
        double t = frameTime;
        float[] u = uniformsAt(t);
        GLES20.glUseProgram(program);
        GLES20.glUniform2f(uAspect, (float) BUFFER_W / BUFFER_H, 1f);
        GLES20.glUniform4f(uPhA, u[0], u[1], u[2], u[3]);
        GLES20.glUniform4f(uPhB, u[4], u[5], u[6], u[7]);
        GLES20.glUniform1f(uAngle, u[8]);
        GLES20.glUniform3f(uDeep, u[9], u[10], u[11]);
        GLES20.glUniform3f(uMid, u[12], u[13], u[14]);
        GLES20.glUniform3f(uHigh, u[15], u[16], u[17]);
        GLES20.glUniform3f(uGlow, u[18], u[19], u[20]);
        GLES20.glEnableVertexAttribArray(aPos);
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, quad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(aPos);
    }

    /**
     * All uniforms for time t (seconds): 8 phases (kept in 0..2π on the CPU in double precision so
     * the GPU never loses precision however long the box runs), the wave angle and four colours.
     */
    static float[] uniformsAt(double t) {
        float[] u = new float[21];
        for (int i = 0; i < 8; i++) u[i] = (float) mod(SPEEDS[i] * t, Math.PI * 2);
        double inScene = mod(t, SCENE_SECONDS);
        long sceneIndex = (long) Math.floor(t / SCENE_SECONDS);
        int a = (int) (sceneIndex % SCENES.length), b = (a + 1) % SCENES.length;
        double f = smoothstep(SCENE_SECONDS - FADE_SECONDS, SCENE_SECONDS, inScene);
        // the wave field turns a little with every scene; mod 2π is seamless because only sin/cos use it
        u[8] = (float) mod((sceneIndex + f) * 0.7, Math.PI * 2);
        for (int k = 0; k < 12; k++) u[9 + k] = (float) (SCENES[a][k] + (SCENES[b][k] - SCENES[a][k]) * f);
        return u;
    }

    static String sceneNameAt(double t) {
        return SCENE_NAMES[(int) ((long) Math.floor(t / SCENE_SECONDS) % SCENES.length)];
    }

    private static double mod(double x, double m) {
        double r = x % m;
        return r < 0 ? r + m : r;
    }

    private static double smoothstep(double e0, double e1, double x) {
        double t = Math.max(0, Math.min(1, (x - e0) / (e1 - e0)));
        return t * t * (3 - 2 * t);
    }
}
