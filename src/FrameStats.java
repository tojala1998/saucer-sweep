package org.galaxycodex.saucersweep;

import java.util.Arrays;

/**
 * Measures the real refresh rate from Choreographer vsync timestamps.
 *
 * Android on this tablet always reports 60 Hz (the custom kernel changes the panel rate
 * underneath it), so nothing here trusts Display.getRefreshRate(). Each frame callback
 * gives the vsync timestamp; the gap to the previous one is one or more vsync periods.
 */
final class FrameStats {
    static final int CAP = 240;      // history kept for the graph
    static final int WIN = 120;      // frames used for the live numbers (~1 s at 120 Hz)
    static final int MIN_VALID = 12; // frames needed before numbers are shown

    private final long[] dt = new long[CAP];
    private final int[] steps = new int[CAP];
    private final double[] tmp = new double[CAP];
    private int head, count;
    private long last;

    long frames, dropped;
    boolean valid;
    double medianNs = 1e9 / 60.0, periodNs = 1e9 / 60.0, sdNs, worstNs;
    int windowDrops;
    /** Set when a sustained change of interval was detected (panel rate switched). */
    boolean rateChanged;
    /** Long-run average: vsyncs counted since the numbers became valid (or the rate changed). */
    private long spanStart, spanEnd, spanSteps;

    // Rate-change detector: a run of near-identical intervals that disagree with the median.
    private long prevDt;
    private int run, runDrops;

    void resetTiming() {
        last = 0;
        spanSteps = 0;
        spanStart = 0;
        prevDt = 0;
        run = 0;
        runDrops = 0;
    }

    void resetAll() {
        resetTiming();
        head = count = 0;
        frames = dropped = 0;
        valid = false;
        windowDrops = 0;
        sdNs = worstNs = 0;
    }

    /** Returns how many vsync periods passed since the previous callback (0 on the first). */
    int onFrame(long t) {
        if (last == 0) { last = t; spanStart = spanEnd = t; spanSteps = 0; return 0; }
        long d = t - last;
        last = t;
        if (d <= 0) return 0;

        int st = 1;
        if (valid) st = (int) Math.max(1, Math.round(d / periodNs));

        boolean same = prevDt > 0 && Math.abs(d - prevDt) < prevDt * 0.02;
        run = same ? run + 1 : 1;
        if (!same) runDrops = 0;
        prevDt = d;

        if (valid && run >= 12 && Math.abs(d - medianNs) > medianNs * 0.04 && !nearMultiple(d / medianNs)) {
            // 12+ steady frames at a new interval that is not a clean 2x/3x of the old one:
            // the panel rate changed. (A clean 2x looks the same as the app missing every
            // other frame, so that case stays counted as drops; leaving and re-entering the
            // app or tapping Reset re-measures from scratch.)
            dropped -= runDrops;
            runDrops = 0;
            head = count = 0;
            valid = false;
            rateChanged = true;
            spanStart = t;
            spanSteps = 0;
            st = 1;
        } else {
            runDrops += st - 1;
        }

        dropped += st - 1;
        frames++;
        if (valid) { spanSteps += st; spanEnd = t; }
        dt[head] = d;
        steps[head] = st;
        head = (head + 1) % CAP;
        if (count < CAP) count++;
        if (!valid && count >= MIN_VALID) compute();
        return st;
    }

    private static boolean nearMultiple(double r) {
        long k = Math.round(r);
        return k >= 2 && Math.abs(r - k) < 0.04 * k;
    }

    /** Recomputes the live numbers from the last WIN frames. */
    void compute() {
        int n = Math.min(count, WIN);
        if (n < MIN_VALID) { valid = false; return; }
        long worst = 0;
        for (int i = 0; i < n; i++) {
            int idx = index(i);
            tmp[i] = (double) dt[idx] / steps[idx];
            if (dt[idx] > worst) worst = dt[idx];
        }
        Arrays.sort(tmp, 0, n);
        double med = (n % 2 == 1) ? tmp[n / 2] : (tmp[n / 2 - 1] + tmp[n / 2]) * 0.5;

        // Precise period = total time / total vsyncs, ignoring stalls far off the grid.
        double sumD = 0; long sumS = 0; int drops = 0;
        double sum1 = 0, sumSq1 = 0; int n1 = 0;
        for (int i = 0; i < n; i++) {
            int idx = index(i);
            double per = (double) dt[idx] / steps[idx];
            drops += steps[idx] - 1;
            if (Math.abs(per - med) > med * 0.10) continue;
            sumD += dt[idx];
            sumS += steps[idx];
            if (steps[idx] == 1) { sum1 += dt[idx]; sumSq1 += (double) dt[idx] * dt[idx]; n1++; }
        }
        medianNs = med;
        periodNs = sumS > 0 ? sumD / sumS : med;
        if (n1 > 1) {
            double mean = sum1 / n1;
            sdNs = Math.sqrt(Math.max(0, sumSq1 / n1 - mean * mean));
        } else {
            sdNs = 0;
        }
        worstNs = worst;
        windowDrops = drops;
        if (!valid) { spanStart = spanEnd = last; spanSteps = 0; }
        valid = true;
    }

    double hz() { return 1e9 / periodNs; }

    /** Average over everything since the numbers became valid; 0 until ~2 s of data. */
    double longHz() {
        long span = spanEnd - spanStart;
        if (spanSteps < 2 * WIN || span <= 0) return 0;
        return spanSteps * 1e9 / span;
    }

    double longSeconds() { return (spanEnd - spanStart) / 1e9; }

    int size() { return count; }

    /** i = 0 is the newest frame. */
    private int index(int i) { return (head - 1 - i + CAP * 2) % CAP; }

    long intervalAt(int i) { return dt[index(i)]; }

    int stepsAt(int i) { return steps[index(i)]; }
}
