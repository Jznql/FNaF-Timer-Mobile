// language: Java, file: app/src/main/java/com/example/overlaytimer/OverlayService.java
// *Os 3 profiles contam 5,000s (5s + 3 dígitos de milissegundo) e o main conta subindo.
//  Toque simples pausa/retoma; duplo toque (<300ms) ZERA o timer (não reinicia).
//  Pinça com dois dedos no bloco reduz/aumenta a escala; arrastar a borda esquerda
//  ou a borda inferior redimensiona largura/altura da janela.*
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
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.SeekBar;
import android.widget.TextView;

public class OverlayService extends Service {

    private WindowManager wm;
    private LinearLayout container;
    private WindowManager.LayoutParams params;

    private TextView profileTopLeft, profileTopRight, profileMidRight, mainTimer;
    private Button btnSettings, btnStartAll, btnStopAll, btnResetAll;

    private boolean isWhiteTheme = true;
    private int hudBgColor = Color.BLACK;
    private PopupWindow activePopup;
    private static final int HIGHLIGHT_BLUE = Color.parseColor("#1A73E8");

    private static class TimerState {
        TextView view;
        boolean running = false;
        long startedAt = 0L;
        long accumulated = 0L;
        long lastClickAt = 0L;
        boolean countdown = false;
        long countdownFrom = 0L;
        String idleText;
    }

    private TimerState tLeft, tTopRight, tMidRight, tMain;

    // escala do conteúdo (fonte/altura) e tamanho de janela (px)
    private float sizeScale = 1.0f;
    private int winWidthPx = 0;   // 0 = MATCH_PARENT
    private int winHeightPx = 0;  // 0 = WRAP_CONTENT

    // pinça / resize
    private boolean pinching = false;
    private float pinchStartDist = 0f;
    private float pinchStartScale = 1.0f;
    private boolean resizingLeft = false, resizingBottom = false;
    private float resizeStartRawX = 0f, resizeStartRawY = 0f;
    private int resizeStartW = 0, resizeStartH = 0, resizeStartX = 0;
    private static final int EDGE_PX = 36;
    private static final int MIN_W = 260, MIN_H = 140;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateTimerView(tLeft, true);
            updateTimerView(tTopRight, true);
            updateTimerView(tMidRight, true);
            updateTimerView(tMain, false);
            container.postDelayed(this, 33);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        startForeground(1, buildNotification());
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        buildHud();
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
        container.setBackgroundColor(hudBgColor);
        container.setPadding(16, 16, 16, 16);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        profileTopLeft = makeTimerView("5:000", "#1A5CFF", 44f);
        profileTopRight = makeTimerView("5:000", "#9B7BFF", 44f);
        profileMidRight = makeTimerView("5:000", "#D91AFF", 44f);

        tLeft = makeState(profileTopLeft, true, 5000L, "5:000");
        tTopRight = makeState(profileTopRight, true, 5000L, "5:000");
        tMidRight = makeState(profileMidRight, true, 5000L, "5:000");

        LinearLayout rightCol = new LinearLayout(this);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        rightCol.setGravity(Gravity.END);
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

