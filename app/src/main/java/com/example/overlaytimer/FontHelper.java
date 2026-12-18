// language: Java, file: app/src/main/java/com/example/overlaytimer/FontHelper.java
package com.example.overlaytimer;

import android.content.Context;
import android.graphics.Typeface;
import android.net.Uri;

public class FontHelper {
    public static Typeface loadTypeface(Context ctx, Uri uri) {
        if (uri == null) return null;
        try {
            java.io.InputStream is = ctx.getContentResolver().openInputStream(uri);
            if (is == null) return null;
            java.io.File tmp = java.io.File.createTempFile("overlay_font", ".ttf", ctx.getCacheDir());
            java.io.FileOutputStream os = new java.io.FileOutputStream(tmp);
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
            is.close();
            os.close();
            return Typeface.createFromFile(tmp);
        } catch (Throwable t) {
            return null;
        }
    }
}
