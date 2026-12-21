package com.thinker.photomark;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ScaleGestureDetector;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.MeteringPoint;
import androidx.camera.core.Preview;
import androidx.camera.core.ZoomState;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;

import com.google.common.util.concurrent.ListenableFuture;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.TimeUnit;

/**
 * 内置相机（CameraX）：预览、拍照、方向、裁剪全部交给官方用例统一处理。
 * 预览与成片共用同一个 ViewPort，所以看到什么就拍到什么。
 */
public class CameraActivity extends Activity implements LifecycleOwner {

    /** 取景框定死比例：宽/高 = 1/1.851，成片裁切用同一常量 */
    private static final float FRAME_ASPECT = 1f / 1.851f;

    private final LifecycleRegistry lifecycleRegistry = new LifecycleRegistry(this);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final float[] zoomPresets = {0.75f, 1f, 2f, 3f, 5f};

    private FrameLayout rootF;
    private PreviewView previewView;
    private View frameView;
    private LinearLayout topBar, bottomBar, zoomRow;
    private final java.util.List<View> spinViews = new java.util.ArrayList<>();
    private View flashBtn;

    private ProcessCameraProvider provider;
    private Preview preview;
    private ImageCapture imageCapture;
    private Camera camera;

    private View focusRing;
    private float tapDownX, tapDownY;
    private boolean tapPossible;

    private int lensFacing = CameraSelector.LENS_FACING_BACK;
    private int flashMode = 0;   // 0=关 1=开 2=自动
    private int sceneMode = 2;   // 0=白天 1=夜晚 2=自动
    private FrameLayout modePill;
    private android.widget.ImageView modeIcon;
    private int manualRot = 0;
    private final int[] uiRotByBase = {0, 90, 180, 90};   // 按 devRotation 记住各方向文字角度
    // 手机实际朝向（由重力传感器得出 0/1/2/3，等价 Surface.ROTATION_*）
    private int devRotation = 0;
    /** 只旋转预览与画框的角度：横着拿手机时画面转正，界面控件位置一律不动 */
    private int previewDeg = 0;
    private float shotAspect = FRAME_ASPECT;
    /** 文字/胶囊/提示条的角度：横屏时按重力转 270°，文字才是横向可读 */
    private int uiDeg = 0;
    private FrameLayout chrome;
    private int pendingRot = 0;
    private long pendingSince = 0;
    private android.hardware.SensorManager sensorMgr;
    private android.hardware.Sensor accelSensor;
    private android.hardware.SensorEventListener accelListener;          // 旋转按钮手动叠加的角度（0/90/180/270）
    private float zoomRatio = 1f;
    private float minZoom = 1f;
    private float maxZoom = 1f;
    private boolean bound = false;
    private boolean starting = false;
    private int startTries = 0;
    private boolean taking = false;
    private File outFile;

