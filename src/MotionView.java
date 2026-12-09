package org.galaxycodex.saucersweep;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.Log;
import android.view.Choreographer;
import android.view.Display;
import android.view.View;

import java.util.Locale;

/**
 * Draws the motion test. Every vsync (Choreographer callback) advances the scene by the
 * number of vsync periods that really passed, so a missed frame shows up as a visible jump
 * instead of being hidden.
 */
final class MotionView extends View implements Choreographer.FrameCallback {
    static final String TAG = "SaucerSweep";

    static final int MODE_LANES = 0, MODE_CHECK = 1;
    static final int LANES_DIV = 0, LANES_FIXED = 1, LANES_SINGLE = 2;
    static final int HUD_H = 56, BAR_H = 56;
    static final int CELLS = 16;

    private static final int KIND_FULL = 0, KIND_DIV = 1, KIND_FIXED = 2;
    private static final int BG = 0xFF0E1216;

    final FrameStats stats = new FrameStats();

    int mode = MODE_LANES;
    int laneSet = LANES_DIV;
    int speed = 960;
    boolean grid = true;
    boolean paused;
    boolean controlsShown = true;
    /** Last measured cost of the app's own work per frame, from FrameMetrics (ns). */
    volatile long workNs;

    private boolean running;
    private long vsyncIndex;
    private double simTime;
    private long lastHudNs, lastLogNs;
    private float androidHz = 60f;

    private int laneCount;
    private final int[] laneKind = new int[3];
    private final int[] laneArg = new int[3];
    private final long[] laneBucket = new long[3];
    private final double[] laneHeld = new double[3];
    private final String[] laneLabel = {"", "", ""};

    private Bitmap saucer, saucerBig;
    private float[] gridLines;

    private final Paint bmpPaint = new Paint();
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint small = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint big = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint();
    private final Paint gridPaint = new Paint();
    private final Paint sepPaint = new Paint();

    private String hud1 = "Measuring…", hud2 = "", checkNote = "";
    private final String[] cellNames = new String[CELLS];
    private final char[] counter = new char[20];

    MotionView(Context c) {
        super(c);
        bmpPaint.setFilterBitmap(false);
        text.setColor(0xFFE8EEF4);
        text.setTextSize(19);
        small.setColor(0xFFAAB6C2);
        small.setTextSize(15);
        big.setColor(0xFFFFFFFF);
        big.setTextSize(44);
        big.setTypeface(Typeface.MONOSPACE);
        gridPaint.setColor(0xFF1F2933);
        gridPaint.setStrokeWidth(1);
        sepPaint.setColor(0xFF2B3743);
        sepPaint.setStrokeWidth(1);
        for (int i = 0; i < CELLS; i++) cellNames[i] = Integer.toString(i);
        saucer = makeSaucer(1f);
        saucerBig = makeSaucer(2f);
        setLaneSet(laneSet);
    }

    // ---- public controls -------------------------------------------------------------

    void start() {
        if (running) return;
        running = true;
        Display d = getDisplay();
        if (d != null) androidHz = d.getRefreshRate();
        resetStats("start");
        Choreographer.getInstance().postFrameCallback(this);
    }

    void stop() {
        running = false;
        Choreographer.getInstance().removeFrameCallback(this);
    }

    void resetStats(String why) {
        stats.resetAll();
        lastHudNs = 0;
        hud1 = "Measuring…";
        Log.i(TAG, "stats reset (" + why + ")");
    }

    void setLaneSet(int set) {
        laneSet = set;
        if (set == LANES_SINGLE) {
            laneCount = 1;
            laneKind[0] = KIND_FULL;
        } else if (set == LANES_FIXED) {
            laneCount = 3;
            laneKind[0] = KIND_FULL;
            laneKind[1] = KIND_FIXED; laneArg[1] = 60;
            laneKind[2] = KIND_FIXED; laneArg[2] = 30;
        } else {
            laneCount = 3;
            laneKind[0] = KIND_FULL;
            laneKind[1] = KIND_DIV; laneArg[1] = 2;
            laneKind[2] = KIND_DIV; laneArg[2] = 4;
        }
        for (int i = 0; i < 3; i++) laneBucket[i] = Long.MIN_VALUE;
        updateLanes();
        updateText();
    }

