package org.galaxycodex.saucersweep;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.TypedValue;
import android.view.FrameMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Saucer Sweep: a refresh-rate motion test for the Tab 3.
 *
 * adb launch extras (all optional):
 *   --es mode lanes|check   --es lanes div|fixed|single   --ei speed 960   --ez grid true|false
 */
public final class MainActivity extends Activity {
    private static final int[] SPEEDS = {240, 480, 720, 960, 1440, 1920};
    private static final String DISPLAY_LAB = "org.galaxycodex.displaylab";

    private MotionView view;
    private LinearLayout bar;
    private TextView bMode, bSpeed, bLanes, bGrid, bPause, bHz;
    private HandlerThread metricsThread;
    private Window.OnFrameMetricsAvailableListener metricsListener;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);

        FrameLayout root = new FrameLayout(this);
        view = new MotionView(this);
        root.addView(view, new FrameLayout.LayoutParams(-1, -1));
        view.setOnClickListener(v -> toggleControls());

        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xE0101418);
        bar.setPadding(4, 6, 4, 6);
        bMode = button(v -> {
            view.mode = view.mode == MotionView.MODE_LANES ? MotionView.MODE_CHECK : MotionView.MODE_LANES;
            refreshButtons();
        });
        bSpeed = button(v -> {
            int i = 0;
            while (i < SPEEDS.length && SPEEDS[i] != view.speed) i++;
            view.speed = SPEEDS[(i + 1) % SPEEDS.length];
            view.setLaneSet(view.laneSet);
            refreshButtons();
        });
        bLanes = button(v -> {
            view.setLaneSet((view.laneSet + 1) % 3);
            refreshButtons();
        });
        bGrid = button(v -> {
            view.grid = !view.grid;
            refreshButtons();
        });
        bPause = button(v -> {
            view.paused = !view.paused;
            refreshButtons();
        });
        button(v -> view.resetStats("button")).setText("Reset stats");
        bHz = button(v -> {
            Intent i = getPackageManager().getLaunchIntentForPackage(DISPLAY_LAB);
            if (i != null) startActivity(i);
        });
        bHz.setText("Change Hz…");
        root.addView(bar, new FrameLayout.LayoutParams(-1, MotionView.BAR_H, Gravity.BOTTOM));

        setContentView(root);
        applyExtras(getIntent());
        refreshButtons();
        startFrameMetrics();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        applyExtras(intent);
        refreshButtons();
    }

    @Override
    protected void onResume() {
        super.onResume();
        bHz.setVisibility(getPackageManager().getLaunchIntentForPackage(DISPLAY_LAB) != null ? View.VISIBLE : View.GONE);
        hideSystemUi();
        view.start();
    }

    @Override
    protected void onPause() {
        view.stop();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (metricsListener != null) getWindow().removeOnFrameMetricsAvailableListener(metricsListener);
        if (metricsThread != null) metricsThread.quitSafely();
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemUi();
            // A dialog, the notification shade or a refresh switch may have interrupted us.
            view.resetStats("focus");
        }
    }

    private void applyExtras(Intent i) {
        if (i == null) return;
        String mode = i.getStringExtra("mode");
        if ("check".equals(mode)) view.mode = MotionView.MODE_CHECK;
        else if ("lanes".equals(mode)) view.mode = MotionView.MODE_LANES;
        if (i.hasExtra("speed")) view.speed = Math.max(60, Math.min(4000, i.getIntExtra("speed", view.speed)));
        if (i.hasExtra("grid")) view.grid = i.getBooleanExtra("grid", true);
        String lanes = i.getStringExtra("lanes");
        if ("fixed".equals(lanes)) view.setLaneSet(MotionView.LANES_FIXED);
        else if ("single".equals(lanes)) view.setLaneSet(MotionView.LANES_SINGLE);
        else if ("div".equals(lanes)) view.setLaneSet(MotionView.LANES_DIV);
        else view.setLaneSet(view.laneSet);
    }

    private void toggleControls() {
        view.controlsShown = !view.controlsShown;
        bar.setVisibility(view.controlsShown ? View.VISIBLE : View.GONE);
    }

    private void refreshButtons() {
        bMode.setText(view.mode == MotionView.MODE_LANES ? "Mode: saucers" : "Mode: frame check");
        bSpeed.setText(view.speed + " px/s");
        bLanes.setText("Lanes: " + view.laneSetName());
        bGrid.setText(view.grid ? "Grid: on" : "Grid: off");
        bPause.setText(view.paused ? "Resume" : "Pause");
        boolean lanes = view.mode == MotionView.MODE_LANES;
        bLanes.setEnabled(lanes);
        bLanes.setAlpha(lanes ? 1f : 0.4f);
        bGrid.setEnabled(lanes);
        bGrid.setAlpha(lanes ? 1f : 0.4f);
    }

    private TextView button(View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setTextColor(0xFFE8EEF4);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, 15);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine();
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFF24313D);
        g.setCornerRadius(6);
        t.setBackground(g);
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
        lp.setMargins(3, 0, 3, 0);
        bar.addView(t, lp);
        return t;
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    /** Reports how long the app's own work takes per frame, so a slow app isn't mistaken for a slow panel. */
    private void startFrameMetrics() {
        try {
            metricsThread = new HandlerThread("frame-metrics");
            metricsThread.start();
            metricsListener = (window, m, dropCount) -> {
                long ui = m.getMetric(FrameMetrics.INPUT_HANDLING_DURATION)
                        + m.getMetric(FrameMetrics.ANIMATION_DURATION)
                        + m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION)
                        + m.getMetric(FrameMetrics.DRAW_DURATION);
                long rt = m.getMetric(FrameMetrics.SYNC_DURATION)
                        + m.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION);
                long work = Math.max(ui, rt);
                long prev = view.workNs;
                view.workNs = prev == 0 ? work : (prev * 7 + work) / 8;
            };
            getWindow().addOnFrameMetricsAvailableListener(metricsListener, new Handler(metricsThread.getLooper()));
        } catch (Throwable t) {
            metricsListener = null;
        }
    }
}
