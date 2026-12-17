package com.example.overlaytimer;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;

public class MainActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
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
        stop.setOnClickListener(v -> stopService(new Intent(this, OverlayService.class)));

        root.addView(start);
        root.addView(stop);
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        if (Settings.canDrawOverlays(this)) startOverlay();
    }

    private void startOverlay() {
        Intent i = new Intent(this, OverlayService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i);
        else startService(i);
    }
          }
