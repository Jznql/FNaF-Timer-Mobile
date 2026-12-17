package com.example.overlaytimer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

public class OverlayService extends Service {
    private WindowManager wm;
    private TextView bubble;
    private WindowManager.LayoutParams params;
    private boolean running = true;
    private long startedAt, accumulated;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!running) return;
            long ms = accumulated + (SystemClock.elapsedRealtime() - startedAt);
            bubble.setText(format(ms));
            bubble.postDelayed(this, 33);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        startForeground(1, buildNotification());
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        addBubble();
        startedAt = SystemClock.elapsedRealtime();
        bubble.post(ticker);
    }

    private Notification buildNotification() {
        String ch = "overlay_timer";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(ch, "Timer", NotificationManager.IMPORTANCE_LOW));
            return new Notification.Builder(this, ch)
                    .setContentTitle("Cronometro ativo")
                    .setSmallIcon(android.R.drawable.ic_menu_recent_history).build();
        }
        return new Notification.Builder(this)
                .setContentTitle("Cronometro ativo")
                .setSmallIcon(android.R.drawable.ic_menu_recent_history).build();
    }

    @SuppressWarnings("deprecation")
    private void addBubble() {
        bubble = new TextView(this);
        bubble.setText("0:00.0");
        bubble.setTextColor(Color.parseColor("#22FF22"));
        bubble.setTextSize(TypedValue.COMPLEX_UNIT_SP, 40f);
        bubble.setShadowLayer(6f, 0f, 0f, Color.BLACK);
        bubble.setPadding(24, 8, 24, 8);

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
        params.x = 100; params.y = 100;

        bubble.setOnTouchListener(new View.OnTouchListener() {
            private int ix, iy; private float tx, ty; private boolean moved;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        ix = params.x; iy = params.y;
                        tx = e.getRawX(); ty = e.getRawY(); moved = false; break;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = e.getRawX() - tx, dy = e.getRawY() - ty;
                        if (dx * dx + dy * dy > 16) moved = true;
                        params.x = ix + (int) dx; params.y = iy + (int) dy;
                        wm.updateViewLayout(bubble, params); break;
                    }
                    case MotionEvent.ACTION_UP:
                        if (!moved) togglePause(); break;
                }
                return true;
            }
        });
        wm.addView(bubble, params);
    }

    private void togglePause() {
        if (running) { accumulated += SystemClock.elapsedRealtime() - startedAt; running = false; }
        else { startedAt = SystemClock.elapsedRealtime(); running = true; bubble.post(ticker); }
    }

    private String format(long ms) {
        long tenths = ms / 100, t = tenths % 10;
        long totalS = tenths / 10, s = totalS % 60, m = totalS / 60;
        return String.format("%d:%02d.%d", m, s, t);
    }

    @Override public void onDestroy() {
        running = false;
        if (bubble != null) { bubble.removeCallbacks(ticker); if (wm != null) wm.removeView(bubble); }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
        }
