package com.xiaoy.snow;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.lang.ref.WeakReference;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Random;

import me.weishu.kernelsu.Natives;

/** Original native snowfall overlay and its on-screen controls. */
public final class SnowOverlay {
    private static final String TAG = "SnowOverlay";
    private static final String PREFS = "xys_snow_prefs";
    private static SnowOverlay sInstance;

    private final WeakReference<Activity> activityRef;
    private final SharedPreferences prefs;
    private FrameLayout root;
    private SceneView scene;
    private LinearLayout card;
    private TextView pill;
    private TextView speedValue;
    private TextView opacityValue;
    private TextView densityValue;
    private SeekBar speedBar;
    private SeekBar opacityBar;
    private SeekBar densityBar;
    private Application.ActivityLifecycleCallbacks lifecycle;
    private float speed = 1f;
    private float opacity = 0.85f;
    private int density = 26;
    private boolean panelHidden;

    private SnowOverlay(Activity activity) {
        activityRef = new WeakReference<>(activity);
        prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        loadPrefs();
    }

    public static void attach(Activity activity) {
        if (activity == null) return;
        try {
            SnowOverlay old = sInstance;
            if (old != null && old.activity() == activity && old.root != null && old.root.getParent() != null) {
                return;
            }
            SnowOverlay overlay = new SnowOverlay(activity);
            sInstance = overlay;
            overlay.install();
        } catch (Throwable t) {
            Log.e(TAG, "attach failed", t);
        }
    }

    public static void onBackgroundPicked() {
        SnowOverlay overlay = sInstance;
        if (overlay == null) return;
        Activity activity = overlay.activity();
        if (activity == null) return;
        activity.runOnUiThread(() -> {
            overlay.scene.reloadBackground(activity);
            Toast.makeText(activity, "背景已更新", Toast.LENGTH_SHORT).show();
        });
    }

    private Activity activity() {
        return activityRef.get();
    }

    private void loadPrefs() {
        speed = prefs.getFloat("speed", 1f);
        opacity = prefs.getFloat("opacity", 0.85f);
        density = prefs.getInt("density", 26);
        panelHidden = prefs.getBoolean("home_panel_hidden", false);
        prefs.edit().remove("scene_on").apply();
    }

    private void install() {
        Activity activity = activity();
        if (activity == null) return;
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null && activity.getWindow().getDecorView() instanceof ViewGroup) {
            content = (ViewGroup) activity.getWindow().getDecorView();
        }
        if (content == null) return;

        root = new FrameLayout(activity);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.setClickable(false);
        root.setFocusable(false);

        scene = new SceneView(activity);
        scene.setSpeed(speed);
        scene.setOpacity(opacity);
        scene.setDensity(density);
        scene.loadParticles();
        scene.reloadBackground(activity);
        root.addView(scene, new FrameLayout.LayoutParams(-1, -1));

        card = buildCard(activity);
        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        cardParams.leftMargin = dp(activity, 14f);
        cardParams.rightMargin = dp(activity, 14f);
        cardParams.bottomMargin = dp(activity, 18f);
        root.addView(card, cardParams);

