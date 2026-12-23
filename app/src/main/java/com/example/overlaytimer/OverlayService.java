package com.example.overlaytimer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.SeekBar;
import android.widget.TextView;

public class OverlayService extends Service {

    private static final String PREFS = "overlay_prefs";
    private static final String K_HUD_BG_URI = "hud_bg_uri";
    private static final String K_MENU_BG_URI = "menu_bg_uri";
    private static final String K_HUD_COLOR = "hud_color";
    private static final String K_MENU_COLOR = "menu_color";
    private static final String K_MENU_MODE = "menu_mode";
    private static final String K_PROFILE = "active_profile";
    private static final String K_HUD_USE_IMAGE = "hud_use_image";
    private static final String K_MENU_SIZE = "menu_size";
    private static final String K_WIN_SIZE = "win_size";
    private static final String K_MOVE_MODE = "move_mode";

    private static final String K_SHARP = "img_sharp";
    private static final String K_GAMMA = "img_gamma";
    private static final String K_SAT = "img_sat";
    private static final String K_ALPHA = "img_alpha";

    private WindowManager wm;
    private LinearLayout container;
    private WindowManager.LayoutParams params;

    private LinearLayout multiLayout;
    private LinearLayout profileFnafLayout;
    private LinearLayout profileDefaultLayout;
    private LinearLayout profileCustomLayout;

    private TextView profileTopLeft, profileTopRight, profileMidLeft, profileMidRight, mainTimer;
    private TextView fnafMain, fnafSubLeft, fnafSubRight, fnafSubRed, fnafRta;
    private TextView defaultTimer;
    private TextView customT1, customT2, customT3, customT4;
    private TextView dragHandle;

    private Button btnSettings, btnStartAll, btnStopAll, btnResetAll;
    private Button fnafBtnSettings, fnafBtnStart, fnafBtnStop, fnafBtnReset;
    private Button defBtnSettings, defBtnStart, defBtnStop, defBtnReset;
    private Button custBtnSettings, custBtnStart, custBtnStop, custBtnReset;

    private int activeProfile = 0;
    private boolean moveMode = false;
    private float menuSizeScale = 1.0f;
    private float winSizeScale = 1.0f;

    private int menuThemeMode = 1;
    private int menuCustomBg = Color.BLACK;
    private int hudBgColor = Color.parseColor("#1C031C");
    private boolean hudUseImage = false;
    private Bitmap menuBgBitmap = null;
    private Bitmap hudBgBitmapRaw = null;
    private Bitmap hudBgBitmapProc = null;

    private float imgSharp = 0.0f;
    private float imgGamma = 1.0f;
    private float imgSat = 1.0f;
    private float imgAlpha = 1.0f;

    private PopupWindow activePopup;
    private static final int HIGHLIGHT_BLUE = Color.parseColor("#1A73E8");

    private int screenW, screenH;
    private int minW, minH;
    private float sizeScale = 1.0f;
    private static final int BASE_W_DP = 280;
    private static final int BASE_H_DP = 190;

    private final Typeface[] profileFonts = new Typeface[4];
    private final int[] profileFontId = {0, 0, 0, 0};
    private final String[] profileFontUri = {null, null, null, null};

    private final int[] profileRunColors = {
            Color.parseColor("#1A5CFF"),
            Color.parseColor("#9B7BFF"),
            Color.parseColor("#E8202A"),
            Color.WHITE
    };
    private final int[] profilePauseColors = {
            Color.parseColor("#1A5CFF"),
            Color.parseColor("#9B7BFF"),
            Color.parseColor("#E8202A"),
            Color.WHITE
    };
    private final long[] profileDefaultFromMs = {5000L, 5000L, 5000L, 5000L};
    private final boolean[] profileIsCountdown = {true, true, true, false};

    private int fnafRunColor = Color.parseColor("#22FF22");
    private int fnafPauseColor = Color.parseColor("#22FF22");
    private int defaultRunColor = Color.parseColor("#22FF22");
    private int defaultPauseColor = Color.parseColor("#22FF22");

    private Typeface singleFont = Typeface.DEFAULT_BOLD;
    private String singleFontUri = null;

    private int customCountdownMs = 5000;

    private boolean pinching = false;
    private float pinchStartDist = 0f, pinchStartScale = 1.0f;

    private int edgeMode = 0;
    private float edgeStartRawX = 0f, edgeStartRawY = 0f;
    private int edgeStartW = 0, edgeStartH = 0, edgeStartX = 0, edgeStartY = 0;
    private static final int EDGE_PX = 64;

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
        long countdownFrom = 5000L;
        String idleText;
        int colorIndex = 0;
        boolean isFnafMain = false;
        boolean isDefaultMain = false;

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

