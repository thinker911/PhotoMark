package com.thinker.photomark;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.Gravity;
import android.view.OrientationEventListener;
import android.view.ScaleGestureDetector;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 内置相机（Camera2）：自己取景、自己快门、自己存文件。
 * 支持双指/按钮变焦，按手机方向自动把照片转正。
 */
public class CameraActivity extends Activity {

    private TextureView tv;
    private boolean fillMode = true;
    private int rotDeg = 0;
    private float shotAspect = 0f;
    /** 取景框定死比例：宽/高 = 1/1.851 = 0.5402（横:竖 = 1:1.851），成片裁切用同一常量 */
    private static final float FRAME_ASPECT = 1f / 1.851f;
    private float picAspectP = 0f;   // 照片本身的比例（竖屏时已换算成 宽/高），取景块按它定死   // 拍照瞬间取景窗口的宽高比，用于把照片裁成和预览完全一致   // true=铺满裁切，false=整幅(4:3)留边
    private FrameLayout rootF;
    private TextView flashBtn;
    private LinearLayout zoomRow;
    private LinearLayout topBar, bottomBar;   // 取景框在两者之间居中，避免被控制条压住
    private final float[] zoomPresets = {0.7f, 1f, 2f, 3f, 5f};
    private String mainId, wideId;      // 主摄 / 超广角
    private boolean preferWide = false; // 当前是否用超广角
    private float baseZoom = 1f;        // 该镜头的基准倍率（超广角记为 0.7）

    private CameraManager cm;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader;
    private Surface previewSurface;
    private String camId;
    private int facing = CameraCharacteristics.LENS_FACING_BACK;
    private int sensorOrientation = 90;
    private Rect activeArray;
    private String lastPreviewDiag = "";

