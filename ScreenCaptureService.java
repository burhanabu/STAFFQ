package com.officehelp.staff;

import android.app.*;
import android.content.Intent;
import android.graphics.Bitmap;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.*;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Captures a low-res screenshot every ~1.5s while active and publishes it
 * over MQTT, so the admin app can see the screen. Also listens for tap
 * commands coming back from the admin and forwards them to the
 * accessibility service to perform the actual tap.
 *
 * Runs as a foreground service with a persistent notification - this is
 * required by Android and is intentional: the staff member always has a
 * visible sign that remote help is active.
 */
public class ScreenCaptureService extends Service {

    private static final String CHANNEL_ID = "office_helper_channel";
    private static final int NOTIF_ID = 1;
    private static final long CAPTURE_INTERVAL_MS = 1500;
    private static final int JPEG_QUALITY = 35;
    private static final int MAX_WIDTH = 480; // keep frames small

    private MediaProjection mediaProjection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private Handler bgHandler;
    private HandlerThread bgThread;
    private MqttManager mqtt;
    private String pairingCode;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private int screenWidth, screenHeight, screenDensity;

    @Override
    public void onCreate() {
        super.onCreate();
        bgThread = new HandlerThread("ScreenCaptureThread");
        bgThread.start();
        bgHandler = new Handler(bgThread.getLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;

        pairingCode = intent.getStringExtra("pairingCode");
        int resultCode = intent.getIntExtra("resultCode", Activity.RESULT_CANCELED);
        Intent data = intent.getParcelableExtra("data");

        startForeground(NOTIF_ID, buildNotification());

        readScreenMetrics();

        MediaProjectionManager mgr =
                (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        mediaProjection = mgr.getMediaProjection(resultCode, data);

        setupImageReader();
        connectMqttAndStart();

        return START_NOT_STICKY;
    }

    private void readScreenMetrics() {
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics metrics = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(metrics);
        screenDensity = metrics.densityDpi;
        float scale = MAX_WIDTH / (float) metrics.widthPixels;
        screenWidth = MAX_WIDTH;
        screenHeight = Math.round(metrics.heightPixels * scale);
    }

    private void setupImageReader() {
        imageReader = ImageReader.newInstance(screenWidth, screenHeight, android.graphics.PixelFormat.RGBA_8888, 2);
        virtualDisplay = mediaProjection.createVirtualDisplay(
                "OfficeHelperCapture", screenWidth, screenHeight, screenDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.getSurface(), null, bgHandler);
    }

    private void connectMqttAndStart() {
        mqtt = new MqttManager();
        running.set(true);
        bgHandler.post(() -> {
            try {
                mqtt.connect("staff_" + pairingCode + "_" + System.currentTimeMillis(), (topic, payload) -> {
                    if (topic.endsWith("/cmd")) {
                        handleCommand(new String(payload));
                    }
                });
                mqtt.subscribe("officehelp/" + pairingCode + "/cmd");
                scheduleCapture();
            } catch (Exception e) {
                stopSelf();
            }
        });
    }

    private void scheduleCapture() {
        if (!running.get()) return;
        captureFrame();
        bgHandler.postDelayed(this::scheduleCapture, CAPTURE_INTERVAL_MS);
    }

    private void captureFrame() {
        Image image = null;
        try {
            image = imageReader.acquireLatestImage();
            if (image == null) return;

            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer buffer = plane.getBuffer();
            int pixelStride = plane.getPixelStride();
            int rowStride = plane.getRowStride();
            int rowPadding = rowStride - pixelStride * screenWidth;

            Bitmap bitmap = Bitmap.createBitmap(
                    screenWidth + rowPadding / pixelStride, screenHeight, Bitmap.Config.ARGB_8888);
            bitmap.copyPixelsFromBuffer(buffer);
            Bitmap cropped = Bitmap.createBitmap(bitmap, 0, 0, screenWidth, screenHeight);

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            cropped.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, baos);
            mqtt.publish("officehelp/" + pairingCode + "/frame", baos.toByteArray());

            bitmap.recycle();
            cropped.recycle();
        } catch (Exception ignored) {
        } finally {
            if (image != null) image.close();
        }
    }

    /** Command format from admin: "TAP:xNorm,yNorm" where xNorm/yNorm are 0..1 */
    private void handleCommand(String cmd) {
        if (cmd.startsWith("TAP:")) {
            try {
                String[] parts = cmd.substring(4).split(",");
                float xNorm = Float.parseFloat(parts[0]);
                float yNorm = Float.parseFloat(parts[1]);

                WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
                DisplayMetrics metrics = new DisplayMetrics();
                wm.getDefaultDisplay().getRealMetrics(metrics);

                float realX = xNorm * metrics.widthPixels;
                float realY = yNorm * metrics.heightPixels;

                RemoteAccessibilityService.performTap(realX, realY);
            } catch (Exception ignored) { }
        }
    }

    private Notification buildNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "Office Helper", NotificationManager.IMPORTANCE_LOW);
        nm.createNotificationChannel(channel);

        return new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Office Helper - Remote Help Active")
                .setContentText("Admin aap ki madad kar sakta hai. Band karne ke liye app kholein.")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setOngoing(true)
                .build();
    }

    @Override
    public void onDestroy() {
        running.set(false);
        if (mqtt != null) mqtt.disconnect();
        if (virtualDisplay != null) virtualDisplay.release();
        if (mediaProjection != null) mediaProjection.stop();
        if (bgThread != null) bgThread.quitSafely();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
