// language: Java, file: app/src/main/java/com/example/overlaytimer/OverlayService.java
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

    private int screenW, screenH;
    private int minW, minH;
    private float sizeScale = 1.0f;

    private static final float BASE_PROFILE_SP = 44f;
    private static final float BASE_MAIN_SP = 76f;

    // fontes por profile: 0=Azul, 1=Roxo, 2=Magenta, 3=Principal
    private final Typeface[] profileFonts = new Typeface[4];
    private final int[] profileFontId = {0, 0, 0, 0}; // 0=system, 1=mono, 2=serif, 3=custom

    private boolean pinching = false;
    private float pinchStartDist = 0f, pinchStartScale = 1.0f;
    private int edgeMode = 0;
    private float edgeStartRawX = 0f, edgeStartRawY = 0f;
    private int edgeStartW = 0, edgeStartH = 0, edgeStartX = 0, edgeStartY = 0;
    private static final int EDGE_PX = 32;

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
    public void onCreate() {
        super.onCreate();
        startForeground(1, buildNotification());
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        screenW = getResources().getDisplayMetrics().widthPixels;
        screenH = getResources().getDisplayMetrics().heightPixels;
        minW = dp(220);
        minH = dp(140);

        // fontes iniciais = padrão do sistema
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
        container.setPadding(dp(12), dp(10), dp(12), dp(10));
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
        mainTimer.setPadding(0, dp(4), 0, dp(4));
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

        int initialW = Math.min(Math.max(dp(260), (int) (screenW * 0.72f)), dp(360));

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        params = new WindowManager.LayoutParams(
                initialW,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = Math.max(0, (screenW - initialW) / 2);
        params.y = Math.max(dp(40), (int) (screenH * 0.18f));

        container.setOnTouchListener(new View.OnTouchListener() {
            private int ix, iy;
            private float tx, ty;
            private boolean dragging;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                int action = e.getActionMasked();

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
                            float newScale = clamp(pinchStartScale * factor, 0.55f, 1.6f);
                            applyWindowSizeFromScale(newScale);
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
                            edgeStartW = currentW(v);
                            edgeStartH = currentH(v);
                            edgeStartX = params.x;
                            edgeStartY = params.y;
                            return true;
                        }
                        return false;
                    case MotionEvent.ACTION_MOVE: {
                        if (edgeMode != 0) {
                            handleEdgeResize(v, e);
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
    }

    private TextView makeTimerView(String initial, String colorHex, float spSize, int profileIndex) {
        TextView tv = new TextView(this);
        tv.setText(initial);
        tv.setTextColor(Color.parseColor(colorHex));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, spSize * sizeScale);
        tv.setTypeface(profileFonts[profileIndex]);
        tv.setSingleLine(true);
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

    // --- FONTES POR PROFILE ---
    private void applyFontToProfile(int profileIndex, Typeface tf, int fontId) {
        profileFonts[profileIndex] = tf;
        profileFontId[profileIndex] = fontId;
        switch (profileIndex) {
            case 0: profileTopLeft.setTypeface(tf); break;
            case 1: profileTopRight.setTypeface(tf); break;
            case 2: profileMidRight.setTypeface(tf); break;
            case 3: mainTimer.setTypeface(tf); break;
        }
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
            openFontPicker(profileIndex);
        });

        activePopup = new PopupWindow(menu, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    private void openFontPicker(int profileIndex) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"font/ttf", "font/otf", "application/x-font-ttf", "application/octet-stream"});
        i.setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);

        pendingFontProfile = profileIndex;
        try {
            startActivityForResult(i, 5001);
        } catch (Exception ex) {
            // fallback sem filtro de MIME
            Intent i2 = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i2.addCategory(Intent.CATEGORY_OPENABLE);
            i2.setType("*/*");
            i2.setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivityForResult(i2, 5001);
        }
    }

    private int pendingFontProfile = -1;

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 5001 && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Typeface tf = FontHelper.loadTypeface(this, data.getData());
            if (tf != null && pendingFontProfile >= 0) {
                applyFontToProfile(pendingFontProfile, tf, 3);
            }
            pendingFontProfile = -1;
        }
    }

    private int currentW(View v) { return (params.width <= 0) ? v.getWidth() : params.width; }
    private int currentH(View v) { return (params.height <= 0) ? v.getHeight() : params.height; }

    private int detectEdge(View v, MotionEvent e) {
        float x = e.getX(), y = e.getY();
        int w = v.getWidth(), h = v.getHeight();
        if (x <= EDGE_PX && x < w - EDGE_PX) return 1;
        if (x >= w - EDGE_PX && x > EDGE_PX) return 2;
        if (y <= EDGE_PX && y < h - EDGE_PX) return 3;
        if (y >= h - EDGE_PX && y > EDGE_PX) return 4;
        return 0;
    }

    private void handleEdgeResize(View v, MotionEvent e) {
        int dx = (int) (e.getRawX() - edgeStartRawX);
        int dy = (int) (e.getRawY() - edgeStartRawY);
        int w = edgeStartW, h = edgeStartH, x = edgeStartX, y = edgeStartY;

        if (edgeMode == 1) {
            int newW = Math.max(minW, Math.min(screenW, w - dx));
            int delta = w - newW;
            x = edgeStartX + delta; w = newW;
        } else if (edgeMode == 2) {
            w = Math.max(minW, Math.min(screenW - x, w + dx));
        } else if (edgeMode == 3) {
            int newH = Math.max(minH, Math.min(screenH, h - dy));
            int delta = h - newH;
            y = edgeStartY + delta; h = newH;
        } else if (edgeMode == 4) {
            h = Math.max(minH, Math.min(screenH - y, h + dy));
        }

        if (x < 0) { w += x; x = 0; }
        if (y < 0) { h += y; y = 0; }
        if (x + w > screenW) w = screenW - x;
        if (y + h > screenH) h = screenH - y;

        params.x = x; params.y = y; params.width = w; params.height = h;

        float scaleFromW = clamp((float) w / dp(320), 0.5f, 1.5f);
        if (Math.abs(scaleFromW - sizeScale) > 0.02f) {
            sizeScale = scaleFromW;
            applyTextScale();
        }
        wm.updateViewLayout(container, params);
    }

    private void applyWindowSizeFromScale(float newScale) {
        sizeScale = newScale;
        int baseW = dp(320), baseH = dp(190);
        int newW = Math.max(minW, Math.min(screenW, (int) (baseW * newScale)));
        int newH = Math.max(minH, Math.min(screenH, (int) (baseH * newScale)));

        int cx = params.x + (params.width > 0 ? params.width : container.getWidth()) / 2;
        int cy = params.y + (params.height > 0 ? params.height : container.getHeight()) / 2;
        params.x = clampInt(cx - newW / 2, 0, Math.max(0, screenW - newW));
        params.y = clampInt(cy - newH / 2, 0, Math.max(0, screenH - newH));
        params.width = newW; params.height = newH;
        applyTextScale();
        wm.updateViewLayout(container, params);
    }

    private void applyTextScale() {
        if (profileTopLeft == null) return;
        profileTopLeft.setTextSize(TypedValue.COMPLEX_UNIT_SP, BASE_PROFILE_SP * sizeScale);
        profileTopRight.setTextSize(TypedValue.COMPLEX_UNIT_SP, BASE_PROFILE_SP * sizeScale);
        profileMidRight.setTextSize(TypedValue.COMPLEX_UNIT_SP, BASE_PROFILE_SP * sizeScale);
        mainTimer.setTextSize(TypedValue.COMPLEX_UNIT_SP, BASE_MAIN_SP * sizeScale);
        float btnSp = 16f * Math.max(0.7f, sizeScale);
        if (btnSettings != null) {
            btnSettings.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnSp);
            btnStartAll.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnSp);
            btnStopAll.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnSp);
            btnResetAll.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnSp);
        }
    }

    private void clampPosition() {
        int w = (params.width <= 0) ? container.getWidth() : params.width;
        int h = (params.height <= 0) ? container.getHeight() : params.height;
        params.x = clampInt(params.x, 0, Math.max(0, screenW - w));
        params.y = clampInt(params.y, 0, Math.max(0, screenH - h));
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
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        b.setAllCaps(false);
        b.setPadding(dp(8), dp(4), dp(8), dp(4));
        b.setMinWidth(0); b.setMinimumWidth(0);
        b.setSingleLine(true);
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
            params.x = Math.max(0, (screenW - currentW(container)) / 2);
            params.y = Math.max(dp(40), (int) (screenH * 0.18f));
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
        float[] scales = {0.65f, 0.8f, 1.0f, 1.2f};
        for (int i = 0; i < labels.length; i++) {
            final float sc = scales[i];
            boolean selected = Math.abs(sizeScale - sc) < 0.03f;
            addMenuItem(menu, labels[i], selected, v -> { applyWindowSizeFromScale(sc); activePopup.dismiss(); });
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