        mainTimer = makeTimerView("0:00:000", "#FFFFFF", 76f);
        mainTimer.setPadding(0, 8, 0, 8);
        tMain = makeState(mainTimer, false, 0L, "0:00:000");
        container.addView(mainTimer);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);

        btnSettings = makeFlatButton("settings");
        btnStartAll = makeFlatButton("start all");
        btnStopAll = makeFlatButton("stop all");
        btnResetAll = makeFlatButton("reset all");

        btnSettings.setOnClickListener(v -> showSettingsMenu(v));
        btnStartAll.setOnClickListener(v -> startAll());
        btnStopAll.setOnClickListener(v -> stopAll());
        btnResetAll.setOnClickListener(v -> resetAll());

        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        btnRow.addView(btnSettings, btnLp);
        btnRow.addView(btnStartAll, btnLp);
        btnRow.addView(btnStopAll, btnLp);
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
            private boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                int action = e.getActionMasked();

                // PINÇA (2 dedos): ajusta escala do conteúdo
                if (e.getPointerCount() == 2) {
                    if (action == MotionEvent.ACTION_POINTER_DOWN) {
                        pinching = true;
                        pinchStartDist = dist(e);
                        pinchStartScale = sizeScale;
                        return true;
                    } else if (action == MotionEvent.ACTION_MOVE && pinching) {
                        float d = dist(e);
                        if (pinchStartDist > 1f) {
                            float factor = d / pinchStartDist;
                            float newScale = clamp(pinchStartScale * factor, 0.5f, 2.0f);
                            if (Math.abs(newScale - sizeScale) > 0.02f) {
                                sizeScale = newScale;
                                applySize();
                            }
                        }
                        return true;
                    } else if (action == MotionEvent.ACTION_POINTER_UP) {
                        pinching = false;
                        return true;
                    }
                }

                switch (action) {
                    case MotionEvent.ACTION_DOWN:
                        ix = params.x; iy = params.y;
                        tx = e.getRawX(); ty = e.getRawY();
                        dragging = false;
                        // checa se pegou na borda esquerda ou inferior
                        resizingLeft = e.getX() <= EDGE_PX;
                        resizingBottom = e.getY() >= v.getHeight() - EDGE_PX;
                        if (resizingLeft || resizingBottom) {
                            resizeStartRawX = e.getRawX();
                            resizeStartRawY = e.getRawY();
                            resizeStartW = (params.width <= 0) ? v.getWidth() : params.width;
                            resizeStartH = (params.height <= 0) ? v.getHeight() : params.height;
                            resizeStartX = params.x;
                            return true;
                        }
                        return false;
                    case MotionEvent.ACTION_MOVE: {
                        float dx = e.getRawX() - tx;
                        float dy = e.getRawY() - ty;

                        if (resizingLeft) {
                            int delta = (int) (e.getRawX() - resizeStartRawX);
                            int newW = Math.max(MIN_W, resizeStartW - delta);
                            int actualDelta = resizeStartW - newW;
                            params.width = newW;
                            params.x = resizeStartX + actualDelta;
                            wm.updateViewLayout(container, params);
                            return true;
                        }
                        if (resizingBottom) {
                            int delta = (int) (e.getRawY() - resizeStartRawY);
                            int newH = Math.max(MIN_H, resizeStartH + delta);
                            params.height = newH;
                            wm.updateViewLayout(container, params);
                            return true;
                        }

                        if (!dragging && dx * dx + dy * dy > 16 * 16) dragging = true;
                        if (dragging) {
                            params.x = ix + (int) dx;
                            params.y = iy + (int) dy;
                            wm.updateViewLayout(container, params);
                            return true;
                        }
                        return false;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        resizingLeft = false;
                        resizingBottom = false;
                        break;
                }
                return false;
            }
        });

        wm.addView(container, params);
    }

    private float dist(MotionEvent e) {
        float dx = e.getX(0) - e.getX(1);
        float dy = e.getY(0) - e.getY(1);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    private TextView makeTimerView(String initial, String colorHex, float spSize) {
        TextView tv = new TextView(this);
        tv.setText(initial);
        tv.setTextColor(Color.parseColor(colorHex));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, spSize * sizeScale);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setClickable(true);
        tv.setFocusable(true);
        return tv;
    }

    private TimerState makeState(TextView tv, boolean countdown, long fromMs, String idle) {
        TimerState s = new TimerState();
        s.view = tv;
        s.countdown = countdown;
        s.countdownFrom = fromMs;
        s.idleText = idle;
        s.view.setOnClickListener(v -> onTimerClick(s));
        return s;
    }

    private void onTimerClick(TimerState s) {
        long now = SystemClock.elapsedRealtime();
        if (now - s.lastClickAt < 300) {
            // DUPLO CLIQUE -> zera (não reinicia)
            s.running = false;
            s.accumulated = 0L;
            s.startedAt = now;
            s.lastClickAt = 0L;
            s.view.setText(s.countdown ? formatThree(s.countdownFrom) : "0:00:000");
            return;
        }
        s.lastClickAt = now;

        if (s.running) {
            s.accumulated = s.currentMsInternal();
            s.running = false;
        } else {
            s.startedAt = now;
            s.running = true;
        }
    }

    private long currentMsInternal(TimerState s) {
        return s.countdown ? s.countdownFrom - s.currentMs(s) : s.currentMs(s);
    }

    private long currentMs(TimerState s) {
        if (!s.running) return s.accumulated;
        long el = s.accumulated + (SystemClock.elapsedRealtime() - s.startedAt);
        if (s.countdown) {
            long left = s.countdownFrom - el;
            return left < 0 ? 0 : left;
        }
        return el;
    }

    private void updateTimerView(TimerState s, boolean countdown) {
        long ms = s.currentMs(s);
        if (s.running) {
            s.view.setText(countdown ? formatThree(ms) : formatPrecise(ms));
        } else {
            s.view.setText(countdown ? formatThree(ms) : formatPrecise(ms));
        }
    }

    private void startAll() {
        long now = SystemClock.elapsedRealtime();
        for (TimerState s : new TimerState[]{tLeft, tTopRight, tMidRight, tMain}) {
            if (!s.running) {
                s.startedAt = now;
                s.running = true;
            }
        }
    }

    private void stopAll() {
        for (TimerState s : new TimerState[]{tLeft, tTopRight, tMidRight, tMain}) {
            if (s.running) {
                s.accumulated = currentMsInternal(s);
                s.running = false;
            }
        }
    }

    private void resetAll() {
        for (TimerState s : new TimerState[]{tLeft, tTopRight, tMidRight, tMain}) {
            s.running = false;
            s.accumulated = 0L;
            s.startedAt = SystemClock.elapsedRealtime();
            s.view.setText(s.countdown ? "5:000" : "0:00:000");
        }
    }

    private Button makeFlatButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.parseColor("#E6E6E6"));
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

    // --- MENU SETTINGS ---
    @SuppressWarnings("deprecation")
    private void showSettingsMenu(View anchor) {
        if (activePopup != null && activePopup.isShowing()) {
            activePopup.dismiss();
            return;
        }

        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setBackgroundColor(isWhiteTheme ? Color.WHITE : Color.BLACK);
        menu.setMinimumWidth(dp(180));
        menu.setPadding(1, 1, 1, 1);

        addMenuItem(menu, "Change theme", false, v -> {
            isWhiteTheme = !isWhiteTheme;
            activePopup.dismiss();
            showSettingsMenu(anchor);
        });

        addMenuItem(menu, "Background color", false, v -> {
            activePopup.dismiss();
            showBgColorPicker(anchor);
        });

        addMenuItem(menu, "Size", false, v -> {
            activePopup.dismiss();
            showSizeSubmenu(anchor);
        });

        addMenuItem(menu, "Reset Position", false, v -> {
            params.x = 0;
            params.y = 120;
            wm.updateViewLayout(container, params);
            activePopup.dismiss();
        });

        addMenuItem(menu, "Stop All", false, v -> {
            activePopup.dismiss();
            stopAll();
        });

        addMenuItem(menu, "Exit", false, v -> {
            activePopup.dismiss();
            stopSelf();
        });

        activePopup = new PopupWindow(menu,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    @SuppressWarnings("deprecation")
    private void showSizeSubmenu(View anchor) {
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setBackgroundColor(isWhiteTheme ? Color.WHITE : Color.BLACK);
        menu.setMinimumWidth(dp(140));

        String[] labels = {"Tiny", "Small", "Default", "Large"};
        float[] scales = {0.7f, 0.85f, 1.0f, 1.25f};
        for (int i = 0; i < labels.length; i++) {
            final float sc = scales[i];
            boolean selected = Math.abs(sizeScale - sc) < 0.02f;
            addMenuItem(menu, labels[i], selected, v -> {
                sizeScale = sc;
                applySize();
                activePopup.dismiss();
            });
        }

        activePopup = new PopupWindow(menu,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    private void applySize() {
        profileTopLeft.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44f * sizeScale);
        profileTopRight.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44f * sizeScale);
        profileMidRight.setTextSize(TypedValue.COMPLEX_UNIT_SP, 44f * sizeScale);
        mainTimer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 76f * sizeScale);
    }

    private void addMenuItem(LinearLayout parent, String label, boolean selected, View.OnClickListener onClick) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        tv.setPadding(dp(14), dp(10), dp(14), dp(10));
        if (selected) {
            tv.setBackgroundColor(HIGHLIGHT_BLUE);
            tv.setTextColor(Color.WHITE);
        } else {
            tv.setBackgroundColor(isWhiteTheme ? Color.WHITE : Color.BLACK);
            tv.setTextColor(isWhiteTheme ? Color.BLACK : Color.WHITE);
        }
        tv.setOnClickListener(onClick);
        parent.addView(tv);
    }

    @SuppressWarnings("deprecation")
    private void showBgColorPicker(View anchor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(isWhiteTheme ? Color.WHITE : Color.BLACK);
        box.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView title = new TextView(this);
        title.setText("Background color");
        title.setTextColor(isWhiteTheme ? Color.BLACK : Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        box.addView(title);

        int[] palette = {
                Color.BLACK, Color.parseColor("#1C031C"), Color.parseColor("#2B1B4F"),
                Color.parseColor("#102A43"), Color.parseColor("#3B0B0B"), Color.WHITE
        };
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, dp(8));
        for (int c : palette) {
            View swatch = new View(this);
            swatch.setBackgroundColor(c);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(28), dp(28));
            lp.setMargins(dp(4), 0, dp(4), 0);
            swatch.setLayoutParams(lp);
            swatch.setOnClickListener(v -> {
                hudBgColor = c;
                container.setBackgroundColor(c);
                activePopup.dismiss();
            });
            row.addView(swatch);
        }
        box.addView(row);

        SeekBar sb = new SeekBar(this);
        sb.setMax(255);
        sb.setProgress(Color.alpha(hudBgColor));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                hudBgColor = Color.argb(p, Color.red(hudBgColor), Color.green(hudBgColor), Color.blue(hudBgColor));
                container.setBackgroundColor(hudBgColor);
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        box.addView(sb);

        activePopup = new PopupWindow(box,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private String formatThree(long ms) {
        long minutes = ms / 60000;
        long seconds = (ms / 1000) % 60;
        long millis = ms % 1000;
        if (minutes > 0) return String.format("%d:%02d:%03d", minutes, seconds, millis);
        return String.format("%d:%03d", seconds, millis);
    }

    private String formatPrecise(long ms) {
        long minutes = ms / 60000;
        long seconds = (ms / 1000) % 60;
        long millis = ms % 1000;
        return String.format("%d:%02d:%03d", minutes, seconds, millis);
    }

    @Override
    public void onDestroy() {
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