    private TimerState tLeft, tTopRight, tMidLeft, tMidRight, tMain;
    private TimerState tFnafMain, tFnafSubLeft, tFnafSubRight, tFnafSubRed;
    private TimerState tDefault;
    private TimerState tCustom1, tCustom2, tCustom3, tCustom4;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (container == null) return;
            if (activeProfile == 0) {
                updateTimerView(tLeft);
                updateTimerView(tTopRight);
                updateTimerView(tMidLeft);
                updateTimerView(tMidRight);
                updateTimerView(tMain);
            } else if (activeProfile == 1) {
                updateTimerView(tFnafMain);
                updateTimerView(tFnafSubLeft);
                updateTimerView(tFnafSubRight);
                updateTimerView(tFnafSubRed);
                if (fnafRta != null) {
                    int sec = (int) ((SystemClock.elapsedRealtime() / 1000) % 60);
                    int min = (int) ((SystemClock.elapsedRealtime() / 60000) % 60);
                    fnafRta.setText(String.format("0:%02d | 0:%02d", min, sec));
                }
            } else if (activeProfile == 2) {
                updateTimerView(tDefault);
            } else {
                updateTimerView(tCustom1);
                updateTimerView(tCustom2);
                updateTimerView(tCustom3);
                updateTimerView(tCustom4);
            }
            container.postDelayed(this, 33);
        }
    };

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private void loadPrefs() {
        SharedPreferences p = prefs();
        hudBgColor = p.getInt(K_HUD_COLOR, Color.parseColor("#1C031C"));
        menuCustomBg = p.getInt(K_MENU_COLOR, Color.BLACK);
        menuThemeMode = p.getInt(K_MENU_MODE, 1);
        activeProfile = p.getInt(K_PROFILE, 0);
        hudUseImage = p.getBoolean(K_HUD_USE_IMAGE, false);
        menuSizeScale = clamp(p.getFloat(K_MENU_SIZE, 1.0f), 0.25f, 35.0f);
        winSizeScale = clamp(p.getFloat(K_WIN_SIZE, 1.0f), 0.5f, 2.0f);
        moveMode = p.getBoolean(K_MOVE_MODE, false);

        imgSharp = p.getFloat(K_SHARP, 0.0f);
        imgGamma = p.getFloat(K_GAMMA, 1.0f);
        imgSat = p.getFloat(K_SAT, 1.0f);
        imgAlpha = p.getFloat(K_ALPHA, 1.0f);

        fnafRunColor = p.getInt("fnaf_run_color", Color.parseColor("#22FF22"));
        fnafPauseColor = p.getInt("fnaf_pause_color", Color.parseColor("#22FF22"));
        defaultRunColor = p.getInt("default_run_color", Color.parseColor("#22FF22"));
        defaultPauseColor = p.getInt("default_pause_color", Color.parseColor("#22FF22"));
        singleFontUri = p.getString("single_font_uri", null);
        singleFont = singleFontUri != null ? FontHelper.loadTypeface(this, Uri.parse(singleFontUri)) : Typeface.DEFAULT_BOLD;
        if (singleFont == null) singleFont = Typeface.DEFAULT_BOLD;

        customCountdownMs = p.getInt("custom_countdown_ms", 5000);

        int[] defRun = {Color.parseColor("#1A5CFF"), Color.parseColor("#9B7BFF"), Color.parseColor("#E8202A"), Color.WHITE};
        int[] defPause = {Color.parseColor("#1A5CFF"), Color.parseColor("#9B7BFF"), Color.parseColor("#E8202A"), Color.WHITE};
        for (int i = 0; i < 4; i++) {
            profileRunColors[i] = p.getInt("profile_run_color_" + i, defRun[i]);
            profilePauseColors[i] = p.getInt("profile_pause_color_" + i, defPause[i]);
            profileDefaultFromMs[i] = p.getLong("profile_from_ms_" + i, 5000L);
            profileIsCountdown[i] = p.getBoolean("profile_countdown_" + i, i < 3);
            profileFontId[i] = p.getInt("profile_font_id_" + i, 0);
            profileFontUri[i] = p.getString("profile_font_uri_" + i, null);
            if (profileFontId[i] == 3 && profileFontUri[i] != null) {
                Typeface tf = FontHelper.loadTypeface(this, Uri.parse(profileFontUri[i]));
                profileFonts[i] = tf != null ? tf : Typeface.DEFAULT_BOLD;
            } else if (profileFontId[i] == 1) {
                profileFonts[i] = Typeface.MONOSPACE;
            } else if (profileFontId[i] == 2) {
                profileFonts[i] = Typeface.SERIF;
            } else {
                profileFonts[i] = Typeface.DEFAULT_BOLD;
            }
        }

        String menuUri = p.getString(K_MENU_BG_URI, null);
        if (menuUri != null) menuBgBitmap = decodeBitmapFromUri(Uri.parse(menuUri));
        String hudUri = p.getString(K_HUD_BG_URI, null);
        if (hudUri != null) {
            hudBgBitmapRaw = decodeBitmapFromUri(Uri.parse(hudUri));
            if (hudBgBitmapRaw != null) processHudBitmap();
        }
    }

    private void savePrefs() {
        SharedPreferences.Editor e = prefs().edit();
        e.putInt(K_HUD_COLOR, hudBgColor);
        e.putInt(K_MENU_COLOR, menuCustomBg);
        e.putInt(K_MENU_MODE, menuThemeMode);
        e.putInt(K_PROFILE, activeProfile);
        e.putBoolean(K_HUD_USE_IMAGE, hudUseImage);
        e.putFloat(K_MENU_SIZE, menuSizeScale);
        e.putFloat(K_WIN_SIZE, winSizeScale);
        e.putBoolean(K_MOVE_MODE, moveMode);
        e.putFloat(K_SHARP, imgSharp);
        e.putFloat(K_GAMMA, imgGamma);
        e.putFloat(K_SAT, imgSat);
        e.putFloat(K_ALPHA, imgAlpha);

        e.putInt("fnaf_run_color", fnafRunColor);
        e.putInt("fnaf_pause_color", fnafPauseColor);
        e.putInt("default_run_color", defaultRunColor);
        e.putInt("default_pause_color", defaultPauseColor);
        e.putString("single_font_uri", singleFontUri);
        e.putInt("custom_countdown_ms", customCountdownMs);

        for (int i = 0; i < 4; i++) {
            e.putInt("profile_run_color_" + i, profileRunColors[i]);
            e.putInt("profile_pause_color_" + i, profilePauseColors[i]);
            e.putLong("profile_from_ms_" + i, profileDefaultFromMs[i]);
            e.putBoolean("profile_countdown_" + i, profileIsCountdown[i]);
            e.putInt("profile_font_id_" + i, profileFontId[i]);
            e.putString("profile_font_uri_" + i, profileFontUri[i]);
        }
        e.apply();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(1, buildNotification());

        if (intent != null && intent.getAction() != null) {
            String act = intent.getAction();
            if ("com.example.overlaytimer.ACTION_STOP_OVERLAY".equals(act)) {
                removeHud();
                stopSelf();
                return START_NOT_STICKY;
            } else if ("com.example.overlaytimer.ACTION_FONT_PICKED".equals(act)) {
                int profile = intent.getIntExtra("profile", -1);
                String uriStr = intent.getStringExtra("uri");
                if (uriStr != null && container != null) {
                    Typeface tf = FontHelper.loadTypeface(this, Uri.parse(uriStr));
                    if (tf != null) {
                        if (profile == 0) {
                            singleFont = tf;
                            singleFontUri = uriStr;
                            defaultTimer.setTypeface(tf);
                        } else if (profile == 1) {
                            profileFonts[0] = tf;
                            profileFontUri[0] = uriStr;
                            profileFontId[0] = 3;
                            profileTopLeft.setTypeface(tf);
                            fnafSubLeft.setTypeface(tf);
                        } else if (profile == 2) {
                            profileFonts[1] = tf;
                            profileFontUri[1] = uriStr;
                            profileFontId[1] = 3;
                            profileTopRight.setTypeface(tf);
                            fnafSubRight.setTypeface(tf);
                        } else if (profile == 3) {
                            profileFonts[2] = tf;
                            profileFontUri[2] = uriStr;
                            profileFontId[2] = 3;
                            profileMidLeft.setTypeface(tf);
                            profileMidRight.setTypeface(tf);
                            fnafSubRed.setTypeface(tf);
                        } else if (profile == 4) {
                            profileFonts[3] = tf;
                            profileFontUri[3] = uriStr;
                            profileFontId[3] = 3;
                            mainTimer.setTypeface(tf);
                            fnafMain.setTypeface(tf);
                        } else if (profile == 5) {
                            for (int i = 0; i < 4; i++) {
                                profileFonts[i] = tf;
                                profileFontUri[i] = uriStr;
                                profileFontId[i] = 3;
                            }
                            singleFont = tf;
                            singleFontUri = uriStr;
                            applyAllFonts();
                        }
                        savePrefs();
                        applyAutoSizeConfig();
                    }
                }
            } else if ("com.example.overlaytimer.ACTION_IMAGE_PICKED".equals(act)) {
                int target = intent.getIntExtra("target", 0);
                String uriStr = intent.getStringExtra("uri");
                if (uriStr != null && container != null) {
                    Bitmap bmp = decodeBitmapFromUri(Uri.parse(uriStr));
                    if (bmp != null) {
                        if (target == 0) {
                            menuBgBitmap = bmp;
                            menuThemeMode = 4;
                            prefs().edit().putString(K_MENU_BG_URI, uriStr).apply();
                            savePrefs();
                        } else {
                            hudBgBitmapRaw = bmp;
                            hudUseImage = true;
                            processHudBitmap();
                            applyHudBackground();
                            prefs().edit().putString(K_HUD_BG_URI, uriStr).apply();
                            savePrefs();
                        }
                    }
                }
            } else {
                ensureHud();
            }
        } else {
            ensureHud();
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
        minW = dp(120);
        minH = dp(70);
        loadPrefs();
        ensureHud();
    }

    private void ensureHud() {
        if (container != null) return;
        if (!Settings.canDrawOverlays(this)) return;
        if (wm == null) wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        buildHud();
        applyMode();
        container.post(ticker);
    }

    private void removeHud() {
        handler.removeCallbacks(longPressRunnable);
        if (activePopup != null && activePopup.isShowing()) activePopup.dismiss();
        if (container != null) {
            container.removeCallbacks(ticker);
            if (wm != null) {
                try { wm.removeView(container); } catch (Throwable ignored) {}
            }
            container = null;
        }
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

    private void processHudBitmap() {
        if (hudBgBitmapRaw == null) {
            hudBgBitmapProc = null;
            return;
        }
        int w = hudBgBitmapRaw.getWidth();
        int h = hudBgBitmapRaw.getHeight();
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        ColorMatrix cm = new ColorMatrix();
        cm.setSaturation(imgSat);

        float g = imgGamma;
        if (Math.abs(g - 1.0f) > 0.01f) {
            float inv = 1.0f / Math.max(0.1f, g);
            ColorMatrix gammaM = new ColorMatrix(new float[]{
                    inv, 0, 0, 0, 0,
                    0, inv, 0, 0, 0,
                    0, 0, inv, 0, 0,
                    0, 0, 0, 1, 0
            });
            cm.postConcat(gammaM);
        }

        float a = imgAlpha;
        ColorMatrix alphaM = new ColorMatrix(new float[]{
                1, 0, 0, 0, 0,
                0, 1, 0, 0, 0,
                0, 0, 1, 0, 0,
                0, 0, 0, a, 0
        });
        cm.postConcat(alphaM);

        if (imgSharp > 0.05f) {
            float s = imgSharp;
            ColorMatrix sharpM = new ColorMatrix(new float[]{
                    1 + 4 * s, -s, -s, 0, 0,
                    -s, 1 + 4 * s, -s, 0, 0,
                    -s, -s, 1 + 4 * s, 0, 0,
                    0, 0, 0, 1, 0
            });
            cm.postConcat(sharpM);
        }

        paint.setColorFilter(new ColorMatrixColorFilter(cm));
        canvas.drawBitmap(hudBgBitmapRaw, 0, 0, paint);
        hudBgBitmapProc = out;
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
        container.setClipChildren(true);
        container.setClipToPadding(true);
        container.setPadding(dp(4), dp(3), dp(4), dp(3));

        dragHandle = new TextView(this);
        dragHandle.setText("✥");
        dragHandle.setTextColor(Color.parseColor("#E6E6E6"));
        dragHandle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        dragHandle.setGravity(Gravity.CENTER);
        dragHandle.setPadding(dp(6), dp(2), dp(6), dp(2));
        dragHandle.setBackgroundColor(Color.parseColor("#33000000"));
        dragHandle.setVisibility(moveMode ? View.VISIBLE : View.GONE);
        dragHandle.setOnTouchListener(new View.OnTouchListener() {
            private int ix, iy;
            private float tx, ty;
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        ix = params.x; iy = params.y;
                        tx = e.getRawX(); ty = e.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        params.x = ix + (int) (e.getRawX() - tx);
                        params.y = iy + (int) (e.getRawY() - ty);
                        clampPosition();
                        wm.updateViewLayout(container, params);
                        return true;
                }
                return false;
            }
        });
        container.addView(dragHandle, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        buildMultiLayout();
        buildFnafLayout();
        buildDefaultLayout();
        buildCustomLayout();

        container.addView(multiLayout);
        container.addView(profileFnafLayout);
        container.addView(profileDefaultLayout);
        container.addView(profileCustomLayout);

        int initialW = Math.max(minW, Math.round(dp(BASE_W_DP) * winSizeScale));
        int initialH = Math.max(minH, Math.round(dp(BASE_H_DP) * winSizeScale));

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

                if (e.getPointerCount() == 2 && !moveMode) {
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
                        if (moveMode) {
                            return true;
                        }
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
                        if (activeProfile == 2) {
                            handler.postDelayed(longPressRunnable, 3000);
                        }
                        return false;
                    case MotionEvent.ACTION_MOVE: {
                        if (moveMode) {
                            params.x = ix + (int) (e.getRawX() - tx);
                            params.y = iy + (int) (e.getRawY() - ty);
                            clampPosition();
                            wm.updateViewLayout(container, params);
                            return true;
                        }
                        if (edgeMode != 0) {
                            handleEdgeResize(e);
                            return true;
                        }
                        float dx = e.getRawX() - tx;
                        float dy = e.getRawY() - ty;
                        if (dx * dx + dy * dy > 20 * 20) {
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
                return moveMode;
            }
        });

        wm.addView(container, params);
        applyHudBackground();
        applyAllFonts();
        updateAllColorsByState();
        container.post(this::applyAutoSizeConfig);
    }

    private void buildMultiLayout() {
        multiLayout = new LinearLayout(this);
        multiLayout.setOrientation(LinearLayout.VERTICAL);
        multiLayout.setGravity(Gravity.CENTER_HORIZONTAL);
        multiLayout.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        profileTopLeft = makeTimerView("5:000", profilePauseColors[0], 0);
        profileTopRight = makeTimerView("5:000", profilePauseColors[1], 1);
        profileMidLeft = makeTimerView("5:000", profilePauseColors[2], 2);
        profileMidRight = makeTimerView("5:000", profilePauseColors[3], 3);

        tLeft = makeState(profileTopLeft, profileIsCountdown[0], profileDefaultFromMs[0], "5:000", 0);
        tTopRight = makeState(profileTopRight, profileIsCountdown[1], profileDefaultFromMs[1], "5:000", 1);
        tMidLeft = makeState(profileMidLeft, profileIsCountdown[2], profileDefaultFromMs[2], "5:000", 2);
        tMidRight = makeState(profileMidRight, profileIsCountdown[3], profileDefaultFromMs[3], "5:000", 3);

        LinearLayout leftCol = new LinearLayout(this);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        leftCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        leftCol.addView(profileTopLeft, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        leftCol.addView(profileMidLeft, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout rightCol = new LinearLayout(this);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        rightCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        rightCol.addView(profileTopRight, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        rightCol.addView(profileMidRight, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        topRow.addView(leftCol);
        topRow.addView(rightCol);

        multiLayout.addView(topRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.46f));

        mainTimer = makeTimerView("0:00:000", profilePauseColors[3], 3);
        tMain = makeState(mainTimer, false, 0L, "0:00:000", 3);
        multiLayout.addView(mainTimer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.34f));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);

        btnSettings = makeFlatButton("setting");
        btnStartAll = makeFlatButton("start all");
        btnStopAll = makeFlatButton("stop all");
        btnResetAll = makeFlatButton("reset all");

        btnSettings.setOnClickListener(v -> showSettingsMenu(v));
        btnStartAll.setOnClickListener(v -> startAllMulti());
        btnStopAll.setOnClickListener(v -> stopAllMulti());
        btnResetAll.setOnClickListener(v -> resetAllMulti());

        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        btnRow.addView(btnSettings, btnLp);
        btnRow.addView(btnStartAll, btnLp);
        btnRow.addView(btnStopAll, btnLp);
        btnRow.addView(btnResetAll, btnLp);

        multiLayout.addView(btnRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.20f));
    }

    private void buildFnafLayout() {
        profileFnafLayout = new LinearLayout(this);
        profileFnafLayout.setOrientation(LinearLayout.VERTICAL);
        profileFnafLayout.setGravity(Gravity.CENTER_HORIZONTAL);
        profileFnafLayout.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT));

        fnafMain = makeTimerView("0:03.4", fnafPauseColor, 3);
        tFnafMain = makeState(fnafMain, false, 0L, "0:03.4", 3);
        tFnafMain.isFnafMain = true;
        profileFnafLayout.addView(fnafMain, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.38f));

        LinearLayout subRow = new LinearLayout(this);
        subRow.setOrientation(LinearLayout.HORIZONTAL);

        fnafSubLeft = makeTimerView("0:00.0", Color.parseColor("#5EF2E8"), 0);
        fnafSubRight = makeTimerView("0:00.0", Color.parseColor("#F5E642"), 1);

        tFnafSubLeft = makeState(fnafSubLeft, false, 0L, "0:00.0", 0);
        tFnafSubRight = makeState(fnafSubRight, false, 0L, "0:00.0", 1);

        subRow.addView(fnafSubLeft, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        subRow.addView(fnafSubRight, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        profileFnafLayout.addView(subRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.20f));

        LinearLayout subRow2 = new LinearLayout(this);
        subRow2.setOrientation(LinearLayout.HORIZONTAL);

        fnafSubRed = makeTimerView("0:00.0", Color.parseColor("#E8202A"), 2);
        tFnafSubRed = makeState(fnafSubRed, false, 0L, "0:00.0", 2);

        subRow2.addView(fnafSubRed, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        profileFnafLayout.addView(subRow2, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.18f));

        fnafRta = new TextView(this);
        fnafRta.setText("0:19 | 0:53");
        fnafRta.setTextColor(Color.WHITE);
        fnafRta.setGravity(Gravity.CENTER);
        fnafRta.setTypeface(Typeface.DEFAULT_BOLD);
        profileFnafLayout.addView(fnafRta, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.12f));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        fnafBtnSettings = makeFlatButton("setting");
        fnafBtnStart = makeFlatButton("start");
        fnafBtnStop = makeFlatButton("stop");
        fnafBtnReset = makeFlatButton("reset");

        fnafBtnSettings.setOnClickListener(v -> showSettingsMenu(v));
        fnafBtnStart.setOnClickListener(v -> startFnafAll());
        fnafBtnStop.setOnClickListener(v -> stopFnafAll());
        fnafBtnReset.setOnClickListener(v -> resetFnafAll());

        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        btnRow.addView(fnafBtnSettings, btnLp);
        btnRow.addView(fnafBtnStart, btnLp);
        btnRow.addView(fnafBtnStop, btnLp);
        btnRow.addView(fnafBtnReset, btnLp);

        profileFnafLayout.addView(btnRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.12f));
        profileFnafLayout.setVisibility(View.GONE);
    }

    private void buildDefaultLayout() {
        profileDefaultLayout = new LinearLayout(this);
        profileDefaultLayout.setOrientation(LinearLayout.VERTICAL);
        profileDefaultLayout.setGravity(Gravity.CENTER);
        profileDefaultLayout.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT));

        defaultTimer = new TextView(this);
        defaultTimer.setText("0:00:000");
        defaultTimer.setTextColor(defaultPauseColor);
        defaultTimer.setTypeface(singleFont);
        defaultTimer.setGravity(Gravity.CENTER);
        defaultTimer.setSingleLine(true);
        defaultTimer.setMaxLines(1);
        defaultTimer.setIncludeFontPadding(false);
        defaultTimer.setClickable(true);
        defaultTimer.setFocusable(true);
        defaultTimer.setOnClickListener(v -> onDefaultClick());
        tDefault = makeState(defaultTimer, false, 0L, "0:00:000", 0);
        tDefault.isDefaultMain = true;

        profileDefaultLayout.addView(defaultTimer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.62f));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        defBtnSettings = makeFlatButton("setting");
        defBtnStart = makeFlatButton("start");
        defBtnStop = makeFlatButton("stop");
        defBtnReset = makeFlatButton("reset");

        defBtnSettings.setOnClickListener(v -> showSettingsMenu(v));
        defBtnStart.setOnClickListener(v -> { tDefault.running = true; tDefault.startedAt = SystemClock.elapsedRealtime(); });
        defBtnStop.setOnClickListener(v -> stopTimerState(tDefault));
        defBtnReset.setOnClickListener(v -> resetTimerState(tDefault, "0:00:000"));

        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        btnRow.addView(defBtnSettings, btnLp);
        btnRow.addView(defBtnStart, btnLp);
        btnRow.addView(defBtnStop, btnLp);
        btnRow.addView(defBtnReset, btnLp);

        profileDefaultLayout.addView(btnRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.38f));
        profileDefaultLayout.setVisibility(View.GONE);
    }

    private void buildCustomLayout() {
        profileCustomLayout = new LinearLayout(this);
        profileCustomLayout.setOrientation(LinearLayout.VERTICAL);
        profileCustomLayout.setGravity(Gravity.CENTER_HORIZONTAL);
        profileCustomLayout.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        customT1 = makeTimerView(formatShort(customCountdownMs), Color.parseColor("#5EF2E8"), 0);
        customT2 = makeTimerView(formatShort(customCountdownMs), Color.parseColor("#F5E642"), 1);
        tCustom1 = makeState(customT1, true, customCountdownMs, formatShort(customCountdownMs), 0);
        tCustom2 = makeState(customT2, true, customCountdownMs, formatShort(customCountdownMs), 1);
        row1.addView(customT1, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        row1.addView(customT2, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        profileCustomLayout.addView(row1, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.22f));

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        customT3 = makeTimerView(formatShort(customCountdownMs), Color.parseColor("#E8202A"), 2);
        customT4 = makeTimerView("0:00:000", Color.WHITE, 3);
        tCustom3 = makeState(customT3, true, customCountdownMs, formatShort(customCountdownMs), 2);
        tCustom4 = makeState(customT4, false, 0L, "0:00:000", 3);
        row2.addView(customT3, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        row2.addView(customT4, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        profileCustomLayout.addView(row2, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.22f));

        TextView customInfo = new TextView(this);
        customInfo.setText("Custom Profile");
        customInfo.setTextColor(Color.WHITE);
        customInfo.setGravity(Gravity.CENTER);
        profileCustomLayout.addView(customInfo, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.24f));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        custBtnSettings = makeFlatButton("setting");
        custBtnStart = makeFlatButton("start");
        custBtnStop = makeFlatButton("stop");
        custBtnReset = makeFlatButton("reset");

        custBtnSettings.setOnClickListener(v -> showSettingsMenu(v));
        custBtnStart.setOnClickListener(v -> startCustomAll());
        custBtnStop.setOnClickListener(v -> stopCustomAll());
        custBtnReset.setOnClickListener(v -> resetCustomAll());

        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        btnRow.addView(custBtnSettings, btnLp);
        btnRow.addView(custBtnStart, btnLp);
        btnRow.addView(custBtnStop, btnLp);
        btnRow.addView(custBtnReset, btnLp);

        profileCustomLayout.addView(btnRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.32f));
        profileCustomLayout.setVisibility(View.GONE);
    }

    private void startFnafAll() {
        long now = SystemClock.elapsedRealtime();
        for (TimerState s : new TimerState[]{tFnafMain, tFnafSubLeft, tFnafSubRight, tFnafSubRed}) {
            if (!s.running) { s.startedAt = now; s.running = true; }
        }
        updateAllColorsByState();
    }

    private void stopFnafAll() {
        for (TimerState s : new TimerState[]{tFnafMain, tFnafSubLeft, tFnafSubRight, tFnafSubRed}) {
            if (s.running) { s.accumulated = s.currentMsInternal(); s.running = false; }
        }
        updateAllColorsByState();
    }

    private void resetFnafAll() {
        for (TimerState s : new TimerState[]{tFnafMain, tFnafSubLeft, tFnafSubRight, tFnafSubRed}) {
            s.running = false; s.accumulated = 0L;
            s.startedAt = SystemClock.elapsedRealtime();
            s.view.setText(s.idleText);
        }
        updateAllColorsByState();
    }

    private void startCustomAll() {
        long now = SystemClock.elapsedRealtime();
        for (TimerState s : new TimerState[]{tCustom1, tCustom2, tCustom3, tCustom4}) {
            if (!s.running) { s.startedAt = now; s.running = true; }
        }
        updateAllColorsByState();
    }

    private void stopCustomAll() {
        for (TimerState s : new TimerState[]{tCustom1, tCustom2, tCustom3, tCustom4}) {
            if (s.running) { s.accumulated = s.currentMsInternal(); s.running = false; }
        }
        updateAllColorsByState();
    }

    private void resetCustomAll() {
        for (TimerState s : new TimerState[]{tCustom1, tCustom2, tCustom3, tCustom4}) {
            s.running = false; s.accumulated = 0L;
            s.startedAt = SystemClock.elapsedRealtime();
            s.view.setText(s.idleText);
        }
        updateAllColorsByState();
    }

    private void stopTimerState(TimerState s) {
        if (s.running) {
            s.accumulated = s.currentMsInternal();
            s.running = false;
        }
        updateTimerColorState(s);
    }

    private void resetTimerState(TimerState s, String idle) {
        s.running = false;
        s.accumulated = 0L;
        s.startedAt = SystemClock.elapsedRealtime();
        s.view.setText(idle);
        updateTimerColorState(s);
    }

    private void applyAllFonts() {
        if (profileTopLeft != null) {
            profileTopLeft.setTypeface(profileFonts[0]);
            profileTopRight.setTypeface(profileFonts[1]);
            profileMidLeft.setTypeface(profileFonts[2]);
            profileMidRight.setTypeface(profileFonts[3]);
            mainTimer.setTypeface(profileFonts[3]);
            fnafMain.setTypeface(profileFonts[3]);
            fnafSubLeft.setTypeface(profileFonts[0]);
            fnafSubRight.setTypeface(profileFonts[1]);
            fnafSubRed.setTypeface(profileFonts[2]);
            defaultTimer.setTypeface(singleFont);
            customT1.setTypeface(profileFonts[0]);
            customT2.setTypeface(profileFonts[1]);
            customT3.setTypeface(profileFonts[2]);
            customT4.setTypeface(profileFonts[3]);
        }
    }

    private void updateTimerColorState(TimerState s) {
        if (s == null || s.view == null) return;
        if (s == tDefault || s.isDefaultMain) {
            s.view.setTextColor(s.running ? defaultRunColor : defaultPauseColor);
            return;
        }
        if (s == tFnafMain || s.isFnafMain) {
            s.view.setTextColor(s.running ? fnafRunColor : fnafPauseColor);
            return;
        }
        int idx = s.colorIndex;
        if (idx >= 0 && idx <= 3) {
            s.view.setTextColor(s.running ? profileRunColors[idx] : profilePauseColors[idx]);
        }
    }

    private void updateAllColorsByState() {
        updateTimerColorState(tLeft);
        updateTimerColorState(tTopRight);
        updateTimerColorState(tMidLeft);
        updateTimerColorState(tMidRight);
        updateTimerColorState(tMain);
        updateTimerColorState(tFnafMain);
        updateTimerColorState(tFnafSubLeft);
        updateTimerColorState(tFnafSubRight);
        updateTimerColorState(tFnafSubRed);
        updateTimerColorState(tDefault);
        updateTimerColorState(tCustom1);
        updateTimerColorState(tCustom2);
        updateTimerColorState(tCustom3);
        updateTimerColorState(tCustom4);
    }

    private void applyMode() {
        if (multiLayout == null) return;
        multiLayout.setVisibility(activeProfile == 0 ? View.VISIBLE : View.GONE);
        profileFnafLayout.setVisibility(activeProfile == 1 ? View.VISIBLE : View.GONE);
        profileDefaultLayout.setVisibility(activeProfile == 2 ? View.VISIBLE : View.GONE);
        profileCustomLayout.setVisibility(activeProfile == 3 ? View.VISIBLE : View.GONE);
        if (dragHandle != null) dragHandle.setVisibility(moveMode ? View.VISIBLE : View.GONE);
        applyAutoSizeConfig();
    }

    private int detectEdge(View v, MotionEvent e) {
        float x = e.getX(), y = e.getY();
        int w = v.getWidth(), h = v.getHeight();
        if (w <= 0 || h <= 0) return 0;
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
        winSizeScale = clamp(sizeScale, 0.5f, 2.0f);
        savePrefs();
        applyAutoSizeConfig();
        wm.updateViewLayout(container, params);
    }

    private void applySize(float newScale) {
        sizeScale = clamp(newScale, 0.5f, 1.8f);
        winSizeScale = sizeScale;
        int newW = Math.max(minW, Math.min(screenW - params.x, Math.round(dp(BASE_W_DP) * sizeScale)));
        int newH = Math.max(minH, Math.min(screenH - params.y, Math.round(dp(BASE_H_DP) * sizeScale)));
        params.width = newW;
        params.height = newH;
        savePrefs();
        applyAutoSizeConfig();
        wm.updateViewLayout(container, params);
    }

    private void applyWindowScaleFromSetting(float scale) {
        winSizeScale = clamp(scale, 0.5f, 2.0f);
        sizeScale = winSizeScale;
        int newW = Math.max(minW, Math.min(screenW - params.x, Math.round(dp(BASE_W_DP) * winSizeScale)));
        int newH = Math.max(minH, Math.min(screenH - params.y, Math.round(dp(BASE_H_DP) * winSizeScale)));
        params.width = newW;
        params.height = newH;
        savePrefs();
        applyAutoSizeConfig();
        wm.updateViewLayout(container, params);
    }

    private void applyAutoSizeConfig() {
        if (profileTopLeft == null) return;

        int padH = Math.max(dp(3), Math.round(dp(6) * clamp(sizeScale, 0.5f, 1.5f)));
        int padV = Math.max(dp(2), Math.round(dp(4) * clamp(sizeScale, 0.5f, 1.5f)));
        container.setPadding(padH, padV, padH, padV);

        configureAutoSize(profileTopLeft);
        configureAutoSize(profileTopRight);
        configureAutoSize(profileMidLeft);
        configureAutoSize(profileMidRight);
        configureAutoSize(mainTimer);
        configureAutoSize(fnafMain);
        configureAutoSize(fnafSubLeft);
        configureAutoSize(fnafSubRight);
        configureAutoSize(fnafSubRed);
        configureAutoSize(defaultTimer);
        configureAutoSize(customT1);
        configureAutoSize(customT2);
        configureAutoSize(customT3);
        configureAutoSize(customT4);

        float btnSp = 11f * Math.max(0.65f, sizeScale);
        Button[] allBtns = {btnSettings, btnStartAll, btnStopAll, btnResetAll,
                fnafBtnSettings, fnafBtnStart, fnafBtnStop, fnafBtnReset,
                defBtnSettings, defBtnStart, defBtnStop, defBtnReset,
                custBtnSettings, custBtnStart, custBtnStop, custBtnReset};
        for (Button b : allBtns) {
            if (b != null) b.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnSp);
        }
        container.requestLayout();
    }

    private void configureAutoSize(TextView tv) {
        tv.setAutoSizeTextTypeUniformWithConfiguration(
                4, 150, 1, TypedValue.COMPLEX_UNIT_SP);
        tv.setIncludeFontPadding(false);
        tv.setSingleLine(true);
        tv.setEllipsize(null);
        tv.setHorizontallyScrolling(false);
    }

    private void applyHudBackground() {
        if (container == null) return;
        if (hudUseImage && hudBgBitmapProc != null) {
            BitmapDrawable bd = new BitmapDrawable(getResources(), hudBgBitmapProc);
            bd.setTileModeXY(Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            container.setBackground(bd);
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
        tv.setPadding(dp(1), dp(1), dp(1), dp(1));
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
        s.colorIndex = profileIndex;
        s.view.setOnClickListener(v -> onTimerClick(s));
        return s;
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
            resetTimerState(s, s.idleText);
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
        updateTimerColorState(s);
    }

    private void onDefaultClick() {
        onTimerClick(tDefault);
    }

    private void updateTimerView(TimerState s) {
        long ms = s.currentMs();
        if (s.countdown) {
            s.view.setText(formatShort(ms));
        } else {
            s.view.setText(formatPrecise(ms));
        }
    }

    private void startAllMulti() {
        long now = SystemClock.elapsedRealtime();
        for (TimerState s : new TimerState[]{tLeft, tTopRight, tMidLeft, tMidRight, tMain}) {
            if (!s.running) { s.startedAt = now; s.running = true; }
        }
        updateAllColorsByState();
    }

    private void stopAllMulti() {
        for (TimerState s : new TimerState[]{tLeft, tTopRight, tMidLeft, tMidRight, tMain}) {
            if (s.running) { s.accumulated = s.currentMsInternal(); s.running = false; }
        }
        updateAllColorsByState();
    }

    private void resetAllMulti() {
        for (TimerState s : new TimerState[]{tLeft, tTopRight, tMidLeft, tMidRight, tMain}) {
            s.running = false; s.accumulated = 0L;
            s.startedAt = SystemClock.elapsedRealtime();
            s.view.setText(s.idleText);
        }
        updateAllColorsByState();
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
        b.setPadding(dp(1), 0, dp(1), 0);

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
            BitmapDrawable bd = new BitmapDrawable(getResources(), menuBgBitmap);
            bd.setTileModeXY(Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            box.setBackground(bd);
        } else if (menuThemeMode == 3) {
            box.setBackgroundColor(menuCustomBg);
        } else {
            box.setBackgroundColor(isMenuDark() ? Color.BLACK : Color.WHITE);
        }
    }

    private void showPopup(PopupWindow pw, View anchor) {
        pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        pw.setElevation(0f);
        pw.setOutsideTouchable(true);
        pw.setFocusable(true);
        pw.setTouchInterceptor((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_OUTSIDE) {
                pw.dismiss();
                if (moveMode) setMoveMode(false);
                return true;
            }
            return false;
        });
        pw.showAsDropDown(anchor, 0, 0);
    }

    private void setMoveMode(boolean enable) {
        moveMode = enable;
        savePrefs();
        if (dragHandle != null) dragHandle.setVisibility(moveMode ? View.VISIBLE : View.GONE);
        if (!enable) {
            clampPosition();
            wm.updateViewLayout(container, params);
        } else {
            if (activePopup != null && activePopup.isShowing()) activePopup.dismiss();
        }
    }

    @SuppressWarnings("deprecation")
    private void showSettingsMenu(View anchor) {
        if (activePopup != null && activePopup.isShowing()) { activePopup.dismiss(); return; }

        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(menu);
        menu.setMinimumWidth(dp(220));

        String profileName = activeProfile == 0 ? "Multi" : (activeProfile == 1 ? "FNAF 1" : (activeProfile == 2 ? "Default" : "Custom"));
        addMenuItem(menu, "Profile: " + profileName, false, v -> {
            activeProfile = (activeProfile + 1) % 4;
            savePrefs();
            applyMode();
            activePopup.dismiss();
        });
        addMenuItem(menu, "Size menu", false, v -> { activePopup.dismiss(); showMenuSizeMenu(anchor); });
        addMenuItem(menu, "Window size", false, v -> { activePopup.dismiss(); showWindowSizeMenu(anchor); });
        addMenuItem(menu, moveMode ? "Move Mode: ON" : "Move Mode: OFF", moveMode, v -> {
            setMoveMode(!moveMode);
            activePopup.dismiss();
        });
        addMenuItem(menu, "Menu theme", false, v -> { activePopup.dismiss(); showMenuThemeMenu(anchor); });
        addMenuItem(menu, "Background color", false, v -> { activePopup.dismiss(); showBgColorPicker(anchor); });
        addMenuItem(menu, "Timer colors", false, v -> { activePopup.dismiss(); showTimerThemeMenu(anchor); });
        addMenuItem(menu, "Custom Font", false, v -> { activePopup.dismiss(); showFontPickTargetMenu(anchor); });
        addMenuItem(menu, "Profile Settings", false, v -> { activePopup.dismiss(); showProfileSettingsMenu(anchor); });
        addMenuItem(menu, "Reset Position", false, v -> {
            params.x = Math.max(0, (screenW - params.width) / 2);
            params.y = Math.max(dp(40), (int) (screenH * 0.15f));
            clampPosition();
            wm.updateViewLayout(container, params);
            activePopup.dismiss();
        });
        addMenuItem(menu, "Exit", false, v -> {
            activePopup.dismiss();
            removeHud();
            stopSelf();
        });

        activePopup = new PopupWindow(menu, dp(240), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        showPopup(activePopup, anchor);
    }

    private void showWindowSizeMenu(View anchor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(box);
        box.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView title = new TextView(this);
        title.setText("Window size (0.5x - 2.0x)");
        title.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        box.addView(title);

        int cur = (int) Math.round(winSizeScale * 100);
        addSliderRow(box, "Scale %", 50, 200, cur, p -> {
            winSizeScale = p / 100f;
            applyWindowScaleFromSetting(winSizeScale);
        });

        addMenuItem(box, "Apply", false, v -> activePopup.dismiss());

        activePopup = new PopupWindow(box, dp(230), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        showPopup(activePopup, anchor);
    }

    private void showMenuSizeMenu(View anchor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(box);
        box.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView title = new TextView(this);
        title.setText("Menu size (0.25x - 3x)");
        title.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        box.addView(title);

        int cur = Math.max(25, Math.min(300, Math.round(menuSizeScale * 100)));
        addSliderRow(box, "Scale %", 25, 300, cur, p -> {
            menuSizeScale = p / 100f;
            savePrefs();
        });

        addMenuItem(box, "Custom...", false, v -> {
            activePopup.dismiss();
            showCustomMenuSizeInput(anchor);
        });

        activePopup = new PopupWindow(box, dp(240), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        showPopup(activePopup, anchor);
    }

    private void showCustomMenuSizeInput(View anchor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(box);
        box.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView lbl = new TextView(this);
        lbl.setText("Menu size (0.25x a 3x):");
        lbl.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        box.addView(lbl);

        EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        et.setText(String.format("%.2f", menuSizeScale));
        et.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        box.addView(et);

        TextView btnApply = new TextView(this);
        btnApply.setText("Apply");
        btnApply.setPadding(dp(12), dp(8), dp(12), dp(8));
        btnApply.setGravity(Gravity.CENTER);
        btnApply.setBackgroundColor(HIGHLIGHT_BLUE);
        btnApply.setTextColor(Color.WHITE);
        btnApply.setOnClickListener(v -> {
            try {
                float val = Float.parseFloat(et.getText().toString().replace(",", "."));
                menuSizeScale = clamp(val, 0.25f, 3.0f);
                savePrefs();
            } catch (Throwable ignored) {}
            activePopup.dismiss();
        });
        box.addView(btnApply);

        activePopup = new PopupWindow(box, dp(220), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        showPopup(activePopup, anchor);
    }

    private void showProfileSettingsMenu(View anchor) {
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(menu);
        menu.setMinimumWidth(dp(220));

        if (activeProfile == 0) {
            for (int i = 0; i < 4; i++) {
                final int idx = i;
                addMenuItem(menu, "Profile " + (i + 1) + " Time...", false, v -> {
                    activePopup.dismiss();
                    showTimeInputForMulti(idx, anchor);
                });
            }
        } else if (activeProfile == 3) {
            addMenuItem(menu, "Countdown Time...", false, v -> {
                activePopup.dismiss();
                showCustomTimeInput(anchor);
            });
        } else {
            addMenuItem(menu, "Nothing to configure here", false, v -> activePopup.dismiss());
        }

        activePopup = new PopupWindow(menu, dp(230), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        showPopup(activePopup, anchor);
    }

    private void showTimeInputForMulti(int idx, View anchor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(box);
        box.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView lbl = new TextView(this);
        lbl.setText("Time in ms for Profile " + (idx + 1) + ":");
        lbl.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        box.addView(lbl);

        EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setText(String.valueOf(profileDefaultFromMs[idx]));
        et.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        box.addView(et);

        TextView btnApply = new TextView(this);
        btnApply.setText("Apply");
        btnApply.setPadding(dp(12), dp(8), dp(12), dp(8));
        btnApply.setGravity(Gravity.CENTER);
        btnApply.setBackgroundColor(HIGHLIGHT_BLUE);
        btnApply.setTextColor(Color.WHITE);
        btnApply.setOnClickListener(v -> {
            try {
                long val = Long.parseLong(et.getText().toString());
                profileDefaultFromMs[idx] = Math.max(100L, val);
                savePrefs();
                updateMultiStateTimes();
            } catch (Throwable ignored) {}
            activePopup.dismiss();
        });
        box.addView(btnApply);

        activePopup = new PopupWindow(box, dp(220), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        showPopup(activePopup, anchor);
    }

    private void updateMultiStateTimes() {
        tLeft.countdownFrom = profileDefaultFromMs[0];
        tTopRight.countdownFrom = profileDefaultFromMs[1];
        tMidLeft.countdownFrom = profileDefaultFromMs[2];
        tMidRight.countdownFrom = profileDefaultFromMs[3];
        resetAllMulti();
    }

    private void showCustomTimeInput(View anchor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(box);
        box.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView lbl = new TextView(this);
        lbl.setText("Custom countdown in ms:");
        lbl.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        box.addView(lbl);

        EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setText(String.valueOf(customCountdownMs));
        et.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        box.addView(et);

        TextView btnApply = new TextView(this);
        btnApply.setText("Apply");
        btnApply.setPadding(dp(12), dp(8), dp(12), dp(8));
        btnApply.setGravity(Gravity.CENTER);
        btnApply.setBackgroundColor(HIGHLIGHT_BLUE);
        btnApply.setTextColor(Color.WHITE);
        btnApply.setOnClickListener(v -> {
            try {
                int val = Integer.parseInt(et.getText().toString());
                customCountdownMs = Math.max(100, val);
                savePrefs();
                tCustom1.countdownFrom = customCountdownMs;
                tCustom2.countdownFrom = customCountdownMs;
                tCustom3.countdownFrom = customCountdownMs;
                tCustom1.idleText = formatShort(customCountdownMs);
                tCustom2.idleText = formatShort(customCountdownMs);
                tCustom3.idleText = formatShort(customCountdownMs);
                resetCustomAll();
            } catch (Throwable ignored) {}
            activePopup.dismiss();
        });
        box.addView(btnApply);

        activePopup = new PopupWindow(box, dp(220), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        showPopup(activePopup, anchor);
    }

    private void launchPick(String extraKey, int value) {
        Intent launch = new Intent(this, MainActivity.class);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        launch.putExtra(extraKey, value);
        startActivity(launch);
    }

    private void showFontPickTargetMenu(View anchor) {
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(menu);
        menu.setMinimumWidth(dp(220));

        addMenuItem(menu, "Set Font All...", false, v -> { activePopup.dismiss(); launchPick("pickFontProfile", 5); });
        addMenuItem(menu, "Default Timer...", false, v -> { activePopup.dismiss(); launchPick("pickFontProfile", 0); });
        addMenuItem(menu, "Profile 1 (Azul)...", false, v -> { activePopup.dismiss(); launchPick("pickFontProfile", 1); });
        addMenuItem(menu, "Profile 2 (Roxo)...", false, v -> { activePopup.dismiss(); launchPick("pickFontProfile", 2); });
        addMenuItem(menu, "Profile 3 (Vermelho)...", false, v -> { activePopup.dismiss(); launchPick("pickFontProfile", 3); });
        addMenuItem(menu, "Profile Main...", false, v -> { activePopup.dismiss(); launchPick("pickFontProfile", 4); });

        activePopup = new PopupWindow(menu, dp(230), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        showPopup(activePopup, anchor);
    }

    private void showMenuThemeMenu(View anchor) {
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(menu);
        menu.setMinimumWidth(dp(200));

        addMenuItem(menu, "System", menuThemeMode == 0, v -> { menuThemeMode = 0; savePrefs(); activePopup.dismiss(); });
        addMenuItem(menu, "Black", menuThemeMode == 1, v -> { menuThemeMode = 1; savePrefs(); activePopup.dismiss(); });
        addMenuItem(menu, "White", menuThemeMode == 2, v -> { menuThemeMode = 2; savePrefs(); activePopup.dismiss(); });
        addMenuItem(menu, "Custom RGB...", menuThemeMode == 3, v -> { activePopup.dismiss(); showMenuCustomColorPicker(anchor); });
        addMenuItem(menu, "Import Image...", menuThemeMode == 4, v -> { activePopup.dismiss(); launchPick("pickImageTarget", 0); });

        activePopup = new PopupWindow(menu, dp(210), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        showPopup(activePopup, anchor);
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
                    savePrefs();
                    styleMenuContainer(box);
                }
                @Override public void onStartTrackingTouch(SeekBar s) {}
                @Override public void onStopTrackingTouch(SeekBar s) {}
            });
            box.addView(sb);
        }

        activePopup = new PopupWindow(box, dp(220), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        showPopup(activePopup, anchor);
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
                hudUseImage = false;
                savePrefs();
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
                    hudUseImage = false;
                    savePrefs();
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
                hudUseImage = false;
                savePrefs();
                applyHudBackground();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        box.addView(alpha);

        addMenuItem(box, "Import Image...", false, v -> { activePopup.dismiss(); launchPick("pickImageTarget", 1); });
        if (hudBgBitmapRaw != null) {
            addMenuItem(box, "Image Adjustments...", false, v -> { activePopup.dismiss(); showImageAdjustments(anchor); });
        }

        activePopup = new PopupWindow(box, dp(230), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        showPopup(activePopup, anchor);
    }

    private void showImageAdjustments(View anchor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(box);
        box.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView title = new TextView(this);
        title.setText("Image Adjustments");
        title.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        box.addView(title);

        addSliderRow(box, "Sharpness", 0, 100, (int) (imgSharp * 100), p -> {
            imgSharp = p / 100f;
            processHudBitmap();
            applyHudBackground();
            savePrefs();
        });
        addSliderRow(box, "Gamma", 20, 300, (int) (imgGamma * 100), p -> {
            imgGamma = p / 100f;
            processHudBitmap();
            applyHudBackground();
            savePrefs();
        });
        addSliderRow(box, "Saturation", 0, 300, (int) (imgSat * 100), p -> {
            imgSat = p / 100f;
            processHudBitmap();
            applyHudBackground();
            savePrefs();
        });
        addSliderRow(box, "Opacity", 0, 100, (int) (imgAlpha * 100), p -> {
            imgAlpha = p / 100f;
            processHudBitmap();
            applyHudBackground();
            savePrefs();
        });
        addMenuItem(box, "Back to RGB (Solid)", false, v -> {
            hudUseImage = false;
            savePrefs();
            applyHudBackground();
            activePopup.dismiss();
        });

        activePopup = new PopupWindow(box, dp(240), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        showPopup(activePopup, anchor);
    }

    private interface IntCallback { void onValue(int v); }

    private void addSliderRow(LinearLayout parent, String label, int min, int max, int cur, IntCallback cb) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        parent.addView(tv);

        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgress(Math.max(0, cur - min));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                cb.onValue(p + min);
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        parent.addView(sb);
    }

    private void showTimerThemeMenu(View anchor) {
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(menu);
        menu.setMinimumWidth(dp(230));

        String[] profiles;
        if (activeProfile == 0) {
            profiles = new String[]{"Timer 1 (Blue)", "Timer 2 (Purple)", "Timer 3 (Red)", "Timer 4 (White)", "Main Timer"};
        } else if (activeProfile == 1) {
            profiles = new String[]{"FNAF 1 Main"};
        } else if (activeProfile == 2) {
            profiles = new String[]{"Default Timer"};
        } else {
            profiles = new String[]{"Custom 1", "Custom 2", "Custom 3", "Custom 4"};
        }

        for (int i = 0; i < profiles.length; i++) {
            final int idx = i;
            addMenuItem(menu, profiles[i], false, v -> {
                activePopup.dismiss();
                showColorPickerForTimer(idx, anchor);
            });
        }

        activePopup = new PopupWindow(menu, dp(240), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        showPopup(activePopup, anchor);
    }

    private void showColorPickerForTimer(int profileIndex, View anchor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(box);
        box.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView title = new TextView(this);
        title.setText("Timer Colors");
        title.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        box.addView(title);

        TextView lblRun = new TextView(this);
        lblRun.setText("RUNNING color");
        lblRun.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        lblRun.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        box.addView(lblRun);

        int curRun = activeProfile == 0 ? profileRunColors[profileIndex]
                : (activeProfile == 1 ? fnafRunColor : (activeProfile == 2 ? defaultRunColor : profileRunColors[profileIndex]));
        addColorControls(box, curRun, c -> {
            if (activeProfile == 0 || activeProfile == 3) profileRunColors[profileIndex] = c;
            else if (activeProfile == 1) fnafRunColor = c;
            else defaultRunColor = c;
            savePrefs();
            updateAllColorsByState();
        });

        TextView lblPause = new TextView(this);
        lblPause.setText("PAUSE color");
        lblPause.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        lblPause.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        lblPause.setPadding(0, dp(8), 0, 0);
        box.addView(lblPause);

        int curPause = activeProfile == 0 ? profilePauseColors[profileIndex]
                : (activeProfile == 1 ? fnafPauseColor : (activeProfile == 2 ? defaultPauseColor : profilePauseColors[profileIndex]));
        addColorControls(box, curPause, c -> {
            if (activeProfile == 0 || activeProfile == 3) profilePauseColors[profileIndex] = c;
            else if (activeProfile == 1) fnafPauseColor = c;
            else defaultPauseColor = c;
            savePrefs();
            updateAllColorsByState();
        });

        activePopup = new PopupWindow(box, dp(240), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        showPopup(activePopup, anchor);
    }

    private void addColorControls(LinearLayout parent, int initialColor, IntCallback onChange) {
        int[] palette = {
                Color.WHITE, Color.parseColor("#1A5CFF"), Color.parseColor("#9B7BFF"),
                Color.parseColor("#D91AFF"), Color.parseColor("#22FF22"), Color.parseColor("#E8202A")
        };
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(4), 0, dp(4));
        for (int c : palette) {
            View swatch = new View(this);
            swatch.setBackgroundColor(c);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(24), dp(24));
            lp.setMargins(dp(3), 0, dp(3), 0);
            swatch.setLayoutParams(lp);
            swatch.setOnClickListener(v -> onChange.onValue(c));
            row.addView(swatch);
        }
        parent.addView(row);

        final int[] rgb = {Color.red(initialColor), Color.green(initialColor), Color.blue(initialColor)};
        for (int i = 0; i < 3; i++) {
            final int ch = i;
            SeekBar sb = new SeekBar(this);
            sb.setMax(255);
            sb.setProgress(rgb[i]);
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                    rgb[ch] = p;
                    onChange.onValue(Color.rgb(rgb[0], rgb[1], rgb[2]));
                }
                @Override public void onStartTrackingTouch(SeekBar s) {}
                @Override public void onStopTrackingTouch(SeekBar s) {}
            });
            parent.addView(sb);
        }
    }

    private void addMenuItem(LinearLayout parent, String label, boolean selected, View.OnClickListener onClick) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f * menuSizeScale);
        tv.setPadding(dp(14), dp(10), dp(14), dp(10));
        tv.setSingleLine(true);
        tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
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

    private String formatPrecise(long ms) {
        long minutes = ms / 60000, seconds = (ms / 1000) % 60, millis = ms % 1000;
        return String.format("%d:%02d:%03d", minutes, seconds, millis);
    }

    private String formatShort(long ms) {
        long seconds = ms / 1000;
        long millis = ms % 1000;
        return String.format("%d:%02d.%d", seconds / 60, seconds % 60, millis / 100);
    }

    @Override public void onDestroy() {
        removeHud();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
