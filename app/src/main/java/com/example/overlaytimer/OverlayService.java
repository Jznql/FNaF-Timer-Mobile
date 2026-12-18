package com.example.overlaytimer;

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
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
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

    private TextView mainTimer;
    private Button btnSettings, btnStartAll, btnStopAll, btnResetAll;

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
    private static final int BASE_W_DP = 240;
    private static final int BASE_H_DP = 140;

    private Typeface mainFont = Typeface.DEFAULT_BOLD;
    private int mainColor = Color.parseColor("#22FF22");

    private boolean pinching = false;
    private float pinchStartDist = 0f, pinchStartScale = 1.0f;

    private int edgeMode = 0;
    private float edgeStartRawX = 0f, edgeStartRawY = 0f;
    private int edgeStartW = 0, edgeStartH = 0, edgeStartX = 0, edgeStartY = 0;
    private static final int EDGE_PX = 32;

    private boolean running = false;
    private long startedAt = 0L;
    private long accumulated = 0L;
    private long lastClickAt = 0L;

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

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            updateTimerView();
            container.postDelayed(this, 33);
        }
    };

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            String act = intent.getAction();
            if ("com.example.overlaytimer.ACTION_FONT_PICKED".equals(act)) {
                String uriStr = intent.getStringExtra("uri");
                if (uriStr != null) {
                    Typeface tf = FontHelper.loadTypeface(this, Uri.parse(uriStr));
                    if (tf != null) {
                        mainFont = tf;
                        mainTimer.setTypeface(tf);
                    }
                }
            } else if ("com.example.overlaytimer.ACTION_IMAGE_PICKED".equals(act)) {
                int target = intent.getIntExtra("target", 0);
                String uriStr = intent.getStringExtra("uri");
                if (uriStr != null) {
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
        startForeground(1, buildNotification());
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        screenW = getResources().getDisplayMetrics().widthPixels;
        screenH = getResources().getDisplayMetrics().heightPixels;
        minW = dp(120);
        minH = dp(70);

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
        container.setGravity(Gravity.CENTER);
        container.setBackgroundColor(hudBgColor);
        container.setClipChildren(true);
        container.setClipToPadding(true);
        container.setPadding(dp(8), dp(6), dp(8), dp(6));

        mainTimer = new TextView(this);
        mainTimer.setText("0:00:000");
        mainTimer.setTextColor(mainColor);
        mainTimer.setTypeface(mainFont);
        mainTimer.setGravity(Gravity.CENTER);
        mainTimer.setSingleLine(true);
        mainTimer.setMaxLines(1);
        mainTimer.setIncludeFontPadding(false);
        mainTimer.setPadding(dp(4), dp(2), dp(4), dp(2));
        mainTimer.setClickable(true);
        mainTimer.setFocusable(true);
        mainTimer.setOnClickListener(v -> onTimerClick());

        container.addView(mainTimer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0, 0.58f));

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

        container.addView(btnRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.42f));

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
                        handler.postDelayed(longPressRunnable, 3000);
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
        container.post(this::applyAutoSize);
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
        applyAutoSize();
        wm.updateViewLayout(container, params);
    }

    private void applySize(float newScale) {
        sizeScale = clamp(newScale, 0.5f, 1.8f);
        int newW = Math.max(minW, Math.min(screenW - params.x, Math.round(dp(BASE_W_DP) * sizeScale)));
        int newH = Math.max(minH, Math.min(screenH - params.y, Math.round(dp(BASE_H_DP) * sizeScale)));
        params.width = newW;
        params.height = newH;
        applyAutoSize();
        wm.updateViewLayout(container, params);
    }

    private void applyAutoSize() {
        if (mainTimer == null) return;
        mainTimer.setAutoSizeTextTypeUniformWithConfiguration(6, 120, 1, TypedValue.COMPLEX_UNIT_SP);
        mainTimer.setIncludeFontPadding(false);
        mainTimer.setSingleLine(true);
        mainTimer.setPadding(dp(4), dp(2), dp(4), dp(2));

        float btnSp = 11f * Math.max(0.65f, sizeScale);
        if (btnSettings != null) {
            btnSettings.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnSp);
            btnStartAll.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnSp);
            btnStopAll.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnSp);
            btnResetAll.setTextSize(TypedValue.COMPLEX_UNIT_SP, btnSp);
        }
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

    private float dist(MotionEvent e) {
        float dx = e.getX(0) - e.getX(1);
        float dy = e.getY(0) - e.getY(1);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private float clamp(float v, float min, float max) { return Math.max(min, Math.min(max, v)); }
    private int clampInt(int v, int min, int max) { return Math.max(min, Math.min(max, v)); }

    private void onTimerClick() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastClickAt < 300) {
            running = false;
            accumulated = 0L;
            startedAt = now;
            lastClickAt = 0L;
            mainTimer.setText("0:00:000");
            return;
        }
        lastClickAt = now;

        if (running) {
            accumulated = currentMsInternal();
            running = false;
        } else {
            startedAt = now;
            running = true;
        }
    }

    private long currentMs() {
        if (!running) return accumulated;
        return accumulated + (SystemClock.elapsedRealtime() - startedAt);
    }

    private long currentMsInternal() {
        return currentMs();
    }

    private void updateTimerView() {
        long ms = currentMs();
        mainTimer.setText(formatPrecise(ms));
    }

    private void startAll() {
        if (!running) {
            startedAt = SystemClock.elapsedRealtime();
            running = true;
        }
    }

    private void stopAll() {
        if (running) {
            accumulated = currentMsInternal();
            running = false;
        }
    }

    private void resetAll() {
        running = false;
        accumulated = 0L;
        startedAt = SystemClock.elapsedRealtime();
        mainTimer.setText("0:00:000");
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

        addMenuItem(menu, "Menu theme", false, v -> { activePopup.dismiss(); showMenuThemeMenu(anchor); });
        addMenuItem(menu, "Background color", false, v -> { activePopup.dismiss(); showBgColorPicker(anchor); });
        addMenuItem(menu, "Timer theme", false, v -> { activePopup.dismiss(); showTimerThemeMenu(anchor); });
        addMenuItem(menu, "Custom Font", false, v -> {
            activePopup.dismiss();
            Intent launch = new Intent(this, MainActivity.class);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            launch.putExtra("pickFontProfile", 0);
            startActivity(launch);
        });
        addMenuItem(menu, "Reset Position", false, v -> {
            params.x = Math.max(0, (screenW - params.width) / 2);
            params.y = Math.max(dp(40), (int) (screenH * 0.15f));
            clampPosition();
            wm.updateViewLayout(container, params);
            activePopup.dismiss();
        });
        addMenuItem(menu, "Stop All", false, v -> { activePopup.dismiss(); stopAll(); });
        addMenuItem(menu, "Exit", false, v -> { activePopup.dismiss(); stopSelf(); });

        activePopup = new PopupWindow(menu, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        activePopup.showAsDropDown(anchor, 0, 0);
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
            Intent launch = new Intent(this, MainActivity.class);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            launch.putExtra("pickImageTarget", 0);
            startActivity(launch);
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
            Intent launch = new Intent(this, MainActivity.class);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            launch.putExtra("pickImageTarget", 1);
            startActivity(launch);
        });

        activePopup = new PopupWindow(box, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        activePopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        activePopup.setElevation(0f);
        activePopup.showAsDropDown(anchor, 0, 0);
    }

    private void showTimerThemeMenu(View anchor) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        styleMenuContainer(box);
        box.setPadding(dp(12), dp(12), dp(12), dp(12));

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
                mainColor = c;
                mainTimer.setTextColor(c);
                activePopup.dismiss();
            });
            row.addView(swatch);
        }
        box.addView(row);

        final int[] rgb = {Color.red(mainColor), Color.green(mainColor), Color.blue(mainColor)};
        for (int i = 0; i < 3; i++) {
            final int ch = i;
            SeekBar sb = new SeekBar(this);
            sb.setMax(255);
            sb.setProgress(rgb[i]);
            sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                    rgb[ch] = p;
                    mainColor = Color.rgb(rgb[0], rgb[1], rgb[2]);
                    mainTimer.setTextColor(mainColor);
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

    private String formatPrecise(long ms) {
        long seconds = (ms / 1000);
        long millis = ms % 1000;
        return String.format("%d.%02d", seconds, millis / 10);
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(longPressRunnable);
        if (container != null) { container.removeCallbacks(ticker); if (wm != null) wm.removeView(container); }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
