package com.xiaoy.snow;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** Transparent activity that launches the system image picker. */
public final class SnowPickerActivity extends Activity {
    static final String BG_FILE = "snow_bg.jpg";
    private static final int REQUEST_PICK = 23063;
    private static final String TAG = "SnowPicker";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("image/*");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(intent, REQUEST_PICK);
        } catch (Throwable t) {
            Log.e(TAG, "open picker failed", t);
            Toast.makeText(this, "无法打开图片选择器", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_PICK) return;
        if (resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            new Thread(() -> {
                boolean ok = save(uri);
                runOnUiThread(() -> {
                    if (ok) SnowOverlay.onBackgroundPicked();
                    else Toast.makeText(this, "图片读取失败，请换一张试试", Toast.LENGTH_SHORT).show();
                    finish();
                });
            }).start();
        } else {
            finish();
        }
    }

    private boolean save(Uri uri) {
        InputStream input = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            input = getContentResolver().openInputStream(uri);
            BitmapFactory.decodeStream(input, null, bounds);
            input.close();
            input = null;

            int largest = Math.max(bounds.outWidth, bounds.outHeight);
            if (largest <= 0) return false;
            int sample = 1;
            while (largest / (sample * 2) >= 1600) sample *= 2;

            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            input = getContentResolver().openInputStream(uri);
            Bitmap bitmap = BitmapFactory.decodeStream(input, null, options);
            input.close();
            input = null;
            if (bitmap == null) return false;

            int width = bitmap.getWidth();
            int height = bitmap.getHeight();
            int maxDimension = Math.max(width, height);
            if (maxDimension > 1600) {
                float scale = 1600f / maxDimension;
                Bitmap scaled = Bitmap.createScaledBitmap(bitmap,
                        Math.max(1, Math.round(width * scale)),
                        Math.max(1, Math.round(height * scale)), true);
                if (scaled != bitmap) bitmap.recycle();
                bitmap = scaled;
            }

            File destination = new File(getFilesDir(), BG_FILE);
            File temporary = new File(getFilesDir(), BG_FILE + ".tmp");
            FileOutputStream output = new FileOutputStream(temporary);
            boolean compressed = bitmap.compress(Bitmap.CompressFormat.JPEG, 88, output);
            output.flush();
            output.close();
            bitmap.recycle();
            if (!compressed) return false;
            if (destination.exists()) destination.delete();
            return temporary.renameTo(destination);
        } catch (Throwable t) {
            Log.e(TAG, "save background failed", t);
            return false;
        } finally {
            try {
                if (input != null) input.close();
            } catch (Throwable ignored) { }
        }
    }
}