    String laneSetName() {
        switch (laneSet) {
            case LANES_FIXED: return "full · 60 · 30";
            case LANES_SINGLE: return "single";
            default: return "full · ½ · ¼";
        }
    }

    // ---- frame loop -------------------------------------------------------------------

    @Override
    public void doFrame(long frameTimeNanos) {
        if (!running) return;
        int st = stats.onFrame(frameTimeNanos);
        if (stats.rateChanged) {
            stats.rateChanged = false;
            Log.i(TAG, "refresh change detected, re-measuring");
        }
        if (st > 0) {
            vsyncIndex += st;
            if (!paused) simTime += st * periodSec();
        }
        updateLanes();
        if (frameTimeNanos - lastHudNs > 250_000_000L) {
            lastHudNs = frameTimeNanos;
            if (stats.size() >= FrameStats.MIN_VALID) stats.compute();
            updateText();
        }
        if (frameTimeNanos - lastLogNs > 2_000_000_000L) {
            lastLogNs = frameTimeNanos;
            logStats();
        }
        invalidate();
        Choreographer.getInstance().postFrameCallback(this);
    }

    private double periodSec() {
        if (stats.valid) return stats.periodNs / 1e9;
        return 1.0 / Math.max(30f, androidHz);
    }

    private void updateLanes() {
        double hz = 1.0 / periodSec();
        for (int i = 0; i < laneCount; i++) {
            switch (laneKind[i]) {
                case KIND_DIV: {
                    long b = vsyncIndex / laneArg[i];
                    if (b != laneBucket[i]) { laneBucket[i] = b; laneHeld[i] = simTime; }
                    break;
                }
                case KIND_FIXED: {
                    double fps = laneArg[i];
                    if (fps >= hz * 0.99) { laneHeld[i] = simTime; break; }
                    long b = (long) Math.floor(simTime * fps);
                    if (b != laneBucket[i]) { laneBucket[i] = b; laneHeld[i] = b / fps; }
                    break;
                }
                default:
                    laneHeld[i] = simTime;
            }
        }
    }

    private void updateText() {
        boolean v = stats.valid;
        double hz = v ? stats.hz() : 0;
        String tail = paused ? "   PAUSED" : "";
        if (!controlsShown) tail += "   (tap for controls)";
        if (v) {
            double lh = stats.longHz();
            String avg = lh > 0 ? String.format(Locale.US, "   avg %.3f Hz over %.0f s", lh, stats.longSeconds()) : "";
            hud1 = String.format(Locale.US,
                    "Measured %.2f Hz%s   frame %.3f ms   jitter ±%.3f ms   worst %.2f ms",
                    hz, avg, stats.periodNs / 1e6, stats.sdNs / 1e6, stats.worstNs / 1e6);
            long w = workNs;
            String work = w > 0 ? String.format(Locale.US, "   app work %.1f ms", w / 1e6) : "";
            hud2 = String.format(Locale.US,
                    "Dropped %d of %d frames since reset   Android reports %.1f Hz   %d px/s = %.1f px/frame%s%s",
                    stats.dropped, stats.frames + stats.dropped, androidHz, speed, speed / hz, work, tail);
        } else {
            hud1 = "Measuring refresh rate…";
            hud2 = String.format(Locale.US, "Android reports %.1f Hz (not trusted)%s", androidHz, tail);
        }
        for (int i = 0; i < laneCount; i++) laneLabel[i] = laneText(i, v, hz);
        if (v) {
            checkNote = String.format(Locale.US,
                    "Expect a gap-free run of ≈%.1f lit cells at 1/30 s, ≈%.1f at 1/15 s. A dark gap = a skipped frame.",
                    hz / 30.0, hz / 15.0);
        } else {
            checkNote = "";
        }
    }

