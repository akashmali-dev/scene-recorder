package com.akash.scenerecorder;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.media.MediaMuxer;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.provider.MediaStore;
import android.util.Range;
import android.util.Size;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;

public class MainActivity extends Activity {
    private static final int REQ_PERM = 42;

    // UI
    private EditText scriptInput, titleInput;
    private LinearLayout inputBox, chipRow;
    private TextView sceneNoView, scriptLineView, statusView, pillView;
    private Button recBtn, flipBtn, resBtn, fpsBtn;
    private TextureView textureView;
    private int stageW, stageH;
    private ScrollView scrollView;
    private LinearLayout rootLayout;
    private FrameLayout stage;
    private final ArrayList<View> chromeViews = new ArrayList<>();
    private boolean fullScreen = false;
    private boolean inputVisibleBeforeFs = true;
    private FullscreenIcon fsIcon;
    private TextView zoomLabel;
    private Rect sensorArray;
    private float maxZoom = 4.0f;
    private float zoom = 1.0f;
    private List<Surface> currentTargets;
    private int currentTemplate = CameraDevice.TEMPLATE_PREVIEW;

    // Scenes
    private final ArrayList<String> sceneTexts = new ArrayList<>();
    private final ArrayList<File> sceneFiles = new ArrayList<>();
    private int cur = 0;
    private Uri lastFinalUri = null;

    // Camera
    private HandlerThread bgThread;
    private Handler bgHandler;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private String cameraId;
    private Size videoSize, previewSize;
    private int sensorOrientation = 90;
    private boolean frontCamera = true;
    private Range<Integer> fpsRange;
    private int desiredRes = 1080;   // long side target: 1920 or 1280
    private int desiredFps = 30;
    private boolean cameraOpening = false;

