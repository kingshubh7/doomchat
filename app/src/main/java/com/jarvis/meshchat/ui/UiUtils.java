package com.jarvis.meshchat.ui;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.TypedValue;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import com.jarvis.meshchat.share.ShareEngine;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * UI & Media utilities hardened with:
 * - Two-pass inSampleSize bitmap decoding (prevents OOM on 12–48 MP photos)
 * - Filename sanitization in saveToDownloads()
 * - Localized relative timestamps via Lang.tr()
 */
public class UiUtils {
    private static final int[] AVATAR_COLORS = {
        Color.parseColor("#0EA5E9"), Color.parseColor("#10B981"),
        Color.parseColor("#8B5CF6"), Color.parseColor("#F59E0B"),
        Color.parseColor("#EC4899"), Color.parseColor("#14B8A6"),
        Color.parseColor("#6366F1"), Color.parseColor("#EF4444")
    };

    public static int dp(Context context, float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics()));
    }

    /**
     * Edge-to-edge WindowInsets helper compatible with Android 7 (API 24) through Android 16 (API 36).
     * Applies system bar + display cutout + IME padding cleanly so no UI overlaps system chrome.
     */
    public static void applyEdgeToEdge(Activity activity, View root, boolean isDark) {
        if (activity == null || root == null) {
            return;
        }
        Window window = activity.getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(isDark ? 0 : mask, mask);
            }
        } else {
            int vis = window.getDecorView().getSystemUiVisibility();
            if (!isDark) {
                vis |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            } else {
                vis &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            window.getDecorView().setSystemUiVisibility(vis);
        }
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int left;
            int top;
            int right;
            int bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout()
                        | WindowInsets.Type.ime());
                left = bars.left;
                top = bars.top;
                right = bars.right;
                bottom = bars.bottom;
            } else {
                left = insets.getSystemWindowInsetLeft();
                top = insets.getSystemWindowInsetTop();
                right = insets.getSystemWindowInsetRight();
                bottom = insets.getSystemWindowInsetBottom();
            }
            v.setPadding(left, top, right, bottom);
            return insets;
        });
        root.requestApplyInsets();
    }

    public static GradientDrawable roundRect(int color, float radiusDp, Context context) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(context, radiusDp));
        return d;
    }

    public static GradientDrawable roundRectStroke(int fill, int stroke, float strokeDp,
                                                   float radiusDp, Context context) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setStroke(dp(context, strokeDp), stroke);
        d.setCornerRadius(dp(context, radiusDp));
        return d;
    }

    public static GradientDrawable circle(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    public static int avatarColor(String key) {
        if (key == null || key.isEmpty()) {
            return AVATAR_COLORS[0];
        }
        return AVATAR_COLORS[(key.hashCode() & 0x7FFFFFFF) % AVATAR_COLORS.length];
    }

    public static String initials(String name) {
        if (name == null || name.trim().isEmpty()) {
            return "?";
        }
        String trimmed = name.trim();
        String[] parts = trimmed.split("\\s+");
        if (parts.length >= 2) {
            return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(Locale.ROOT);
        }
        return trimmed.substring(0, Math.min(2, trimmed.length())).toUpperCase(Locale.ROOT);
    }

    public static String formatTime(long ts) {
        return new SimpleDateFormat("hh:mm a", Locale.getDefault()).format(new Date(ts));
    }

    public static String formatRelative(long ts) {
        long sec = Math.max(0L, (System.currentTimeMillis() - ts) / 1000L);
        if (sec < 15) {
            return Lang.tr("just now", "अभी");
        }
        if (sec < 60) {
            return sec + Lang.tr("s ago", " से. पहले");
        }
        if (sec < 3600) {
            return (sec / 60) + Lang.tr("m ago", " मि. पहले");
        }
        if (sec < 86400) {
            return (sec / 3600) + Lang.tr("h ago", " घं. पहले");
        }
        return new SimpleDateFormat("dd MMM", Locale.getDefault()).format(new Date(ts));
    }

    public static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1048576) {
            return String.format(Locale.US, "%.1f KB", bytes / 1024.0d);
        }
        return String.format(Locale.US, "%.2f MB", bytes / 1048576.0d);
    }

    public static String queryFileName(Context context, Uri uri) {
        try (Cursor c = context.getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex("_display_name");
                if (idx >= 0 && c.getString(idx) != null) {
                    return ShareEngine.sanitizeFileName(c.getString(idx));
                }
            }
        } catch (Exception ignored) {
        }
        return "file_" + System.currentTimeMillis();
    }

    public static long queryFileSize(Context context, Uri uri) {
        try (Cursor c = context.getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex("_size");
                if (idx >= 0) {
                    return c.getLong(idx);
                }
            }
        } catch (Exception ignored) {
        }
        return -1L;
    }

    public static byte[] readAllBytes(Context context, Uri uri, int maxBytes) throws Exception {
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (in == null) {
                return new byte[0];
            }
            byte[] buf = new byte[4096];
            int total = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > maxBytes) {
                    throw new IllegalStateException("File too large for offline mesh (max " + formatBytes(maxBytes) + ")");
                }
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private static int calculateInSampleSize(int rawW, int rawH, int maxDim) {
        int inSample = 1;
        int largest = Math.max(rawW, rawH);
        while (largest / inSample > maxDim * 2) {
            inSample *= 2;
        }
        return Math.max(1, inSample);
    }

    public static Bitmap decodeSampledFile(File file, int maxDim) {
        if (file == null || !file.exists()) {
            return null;
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim);
        return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
    }

    public static byte[] compressImage(Context context, Uri uri, int maxDim, int quality) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) {
                return null;
            }
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDim);

        Bitmap bmp;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) {
                return null;
            }
            bmp = BitmapFactory.decodeStream(in, null, opts);
        }
        if (bmp == null) {
            return null;
        }
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        float scale = Math.min(1.0f, (float) maxDim / Math.max(w, h));
        if (scale < 1.0f) {
            Bitmap scaled = Bitmap.createScaledBitmap(
                    bmp, Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)), true);
            if (scaled != bmp) {
                bmp.recycle();
                bmp = scaled;
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, out);
        bmp.recycle();
        return out.toByteArray();
    }

    public static byte[] compressImageToTarget(Context context, Uri uri, int targetBytes) throws Exception {
        int[] dims = {1024, 800, 640, 480};
        int[] quals = {72, 58, 44, 34};
        byte[] last = null;
        for (int i = 0; i < dims.length; i++) {
            last = compressImage(context, uri, dims[i], quals[i]);
            if (last == null) {
                return null;
            }
            if (last.length <= targetBytes) {
                return last;
            }
        }
        return last;
    }

    public static File saveTempMedia(Context context, String fileName, byte[] data) throws Exception {
        File dir = new File(context.getFilesDir(), "sent_media");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        String safe = ShareEngine.sanitizeFileName(fileName);
        File f = new File(dir, System.currentTimeMillis() + "_" + safe);
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(data);
        }
        return f;
    }

    public static boolean saveToDownloads(Context context, File file, String fileName) {
        if (file == null || !file.exists()) {
            return false;
        }
        String safe = ShareEngine.sanitizeFileName(fileName);
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues cv = new ContentValues();
                cv.put("_display_name", safe);
                cv.put("relative_path", Environment.DIRECTORY_DOWNLOADS + "/DoomChat");
                Uri uri = context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) {
                    return false;
                }
                try (OutputStream out = context.getContentResolver().openOutputStream(uri);
                     FileInputStream in = new FileInputStream(file)) {
                    if (out == null) {
                        return false;
                    }
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        out.write(buf, 0, n);
                    }
                }
                return true;
            }
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "DoomChat");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File dst = new File(dir, safe);
            try (FileInputStream in = new FileInputStream(file);
                 FileOutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
