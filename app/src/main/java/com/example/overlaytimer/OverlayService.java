package com.example.overlaytimer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

public class OverlayService extends Service {

    private WindowManager wm;
    private LinearLayout container;
    private WindowManager.LayoutParams params;

    private TextView mainTime;
    private final TextView[] splitViews = new TextView[4];
    private TextView rtaLabel;
    private TextView playtimeLabel;

    private boolean running = true;
    private long startedAt = 0L;
    private long accumulated = 0L;

    private static final int[] SPLIT_COLORS = {
            Color.parseColor("#5EF2E8"), // ciano
            Color.parseColor("#F5E642"), // amarelo
            Color.parseColor("#E8202A"), // vermelho
            Color.parseColor("#FF4FF0")  // magenta
    };

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            long ms = accumulated + (SystemClock.elapsedRealtime() - startedAt);
            mainTime.setText(formatTenths(ms));
            playtimeLabel.setText("Playtime: " + formatPlaytime(ms));
            rtaLabel.setText("0:19 | 0:53");
            container.postDelayed(this, 33);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        startForeground(1, buildNotification());
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        buildHud();
        startedAt = SystemClock.elapsedRealtime();
        container.post(ticker);
    }

    private Notification buildNotification() {
        String ch = "overlay_timer";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(ch, "Timer", NotificationManager.IMPORTANCE_LOW));
            return new Notification.Builder(this, ch)
                    .setContentTitle("Cronômetro ativo")
                    .setSmallIcon(android.R.drawable.ic_menu_recent_history).build();
        }
        return new Notification.Builder(this)
                .setContentTitle("Cronômetro ativo")
                .setSmallIcon(android.R.drawable.ic_menu_recent_history).build();
    }

    @SuppressWarnings("deprecation")
    private void buildHud() {
        container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setGravity(Gravity.CENTER_HORIZONTAL);
        container.setBackgroundColor(Color.parseColor("#1C031C"));
        container.setPadding(28, 16, 28, 16);

        mainTime = new TextView(this);
        mainTime.setText("0:00.0");
        mainTime.setTextColor(Color.parseColor("#22FF22"));
        mainTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 64f);
        mainTime.setTypeface(Typeface.DEFAULT_BOLD);
        mainTime.setGravity(Gravity.CENTER_HORIZONTAL);
        container.addView(mainTime);

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        grid.setPadding(0, 4, 0, 4);

        for (int i = 0; i < 4; i++) {
            TextView tv = new TextView(this);
            tv.setText("0:00.0");
            tv.setTextColor(SPLIT_COLORS[i]);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 34f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setPadding(18, 4, 18, 4);
            tv.setGravity(Gravity.CENTER);
            splitViews[i] = tv;

            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.columnSpec = GridLayout.spec(i % 2);
            lp.rowSpec = GridLayout.spec(i / 2);
            grid.addView(tv, lp);
        }
        container.addView(grid);

        rtaLabel = new TextView(this);
        rtaLabel.setText("0:19 | 0:53");
        rtaLabel.setTextColor(Color.WHITE);
        rtaLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        rtaLabel.setGravity(Gravity.CENTER_HORIZONTAL);
        container.addView(rtaLabel);

        playtimeLabel = new TextView(this);
        playtimeLabel.setText("Playtime: 0:00");
        playtimeLabel.setTextColor(Color.WHITE);
        playtimeLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        playtimeLabel.setGravity(Gravity.CENTER_HORIZONTAL);
        container.addView(playtimeLabel);

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = 80;
        params.y = 120;

        container.setOnTouchListener(new View.OnTouchListener() {
            private int ix, iy;
            private float tx, ty;
            private boolean moved;
            private long downTime;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        ix = params.x;
                        iy = params.y;
                        tx = e.getRawX();
                        ty = e.getRawY();
                        moved = false;
                        downTime = SystemClock.elapsedRealtime();
                        break;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = e.getRawX() - tx;
                        float dy = e.getRawY() - ty;
                        if (dx * dx + dy * dy > 16) moved = true;
                        params.x = ix + (int) dx;
                        params.y = iy + (int) dy;
                        wm.updateViewLayout(container, params);
                        break;
                    }
                    case MotionEvent.ACTION_UP:
                        if (!moved) {
                            long held = SystemClock.elapsedRealtime() - downTime;
                            if (held > 600) resetAll();
                            else togglePause();
                        }
                        break;
                }
                return true;
            }
        });

        wm.addView(container, params);
    }

    private void togglePause() {
        if (running) {
            accumulated += SystemClock.elapsedRealtime() - startedAt;
            running = false;
        } else {
            startedAt = SystemClock.elapsedRealtime();
            running = true;
            container.post(ticker);
        }
    }

    private void resetAll() {
        running = false;
        accumulated = 0L;
        startedAt = SystemClock.elapsedRealtime();
        mainTime.setText("0:00.0");
        for (TextView tv : splitViews) tv.setText("0:00.0");
        playtimeLabel.setText("Playtime: 0:00");
        running = true;
        container.post(ticker);
    }

    private String formatTenths(long ms) {
        long tenths = ms / 100;
        long t = tenths % 10;
        long totalS = tenths / 10;
        long s = totalS % 60;
        long m = totalS / 60;
        return String.format("%d:%02d.%d", m, s, t);
    }

    private String formatPlaytime(long ms) {
        long totalS = ms / 1000;
        long s = totalS % 60;
        long m = totalS / 60;
        return String.format("%d:%02d", m, s);
    }

    @Override
    public void onDestroy() {
        running = false;
        if (container != null) {
            container.removeCallbacks(ticker);
            if (wm != null) wm.removeView(container);
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
