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
import android.net.Uri;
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

    private int screenW, screenH;
    private int minW, minH;
    private float sizeScale = 1.0f;

    private static final float BASE_PROFILE_SP = 44f;
    private static final float BASE_MAIN_SP = 64f;
    private static final int BASE_W_DP = 320;
    private static final int BASE_H_DP = 170;

    private final Typeface[] profileFonts = new Typeface[4];
    private final int[] profileFontId = {0, 0, 0, 0};

    private boolean pinching = false;
    private float pinchStartDist = 0f, pinchStartScale = 1.0f;

    // só direita (2) e base (4) redimensionam
    private int edgeMode = 0;
    private float edgeStartRawX = 0f, edgeStartRawY = 0f;
    private int edgeStartW = 0, edgeStartH = 0, edgeStartX = 0, edgeStartY = 0;
    private static final int EDGE_PX = 36;

    private static class TimerState {
        TextView view;
        boolean running = false;
        long startedAt = 0L;
        long accumulated = 0L;
        long lastClickAt = 0L;
        boolean countdown = false;
        long countdownFrom = 0L;
        String idleText;
        int profileIndex = 0;

        long currentMs() {
            if (!running) return accumulated;
            long el = accumulated + (SystemClock.elapsedRealtime() - startedAt);
            if (countdown) {
                long left = countdownFrom - el;
                return left < 0 ? 0 : left;
            }
            return el;
        }

        long currentMsInternal() {
            return countdown ? countdownFrom - currentMs() : currentMs();
        }
    }

    private TimerState tLeft, tTopRight, tMidRight, tMain;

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
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "com.example.overlaytimer.ACTION_FONT_PICKED".equals(intent.getAction())) {
            int profile = intent.getIntExtra("profile", -1);
            String uriStr = intent.getStringExtra("uri");
            if (profile >= 0 && uriStr != null) {
                Typeface tf = FontHelper.loadTypeface(this, Uri.parse(uriStr));
                if (tf != null) applyFontToProfile(profile, tf, 3);
            }
        }
        return START_STICKY;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        startForeground(1, buildNotification());
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        screenW = getResources().getDisplayMetrics().widthPixels;
        screenH = getResources().getDisplayMetrics().heightPixels;
        minW = dp(220);
        minH = dp(110);
        for (int i = 0; i < 4; i++) profileFonts[i] = Typeface.DEFAULT_BOLD;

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
        container.setClipChildren(true);
        container.setClipToPadding(true);

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        profileTopLeft = makeTimerView("5:000", "#1A5CFF", BASE_PROFILE_SP, 0);
        profileTopRight = makeTimerView("5:000", "#9B7BFF", BASE_PROFILE_SP, 1);
        profileMidRight = makeTimerView("5:000", "#D91AFF", BASE_PROFILE_SP, 2);

        tLeft = makeState(profileTopLeft, true, 5000L, "5:000", 0);
        tTopRight = makeState(profileTopRight, true, 5000L, "5:000", 1);
        tMidRight = makeState(profileMidRight, true, 5000L, "5:000", 2);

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

        mainTimer = makeTimerView("0:00:000", "#FFFFFF", BASE_MAIN_SP, 3);
        tMain = makeState(mainTimer, false, 0L, "0:00:000", 3);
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

        int initialW = dp(BASE_W_DP);
        int initialH = dp(BASE_H_DP);

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        params = new WindowManager.LayoutParams(
                initialW,
                initialH,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = Math.max(0, (screenW - initialW) / 2);
        params.y = Math.max(dp(40), (int) (screenH * 0.15f));

        container.setOnTouchListener(new View.OnTouchListener() {
            private int ix, iy;
            private float tx, ty;
            private boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                int action = e.getActionMasked();

                // PINÇA: redimensiona mantendo o canto superior esquerdo fixo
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
                            float newScale = clamp(pinchStartScale * factor, 0.5f, 1.8f);
                            applyCornerSize(newScale);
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
                        edgeMode = detectEdge(v, e);
                        if (edgeMode != 0) {
                            edgeStartRawX = e.getRawX();
                            edgeStartRawY = e.getRawY();
                            edgeStartW = params.width > 0 ? params.width : v.getWidth();
                            edgeStartH = params.height > 0 ? params.height : v.getHeight();
                            edgeStartX = params.x;
                            edgeStartY = params.y;
                            return true;
                        }
                        return false;
                    case MotionEvent.ACTION_MOVE: {
                        if (edgeMode != 0) {
                            handleEdgeResize(e);
                            return true;
                        }
                        float dx = e.getRawX() - tx;
                        float dy = e.getRawY() - ty;
                        if (!dragging && dx * dx + dy * dy > 16 * 16) dragging = true;
                        if (dragging) {
                            params.x = ix + (int) dx;
                            params.y = iy + (int) dy;
                            clampPosition();
                            wm.updateViewLayout(container, params);
                            return true;
                        }
                        return false;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        edgeMode = 0;
                        break;
                }
                return false;
            }
        });

        wm.addView(container, params);
        container.post(this::updateUiScale);
    }

    // Só DIREITA (2) e BASE (4) redimensionam. ESQUERDA e TOPO retornam 0.
    private int detectEdge(View v, MotionEvent e) {
        float x = e.getX(), y = e.getY();
        int w = v.getWidth(), h = v.getHeight();
        if (x >= w - EDGE_PX && x > EDGE_PX) return 2;
        if (y >= h - EDGE_PX && y > EDGE_PX) return 4;
        return 0;
    }

    private void handleEdgeResize(MotionEvent e) {
        int dx = (int) (e.getRawX() - edgeStartRawX);
        int dy = (int) (e.getRawY() - edgeStartRawY);

        int w = edgeStartW;
        int h = edgeStartH;
        int x = edgeStartX;
        int y = edgeStartY;

        if (edgeMode == 2) {
            w = Math.max(minW, Math.min(screenW - x, edgeStartW + dx));
        } else if (edgeMode == 4) {
            h = Math.max(minH, Math.min(screenH - y, edgeStartH + dy));
        }

        params.x = x;
        params.y = y;
        params.width = w;
        params.height = h;

        sizeScale = clamp(w / (float) dp(BASE_W_DP), 0.5f, 1.8f);
        updateUiScale();
        wm.updateViewLayout(container, params);
    }

    private void applyCornerSize(float newScale) {
        sizeScale = clamp(newScale, 0.5f, 1.8f);
        int newW = Math.max(minW, Math.min(screenW - params.x, Math.round(dp(BASE_W_DP) * sizeScale)));
        int newH = Math.max(minH, Math.min(screenH - params.y, Math.round(dp(BASE_H_DP) * sizeScale)));
        params.width = newW;
        params.height = newH;
        updateUiScale();
        wm.updateViewLayout(container, params);
    }

    private void updateUiScale() {
        if (container == null || mainTimer == null) return;

        float w = params.width > 0 ? params.width : container.getWidth();
        float h = params.height > 0 ? params.height : container.getHeight();
        if (w <= 0) w = dp(BASE_W_DP);
        if (h <= 0) h = dp(BASE_H_DP);

        // escala proporcional à largura e altura da janela
        float scaleW = w / (float) dp(BASE_W_DP);
        float scaleH = h / (float) dp(BASE_H_DP);
        sizeScale = clamp(Math.min(scaleW, scaleH), 0.45f, 1.8f);

        int padH = Math.max(dp(4), Math.round(dp(10) * sizeScale));
        int padV = Math.max(dp(3), Math.round(dp(8) * sizeScale));
        container.setPadding(padH, padV, padH, padV);

        profileTopLeft.setTextSize(TypedValue.COMPLEX_UNIT_SP, BASE_PROFILE_SP * sizeScale);
        profileTopRight.setTextSize(TypedValue.COMPLEX_UNIT_SP, BASE_PROFILE_SP * sizeScale);
        profileMidRight.setTextSize(TypedValue.COMPLEX_UNIT_SP, BASE_PROFILE_SP * sizeScale);
        mainTimer.setTextSize(TypedValue.COMPLEX_UNIT_SP, BASE_MAIN_SP * sizeScale);

        float btnSp = 14f * Math.max(0.65f, sizeScale);
        btnSettings.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnSp);
        btnStartAll.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnSp);
        btnStopAll.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnSp);
        btnResetAll.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnSp);

        int btnPadH = Math.max(dp(2), Math.round(dp(6) * sizeScale));
        int btnPadV = Math.max(dp(1), Math.round(dp(2) * sizeScale));
        btnSettings.setPadding(btnPadH, btnPadV, btnPadH, btnPadV);
        btnStartAll.setPadding(btnPadH, btnPadV, btnPadH, btnPadV);
        btnStopAll.setPadding(btnPadH, btnPadV, btnPadH, btnPadV);
        btnResetAll.setPadding(btnPadH, btnPadV, btnPadH, btnPadV);
    }

    private void clampPosition() {
        int w = (params.width <= 0) ? container.getWidth() : params.width;
        int h = (params.height <= 0) ? container.getHeight() : params.height;
        params.x = clampInt(params.x, 0, Math.max(0, screenW - w));
        params.y = clampInt(params.y, 0, Math.max(0, screenH - h));
    }

    private TextView makeTimerView(String initial, String colorHex, float spSize, int profileIndex) {
        TextView tv = new TextView(this);
        tv.setText(initial);
        tv.setTextColor(Color.parseColor(colorHex));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, spSize);
        tv.setTypeface(profileFonts[profileIndex]);
        tv.setSingleLine(true);
        tv.setMaxLines(1);
        tv.setIncludeFontPadding(false);
        tv.setClickable(true);
        tv.setFocusable(true);
        return tv;
    }

    private TimerState makeState(TextView tv, boolean countdown, long fromMs, String idle, int profileIndex) {
        TimerState s = new TimerState();
        s.view = tv;
        s.countdown = countdown;
        s.countdownFrom = fromMs;
        s.idleText = idle;
        s.profileIndex = profileIndex;
        s.view.setOnClickListener(v -> onTimerClick(s));
        return s;
    }

    private void applyFontToProfile(int profileIndex, Typeface tf, int fontId) {
        profileFonts[profileIndex] = tf;
        profileFontId[profileIndex] = fontId;
        switch (profileIndex) {
            case 0: profileTopLeft.setTypeface(tf); break;
            case 1: profileTopRight.setTypeface(tf); break;
            case 2: profileMidRight.setTypeface(tf); break;
            case 3: mainTimer.setTypeface(tf); break;
        }
        updateUiScale();
    }

    private void showProfileFontMenu(View anchor) {
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setBackgroundColor(isWhiteTheme ? Color.WHITE : Color.BLACK);
        menu.setMinimumWidth(dp(200));

        String[] profiles = {"Profile Azul (esq)", "Profile Roxo (dir cima)", "Profile Magenta (dir baixo)", "Cronômetro Principal"};
        for (int i = 0; i < profiles.length; i++) {
            final int idx = i;
            addMenuItem(menu, profiles[i], false, v -> {
                activePopup.dismiss();
                showFontPickerFor(idx, anchor);
            });
        }

        activePopup = new PopupWindow(menu, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    private void showFontPickerFor(int profileIndex, View anchor) {
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setBackgroundColor(isWhiteTheme ? Color.WHITE : Color.BLACK);
        menu.setMinimumWidth(dp(190));

        addMenuItem(menu, "System Default", profileFontId[profileIndex] == 0, v -> {
            applyFontToProfile(profileIndex, Typeface.DEFAULT_BOLD, 0);
            activePopup.dismiss();
        });
        addMenuItem(menu, "Monospace", profileFontId[profileIndex] == 1, v -> {
            applyFontToProfile(profileIndex, Typeface.MONOSPACE, 1);
            activePopup.dismiss();
        });
        addMenuItem(menu, "Serif", profileFontId[profileIndex] == 2, v -> {
            applyFontToProfile(profileIndex, Typeface.SERIF, 2);
            activePopup.dismiss();
        });
        addMenuItem(menu, "Load .ttf/.otf...", profileFontId[profileIndex] == 3, v -> {
            activePopup.dismiss();
            Intent launch = new Intent(this, MainActivity.class);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            launch.putExtra("pickFontProfile", profileIndex);
            startActivity(launch);
        });

        activePopup = new PopupWindow(menu, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    private float dist(MotionEvent e) {
        float dx = e.getX(0) - e.getX(1);
        float dy = e.getY(0) - e.getY(1);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private float clamp(float v, float min, float max) { return Math.max(min, Math.min(max, v)); }
    private int clampInt(int v, int min, int max) { return Math.max(min, Math.min(max, v)); }

    private void onTimerClick(TimerState s) {
        long now = SystemClock.elapsedRealtime();
        if (now - s.lastClickAt < 300) {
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

    private void updateTimerView(TimerState s, boolean countdown) {
        long ms = s.currentMs();
        s.view.setText(countdown ? formatThree(ms) : formatPrecise(ms));
    }

    private void startAll() {
        long now = SystemClock.elapsedRealtime();
        for (TimerState s : new TimerState[]{tLeft, tTopRight, tMidRight, tMain}) {
            if (!s.running) { s.startedAt = now; s.running = true; }
        }
    }

    private void stopAll() {
        for (TimerState s : new TimerState[]{tLeft, tTopRight, tMidRight, tMain}) {
            if (s.running) { s.accumulated = s.currentMsInternal(); s.running = false; }
        }
    }

    private void resetAll() {
        for (TimerState s : new TimerState[]{tLeft, tTopRight, tMidRight, tMain}) {
            s.running = false; s.accumulated = 0L;
            s.startedAt = SystemClock.elapsedRealtime();
            s.view.setText(s.countdown ? "5:000" : "0:00:000");
        }
    }

    private Button makeFlatButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.parseColor("#E6E6E6"));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setSingleLine(true);
        b.setIncludeFontPadding(false);

        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(Color.parseColor("#22FFFFFF")));
        bg.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        b.setBackground(bg);
        return b;
    }

    @SuppressWarnings("deprecation")
    private void showSettingsMenu(View anchor) {
        if (activePopup != null && activePopup.isShowing()) { activePopup.dismiss(); return; }

        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setBackgroundColor(isWhiteTheme ? Color.WHITE : Color.BLACK);
        menu.setMinimumWidth(dp(180));

        addMenuItem(menu, "Change theme", false, v -> { isWhiteTheme = !isWhiteTheme; activePopup.dismiss(); showSettingsMenu(anchor); });
        addMenuItem(menu, "Background color", false, v -> { activePopup.dismiss(); showBgColorPicker(anchor); });
        addMenuItem(menu, "Size", false, v -> { activePopup.dismiss(); showSizeSubmenu(anchor); });
        addMenuItem(menu, "Custom Font (Profile)", false, v -> { activePopup.dismiss(); showProfileFontMenu(anchor); });
        addMenuItem(menu, "Reset Position", false, v -> {
            params.x = Math.max(0, (screenW - params.width) / 2);
            params.y = Math.max(dp(40), (int) (screenH * 0.15f));
            clampPosition(); wm.updateViewLayout(container, params); activePopup.dismiss();
        });
        addMenuItem(menu, "Stop All", false, v -> { activePopup.dismiss(); stopAll(); });
        addMenuItem(menu, "Exit", false, v -> { activePopup.dismiss(); stopSelf(); });

        activePopup = new PopupWindow(menu, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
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
        float[] scales = {0.65f, 0.8f, 1.0f, 1.3f};
        for (int i = 0; i < labels.length; i++) {
            final float sc = scales[i];
            boolean selected = Math.abs(sizeScale - sc) < 0.04f;
            addMenuItem(menu, labels[i], selected, v -> { applyCornerSize(sc); activePopup.dismiss(); });
        }
        activePopup = new PopupWindow(menu, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    private void addMenuItem(LinearLayout parent, String label, boolean selected, View.OnClickListener onClick) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        tv.setPadding(dp(14), dp(10), dp(14), dp(10));
        if (selected) { tv.setBackgroundColor(HIGHLIGHT_BLUE); tv.setTextColor(Color.WHITE); }
        else { tv.setBackgroundColor(isWhiteTheme ? Color.WHITE : Color.BLACK); tv.setTextColor(isWhiteTheme ? Color.BLACK : Color.WHITE); }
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

        int[] palette = { Color.BLACK, Color.parseColor("#1C031C"), Color.parseColor("#2B1B4F"), Color.parseColor("#102A43"), Color.parseColor("#3B0B0B"), Color.WHITE };
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, dp(8));
        for (int c : palette) {
            View swatch = new View(this);
            swatch.setBackgroundColor(c);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(28), dp(28));
            lp.setMargins(dp(4), 0, dp(4), 0);
            swatch.setLayoutParams(lp);
            swatch.setOnClickListener(v -> { hudBgColor = c; container.setBackgroundColor(c); activePopup.dismiss(); });
            row.addView(swatch);
        }
        box.addView(row);

        SeekBar sb = new SeekBar(this);
        sb.setMax(255); sb.setProgress(Color.alpha(hudBgColor));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                hudBgColor = Color.argb(p, Color.red(hudBgColor), Color.green(hudBgColor), Color.blue(hudBgColor));
                container.setBackgroundColor(hudBgColor);
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        box.addView(sb);

        activePopup = new PopupWindow(box, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    private int dp(int v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    private String formatThree(long ms) {
        long minutes = ms / 60000, seconds = (ms / 1000) % 60, millis = ms % 1000;
        if (minutes > 0) return String.format("%d:%02d:%03d", minutes, seconds, millis);
        return String.format("%d:%03d", seconds, millis);
    }

    private String formatPrecise(long ms) {
        long minutes = ms / 60000, seconds = (ms / 1000) % 60, millis = ms % 1000;
        return String.format("%d:%02d:%03d", minutes, seconds, millis);
    }

    @Override public void onDestroy() {
        if (container != null) { container.removeCallbacks(ticker); if (wm != null) wm.removeView(container); }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
