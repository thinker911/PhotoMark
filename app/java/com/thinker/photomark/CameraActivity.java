package com.thinker.photomark;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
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
    private TextView flashBtn;
    private LinearLayout zoomRow;
    private final float[] zoomPresets = {0.7f, 1f, 2f, 3f, 5f};
    private String mainId, wideId;      // 主摄 / 超广角
    private boolean preferWide = false; // 当前是否用超广角
    private float baseZoom = 1f;        // 该镜头的基准倍率（超广角记为 0.7）

    private CameraManager cm;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader;
    private String camId;
    private int facing = CameraCharacteristics.LENS_FACING_BACK;
    private int sensorOrientation = 90;
    private Rect activeArray;
    private float maxZoom = 1f;
    private float zoom = 1f;
    private Size previewSize, picSize;

    private HandlerThread thread;
    private Handler bg;
    private boolean taking;
    private File outFile;

    private boolean flashOn = false;   // 闪光灯默认关闭
    private int deviceDeg = 0;         // 手机相对自然竖屏的顺时针角度
    private OrientationEventListener orient;
    private ScaleGestureDetector pinch;

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);

        tv = new TextureView(this);
        root.addView(tv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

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

        // 底部：变焦 − 倍率 + / 快门
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setGravity(Gravity.CENTER_HORIZONTAL);
        bottom.setPadding(dp(10), dp(10), dp(10), dp(26));

        LinearLayout rowz = new LinearLayout(this);
        rowz.setOrientation(LinearLayout.HORIZONTAL);
        rowz.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable zbg =
                new android.graphics.drawable.GradientDrawable();
        zbg.setColor(0x99000000);
        zbg.setCornerRadius(dp(18));
        rowz.setBackground(zbg);
        rowz.setPadding(dp(6), dp(5), dp(6), dp(5));
        bottom.addView(rowz);
        zoomRow = rowz;
        buildZoomChips();

        View shutter = new View(this);
        android.graphics.drawable.GradientDrawable sg = new android.graphics.drawable.GradientDrawable();
        sg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        sg.setColor(0xFFF2F6F9);
        sg.setStroke(dp(4), 0x88FFFFFF);
        shutter.setBackground(sg);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(74), dp(74));
        slp.topMargin = dp(18);
        slp.gravity = Gravity.CENTER_HORIZONTAL;
        bottom.addView(shutter, slp);
        shutter.setOnClickListener(v -> shoot());

        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = Gravity.BOTTOM;
        root.addView(bottom, blp);

        setContentView(root);

        pinch = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            public boolean onScale(ScaleGestureDetector d) {
                setDisplayZoom(displayZoom() * d.getScaleFactor());
                return true;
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

    /** 倍率胶囊：当前档高亮；0.7 仅在检测到超广角时显示 */
    private void buildZoomChips() {
        if (zoomRow == null) return;
        zoomRow.removeAllViews();
        float shown = displayZoom();
        for (float f : zoomPresets) {
            if (f < 1f && wideId == null) continue;   // 没有超广角就不给 0.7
            if (f > maxZoom + 0.01f) continue;
            TextView t = new TextView(this);
            boolean on = Math.abs(f - shown) < 0.06f;
            t.setText(f == Math.round(f) ? ((int) f) + "x" : f + "x");
            t.setTextSize(12);
            t.setTextColor(on ? 0xFF38C6F4 : 0xFFF2F6F9);
            t.setPadding(dp(9), dp(4), dp(9), dp(4));
            final float z = f;
            t.setOnClickListener(v -> setDisplayZoom(z));
            zoomRow.addView(t);
        }
    }

    /** 当前实际显示倍率 */
    private float displayZoom() {
        return baseZoom * zoom;
    }

    /** 按显示倍率切换：<1 需要超广角，其余用主摄 */
    private void setDisplayZoom(float target) {
        boolean needWide = target < 1f - 0.01f;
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
        } else {
            buildZoomChips();
            applyPreview();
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
            Float mz = ch.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
            maxZoom = mz == null ? 1f : Math.max(1f, mz);
            zoom = 1f;
            runOnUiThread(this::buildZoomChips);

            StreamConfigurationMap map = ch.get(CameraCharacteristics
                    .SCALER_STREAM_CONFIGURATION_MAP);
            Size[] ps = map.getOutputSizes(SurfaceTexture.class);
            Size[] js = map.getOutputSizes(ImageFormat.JPEG);

            previewSize = chooseSize(ps, 1920, 1080);
            picSize = choosePic(js);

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

    /** 找主摄与超广角：按水平视角挑最广的一颗作为超广角 */
    private void scanLenses() {
        mainId = null; wideId = null;
        String firstBack = null;
        float maxFov = 0f;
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
                if (id.equals(firstBack)) mainId = id;
            } catch (Exception ignored) { }
        }
        if (mainId == null) mainId = firstBack;
        // 只有视角明显更广才算超广角，否则按没有处理
        if (mainId != null && wideId != null && wideId.equals(mainId)) wideId = null;
        if (mainId != null && wideId != null) {
            float mainFov = 0f;
            try { mainFov = horizontalFov(cm.getCameraCharacteristics(mainId)); } catch (Exception ignored) { }
            if (maxFov < mainFov * 1.12f) wideId = null;
        }
        if (wideId == null) { preferWide = false; baseZoom = 1f; }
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

    private Size chooseSize(Size[] sizes, int maxW, int maxH) {
        Size best = sizes[0];
        long bestArea = Long.MAX_VALUE;
        for (Size s : sizes) {
            if (s.getWidth() <= maxW && s.getHeight() <= maxH) {
                long a = (long) s.getWidth() * s.getHeight();
                if (a < bestArea) { bestArea = a; best = s; }
            }
        }
        return best;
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
            Surface preview = new Surface(st);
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
            b.addTarget(new Surface(tv.getSurfaceTexture()));
            b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO);
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            b.set(CaptureRequest.FLASH_MODE, flashOn
                    ? CameraCharacteristics.FLASH_MODE_SINGLE
                    : CameraCharacteristics.FLASH_MODE_OFF);
            Rect crop = cropFor(zoom);
            if (crop != null) b.set(CaptureRequest.SCALER_CROP_REGION, crop);
            session.setRepeatingRequest(b.build(), null, bg);
            applyTransform();
        } catch (Exception ignored) { }
    }

    /** 拍摄方向：传感器基准角 − 手机当前旋转角 */
    private int jpegRotation() {
        return ((sensorOrientation - deviceDeg) + 360) % 360;
    }

    /** 预览按拍摄方向旋转并居中裁切铺满（与系统相机一致的铺满方式） */
    private void applyTransform() {
        if (tv == null || previewSize == null) return;
        int vw = tv.getWidth(), vh = tv.getHeight();
        if (vw == 0 || vh == 0) return;
        int rot = jpegRotation();
        Matrix m = new Matrix();
        RectF viewRect = new RectF(0, 0, vw, vh);
        RectF bufferRect = new RectF(0, 0, previewSize.getHeight(), previewSize.getWidth());
        bufferRect.offsetTo(vw / 2f - bufferRect.width() / 2f,
                vh / 2f - bufferRect.height() / 2f);
        m.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL);
        float scale = Math.max(vh / bufferRect.height(), vw / bufferRect.width());
        m.postScale(scale, scale, vw / 2f, vh / 2f);
        m.postRotate(rot == 0 ? 0 : (rot == 90 ? 90 : (rot == 180 ? 180 : 270)),
                vw / 2f, vh / 2f);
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
            Rect crop = cropFor(zoom);
            if (crop != null) b.set(CaptureRequest.SCALER_CROP_REGION, crop);
            b.set(CaptureRequest.JPEG_ORIENTATION, jpegRotation());
            session.capture(b.build(), new CameraCaptureSession.CaptureCallback() { }, bg);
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

    private void closeCamera() {
        try { if (session != null) session.close(); } catch (Exception ignored) { }
        session = null;
        try { if (device != null) device.close(); } catch (Exception ignored) { }
        device = null;
        try { if (reader != null) reader.close(); } catch (Exception ignored) { }
        reader = null;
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
