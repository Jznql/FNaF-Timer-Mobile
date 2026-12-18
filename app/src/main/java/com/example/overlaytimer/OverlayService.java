package com.example.overlaytimer;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.SeekBar;
import android.widget.TextView;

public class OverlayService extends Service {

    private static final int REQ_FONT = 5001;
    private static final int REQ_IMAGE = 5002;
    private int pendingProfile = -1;
    private int pendingImageTarget = -1;

    private WindowManager wm;
    private LinearLayout container;
    private WindowManager.LayoutParams params;

    private LinearLayout multiLayout;
    private LinearLayout singleLayout;

    private TextView profileTopLeft, profileTopRight, profileMidRight, mainTimer, singleTimer;
    private Button btnSettings, btnStartAll, btnStopAll, btnResetAll;
    private Button singleBtnSettings, singleBtnStart, singleBtnStop, singleBtnReset;

    private boolean singleMode = false;

    private int menuThemeMode = 1;
    private int menuCustomBg = Color.BLACK;
    private int hudBgColor = Color.BLACK;
    private Bitmap menuBgBitmap = null;
    private Bitmap hudBgBitmap = null;

    private PopupWindow activePopup;
    private static final int HIGHLIGHT_BLUE = Color.parseColor("#1A73E8");

    private int screenW, screenH;
    private int minW, minH;
    private float sizeScale = 1.0f;
    private static final int BASE_W_DP = 280;
    private static final int BASE_H_DP = 180;

    private final Typeface[] profileFonts = new Typeface[4];
    private final int[] profileFontId = {0, 0, 0, 0};
    private final int[] profileColors = {
            Color.parseColor("#1A5CFF"),
            Color.parseColor("#9B7BFF"),
            Color.parseColor("#D91AFF"),
            Color.WHITE
    };
    private int singleColor = Color.parseColor("#22FF22");

    private boolean pinching = false;
    private float pinchStartDist = 0f, pinchStartScale = 1.0f;

    private int edgeMode = 0;
    private float edgeStartRawX = 0f, edgeStartRawY = 0f;
    private int edgeStartW = 0, edgeStartH = 0, edgeStartX = 0, edgeStartY = 0;
    private static final int EDGE_PX = 32;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean dragging = false;

    private final Runnable longPressRunnable = new Runnable() {
        @Override
        public void run() {
            if (!dragging) {
                showSettingsMenu(container);
            }
        }
    };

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

