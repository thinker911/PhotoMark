package com.thinker.photomark;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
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

/**
 * 内置相机（Camera2）：自己取景、自己快门、自己存文件，
 * 不再把拍照交给系统相机，避免各家 ROM 对 EXTRA_OUTPUT 的兼容坑。
 */
public class CameraActivity extends Activity {

    private TextureView tv;
    private TextView flashBtn;
    private FrameLayout root;

    private CameraManager cm;
    private CameraDevice device;
    private CameraCaptureSession session;
    private ImageReader reader;
    private String camId;
    private int facing = CameraCharacteristics.LENS_FACING_BACK;
    private int sensorOrientation = 90;
    private Size previewSize, picSize;

    private HandlerThread thread;
    private Handler bg;
    private boolean taking;
    private File outFile;

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = new FrameLayout(this);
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

        flashBtn = pill("闪光灯 自动", 0xFFF2F6F9, 0x66000000);
        flashBtn.setOnClickListener(v -> {
            flashAuto = !flashAuto;
            flashBtn.setText(flashAuto ? "闪光灯 自动" : "闪光灯 关");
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

        // 底部快门
        FrameLayout shutterWrap = new FrameLayout(this);
        FrameLayout.LayoutParams shlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(120));
        shlp.gravity = Gravity.BOTTOM;
        root.addView(shutterWrap, shlp);

        View shutter = new View(this);
        android.graphics.drawable.GradientDrawable sg = new android.graphics.drawable.GradientDrawable();
        sg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        sg.setColor(0xFFF2F6F9);
        sg.setStroke(dp(4), 0x88FFFFFF);
        shutter.setBackground(sg);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(dp(74), dp(74));
        slp.gravity = Gravity.CENTER;
        shutterWrap.addView(shutter, slp);
        shutter.setOnClickListener(v -> shoot());

        setContentView(root);

        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 9);
        } else {
            startBg();
        }

        tv.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { openCamera(); }
            public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { }
            public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { return true; }
            public void onSurfaceTextureUpdated(SurfaceTexture s) { }
        });
    }

    private boolean flashAuto = true;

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

    // ---------- 相机 ----------
    private void openCamera() {
        if (device != null || !tv.isAvailable()) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        startBg();
        try {
            cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            String pick = null;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics c = cm.getCameraCharacteristics(id);
                Integer f = c.get(CameraCharacteristics.LENS_FACING);
                if (f != null && f == facing) { pick = id; break; }
            }
            if (pick == null) {
                for (String id : cm.getCameraIdList()) { pick = id; break; }
            }
            if (pick == null) { PmToast.show(this, "找不到摄像头"); finish(); return; }
            camId = pick;

            CameraCharacteristics ch = cm.getCameraCharacteristics(camId);
            Integer so = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensorOrientation = so == null ? 90 : so;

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
            b.set(CaptureRequest.FLASH_MODE, flashAuto
                    ? CameraCharacteristics.FLASH_MODE_SINGLE : CameraCharacteristics.FLASH_MODE_OFF);
            session.setRepeatingRequest(b.build(), null, bg);
            applyTransform();
        } catch (Exception ignored) { }
    }

    /** 预览居中裁切铺满，并按传感器方向旋转到正向 */
    private void applyTransform() {
        if (tv == null || previewSize == null) return;
        int vw = tv.getWidth(), vh = tv.getHeight();
        if (vw == 0 || vh == 0) return;
        Matrix m = new Matrix();
        RectF view = new RectF(0, 0, vw, vh);
        RectF buffer = new RectF(0, 0, previewSize.getHeight(), previewSize.getWidth());
        buffer.offsetTo(view.centerX() - buffer.width() / 2f,
                view.centerY() - buffer.height() / 2f);
        m.setRectToRect(view, buffer, Matrix.ScaleToFit.FILL);
        float scale = Math.max(view.height() / buffer.height(), view.width() / buffer.width());
        m.postScale(scale, scale, view.centerX(), view.centerY());
        int rot = 90;
        if (sensorOrientation == 270) rot = 270;
        m.postRotate(rot, view.centerX(), view.centerY());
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
            b.set(CaptureRequest.FLASH_MODE, flashAuto
                    ? CameraCharacteristics.FLASH_MODE_SINGLE : CameraCharacteristics.FLASH_MODE_OFF);
            int rot = (sensorOrientation - 0 + 360) % 360;
            b.set(CaptureRequest.JPEG_ORIENTATION, rot);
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
        closeCamera();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (tv.isAvailable() && device == null) openCamera();
    }

    @Override
    protected void onDestroy() {
        closeCamera();
        if (thread != null) thread.quitSafely();
        thread = null;
        super.onDestroy();
    }
}
