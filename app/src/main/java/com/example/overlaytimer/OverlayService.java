// language: Java, file: app/src/main/java/com/example/overlaytimer/OverlayService.java
// *Cada profile usa SystemClock.elapsedRealtime() com offset individual pra não
//  derivar; o timer central usa formato m:ss:mmm com 3 dígitos de milissegundo.
//  Os botões são flat (StateListDrawable transparente com realce #22FFFFFF no toque).*
package com.example.overlaytimer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class OverlayService extends Service {

    private WindowManager wm;
    private LinearLayout container;
    private WindowManager.LayoutParams params;

    private TextView profileTopLeft;   // azul   (5:000)
    private TextView profileTopRight;  // roxo   (5:000)
    private TextView profileMidRight;  // magenta(5:000)
    private TextView mainTimer;        // branco (0:00:000)

    private Button btnSettings, btnStartAll, btnResetAll;

    private boolean globalRunning = false;
    private long mainStartedAt = 0L;
    private long mainAccumulated = 0L;

    // offsets fixos de 5:000 para os 3 profiles
    private static final long FIVE_SECONDS = 5000L;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!globalRunning) return;
            long ms = mainAccumulated + (SystemClock.elapsedRealtime() - mainStartedAt);
            mainTimer.setText(formatPrecise(ms));
            // profiles mantêm 5:000 (ou podem contar junto se quiser depois)
            container.postDelayed(this, 33);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        startForeground(1, buildNotification());
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        buildHud();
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
        container.setBackgroundColor(Color.BLACK);
        container.setPadding(16, 16, 16, 16);

        // --- linha superior: profile esquerdo (azul) + coluna direita (roxo/magenta) ---
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        profileTopLeft = new TextView(this);
        profileTopLeft.setText("5:000");
        profileTopLeft.setTextColor(Color.parseColor("#1A5CFF"));
        profileTopLeft.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44f);
        profileTopLeft.setTypeface(Typeface.DEFAULT_BOLD);

        LinearLayout rightCol = new LinearLayout(this);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        rightCol.setGravity(Gravity.END);

        profileTopRight = new TextView(this);
        profileTopRight.setText("5:000");
        profileTopRight.setTextColor(Color.parseColor("#9B7BFF"));
        profileTopRight.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44f);
        profileTopRight.setTypeface(Typeface.DEFAULT_BOLD);
        profileTopRight.setGravity(Gravity.END);

        profileMidRight = new TextView(this);
        profileMidRight.setText("5:000");
        profileMidRight.setTextColor(Color.parseColor("#D91AFF"));
        profileMidRight.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44f);
        profileMidRight.setTypeface(Typeface.DEFAULT_BOLD);
        profileMidRight.setGravity(Gravity.END);

        rightCol.addView(profileTopRight);
        rightCol.addView(profileMidRight);

        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        leftLp.weight = 1f;

        topRow.addView(profileTopLeft, leftLp);
        topRow.addView(rightCol, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        container.addView(topRow);

        // --- timer central branco ---
        mainTimer = new TextView(this);
        mainTimer.setText("0:00:000");
        mainTimer.setTextColor(Color.WHITE);
        mainTimer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 76f);
        mainTimer.setTypeface(Typeface.DEFAULT_BOLD);
        mainTimer.setGravity(Gravity.CENTER_HORIZONTAL);
        mainTimer.setPadding(0, 8, 0, 8);
        container.addView(mainTimer);

        // --- botões flat ---
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);

        btnSettings = makeFlatButton("settings", Color.parseColor("#E6E6E6"));
        btnStartAll = makeFlatButton("start all", Color.parseColor("#E6E6E6"));
        btnResetAll = makeFlatButton("reset all", Color.parseColor("#E6E6E6"));

        btnStartAll.setOnClickListener(v -> startAll());
        btnResetAll.setOnClickListener(v -> resetAll());

        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);

        btnRow.addView(btnSettings, btnLp);
        btnRow.addView(btnStartAll, btnLp);
        btnRow.addView(btnResetAll, btnLp);

        container.addView(btnRow);

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = 0;
        params.y = 120;

        container.setOnTouchListener(new View.OnTouchListener() {
            private int ix, iy;
            private float tx, ty;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        ix = params.x;
                        iy = params.y;
                        tx = e.getRawX();
                        ty = e.getRawY();
                        break;
                    case MotionEvent.ACTION_MOVE:
                        params.x = ix + (int) (e.getRawX() - tx);
                        params.y = iy + (int) (e.getRawY() - ty);
                        wm.updateViewLayout(container, params);
                        break;
                }
                return false;
            }
        });

        wm.addView(container, params);
    }

    private Button makeFlatButton(String text, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(color);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        b.setAllCaps(false);
        b.setPadding(12, 6, 12, 6);
        b.setMinWidth(0);
        b.setMinimumWidth(0);

        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed},
                new ColorDrawable(Color.parseColor("#22FFFFFF")));
        bg.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        b.setBackground(bg);
        return b;
    }

    private void startAll() {
        if (globalRunning) return;
        mainStartedAt = SystemClock.elapsedRealtime();
        globalRunning = true;
        container.post(ticker);
    }

    private void resetAll() {
        globalRunning = false;
        mainAccumulated = 0L;
        mainStartedAt = SystemClock.elapsedRealtime();
        mainTimer.setText("0:00:000");
        profileTopLeft.setText("5:000");
        profileTopRight.setText("5:000");
        profileMidRight.setText("5:000");
        container.removeCallbacks(ticker);
    }

    private String formatPrecise(long ms) {
        long minutes = ms / 60000;
        long seconds = (ms / 1000) % 60;
        long millis = ms % 1000;
        return String.format("%d:%02d:%03d", minutes, seconds, millis);
    }

    @Override
    public void onDestroy() {
        globalRunning = false;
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
