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
    private static final String K_SINGLE_MODE = "single_mode";
    private static final String K_HUD_USE_IMAGE = "hud_use_image";
    private static final String K_MENU_SIZE = "menu_size";
    private static final String K_MOVE_MODE = "move_mode";

    private static final String K_SHARP = "img_sharp";
    private static final String K_GAMMA = "img_gamma";
    private static final String K_SAT = "img_sat";
    private static final String K_ALPHA = "img_alpha";

    private WindowManager wm;
    private LinearLayout container;
    private WindowManager.LayoutParams params;

    private LinearLayout multiLayout;
    private LinearLayout singleLayout;

    private TextView profileTopLeft, profileTopRight, profileMidRight, mainTimer, singleTimer;
    private Button btnSettings, btnStartAll, btnStopAll, btnResetAll;
    private Button singleBtnSettings, singleBtnStart, singleBtnStop, singleBtnReset;

    private boolean singleMode = false;
    private boolean moveMode = false;
    private float menuSizeScale = 1.0f;

    private int menuThemeMode = 1;
    private int menuCustomBg = Color.BLACK;
    private int hudBgColor = Color.BLACK;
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
    private static final int BASE_H_DP = 180;

    private final Typeface[] profileFonts = new Typeface[4];
    private final int[] profileFontId = {0, 0, 0, 0};
    private final String[] profileFontUri = {null, null, null, null};

    private final int[] profileRunColors = {
            Color.parseColor("#1A5CFF"),
            Color.parseColor("#9B7BFF"),
            Color.parseColor("#D91AFF"),
            Color.WHITE
    };
    private final int[] profilePauseColors = {
            Color.parseColor("#1A5CFF"),
            Color.parseColor("#9B7BFF"),
            Color.parseColor("#D91AFF"),
            Color.WHITE
    };

    private int singleRunColor = Color.parseColor("#22FF22");
    private int singlePauseColor = Color.parseColor("#22FF22");
    private Typeface singleFont = Typeface.DEFAULT_BOLD;
    private String singleFontUri = null;

    private boolean pinching = false;
    private float pinchStartDist = 0f, pinchStartScale = 1.0f;

    private int edgeMode = 0;
    private float edgeStartRawX = 0f, edgeStartRawY = 0f;
    private int edgeStartW = 0, edgeStartH = 0, edgeStartX = 0, edgeStartY = 0;
    private static final int EDGE_PX = 24;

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
            if (container == null) return;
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

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private void loadPrefs() {
        SharedPreferences p = prefs();
        hudBgColor = p.getInt(K_HUD_COLOR, Color.BLACK);
        menuCustomBg = p.getInt(K_MENU_COLOR, Color.BLACK);
        menuThemeMode = p.getInt(K_MENU_MODE, 1);
        singleMode = p.getBoolean(K_SINGLE_MODE, false);
        hudUseImage = p.getBoolean(K_HUD_USE_IMAGE, false);
        menuSizeScale = clamp(p.getFloat(K_MENU_SIZE, 1.0f), 0.5f, 35.0f);
        moveMode = p.getBoolean(K_MOVE_MODE, false);

        imgSharp = p.getFloat(K_SHARP, 0.0f);
        imgGamma = p.getFloat(K_GAMMA, 1.0f);
        imgSat = p.getFloat(K_SAT, 1.0f);
        imgAlpha = p.getFloat(K_ALPHA, 1.0f);

        singleRunColor = p.getInt("single_run_color", Color.parseColor("#22FF22"));
        singlePauseColor = p.getInt("single_pause_color", Color.parseColor("#22FF22"));
        singleFontUri = p.getString("single_font_uri", null);
        singleFont = singleFontUri != null ? FontHelper.loadTypeface(this, Uri.parse(singleFontUri)) : Typeface.DEFAULT_BOLD;
        if (singleFont == null) singleFont = Typeface.DEFAULT_BOLD;

        int[] defRun = {Color.parseColor("#1A5CFF"), Color.parseColor("#9B7BFF"), Color.parseColor("#D91AFF"), Color.WHITE};
        int[] defPause = {Color.parseColor("#1A5CFF"), Color.parseColor("#9B7BFF"), Color.parseColor("#D91AFF"), Color.WHITE};
        for (int i = 0; i < 4; i++) {
            profileRunColors[i] = p.getInt("profile_run_color_" + i, defRun[i]);
            profilePauseColors[i] = p.getInt("profile_pause_color_" + i, defPause[i]);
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
        e.putBoolean(K_SINGLE_MODE, singleMode);
        e.putBoolean(K_HUD_USE_IMAGE, hudUseImage);
        e.putFloat(K_MENU_SIZE, menuSizeScale);
        e.putBoolean(K_MOVE_MODE, moveMode);
        e.putFloat(K_SHARP, imgSharp);
        e.putFloat(K_GAMMA, imgGamma);
        e.putFloat(K_SAT, imgSat);
        e.putFloat(K_ALPHA, imgAlpha);

        e.putInt("single_run_color", singleRunColor);
        e.putInt("single_pause_color", singlePauseColor);
        e.putString("single_font_uri", singleFontUri);

        for (int i = 0; i < 4; i++) {
            e.putInt("profile_run_color_" + i, profileRunColors[i]);
            e.putInt("profile_pause_color_" + i, profilePauseColors[i]);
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
                            singleTimer.setTypeface(tf);
                        } else if (profile == 1) {
                            profileFonts[0] = tf;
                            profileFontUri[0] = uriStr;
                            profileFontId[0] = 3;
                            profileTopLeft.setTypeface(tf);
                        } else if (profile == 2) {
                            profileFonts[1] = tf;
                            profileFontUri[1] = uriStr;
                            profileFontId[1] = 3;
                            profileTopRight.setTypeface(tf);
                        } else if (profile == 3) {
                            profileFonts[2] = tf;
                            profileFontUri[2] = uriStr;
                            profileFontId[2] = 3;
                            profileMidRight.setTypeface(tf);
                        } else if (profile == 4) {
                            profileFonts[3] = tf;
                            profileFontUri[3] = uriStr;
                            profileFontId[3] = 3;
                            mainTimer.setTypeface(tf);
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
        minW = dp(160);
        minH = dp(90);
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
        container.setWeightSum(1f);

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
        profileMidRight = makeTimerView("5:000", profilePauseColors[2], 2);

        tLeft = makeState(profileTopLeft, true, 5000L, "5:000", 0);
        tTopRight = makeState(profileTopRight, true, 5000L, "5:000", 1);
        tMidRight = makeState(profileMidRight, true, 5000L, "5:000", 2);

        LinearLayout rightCol = new LinearLayout(this);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        rightCol.setGravity(Gravity.END);
        rightCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        rightCol.addView(profileTopRight, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        rightCol.addView(profileMidRight, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        topRow.addView(profileTopLeft, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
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
        btnStartAll.setOnClickListener(v -> startAll());
        btnStopAll.setOnClickListener(v -> stopAll());
        btnResetAll.setOnClickListener(v -> resetAll());

        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        btnRow.addView(btnSettings, btnLp);
        btnRow.addView(btnStartAll, btnLp);
        btnRow.addView(btnStopAll, btnLp);
        btnRow.addView(btnResetAll, btnLp);

        multiLayout.addView(btnRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.20f));

        singleLayout = new LinearLayout(this);
        singleLayout.setOrientation(LinearLayout.VERTICAL);
        singleLayout.setGravity(Gravity.CENTER);
        singleLayout.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT));

        singleTimer = new TextView(this);
        singleTimer.setText("0.00");
        singleTimer.setTextColor(singlePauseColor);
        singleTimer.setTypeface(singleFont);
        singleTimer.setGravity(Gravity.CENTER);
        singleTimer.setSingleLine(true);
        singleTimer.setMaxLines(1);
        singleTimer.setIncludeFontPadding(false);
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

        sBtnRow.addView(singleBtnSettings, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        sBtnRow.addView(singleBtnStart, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        sBtnRow.addView(singleBtnStop, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        sBtnRow.addView(singleBtnReset, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        singleLayout.addView(sBtnRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.38f));

        container.addView(multiLayout);
        container.addView(singleLayout);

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
                        if (singleMode) {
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

    private void applyAllFonts() {
        if (profileTopLeft != null) {
            profileTopLeft.setTypeface(profileFonts[0]);
            profileTopRight.setTypeface(profileFonts[1]);
            profileMidRight.setTypeface(profileFonts[2]);
            mainTimer.setTypeface(profileFonts[3]);
            singleTimer.setTypeface(singleFont);
        }
    }

    private void updateTimerColorState(TimerState s) {
        if (s == null || s.view == null) return;
        if (s == tSingle) {
            s.view.setTextColor(s.running ? singleRunColor : singlePauseColor);
            return;
        }
        int idx = s.profileIndex;
        if (idx < 0 || idx > 3) return;
        s.view.setTextColor(s.running ? profileRunColors[idx] : profilePauseColors[idx]);
    }

    private void updateAllColorsByState() {
        updateTimerColorState(tLeft);
        updateTimerColorState(tTopRight);
        updateTimerColorState(tMidRight);
        updateTimerColorState(tMain);
        updateTimerColorState(tSingle);
    }

    private void applyMode() {
        if (multiLayout == null || singleLayout == null) return;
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

        int padH = Math.max(dp(3), Math.round(dp(6) * clamp(sizeScale, 0.5f, 1.5f)));
        int padV = Math.max(dp(2), Math.round(dp(4) * clamp(sizeScale, 0.5f, 1.5f)));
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
        s.profileIndex = profileIndex;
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
            s.running = false;
            s.accumulated = 0L;
            s.startedAt = now;
            s.lastClickAt = 0L;
            s.view.setText(s.countdown ? formatThree(s.countdownFrom) : "0:00:000");
            updateTimerColorState(s);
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

    private void onSingleClick() {
        long now = SystemClock.elapsedRealtime();
        if (now - tSingle.lastClickAt < 300) {
            tSingle.running = false;
            tSingle.accumulated = 0L;
            tSingle.startedAt = now;
            tSingle.lastClickAt = 0L;
            singleTimer.setText("0.00");
            updateTimerColorState(tSingle);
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
        updateTimerColorState(tSingle);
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
        updateAllColorsByState();
    }

    private void stopAll() {
        for (TimerState s : new TimerState[]{tLeft, tTopRight, tMidRight, tMain}) {
            if (s.running) { s.accumulated = s.currentMsInternal(); s.running = false; }
        }
        updateAllColorsByState();
    }

    private void resetAll() {
        for (TimerState s : new TimerState[]{tLeft, tTopRight, tMidRight, tMain}) {
            s.running = false; s.accumulated = 0L;
            s.startedAt = SystemClock.elapsedRealtime();
            s.view.setText(s.countdown ? "5:000" : "0:00:000");
        }
        updateAllColorsByState();
    }

    private void startSingle() {
        if (!tSingle.running) {
            tSingle.startedAt = SystemClock.elapsedRealtime();
            tSingle.running = true;
            updateTimerColorState(tSingle);
        }
    }

    private void stopSingle() {
        if (tSingle.running) {
            tSingle.accumulated = tSingle.currentMsInternal();
            tSingle.running = false;
            updateTimerColorState(tSingle);
        }
    }

    private void resetSingle() {
        tSingle.running = false;
        tSingle.accumulated = 0L;
        tSingle.startedAt = SystemClock.elapsedRealtime();
        singleTimer.setText("0.00");
        updateTimerColorState(tSingle);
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

    private void dismissPopupOnOutsideTouch(PopupWindow pw, View anchor) {
        pw.setOutsideTouchable(true);
        pw.setFocusable(true);
        pw.setTouchInterceptor((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_OUTSIDE ||
                    event.getAction() == MotionEvent.ACTION_DOWN) {
                pw.dismiss();
                if (moveMode) {
                    setMoveMode(false);
                }
                return false;
            }
            return false;
        });
    }

    private void setMoveMode(boolean enable) {
        moveMode = enable;
        savePrefs();
        if (!enable) {
            clampPosition();
            wm.updateViewLayout(container, params);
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
            savePrefs();
            applyMode();
            activePopup.dismiss();
        });
        addMenuItem(menu, "Menu theme", false, v -> { activePopup.dismiss(); showMenuThemeMenu(anchor); });
        addMenuItem(menu, "Background color", false, v -> { activePopup.dismiss(); showBgColorPicker(anchor); });
        addMenuItem(menu, "Timer colors", false, v -> { activePopup.dismiss(); showTimerThemeMenu(anchor); });
        addMenuItem(menu, "Custom Font", false, v -> { activePopup.dismiss(); showFontPickTargetMenu(anchor); });
        addMenuItem(menu, "Size menu", false, v -> { activePopup.dismiss(); showMenuSizeMenu(anchor); });
        addMenuItem(menu, moveMode ? "Move mode: ON (toque fora p/ sair)" : "Move mode: OFF", moveMode, v -> {
            setMoveMode(!moveMode);
            activePopup.dismiss();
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
        addMenuItem(menu, "Exit", false, v -> {
            activePopup.dismiss();
            removeHud();
            stopSelf();
        });

        activePopup = new PopupWindow(menu, dp(200), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        dismissPopupOnOutsideTouch(activePopup, anchor);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    private void showMenuSizeMenu(View anchor) {
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(menu);
        menu.setMinimumWidth(dp(220));

        addMenuItem(menu, "Default (1x)", Math.abs(menuSizeScale - 1.0f) < 0.05f, v -> {
            menuSizeScale = 1.0f;
            savePrefs();
            activePopup.dismiss();
        });
        addMenuItem(menu, "Compact (0.8x)", Math.abs(menuSizeScale - 0.8f) < 0.05f, v -> {
            menuSizeScale = 0.8f;
            savePrefs();
            activePopup.dismiss();
        });
        addMenuItem(menu, "Large (2x)", Math.abs(menuSizeScale - 2.0f) < 0.05f, v -> {
            menuSizeScale = 2.0f;
            savePrefs();
            activePopup.dismiss();
        });
        addMenuItem(menu, "Personalizado...", false, v -> {
            activePopup.dismiss();
            showCustomMenuSizeInput(anchor);
        });

        activePopup = new PopupWindow(menu, dp(230), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        dismissPopupOnOutsideTouch(activePopup, anchor);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    private void showCustomMenuSizeInput(View anchor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(box);
        box.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView lbl = new TextView(this);
        lbl.setText("Tamanho do menu (0.5x a 35x):");
        lbl.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        box.addView(lbl);

        EditText et = new EditText(this);
        et.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        et.setText(String.format("%.2f", menuSizeScale));
        et.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        box.addView(et);

        TextView btnApply = new TextView(this);
        btnApply.setText("Aplicar");
        btnApply.setPadding(dp(12), dp(8), dp(12), dp(8));
        btnApply.setGravity(Gravity.CENTER);
        btnApply.setBackgroundColor(HIGHLIGHT_BLUE);
        btnApply.setTextColor(Color.WHITE);
        btnApply.setOnClickListener(v -> {
            try {
                float val = Float.parseFloat(et.getText().toString().replace(",", "."));
                menuSizeScale = clamp(val, 0.5f, 35.0f);
                savePrefs();
            } catch (Throwable ignored) {}
            activePopup.dismiss();
        });
        box.addView(btnApply);

        activePopup = new PopupWindow(box, dp(220), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        dismissPopupOnOutsideTouch(activePopup, anchor);
        activePopup.showAsDropDown(anchor, 0, 0);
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

        addMenuItem(menu, "Set Font All...", false, v -> {
            activePopup.dismiss();
            launchPick("pickFontProfile", 5);
        });
        addMenuItem(menu, "Single Timer...", false, v -> {
            activePopup.dismiss();
            launchPick("pickFontProfile", 0);
        });
        addMenuItem(menu, "Profile 1 (Azul/Esq)...", false, v -> {
            activePopup.dismiss();
            launchPick("pickFontProfile", 1);
        });
        addMenuItem(menu, "Profile 2 (Roxo/Cima)...", false, v -> {
            activePopup.dismiss();
            launchPick("pickFontProfile", 2);
        });
        addMenuItem(menu, "Profile 3 (Magenta/Baixo)...", false, v -> {
            activePopup.dismiss();
            launchPick("pickFontProfile", 3);
        });
        addMenuItem(menu, "Profile Default (Principal)...", false, v -> {
            activePopup.dismiss();
            launchPick("pickFontProfile", 4);
        });

        activePopup = new PopupWindow(menu, dp(230), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        dismissPopupOnOutsideTouch(activePopup, anchor);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    private void showMenuThemeMenu(View anchor) {
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(menu);
        menu.setMinimumWidth(dp(200));

        addMenuItem(menu, "System", menuThemeMode == 0, v -> { menuThemeMode = 0; savePrefs(); activePopup.dismiss(); showSettingsMenu(anchor); });
        addMenuItem(menu, "Black", menuThemeMode == 1, v -> { menuThemeMode = 1; savePrefs(); activePopup.dismiss(); showSettingsMenu(anchor); });
        addMenuItem(menu, "White", menuThemeMode == 2, v -> { menuThemeMode = 2; savePrefs(); activePopup.dismiss(); showSettingsMenu(anchor); });
        addMenuItem(menu, "Custom RGB...", menuThemeMode == 3, v -> { activePopup.dismiss(); showMenuCustomColorPicker(anchor); });
        addMenuItem(menu, "Import Image...", menuThemeMode == 4, v -> {
            activePopup.dismiss();
            launchPick("pickImageTarget", 0);
        });

        activePopup = new PopupWindow(menu, dp(210), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        dismissPopupOnOutsideTouch(activePopup, anchor);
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
                    savePrefs();
                    styleMenuContainer(box);
                }
                @Override public void onStartTrackingTouch(SeekBar s) {}
                @Override public void onStopTrackingTouch(SeekBar s) {}
            });
            box.addView(sb);
        }

        activePopup = new PopupWindow(box, dp(220), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        dismissPopupOnOutsideTouch(activePopup, anchor);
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

        addMenuItem(box, "Import Image...", false, v -> {
            activePopup.dismiss();
            launchPick("pickImageTarget", 1);
        });

        if (hudBgBitmapRaw != null) {
            addMenuItem(box, "Image Adjustments...", false, v -> {
                activePopup.dismiss();
                showImageAdjustments(anchor);
            });
        }

        activePopup = new PopupWindow(box, dp(230), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        dismissPopupOnOutsideTouch(activePopup, anchor);
        activePopup.showAsDropDown(anchor, 0, 0);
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

        addSliderRow(box, "Nitidez", 0, 100, (int) (imgSharp * 100), p -> {
            imgSharp = p / 100f;
            processHudBitmap();
            applyHudBackground();
            savePrefs();
        });

        addSliderRow(box, "Gama", 20, 300, (int) (imgGamma * 100), p -> {
            imgGamma = p / 100f;
            processHudBitmap();
            applyHudBackground();
            savePrefs();
        });

        addSliderRow(box, "Saturação", 0, 300, (int) (imgSat * 100), p -> {
            imgSat = p / 100f;
            processHudBitmap();
            applyHudBackground();
            savePrefs();
        });

        addSliderRow(box, "Opacidade", 0, 100, (int) (imgAlpha * 100), p -> {
            imgAlpha = p / 100f;
            processHudBitmap();
            applyHudBackground();
            savePrefs();
        });

        addMenuItem(box, "Voltar para RGB (Sólido)", false, v -> {
            hudUseImage = false;
            savePrefs();
            applyHudBackground();
            activePopup.dismiss();
        });

        activePopup = new PopupWindow(box, dp(240), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        dismissPopupOnOutsideTouch(activePopup, anchor);
        activePopup.showAsDropDown(anchor, 0, 0);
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

        String[] profiles = singleMode
                ? new String[]{"Timer Único"}
                : new String[]{"Timer 1 (Azul/Esq)", "Timer 2 (Roxo/Cima)", "Timer 3 (Magenta/Baixo)", "Profile Default (Principal)"};
        for (int i = 0; i < profiles.length; i++) {
            final int idx = i;
            addMenuItem(menu, profiles[i], false, v -> {
                activePopup.dismiss();
                showColorPickerForTimer(idx, anchor);
            });
        }

        activePopup = new PopupWindow(menu, dp(240), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        dismissPopupOnOutsideTouch(activePopup, anchor);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    private void showColorPickerForTimer(int profileIndex, View anchor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(box);
        box.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView title = new TextView(this);
        title.setText("Cores do timer");
        title.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        box.addView(title);

        TextView lblRun = new TextView(this);
        lblRun.setText("Cor RUNNING (rodando)");
        lblRun.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        lblRun.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        box.addView(lblRun);

        int curRun = singleMode ? singleRunColor : profileRunColors[profileIndex];
        addColorControls(box, curRun, c -> {
            if (singleMode) singleRunColor = c;
            else profileRunColors[profileIndex] = c;
            savePrefs();
            updateAllColorsByState();
        });

        TextView lblPause = new TextView(this);
        lblPause.setText("Cor PAUSE (pausado/parado)");
        lblPause.setTextColor(isMenuDark() ? Color.WHITE : Color.BLACK);
        lblPause.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        lblPause.setPadding(0, dp(8), 0, 0);
        box.addView(lblPause);

        int curPause = singleMode ? singlePauseColor : profilePauseColors[profileIndex];
        addColorControls(box, curPause, c -> {
            if (singleMode) singlePauseColor = c;
            else profilePauseColors[profileIndex] = c;
            savePrefs();
            updateAllColorsByState();
        });

        activePopup = new PopupWindow(box, dp(240), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        dismissPopupOnOutsideTouch(activePopup, anchor);
        activePopup.showAsDropDown(anchor, 0, 0);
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