    private TimerState tLeft, tTopRight, tMidRight, tMain, tSingle;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (!singleMode) {
                updateTimerView(tLeft, true);
                updateTimerView(tTopRight, true);
                updateTimerView(tMidRight, true);
                updateTimerView(tMain, false);
            } else {
                updateSingleView();
            }
            container.postDelayed(this, 33);
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            if ("com.example.overlaytimer.ACTION_START_OVERLAY".equals(intent.getAction())) {
                if (Settings.canDrawOverlays(this)) {
                    if (container == null) {
                        startForeground(1, buildNotification());
                        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
                        screenW = getResources().getDisplayMetrics().widthPixels;
                        screenH = getResources().getDisplayMetrics().heightPixels;
                        minW = dp(160);
                        minH = dp(90);
                        for (int i = 0; i < 4; i++) profileFonts[i] = Typeface.DEFAULT_BOLD;
                        buildHud();
                        container.post(ticker);
                    }
                }
            } else if ("com.example.overlaytimer.ACTION_STOP_OVERLAY".equals(intent.getAction())) {
                removeHud();
            } else if ("com.example.overlaytimer.ACTION_FONT_PICKED".equals(intent.getAction())) {
                int profile = intent.getIntExtra("profile", -1);
                String uriStr = intent.getStringExtra("uri");
                if (profile >= 0 && uriStr != null && container != null) {
                    Typeface tf = FontHelper.loadTypeface(this, Uri.parse(uriStr));
                    if (tf != null) applyFontToProfile(profile, tf, 3);
                }
            } else if ("com.example.overlaytimer.ACTION_IMAGE_PICKED".equals(intent.getAction())) {
                int target = intent.getIntExtra("target", 0);
                String uriStr = intent.getStringExtra("uri");
                if (uriStr != null && container != null) {
                    Bitmap bmp = decodeBitmapFromUri(Uri.parse(uriStr));
                    if (bmp != null) {
                        if (target == 0) {
                            menuBgBitmap = bmp;
                            menuThemeMode = 4;
                        } else {
                            hudBgBitmap = bmp;
                            applyHudBackground();
                        }
                    }
                }
            }
        }
        return START_STICKY;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Notification n = buildNotification();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel("overlay_timer", "Timer", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
        startForeground(1, n);
    }

    private void removeHud() {
        handler.removeCallbacks(longPressRunnable);
        if (container != null) {
            container.removeCallbacks(ticker);
            if (wm != null) {
                try { wm.removeView(container); } catch (Throwable ignored) {}
            }
            container = null;
        }
        if (activePopup != null && activePopup.isShowing()) activePopup.dismiss();
    }

    private void startOverlayInternal() {
        if (container != null) return;
        if (!Settings.canDrawOverlays(this)) return;
        startForeground(1, buildNotification());
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        screenW = getResources().getDisplayMetrics().widthPixels;
        screenH = getResources().getDisplayMetrics().heightPixels;
        minW = dp(160);
        minH = dp(90);
        for (int i = 0; i < 4; i++) profileFonts[i] = Typeface.DEFAULT_BOLD;
        buildHud();
        container.post(ticker);
    }

    private Bitmap decodeBitmapFromUri(Uri uri) {
        try {
            java.io.InputStream is = getContentResolver().openInputStream(uri);
            if (is == null) return null;
            Bitmap b = BitmapFactory.decodeStream(is);
            is.close();
            return b;
        } catch (Throwable t) {
            return null;
        }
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
        container.setPadding(dp(8), dp(6), dp(8), dp(6));

        multiLayout = new LinearLayout(this);
        multiLayout.setOrientation(LinearLayout.VERTICAL);
        multiLayout.setGravity(Gravity.CENTER_HORIZONTAL);

        GridLayout topGrid = new GridLayout(this);
        topGrid.setColumnCount(2);
        topGrid.setRowCount(2);
        topGrid.setAlignmentMode(GridLayout.ALIGN_BOUNDS);
        topGrid.setUseDefaultMargins(false);

        profileTopLeft = makeTimerView("0:000", profileColors[0], 0);
        profileTopRight = makeTimerView("0:000", profileColors[1], 1);
        profileMidRight = makeTimerView("0:000", profileColors[2], 2);

        tLeft = makeState(profileTopLeft, true, 5000L, "0:000", 0);
        tTopRight = makeState(profileTopRight, true, 5000L, "0:000", 1);
        tMidRight = makeState(profileMidRight, true, 5000L, "0:000", 2);

        GridLayout.LayoutParams lpLeft = new GridLayout.LayoutParams(
                GridLayout.spec(0, 1, 1f), GridLayout.spec(0, 1, 1f));
        lpLeft.width = 0;
        lpLeft.height = 0;
        lpLeft.setGravity(Gravity.CENTER);

        GridLayout.LayoutParams lpTopRight = new GridLayout.LayoutParams(
                GridLayout.spec(0, 1, 1f), GridLayout.spec(1, 1, 1f));
        lpTopRight.width = 0;
        lpTopRight.height = 0;
        lpTopRight.setGravity(Gravity.CENTER);

        GridLayout.LayoutParams lpMidRight = new GridLayout.LayoutParams(
                GridLayout.spec(1, 1, 1f), GridLayout.spec(1, 1, 1f));
        lpMidRight.width = 0;
        lpMidRight.height = 0;
        lpMidRight.setGravity(Gravity.CENTER);

        topGrid.addView(profileTopLeft, lpLeft);
        topGrid.addView(profileTopRight, lpTopRight);
        topGrid.addView(profileMidRight, lpMidRight);

        multiLayout.addView(topGrid, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.42f));

        mainTimer = makeTimerView("0:00:000", profileColors[3], 3);
        tMain = makeState(mainTimer, false, 0L, "0:00:000", 3);
        multiLayout.addView(mainTimer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.38f));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);

        btnSettings = makeFlatButton("setting");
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

        multiLayout.addView(btnRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.20f));

        singleLayout = new LinearLayout(this);
        singleLayout.setOrientation(LinearLayout.VERTICAL);
        singleLayout.setGravity(Gravity.CENTER);

        singleTimer = new TextView(this);
        singleTimer.setText("0.00");
        singleTimer.setTextColor(singleColor);
        singleTimer.setTypeface(Typeface.DEFAULT_BOLD);
        singleTimer.setGravity(Gravity.CENTER);
        singleTimer.setSingleLine(true);
        singleTimer.setMaxLines(1);
        singleTimer.setIncludeFontPadding(false);
        singleTimer.setPadding(dp(4), dp(2), dp(4), dp(2));
        singleTimer.setClickable(true);
        singleTimer.setFocusable(true);
        singleTimer.setOnClickListener(v -> onSingleClick());
        tSingle = makeState(singleTimer, false, 0L, "0.00", 0);

        singleLayout.addView(singleTimer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.62f));

        LinearLayout sBtnRow = new LinearLayout(this);
        sBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        sBtnRow.setGravity(Gravity.CENTER_VERTICAL);

        singleBtnSettings = makeFlatButton("setting");
        singleBtnStart = makeFlatButton("start");
        singleBtnStop = makeFlatButton("stop");
        singleBtnReset = makeFlatButton("reset");

        singleBtnSettings.setOnClickListener(v -> showSettingsMenu(v));
        singleBtnStart.setOnClickListener(v -> startSingle());
        singleBtnStop.setOnClickListener(v -> stopSingle());
        singleBtnReset.setOnClickListener(v -> resetSingle());

        sBtnRow.addView(singleBtnSettings, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        sBtnRow.addView(singleBtnStart, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        sBtnRow.addView(singleBtnStop, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        sBtnRow.addView(singleBtnReset, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        singleLayout.addView(sBtnRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.38f));
        singleLayout.setVisibility(View.GONE);

        container.addView(multiLayout, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        container.addView(singleLayout, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));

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
                            float newScale = clamp(pinchStartScale * factor, 0.5f, 1.8f);
                            applySize(newScale);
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
                            handler.removeCallbacks(longPressRunnable);
                            return true;
                        }
                        if (singleMode) {
                            handler.postDelayed(longPressRunnable, 3000);
                        }
                        return false;
                    case MotionEvent.ACTION_MOVE: {
                        if (edgeMode != 0) {
                            handleEdgeResize(e);
                            return true;
                        }
                        float dx = e.getRawX() - tx;
                        float dy = e.getRawY() - ty;
                        if (dx * dx + dy * dy > 16 * 16) {
                            dragging = true;
                            handler.removeCallbacks(longPressRunnable);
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
                        handler.removeCallbacks(longPressRunnable);
                        edgeMode = 0;
                        break;
                }
                return false;
            }
        });

        wm.addView(container, params);
        container.post(this::applyAutoSizeConfig);
    }

    private void applyMode() {
        if (singleMode) {
            multiLayout.setVisibility(View.GONE);
            singleLayout.setVisibility(View.VISIBLE);
        } else {
            multiLayout.setVisibility(View.VISIBLE);
            singleLayout.setVisibility(View.GONE);
        }
        applyAutoSizeConfig();
    }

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
        int w = edgeStartW, h = edgeStartH;
        if (edgeMode == 2) w = Math.max(minW, Math.min(screenW - edgeStartX, edgeStartW + dx));
        else if (edgeMode == 4) h = Math.max(minH, Math.min(screenH - edgeStartY, edgeStartH + dy));

        params.x = edgeStartX;
        params.y = edgeStartY;
        params.width = w;
        params.height = h;
        sizeScale = clamp(w / (float) dp(BASE_W_DP), 0.45f, 1.8f);
        applyAutoSizeConfig();
        wm.updateViewLayout(container, params);
    }

    private void applySize(float newScale) {
        sizeScale = clamp(newScale, 0.45f, 1.8f);
        int newW = Math.max(minW, Math.min(screenW - params.x, Math.round(dp(BASE_W_DP) * sizeScale)));
        int newH = Math.max(minH, Math.min(screenH - params.y, Math.round(dp(BASE_H_DP) * sizeScale)));
        params.width = newW;
        params.height = newH;
        applyAutoSizeConfig();
        wm.updateViewLayout(container, params);
    }

    private void applyAutoSizeConfig() {
        if (profileTopLeft == null) return;

        int padH = Math.max(dp(4), Math.round(dp(8) * clamp(sizeScale, 0.5f, 1.5f)));
        int padV = Math.max(dp(3), Math.round(dp(6) * clamp(sizeScale, 0.5f, 1.5f)));
        container.setPadding(padH, padV, padH, padV);

        configureAutoSize(profileTopLeft);
        configureAutoSize(profileTopRight);
        configureAutoSize(profileMidRight);
        configureAutoSize(mainTimer);
        configureAutoSize(singleTimer);

        float btnSp = 11f * Math.max(0.65f, sizeScale);
        Button[] allBtns = {btnSettings, btnStartAll, btnStopAll, btnResetAll,
                singleBtnSettings, singleBtnStart, singleBtnStop, singleBtnReset};
        for (Button b : allBtns) {
            if (b != null) b.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnSp);
        }
    }

    private void configureAutoSize(TextView tv) {
        tv.setAutoSizeTextTypeUniformWithConfiguration(
                4, 120, 1, TypedValue.COMPLEX_UNIT_SP);
        tv.setIncludeFontPadding(false);
        tv.setSingleLine(true);
        tv.setEllipsize(null);
        tv.setHorizontallyScrolling(false);
    }

    private void applyHudBackground() {
        if (hudBgBitmap != null) {
            container.setBackground(new BitmapDrawable(getResources(), hudBgBitmap));
        } else {
            container.setBackgroundColor(hudBgColor);
        }
    }

    private void clampPosition() {
        int w = (params.width <= 0) ? container.getWidth() : params.width;
        int h = (params.height <= 0) ? container.getHeight() : params.height;
        params.x = clampInt(params.x, 0, Math.max(0, screenW - w));
        params.y = clampInt(params.y, 0, Math.max(0, screenH - h));
    }

    private TextView makeTimerView(String initial, int color, int profileIndex) {
        TextView tv = new TextView(this);
        tv.setText(initial);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f);
        tv.setTypeface(profileFonts[profileIndex]);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setMaxLines(1);
        tv.setIncludeFontPadding(false);
        tv.setPadding(dp(2), dp(2), dp(2), dp(2));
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
            case 0:
                profileTopLeft.setTypeface(tf);
                singleTimer.setTypeface(tf);
                break;
            case 1: profileTopRight.setTypeface(tf); break;
            case 2: profileMidRight.setTypeface(tf); break;
            case 3: mainTimer.setTypeface(tf); break;
        }
        applyAutoSizeConfig();
    }

    private void applyColorToProfile(int profileIndex, int color) {
        profileColors[profileIndex] = color;
        switch (profileIndex) {
            case 0:
                profileTopLeft.setTextColor(color);
                singleColor = color;
                singleTimer.setTextColor(color);
                break;
            case 1: profileTopRight.setTextColor(color); break;
            case 2: profileMidRight.setTextColor(color); break;
            case 3: mainTimer.setTextColor(color); break;
        }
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

    private void onSingleClick() {
        long now = SystemClock.elapsedRealtime();
        if (now - tSingle.lastClickAt < 300) {
            tSingle.running = false;
            tSingle.accumulated = 0L;
            tSingle.startedAt = now;
            tSingle.lastClickAt = 0L;
            singleTimer.setText("0.00");
            return;
        }
        tSingle.lastClickAt = now;
        if (tSingle.running) {
            tSingle.accumulated = tSingle.currentMsInternal();
            tSingle.running = false;
        } else {
            tSingle.startedAt = now;
            tSingle.running = true;
        }
    }

    private void updateTimerView(TimerState s, boolean countdown) {
        long ms = s.currentMs();
        s.view.setText(countdown ? formatThree(ms) : formatPrecise(ms));
    }

    private void updateSingleView() {
        long ms = tSingle.currentMs();
        singleTimer.setText(formatShort(ms));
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

    private void startSingle() {
        if (!tSingle.running) {
            tSingle.startedAt = SystemClock.elapsedRealtime();
            tSingle.running = true;
        }
    }

    private void stopSingle() {
        if (tSingle.running) {
            tSingle.accumulated = tSingle.currentMsInternal();
            tSingle.running = false;
        }
    }

    private void resetSingle() {
        tSingle.running = false;
        tSingle.accumulated = 0L;
        tSingle.startedAt = SystemClock.elapsedRealtime();
        singleTimer.setText("0.00");
    }

    private Button makeFlatButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.parseColor("#E6E6E6"));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setSingleLine(true);
        b.setIncludeFontPadding(false);
        b.setPadding(dp(2), 0, dp(2), 0);

        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_pressed}, new ColorDrawable(Color.parseColor("#22FFFFFF")));
        bg.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        b.setBackground(bg);
        return b;
    }

    private boolean isMenuDark() {
        if (menuThemeMode == 1) return true;
        if (menuThemeMode == 2) return false;
        if (menuThemeMode == 3) {
            return (Color.red(menuCustomBg) + Color.green(menuCustomBg) + Color.blue(menuCustomBg)) < 380;
        }
        if (menuThemeMode == 4) return true;
        int night = getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return night == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    private void styleMenuContainer(LinearLayout box) {
        if (menuThemeMode == 4 && menuBgBitmap != null) {
            box.setBackground(new BitmapDrawable(getResources(), menuBgBitmap));
        } else if (menuThemeMode == 3) {
            box.setBackgroundColor(menuCustomBg);
        } else {
            box.setBackgroundColor(isMenuDark() ? Color.BLACK : Color.WHITE);
        }
    }

    @SuppressWarnings("deprecation")
    private void showSettingsMenu(View anchor) {
        if (activePopup != null && activePopup.isShowing()) { activePopup.dismiss(); return; }

        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(menu);
        menu.setMinimumWidth(dp(190));

        addMenuItem(menu, singleMode ? "Mode: Single (0.00)" : "Mode: Multi (4 timers)", false, v -> {
            singleMode = !singleMode;
            applyMode();
            activePopup.dismiss();
        });
        addMenuItem(menu, "Menu theme", false, v -> { activePopup.dismiss(); showMenuThemeMenu(anchor); });
        addMenuItem(menu, "Background color", false, v -> { activePopup.dismiss(); showBgColorPicker(anchor); });
        addMenuItem(menu, "Timer theme", false, v -> { activePopup.dismiss(); showTimerThemeMenu(anchor); });
        addMenuItem(menu, "Custom Font", false, v -> {
            activePopup.dismiss();
            launchPick("pickFontProfile", 0);
        });
        addMenuItem(menu, "Reset Position", false, v -> {
            params.x = Math.max(0, (screenW - params.width) / 2);
            params.y = Math.max(dp(40), (int) (screenH * 0.15f));
            clampPosition();
            wm.updateViewLayout(container, params);
            activePopup.dismiss();
        });
        addMenuItem(menu, "Stop All", false, v -> {
            if (singleMode) stopSingle(); else stopAll();
            activePopup.dismiss();
        });
        addMenuItem(menu, "Exit", false, v -> { activePopup.dismiss(); stopSelf(); });

        activePopup = new PopupWindow(menu, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    private void launchPick(String extraKey, int value) {
        Intent launch = new Intent(this, MainActivity.class);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        launch.putExtra(extraKey, value);
        startActivity(launch);
    }

    private void showMenuThemeMenu(View anchor) {
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(menu);
        menu.setMinimumWidth(dp(200));

        addMenuItem(menu, "System", menuThemeMode == 0, v -> { menuThemeMode = 0; activePopup.dismiss(); showSettingsMenu(anchor); });
        addMenuItem(menu, "Black", menuThemeMode == 1, v -> { menuThemeMode = 1; activePopup.dismiss(); showSettingsMenu(anchor); });
        addMenuItem(menu, "White", menuThemeMode == 2, v -> { menuThemeMode = 2; activePopup.dismiss(); showSettingsMenu(anchor); });
        addMenuItem(menu, "Custom RGB...", menuThemeMode == 3, v -> { activePopup.dismiss(); showMenuCustomColorPicker(anchor); });
        addMenuItem(menu, "Import Image...", menuThemeMode == 4, v -> {
            activePopup.dismiss();
            launchPick("pickImageTarget", 0);
        });

        activePopup = new PopupWindow(menu, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    private void showMenuCustomColorPicker(View anchor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(box);
        box.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView title = new TextView(this);
        title.setText("Menu custom color");
        title.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        box.addView(title);

        final int[] rgb = {Color.red(menuCustomBg), Color.green(menuCustomBg), Color.blue(menuCustomBg)};
        for (int i = 0; i < 3; i++) {
            final int ch = i;
            SeekBar sb = new SeekBar(this);
            sb.setMax(255);
            sb.setProgress(rgb[i]);
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                    rgb[ch] = p;
                    menuCustomBg = Color.rgb(rgb[0], rgb[1], rgb[2]);
                    menuThemeMode = 3;
                    styleMenuContainer(box);
                }
                @Override public void onStartTrackingTouch(SeekBar s) {}
                @Override public void onStopTrackingTouch(SeekBar s) {}
            });
            box.addView(sb);
        }

        activePopup = new PopupWindow(box, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    private void showBgColorPicker(View anchor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(box);
        box.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView title = new TextView(this);
        title.setText("Background color");
        title.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        box.addView(title);

        int[] palette = { Color.BLACK, Color.parseColor("#1C031C"), Color.parseColor("#2B1B4F"),
                Color.parseColor("#102A43"), Color.parseColor("#3B0B0B"), Color.WHITE };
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
                hudBgBitmap = null;
                applyHudBackground();
                activePopup.dismiss();
            });
            row.addView(swatch);
        }
        box.addView(row);

        final int[] rgb = {Color.red(hudBgColor), Color.green(hudBgColor), Color.blue(hudBgColor)};
        for (int i = 0; i < 3; i++) {
            final int ch = i;
            SeekBar sb = new SeekBar(this);
            sb.setMax(255);
            sb.setProgress(rgb[i]);
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                    rgb[ch] = p;
                    hudBgColor = Color.rgb(rgb[0], rgb[1], rgb[2]);
                    hudBgBitmap = null;
                    applyHudBackground();
                }
                @Override public void onStartTrackingTouch(SeekBar s) {}
                @Override public void onStopTrackingTouch(SeekBar s) {}
            });
            box.addView(sb);
        }

        SeekBar alpha = new SeekBar(this);
        alpha.setMax(255);
        alpha.setProgress(Color.alpha(hudBgColor));
        alpha.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                hudBgColor = Color.argb(p, Color.red(hudBgColor), Color.green(hudBgColor), Color.blue(hudBgColor));
                applyHudBackground();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        box.addView(alpha);

        addMenuItem(box, "Import Image...", false, v -> {
            activePopup.dismiss();
            launchPick("pickImageTarget", 1);
        });

        activePopup = new PopupWindow(box, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    private void showTimerThemeMenu(View anchor) {
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(menu);
        menu.setMinimumWidth(dp(220));

        String[] profiles = singleMode
                ? new String[]{"Cronômetro Único"}
                : new String[]{"Timer 1 (Azul/Esq)", "Timer 2 (Roxo/Cima)", "Timer 3 (Magenta/Baixo)", "Cronômetro Principal"};
        for (int i = 0; i < profiles.length; i++) {
            final int idx = i;
            addMenuItem(menu, profiles[i], false, v -> {
                activePopup.dismiss();
                showColorPickerForTimer(idx, anchor);
            });
        }

        activePopup = new PopupWindow(menu, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    private void showColorPickerForTimer(int profileIndex, View anchor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(box);
        box.setPadding(dp(12), dp(12), dp(12), dp(12));

        final int curColor = singleMode ? singleColor : profileColors[profileIndex];

        TextView title = new TextView(this);
        title.setText("Cor do timer");
        title.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        box.addView(title);

        int[] palette = {
                Color.WHITE, Color.parseColor("#1A5CFF"), Color.parseColor("#9B7BFF"),
                Color.parseColor("#D91AFF"), Color.parseColor("#22FF22"), Color.parseColor("#E8202A")
        };
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(8), 0, dp(8));
        for (int c : palette) {
            View swatch = new View(this);
            swatch.setBackgroundColor(c);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(28), dp(28));
            lp.setMargins(dp(3), 0, dp(3), 0);
            swatch.setLayoutParams(lp);
            swatch.setOnClickListener(v -> {
                if (singleMode) {
                    singleColor = c;
                    singleTimer.setTextColor(c);
                } else {
                    applyColorToProfile(profileIndex, c);
                }
                activePopup.dismiss();
            });
            row.addView(swatch);
        }
        box.addView(row);

        final int[] rgb = {Color.red(curColor), Color.green(curColor), Color.blue(curColor)};
        for (int i = 0; i < 3; i++) {
            final int ch = i;
            SeekBar sb = new SeekBar(this);
            sb.setMax(255);
            sb.setProgress(rgb[i]);
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                    rgb[ch] = p;
                    int c = Color.rgb(rgb[0], rgb[1], rgb[2]);
                    if (singleMode) {
                        singleColor = c;
                        singleTimer.setTextColor(c);
                    } else {
                        applyColorToProfile(profileIndex, c);
                    }
                }
                @Override public void onStartTrackingTouch(SeekBar s) {}
                @Override public void onStopTrackingTouch(SeekBar s) {}
            });
            box.addView(sb);
        }

        activePopup = new PopupWindow(box, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        activePopup.showAsDropDown(anchor, 0, 0);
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
            tv.setBackgroundColor(Color.TRANSPARENT);
            tv.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        }
        tv.setOnClickListener(onClick);
        parent.addView(tv);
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

    private String formatShort(long ms) {
        long seconds = ms / 1000;
        long millis = ms % 1000;
        return String.format("%d.%02d", seconds, millis / 10);
    }

    @Override public void onDestroy() {
        removeHud();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