    private ScaleGestureDetector pinch;

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override
    public Lifecycle getLifecycle() {
        return lifecycleRegistry;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Theme.apply(this);
        // 相机页永远是深色取景界面，状态栏也保持黑
        try {
            // 全屏主题下必须先允许自己画系统栏背景，setStatusBarColor 才生效
            android.view.Window win = getWindow();
            win.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            win.clearFlags(android.view.WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            win.setStatusBarColor(0xFF000000);   // 与顶栏底色一致，别露出一条纯黑
            // 全屏主题下状态栏那块其实是窗口底色，所以窗口底色也要一起改，否则仍是纯黑
            win.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xFF000000));
            win.setNavigationBarColor(0xFF000000);          // 底部导航条也全黑，上下一致
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                android.view.View dv0 = win.getDecorView();
                dv0.setSystemUiVisibility(dv0.getSystemUiVisibility()
                        & ~android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            }
            android.view.View dv = getWindow().getDecorView();
            dv.setSystemUiVisibility(dv.getSystemUiVisibility() & ~android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        } catch (Exception ignored) { }
        lifecycleRegistry.setCurrentState(Lifecycle.State.CREATED);
        try {
            buildUi();
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.CAMERA}, 9);
            } else {
                previewView.post(this::startCamera);
            }
        } catch (Throwable t) {
            showFatal(t);
        }
    }

    /** 相机页任何异常都不闪退，直接显示原因，方便定位 */
    private void showFatal(Throwable t) {
        try {
            if (rootF == null) return;
            String msg = "相机初始化失败\n" + t.getClass().getName() + "\n" + t.getMessage();
            TextView tvErr = new TextView(this);
            tvErr.setText(msg);
            tvErr.setTextSize(14);
            tvErr.setTextColor(0xFFFF6B6B);
            tvErr.setBackgroundColor(0xE6070A0D);
            tvErr.setPadding(dp(16), dp(16), dp(16), dp(16));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.CENTER;
            rootF.addView(tvErr, lp);
        } catch (Throwable ignored) {
        }
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        rootF = root;
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.setBackgroundColor(0xFF000000);

        // 预览：官方 PreviewView，FILL_CENTER 裁剪填满取景框，不拉伸
        previewView = new PreviewView(this);
        previewView.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        previewView.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        root.addView(previewView, new FrameLayout.LayoutParams(dp(100), dp(100)));

        // 取景框描边
        frameView = new View(this);
        GradientDrawable fg = new GradientDrawable();
        fg.setColor(0x00000000);
        fg.setStroke(Math.max(1, dp(1)), 0x1AFFFFFF);
        frameView.setBackground(fg);
        root.addView(frameView, new FrameLayout.LayoutParams(dp(100), dp(100)));

        // 顶部：取消 / 闪光灯 / 旋转 / 切换
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(10), dp(10), dp(10), dp(10));
        top.setClipChildren(false);
        top.setClipToPadding(false);

        FrameLayout cancel = iconPill(new XDrawable(0xFFFF5D5D), 20);
        cancel.setOnClickListener(v -> { setResult(RESULT_CANCELED); finish(); });
        cancel.setContentDescription("取消");
        top.addView(cancel);
        spin(cancel);

        View sp = new View(this);
        top.addView(sp, new LinearLayout.LayoutParams(0, 1, 1));

        final FrameLayout modePill = new FrameLayout(this);
        GradientDrawable mbg = new GradientDrawable();
        mbg.setColor(0x66000000);
        mbg.setCornerRadius(dp(14));
        modePill.setBackground(mbg);
        modePill.setPadding(dp(11), dp(8), dp(11), dp(8));
        modeIcon = new android.widget.ImageView(this);
        modeIcon.setImageDrawable(new ModeDrawable(sceneMode, Theme.ACCENT));
        FrameLayout.LayoutParams mip = new FrameLayout.LayoutParams(dp(21), dp(21));
        mip.gravity = Gravity.CENTER;
        modePill.addView(modeIcon, mip);
        modePill.setContentDescription("拍照模式");
        modePill.setOnClickListener(v -> {
            sceneMode = (sceneMode + 1) % 3;
            getSharedPreferences("cam", MODE_PRIVATE).edit().putInt("mode", sceneMode).apply();
            modeIcon.setImageDrawable(new ModeDrawable(sceneMode, Theme.ACCENT));
            applySceneMode();
            PmToast.show(CameraActivity.this, sceneMode == 0 ? "拍照模式 白天"
                    : (sceneMode == 1 ? "拍照模式 夜晚" : "拍照模式 自动"));
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.rightMargin = dp(8);
        top.addView(modePill, mlp);
        this.modePill = modePill;
        spin(modePill);

        final FrameLayout flashPill = new FrameLayout(this);
        GradientDrawable fbg = new GradientDrawable();
        fbg.setColor(0x66000000);
        fbg.setCornerRadius(dp(14));
        flashPill.setBackground(fbg);
        flashPill.setPadding(dp(11), dp(8), dp(11), dp(8));
        final android.widget.ImageView flashIcon = new android.widget.ImageView(this);
        flashIcon.setImageDrawable(new BoltDrawable(0x99C8D2DA));      // 关：灰色图标
        FrameLayout.LayoutParams fip = new FrameLayout.LayoutParams(dp(21), dp(21));
        fip.gravity = Gravity.CENTER;
        flashPill.addView(flashIcon, fip);
        final TextView flashA = new TextView(this);
        flashA.setText("A");
        flashA.setTextSize(9);
        flashA.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        flashA.setTextColor(0xFF38C6F4);
        FrameLayout.LayoutParams fap = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fap.gravity = Gravity.END | Gravity.TOP;
        flashA.setVisibility(View.GONE);
        flashPill.addView(flashA, fap);
        flashPill.setContentDescription("闪光灯");
        flashPill.setOnClickListener(v -> {
            flashMode = (flashMode + 1) % 3;                            // 关 -> 开 -> 自动
            boolean on = flashMode != 0;
            flashIcon.setImageDrawable(new BoltDrawable(on ? 0xFF38C6F4 : 0x99C8D2DA));
            flashA.setVisibility(flashMode == 2 ? View.VISIBLE : View.GONE);
            applyFlashMode();
            PmToast.show(CameraActivity.this,
                    flashMode == 0 ? "闪光灯 关闭" : (flashMode == 1 ? "闪光灯 开启" : "闪光灯 自动"));
        });
        flashBtn = flashPill;
        top.addView(flashBtn);
        spin(flashBtn);

        FrameLayout flip = iconPill(new SwapDrawable(0xFF38C6F4), 20);
        flip.setOnClickListener(v -> {
            lensFacing = lensFacing == CameraSelector.LENS_FACING_BACK
                    ? CameraSelector.LENS_FACING_FRONT
                    : CameraSelector.LENS_FACING_BACK;
            bindUseCases();
        });
        flip.setContentDescription("切换摄像头");
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.leftMargin = dp(8);
        top.addView(flip, flp);
        spin(flip);
        spin(flip);

        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.TOP;
        chrome = new FrameLayout(this);
        chrome.setClipChildren(false);
        chrome.setClipToPadding(false);
        root.addView(chrome, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        chrome.addView(top, tlp);
        topBar = top;

        // 底部：倍率胶囊 + 快门
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        bottom.setPadding(dp(10), dp(10), dp(10), dp(26));
        bottom.setClipChildren(false);
        bottom.setClipToPadding(false);

        LinearLayout rowz = new LinearLayout(this);
        rowz.setOrientation(LinearLayout.HORIZONTAL);
        rowz.setGravity(Gravity.CENTER);
        rowz.setClipChildren(false);
        rowz.setClipToPadding(false);
        bottom.addView(rowz);
        zoomRow = rowz;

        FrameLayout shutterBox = new FrameLayout(this);
        View ring = new View(this);
        GradientDrawable rg = new GradientDrawable();
        rg.setShape(GradientDrawable.OVAL);
        rg.setColor(0x00000000);
        rg.setStroke(dp(3), 0xFFF2F6F9);
        ring.setBackground(rg);
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(dp(78), dp(78));
        rlp.gravity = Gravity.CENTER;
        shutterBox.addView(ring, rlp);

        View coreDot = new View(this);
        GradientDrawable cg = new GradientDrawable();
        cg.setShape(GradientDrawable.OVAL);
        cg.setColor(0xFFF2F6F9);
        coreDot.setBackground(cg);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(60), dp(60));
        clp.gravity = Gravity.CENTER;
        shutterBox.addView(coreDot, clp);

        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(78), dp(78));
        slp.topMargin = dp(18);
        slp.gravity = Gravity.CENTER_HORIZONTAL;
        bottom.addView(shutterBox, slp);
        shutterBox.setOnClickListener(v -> {
            shutterBox.animate().scaleX(0.94f).scaleY(0.94f).setDuration(60)
                    .withEndAction(() -> shutterBox.animate().scaleX(1f).scaleY(1f)
                            .setDuration(90).start()).start();
            shoot();
        });

        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.BOTTOM;
        chrome.addView(bottom, blp);
        bottomBar = bottom;

        setContentView(root);

        android.content.SharedPreferences sp0 = getSharedPreferences("cam", MODE_PRIVATE);
        uiRotByBase[1] = sp0.getInt("ui1", 90);
        uiRotByBase[3] = sp0.getInt("ui3", 270);
        sceneMode = sp0.getInt("mode", 2);
        setupOrientationSensor();

        pinch = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                setDisplayZoom(zoomRatio * d.getScaleFactor());
                return true;
            }

            @Override
            public void onScaleEnd(ScaleGestureDetector d) {
                buildZoomChips();
            }
        });
        previewView.setOnTouchListener((v, e) -> {
            if (e.getPointerCount() == 1) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        tapDownX = e.getX(); tapDownY = e.getY(); tapPossible = true;
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (Math.hypot(e.getX() - tapDownX, e.getY() - tapDownY) > dp(12)) tapPossible = false;
                        break;
                    case MotionEvent.ACTION_UP:
                        if (tapPossible && !pinch.isInProgress()) focusAt(e.getX(), e.getY());
                        tapPossible = false;
                        break;
                }
            } else {
                tapPossible = false;
            }
            return pinch.onTouchEvent(e);
        });

        root.addOnLayoutChangeListener((v, l, t, r, bb, ol, ot, or, ob) -> layoutFrame());
    }

    /** 取景框 1:1.851，贴底、不超出顶部控制条，绝不拉伸 */
    private void layoutFrame() {
        if (rootF == null || previewView == null) return;
        int vw = rootF.getWidth(), vh = rootF.getHeight();
        if (vw == 0 || vh == 0) return;
        int topH = topBar == null ? 0 : topBar.getHeight();
        int marginB = dp(4);
        int maxH = vh - topH - marginB;
        int w = vw;
        int h = Math.round(vw / FRAME_ASPECT);
        if (h > maxH) {
            h = maxH;
            w = Math.round(h * FRAME_ASPECT);
        }
        // 画面转过 90° 时，外层尺寸互换但中心点不变，所以看到的位置/大小和不转时一模一样
        boolean swap = (previewDeg % 180) != 0;
        int lw = swap ? h : w;
        int lh = swap ? w : h;
        int centerY = vh - marginB - h / 2;

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(lw, lh);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.topMargin = centerY - lh / 2;
        previewView.setLayoutParams(lp);
        if (frameView != null) {
            FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(lw, lh);
            fp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            fp.topMargin = centerY - lh / 2;
            frameView.setLayoutParams(fp);
        }
    }

    /** 登记一个要「绕自身中心原地旋转」的控件 */
    private void spin(View v) {
        if (v != null) spinViews.add(v);
    }

    /** 只在原位置绕中心转，不改尺寸、不搬位置；父容器放开裁剪以免边缘被切 */
    private void applySpin() {
        for (View v : spinViews) {
            v.animate().rotation(uiDeg).setDuration(220)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
    }

    private void applyFlashMode() {
        try {
            if (imageCapture != null) {
                imageCapture.setFlashMode(flashMode == 1 ? ImageCapture.FLASH_MODE_ON
                        : (flashMode == 2 ? ImageCapture.FLASH_MODE_AUTO : ImageCapture.FLASH_MODE_OFF));
            }
        } catch (Throwable ignored) { }
    }

    /** 拍照模式：白天归中曝光，夜晚补一档提亮，自动交给相机测光不干预 */
    private void applySceneMode() {
        try {
            if (camera == null) return;
            androidx.camera.core.ExposureState es = camera.getCameraInfo().getExposureState();
            if (es == null || !es.isExposureCompensationSupported()) return;
            android.util.Range<Integer> r = es.getExposureCompensationRange();
            int target;
            if (sceneMode == 1) {
                target = Math.min(r.getUpper(), Math.max(r.getLower(), 1));
            } else if (sceneMode == 0) {
                target = 0;
            } else {
                return;
            }
            camera.getCameraControl().setExposureCompensationIndex(target);
        } catch (Throwable ignored) { }
    }

    /** 纯图标胶囊：深色圆角底 + 居中图标 */
    private FrameLayout iconPill(android.graphics.drawable.Drawable icon, int sizeDp) {
        FrameLayout box = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x66000000);
        bg.setCornerRadius(dp(14));
        box.setBackground(bg);
        box.setPadding(dp(11), dp(8), dp(11), dp(8));
        android.widget.ImageView iv = new android.widget.ImageView(this);
        iv.setImageDrawable(icon);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp));
        lp.gravity = Gravity.CENTER;
        box.addView(iv, lp);
        return box;
    }

    /** 24 栅格画布：把坐标换算到控件区域 */
    private static void grid(android.graphics.Rect b, float[] out) {
        float s = Math.min(b.width(), b.height()) / 24f;
        out[0] = b.left + (b.width() - 24 * s) / 2f;
        out[1] = b.top + (b.height() - 24 * s) / 2f;
        out[2] = s;
    }

    /** 红色叉 */
    static class XDrawable extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        XDrawable(int color) {
            p.setColor(color);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        }
        @Override public void draw(android.graphics.Canvas c) {
            float[] g = new float[3];
            grid(getBounds(), g);
            float ox = g[0], oy = g[1], s = g[2];
            p.setStrokeWidth(2.2f * s);
            c.drawLine(ox + 6 * s, oy + 6 * s, ox + 18 * s, oy + 18 * s, p);
            c.drawLine(ox + 18 * s, oy + 6 * s, ox + 6 * s, oy + 18 * s, p);
        }
        @Override public void setAlpha(int a) { p.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { p.setColorFilter(cf); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** 相机 + 3/4 环形箭头（切换摄像头） */
    static class SwapDrawable extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint f = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        SwapDrawable(int color) {
            p.setColor(color);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
            f.setColor(color);
            f.setStyle(android.graphics.Paint.Style.FILL);
        }
        private void head(android.graphics.Canvas c, float cx, float cy, float ang,
                          float r, float s, float L, float W) {
            double a = Math.toRadians(ang);
            float x = cx + (float) (r * Math.cos(a)), y = cy + (float) (r * Math.sin(a));
            double t = Math.toRadians(ang + 90);
            float ux = (float) Math.cos(t), uy = (float) Math.sin(t);
            float nx = -uy, ny = ux;
            android.graphics.Path tri = new android.graphics.Path();
            tri.moveTo(x + ux * L * 0.85f * s, y + uy * L * 0.85f * s);
            tri.lineTo(x - ux * L * 0.15f * s + nx * W * s, y - uy * L * 0.15f * s + ny * W * s);
            tri.lineTo(x - ux * L * 0.15f * s - nx * W * s, y - uy * L * 0.15f * s - ny * W * s);
            tri.close();
            c.drawPath(tri, f);
        }
        @Override public void draw(android.graphics.Canvas c) {
            float[] g = new float[3];
            grid(getBounds(), g);
            float ox = g[0], oy = g[1], s = g[2];
            float cx = ox + 12 * s, cy = oy + 12 * s;

            // 3/4 圆：缺口在右上
            float r = 10.0f * s;
            p.setStrokeWidth(1.5f * s);
            android.graphics.RectF o = new android.graphics.RectF(cx - r, cy - r, cx + r, cy + r);
            c.drawArc(o, 48, 264, false, p);
            head(c, cx, cy, 312, s * 9.6f, s, 3.0f, 2.2f);

            // 相机：9.0 x 7.0，细线
            p.setStrokeWidth(0.95f * s);
            float w = 9f * s, h = 7f * s;
            android.graphics.RectF body = new android.graphics.RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
            c.drawRoundRect(body, 1.8f * s, 1.8f * s, p);
            // 顶部取景凸起
            android.graphics.RectF bump = new android.graphics.RectF(
                    cx - 1.8f * s, cy - h / 2 - 1.1f * s, cx + 1.8f * s, cy - h / 2);
            c.drawRoundRect(bump, 0.5f * s, 0.5f * s, p);
            // 镜头
            float lr = 1.5f * s;
            c.drawCircle(cx, cy, lr, p);
        }
        @Override public void setAlpha(int a) { p.setAlpha(a); f.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { p.setColorFilter(cf); f.setColorFilter(cf); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** 手绘闪电图标 */
    static class BoltDrawable extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        BoltDrawable(int color) {
            p.setColor(color);
            p.setStyle(android.graphics.Paint.Style.FILL);
        }
        @Override public void draw(android.graphics.Canvas c) {
            float[] g = new float[3];
            grid(getBounds(), g);
            float ox = g[0], oy = g[1], s = g[2];
            float[][] pts = {{13, 2}, {4, 14}, {11, 14}, {9, 22}, {20, 9}, {13, 9}};
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(ox + pts[0][0] * s, oy + pts[0][1] * s);
            for (int i = 1; i < pts.length; i++) path.lineTo(ox + pts[i][0] * s, oy + pts[i][1] * s);
            path.close();
            c.drawPath(path, p);
        }
        @Override public void setAlpha(int a) { p.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { p.setColorFilter(cf); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    /** 拍照模式图标：0 白天太阳 / 1 夜晚月牙+星 / 2 太阳打底 + 月牙压右上 */
    static class ModeDrawable extends android.graphics.drawable.Drawable {
        private final int mode, color;
        private final android.graphics.Paint st = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint fl = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint tp = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        ModeDrawable(int mode, int color) {
            this.mode = mode; this.color = color;
            st.setStyle(android.graphics.Paint.Style.STROKE);
            fl.setStyle(android.graphics.Paint.Style.FILL);
            st.setColor(color); fl.setColor(color); tp.setColor(color);
            st.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            fl.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            tp.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            tp.setTextAlign(android.graphics.Paint.Align.CENTER);
        }
        private void sun(android.graphics.Canvas c, float ox, float oy, float s,
                          float body, float r0, float r1) {
            st.setStrokeWidth(1.7f * s);
            c.drawCircle(ox + 12 * s, oy + 12 * s, body * s, st);
            for (int i = 0; i < 8; i++) {
                double a = Math.toRadians(i * 45);
                float ca = (float) Math.cos(a), sa = (float) Math.sin(a);
                float x1 = ox + (12 + r0 * ca) * s, y1 = oy + (12 + r0 * sa) * s;
                float x2 = ox + (12 + r1 * ca) * s, y2 = oy + (12 + r1 * sa) * s;
                c.drawLine(x1, y1, x2, y2, st);
            }
        }
        private void moon(android.graphics.Canvas c, float ox, float oy, float s,
                          float scale, float dx, float dy, boolean star) {
            c.save();
            c.translate(ox + 12 * s + dx * s, oy + 12 * s + dy * s);
            c.scale(scale, scale);
            c.translate(-12 * s, -12 * s);
            int sz = Math.max(1, (int) (24 * s));
            android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                    sz, sz, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas bc = new android.graphics.Canvas(bmp);
            bc.drawCircle(12 * s, 12 * s, 6.5f * s, fl);
            android.graphics.Paint cl = new android.graphics.Paint();
            cl.setXfermode(new android.graphics.PorterDuffXfermode(
                    android.graphics.PorterDuff.Mode.CLEAR));
            bc.drawCircle(15.6f * s, 11.0f * s, 4.8f * s, cl);
            c.drawBitmap(bmp, ox, oy, null);
            if (star) {
                float sx = ox + 17.2f * s, sy = oy + 6.8f * s;
                st.setStrokeWidth(1.3f * s);
                c.drawLine(sx, sy - 1.6f * s, sx, sy + 1.6f * s, st);
                c.drawLine(sx - 1.6f * s, sy, sx + 1.6f * s, sy, st);
            }
            c.restore();
        }
        @Override public void draw(android.graphics.Canvas c) {
            float[] g = new float[3];
            grid(getBounds(), g);
            float ox = g[0], oy = g[1], s = g[2];
            if (mode == 0) {
                sun(c, ox, oy, s, 4.6f, 5.7f, 8.3f);
            } else if (mode == 1) {
                moon(c, ox, oy, s, 1f, 0, 0, true);
            } else {
                moon(c, ox, oy, s, 1f, 0, 0, false);
                tp.setTextSize(4.4f * s);
                android.graphics.Paint.FontMetrics fm = tp.getFontMetrics();
                float ax = ox + 17.6f * s, ay = oy + 6.4f * s;
                c.drawText("A", ax, ay - (fm.ascent + fm.descent) / 2f, tp);
            }
        }
        @Override public void setAlpha(int a) { st.setAlpha(a); fl.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { st.setColorFilter(cf); fl.setColorFilter(cf); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private TextView pill(String text, int color, int bgColor) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        t.setTextColor(color);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bgColor);
        g.setCornerRadius(dp(14));
        t.setBackground(g);
        t.setPadding(dp(14), dp(8), dp(14), dp(8));
        return t;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (code == 9) {
            if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) {
                if (previewView != null) previewView.post(this::startCamera);
            } else {
                PmToast.show(this, "没有相机权限，无法拍照");
                setResult(RESULT_CANCELED);
                finish();
            }
        }
    }

    // ---------- CameraX ----------

    private void startCamera() {
        if (provider != null || starting) return;
        if (previewView.getWidth() == 0 || previewView.getHeight() == 0) {
            if (startTries++ < 60) previewView.postDelayed(this::startCamera, 32);
            return;
        }
        starting = true;
        try {
            // 双保险：即使 manifest 里的 MetadataHolderService 未生效，也显式指定 Camera2 实现
            try {
                ProcessCameraProvider.configureInstance(
                        androidx.camera.camera2.Camera2Config.defaultConfig());
            } catch (Throwable ignored) {
            }
            ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
            future.addListener(() -> {
                try {
                    provider = future.get();
                    starting = false;
                    bindUseCases();
                } catch (Throwable e) {
                    starting = false;
                    showFatal(e);
                }
            }, ContextCompat.getMainExecutor(this));
        } catch (Throwable e) {
            starting = false;
            showFatal(e);
        }
    }

    private void bindUseCases() {
        if (provider == null) return;
        try {
            provider.unbindAll();

            preview = new Preview.Builder().build();
            preview.setSurfaceProvider(previewView.getSurfaceProvider());

            imageCapture = new ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                    .setFlashMode(flashMode == 1 ? ImageCapture.FLASH_MODE_ON
                            : (flashMode == 2 ? ImageCapture.FLASH_MODE_AUTO : ImageCapture.FLASH_MODE_OFF))
                    .build();

            // 预览与拍照都保持同一个默认视场（4:3），PreviewView 只做 FILL_CENTER 显示裁剪，
            // 成片再按 1:1.851 中心裁一刀 —— 两者裁的是同一块区域，所以看到什么就拍到什么。

            CameraSelector selector = lensFacing == CameraSelector.LENS_FACING_FRONT
                    ? CameraSelector.DEFAULT_FRONT_CAMERA
                    : CameraSelector.DEFAULT_BACK_CAMERA;

            camera = provider.bindToLifecycle(this, selector, preview, imageCapture);
            bound = true;
            applyPreviewRotation();

            camera.getCameraInfo().getZoomState().observe(this, this::onZoomState);
            applySceneMode();
            buildZoomChips();
        } catch (Throwable e) {
            bound = false;
            showFatal(e);
        }
    }

    private void onZoomState(ZoomState zs) {
        if (zs == null) return;
        minZoom = zs.getMinZoomRatio();
        maxZoom = zs.getMaxZoomRatio();
        zoomRatio = Math.max(minZoom, Math.min(maxZoom, zs.getZoomRatio()));
        buildZoomChips();
    }

    /** 点按取景框：对该点对焦 + 测光，3 秒后回到连续对焦 */
    private void focusAt(float sx, float sy) {
        if (camera == null || previewView == null) return;
        try {
            MeteringPoint mp = previewView.getMeteringPointFactory().createPoint(sx, sy);
            camera.getCameraControl().startFocusAndMetering(
                    new FocusMeteringAction.Builder(mp,
                            FocusMeteringAction.FLAG_AF | FocusMeteringAction.FLAG_AE)
                            .setAutoCancelDuration(3, TimeUnit.SECONDS)
                            .build());
            showFocusRing(sx, sy);
        } catch (Throwable ignored) {
        }
    }

    private void showFocusRing(float x, float y) {
        if (previewView == null) return;
        if (focusRing == null) {
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(0x00000000);
            g.setStroke(Math.max(1, dp(2)), Theme.ACCENT);
            focusRing = new View(this);
            focusRing.setBackground(g);
            previewView.addView(focusRing, new FrameLayout.LayoutParams(dp(64), dp(64)));
        }
        focusRing.animate().cancel();
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) focusRing.getLayoutParams();
        lp.leftMargin = (int) (x - dp(32));
        lp.topMargin = (int) (y - dp(32));
        focusRing.setLayoutParams(lp);
        focusRing.setAlpha(1f);
        focusRing.setVisibility(View.VISIBLE);
        focusRing.animate().alpha(0f).setStartDelay(600).setDuration(300)
                .withEndAction(() -> focusRing.setVisibility(View.GONE)).start();
    }

    /** 0.75 只有设备真能拍到更广时才出现 */
    private boolean canWide() {
        return bound && minZoom <= 0.751f;
    }

    private String label(float f) {
        if (Math.abs(f - Math.round(f)) < 0.001f) return ((int) f) + "x";
        return (f == 0.75f) ? "0.75x" : String.format(java.util.Locale.US, "%.2fx", f);
    }

    private void buildZoomChips() {
        if (zoomRow == null) return;
        zoomRow.removeAllViews();
        spinViews.removeIf(v -> v.getParent() == null);
        float shown = zoomRatio;
        for (float f : zoomPresets) {
            if (f < 1f && !canWide()) continue;
            if (f > maxZoom + 0.01f) continue;
            boolean on = Math.abs(f - shown) < 0.08f;

            FrameLayout touch = new FrameLayout(this);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
            tlp.leftMargin = dp(4);
            tlp.rightMargin = dp(4);
            touch.setLayoutParams(tlp);

            TextView t = new TextView(this);
            t.setText(label(f));
            t.setTextSize(13);
            t.setTypeface(on ? android.graphics.Typeface.DEFAULT_BOLD
                    : android.graphics.Typeface.DEFAULT);
            t.setTextColor(on ? 0xFF04202B : 0xFFB6C3CE);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(15), 0, dp(15), 0);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(18));
            if (on) {
                g.setColor(0xFF38C6F4);
            } else {
                g.setColor(0xE6262B32);
                g.setStroke(Math.max(1, dp(1)), 0x1AFFFFFF);
            }
            t.setBackground(g);
            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
            clp.gravity = Gravity.CENTER;
            touch.addView(t, clp);

            final float z = f;
            touch.setOnClickListener(v -> setDisplayZoom(z));
            zoomRow.addView(touch);
            spin(touch);
        }
    }

    private void setDisplayZoom(float target) {
        if (!bound || camera == null) return;
        float t = Math.max(minZoom, Math.min(maxZoom, target));
        zoomRatio = t;
        camera.getCameraControl().setZoomRatio(t);
        buildZoomChips();
    }

    /** 预览与成片同一目标方向：跟随屏幕 + 手动旋转叠加 */
    /**
     * 界面控件一律不动，只把预览画面转正：
     * 手指把手机逆时针转 90°（+x 轴朝上）时，画面要逆时针纠正 90°，即顺时针转 270°。
     */
    private void applyPreviewRotation() {
        // 预览：CameraX 按屏幕(固定竖屏)出图，再按重力测到的真实朝向把画面转正
        // 成片：交给 CameraX 的 targetRotation 出正立图（已确认正确）
        int base = devRotation;                    // 0/1/2/3，由加速度计重力分量算出
        int manual = (manualRot / 90) % 4;
        // 加速度计的 r 与画面需反向补偿：r=1 要转 -90°(270)，r=3 要转 +90°
        // 预览只需处理「倒着拿」这一种情况；两个横屏方向都不再转画面（实测转了反而 180°）
        int deg = (base == 2) ? 180 : 0;
        previewDeg = deg;
        // 横屏：文字/胶囊绕原中心再转 90°（显示为横向）；竖屏：必须回到 0°
        boolean land = (base == 1 || base == 3);
        if (!land) manualRot = 0;          // 回到竖屏一律清零，保证一定回正
        // 两个横屏方向要相反的角度，否则反向横拿时文字会倒 180°
        // 每个握持方向各自的文字角度（可在界面里用「旋转」调，调完记住）
        uiDeg = land ? uiRotByBase[base] : 0;
        try {
            if (preview != null) preview.setTargetRotation(0);
            // 成片方向已确认正确，不跟随「旋转」按钮，按钮只用于微调预览
            if (imageCapture != null) imageCapture.setTargetRotation(base);
            if (previewView != null) previewView.setRotation(deg);
            if (frameView != null) frameView.setRotation(deg);
            PmToast.rotation = uiDeg;
            applySpin();
        } catch (Throwable ignored) { }
        layoutFrame();
    }

    /** 用重力方向判断手机真实朝向：窗口锁竖屏，方向只能自己算 */
    private void setupOrientationSensor() {
        try {
            sensorMgr = (android.hardware.SensorManager) getSystemService(SENSOR_SERVICE);
            if (sensorMgr == null) return;
            accelSensor = sensorMgr.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER);
            accelListener = new android.hardware.SensorEventListener() {
                @Override public void onSensorChanged(android.hardware.SensorEvent e) {
                    float x = e.values[0], y = e.values[1];
                    int r;
                    if (Math.abs(x) > Math.abs(y)) {
                        // 横屏：设备 +x 轴朝上 => 逆时针转了 90°（ROTATION_90）
                        r = x > 0 ? 1 : 3;
                    } else {
                        r = y > 0 ? 0 : 2;
                    }
                    long now = android.os.SystemClock.elapsedRealtime();
                    if (r != pendingRot) {
                        pendingRot = r;
                        pendingSince = now;
                    } else if (r != devRotation && now - pendingSince > 300) {
                        devRotation = r;
                        applyPreviewRotation();
                    }
                }
                @Override public void onAccuracyChanged(android.hardware.Sensor s, int a) { }
            };
        } catch (Throwable ignored) { }
    }

    private void shoot() {
        if (taking || !bound || imageCapture == null) return;
        taking = true;
        try {
            imageCapture.setTargetRotation(devRotation);
        } catch (Throwable ignored) { }
        // 横着拿手机拍 -> 成片按横向比例裁，进编辑页就是横的
        shotAspect = (devRotation == 1 || devRotation == 3) ? (1f / FRAME_ASPECT) : FRAME_ASPECT;
        try {
            outFile = new File(getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES),
                    "cap_" + System.currentTimeMillis() + ".jpg");
            File dir = outFile.getParentFile();
            if (dir != null && !dir.exists()) dir.mkdirs();

            ImageCapture.OutputFileOptions opts =
                    new ImageCapture.OutputFileOptions.Builder(outFile).build();
            final File target = outFile;
            imageCapture.takePicture(opts, ContextCompat.getMainExecutor(this),
                    new ImageCapture.OnImageSavedCallback() {
                        @Override
                        public void onImageSaved(ImageCapture.OutputFileResults res) {
                            finishShot(target);
                        }

                        @Override
                        public void onError(ImageCaptureException e) {
                            taking = false;
                            PmToast.show(CameraActivity.this, "拍照失败：" + e.getMessage());
                        }
                    });

            main.postDelayed(() -> {
                if (taking) {
                    taking = false;
                    PmToast.show(CameraActivity.this, "拍照超时，请重试");
                }
            }, 4000);
        } catch (Exception e) {
            taking = false;
            PmToast.show(this, "拍照失败：" + e.getMessage());
        }
    }

    private void finishShot(File f) {
        // CameraX 已写入正确方向的 EXIF；这里按取景框比例兜底裁一刀，清掉 EXIF
        if (f != null && f.exists() && f.length() > 0) rotateFile(f, 0, shotAspect);
        final boolean ok = f != null && f.exists() && f.length() > 0;
        taking = false;
        if (!ok) {
            PmToast.show(this, "拍照没有生成图片，请重试");
            return;
        }
        Intent i = new Intent();
        i.putExtra("path", f.getAbsolutePath());
        setResult(RESULT_OK, i);
        finish();
    }

    private static int exifDeg(File f) {
        try {
            android.media.ExifInterface ex = new android.media.ExifInterface(f.getAbsolutePath());
            int o = ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_NORMAL);
            if (o == android.media.ExifInterface.ORIENTATION_ROTATE_90) return 90;
            if (o == android.media.ExifInterface.ORIENTATION_ROTATE_180) return 180;
            if (o == android.media.ExifInterface.ORIENTATION_ROTATE_270) return 270;
            if (o == android.media.ExifInterface.ORIENTATION_TRANSPOSE) return 90;
            if (o == android.media.ExifInterface.ORIENTATION_TRANSVERSE) return 270;
        } catch (Exception ignored) { }
        return 0;
    }

    /** 按 EXIF 转正，再按取景框比例居中裁一刀 */
    private void rotateFile(File f, int fallbackDeg, float aspect) {
        try {
            int deg = exifDeg(f);
            deg = (deg + fallbackDeg) % 360;   // EXIF 角度 + 预览旋转角，两者叠加
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            // 不用转也不用裁、尺寸也没超上限 → 原文件直接用，别白压一次
            if (deg == 0 && aspect > 0.05f) {
                float a0 = (float) o.outWidth / (float) o.outHeight;
                boolean needCrop = a0 > aspect * 1.001f || a0 < aspect / 1.001f;
                boolean needScale = Math.max(o.outWidth, o.outHeight) > 4096;
                if (!needCrop && !needScale) return;
            }
            int s = 1;
            while (Math.max(o.outWidth, o.outHeight) / s > 4096) s *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = s;
            Bitmap src = BitmapFactory.decodeFile(f.getAbsolutePath(), o2);
            if (src == null) return;

            Bitmap cur = src;
            if (deg != 0) {
                Matrix m = new Matrix();
                m.postRotate(deg);
                cur = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
            }
            Bitmap out = cur;
            if (aspect > 0.05f) {
                float a = (float) cur.getWidth() / (float) cur.getHeight();
                int cw = cur.getWidth(), ch = cur.getHeight();
                if (a > aspect * 1.001f) cw = Math.round(ch * aspect);
                else if (a < aspect / 1.001f) ch = Math.round(cw / aspect);
                cw = Math.max(1, Math.min(cw, cur.getWidth()));
                ch = Math.max(1, Math.min(ch, cur.getHeight()));
                if (cw != cur.getWidth() || ch != cur.getHeight()) {
                    out = Bitmap.createBitmap(cur, (cur.getWidth() - cw) / 2,
                            (cur.getHeight() - ch) / 2, cw, ch);
                }
            }
            FileOutputStream fo = new FileOutputStream(f);
            out.compress(Bitmap.CompressFormat.JPEG, 97, fo);   // 中间文件尽量少损，最终质量留给保存档位
            fo.close();
            if (out != cur) out.recycle();
            if (cur != src) cur.recycle();
            src.recycle();
            android.media.ExifInterface ex = new android.media.ExifInterface(f.getAbsolutePath());
            ex.setAttribute(android.media.ExifInterface.TAG_ORIENTATION,
                    String.valueOf(android.media.ExifInterface.ORIENTATION_NORMAL));
            ex.saveAttributes();
        } catch (Exception ignored) { }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration cfg) {
        super.onConfigurationChanged(cfg);
        if (previewView != null) {
            previewView.postDelayed(() -> {
                layoutFrame();
                applyPreviewRotation();
                buildZoomChips();
            }, 120);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        lifecycleRegistry.setCurrentState(Lifecycle.State.RESUMED);
        try {
            if (sensorMgr != null && accelListener != null && accelSensor != null) {
                sensorMgr.registerListener(accelListener, accelSensor,
                        android.hardware.SensorManager.SENSOR_DELAY_UI);
            }
        } catch (Throwable ignored) { }
        if (provider == null && previewView != null
                && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            previewView.post(this::startCamera);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (lifecycleRegistry.getCurrentState() != Lifecycle.State.DESTROYED) {
            lifecycleRegistry.setCurrentState(Lifecycle.State.STARTED);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            if (sensorMgr != null && accelListener != null) sensorMgr.unregisterListener(accelListener);
        } catch (Throwable ignored) { }
        if (lifecycleRegistry.getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
            lifecycleRegistry.setCurrentState(Lifecycle.State.STARTED);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (lifecycleRegistry.getCurrentState() != Lifecycle.State.DESTROYED) {
            lifecycleRegistry.setCurrentState(Lifecycle.State.CREATED);
        }
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (provider != null) {
            try { provider.unbindAll(); } catch (Exception ignored) { }
            provider = null;
        }
        bound = false;
        lifecycleRegistry.setCurrentState(Lifecycle.State.DESTROYED);
        super.onDestroy();
    }
}