    private boolean starting, joining, resumed;
    private int camGen, recScene;
    private android.widget.ProgressBar progress;
    private boolean busy() { return recording || starting || joining; }
    private File takeFile() { return new File(sceneDir(), "take.tmp.mp4"); }
    private File sceneFile(int i) { return new File(sceneDir(), "scene-" + (i + 1) + ".mp4"); }
    private void confirm(String msg, String ok, Runnable r) {
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setMessage(msg).setPositiveButton(ok, (d, w) -> r.run()).setNegativeButton("Cancel", null).show();
    }
    private android.graphics.drawable.Drawable ripple(android.graphics.drawable.Drawable d) {
        return new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x44FFFFFF), d, null);
    }

    // Recording
    private MediaRecorder recorder;
    private boolean recording = false;
    private long recStartMs = 0;
    private final Handler ui = new Handler();
    private final Runnable timerTick = new Runnable() {
        @Override public void run() {
            if (recording) {
                long sec = (System.currentTimeMillis() - recStartMs) / 1000;
                pillView.setText(String.format(Locale.US, "\u25CF REC  %d:%02d", sec / 60, sec % 60));
                float pulse = ((System.currentTimeMillis() / 350) % 2 == 0) ? 1.05f : 1.0f;
                recBtn.setScaleX(pulse); recBtn.setScaleY(pulse);
                ui.postDelayed(this, 200);
            }
        }
    };

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView tv(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }
    private Button btn(String s) {
        Button b = new Button(this);
        b.setText(s); b.setAllCaps(false); b.setTextSize(14);
        return b;
    }
    // ---------- premium design system ----------
    static final int BG = Color.parseColor("#0B0F17");
    static final int CARD = Color.parseColor("#151C2B");
    static final int CARD2 = Color.parseColor("#1C2639");
    static final int TEAL = Color.parseColor("#2DD4BF");
    static final int CORAL = Color.parseColor("#FF4757");
    static final int AMBER = Color.parseColor("#FFB020");
    static final int TEXT = Color.parseColor("#F5F7FA");
    static final int MUTED = Color.parseColor("#9AA7BD");
    static final int STROKE = Color.parseColor("#2A3650");

    private android.graphics.drawable.GradientDrawable round(int color, float radiusDp) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp((int) radiusDp));
        return g;
    }
    private android.graphics.drawable.GradientDrawable roundStroke(int color, float radiusDp, int strokeColor, int strokeDp) {
        android.graphics.drawable.GradientDrawable g = round(color, radiusDp);
        g.setStroke(dp(strokeDp), strokeColor);
        return g;
    }
    private Button pillBtn(String label, int bg, int fg) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(fg);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setBackground(ripple(round(bg, 24)));
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        b.setStateListAnimator(null);
        b.setElevation(dp(3));
        return b;
    }
    private FrameLayout circleIconBtn(View icon, int sizeDp, boolean accent) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(roundStroke(Color.argb(170, 10, 15, 25), sizeDp / 2f,
                accent ? TEAL : Color.argb(90, 255, 255, 255), accent ? 2 : 1));
        f.setElevation(dp(8));
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(sizeDp - 20), dp(sizeDp - 20), Gravity.CENTER);
        f.addView(icon, ilp);
        return f;
    }

    /** Clear-band guide: teal corner brackets + band lines, no black shade layers. */
    static class GuideView extends View {
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint corner = new Paint(Paint.ANTI_ALIAS_FLAG);
        GuideView(Context c) {
            super(c);
            line.setColor(Color.argb(160, 45, 212, 191));
            line.setStrokeWidth(3f);
            corner.setColor(Color.argb(230, 45, 212, 191));
            corner.setStrokeWidth(7f);
            corner.setStrokeCap(Paint.Cap.ROUND);
        }
        @Override protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            float top = h * 0.24f, bottom = h * 0.76f;
            float left = w * 0.08f, right = w * 0.92f;
            canvas.drawLine(left, top, right, top, line);
            canvas.drawLine(left, bottom, right, bottom, line);
            float len = Math.min(w, h) * 0.07f;
            // four corners of the clear band
            canvas.drawLine(left, top, left + len, top, corner);
            canvas.drawLine(left, top, left, top + len, corner);
            canvas.drawLine(right, top, right - len, top, corner);
            canvas.drawLine(right, top, right, top + len, corner);
            canvas.drawLine(left, bottom, left + len, bottom, corner);
            canvas.drawLine(left, bottom, left, bottom - len, corner);
            canvas.drawLine(right, bottom, right - len, bottom, corner);
            canvas.drawLine(right, bottom, right, bottom - len, corner);
        }
    }

    /** Expand / shrink full-screen icon, drawn (no font glyph dependency). */
    static class FullscreenIcon extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean exit = false;
        FullscreenIcon(Context c) {
            super(c);
            p.setColor(Color.WHITE);
            p.setStrokeWidth(6f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStyle(Paint.Style.STROKE);
        }
        void setExit(boolean e) { exit = e; invalidate(); }
        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float m = w * 0.08f;          // outer margin
            float len = w * 0.34f;        // bracket arm length
            float in = w * 0.30f;         // inner offset for exit mode
            if (!exit) {
                // expand: brackets at outer corners
                canvas.drawLine(m, m + len, m, m, p);
                canvas.drawLine(m, m, m + len, m, p);
                canvas.drawLine(w - m - len, m, w - m, m, p);
                canvas.drawLine(w - m, m, w - m, m + len, p);
                canvas.drawLine(m, h - m - len, m, h - m, p);
                canvas.drawLine(m, h - m, m + len, h - m, p);
                canvas.drawLine(w - m - len, h - m, w - m, h - m, p);
                canvas.drawLine(w - m, h - m - len, w - m, h - m, p);
            } else {
                // shrink: brackets pointing inward
                canvas.drawLine(m, in, in, in, p);
                canvas.drawLine(in, m, in, in, p);
                canvas.drawLine(w - in, m, w - in, in, p);
                canvas.drawLine(w - in, in, w - m, in, p);
                canvas.drawLine(m, h - in, in, h - in, p);
                canvas.drawLine(in, h - in, in, h - m, p);
                canvas.drawLine(w - in, h - m, w - in, h - in, p);
                canvas.drawLine(w - in, h - in, w - m, h - in, p);
            }
        }
    }

    /** Flip-camera icon: two circular arrows, drawn. */
    static class FlipIcon extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        FlipIcon(Context c) {
            super(c);
            p.setColor(Color.WHITE);
            p.setStrokeWidth(5.5f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStyle(Paint.Style.STROKE);
        }
        @Override protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            android.graphics.RectF oval = new android.graphics.RectF(w * 0.14f, h * 0.14f, w * 0.86f, h * 0.86f);
            canvas.drawArc(oval, -60, 220, false, p);
            canvas.drawArc(oval, 120, 220, false, p);
            float cx = w / 2f, cy = h / 2f, r = w * 0.36f;
            // arrowheads
            double a1 = Math.toRadians(160);
            float x1 = cx + (float) (r * Math.cos(a1)), y1 = cy + (float) (r * Math.sin(a1));
            canvas.drawLine(x1, y1, x1 - w * 0.16f, y1 - h * 0.02f, p);
            canvas.drawLine(x1, y1, x1 - w * 0.02f, y1 + h * 0.16f, p);
            double a2 = Math.toRadians(-20);
            float x2 = cx + (float) (r * Math.cos(a2)), y2 = cy + (float) (r * Math.sin(a2));
            canvas.drawLine(x2, y2, x2 + w * 0.16f, y2 + h * 0.02f, p);
            canvas.drawLine(x2, y2, x2 + w * 0.02f, y2 - h * 0.16f, p);
        }
    }

    private void status(String s) { runOnUiThread(() -> statusView.setText(s)); }
    private void toast(String s) { runOnUiThread(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show()); }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        stageW = screenW - dp(24);
        stageH = Math.min(stageW * 16 / 9, (int) (screenH * 0.72));
        stageW = stageH * 9 / 16;

        scrollView = new ScrollView(this);
        scrollView.setBackgroundColor(BG);
        scrollView.setFillViewport(true);
        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setPadding(dp(12), dp(14), dp(12), dp(36));
        scrollView.addView(rootLayout);
        LinearLayout root = rootLayout;

        // ---- header ----
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(6), 0, dp(6), dp(12));
        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.addView(tv("Scene Recorder", 26, TEXT, true));
        titleBox.addView(tv("Talking-head  \u2022  scene by scene  \u2022  clean final video", 12, MUTED, false));
        header.addView(titleBox, new LinearLayout.LayoutParams(0, -2, 1));
        TextView pro = tv("  3.0  ", 11, Color.parseColor("#06231F"), true);
        pro.setBackground(round(TEAL, 12));
        pro.setPadding(dp(8), dp(5), dp(8), dp(5));
        header.addView(pro);
        root.addView(header);
        chromeViews.add(header);

        // ---- script card ----
        inputBox = new LinearLayout(this);
        inputBox.setOrientation(LinearLayout.VERTICAL);
        inputBox.setBackground(roundStroke(CARD, 20, STROKE, 1));
        inputBox.setPadding(dp(16), dp(14), dp(16), dp(14));
        inputBox.setElevation(dp(4));
        inputBox.addView(tv("YOUR SCRIPT  \u2022  ONE SCENE PER LINE", 11, TEAL, true));
        scriptInput = new EditText(this);
        scriptInput.setText("Guys, wait \u2014 this story will shock you.\nThis happened thousands of years ago.\nNobody believed it could be true.\nBut then, everything changed.\nFollow for part 2.");
        scriptInput.setTextColor(TEXT);
        scriptInput.setHintTextColor(MUTED);
        scriptInput.setTextSize(15);
        scriptInput.setMinLines(4);
        scriptInput.setGravity(Gravity.TOP);
        scriptInput.setBackground(roundStroke(CARD2, 14, STROKE, 1));
        scriptInput.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams siLp = new LinearLayout.LayoutParams(-1, -2);
        siLp.topMargin = dp(8);
        inputBox.addView(scriptInput, siLp);
        TextView titleLabel = tv("TOP TITLE (SAVED WITH VIDEO)", 11, TEAL, true);
        titleLabel.setPadding(0, dp(12), 0, dp(8));
        inputBox.addView(titleLabel);
        titleInput = new EditText(this);
        titleInput.setText("WAIT FOR THE END");
        titleInput.setTextColor(TEXT);
        titleInput.setTextSize(15);
        titleInput.setSingleLine(true);
        titleInput.setBackground(roundStroke(CARD2, 14, STROKE, 1));
        titleInput.setPadding(dp(14), dp(10), dp(14), dp(10));
        inputBox.addView(titleInput);
        LinearLayout row1 = new LinearLayout(this);
        row1.setPadding(0, dp(12), 0, 0);
        Button makeBtn = pillBtn("Make scenes", TEAL, Color.parseColor("#06231F"));
        Button splitBtn = pillBtn("Auto-split sentences", CARD2, TEXT);
        makeBtn.setOnClickListener(v -> requestScenes(linesFrom(scriptInput.getText().toString())));
        splitBtn.setOnClickListener(v -> {
            String text = scriptInput.getText().toString().replaceAll("\\s+", " ").trim();
            ArrayList<String> parts = new ArrayList<>();
            for (String p : text.split("(?<=[.!?\u0964])\\s+")) {
                if (!p.trim().isEmpty()) parts.add(p.trim());
            }
            if (parts.isEmpty()) { status("Nothing to split."); return; }
            StringBuilder sb = new StringBuilder();
            for (String p : parts) sb.append(p).append("\n");
            scriptInput.setText(sb.toString().trim());
            requestScenes(parts);
        });
        row1.addView(makeBtn, new LinearLayout.LayoutParams(0, dp(48), 1));
        LinearLayout.LayoutParams splitLp = new LinearLayout.LayoutParams(0, dp(48), 1);
        splitLp.leftMargin = dp(10);
        row1.addView(splitBtn, splitLp);
        inputBox.addView(row1);
        root.addView(inputBox);
        chromeViews.add(inputBox);

        Button editBtn = pillBtn("Edit script", CARD, MUTED);
        LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(-1, dp(44));
        editLp.topMargin = dp(10);
        editBtn.setLayoutParams(editLp);
        editBtn.setOnClickListener(v -> inputBox.setVisibility(
                inputBox.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        root.addView(editBtn);
        chromeViews.add(editBtn);

        // ---- stage (camera) ----
        stage = new FrameLayout(this);
        stage.setBackground(round(Color.BLACK, 22));
        stage.setClipToOutline(true);
        stage.setElevation(dp(8));
        LinearLayout.LayoutParams stageLp = new LinearLayout.LayoutParams(stageW, stageH);
        stageLp.topMargin = dp(12);
        stageLp.gravity = Gravity.CENTER_HORIZONTAL;
        stage.setLayoutParams(stageLp);

        textureView = new TextureView(this);
        stage.addView(textureView, new FrameLayout.LayoutParams(-1, -1));
        stage.addView(new GuideView(this), new FrameLayout.LayoutParams(-1, -1));

        // teleprompter card
        LinearLayout scriptBox = new LinearLayout(this);
        scriptBox.setOrientation(LinearLayout.VERTICAL);
        scriptBox.setGravity(Gravity.CENTER_HORIZONTAL);
        scriptBox.setBackground(round(Color.argb(155, 5, 8, 14), 18));
        scriptBox.setPadding(dp(16), dp(10), dp(16), dp(12));
        sceneNoView = tv("Scene 1", 12, TEAL, true);
        sceneNoView.setGravity(Gravity.CENTER);
        scriptLineView = tv("Tap Make scenes, allow camera.", 20, Color.WHITE, true);
        scriptLineView.setGravity(Gravity.CENTER);
        scriptLineView.setShadowLayer(4, 0, 2, Color.BLACK);
        scriptBox.addView(sceneNoView);
        scriptBox.addView(scriptLineView);
        FrameLayout.LayoutParams scriptLp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        scriptLp.setMargins(dp(14), dp(74), dp(14), 0);
        scriptLineView.setMaxLines(4);
        scriptLineView.setLineSpacing(0, 1.12f);
        scriptLineView.setMovementMethod(new android.text.method.ScrollingMovementMethod());
        stage.addView(scriptBox, scriptLp);

        // prev / next circular frosted buttons (left/right centre)
        Button prevBtn = pillBtn("\u2039", Color.argb(165, 10, 15, 25), Color.WHITE);
        Button nextBtn = pillBtn("\u203A", Color.argb(165, 10, 15, 25), Color.WHITE);
        prevBtn.setTextSize(24); nextBtn.setTextSize(24);
        prevBtn.setBackground(roundStroke(Color.argb(165, 10, 15, 25), 26, Color.argb(90, 255, 255, 255), 1));
        nextBtn.setBackground(roundStroke(Color.argb(165, 10, 15, 25), 26, Color.argb(90, 255, 255, 255), 1));
        FrameLayout.LayoutParams pLp = new FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER_VERTICAL | Gravity.START);
        pLp.leftMargin = dp(10);
        FrameLayout.LayoutParams nLp = new FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER_VERTICAL | Gravity.END);
        nLp.rightMargin = dp(10);
        stage.addView(prevBtn, pLp); stage.addView(nextBtn, nLp);
        prevBtn.setOnClickListener(v -> { if (!busy() && cur > 0) { cur--; render(); } });
        nextBtn.setOnClickListener(v -> { if (!busy() && cur < sceneTexts.size() - 1) { cur++; render(); } });

        // top-right: flip + FULL-SCREEN icon buttons
        LinearLayout topRight = new LinearLayout(this);
        topRight.setOrientation(LinearLayout.HORIZONTAL);
        FrameLayout flipBtnIcon = circleIconBtn(new FlipIcon(this), 50, false);
        flipBtnIcon.setContentDescription("Flip camera");
        flipBtnIcon.setOnClickListener(v -> flipCameraAction());
        fsIcon = new FullscreenIcon(this);
        FrameLayout fsBtn = circleIconBtn(fsIcon, 56, true);
        fsBtn.setContentDescription("Full screen");
        fsBtn.setOnClickListener(v -> setFullScreen(!fullScreen));
        LinearLayout.LayoutParams flipLp = new LinearLayout.LayoutParams(dp(50), dp(50));
        flipLp.rightMargin = dp(10);
        topRight.addView(flipBtnIcon, flipLp);
        topRight.addView(fsBtn, new LinearLayout.LayoutParams(dp(56), dp(56)));
        FrameLayout.LayoutParams trLp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        trLp.setMargins(0, dp(12), dp(12), 0);
        stage.addView(topRight, trLp);

        // bottom overlay: zoom pill + camera pill + REC
        LinearLayout bottomBox = new LinearLayout(this);
        bottomBox.setOrientation(LinearLayout.VERTICAL);
        bottomBox.setGravity(Gravity.CENTER_HORIZONTAL);
        bottomBox.setPadding(0, 0, 0, dp(16));

        LinearLayout zoomRow = new LinearLayout(this);
        zoomRow.setOrientation(LinearLayout.HORIZONTAL);
        zoomRow.setGravity(Gravity.CENTER_VERTICAL);
        zoomRow.setBackground(round(Color.argb(155, 10, 15, 25), 20));
        zoomRow.setPadding(dp(14), dp(2), dp(14), dp(2));
        zoomRow.addView(tv("\u2212", 16, TEXT, true));
        android.widget.SeekBar zoomBar = new android.widget.SeekBar(this);
        zoomBar.setMax(300);
        zoomBar.setProgress(0);
        zoomBar.getProgressDrawable().setTint(TEAL);
        zoomBar.getThumb().setTint(TEAL);
        zoomBar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar sb, int p, boolean fromUser) {
                zoom = 1.0f + (Math.min(maxZoom, 4.0f) - 1.0f) * p / 300.0f;
                zoomLabel.setText(String.format(Locale.US, " %.1fx", zoom));
                applyZoom();
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar sb) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar sb) {}
        });
        zoomRow.addView(zoomBar, new LinearLayout.LayoutParams(dp(120), -2));
        zoomRow.addView(tv("+", 16, TEXT, true));
        zoomLabel = tv(" 1.0x", 12, TEAL, true);
        zoomRow.addView(zoomLabel);
        bottomBox.addView(zoomRow);

        pillView = tv("camera starting\u2026", 12, Color.WHITE, true);
        pillView.setGravity(Gravity.CENTER);
        pillView.setBackground(round(Color.argb(155, 10, 15, 25), 14));
        pillView.setPadding(dp(12), dp(5), dp(12), dp(5));
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(-2, -2);
        pillLp.topMargin = dp(10);
        bottomBox.addView(pillView, pillLp);

        recBtn = pillBtn("REC", CORAL, Color.WHITE);
        recBtn.setTextSize(15);
        setRecStyle(false);
        LinearLayout.LayoutParams recLp = new LinearLayout.LayoutParams(dp(86), dp(86));
        recLp.topMargin = dp(12);
        recBtn.setLayoutParams(recLp);
        recBtn.setElevation(dp(10));
        recBtn.setOnClickListener(v -> { if (recording) stopRecording(); else startRecording(); });
        bottomBox.addView(recBtn);
        stage.addView(bottomBox, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        root.addView(stage);

        // ---- camera settings row ----
        LinearLayout row2 = new LinearLayout(this);
        row2.setPadding(0, dp(12), 0, 0);
        flipBtn = pillBtn("Flip", CARD, TEXT);
        resBtn = pillBtn("1080p", CARD, TEXT);
        fpsBtn = pillBtn("30 FPS", CARD, TEXT);
        Button retakeBtn = pillBtn("Retake", CARD, AMBER);
        flipBtn.setOnClickListener(v -> flipCameraAction());
        resBtn.setOnClickListener(v -> {
            if (busy()) return;
            if (anyRecorded()) { toast("Resolution locked after first scene so join works. Tap Make scenes to reset."); return; }
            desiredRes = desiredRes == 1080 ? 720 : 1080;
            resBtn.setText(desiredRes + "p"); reopenCamera();
        });
        fpsBtn.setOnClickListener(v -> {
            if (busy()) return;
            if (anyRecorded()) { toast("FPS locked after first scene so join works. Tap Make scenes to reset."); return; }
            desiredFps = desiredFps == 30 ? 60 : 30;
            fpsBtn.setText(desiredFps + " FPS"); reopenCamera();
        });
        retakeBtn.setOnClickListener(v -> {
            if (busy() || sceneTexts.isEmpty() || sceneFiles.get(cur) == null) return;
            confirm("Delete the take for scene " + (cur + 1) + "?", "Delete", () -> {
            File f = sceneFiles.get(cur);
            if (f != null && f.exists()) f.delete();
            sceneFiles.set(cur, null);
            render();
            status("Scene " + (cur + 1) + " cleared. Tap REC to record again.");
            });
        });
        Button[] row2Btns = {flipBtn, resBtn, fpsBtn, retakeBtn};
        for (int i = 0; i < row2Btns.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(46), 1);
            if (i > 0) lp.leftMargin = dp(8);
            row2.addView(row2Btns[i], lp);
        }
        root.addView(row2);
        chromeViews.add(row2);

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPadding(dp(2), dp(12), dp(2), dp(4));
        hsv.addView(chipRow);
        root.addView(hsv);
        chromeViews.add(hsv);

        statusView = tv("", 13, Color.rgb(207, 216, 232), false);
        statusView.setBackground(roundStroke(CARD, 16, STROKE, 1));
        statusView.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(-1, -2);
        statusLp.topMargin = dp(10);
        statusView.setLayoutParams(statusLp);
        progress = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.getProgressDrawable().setTint(TEAL);
        progress.setVisibility(View.GONE);
        root.addView(progress, new LinearLayout.LayoutParams(-1, -2));
        statusView.setOnClickListener(v -> {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null)));
        });
        root.addView(statusView);
        chromeViews.add(statusView);

        LinearLayout row3 = new LinearLayout(this);
        row3.setPadding(0, dp(12), 0, 0);
        Button joinBtn = pillBtn("Join all & save", CORAL, Color.WHITE);
        Button saveClipsBtn = pillBtn("Save clips", CARD, TEXT);
        Button shareBtn = pillBtn("Share final", CARD, TEAL);
        joinBtn.setOnClickListener(v -> joinAndSave());
        saveClipsBtn.setOnClickListener(v -> saveSceneClips());
        shareBtn.setOnClickListener(v -> shareFinal());
        row3.addView(joinBtn, new LinearLayout.LayoutParams(0, dp(52), 1.5f));
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(0, dp(52), 1);
        scLp.leftMargin = dp(8);
        row3.addView(saveClipsBtn, scLp);
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(0, dp(52), 1);
        shLp.leftMargin = dp(8);
        row3.addView(shareBtn, shLp);
        root.addView(row3);
        chromeViews.add(row3);

        TextView note = tv("Final video saves to Gallery > Movies > SceneRecorder \u2014 clean full-frame, no subtitles burned, no black bars. Caption file (.srt) saves to Downloads > SceneRecorder for CapCut/Edits. Tap the expand icon on the camera for true full-screen recording.", 12, MUTED, false);
        note.setPadding(dp(6), dp(14), dp(6), 0);
        root.addView(note);
        chromeViews.add(note);

        setContentView(scrollView);
        restore();
        inputBox.setVisibility(anyRecorded() ? View.GONE : View.VISIBLE);

        textureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) { maybeOpenCamera(); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) { configureTransform(); }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture st) { return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture st) {}
        });
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, REQ_PERM);
        }
    }

    private void flipCameraAction() {
        if (busy()) return;
        if (anyRecorded()) { toast("Camera locked after first scene so all clips match. Tap Make scenes to reset."); return; }
        frontCamera = !frontCamera; reopenCamera();
    }

    private void setRecStyle(boolean on) {
        android.graphics.drawable.GradientDrawable ring = roundStroke(Color.TRANSPARENT, 43, Color.WHITE, 4);
        android.graphics.drawable.LayerDrawable l = new android.graphics.drawable.LayerDrawable(
            new android.graphics.drawable.Drawable[]{ring, round(CORAL, on ? 8 : 40)});
        int in = dp(on ? 26 : 9);
        l.setLayerInset(1, in, in, in, in);
        recBtn.setText("");
        recBtn.setContentDescription(on ? "Stop recording" : "Record");
        recBtn.setBackground(ripple(l));
        if (!on) { recBtn.setScaleX(1f); recBtn.setScaleY(1f); }
    }

    /** True immersive full-screen: preview fills the whole display, chrome hidden. */
    private void setFullScreen(boolean fs) {
        if (fs == fullScreen) return;
        fullScreen = fs;
        if (fsIcon != null) fsIcon.setExit(fs);
        View decor = getWindow().getDecorView();
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        if (fs) {
            inputVisibleBeforeFs = inputBox.getVisibility() == View.VISIBLE;
            for (View v : chromeViews) v.setVisibility(View.GONE);
            rootLayout.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, decor.getHeight());
            lp.topMargin = 0;
            stage.setLayoutParams(lp);
            stage.setBackground(round(Color.BLACK, 0));
            decor.setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
            scrollView.post(() -> scrollView.scrollTo(0, 0));
            toast("Full screen ON \u2014 tap the shrink icon (top-right) or Back to exit.");
        } else {
            for (View v : chromeViews) v.setVisibility(View.VISIBLE);
            inputBox.setVisibility(inputVisibleBeforeFs ? View.VISIBLE : View.GONE);
            rootLayout.setPadding(dp(12), dp(14), dp(12), dp(36));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(stageW, stageH);
            lp.topMargin = dp(12);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            stage.setLayoutParams(lp);
            stage.setBackground(round(Color.BLACK, 22));
            decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
        ui.postDelayed(this::configureTransform, 120);
        ui.postDelayed(this::configureTransform, 400);
    }

    @Override public void onBackPressed() {
        if (recording) stopRecording();
        else if (fullScreen) setFullScreen(false);
        else super.onBackPressed();
    }

    private void applyZoom() {
        if (camera == null || session == null || currentTargets == null) return;
        try {
            session.setRepeatingRequest(
                    requestBuilder(currentTemplate, currentTargets).build(), null, bgHandler);
        } catch (Exception ignored) {}
    }

    private ArrayList<String> linesFrom(String text) {
        ArrayList<String> out = new ArrayList<>();
        for (String l : text.split("\n")) if (!l.trim().isEmpty()) out.add(l.trim());
        return out;
    }
    private boolean anyRecorded() {
        for (File f : sceneFiles) if (f != null) return true;
        return false;
    }
    private File sceneDir() {
        File d = new File(getFilesDir(), "scenes");
        if (!d.exists()) d.mkdirs();
        return d;
    }
    private void restore() {
        android.content.SharedPreferences p = getPreferences(MODE_PRIVATE);
        frontCamera = p.getBoolean("front", true);
        desiredRes = p.getInt("res", 1080); desiredFps = p.getInt("fps", 30);
        resBtn.setText(desiredRes + "p"); fpsBtn.setText(desiredFps + " FPS");
        scriptInput.setText(p.getString("script", scriptInput.getText().toString()));
        titleInput.setText(p.getString("title", titleInput.getText().toString()));
        String u = p.getString("uri", null); if (u != null) lastFinalUri = Uri.parse(u);
        sceneTexts.addAll(linesFrom(p.getString("scenes", scriptInput.getText().toString())));
        for (int i = 0; i < sceneTexts.size(); i++) {
            File f = sceneFile(i); sceneFiles.add(f.length() > 10000 ? f : null);
        }
        cur = Math.max(0, Math.min(p.getInt("cur", 0), sceneTexts.size() - 1));
        takeFile().delete();
        render();
    }
    private void save() {
        getPreferences(MODE_PRIVATE).edit().putBoolean("front", frontCamera)
            .putInt("res", desiredRes).putInt("fps", desiredFps).putInt("cur", cur)
            .putString("script", scriptInput.getText().toString())
            .putString("title", titleInput.getText().toString())
            .putString("scenes", android.text.TextUtils.join("\n", sceneTexts))
            .putString("uri", lastFinalUri == null ? null : lastFinalUri.toString()).apply();
    }
    private void requestScenes(ArrayList<String> lines) {
        if (busy()) return;
        if (anyRecorded() && !lines.isEmpty())
            confirm("Making new scenes deletes your recorded takes.", "Delete takes", () -> makeScenes(lines));
        else makeScenes(lines);
    }
    private void makeScenes(ArrayList<String> lines) {
        if (lines.isEmpty()) { status("Write at least one line first."); return; }
        File[] old = sceneDir().listFiles();
        if (old != null) for (File f : old) f.delete();
        sceneTexts.clear(); sceneFiles.clear();
        sceneTexts.addAll(lines);
        for (int i = 0; i < lines.size(); i++) sceneFiles.add(null);
        cur = 0;
        inputBox.setVisibility(View.GONE);
        render();
        save();
        status(lines.size() + " scenes ready. Keep face in clear band, tap REC, speak Scene 1, tap stop, then \u203A next.");
    }
    private void render() {
        if (sceneTexts.isEmpty()) return;
        sceneNoView.setText("SCENE " + (cur + 1) + " / " + sceneTexts.size()
                + (sceneFiles.get(cur) != null ? "  \u2713 RECORDED" : ""));
        scriptLineView.setText(sceneTexts.get(cur));
        chipRow.removeAllViews();
        for (int i = 0; i < sceneTexts.size(); i++) {
            final int idx = i;
            boolean isDone = sceneFiles.get(i) != null;
            Button chip = pillBtn((i + 1) + (isDone ? " \u2713" : ""),
                    i == cur ? TEAL : CARD2,
                    i == cur ? Color.parseColor("#06231F") : (isDone ? TEAL : TEXT));
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(dp(58), dp(44));
            chipLp.rightMargin = dp(8);
            chip.setLayoutParams(chipLp);
            chip.setPadding(0, 0, 0, 0);
            chip.setOnClickListener(v -> { if (!busy()) { cur = idx; render(); } });
            chipRow.addView(chip);
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_PERM) {
            boolean ok = results.length > 0;
            for (int r : results) if (r != PackageManager.PERMISSION_GRANTED) ok = false;
            if (ok) maybeOpenCamera();
            else status("Camera/mic permission denied. Tap this message to open Settings and allow both.");
        }
    }

    // ---------------- Camera ----------------
    private void startBg() {
        if (bgThread == null) {
            bgThread = new HandlerThread("cam");
            bgThread.start();
            bgHandler = new Handler(bgThread.getLooper());
        }
    }
    private void maybeOpenCamera() {
        if (camera != null || cameraOpening) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
        if (!textureView.isAvailable()) return;
        startBg();
        openCamera();
    }
    private void reopenCamera() {
        closeCamera();
        ui.postDelayed(this::maybeOpenCamera, 250);
    }
    private void openCamera() {
        cameraOpening = true;
        final int gen = ++camGen;
        try {
            CameraManager cm = (CameraManager) getSystemService(CAMERA_SERVICE);
            String chosen = null;
            CameraCharacteristics chosenChars = null;
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics ch = cm.getCameraCharacteristics(id);
                Integer facing = ch.get(CameraCharacteristics.LENS_FACING);
                int want = frontCamera ? CameraCharacteristics.LENS_FACING_FRONT
                                       : CameraCharacteristics.LENS_FACING_BACK;
                if (facing != null && facing == want) { chosen = id; chosenChars = ch; break; }
            }
            if (chosen == null) { status("No " + (frontCamera ? "front" : "back") + " camera found."); cameraOpening = false; return; }
            cameraId = chosen;
            Integer so = chosenChars.get(CameraCharacteristics.SENSOR_ORIENTATION);
            sensorOrientation = so == null ? 90 : so;
            sensorArray = chosenChars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            Float mz = chosenChars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
            if (mz != null) maxZoom = Math.min(mz, 6.0f);
            StreamConfigurationMap map = chosenChars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            videoSize = chooseVideoSize(map.getOutputSizes(MediaRecorder.class));
            previewSize = choosePreviewSize(map.getOutputSizes(SurfaceTexture.class));
            fpsRange = chooseFpsRange(chosenChars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES));
            runOnUiThread(() -> {
                pillView.setText(videoSize.getHeight() + "x" + videoSize.getWidth()
                        + " \u00B7 " + fpsRange.getUpper() + " FPS \u00B7 " + (frontCamera ? "front" : "back"));
                if (desiredFps == 60 && fpsRange.getUpper() < 60)
                    status("This camera mode gives max " + fpsRange.getUpper() + " FPS here, using that.");
            });
            cm.openCamera(cameraId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice dev) {
                    if (gen != camGen || !resumed) { dev.close(); return; }
                    camera = dev; cameraOpening = false;
                    startPreview();
                }
                @Override public void onDisconnected(CameraDevice dev) { dev.close(); if (gen == camGen) lostCamera(); }
                @Override public void onError(CameraDevice dev, int err) {
                    dev.close(); if (gen != camGen) return; lostCamera();
                    status("Camera error " + err + ". Close other camera apps and reopen.");
                }
            }, bgHandler);
        } catch (Exception e) {
            cameraOpening = false;
            status("Camera open failed: " + e.getMessage());
        }
    }
    private Size chooseVideoSize(Size[] sizes) {
        int targetLong = desiredRes == 1080 ? 1920 : 1280;
        int targetShort = desiredRes == 1080 ? 1080 : 720;
        Size best = null; long bestScore = Long.MAX_VALUE;
        for (Size s : sizes) {
            int lng = Math.max(s.getWidth(), s.getHeight());
            int sht = Math.min(s.getWidth(), s.getHeight());
            // prefer 16:9-ish
            double aspect = (double) lng / sht;
            long score = Math.abs(lng - targetLong) * 2L + Math.abs(sht - targetShort)
                    + (long) (Math.abs(aspect - 16.0 / 9.0) * 2000);
            if (score < bestScore) { bestScore = score; best = s; }
        }
        return best;
    }
    private Size choosePreviewSize(Size[] sizes) {
        Size best = null; long bestScore = Long.MAX_VALUE;
        for (Size s : sizes) {
            int lng = Math.max(s.getWidth(), s.getHeight());
            int sht = Math.min(s.getWidth(), s.getHeight());
            if (lng > 1920) continue;
            double aspect = (double) lng / sht;
            long score = Math.abs(lng - 1280) + (long) (Math.abs(aspect - 16.0 / 9.0) * 2000);
            if (score < bestScore) { bestScore = score; best = s; }
        }
        return best == null ? videoSize : best;
    }
    private Range<Integer> chooseFpsRange(Range<Integer>[] ranges) {
        if (ranges == null || ranges.length == 0) return new Range<>(30, 30);
        Range<Integer> best = null;
        for (Range<Integer> r : ranges) {
            if (r.getUpper() == desiredFps && r.getLower() <= desiredFps) {
                if (best == null || r.getLower() > best.getLower()) best = r;
            }
        }
        if (best != null) return best;
        // closest upper not exceeding desired, else smallest upper
        for (Range<Integer> r : ranges) {
            if (r.getUpper() <= desiredFps && (best == null || r.getUpper() > best.getUpper())) best = r;
        }
        if (best != null) return best;
        best = ranges[0];
        for (Range<Integer> r : ranges) if (r.getUpper() < best.getUpper()) best = r;
        return best;
    }
    private Surface previewSurface() {
        SurfaceTexture st = textureView.getSurfaceTexture();
        st.setDefaultBufferSize(previewSize.getWidth(), previewSize.getHeight());
        return new Surface(st);
    }
    private void configureTransform() {
        if (previewSize == null || !textureView.isAvailable()) return;
        int vw = textureView.getWidth(), vh = textureView.getHeight();
        if (vw == 0 || vh == 0) return;
        Matrix matrix = new Matrix();
        float bw = previewSize.getHeight(), bh = previewSize.getWidth(); // portrait buffer
        float k = Math.max(vw / bw, vh / bh);
        matrix.setScale(bw * k / vw, bh * k / vh, vw / 2f, vh / 2f);
        textureView.setTransform(matrix);
    }
    private CaptureRequest.Builder requestBuilder(int template, List<Surface> targets)
            throws CameraAccessException {
        CaptureRequest.Builder b = camera.createCaptureRequest(template);
        for (Surface s : targets) b.addTarget(s);
        b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
        b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
        b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fpsRange);
        if (sensorArray != null && zoom > 1.01f) {
            int cw = (int) (sensorArray.width() / zoom);
            int chh = (int) (sensorArray.height() / zoom);
            int left = sensorArray.left + (sensorArray.width() - cw) / 2;
            int top = sensorArray.top + (sensorArray.height() - chh) / 2;
            b.set(CaptureRequest.SCALER_CROP_REGION, new Rect(left, top, left + cw, top + chh));
        }
        return b;
    }
    private void startPreview() {
        if (camera == null) return;
        try {
            runOnUiThread(this::configureTransform);
            Surface ps = previewSurface();
            currentTemplate = CameraDevice.TEMPLATE_PREVIEW;
            currentTargets = Arrays.asList(ps);
            List<OutputConfiguration> outs = new ArrayList<>();
            outs.add(new OutputConfiguration(ps));
            Executor exec = r -> bgHandler.post(r);
            SessionConfiguration cfg = new SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR, outs, exec,
                    new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession s) {
                            session = s;
                            try {
                                s.setRepeatingRequest(
                                    requestBuilder(CameraDevice.TEMPLATE_PREVIEW, Arrays.asList(ps)).build(),
                                    null, bgHandler);
                            } catch (Exception e) { status("Preview failed: " + e.getMessage()); }
                        }
                        @Override public void onConfigureFailed(CameraCaptureSession s) {
                            status("Camera preview configure failed.");
                        }
                    });
            camera.createCaptureSession(cfg);
        } catch (Exception e) {
            status("Preview failed: " + e.getMessage());
        }
    }
    private void lostCamera() {
        runOnUiThread(() -> {
            if (recording) stopRecording(true); else if (starting) cleanupRecorder();
            closeCamera();
        });
    }
    private void closeCamera() {
        camGen++; cameraOpening = false; currentTargets = null;
        try { if (session != null) { session.close(); session = null; } } catch (Exception ignored) {}
        try { if (camera != null) { camera.close(); camera = null; } } catch (Exception ignored) {}
    }
    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        startBg();
        if (textureView != null && textureView.isAvailable()) maybeOpenCamera();
    }
    @Override protected void onPause() {
        resumed = false;
        if (recording) stopRecording(true); else if (starting) cleanupRecorder();
        save();
        closeCamera();
        super.onPause();
    }

    @Override protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (bgThread != null) bgThread.quitSafely();
        super.onDestroy();
    }
    @Override public void onWindowFocusChanged(boolean f) {
        super.onWindowFocusChanged(f);
        if (f && fullScreen) getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    // ---------------- Recording ----------------
    private int orientationHint() {
        int rot = getWindowManager().getDefaultDisplay().getRotation();
        int deg = rot == Surface.ROTATION_90 ? 90 : rot == Surface.ROTATION_180 ? 180
                : rot == Surface.ROTATION_270 ? 270 : 0;
        if (frontCamera) return (sensorOrientation + deg) % 360;
        return (sensorOrientation - deg + 360) % 360;
    }
    private void startRecording() {
        if (busy()) return;
        if (sceneTexts.isEmpty()) { status("Tap Make scenes first."); return; }
        if (getFilesDir().getUsableSpace() < 300L << 20) { status("Storage almost full. Free at least 300 MB."); return; }
        if (camera == null) { status("Camera not ready. Allow permission and wait a second."); maybeOpenCamera(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, REQ_PERM);
            return;
        }
        try {
            starting = true; recScene = cur;
            File out = takeFile();
            recorder = Build.VERSION.SDK_INT >= 31 ? new MediaRecorder(this) : new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setOutputFile(out.getAbsolutePath());
            recorder.setVideoEncodingBitRate(desiredRes == 1080 ? 16000000 : 8000000);
            recorder.setVideoFrameRate(fpsRange.getUpper());
            recorder.setVideoSize(videoSize.getWidth(), videoSize.getHeight());
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioEncodingBitRate(128000);
            recorder.setAudioSamplingRate(44100);
            recorder.setOrientationHint(orientationHint());
            recorder.setOnErrorListener((mr, w, x) -> stopRecording(true));
            recorder.prepare();
            final MediaRecorder mine = recorder;

            Surface ps = previewSurface();
            Surface rs = recorder.getSurface();
            List<OutputConfiguration> outs = new ArrayList<>();
            outs.add(new OutputConfiguration(ps));
            outs.add(new OutputConfiguration(rs));
            Executor exec = r -> bgHandler.post(r);
            SessionConfiguration cfg = new SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR, outs, exec,
                    new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession s) {
                            if (recorder != mine) return;
                            session = s;
                            try {
                                currentTemplate = CameraDevice.TEMPLATE_RECORD;
                                currentTargets = Arrays.asList(ps, rs);
                                s.setRepeatingRequest(
                                    requestBuilder(CameraDevice.TEMPLATE_RECORD, Arrays.asList(ps, rs)).build(),
                                    null, bgHandler);
                                runOnUiThread(() -> {
                                    if (recorder != mine) return;
                                    try {
                                        recorder.start();
                                        starting = false;
                                        recording = true;
                                        recStartMs = System.currentTimeMillis();
                                        recBtn.setText("0");
                                        setRecStyle(true);
                                        ui.post(timerTick);
                                        status("Recording Scene " + (cur + 1) + "\u2026 speak the line, tap button to stop.");
                                    } catch (Exception e) {
                                        status("Record start failed: " + e.getMessage());
                                        cleanupRecorder();
                                        startPreview();
                                    }
                                });
                            } catch (Exception e) {
                                status("Record session failed: " + e.getMessage());
                                runOnUiThread(() -> { cleanupRecorder(); startPreview(); });
                            }
                        }
                        @Override public void onConfigureFailed(CameraCaptureSession s) {
                            status("Record configure failed. Try 720p / 30 FPS.");
                            runOnUiThread(() -> { if (recorder == mine) { cleanupRecorder(); startPreview(); } });
                        }
                    });
            camera.createCaptureSession(cfg);
        } catch (Exception e) {
            status("Record failed: " + e.getMessage());
            cleanupRecorder();
        }
    }
    private void cleanupRecorder() {
        try { if (recorder != null) { recorder.reset(); recorder.release(); } } catch (Exception ignored) {}
        recorder = null;
        recording = false;
        starting = false;
        ui.removeCallbacks(timerTick);
        runOnUiThread(() -> { recBtn.setText("REC"); setRecStyle(false); });
    }
    private void stopRecording() { stopRecording(false); }
    private void stopRecording(boolean force) {
        if (!recording) return;
        long dur = System.currentTimeMillis() - recStartMs;
        if (!force && dur < 900) { toast("Wait 1 second, then stop."); return; }
        recording = false;
        ui.removeCallbacks(timerTick);
        recBtn.setText("REC");
        setRecStyle(false);
        boolean ok = true;
        try { recorder.stop(); } catch (Exception e) { ok = false; }
        cleanupRecorder();
        cur = recScene;
        File out = sceneFile(cur);
        if (ok && takeFile().length() > 10000 && takeFile().renameTo(out)) {
            sceneFiles.set(cur, out);
            int done = 0; for (File f : sceneFiles) if (f != null) done++;
            boolean hasNext = cur < sceneTexts.size() - 1;
            status("Scene " + (cur + 1) + " saved (" + done + "/" + sceneTexts.size() + ")."
                    + (hasNext ? " Next scene ready \u2014 tap REC, or \u2039 to retake." : " All done \u2014 tap Join all & save."));
            if (hasNext) cur++;
        } else {
            status("Scene " + (cur + 1) + " did not save (too short or storage problem). Any earlier take is kept.");
        }
        takeFile().delete();
        render();
        save();
        if (resumed) startPreview();
    }

    // ---------------- Join / save ----------------
    private long clipDurationUs(File f) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(f.getAbsolutePath());
            String d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            return d == null ? 0 : Long.parseLong(d) * 1000L;
        } catch (Exception e) { return 0; }
        finally { try { r.release(); } catch (Exception ignored) {} }
    }
    private String srtTime(long us) {
        long ms = us / 1000;
        long h = ms / 3600000, m = (ms % 3600000) / 60000, s = (ms % 60000) / 1000, mm = ms % 1000;
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, mm);
    }
    private void joinAndSave() {
        if (busy()) return;
        if (sceneTexts.isEmpty()) { status("Make scenes first."); return; }
        ArrayList<Integer> missing = new ArrayList<>();
        for (int i = 0; i < sceneFiles.size(); i++) if (sceneFiles.get(i) == null) missing.add(i + 1);
        if (!missing.isEmpty()) {
            status("Cannot join yet \u2014 record scene(s): " + missing.toString().replaceAll("[\\[\\]]", ""));
            return;
        }
        long need = 0;
        for (File f : sceneFiles) need += f.length();
        if (getFilesDir().getUsableSpace() < need * 2 + (50L << 20)) { status("Not enough free storage to join."); return; }
        joining = true;
        progress.setMax(sceneFiles.size()); progress.setProgress(0); progress.setVisibility(View.VISIBLE);
        status("Joining " + sceneTexts.size() + " scenes\u2026 keep app open.");
        final ArrayList<File> files = new ArrayList<>(sceneFiles);
        final ArrayList<String> texts = new ArrayList<>(sceneTexts);
        final String title = titleInput.getText().toString().trim();
        new Thread(() -> join(files, texts, title)).start();
    }
    private void join(List<File> files, List<String> texts, String title) {
        File tmp = new File(getCacheDir(), "final-tmp.mp4");
        MediaMuxer muxer = null;
        MediaExtractor ex = null;
        try {
            tmp.delete();
            muxer = new MediaMuxer(tmp.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            r.setDataSource(files.get(0).getAbsolutePath());
            String rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            r.release();
            if (rot != null) muxer.setOrientationHint(Integer.parseInt(rot));
            int[] out = {-1, -1};
            long offset = 0;
            StringBuilder srt = new StringBuilder();
            if (!title.isEmpty()) srt.append("0\n00:00:00,000 --> 00:00:02,000\n").append(title).append("\n\n");
            ByteBuffer buf = ByteBuffer.allocate(4 * 1024 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            for (int i = 0; i < files.size(); i++) {
                ex = new MediaExtractor();
                ex.setDataSource(files.get(i).getAbsolutePath());
                int[] in = {-1, -1};
                for (int t = 0; t < ex.getTrackCount(); t++) {
                    String mime = ex.getTrackFormat(t).getString(MediaFormat.KEY_MIME);
                    int k = mime.startsWith("video/") ? 0 : mime.startsWith("audio/") ? 1 : -1;
                    if (k >= 0 && in[k] < 0) { in[k] = t; ex.selectTrack(t); }
                }
                if (in[0] < 0 || in[1] < 0) throw new Exception("Scene " + (i + 1) + " is missing video or audio. Retake it.");
                if (i == 0) {
                    for (int k = 0; k < 2; k++) out[k] = muxer.addTrack(ex.getTrackFormat(in[k]));
                    muxer.start();
                }
                // Both tracks share one base, so lip sync inside a clip is preserved.
                long base = Math.max(0, ex.getSampleTime()), end = offset;
                int size;
                while ((size = ex.readSampleData(buf, 0)) >= 0) {
                    int k = ex.getSampleTrackIndex() == in[0] ? 0 : 1;
                    long pts = offset + Math.max(0, ex.getSampleTime() - base);
                    info.set(0, size, pts, (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                            ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                    muxer.writeSampleData(out[k], buf, info);
                    end = Math.max(end, pts + (k == 0 ? 1000000L / 30 : 23220));
                    ex.advance();
                }
                ex.release(); ex = null;
                srt.append(i + 1).append("\n").append(srtTime(offset)).append(" --> ").append(srtTime(end))
                   .append("\n").append(texts.get(i)).append("\n\n");
                offset = end;
                final int done = i + 1;
                runOnUiThread(() -> progress.setProgress(done));
            }
            muxer.stop();
            muxer.release(); muxer = null;
            String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
            Uri video = saveToMediaStore(tmp, "final-" + stamp + ".mp4", "video/mp4",
                    Environment.DIRECTORY_MOVIES + "/SceneRecorder", true);
            String note = "";
            try {
                File f = new File(getCacheDir(), "final.srt");
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(srt.toString().getBytes("UTF-8")); }
                saveToMediaStore(f, "final-" + stamp + ".srt", "application/x-subrip",
                        Environment.DIRECTORY_DOWNLOADS + "/SceneRecorder", false);
            } catch (Exception e) { note = " (caption file could not be saved)"; }
            final String msg = "Saved to Gallery > Movies > SceneRecorder" + note;
            runOnUiThread(() -> {
                lastFinalUri = video; save(); status(msg);
                if (resumed) confirm(msg, "Share", this::shareFinal);
            });
        } catch (Exception e) {
            status("Join failed: " + e.getMessage() + " Your clips are safe.");
        } finally {
            if (ex != null) ex.release();
            if (muxer != null) try { muxer.release(); } catch (Exception ignored) {}
            tmp.delete();
            runOnUiThread(() -> { joining = false; progress.setVisibility(View.GONE); });
        }
    }
    private Uri saveToMediaStore(File src, String name, String mime, String relPath, boolean isVideo) throws Exception {
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        cv.put(MediaStore.MediaColumns.RELATIVE_PATH, relPath);
        cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri collection = isVideo ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                                 : MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        Uri uri = getContentResolver().insert(collection, cv);
        if (uri == null) throw new Exception("MediaStore insert failed for " + name);
        boolean copied = false;
        try (InputStream in = new FileInputStream(src);
             OutputStream out = getContentResolver().openOutputStream(uri)) {
            byte[] b = new byte[65536]; int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            copied = true;
        } finally {
            if (!copied) getContentResolver().delete(uri, null, null);
        }
        cv.clear();
        cv.put(MediaStore.MediaColumns.IS_PENDING, 0);
        getContentResolver().update(uri, cv, null, null);
        return uri;
    }
    private void saveSceneClips() {
        if (busy()) return;
        ArrayList<Integer> have = new ArrayList<>();
        for (int i = 0; i < sceneFiles.size(); i++) if (sceneFiles.get(i) != null) have.add(i);
        if (have.isEmpty()) { status("Record at least one scene first."); return; }
        new Thread(() -> {
            try {
                String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
                for (int i : have) {
                    saveToMediaStore(sceneFiles.get(i),
                            "scene-" + String.format(Locale.US, "%02d", i + 1) + "-" + stamp + ".mp4",
                            "video/mp4", Environment.DIRECTORY_MOVIES + "/SceneRecorder", true);
                }
                status(have.size() + " scene clip(s) saved in Gallery > Movies > SceneRecorder.");
            } catch (Exception e) {
                status("Save clips failed: " + e.getMessage());
            }
        }).start();
    }
    private void shareFinal() {
        if (lastFinalUri == null) { status("Join all scenes first, then Share final."); return; }
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("video/mp4");
        i.putExtra(Intent.EXTRA_STREAM, lastFinalUri);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, "Share final video"));
    }
}