    private String laneText(int i, boolean v, double hz) {
        if (!v) return "measuring…";
        switch (laneKind[i]) {
            case KIND_DIV: {
                double fps = hz / laneArg[i];
                return String.format(Locale.US, "1/%d rate   %.2f fps   %.1f px per step", laneArg[i], fps, speed / fps);
            }
            case KIND_FIXED: {
                int f = laneArg[i];
                if (f >= hz * 0.99) {
                    return String.format(Locale.US, "%d fps requested = full rate (panel is %.2f Hz)", f, hz);
                }
                double r = hz / f;
                String cad = Math.abs(r - Math.round(r)) > 0.03 ? "   uneven cadence: expect judder" : "   even cadence";
                return String.format(Locale.US, "%d fps   %.1f px per step%s", f, speed / (double) f, cad);
            }
            default:
                return String.format(Locale.US, "Full rate   %.2f fps   %.1f px per frame", hz, speed / hz);
        }
    }

    private void logStats() {
        if (!stats.valid) {
            Log.i(TAG, "measuring frames=" + stats.size());
            return;
        }
        Log.i(TAG, String.format(Locale.US,
                "hz=%.3f avg_hz=%.4f period_ms=%.4f median_ms=%.4f sd_ms=%.4f worst_ms=%.3f drops_window=%d drops_total=%d frames=%d work_ms=%.2f android_hz=%.1f mode=%s lanes=%s speed=%d paused=%b",
                stats.hz(), stats.longHz(), stats.periodNs / 1e6, stats.medianNs / 1e6, stats.sdNs / 1e6, stats.worstNs / 1e6,
                stats.windowDrops, stats.dropped, stats.frames, workNs / 1e6, androidHz,
                mode == MODE_CHECK ? "check" : "lanes", laneSetName(), speed, paused));
    }

    // ---- drawing ----------------------------------------------------------------------

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        int step = 40;
        int nx = w / step + 1, ny = h / step + 1;
        gridLines = new float[(nx + ny) * 4];
        int k = 0;
        for (int i = 0; i < nx; i++) {
            float x = i * step + 0.5f;
            gridLines[k++] = x; gridLines[k++] = 0; gridLines[k++] = x; gridLines[k++] = h;
        }
        for (int j = 0; j < ny; j++) {
            float y = j * step + 0.5f;
            gridLines[k++] = 0; gridLines[k++] = y; gridLines[k++] = w; gridLines[k++] = y;
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        c.drawColor(BG);
        if (mode == MODE_LANES) drawLanes(c, w, h); else drawCheck(c, w, h);

        fill.setColor(0xE6000000);
        c.drawRect(0, 0, w, HUD_H, fill);
        c.drawText(hud1, 12, 24, text);
        c.drawText(hud2, 12, 47, small);
    }

    private void drawLanes(Canvas c, int w, int h) {
        if (grid && gridLines != null) c.drawLines(gridLines, gridPaint);
        float top = HUD_H + 2, bottom = h - BAR_H - 2;
        float laneH = (bottom - top) / laneCount;
        Bitmap b = laneCount == 1 ? saucerBig : saucer;
        int bw = b.getWidth();
        double travel = w + bw;
        for (int i = 0; i < laneCount; i++) {
            float y0 = top + i * laneH;
            if (i > 0) c.drawLine(0, y0, w, y0, sepPaint);
            c.drawText(laneLabel[i], 12, y0 + 24, text);
            double px = (speed * laneHeld[i]) % travel;
            int x = (int) Math.floor(px) - bw;
            int y = (int) (y0 + 30 + (laneH - 30 - b.getHeight()) / 2);
            c.drawBitmap(b, x, y, bmpPaint);
        }
    }

