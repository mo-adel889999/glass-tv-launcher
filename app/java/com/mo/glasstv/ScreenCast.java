package com.mo.glasstv;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

/**
 * Live mirror of the TV screen for the phone page. A MediaProjection (approved once on the TV)
 * feeds a small virtual display; frames are JPEG-encoded at most ~12 fps and handed to whoever is
 * long-polling. Capture runs only while a viewer is asking for frames and stops 8 s after the last
 * request. DRM video (Netflix, Shahid...) shows as black by design of those apps.
 */
final class ScreenCast {
    static int W = 960, H = 540, QUALITY = 60;
    private static final long MIN_GAP_MS = 80, IDLE_STOP_MS = 8000;

    private static MediaProjection projection;
    private static VirtualDisplay display;
    private static ImageReader reader;
    private static HandlerThread thread;
    private static Bitmap scratch;
    private static ByteBuffer pad;
    private static final Object lock = new Object();
    private static volatile byte[] frame;
    private static volatile long seq, lastPull, lastEncode;
    static volatile boolean awaitingPermission;
    private static long askedAt;
    static volatile int fps;
    private static int framesThisSecond;
    private static long secondStart;

    /** "live", "permission" (waiting for OK on the TV) or "starting". */
    static synchronized String ensure(Context c) {
        lastPull = SystemClock.uptimeMillis();
        if (display != null) return "live";
        if (projection == null) {
            if (!awaitingPermission || SystemClock.uptimeMillis() - askedAt > 45000) {
                awaitingPermission = true;
                askedAt = SystemClock.uptimeMillis();
                c.startActivity(new Intent(c, CaptureActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
            }
            return "permission";
        }
        start(c);
        return "starting";
    }

    static synchronized void onGranted(Context c, int code, Intent data) {
        awaitingPermission = false;
        MediaProjectionManager m = (MediaProjectionManager) c.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        projection = m.getMediaProjection(code, data);
        if (projection == null) return;
        projection.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() { synchronized (ScreenCast.class) { stopDisplay(); projection = null; } }
        }, null);
        start(c);
    }

    static synchronized void onDenied() { awaitingPermission = false; }

    private static void start(Context c) {
        if (display != null || projection == null) return;
        Prefs P = Prefs.get(c);
        boolean hq = P.bool("castHq", false);
        W = hq ? 1280 : 960;
        H = hq ? 720 : 540;
        thread = new HandlerThread("cast");
        thread.start();
        Handler h = new Handler(thread.getLooper());
        reader = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 2);
        reader.setOnImageAvailableListener(r -> onImage(r), h);
        display = projection.createVirtualDisplay("glass-cast", W, H, 160,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, h);
    }

    private static void onImage(ImageReader r) {
        Image img = null;
        try {
            img = r.acquireLatestImage();
            if (img == null) return;
            long now = SystemClock.uptimeMillis();
            if (now - lastPull > IDLE_STOP_MS) { img.close(); img = null; Ui.post(ScreenCast::stopDisplaySync); return; }
            if (now - lastEncode < MIN_GAP_MS) return;
            lastEncode = now;
            Image.Plane p = img.getPlanes()[0];
            ByteBuffer buf = p.getBuffer();
            int rowPx = p.getRowStride() / p.getPixelStride();
            if (scratch == null || scratch.getWidth() != rowPx || scratch.getHeight() != H)
                scratch = Bitmap.createBitmap(rowPx, H, Bitmap.Config.ARGB_8888);
            int need = scratch.getByteCount();
            if (buf.remaining() < need) {
                // the last row is often not padded: copy into a full-size buffer first
                if (pad == null || pad.capacity() != need) pad = ByteBuffer.allocateDirect(need);
                pad.clear();
                pad.put(buf);
                while (pad.hasRemaining()) pad.put((byte) 0);
                pad.rewind();
                scratch.copyPixelsFromBuffer(pad);
            } else scratch.copyPixelsFromBuffer(buf);
            Bitmap out = rowPx == W ? scratch : Bitmap.createBitmap(scratch, 0, 0, W, H);
            ByteArrayOutputStream bo = new ByteArrayOutputStream(64 * 1024);
            out.compress(Bitmap.CompressFormat.JPEG, QUALITY, bo);
            if (out != scratch) out.recycle();
            synchronized (lock) {
                frame = bo.toByteArray();
                seq++;
                lock.notifyAll();
            }
            framesThisSecond++;
            if (now - secondStart >= 1000) { fps = framesThisSecond; framesThisSecond = 0; secondStart = now; }
        } catch (Exception e) {
            android.util.Log.w("GlassCast", "frame failed", e);
        } finally {
            if (img != null) img.close();
        }
    }

    /** Long-poll: returns a frame newer than {@code after}, or the current one after {@code waitMs}. */
    static Object[] next(long after, long waitMs) throws InterruptedException {
        lastPull = SystemClock.uptimeMillis();
        long until = lastPull + waitMs;
        synchronized (lock) {
            while (seq <= after && SystemClock.uptimeMillis() < until) lock.wait(Math.max(1, until - SystemClock.uptimeMillis()));
            return new Object[]{frame, seq};
        }
    }

    private static void stopDisplaySync() { synchronized (ScreenCast.class) { stopDisplay(); } }

    /** Ends the virtual display but keeps the approved projection so the TV does not ask again. */
    private static void stopDisplay() {
        if (display != null) { display.release(); display = null; }
        if (reader != null) { reader.close(); reader = null; }
        if (thread != null) { thread.quitSafely(); thread = null; }
        fps = 0;
    }

    static synchronized void restart() { stopDisplay(); }

    /** Screen sharing switched off on the TV: end capture and drop the approval completely. */
    static synchronized void disable() {
        stopDisplay();
        if (projection != null) { try { projection.stop(); } catch (Exception ignored) { } projection = null; }
        awaitingPermission = false;
    }

    static boolean live() { return display != null; }
}