        pill = buildPill(activity);
        FrameLayout.LayoutParams pillParams = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.RIGHT);
        pillParams.rightMargin = dp(activity, 18f);
        pillParams.bottomMargin = dp(activity, 26f);
        root.addView(pill, pillParams);

        content.addView(root, new ViewGroup.LayoutParams(-1, -1));
        applyState();

        Activity attachedActivity = activity;
        lifecycle = new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity a, Bundle b) { }
            @Override public void onActivityStarted(Activity a) { }
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
            @Override public void onActivityStopped(Activity a) { }

            @Override
            public void onActivityResumed(Activity a) {
                if (a == attachedActivity && scene != null && scene.getVisibility() == View.VISIBLE) scene.start();
            }

            @Override
            public void onActivityPaused(Activity a) {
                if (a == attachedActivity && scene != null) scene.stop();
            }

            @Override
            public void onActivityDestroyed(Activity a) {
                try {
                    if (a == attachedActivity) {
                        if (scene != null) scene.stop();
                        a.getApplication().unregisterActivityLifecycleCallbacks(this);
                    }
                } catch (Throwable ignored) { }
            }
        };
        try {
            activity.getApplication().registerActivityLifecycleCallbacks(lifecycle);
        } catch (Throwable t) {
            Log.w(TAG, "lifecycle register failed", t);
        }

        if (!prefs.getBoolean("intro_shown", false)) {
            prefs.edit().putBoolean("intro_shown", true).commit();
            activity.getWindow().getDecorView().postDelayed(() -> {
                try {
                    Toast.makeText(activity, "飘雪已就绪 · 主页底部可调速度 / 透明度 / 背景", Toast.LENGTH_LONG).show();
                } catch (Throwable ignored) { }
            }, 700);
        }
    }

    private void applyState() {
        if (scene == null) return;
        scene.setVisibility(View.VISIBLE);
        card.setVisibility(panelHidden ? View.GONE : View.VISIBLE);
        pill.setVisibility(panelHidden ? View.VISIBLE : View.GONE);
        scene.start();
    }

    private LinearLayout buildCard(Activity activity) {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(activity, 18f), dp(activity, 15f), dp(activity, 18f), dp(activity, 15f));
        layout.setBackgroundDrawable(roundRect(0xc70a1424, 0x3dffffff, 26f, activity));

        LinearLayout titleRow = new LinearLayout(activity);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(text(activity, "❄  飘雪设置", 17f, 0xffffffff, true));
        titleRow.addView(new View(activity), new LinearLayout.LayoutParams(0, 1, 1f));

        TextView diagnostics = text(activity, "诊断", 12f, 0xcc8fd8ff, false);
        diagnostics.setPadding(dp(activity, 8f), dp(activity, 6f), dp(activity, 8f), dp(activity, 6f));
        diagnostics.setOnClickListener(v -> showDiagnostics());
        titleRow.addView(diagnostics);

        TextView collapse = text(activity, "收起 ▾", 12f, 0xb3ffffff, false);
        collapse.setPadding(dp(activity, 10f), dp(activity, 6f), dp(activity, 10f), dp(activity, 6f));
        collapse.setOnClickListener(v -> setPanelHidden(true));
        titleRow.addView(collapse);
        layout.addView(titleRow);

        TextView subtitle = text(activity, "飘雪直接叠加在主页上 · 拖动滑块实时预览", 11f, 0x80ffffff, false);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(-2, -2);
        subtitleParams.topMargin = dp(activity, 2f);
        subtitleParams.bottomMargin = dp(activity, 4f);
        layout.addView(subtitle, subtitleParams);

        speedBar = new SeekBar(activity);
        speedBar.setMax(100);
        speedValue = text(activity, "1.0×", 12f, 0xe6ffffff, true);
        layout.addView(sliderRow(activity, "速度", speedBar, speedValue));

        opacityBar = new SeekBar(activity);
        opacityBar.setMax(100);
        opacityValue = text(activity, "85%", 12f, 0xe6ffffff, true);
        layout.addView(sliderRow(activity, "透明度", opacityBar, opacityValue));

        densityBar = new SeekBar(activity);
        densityBar.setMax(56);
        densityValue = text(activity, String.valueOf(density), 12f, 0xe6ffffff, true);
        layout.addView(sliderRow(activity, "密度", densityBar, densityValue));

        speedBar.setProgress(Math.round(((speed - 0.2f) / 2.8f) * 100f));
        opacityBar.setProgress(Math.round(((opacity - 0.1f) / 0.9f) * 100f));
        densityBar.setProgress(Math.max(0, Math.min(56, density - 4)));
        speedValue.setText(format1(speed) + "×");
        opacityValue.setText(Math.round(opacity * 100f) + "%");
        densityValue.setText(String.valueOf(density));

        speedBar.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                speed = ((progress / 100f) * 2.8f) + 0.2f;
                speedValue.setText(format1(speed) + "×");
                scene.setSpeed(speed);
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                prefs.edit().putFloat("speed", speed).commit();
            }
        });
        opacityBar.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                opacity = ((progress / 100f) * 0.9f) + 0.1f;
                opacityValue.setText(Math.round(opacity * 100f) + "%");
                scene.setOpacity(opacity);
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                prefs.edit().putFloat("opacity", opacity).commit();
            }
        });
        densityBar.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                density = progress + 4;
                densityValue.setText(String.valueOf(density));
                scene.setDensity(density);
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                prefs.edit().putInt("density", density).commit();
            }
        });

        LinearLayout buttons = new LinearLayout(activity);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams buttonsParams = new LinearLayout.LayoutParams(-1, -2);
        buttonsParams.topMargin = dp(activity, 10f);
        layout.addView(buttons, buttonsParams);

        TextView changeBackground = button(activity, "更换背景");
        changeBackground.setOnClickListener(v -> {
            try {
                activity.startActivity(new Intent(activity, SnowPickerActivity.class));
            } catch (Throwable t) {
                Toast.makeText(activity, "无法打开相册", Toast.LENGTH_SHORT).show();
            }
        });
        addButton(buttons, changeBackground, activity);

        TextView followHome = button(activity, "跟随主页");
        followHome.setOnClickListener(v -> {
            deleteCustomBackground();
            scene.reloadBackground(activity);
            Toast.makeText(activity, "已恢复：飘雪叠加在主页背景上", Toast.LENGTH_SHORT).show();
        });
        addButton(buttons, followHome, activity);

        TextView hide = button(activity, "收起面板");
        hide.setOnClickListener(v -> setPanelHidden(true));
        addButton(buttons, hide, activity);
        return layout;
    }

    private void setPanelHidden(boolean hidden) {
        panelHidden = hidden;
        prefs.edit().putBoolean("home_panel_hidden", hidden).commit();
        applyState();
    }

    private TextView buildPill(Activity activity) {
        TextView view = text(activity, "❄  飘雪设置", 12f, 0xffffffff, true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(activity, 14f), dp(activity, 9f), dp(activity, 14f), dp(activity, 9f));
        view.setBackgroundDrawable(roundRect(0xc70a1424, 0x3dffffff, 22f, activity));
        view.setOnClickListener(v -> setPanelHidden(false));
        return view;
    }

    private LinearLayout sliderRow(Activity activity, String label, SeekBar bar, TextView value) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.topMargin = dp(activity, 1f);
        row.setLayoutParams(rowParams);
        row.addView(text(activity, label, 12.5f, 0xd9ffffff, false), new LinearLayout.LayoutParams(dp(activity, 52f), -2));
        bar.setPadding(0, 0, 0, 0);
        row.addView(bar, new LinearLayout.LayoutParams(0, dp(activity, 34f), 1f));
        value.setGravity(Gravity.END);
        row.addView(value, new LinearLayout.LayoutParams(dp(activity, 54f), -2));
        return row;
    }

    private TextView button(Activity activity, String label) {
        TextView view = text(activity, label, 12.5f, 0xffffffff, true);
        view.setGravity(Gravity.CENTER);
        view.setBackgroundDrawable(roundRect(0x26ffffff, 0x3dffffff, 14f, activity));
        view.setOnClickListener(null);
        return view;
    }

    private void addButton(LinearLayout parent, TextView button, Activity activity) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(activity, 40f), 1f);
        params.leftMargin = dp(activity, 3f);
        params.rightMargin = dp(activity, 3f);
        parent.addView(button, params);
    }

    private static TextView text(Activity activity, String value, float size, int color, boolean medium) {
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(2, size);
        view.setTextColor(color);
        if (medium) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    private static GradientDrawable roundRect(int color, int strokeColor, float radius, Context context) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(color);
        drawable.setCornerRadius(dp(context, radius));
        drawable.setStroke(dp(context, 0.75f), strokeColor);
        return drawable;
    }

    private void deleteCustomBackground() {
        try {
            File file = new File(activity().getFilesDir(), "snow_bg.jpg");
            if (file.exists()) file.delete();
        } catch (Throwable ignored) { }
    }

    private void showDiagnostics() {
        Activity activity = activity();
        if (activity == null) return;
        String info = buildDiagnostics(activity);
        new AlertDialog.Builder(activity)
                .setTitle("内核诊断")
                .setMessage(info)
                .setPositiveButton("复制", (dialog, which) -> {
                    try {
                        ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                        clipboard.setPrimaryClip(ClipData.newPlainText("ksu_diag", info));
                        Toast.makeText(activity, "诊断信息已复制，可直接发我", Toast.LENGTH_SHORT).show();
                    } catch (Throwable ignored) { }
                })
                .setNegativeButton("关闭", null)
                .create()
                .show();
    }

    private String buildDiagnostics(Activity activity) {
        StringBuilder out = new StringBuilder();
        out.append("包名: ").append(activity.getPackageName()).append("\nUID: ").append(android.os.Process.myUid());
        out.append("\n签名: ").append(certSubject(activity));
        out.append("\n原版管理器: ").append(isPkgInstalled(activity, "me.weishu.kernelsu") ? "已安装" : "未安装");
        out.append("\n当前管理器: ").append(isPkgInstalled(activity, "com.xiaoy.su") ? "已安装" : "未安装");
        out.append("\n------------------------\n");
        try {
            out.append("isManager: ").append(Natives.INSTANCE.isManager()).append('\n');
            out.append("kernelVersion: ").append(Natives.INSTANCE.getVersion()).append('\n');
            out.append("kernelUAPI: ").append(Natives.INSTANCE.getKernelUAPIVersion()).append('\n');
            out.append("managerUAPI: ").append(Natives.INSTANCE.getManagerUAPIVersion()).append('\n');
            out.append("lkmMode: ").append(Natives.INSTANCE.isLkmMode()).append('\n');
            out.append("lkmBundled: ").append(Natives.INSTANCE.isLkmBundled()).append('\n');
            out.append("prBuild: ").append(Natives.INSTANCE.isPrBuild()).append('\n');
            out.append("lateLoad: ").append(Natives.INSTANCE.isLateLoadMode()).append('\n');
        } catch (Throwable t) {
            out.append("内核接口异常: ").append(t).append('\n');
        }
        out.append("------------------------\n");
        out.append("isManager=false 且 kernelVersion>0：内核在跑，但不认当前管理器（包名/UID/签名不匹配）\n");
        out.append("kernelVersion<=0：boot 里没有 xiaoysu 的内核驱动（镜像/分区刷错）");
        return out.toString();
    }

    @SuppressWarnings("deprecation")
    private static String certSubject(Activity activity) {
        try {
            PackageInfo info = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 64);
            X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(info.signatures[0].toByteArray()));
            return cert.getSubjectX500Principal().getName();
        } catch (Throwable t) {
            return "未知";
        }
    }

    private static boolean isPkgInstalled(Context context, String packageName) {
        try {
            context.getPackageManager().getPackageInfo(packageName, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String format1(float value) {
        return String.valueOf(Math.round(value * 10f) / 10f);
    }

    private static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private abstract static class SimpleSeekListener implements SeekBar.OnSeekBarChangeListener {
        @Override public void onStartTrackingTouch(SeekBar bar) { }
        @Override public void onStopTrackingTouch(SeekBar bar) { }
    }

    private static final class SceneView extends View {
        private static final int FRAME_MS = 16;
        private final Paint bitmapPaint = new Paint(3);
        private final Paint bgPaint = new Paint(2);
        private final Paint scrimPaint = new Paint();
        private final Rect bgSrc = new Rect();
        private final RectF bgDst = new RectF();
        private final Random random = new Random();
        private Bitmap background;
        private Bitmap[] particles = new Bitmap[2];
        private Particle[] list = new Particle[0];
        private int density = 26;
        private float speed = 1f;
        private float opacity = 0.85f;
        private float widthPx;
        private float heightPx;
        private long lastFrame;
        private float timeSec;
        private boolean running;

        SceneView(Context context) {
            super(context);
            setClickable(false);
            setFocusable(false);
        }

        void loadParticles() {
            particles[0] = decodeAsset("snow/meme1.png", 320);
            particles[1] = decodeAsset("snow/meme2.png", 320);
        }

        void reloadBackground(Context context) {
            Bitmap old = background;
            Bitmap next = null;
            try {
                File custom = new File(context.getFilesDir(), "snow_bg.jpg");
                if (custom.exists()) next = decodeFile(custom, 1600);
            } catch (Throwable ignored) { }
            background = next;
            if (old != null && old != next) old.recycle();
            updateBgRect();
            invalidate();
        }

        private Bitmap decodeAsset(String path, int maxSize) {
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                try (java.io.InputStream input = getContext().getAssets().open(path)) {
                    BitmapFactory.decodeStream(input, null, bounds);
                }
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxSize);
                try (java.io.InputStream input = getContext().getAssets().open(path)) {
                    return BitmapFactory.decodeStream(input, null, options);
                }
            } catch (Throwable t) {
                Log.e(TAG, "decode asset " + path, t);
                return null;
            }
        }

        private Bitmap decodeFile(File file, int maxSize) {
            try {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxSize);
                return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            } catch (Throwable t) {
                Log.e(TAG, "decode file failed", t);
                return null;
            }
        }

        private static int sampleSize(int width, int height, int maxSize) {
            int sample = 1;
            while (Math.max(width, height) / (sample * 2) >= maxSize) sample *= 2;
            return sample;
        }

        private void buildParticles() {
            if (widthPx <= 0 || heightPx <= 0) return;
            int count = Math.max(2, density);
            list = new Particle[count];
            for (int i = 0; i < count; i++) list[i] = newParticle(true);
        }

        private Particle newParticle(boolean initial) {
            Particle p = new Particle();
            p.layer = random.nextFloat() < 0.5f ? 0 : 1;
            p.depth = random.nextFloat() * 0.45f + 0.55f;
            p.size = dp(getContext(), random.nextFloat() * 34f + 30f) * (p.depth * 0.38f + 0.72f);
            p.x = random.nextFloat() * Math.max(1f, widthPx);
            p.y = initial ? random.nextFloat() * Math.max(1f, heightPx)
                    : -p.size - random.nextFloat() * Math.max(1f, heightPx) * 0.4f;
            p.vy = dp(getContext(), random.nextFloat() * 32f + 20f) * (p.depth * 0.7f + 0.6f);
            p.swayAmp = dp(getContext(), random.nextFloat() * 20f + 6f);
            p.swayFreq = random.nextFloat() * 0.55f + 0.35f;
            p.phase = random.nextFloat() * 6.2832f;
            p.baseRotation = random.nextFloat() * 44f - 22f;
            p.rotationAmp = random.nextFloat() * 14f + 5f;
            p.rotPhase = random.nextFloat() * 6.2832f;
            p.rotFreq = random.nextFloat() * 0.7f + 0.5f;
            p.rotation = p.baseRotation;
            p.alpha = random.nextFloat() * 0.55f + 0.45f;
            return p;
        }

        private void drawParticle(Canvas canvas, Particle particle) {
            Bitmap bitmap = particles[particle.layer];
            if (bitmap == null || bitmap.isRecycled()) return;
            int alpha = (int) (clamp(particle.alpha * opacity) * 255f);
            if (alpha <= 2) return;
            bitmapPaint.setAlpha(alpha);
            float x = particle.x + (float) Math.sin(particle.phase) * particle.swayAmp;
            float scale = particle.size / Math.min(bitmap.getWidth(), bitmap.getHeight());
            canvas.save();
            canvas.translate(x, particle.y);
            canvas.rotate(particle.rotation);
            canvas.scale(scale, scale);
            canvas.drawBitmap(bitmap, -bitmap.getWidth() / 2f, -bitmap.getHeight() / 2f, bitmapPaint);
            canvas.restore();
        }

        private static float clamp(float value) {
            if (value < 0f) return 0f;
            return Math.min(value, 1f);
        }

        private void updateBgRect() {
            if (background == null || background.isRecycled() || widthPx <= 0 || heightPx <= 0) return;
            float bw = background.getWidth();
            float bh = background.getHeight();
            float scale = Math.max(widthPx / bw, heightPx / bh);
            float visibleWidth = widthPx / scale;
            float visibleHeight = heightPx / scale;
            float left = (bw - visibleWidth) / 2f;
            float top = (bh - visibleHeight) / 2f;
            bgSrc.set((int) left, (int) top, (int) (left + visibleWidth), (int) (top + visibleHeight));
            bgDst.set(0, 0, widthPx, heightPx);
        }

        private void buildScrim() {
            if (heightPx <= 0) return;
            scrimPaint.setShader(new LinearGradient(0, heightPx * 0.52f, 0, heightPx,
                    0x00000000, 0x66000000, Shader.TileMode.CLAMP));
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            widthPx = w;
            heightPx = h;
            updateBgRect();
            buildScrim();
            buildParticles();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            long now = SystemClock.uptimeMillis();
            float dt = lastFrame <= 0 ? 0.016f : Math.min(0.05f, (now - lastFrame) / 1000f);
            lastFrame = now;
            if (running) timeSec += dt;

            if (background != null && !background.isRecycled() && bgDst.width() > 0) {
                canvas.drawBitmap(background, bgSrc, bgDst, bgPaint);
                if (scrimPaint.getShader() != null) canvas.drawRect(0, 0, widthPx, heightPx, scrimPaint);
            }

            if (running) {
                for (int i = 0; i < list.length; i++) {
                    Particle p = list[i];
                    p.y += p.vy * speed * dt;
                    p.phase += p.swayFreq * dt;
                    p.rotPhase += p.rotFreq * speed * dt;
                    p.rotation = p.baseRotation + (float) Math.sin(p.rotPhase) * p.rotationAmp;
                    if (p.y - p.size > heightPx) {
                        Particle replacement = newParticle(false);
                        replacement.layer = p.layer;
                        list[i] = replacement;
                    }
                }
            }
            for (Particle p : list) drawParticle(canvas, p);
            if (running) postInvalidateDelayed(FRAME_MS);
        }

        void setSpeed(float value) {
            speed = value;
        }

        void setOpacity(float value) {
            opacity = value;
            invalidate();
        }

        void setDensity(int value) {
            density = value;
            if (widthPx <= 0 || heightPx <= 0) return;
            int count = Math.max(2, value);
            if (count == list.length) return;
            Particle[] next = new Particle[count];
            int copy = Math.min(list.length, count);
            System.arraycopy(list, 0, next, 0, copy);
            for (int i = copy; i < count; i++) next[i] = newParticle(true);
            list = next;
            invalidate();
        }

        void start() {
            if (running) return;
            running = true;
            lastFrame = 0;
            postInvalidate();
        }

        void stop() {
            running = false;
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (getVisibility() == View.VISIBLE && getWindowVisibility() == View.VISIBLE) start();
        }

        @Override
        protected void onDetachedFromWindow() {
            stop();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onVisibilityChanged(View changedView, int visibility) {
            super.onVisibilityChanged(changedView, visibility);
            if (visibility == View.VISIBLE && getWindowVisibility() == View.VISIBLE) start();
            else stop();
        }

        @Override
        protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (visibility == View.VISIBLE && getVisibility() == View.VISIBLE) start();
            else stop();
        }

        private static float dp(Context context, float value) {
            return value * context.getResources().getDisplayMetrics().density;
        }
    }

    private static final class Particle {
        float alpha;
        float baseRotation;
        float depth;
        int layer;
        float phase;
        float rotFreq;
        float rotPhase;
        float rotation;
        float rotationAmp;
        float size;
        float swayAmp;
        float swayFreq;
        float vy;
        float x;
        float y;
    }
}