    private void drawCheck(Canvas c, int w, int h) {
        float margin = 16, gap = 4;
        float y = HUD_H + 26;
        c.drawText("Frame-skip check: one cell lights per refresh. Photograph it with a 1/15–1/30 s shutter.", margin, y, text);
        c.drawText(checkNote, margin, y + 22, small);

        float cw = (w - 2 * margin - gap * (CELLS - 1)) / CELLS;
        float cy = y + 36, ch = 92;
        int lit = (int) (vsyncIndex % CELLS);
        for (int k = 0; k < CELLS; k++) {
            float x = margin + k * (cw + gap);
            fill.setColor(k == lit ? 0xFFFFFFFF : 0xFF1C242C);
            c.drawRect(x, cy, x + cw, cy + ch, fill);
            c.drawText(cellNames[k], x + 4, cy + ch + 18, small);
        }

        int n = formatCounter(vsyncIndex);
        float ty = cy + ch + 64;
        c.drawText("vsync", margin, ty, small);
        c.drawText(counter, counter.length - n, n, margin + 52, ty + 6, big);

        // Frame-interval graph: newest on the right.
        float gx0 = margin, gx1 = w - margin;
        float gy1 = h - BAR_H - 22, gy0 = ty + 26;
        float gh = gy1 - gy0;
        if (gh < 40) return;
        fill.setColor(0xFF151C23);
        c.drawRect(gx0, gy0, gx1, gy1, fill);
        int n2 = stats.size();
        double med = stats.valid ? stats.medianNs : 1e9 / 60.0;
        double scale = gh / (med * 2.5);
        float bwid = (gx1 - gx0) / FrameStats.CAP;
        for (int i = 0; i < n2; i++) {
            long d = stats.intervalAt(i);
            float bh = (float) Math.min(gh, d * scale);
            float x1 = gx1 - i * bwid;
            fill.setColor(stats.stepsAt(i) > 1 ? 0xFFFF5A5A : 0xFF3FC1B0);
            c.drawRect(x1 - bwid + 1, gy1 - bh, x1, gy1, fill);
        }
        float my = (float) (gy1 - med * scale);
        c.drawLine(gx0, my, gx1, my, sepPaint);
        c.drawText("Frame intervals, last 240 refreshes (line = median, red = skipped)", gx0, gy1 + 17, small);
    }

    private int formatCounter(long v) {
        int i = counter.length;
        do {
            counter[--i] = (char) ('0' + (v % 10));
            v /= 10;
        } while (v > 0 && i > 0);
        return counter.length - i;
    }

    /** Original saucer sprite: hard edges and bright lights make motion blur easy to judge. */
    private static Bitmap makeSaucer(float s) {
        int w = Math.round(96 * s), h = Math.round(52 * s);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.scale(s, s);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(0xFF8892A0);
        c.drawRect(30, 40, 33, 50, p);
        c.drawRect(63, 40, 66, 50, p);
        p.setColor(0xCC7FDBFF);
        c.drawOval(new RectF(30, 4, 66, 34), p);
        p.setColor(0xB3FFFFFF);
        c.drawOval(new RectF(38, 9, 48, 17), p);
        p.setShader(new LinearGradient(0, 20, 0, 38, 0xFFE3E8EE, 0xFF5E6978, Shader.TileMode.CLAMP));
        c.drawOval(new RectF(2, 20, 94, 38), p);
        p.setShader(null);
        p.setColor(0xFF2E3542);
        c.drawOval(new RectF(16, 32, 80, 44), p);
        int[] col = {0xFFFFC24B, 0xFF6CFF8F, 0xFFFF6BD6, 0xFF6CFF8F, 0xFFFFC24B};
        for (int i = 0; i < col.length; i++) {
            p.setColor(col[i]);
            c.drawCircle(22 + i * 13, 29, 3.2f, p);
        }
        return b;
    }
}