    /** 只读诊断：记录相机实际回报的视野裁剪区域与变焦值，不参与任何成像逻辑 */
    private void recordCaptureDiag(String key, CaptureResult r) {
        if (r == null) return;
        try {
            Rect c = r.get(CaptureResult.SCALER_CROP_REGION);
            Float z = null;
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                z = r.get(CaptureResult.CONTROL_ZOOM_RATIO);
            }
            String v = (c == null ? "null"
                    : "[" + c.left + "," + c.top + "-" + c.right + "," + c.bottom
                      + "] " + c.width() + "x" + c.height())
                    + " · zoom=" + (z == null ? "null" : String.format(Locale.US, "%.3f", z));
            if ("preview".equals(key) && v.equals(lastPreviewDiag)) return;
            if ("preview".equals(key)) lastPreviewDiag = v;
            getSharedPreferences("camera_diag", MODE_PRIVATE).edit()
                    .putString(key, v).apply();
        } catch (Throwable ignored) { }
    }
    private float maxZoom = 1f;
    private float minZoom = 1f;
    private boolean ratioMode = false;   // 用 CONTROL_ZOOM_RATIO（逻辑相机，可跨到超广角）
    private float zoom = 1f;
    private long lastZoomAt = 0;
    private Runnable zoomTask;
    private Size previewSize, picSize;

    private HandlerThread thread;
    private Handler bg;
    private boolean taking;
    private File outFile;

    private boolean flashOn = false;   // 闪光灯默认关闭
    private int deviceDeg = 0;
    private View frame;        // 取景区域的细描边，让 4:3 那块看起来是“相框”而不是黑屏         // 手机相对自然竖屏的顺时针角度
    private OrientationEventListener orient;
    private ScaleGestureDetector pinch;

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        rootF = root;
        root.setBackgroundColor(0xFF070A0D);

        tv = new TextureView(this);
        root.addView(tv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        frame = new View(this);
        android.graphics.drawable.GradientDrawable fg = new android.graphics.drawable.GradientDrawable();
        fg.setColor(0x00000000);
        fg.setStroke(Math.max(1, dp(1)), 0x1AFFFFFF);
        frame.setBackground(fg);
        root.addView(frame, new FrameLayout.LayoutParams(dp(100), dp(100)));

        // 顶部：取消 / 闪光灯 / 切换
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(10), dp(10), dp(10), dp(10));

        TextView cancel = pill("取消", 0xFFF2F6F9, 0x66000000);
        cancel.setOnClickListener(v -> { setResult(RESULT_CANCELED); finish(); });
        top.addView(cancel);

        View sp = new View(this);
        top.addView(sp, new LinearLayout.LayoutParams(0, 1, 1));

        flashBtn = pill("闪光灯 关", 0xFFF2F6F9, 0x66000000);
        flashBtn.setOnClickListener(v -> {
            flashOn = !flashOn;
            flashBtn.setText(flashOn ? "闪光灯 开" : "闪光灯 关");
            applyPreview();
        });
        top.addView(flashBtn);

        final TextView fitBtn = pill("全屏", 0xFFF2F6F9, 0x66000000);
        fitBtn.setText("旋转");
        fitBtn.setOnClickListener(v -> {
            rotDeg = (rotDeg + 90) % 360;
            getSharedPreferences("pm", MODE_PRIVATE).edit()
                    .putInt("cam_rot2", rotDeg).apply();
            applyTransform();
            PmToast.show(this, "预览旋转 " + rotDeg + "°");
        });
        LinearLayout.LayoutParams fitp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fitp.leftMargin = dp(8);
        top.addView(fitBtn, fitp);

        TextView flip = pill("切换", 0xFFF2F6F9, 0x66000000);
        flip.setOnClickListener(v -> {
            facing = facing == CameraCharacteristics.LENS_FACING_BACK
                    ? CameraCharacteristics.LENS_FACING_FRONT
                    : CameraCharacteristics.LENS_FACING_BACK;
            closeCamera();
            openCamera();
        });
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.leftMargin = dp(8);
        top.addView(flip, flp);

        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.gravity = Gravity.TOP;
        root.addView(top, tlp);
        topBar = top;

        // 底部：变焦 − 倍率 + / 快门
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        bottom.setPadding(dp(10), dp(10), dp(10), dp(26));

        LinearLayout rowz = new LinearLayout(this);
        rowz.setOrientation(LinearLayout.HORIZONTAL);
        rowz.setGravity(Gravity.CENTER);
        rowz.setBackground(null);          // 每个倍率独立胶囊，不再有一整条长底
        rowz.setPadding(0, 0, 0, 0);
        bottom.addView(rowz);
        zoomRow = rowz;
        buildZoomChips();

        // 快门：外圈细描边 + 中间留缝 + 内实心圆（与系统相机一致）
        FrameLayout shutterBox = new FrameLayout(this);
        View ring = new View(this);
        android.graphics.drawable.GradientDrawable rg =
                new android.graphics.drawable.GradientDrawable();
        rg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        rg.setColor(0x00000000);
        rg.setStroke(dp(3), 0xFFF2F6F9);
        ring.setBackground(rg);
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(dp(78), dp(78));
        rlp.gravity = Gravity.CENTER;
        shutterBox.addView(ring, rlp);

        View core = new View(this);
        android.graphics.drawable.GradientDrawable cg =
                new android.graphics.drawable.GradientDrawable();
        cg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        cg.setColor(0xFFF2F6F9);
        core.setBackground(cg);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(60), dp(60));
        clp.gravity = Gravity.CENTER;
        shutterBox.addView(core, clp);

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
        root.addView(bottom, blp);
        bottomBar = bottom;

        setContentView(root);
        root.post(this::applyTransform);
        root.addOnLayoutChangeListener((v, l, t, r, bb, ol, ot, or, ob) -> {
            if (bb - t != ob - ot || r - l != or - ol) applyTransform();
        });

        pinch = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            public boolean onScale(ScaleGestureDetector d) {
                setDisplayZoom(displayZoom() * d.getScaleFactor(), false);
                return true;
            }

            public void onScaleEnd(ScaleGestureDetector d) {
                buildZoomChips();
            }
        });
        tv.setOnTouchListener((v, e) -> pinch.onTouchEvent(e));

        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 9);
        } else {
            startBg();
        }

        tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { openCamera(); }
            public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { applyTransform(); }
            public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { return true; }
            public void onSurfaceTextureUpdated(SurfaceTexture s) { }
        });

        // 以前「旋转」只是存了个数、从没真正作用到画面上；现在矩阵会用它，
        // 所以丢掉历史遗留的角度，从 0 开始，需要再手动转
        getSharedPreferences("pm", MODE_PRIVATE).edit().remove("cam_rot2").apply();
        rotDeg = 0;
        orient = new OrientationEventListener(this) {
            public void onOrientationChanged(int o) {
                if (o == ORIENTATION_UNKNOWN) return;
                int deg = ((o + 45) / 90 * 90) % 360;
                if (deg != deviceDeg) {
                    deviceDeg = deg;
                    applyTransform();
                }
            }
        };
    }

    /** 是否具备 0.7x 能力：逻辑相机变焦下探到 0.7，或有独立超广角镜头 */
    private boolean canWide() {
        if (ratioMode) return minZoom <= 0.75f;
        return wideId != null;
    }

    /** 倍率胶囊：当前档高亮；0.7 仅在设备真能拍到更广画面时显示 */
    private void buildZoomChips() {
        if (zoomRow == null) return;
        zoomRow.removeAllViews();
        zoomRow.setBackground(null);
        zoomRow.setPadding(0, 0, 0, 0);
        float shown = displayZoom();
        for (float f : zoomPresets) {
            if (f < 1f && !canWide()) continue;   // 拍不到更广就不放这个按钮
            if (f > maxZoom + 0.01f) continue;
            boolean on = Math.abs(f - shown) < 0.06f;
            String label = f == Math.round(f) ? ((int) f) + "x" : f + "x";

            // 外壳负责触摸面积（44dp 高），里面 36dp 的胶囊负责外观
            FrameLayout touch = new FrameLayout(this);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(44));
            tlp.leftMargin = dp(4);
            tlp.rightMargin = dp(4);
            touch.setLayoutParams(tlp);

            TextView t = new TextView(this);
            t.setText(label);
            t.setTextSize(13);
            t.setTypeface(on ? android.graphics.Typeface.DEFAULT_BOLD
                    : android.graphics.Typeface.DEFAULT);
            t.setTextColor(on ? 0xFF04202B : 0xFFB6C3CE);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(15), 0, dp(15), 0);
            android.graphics.drawable.GradientDrawable g =
                    new android.graphics.drawable.GradientDrawable();
            g.setCornerRadius(dp(18));
            if (on) {
                g.setColor(0xFF38C6F4);            // 选中：主色实心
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
        }
    }

    /** 当前实际显示倍率 */
    private float displayZoom() {
        return ratioMode ? zoom : baseZoom * zoom;
    }

    private void setDisplayZoom(float target) {
        setDisplayZoom(target, true);
    }

    /** 按显示倍率切换：优先走逻辑相机变焦比例，其次切独立超广角镜头 */
    private void setDisplayZoom(float target, boolean rebuild) {
        float lo = canWide() ? 0.7f : 1f;
        target = Math.max(lo, Math.min(maxZoom, target));
        if (ratioMode) {
            zoom = target;
            baseZoom = 1f;
        } else {
            boolean needWide = target < 0.99f;
            if (needWide && wideId == null) return;
            float wantBase = needWide ? 0.7f : 1f;
            float wantZoom = Math.max(1f, Math.min(maxZoom, target / wantBase));
            boolean lensChange = needWide != preferWide;
            preferWide = needWide;
            baseZoom = wantBase;
            zoom = wantZoom;
            if (lensChange) {
                closeCamera();
                openCamera();
                return;
            }
        }
        if (rebuild) buildZoomChips();
        applyPreviewThrottled();
    }

    /** 变焦时限制请求频率：太密会顿 */
    private void applyPreviewThrottled() {
        long now = android.os.SystemClock.uptimeMillis();
        if (bg == null) { applyPreview(); return; }
        if (now - lastZoomAt > 70) {
            lastZoomAt = now;
            applyPreview();
        } else {
            if (zoomTask == null) zoomTask = this::applyPreview;
            bg.removeCallbacks(zoomTask);
            bg.postDelayed(zoomTask, 70);
        }
    }

    private TextView pill(String text, int color, int bgColor) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        t.setTextColor(color);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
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
                startBg();
                if (tv.isAvailable()) openCamera();
            } else {
                PmToast.show(this, "没有相机权限，无法拍照");
                setResult(RESULT_CANCELED);
                finish();
            }
        }
    }

    private void startBg() {
        if (thread != null) return;
        thread = new HandlerThread("cam");
        thread.start();
        bg = new Handler(thread.getLooper());
    }

    // ---------- 变焦 ----------

    /** 当前倍率对应的裁剪区域 */
    /** 把矩形按目标比例（传感器坐标系 w/h）居中裁一刀，保证成片和取景是同一块区域 */
    private Rect cropAspectRect(Rect r, float targetWH) {
        int cw = r.width(), ch = r.height();
        float a = (float) cw / (float) ch;
        if (a > targetWH) cw = Math.round(ch * targetWH);
        else if (a < targetWH) ch = Math.round(cw / targetWH);
        cw = Math.max(2, Math.min(cw, r.width()));
        ch = Math.max(2, Math.min(ch, r.height()));
        if (cw == r.width() && ch == r.height()) return r;
        int cx = r.centerX(), cy = r.centerY();
        return new Rect(cx - cw / 2, cy - ch / 2, cx - cw / 2 + cw, cy - ch / 2 + ch);
    }

    private Rect cropFor(float z) {
        if (activeArray == null) return null;
        int cw = (int) (activeArray.width() / z);
        int chh = (int) (activeArray.height() / z);
        int cx = activeArray.centerX(), cy = activeArray.centerY();
        return new Rect(cx - cw / 2, cy - chh / 2, cx + cw / 2, cy + chh / 2);
    }

    // ---------- 相机 ----------
    private void openCamera() {
        if (device != null || !tv.isAvailable()) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        startBg();
        try {
            cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            scanLenses();
            String pick = preferWide && wideId != null ? wideId : mainId;
            if (pick == null) {
                for (String id : cm.getCameraIdList()) { pick = id; break; }
            }
            if (pick == null) { PmToast.show(this, "找不到摄像头"); finish(); return; }
            camId = pick;
            baseZoom = (camId.equals(wideId)) ? 0.7f : 1f;

            CameraCharacteristics ch = cm.getCameraCharacteristics(camId);
            Integer so = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensorOrientation = so == null ? 90 : so;
            activeArray = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            ratioMode = false;
            minZoom = 1f;
            Float mz = ch.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
            maxZoom = mz == null ? 1f : Math.max(1f, mz);
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                try {
                    android.util.Range<Float> zr = ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE);
                    if (zr != null && zr.getUpper() != null && zr.getUpper() > 1.0001f) {
                        ratioMode = true;
                        minZoom = Math.max(0.5f, zr.getLower());
                        maxZoom = zr.getUpper();
                    }
                } catch (Throwable ignored) { }
            }
            zoom = 1f;
            runOnUiThread(this::buildZoomChips);

            StreamConfigurationMap map = ch.get(CameraCharacteristics
                    .SCALER_STREAM_CONFIGURATION_MAP);
            Size[] ps = map.getOutputSizes(SurfaceTexture.class);
            Size[] js = map.getOutputSizes(ImageFormat.JPEG);

            picSize = choosePic(js);
            previewSize = choosePreview(ps, picSize);
            // 只读诊断：展示上一次/本次相机实际回报的裁剪区域，不改变任何成像参数
            android.content.SharedPreferences sp =
                    getSharedPreferences("camera_diag", MODE_PRIVATE);
            String pv = sp.getString("preview", "等待相机回报");
            String st = sp.getString("still", "暂无：拍一张后重开相机查看");
            String array = activeArray == null ? "null"
                    : activeArray.width() + "x" + activeArray.height();
            String diag = "预览流 " + previewSize.getWidth() + "x" + previewSize.getHeight()
                    + " · 照片 " + picSize.getWidth() + "x" + picSize.getHeight()
                    + "\n阵列 " + array
                    + " · 帧 " + (rootF == null ? 0 : rootF.getWidth())
                    + "x" + (rootF == null ? 0 : rootF.getHeight())
                    + "\n预览实际 " + pv
                    + "\n拍照实际 " + st
                    + "\n变焦模式 " + (ratioMode ? "ZOOM_RATIO" : "CROP_REGION");
            PmToast.showCenter(this, "相机诊断（点按可关闭）", diag, 12000);
            {
                int pw = picSize.getWidth(), ph = picSize.getHeight();
                boolean vPort = rootF == null || rootF.getHeight() >= rootF.getWidth();
                float a = (float) Math.min(pw, ph) / (float) Math.max(pw, ph);
                picAspectP = vPort ? a : 1f / a;
            }

            tv.getSurfaceTexture().setDefaultBufferSize(previewSize.getWidth(),
                    previewSize.getHeight());
            reader = ImageReader.newInstance(picSize.getWidth(), picSize.getHeight(),
                    ImageFormat.JPEG, 2);
            reader.setOnImageAvailableListener(this::onJpeg, bg);

            cm.openCamera(camId, new CameraDevice.StateCallback() {
                public void onOpened(CameraDevice d) {
                    device = d;
                    createSession();
                }
                public void onDisconnected(CameraDevice d) { d.close(); device = null; }
                public void onError(CameraDevice d, int e) {
                    d.close(); device = null;
                    runOnUiThread(() -> PmToast.show(CameraActivity.this, "相机打开失败：" + e));
                }
            }, bg);
        } catch (Exception e) {
            PmToast.show(this, "相机不可用：" + e.getMessage());
        }
    }

    /** 找主摄与超广角：主摄取能输出最大照片的一颗，超广角取视角最广的一颗 */
    private void scanLenses() {
        mainId = null; wideId = null;
        String firstBack = null;
        float maxFov = 0f;
        long mainArea = -1;
        String[] ids;
        try { ids = cm.getCameraIdList(); } catch (Exception e) { return; }
        for (String id : ids) {
            try {
                CameraCharacteristics c = cm.getCameraCharacteristics(id);
                Integer fc = c.get(CameraCharacteristics.LENS_FACING);
                if (fc == null || fc != facing) continue;
                if (firstBack == null) firstBack = id;
                float fov = horizontalFov(c);
                if (fov > maxFov) { maxFov = fov; wideId = id; }
                long area = maxJpegArea(c);
                if (area > mainArea) { mainArea = area; mainId = id; }
            } catch (Exception ignored) { }
        }
        if (mainId == null) mainId = firstBack;
        if (wideId != null && wideId.equals(mainId)) wideId = null;
        if (mainId != null && wideId != null) {
            float mainFov = 0f;
            try { mainFov = horizontalFov(cm.getCameraCharacteristics(mainId)); } catch (Exception ignored) { }
            if (mainFov <= 0f || maxFov < mainFov * 1.12f) wideId = null;
        }
        if (wideId == null) { preferWide = false; baseZoom = 1f; }
    }

    /** 该摄像头 JPEG 输出的最大像素数，用来判定“主摄” */
    private long maxJpegArea(CameraCharacteristics c) {
        try {
            StreamConfigurationMap map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) return 0;
            long a = 0;
            for (Size s : map.getOutputSizes(ImageFormat.JPEG)) {
                a = Math.max(a, (long) s.getWidth() * s.getHeight());
            }
            return a;
        } catch (Exception e) {
            return 0;
        }
    }

    private float horizontalFov(CameraCharacteristics c) {
        try {
            android.util.SizeF sz = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
            float[] fs = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            if (sz == null || fs == null || fs.length == 0) return 0f;
            float f = fs[0];
            if (f <= 0) return 0f;
            return (float) Math.toDegrees(2 * Math.atan(sz.getWidth() / (2.0 * f)));
        } catch (Exception e) {
            return 0f;
        }
    }

    /** 预览尺寸：取“和照片同一长宽比”的一档 —— 只有这样取景里才是照片的完整画面，上下不丢 */
    /**
     * 预览尺寸：优先「比例最接近成片、且不超过 1920」的那个，面积作为次要条件。
     * 之前比例对不上时会退到「最大面积」，结果挑了 3072×3072 的方形缓冲，
     * 方形被裁成竖屏取景，等于白白放大一倍——这就是取景比成片“放大”的根因。
     */
    private Size choosePreview(Size[] ps, Size pic) {
        int vw = Math.max(1, rootF == null ? tv.getWidth() : rootF.getWidth());
        int vh = Math.max(1, rootF == null ? tv.getHeight() : rootF.getHeight());
        boolean wantPortrait = vh >= vw;
        double picAspect = (double) Math.min(pic.getWidth(), pic.getHeight())
                / (double) Math.max(pic.getWidth(), pic.getHeight());
        double target = wantPortrait ? picAspect : 1.0 / picAspect;

        Size best = null;
        double bestScore = Double.MAX_VALUE;
        Size fallback = null;
        long fallbackArea = -1;
        for (Size s : ps) {
            boolean sPortrait = s.getHeight() >= s.getWidth();
            if (sPortrait != wantPortrait) continue;
            int mx = Math.max(s.getWidth(), s.getHeight());
            int mn = Math.min(s.getWidth(), s.getHeight());
            if (mx > 1920 || mn < 720) continue;
            long area = (long) s.getWidth() * s.getHeight();
            if (area > fallbackArea) { fallbackArea = area; fallback = s; }
            double a = (double) s.getWidth() / (double) s.getHeight();
            // 比例差为主，面积大为辅（都取对数，量纲一致）
            double score = Math.abs(Math.log(a / target)) * 8.0 - Math.log(mx) * 0.05;
            if (score < bestScore) { bestScore = score; best = s; }
        }
        if (best != null) return best;
        if (fallback != null) return fallback;
        // 实在没有可用的小尺寸，再退到不设上限里最接近比例的
        Size any = ps[0];
        double anyScore = Double.MAX_VALUE;
        for (Size s : ps) {
            boolean sPortrait = s.getHeight() >= s.getWidth();
            if (sPortrait != wantPortrait) continue;
            double a = (double) s.getWidth() / (double) s.getHeight();
            double score = Math.abs(Math.log(a / target));
            if (score < anyScore) { anyScore = score; any = s; }
        }
        return any;
    }

    private Size choosePic(Size[] sizes) {
        Size best = sizes[0];
        long bestArea = 0;
        for (Size s : sizes) {
            long a = (long) s.getWidth() * s.getHeight();
            if (a > bestArea && a <= 4000L * 3000L) { bestArea = a; best = s; }
        }
        return best;
    }

    private void createSession() {
        try {
            SurfaceTexture st = tv.getSurfaceTexture();
            if (st == null) return;
            st.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
            if (previewSurface != null) { try { previewSurface.release(); } catch (Exception ignored) { } }
            previewSurface = new Surface(st);
            Surface preview = previewSurface;
            List<Surface> outs = new ArrayList<>();
            outs.add(preview);
            outs.add(reader.getSurface());

            device.createCaptureSession(outs, new CameraCaptureSession.StateCallback() {
                public void onConfigured(CameraCaptureSession s) {
                    session = s;
                    applyPreview();
                }
                public void onConfigureFailed(CameraCaptureSession s) {
                    runOnUiThread(() -> PmToast.show(CameraActivity.this, "预览初始化失败"));
                }
            }, bg);
        } catch (Exception e) {
            PmToast.show(this, "预览初始化失败：" + e.getMessage());
        }
    }

    private void applyPreview() {
        if (device == null) return;
        try {
            if (session == null) { createSession(); return; }
            CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            b.set(CaptureRequest.FLASH_MODE, CameraCharacteristics.FLASH_MODE_OFF);
            if (previewSurface == null) previewSurface = new Surface(tv.getSurfaceTexture());
            b.addTarget(previewSurface);
            if (ratioMode) {
                b.set(CaptureRequest.CONTROL_ZOOM_RATIO, Math.max(minZoom, Math.min(maxZoom, zoom)));
            } else {
                Rect crop = cropFor(zoom);
                if (crop != null) b.set(CaptureRequest.SCALER_CROP_REGION, crop);
            }
            session.setRepeatingRequest(b.build(), new CameraCaptureSession.CaptureCallback() {
                @Override
                public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest req,
                                               android.hardware.camera2.TotalCaptureResult result) {
                    recordCaptureDiag("preview", result);
                }
            }, bg);
            applyTransform();
        } catch (Exception ignored) { }
    }

    /** 拍摄方向：传感器基准角 − 手机当前旋转角 */
    private int jpegRotation() {
        return ((sensorOrientation - deviceDeg) + 360) % 360;
    }

    /**
     * 不用 setTransform 绕来绕去：把 TextureView 本身按「与预览缓冲同比例、铺满窗口」的尺寸居中摆放，
     * 默认绘制就是把 buffer 等比铺进这块区域，因此不拉伸、不留黑边，方向由 buffer 方向保证。
     */
    /**
     * 预览旋转角：取景框位置尺寸不动，只让画面内容跟着手机的重力方向转。
     * 竖持时就是 0°（这颗传感器的缓冲本来就是正的，不需要补角度），
     * 横持时补 ±90°，再叠加用户手动微调。
     */
    private int effectiveRot() {
        int g = deviceDeg == 180 ? 0 : deviceDeg;   // 倒着拿保持不颠倒
        int r = facing == CameraCharacteristics.LENS_FACING_FRONT ? (360 - g) % 360 : g;
        return (r + rotDeg) % 360;
    }

    private void applyTransform() {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            runOnUiThread(this::applyTransform);
            return;
        }
        if (tv == null || previewSize == null || rootF == null) return;
        int vw = rootF.getWidth(), vh = rootF.getHeight();
        if (vw == 0 || vh == 0) return;

        float bw = previewSize.getWidth(), bh = previewSize.getHeight();
        int rot = effectiveRot();
        int topH = topBar == null ? 0 : topBar.getHeight();

        // 取景框定死 1:1.851：高 = 宽 ÷ 0.5402，贴屏幕底对齐（底部越过快门按钮），
        // 宽度放不下时等比缩小，绝不拉伸
        int marginB = dp(4);
        int maxH = vh - topH - marginB;
        int tvW = vw;
        int tvH = Math.round(vw / FRAME_ASPECT);
        if (tvH > maxH) {
            tvH = maxH;
            tvW = Math.round(tvH * FRAME_ASPECT);
        }
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(tvW, tvH);
        flp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        flp.bottomMargin = marginB;
        flp.topMargin = topH;
        tv.setLayoutParams(flp);
        if (frame != null) {
            FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(tvW, tvH);
            blp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            blp.bottomMargin = marginB;
            blp.topMargin = topH;
            frame.setLayoutParams(blp);
        }

        // TextureView 默认把缓冲非等比拉伸铺满自身，所以矩阵要三步走：
        // ① 先抵消默认拉伸（让画面回到缓冲的真实比例）② 旋转 ③ 统一倍率等比铺满
        // 每一步都绕视图中心，顺序错了就会像上一版那样被拉成一条横带
        boolean swap = (rot % 180) != 0;
        float k = swap
                ? Math.max(tvW / bh, tvH / bw)
                : Math.max(tvW / bw, tvH / bh);
        float cx = tvW / 2f, cy = tvH / 2f;
        Matrix m = new Matrix();
        m.setScale(bw / tvW, bh / tvH, cx, cy);
        if (rot != 0) m.postRotate(rot, cx, cy);
        m.postScale(k, k, cx, cy);
        if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
            m.postScale(-1f, 1f, cx, cy);
        }
        tv.setTransform(m);
    }

    private void shoot() {
        if (taking || device == null || session == null) return;
        taking = true;
        try {
            outFile = new File(getExternalFilesDir(android.os.Environment.DIRECTORY_PICTURES),
                    "cap_" + System.currentTimeMillis() + ".jpg");
            File dir = outFile.getParentFile();
            if (dir != null && !dir.exists()) dir.mkdirs();

            CaptureRequest.Builder b = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            b.addTarget(reader.getSurface());
            b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            b.set(CaptureRequest.FLASH_MODE, flashOn
                    ? CameraCharacteristics.FLASH_MODE_SINGLE
                    : CameraCharacteristics.FLASH_MODE_OFF);
            // 成片比例直接取定死的取景框常量，不再读布局瞬间的宽高（那会飘出 1:2 vs 1:1.85）
            shotAspect = FRAME_ASPECT;
            if (ratioMode) {
                b.set(CaptureRequest.CONTROL_ZOOM_RATIO, Math.max(minZoom, Math.min(maxZoom, zoom)));
            } else {
                Rect crop = cropFor(zoom);
                if (crop != null && shotAspect > 0.05f) {
                    Rect c = cropAspectRect(crop, 1f / shotAspect);
                    if (c != null) crop = c;
                }
                if (crop != null) b.set(CaptureRequest.SCALER_CROP_REGION, crop);
            }
            b.set(CaptureRequest.JPEG_ORIENTATION, jpegRotation());
            session.capture(b.build(), new CameraCaptureSession.CaptureCallback() {
                @Override
                public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest req,
                                               android.hardware.camera2.TotalCaptureResult result) {
                    recordCaptureDiag("still", result);
                }
            }, bg);
            bg.postDelayed(() -> {
                if (taking) {
                    taking = false;
                    runOnUiThread(() -> PmToast.show(CameraActivity.this, "拍照超时，请重试"));
                }
            }, 3500);
        } catch (Exception e) {
            taking = false;
            PmToast.show(this, "拍照失败：" + e.getMessage());
        }
    }

    private void onJpeg(ImageReader r) {
        Image img = null;
        try {
            img = r.acquireNextImage();
            ByteBuffer buf = img.getPlanes()[0].getBuffer();
            byte[] data = new byte[buf.remaining()];
            buf.get(data);
            FileOutputStream out = new FileOutputStream(outFile);
            out.write(data);
            out.close();
        } catch (Exception ignored) {
        } finally {
            if (img != null) img.close();
        }
        final int rot = effectiveRot();
        final float aspect = shotAspect;
        // 一律按取景窗口的比例裁一次（顺便按 EXIF 转正），保证和取景完全一致
        if (outFile != null && outFile.exists() && outFile.length() > 0) {
            rotateFile(outFile, rot, aspect);
        }
        final boolean ok = outFile != null && outFile.exists() && outFile.length() > 0;
        runOnUiThread(() -> {
            taking = false;
            if (!ok) { PmToast.show(CameraActivity.this, "拍照没有生成图片，请重试"); return; }
            Intent i = new Intent();
            i.putExtra("path", outFile.getAbsolutePath());
            setResult(RESULT_OK, i);
            finish();
        });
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

    /** 先按 EXIF（没有就用预览角度）把像素转正，再按取景窗口比例居中裁一刀，最后清掉 EXIF */
    private void rotateFile(File f, int fallbackDeg, float aspect) {
        try {
            int deg = exifDeg(f);
            if (deg == 0) deg = fallbackDeg;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getAbsolutePath(), o);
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
            out.compress(Bitmap.CompressFormat.JPEG, 93, fo);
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

    private void closeCamera() {
        try { if (session != null) session.close(); } catch (Exception ignored) { }
        session = null;
        try { if (device != null) device.close(); } catch (Exception ignored) { }
        device = null;
        try { if (reader != null) reader.close(); } catch (Exception ignored) { }
        reader = null;
        try { if (previewSurface != null) previewSurface.release(); } catch (Exception ignored) { }
        previewSurface = null;
    }

    /** 手机转向：窗口跟着转，预览与胶囊一起重新布局 */
    @Override
    public void onConfigurationChanged(android.content.res.Configuration cfg) {
        super.onConfigurationChanged(cfg);
        if (tv != null) {
            tv.postDelayed(() -> {
                if (device == null) return;
                closeCamera();
                openCamera();
                buildZoomChips();
            }, 120);
        }
    }

    @Override
    protected void onPause() {
        if (orient != null) orient.disable();
        closeCamera();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (orient != null) orient.enable();
        if (tv.isAvailable() && device == null) openCamera();
    }

    @Override
    protected void onDestroy() {
        if (orient != null) orient.disable();
        closeCamera();
        if (thread != null) thread.quitSafely();
        thread = null;
        super.onDestroy();
    }
}
