package com.example.overlaytimer;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;

public class MainActivity extends Activity {

    private static final int REQ_FONT = 5001;
    private static final int REQ_IMAGE = 5002;
    private int pendingProfile = -1;
    private int pendingImageTarget = -1;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        int pickProfile = getIntent().getIntExtra("pickFontProfile", -1);
        int pickImg = getIntent().getIntExtra("pickImageTarget", -1);

        if (pickProfile >= 0) {
            pendingProfile = pickProfile;
            openFontPicker();
            return;
        }
        if (pickImg >= 0) {
            pendingImageTarget = pickImg;
            openImagePicker();
            return;
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(64, 64, 64, 64);

        Button start = new Button(this);
        start.setText("Iniciar overlay");
        start.setOnClickListener(v -> {
            if (Settings.canDrawOverlays(MainActivity.this)) startOverlay();
            else startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        });

        Button stop = new Button(this);
        stop.setText("Parar overlay");
        stop.setOnClickListener(v -> {
            Intent i = new Intent(this, OverlayService.class);
            i.setAction("com.example.overlaytimer.ACTION_STOP_OVERLAY");
            startService(i);
        });

        root.addView(start);
        root.addView(stop);
        setContentView(root);
    }

    private void startOverlay() {
        Intent i = new Intent(this, OverlayService.class);
        i.setAction("com.example.overlaytimer.ACTION_START_OVERLAY");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i);
        else startService(i);
    }

    private void openFontPicker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "font/ttf", "font/otf", "application/x-font-ttf",
                "application/x-font-otf", "application/octet-stream"
        });
        i.setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_FONT);
        } catch (Exception ex) {
            Intent i2 = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i2.addCategory(Intent.CATEGORY_OPENABLE);
            i2.setType("*/*");
            i2.setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i2, REQ_FONT);
        }
    }

    private void openImagePicker() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("image/*");
        i.setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, REQ_IMAGE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable ignored) {}

            if (requestCode == REQ_FONT && pendingProfile >= 0) {
                Intent i = new Intent(this, OverlayService.class);
                i.setAction("com.example.overlaytimer.ACTION_FONT_PICKED");
                i.putExtra("profile", pendingProfile);
                i.putExtra("uri", uri.toString());
                startService(i);
                pendingProfile = -1;
            } else if (requestCode == REQ_IMAGE && pendingImageTarget >= 0) {
                Intent i = new Intent(this, OverlayService.class);
                i.setAction("com.example.overlaytimer.ACTION_IMAGE_PICKED");
                i.putExtra("target", pendingImageTarget);
                i.putExtra("uri", uri.toString());
                startService(i);
                pendingImageTarget = -1;
            }
        }
        finish();
    }
}
