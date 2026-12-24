package com.zaka.appweb;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.hardware.display.DisplayManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioManager;
import android.media.MediaRecorder;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.StatFs;
import android.os.SystemClock;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.speech.tts.TextToSpeech;
import android.telephony.SmsManager;
import java.net.HttpURLConnection;
import android.text.format.DateFormat;
import android.view.WindowManager;
import android.view.Display;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** All the on-device powers the control bot exposes as buttons. */
public final class DeviceOps {

    public interface Sender {
        void push(long chat, Reply r);
    }

    private final Context ctx;
    private final Sender sender;

    private final List<File> listing = new ArrayList<File>();
    private File curDir;
    private MediaRecorder rec;
    private File recFile;
    private long recStarted = 0L;
    private boolean recording = false;
    private static Camera torchCam = null;
    private static boolean torchOn = false;
    private static Ringtone ringtone;

    public DeviceOps(Context ctx, Sender sender) {
        this.ctx = ctx.getApplicationContext();
        init(this.ctx);
        this.sender = sender;
        this.curDir = new File("/sdcard");
    }

    // ------------------------------------------------------------------ route

    public Reply handle(String op, String[] args, long chat) {
        try {
            if (op == null) {
                return Reply.err("زر غير معروف");
            }
            if (op.startsWith("f:") || op.startsWith("d:")) {
                return tapListing(op);
            }
            if ("fup".equals(op)) {
                File p = curDir == null ? null : curDir.getParentFile();
                return listFiles(p == null ? new File("/sdcard") : p);
            }
            if ("fhome".equals(op)) {
                return listFiles(new File("/sdcard"));
            }
            if ("cam_back".equals(op)) {
                return camera(0);
            }
            if ("cam_front".equals(op)) {
                return camera(1);
            }
            if ("files".equals(op)) {
                return listFiles(curDir == null ? new File("/sdcard") : curDir);
            }
            if ("rec".equals(op)) {
                return recStart(chat, 10);
            }
            if ("rec_stop".equals(op)) {
                return recStop();
            }
            if ("torch".equals(op)) {
                return torch();
            }
            if ("apps".equals(op)) {
                return apps();
            }
            if ("clipget".equals(op)) {
                return clipGet();
            }
            if ("clipset".equals(op)) {
                return clipSet(args);
            }
            if ("ring".equals(op)) {
                return ring();
            }
            if ("sms_list".equals(op)) {
                return smsList();
            }
            if ("sms_pdf".equals(op)) {
                return smsPdf();
            }
            if ("contacts_pdf".equals(op)) {
                return contactsPdf();
            }
            if ("calls_pdf".equals(op)) {
                return callsPdf();
            }
            if ("gallery".equals(op)) {
                return galleryLast();
            }
            if ("photo".equals(op)) {
                return photoUrl(args);
            }
            if ("wp".equals(op)) {
                return wallpaper(args);
            }
            if ("sms".equals(op)) {
                return smsSend(args);
            }
            if ("contacts".equals(op)) {
                return contacts();
            }
            if ("calls".equals(op)) {
                return calls();
            }
            if ("location".equals(op)) {
                return location();
            }
            if ("tts".equals(op)) {
                return speak(args);
            }
            if ("call".equals(op)) {
                return dial(args);
            }
            if ("openapp".equals(op)) {
                return openApp(args);
            }
            if ("link".equals(op)) {
                return openLink(args);
            }
            if ("volup".equals(op)) {
                return volume(+1);
            }
            if ("voldown".equals(op)) {
                return volume(-1);
            }
            if ("mute".equals(op)) {
                return mute();
            }
            if ("ringmode".equals(op)) {
                return ringMode();
            }
            if ("brightup".equals(op)) {
                return brightness(+26);
            }
            if ("brightdown".equals(op)) {
                return brightness(-26);
            }
            if ("vibrate".equals(op)) {
                return vibrate();
            }
            if ("wifi".equals(op)) {
                return wifiInfo();
            }
            if ("settings".equals(op)) {
                return openSettings();
            }
            if ("rec30".equals(op)) {
                return recStart(chat, 30);
            }
            if ("sysback".equals(op)) {
                return global("back");
            }
            if ("syshome".equals(op)) {
                return global("home");
            }
            if ("sysrecents".equals(op)) {
                return global("recents");
            }
            if ("sysnotify".equals(op)) {
                return global("notifications");
            }
            if ("sysquick".equals(op)) {
                return global("quick");
            }
            if ("battery".equals(op)) {
                return Reply.msg("🔋 <b>البطارية</b>\n" + BotCore.SEP + "\n" + batteryLine());
            }
            if ("storage".equals(op)) {
                return Reply.msg(storageText());
            }
            if ("network".equals(op)) {
                return Reply.msg(networkText());
            }
            if ("device".equals(op)) {
                return Reply.msg(deviceText());
            }
            if ("status".equals(op)) {
                return Reply.msg(statusText());
            }
        } catch (Throwable t) {
            return Reply.err("ما ضبطت: " + t.getClass().getSimpleName());
        }
        return null;
    }

    // ----------------------------------------------------------------- files

    private Reply listFiles(File dir) {
        if (dir == null || !dir.exists() || !dir.canRead()) {
            dir = new File("/sdcard");
        }
        if (!dir.exists() || !dir.canRead()) {
            return Reply.err("ما اقدر أقرأ الملفات — تأكد من صلاحية التخزين.");
        }
        curDir = dir;
        File[] all = dir.listFiles();
        listing.clear();
        if (all != null) {
            List<File> dirs = new ArrayList<File>();
            List<File> files = new ArrayList<File>();
            for (File f : all) {
                if (f.getName().startsWith(".")) {
                    continue;
                }
                if (f.isDirectory()) {
                    dirs.add(f);
                } else {
                    files.add(f);
                }
            }
            Comparator<File> byName = new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return a.getName().compareToIgnoreCase(b.getName());
                }
            };
            Collections.sort(dirs, byName);
            Collections.sort(files, byName);
            listing.addAll(dirs);
            listing.addAll(files);
        }
        StringBuilder t = new StringBuilder();
        t.append("📁 <b>").append(dir.getAbsolutePath()).append("</b>\n").append(BotCore.SEP).append("\n");
        t.append("📦 ").append(listing.size()).append(" عنصر — اضغط شي تنزّله\n");
        t.append("📂 المجلدات · 📄 الملفات");

        List<List<Map<String, Object>>> rows = new ArrayList<List<Map<String, Object>>>();
        List<Map<String, Object>> row = new ArrayList<Map<String, Object>>();
        int shown = 0;
        for (int i = 0; i < listing.size() && shown < 24; i++, shown++) {
            File f = listing.get(i);
            String name = f.getName();
            if (name.length() > 18) {
                name = name.substring(0, 17) + "…";
            }
            String op = (f.isDirectory() ? "f:" : "d:") + i;
            row.add(Reply.btn(f.isDirectory() ? "📂 " + name : "📄 " + name, op));
            if (row.size() == 2) {
                rows.add(row);
                row = new ArrayList<Map<String, Object>>();
            }
        }
        if (!row.isEmpty()) {
            rows.add(row);
        }
        rows.add(Reply.row("⬆️ أعلى", "fup", "🏠 /sdcard", "fhome"));
        rows.add(Reply.row("⬅️ القائمة", "panel:dev"));
        return Reply.msg(t.toString(), rows);
    }

    private Reply tapListing(String op) {
        int idx;
        try {
            idx = Integer.parseInt(op.substring(2));
        } catch (Throwable t) {
            return Reply.err("العنصر ما عاد موجود");
        }
        if (idx < 0 || idx >= listing.size()) {
            return listFiles(curDir);
        }
        File f = listing.get(idx);
        if (f.isDirectory()) {
            return listFiles(f);
        }
        if (!f.exists() || !f.canRead()) {
            return Reply.err("ما اقدر أقرأ الملف");
        }
        if (f.length() > 45L * 1024 * 1024) {
            return Reply.err("الملف كبير (" + mb(f.length()) + ") — الحد ٤٥ ميجا");
        }
        try {
            byte[] data = readAll(f);
            String kind = "doc";
            String ctype = "application/octet-stream";
            String lower = f.getName().toLowerCase(Locale.US);
            if (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")) {
                kind = "photo";
            } else if (lower.endsWith(".m4a") || lower.endsWith(".mp3") || lower.endsWith(".ogg")
                    || lower.endsWith(".amr")) {
                kind = "audio";
            }
            return Reply.file(data, f.getName(), kind,
                    "📄 " + f.getName() + "\n📦 " + mb(f.length()));
        } catch (Throwable t) {
            return Reply.err("فشل القراءة: " + t.getClass().getSimpleName());
        }
    }

    private static byte[] readAll(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[16384];
        int n;
        while ((n = in.read(b)) > 0) {
            out.write(b, 0, n);
        }
        in.close();
        return out.toByteArray();
    }

    // ---------------------------------------------------------------- camera

    // ---------------------------------------------------------------- camera

    private Reply camera(final int facing) {
        final Reply[] out = new Reply[1];
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                Reply r = null;
                try {
                    r = camera1(facing);
                } catch (Throwable ignored) {
                }
                if (r == null || r.file == null) {
                    try {
                        Reply r2 = camera2(facing);
                        if (r2 != null && r2.file != null) {
                            r = r2;
                        } else if (r == null) {
                            r = r2;
                        }
                    } catch (Throwable ignored) {
                    }
                }
                out[0] = r;
            }
        }, "zaka-cam");
        t.setDaemon(true);
        t.start();
        try {
            t.join(45000);
        } catch (InterruptedException ignored) {
        }
        Reply res = out[0];
        if (res == null) {
            return Reply.err("الكاميرا ما رجّعت صورة — تأكد إن صلاحية الكاميرا مسموحة وجرّب مرة ثانية");
        }
        return res;
    }

    private boolean hasCameraPerm() {
        if (Build.VERSION.SDK_INT < 23) {
            return true;
        }
        return ctx.checkSelfPermission("android.permission.CAMERA") == PackageManager.PERMISSION_GRANTED;
    }

    private static String camCaption(int facing) {
        return facing == 1 ? "🤳 الكاميرا الأمامية" : "📸 الكاميرا الخلفية";
    }

    /** Old camera API. Runs on a plain thread (no Looper) so the shot callback is never blocked. */
    private Reply camera1(int facing) {
        if (!hasCameraPerm()) {
            return Reply.err("ما في صلاحية كاميرا — افتح التطبيق واضغط «سماح»");
        }
        Camera cam = null;
        try {
            int n = Camera.getNumberOfCameras();
            if (n <= 0) {
                return null;
            }
            int want = facing == 1 ? Camera.CameraInfo.CAMERA_FACING_FRONT
                    : Camera.CameraInfo.CAMERA_FACING_BACK;
            int id = -1;
            Camera.CameraInfo info = new Camera.CameraInfo();
            for (int i = 0; i < n; i++) {
                Camera.getCameraInfo(i, info);
                if (info.facing == want) {
                    id = i;
                    break;
                }
            }
            if (id < 0) {
                id = 0;
            }
            cam = Camera.open(id);
            if (cam == null) {
                return null;
            }
            Camera.Parameters p = cam.getParameters();
            try {
                p.setPictureFormat(android.graphics.ImageFormat.JPEG);
                p.setJpegQuality(90);
            } catch (Throwable ignored) {
            }
            try {
                Camera.Size ps = null;
                for (Camera.Size s : p.getSupportedPictureSizes()) {
                    long px = (long) s.width * (long) s.height;
                    if (px <= 2600L * 1950L && (ps == null || px > (long) ps.width * ps.height)) {
                        ps = s;
                    }
                }
                if (ps != null) {
                    p.setPictureSize(ps.width, ps.height);
                }
            } catch (Throwable ignored) {
            }
            Camera.Size pv = null;
            try {
                for (Camera.Size s : p.getSupportedPreviewSizes()) {
                    long px = (long) s.width * (long) s.height;
                    if (px <= 1280L * 960L && (pv == null || px > (long) pv.width * pv.height)) {
                        pv = s;
                    }
                }
            } catch (Throwable ignored) {
            }
            if (pv != null) {
                try {
                    p.setPreviewSize(pv.width, pv.height);
                } catch (Throwable ignored) {
                }
            }
            try {
                List<String> modes = p.getSupportedFocusModes();
                if (modes != null && modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                    p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
                }
            } catch (Throwable ignored) {
            }
            try {
                p.setRotation(90);
            } catch (Throwable ignored) {
            }
            cam.setParameters(p);

            SurfaceTexture st = new SurfaceTexture(10);
            if (pv != null) {
                st.setDefaultBufferSize(pv.width, pv.height);
            }
            cam.setPreviewTexture(st);
            cam.startPreview();
            Thread.sleep(700);

            final byte[][] shot = new byte[1][];
            final CountDownLatch latch = new CountDownLatch(1);
            cam.takePicture(null, null, new Camera.PictureCallback() {
                @Override
                public void onPictureTaken(byte[] data, Camera camera) {
                    shot[0] = data;
                    latch.countDown();
                }
            });
            boolean ok = latch.await(18, TimeUnit.SECONDS);
            try {
                cam.stopPreview();
            } catch (Throwable ignored) {
            }
            try {
                cam.release();
            } catch (Throwable ignored) {
            }
            cam = null;
            if (ok && shot[0] != null && shot[0].length > 0) {
                return Reply.file(shot[0], "photo.jpg", "photo", camCaption(facing));
            }
            return null;
        } catch (Throwable t) {
            return null;
        } finally {
            if (cam != null) {
                try {
                    cam.release();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** Camera2 fallback for devices where the old API refuses to deliver a frame. */
    private Reply camera2(int facing) {
        if (Build.VERSION.SDK_INT < 21) {
            return Reply.err("ما قدرت أصوّر — الجهاز قديم");
        }
        if (!hasCameraPerm()) {
            return Reply.err("ما في صلاحية كاميرا — افتح التطبيق واضغط «سماح»");
        }
        android.hardware.camera2.CameraManager cm;
        android.hardware.camera2.CameraDevice dev = null;
        android.media.ImageReader reader = null;
        HandlerThread ht = null;
        try {
            cm = (android.hardware.camera2.CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            int want = facing == 1
                    ? android.hardware.camera2.CameraCharacteristics.LENS_FACING_FRONT
                    : android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK;
            String id = null;
            for (String cid : cm.getCameraIdList()) {
                Integer f = cm.getCameraCharacteristics(cid)
                        .get(android.hardware.camera2.CameraCharacteristics.LENS_FACING);
                if (f != null && f.intValue() == want) {
                    id = cid;
                    break;
                }
            }
            if (id == null) {
                return Reply.err("ما لقيت هالكاميرا على الجهاز");
            }
            ht = new HandlerThread("zaka-cam2");
            ht.start();
            final Handler h = new Handler(ht.getLooper());
            reader = android.media.ImageReader.newInstance(1280, 960,
                    android.graphics.ImageFormat.JPEG, 2);
            final byte[][] shot = new byte[1][];
            final CountDownLatch frame = new CountDownLatch(1);
            reader.setOnImageAvailableListener(new android.media.ImageReader.OnImageAvailableListener() {
                @Override
                public void onImageAvailable(android.media.ImageReader r) {
                    android.media.Image img = null;
                    try {
                        img = r.acquireNextImage();
                        java.nio.ByteBuffer buf = img.getPlanes()[0].getBuffer();
                        byte[] d = new byte[buf.remaining()];
                        buf.get(d);
                        shot[0] = d;
                    } catch (Throwable ignored) {
                    } finally {
                        if (img != null) {
                            try {
                                img.close();
                            } catch (Throwable ignored) {
                            }
                        }
                        frame.countDown();
                    }
                }
            }, h);

            final android.hardware.camera2.CameraDevice[] holder =
                    new android.hardware.camera2.CameraDevice[1];
            final CountDownLatch opened = new CountDownLatch(1);
            cm.openCamera(id, new android.hardware.camera2.CameraDevice.StateCallback() {
                @Override
                public void onOpened(android.hardware.camera2.CameraDevice c) {
                    holder[0] = c;
                    opened.countDown();
                }

                @Override
                public void onDisconnected(android.hardware.camera2.CameraDevice c) {
                    try {
                        c.close();
                    } catch (Throwable ignored) {
                    }
                    opened.countDown();
                }

                @Override
                public void onError(android.hardware.camera2.CameraDevice c, int e) {
                    try {
                        c.close();
                    } catch (Throwable ignored) {
                    }
                    opened.countDown();
                }
            }, h);
            if (!opened.await(10, TimeUnit.SECONDS) || holder[0] == null) {
                return Reply.err("الكاميرا مشغولة أو ممنوعة — سكّر أي تطبيق كاميرا ثاني وجرّب");
            }
            dev = holder[0];
            final android.hardware.camera2.CameraDevice device = dev;
            final android.media.ImageReader rd = reader;
            final CountDownLatch ready = new CountDownLatch(1);
            device.createCaptureSession(java.util.Collections.singletonList(rd.getSurface()),
                    new android.hardware.camera2.CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(android.hardware.camera2.CameraCaptureSession s) {
                            try {
                                android.hardware.camera2.CaptureRequest.Builder b =
                                        device.createCaptureRequest(
                                                android.hardware.camera2.CameraDevice.TEMPLATE_STILL_CAPTURE);
                                b.addTarget(rd.getSurface());
                                b.set(android.hardware.camera2.CaptureRequest.JPEG_ORIENTATION,
                                        Integer.valueOf(90));
                                s.capture(b.build(), null, null);
                            } catch (Throwable ignored) {
                            }
                            ready.countDown();
                        }

                        @Override
                        public void onConfigureFailed(android.hardware.camera2.CameraCaptureSession s) {
                            ready.countDown();
                        }
                    }, h);
            ready.await(8, TimeUnit.SECONDS);
            boolean ok = frame.await(15, TimeUnit.SECONDS);
            if (ok && shot[0] != null && shot[0].length > 0) {
                return Reply.file(shot[0], "photo.jpg", "photo", camCaption(facing));
            }
            return Reply.err("الكاميرا ما رجّعت صورة — جرّب مرة ثانية");
        } catch (Throwable t) {
            return Reply.err("الكاميرا ما اشتغلت (" + t.getClass().getSimpleName() + ")");
        } finally {
            try {
                if (dev != null) {
                    dev.close();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (reader != null) {
                    reader.close();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (ht != null) {
                    ht.quitSafely();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private Reply torch() {
        try {
            if (!torchOn) {
                torchCam = Camera.open(0);
                Camera.Parameters p = torchCam.getParameters();
                p.setFlashMode(Camera.Parameters.FLASH_MODE_TORCH);
                torchCam.setParameters(p);
                torchCam.setPreviewTexture(new SurfaceTexture(10));
                torchCam.startPreview();
                torchOn = true;
                return Reply.msg("🔦 الفلاش: شغّال");
            }
            try {
                Camera.Parameters p = torchCam.getParameters();
                p.setFlashMode(Camera.Parameters.FLASH_MODE_OFF);
                torchCam.setParameters(p);
                torchCam.stopPreview();
                torchCam.release();
            } catch (Throwable ignored) {
            }
            torchCam = null;
            torchOn = false;
            return Reply.msg("🔦 الفلاش: مطفى");
        } catch (Throwable t) {
            torchOn = false;
            torchCam = null;
            return Reply.err("الفلاش ما اشتغل على هالجهاز");
        }
    }

    // --------------------------------------------------------------- record

    private Reply recStart(final long chat, final int seconds) {
        if (recording) {
            return Reply.err("في تسجيل شغّال — اضغط إيقاف أول");
        }
        try {
            File dir = ctx.getExternalCacheDir();
            if (dir == null) {
                dir = ctx.getCacheDir();
            }
            recFile = new File(dir, "rec_" + System.currentTimeMillis() + ".m4a");
            MediaRecorder r = new MediaRecorder();
            r.setAudioSource(MediaRecorder.AudioSource.MIC);
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            r.setAudioSamplingRate(44100);
            r.setAudioEncodingBitRate(96000);
            r.setOutputFile(recFile.getAbsolutePath());
            r.prepare();
            r.start();
            rec = r;
            recording = true;
            recStarted = System.currentTimeMillis();

            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Thread.sleep(seconds * 1000L);
                    } catch (InterruptedException ignored) {
                    }
                    if (recording) {
                        Reply out = recStop();
                        if (out != null) {
                            sender.push(chat, out);
                        }
                    }
                }
            });
            t.setDaemon(true);
            t.start();
            return Reply.msg("🎙️ أسجّل الحين… " + seconds + " ثواني ويوصلك الصوت");
        } catch (Throwable t) {
            recording = false;
            return Reply.err("التسجيل ما اشتغل — تأكد من صلاحية المايك");
        }
    }

    private Reply recStop() {
        if (!recording || rec == null) {
            return Reply.err("ما في تسجيل شغّال");
        }
        long secs = Math.max(1, (System.currentTimeMillis() - recStarted) / 1000);
        try {
            rec.stop();
        } catch (Throwable ignored) {
        }
        try {
            rec.release();
        } catch (Throwable ignored) {
        }
        rec = null;
        recording = false;
        try {
            if (recFile != null && recFile.exists() && recFile.length() > 0) {
                byte[] data = readAll(recFile);
                String name = "voice_" + secs + "s.m4a";
                recFile.delete();
                return Reply.file(data, name, "audio", "🎙️ تسجيل " + secs + " ثانية");
            }
        } catch (Throwable ignored) {
        }
        return Reply.err("التسجيل طلع فاضي");
    }

    // ------------------------------------------------------------------ sms

    private Reply smsList() {
        if (Build.VERSION.SDK_INT >= 23
                && ctx.checkSelfPermission("android.permission.READ_SMS")
                != PackageManager.PERMISSION_GRANTED) {
            return Reply.err("ما في صلاحية قراءة الرسائل");
        }
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(Uri.parse("content://sms/inbox"),
                    new String[]{"address", "body", "date"}, null, null, "date DESC");
            StringBuilder t = new StringBuilder();
            t.append("📥 <b>آخر الرسائل</b>\n").append(BotCore.SEP).append("\n");
            int n = 0;
            if (c != null) {
                while (c.moveToNext() && n < 12) {
                    String from = c.getString(0);
                    String body = c.getString(1);
                    long when = c.getLong(2);
                    if (body != null && body.length() > 160) {
                        body = body.substring(0, 160) + "…";
                    }
                    t.append("\n👤 <b>").append(esc(from)).append("</b> ")
                            .append(DateFormat.format("dd/MM HH:mm", new Date(when))).append("\n")
                            .append(esc(body)).append("\n");
                    n++;
                }
            }
            if (n == 0) {
                t.append("\nما في رسائل.");
            }
            return Reply.msg(t.toString());
        } catch (Throwable t) {
            return Reply.err("ما قدرت أقرأ الرسائل");
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    private Reply smsSend(String[] args) {
        if (args == null || args.length < 2) {
            return Reply.err("ناقص رقم أو نص");
        }
        try {
            SmsManager sm;
            if (Build.VERSION.SDK_INT >= 31) {
                sm = ctx.getSystemService(SmsManager.class);
            } else {
                sm = SmsManager.getDefault();
            }
            if (sm == null) {
                return Reply.err("الجهاز ما يدعم إرسال الرسائل");
            }
            List<String> parts = sm.divideMessage(args[1]);
            sm.sendMultipartTextMessage(args[0], null,
                    new ArrayList<String>(parts), null, null);
            return Reply.msg("📤 انرسلت الرسالة إلى <b>" + esc(args[0]) + "</b>");
        } catch (Throwable t) {
            return Reply.err("فشل الإرسال: " + t.getClass().getSimpleName());
        }
    }

    private Reply contacts() {
        if (Build.VERSION.SDK_INT >= 23
                && ctx.checkSelfPermission("android.permission.READ_CONTACTS")
                != PackageManager.PERMISSION_GRANTED) {
            return Reply.err("ما في صلاحية جهات الاتصال");
        }
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                            ContactsContract.CommonDataKinds.Phone.NUMBER},
                    null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC");
            StringBuilder t = new StringBuilder();
            t.append("📇 <b>جهات الاتصال</b>\n").append(BotCore.SEP).append("\n");
            int n = 0;
            if (c != null) {
                while (c.moveToNext() && n < 30) {
                    t.append("\n👤 ").append(esc(c.getString(0)))
                            .append(" — <code>").append(esc(c.getString(1))).append("</code>");
                    n++;
                }
            }
            if (n == 0) {
                t.append("\nما في جهات.");
            }
            return Reply.msg(t.toString());
        } catch (Throwable t) {
            return Reply.err("ما قدرت أقرأ الجهات");
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    private Reply calls() {
        if (Build.VERSION.SDK_INT >= 23
                && ctx.checkSelfPermission("android.permission.READ_CALL_LOG")
                != PackageManager.PERMISSION_GRANTED) {
            return Reply.err("ما في صلاحية سجل المكالمات");
        }
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(CallLog.Calls.CONTENT_URI,
                    new String[]{CallLog.Calls.NUMBER, CallLog.Calls.TYPE,
                            CallLog.Calls.DURATION, CallLog.Calls.DATE},
                    null, null, CallLog.Calls.DATE + " DESC");
            StringBuilder t = new StringBuilder();
            t.append("📞 <b>آخر المكالمات</b>\n").append(BotCore.SEP).append("\n");
            int n = 0;
            if (c != null) {
                while (c.moveToNext() && n < 12) {
                    int type = c.getInt(1);
                    String icon = type == CallLog.Calls.INCOMING_TYPE ? "📥"
                            : type == CallLog.Calls.MISSED_TYPE ? "❌" : "📤";
                    t.append("\n").append(icon).append(" <code>").append(esc(c.getString(0)))
                            .append("</code> · ").append(c.getLong(2)).append("ث · ")
                            .append(DateFormat.format("dd/MM HH:mm", new Date(c.getLong(3))));
                    n++;
                }
            }
            if (n == 0) {
                t.append("\nما في مكالمات.");
            }
            return Reply.msg(t.toString());
        } catch (Throwable t) {
            return Reply.err("ما قدرت أقرأ سجل المكالمات");
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    // ------------------------------------------------------ http / gallery / wall

    private static byte[] httpGet(String u) throws Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new java.net.URL(u).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android)");
            int code = c.getResponseCode();
            String loc = c.getHeaderField("Location");
            if (loc != null && loc.length() > 0 && (code == 301 || code == 302 || code == 303
                    || code == 307 || code == 308)) {
                String next = loc.startsWith("http") ? loc
                        : new java.net.URL(new java.net.URL(u), loc).toString();
                c.disconnect();
                c = (HttpURLConnection) new java.net.URL(next).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(20000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android)");
                code = c.getResponseCode();
            }
            if (code < 200 || code >= 300) {
                return null;
            }
            java.io.InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 30L * 1024 * 1024) {
                    break;
                }
                out.write(buf, 0, n);
            }
            in.close();
            return out.toByteArray();
        } finally {
            if (c != null) {
                try {
                    c.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private Reply galleryLast() {
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME},
                    null, null, MediaStore.Images.Media.DATE_ADDED + " DESC");
            if (c == null || !c.moveToFirst()) {
                return Reply.err("ما في صور في المعرض");
            }
            long id = c.getLong(0);
            String name = c.getString(1);
            Uri uri = Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    String.valueOf(id));
            c.close();
            c = null;
            java.io.InputStream in = ctx.getContentResolver().openInputStream(uri);
            if (in == null) {
                return Reply.err("ما قدرت أفتح الصورة");
            }
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
            }
            in.close();
            byte[] data = bo.toByteArray();
            Bitmap bmp = android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length);
            if (bmp != null) {
                ByteArrayOutputStream jp = new ByteArrayOutputStream();
                bmp.compress(Bitmap.CompressFormat.JPEG, 88, jp);
                data = jp.toByteArray();
            }
            String cap = "🖼️ آخر صورة بالمعرض" + (name != null && name.length() > 0
                    ? " — <code>" + esc(name) + "</code>" : "");
            return Reply.file(data, "last.jpg", "photo", cap);
        } catch (Throwable t) {
            return Reply.err("ما قدرت أقرأ المعرض");
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    private Reply photoUrl(String[] args) {
        if (args == null || args.length == 0 || args[0].trim().length() == 0) {
            return Reply.err("أرسل رابط الصورة");
        }
        String u = args[0].trim();
        if (!u.startsWith("http")) {
            u = "https://" + u;
        }
        try {
            byte[] data = httpGet(u);
            if (data == null || data.length == 0) {
                return Reply.err("ما قدرت أنزّل الصورة من الرابط");
            }
            Bitmap bmp = android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length);
            if (bmp == null) {
                return Reply.err("الرابط ما رجّع صورة صالحة");
            }
            ByteArrayOutputStream jp = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, 88, jp);
            return Reply.file(jp.toByteArray(), "image.jpg", "photo", "🖼️ الصورة جاهزة");
        } catch (Throwable t) {
            return Reply.err("ما قدرت أنزّل الصورة");
        }
    }

    private Reply wallpaper(String[] args) {
        if (args == null || args.length == 0 || args[0].trim().length() == 0) {
            return Reply.err("أرسل رابط صورة أو لون مثل #12203A");
        }
        String v = args[0].trim();
        try {
            Bitmap bmp;
            if (v.startsWith("#")) {
                int color = PdfReport.accentOf(v);
                int w = 1080;
                int h = 1920;
                bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
                cv.drawColor(color);
                android.graphics.Paint p = new android.graphics.Paint();
                p.setShader(new android.graphics.LinearGradient(0, 0, 0, h, color,
                        darken(color), android.graphics.Shader.TileMode.CLAMP));
                cv.drawPaint(p);
            } else {
                String u = v;
                if (!u.startsWith("http")) {
                    u = "https://" + u;
                }
                byte[] data = httpGet(u);
                if (data == null || data.length == 0) {
                    return Reply.err("ما قدرت أنزّل الصورة");
                }
                bmp = android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length);
                if (bmp == null) {
                    return Reply.err("الرابط ما رجّع صورة صالحة");
                }
            }
            android.app.WallpaperManager wm = android.app.WallpaperManager.getInstance(ctx);
            wm.setBitmap(bmp);
            return Reply.msg("🏞️ <b>تغيّرت خلفية الجهاز</b> ✅");
        } catch (Throwable t) {
            return Reply.err("ما قدرت أغير الخلفية — جرّب صورة أصغر");
        }
    }

    private static int darken(int color) {
        int r = (int) (((color >> 16) & 0xFF) * 0.55f);
        int g = (int) (((color >> 8) & 0xFF) * 0.55f);
        int b = (int) ((color & 0xFF) * 0.55f);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    // ------------------------------------------------------------- pdf reports

    private Reply smsPdf() {
        if (Build.VERSION.SDK_INT >= 23
                && ctx.checkSelfPermission("android.permission.READ_SMS")
                != PackageManager.PERMISSION_GRANTED) {
            return Reply.err("ما في صلاحية قراءة الرسائل");
        }
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(Uri.parse("content://sms/"),
                    new String[]{"address", "body", "date", "type"},
                    null, null, "date DESC");
            List<PdfReport.Section> secs = new ArrayList<PdfReport.Section>();
            PdfReport.Section cur = null;
            String curDay = "";
            int n = 0;
            if (c != null) {
                while (c.moveToNext() && n < 300) {
                    String from = c.getString(0);
                    String body = c.getString(1);
                    long when = c.getLong(2);
                    int type = c.getInt(3);
                    if (from == null) {
                        from = "";
                    }
                    if (body == null) {
                        body = "";
                    }
                    String day = DateFormat.format("yyyy/MM/dd", new Date(when)).toString();
                    if (!day.equals(curDay)) {
                        curDay = day;
                        cur = new PdfReport.Section("📅 " + day, null);
                        secs.add(cur);
                    }
                    String icon = type == 1 ? "📥" : "📤";
                    cur.add(icon + " " + from, body, DateFormat.format("HH:mm", new Date(when)).toString());
                    n++;
                }
            }
            if (n == 0) {
                return Reply.msg("📭 ما في رسائل أسوي منها تقرير.");
            }
            AppCfg cfg = AppCfg.load(ctx);
            byte[] pdf = PdfReport.build(cfg.name, "تقرير الرسائل النصية", cfg.theme, secs);
            return Reply.file(pdf, "sms-report.pdf", "doc",
                    "📄 <b>تقرير الرسائل</b> — " + n + " رسالة\n" + BotCore.SEP + "\nمرتّب حسب اليوم.");
        } catch (Throwable t) {
            return Reply.err("ما قدرت أسوي تقرير الرسائل");
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    private Reply contactsPdf() {
        if (Build.VERSION.SDK_INT >= 23
                && ctx.checkSelfPermission("android.permission.READ_CONTACTS")
                != PackageManager.PERMISSION_GRANTED) {
            return Reply.err("ما في صلاحية جهات الاتصال");
        }
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                            ContactsContract.CommonDataKinds.Phone.NUMBER},
                    null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC");
            List<PdfReport.Section> secs = new ArrayList<PdfReport.Section>();
            PdfReport.Section cur = null;
            String curLetter = "";
            int n = 0;
            if (c != null) {
                while (c.moveToNext() && n < 2000) {
                    String name = c.getString(0);
                    String num = c.getString(1);
                    if (name == null || name.trim().length() == 0) {
                        name = "بدون اسم";
                    }
                    if (num == null) {
                        num = "";
                    }
                    name = name.trim();
                    String letter = name.substring(0, 1).toUpperCase();
                    if (!letter.equals(curLetter)) {
                        curLetter = letter;
                        cur = new PdfReport.Section("🔤 " + letter, null);
                        secs.add(cur);
                    }
                    cur.add("👤 " + name, num, "");
                    n++;
                }
            }
            if (n == 0) {
                return Reply.msg("📇 ما في جهات اتصال أسوي منها تقرير.");
            }
            AppCfg cfg = AppCfg.load(ctx);
            byte[] pdf = PdfReport.build(cfg.name, "تقرير جهات الاتصال", cfg.theme, secs);
            return Reply.file(pdf, "contacts-report.pdf", "doc",
                    "📄 <b>تقرير جهات الاتصال</b> — " + n + " جهة\n" + BotCore.SEP + "\nمرتّب أبجدياً حسب الاسم.");
        } catch (Throwable t) {
            return Reply.err("ما قدرت أسوي تقرير الجهات");
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    private Reply callsPdf() {
        if (Build.VERSION.SDK_INT >= 23
                && ctx.checkSelfPermission("android.permission.READ_CALL_LOG")
                != PackageManager.PERMISSION_GRANTED) {
            return Reply.err("ما في صلاحية سجل المكالمات");
        }
        Cursor c = null;
        try {
            c = ctx.getContentResolver().query(CallLog.Calls.CONTENT_URI,
                    new String[]{CallLog.Calls.NUMBER, CallLog.Calls.TYPE,
                            CallLog.Calls.DURATION, CallLog.Calls.DATE},
                    null, null, CallLog.Calls.DATE + " DESC");
            List<PdfReport.Section> secs = new ArrayList<PdfReport.Section>();
            PdfReport.Section cur = null;
            String curDay = "";
            int n = 0;
            if (c != null) {
                while (c.moveToNext() && n < 300) {
                    String num = c.getString(0);
                    int type = c.getInt(1);
                    long dur = c.getLong(2);
                    long when = c.getLong(3);
                    if (num == null || num.length() == 0) {
                        num = "رقم مخفي";
                    }
                    String day = DateFormat.format("yyyy/MM/dd", new Date(when)).toString();
                    if (!day.equals(curDay)) {
                        curDay = day;
                        cur = new PdfReport.Section("📅 " + day, null);
                        secs.add(cur);
                    }
                    String label = type == CallLog.Calls.INCOMING_TYPE ? "📥 وارد"
                            : type == CallLog.Calls.MISSED_TYPE ? "❌ فائت"
                            : type == CallLog.Calls.OUTGOING_TYPE ? "📤 صادر" : "📞";
                    String meta = DateFormat.format("HH:mm", new Date(when)).toString()
                            + " · " + dur + " ث";
                    cur.add(label + " " + num, "", meta);
                    n++;
                }
            }
            if (n == 0) {
                return Reply.msg("📞 ما في مكالمات أسوي منها تقرير.");
            }
            AppCfg cfg = AppCfg.load(ctx);
            byte[] pdf = PdfReport.build(cfg.name, "تقرير سجل المكالمات", cfg.theme, secs);
            return Reply.file(pdf, "calls-report.pdf", "doc",
                    "📄 <b>تقرير المكالمات</b> — " + n + " مكالمة\n" + BotCore.SEP + "\nمرتّب حسب اليوم.");
        } catch (Throwable t) {
            return Reply.err("ما قدرت أسوي تقرير المكالمات");
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    private Reply dial(String[] args) {
        if (args == null || args.length == 0 || args[0].trim().length() < 3) {
            return Reply.err("الرقم غير صحيح");
        }
        final String num = args[0].trim().replace(" ", "");
        boolean canCall = true;
        try {
            if (Build.VERSION.SDK_INT >= 23
                    && ctx.checkSelfPermission("android.permission.CALL_PHONE")
                    != PackageManager.PERMISSION_GRANTED) {
                canCall = false;
            }
        } catch (Throwable ignored) {
        }
        try {
            if (canCall) {
                Intent i = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(num)));
                String e = Bg.launch(ctx, i);
                if (e == null) {
                    return Reply.msg("📞 أتصل الحين على " + esc(num));
                }
            }
            // fallback: open the dialer with the number typed in
            Intent d = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(num)));
            String e2 = Bg.launch(ctx, d);
            if (e2 == null) {
                return Reply.msg("📞 فتحت لوحة الاتصال بالرقم " + esc(num)
                        + (canCall ? "" : "\n(ما في صلاحية اتصال — اضغط اتصال)"));
            }
            return Reply.err(e2);
        } catch (Throwable t) {
            return Reply.err("ما قدرت أتصل — تأكد من صلاحية الاتصال");
        }
    }

    // ------------------------------------------------------------- location

    private Reply location() {
        try {
            LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            Location best = null;
            for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                try {
                    Location l = lm.getLastKnownLocation(p);
                    if (l != null && (best == null || l.getTime() > best.getTime())) {
                        best = l;
                    }
                } catch (Throwable ignored) {
                }
            }
            if (best == null) {
                best = waitFix(lm);
            }
            if (best == null) {
                return Reply.err("ما لقيت موقع — شغّل GPS وجرّب");
            }
            String t = "📍 <b>الموقع</b>\n" + BotCore.SEP + "\n"
                    + "خط العرض: <code>" + best.getLatitude() + "</code>\n"
                    + "خط الطول: <code>" + best.getLongitude() + "</code>\n"
                    + "الدقة: " + Math.round(best.getAccuracy()) + " م\n"
                    + "وقت: " + DateFormat.format("dd/MM HH:mm", new Date(best.getTime())) + "\n\n"
                    + "🗺 <a href=\"https://maps.google.com/?q=" + best.getLatitude() + ","
                    + best.getLongitude() + "\">افتح الخريطة</a>";
            return Reply.msg(t);
        } catch (Throwable t) {
            return Reply.err("ما قدرت أحدد الموقع");
        }
    }

    private Location waitFix(LocationManager lm) {
        final CountDownLatch latch = new CountDownLatch(1);
        final Location[] out = new Location[1];
        LocationListener lis = new LocationListener() {
            @Override
            public void onLocationChanged(Location l) {
                out[0] = l;
                latch.countDown();
            }

            @Override
            public void onStatusChanged(String p, int s, Bundle b) {
            }

            @Override
            public void onProviderEnabled(String p) {
            }

            @Override
            public void onProviderDisabled(String p) {
            }
        };
        try {
            Looper lo = ctx.getMainLooper();
            lm.requestSingleUpdate(LocationManager.NETWORK_PROVIDER, lis, lo);
            lm.requestSingleUpdate(LocationManager.GPS_PROVIDER, lis, lo);
        } catch (Throwable ignored) {
        }
        try {
            latch.await(12, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
        try {
            lm.removeUpdates(lis);
        } catch (Throwable ignored) {
        }
        return out[0];
    }

    // ----------------------------------------------------------------- misc

    private Reply apps() {
        try {
            PackageManager pm = ctx.getPackageManager();
            List<ApplicationInfo> all = pm.getInstalledApplications(0);
            StringBuilder t = new StringBuilder();
            t.append("📱 <b>التطبيقات المثبتة</b>\n").append(BotCore.SEP).append("\n");
            int n = 0;
            for (ApplicationInfo ai : all) {
                boolean system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                if (system) {
                    continue;
                }
                if (n >= 30) {
                    break;
                }
                t.append("\n• ").append(esc(String.valueOf(pm.getApplicationLabel(ai))))
                        .append(" — <code>").append(ai.packageName).append("</code>");
                n++;
            }
            if (n == 0) {
                t.append("\nما لقيت تطبيقات.");
            }
            return Reply.msg(t.toString());
        } catch (Throwable t) {
            return Reply.err("ما قدرت أسرد التطبيقات");
        }
    }

    private Reply openApp(String[] args) {
        if (args == null || args.length == 0 || args[0].trim().isEmpty()) {
            return Reply.err("أرسل اسم أو حزمة التطبيق");
        }
        String q = args[0].trim();
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent i = pm.getLaunchIntentForPackage(q);
            if (i == null) {
                for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                    String label = String.valueOf(pm.getApplicationLabel(ai));
                    if (label.equalsIgnoreCase(q) || label.contains(q)) {
                        i = pm.getLaunchIntentForPackage(ai.packageName);
                        if (i != null) {
                            break;
                        }
                    }
                }
            }
            if (i == null) {
                return Reply.err("ما لقيت هالتطبيق");
            }
            String e = Bg.launch(ctx, i);
            if (e != null) {
                return Reply.err(e);
            }
            return Reply.msg("📱 فتحت التطبيق: " + esc(q));
        } catch (Throwable t) {
            return Reply.err("ما قدرت أفتح التطبيق");
        }
    }

    // --------------------------------------------------- phone controls

    private Reply openLink(String[] args) {
        if (args == null || args.length == 0 || args[0].trim().length() == 0) {
            return Reply.err("أرسل الرابط أول");
        }
        String u = args[0].trim();
        if (!u.matches("(?i)^[a-z]+://.*") && !u.matches("(?i)^(mailto|tel):.*")) {
            u = "https://" + u;
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(u));
            String e = Bg.launch(ctx, i);
            if (e != null) {
                return Reply.err(e);
            }
            return Reply.msg("🔗 فتحت الرابط:\n" + esc(u));
        } catch (Throwable t) {
            return Reply.err("ما قدرت أفتح الرابط");
        }
    }

    private Reply volume(int dir) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            int stream = AudioManager.STREAM_MUSIC;
            int cur = am.getStreamVolume(stream);
            int max = am.getStreamMaxVolume(stream);
            int step = Math.max(1, Math.round(max / 15f));
            int next = Math.max(0, Math.min(max, cur + dir * step));
            am.setStreamVolume(stream, next, 0);
            int pct = max > 0 ? Math.round(next * 100f / max) : 0;
            return Reply.msg((dir > 0 ? "🔊 رفعت الصوت" : "🔉 خفّضت الصوت")
                    + " — " + pct + "%");
        } catch (Throwable t) {
            return Reply.err("ما قدرت أتحكم بالصوت");
        }
    }

    private Reply mute() {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
            try {
                am.setRingerMode(AudioManager.RINGER_MODE_SILENT);
            } catch (Throwable ignored) {
            }
            return Reply.msg("🔇 كتمت الصوت (الموسيقى 0/" + max + ")");
        } catch (Throwable t) {
            return Reply.err("ما قدرت أكتم الصوت");
        }
    }

    private Reply ringMode() {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            try {
                am.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
            } catch (Throwable ignored) {
            }
            int max = am.getStreamMaxVolume(AudioManager.STREAM_RING);
            try {
                am.setStreamVolume(AudioManager.STREAM_RING, max, 0);
            } catch (Throwable ignored) {
            }
            return Reply.msg("🔔 رجّعت وضع الرنين");
        } catch (Throwable t) {
            return Reply.err("ما قدرت أرجّع الرنين");
        }
    }

    @SuppressWarnings("deprecation")
    private Reply brightness(int delta) {
        try {
            if (Build.VERSION.SDK_INT >= 23
                    && !android.provider.Settings.System.canWrite(ctx)) {
                return Reply.err("لازم تسمح بـ«تعديل إعدادات النظام» من التطبيق أول");
            }
            android.content.ContentResolver cr = ctx.getContentResolver();
            int cur = 128;
            try {
                cur = android.provider.Settings.System.getInt(cr,
                        android.provider.Settings.System.SCREEN_BRIGHTNESS, 128);
            } catch (Throwable ignored) {
            }
            int next = Math.max(1, Math.min(255, cur + delta));
            try {
                android.provider.Settings.System.putInt(cr,
                        android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE, 0);
            } catch (Throwable ignored) {
            }
            android.provider.Settings.System.putInt(cr,
                    android.provider.Settings.System.SCREEN_BRIGHTNESS, next);
            int pct = Math.round(next * 100f / 255f);
            return Reply.msg((delta > 0 ? "☀️ رفعت السطوع" : "🌙 خفّضت السطوع")
                    + " — " + pct + "%");
        } catch (Throwable t) {
            return Reply.err("ما قدرت أعدّل السطوع");
        }
    }

    @SuppressWarnings("deprecation")
    private Reply vibrate() {
        try {
            android.os.Vibrator v = (android.os.Vibrator)
                    ctx.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null) {
                return Reply.err("الجهاز ما فيه اهتزاز");
            }
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(android.os.VibrationEffect.createOneShot(900,
                        android.os.VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                v.vibrate(900);
            }
            return Reply.msg("📳 اهتز الجهاز");
        } catch (Throwable t) {
            return Reply.err("ما قدرت أرجّف الجهاز");
        }
    }

    @SuppressWarnings("deprecation")
    private Reply wifiInfo() {
        StringBuilder t = new StringBuilder();
        t.append("📶 <b>الواي فاي</b>\n").append(BotCore.SEP).append("\n");
        try {
            WifiManager wm = (WifiManager) ctx.getApplicationContext()
                    .getSystemService(Context.WIFI_SERVICE);
            boolean on = wm.isWifiEnabled();
            t.append("الحالة: ").append(on ? "مفتوح ✅" : "مسكّر ❌").append("\n");
            if (on) {
                android.net.wifi.WifiInfo wi = wm.getConnectionInfo();
                if (wi != null) {
                    String ssid = wi.getSSID();
                    if (ssid != null) {
                        ssid = ssid.replace("\"", "");
                        t.append("الشبكة: <code>").append(esc(ssid)).append("</code>\n");
                    }
                    int ip = wi.getIpAddress();
                    if (ip != 0) {
                        t.append("IP: <code>").append((ip & 0xFF) + "." + ((ip >> 8) & 0xFF)
                                + "." + ((ip >> 16) & 0xFF) + "." + ((ip >> 24) & 0xFF))
                                .append("</code>\n");
                    }
                    t.append("القوة: ").append(wi.getRssi()).append(" dBm\n");
                    t.append("السرعة: ").append(wi.getLinkSpeed()).append(" Mbps");
                }
            }
        } catch (Throwable t2) {
            t.append("ما قدرت أقرأ معلومات الواي فاي");
        }
        return Reply.msg(t.toString());
    }

    private Reply openSettings() {
        try {
            Intent i = new Intent(android.provider.Settings.ACTION_SETTINGS);
            String e = Bg.launch(ctx, i);
            if (e != null) {
                return Reply.err(e);
            }
            return Reply.msg("⚙️ فتحت إعدادات الجهاز");
        } catch (Throwable t) {
            return Reply.err("ما قدرت أفتح الإعدادات");
        }
    }

    private Reply global(String name) {
        ZakaAccess a = ZakaAccess.get();
        if (a == null) {
            return Reply.err("شغّل خدمة «إمكانية الوصول» للتطبيق من إعدادات الجهاز أول");
        }
        try {
            boolean ok = a.global(name);
            if (!ok) {
                return Reply.err("ما قدرت أرسل الأمر للجهاز");
            }
            if ("home".equals(name)) {
                return Reply.msg("🏠 رجعت لسطح المكتب");
            }
            if ("recents".equals(name)) {
                return Reply.msg("🔄 فتحت التطبيقات الأخيرة");
            }
            if ("notifications".equals(name)) {
                return Reply.msg("🔔 نزّلت شريط الإشعارات");
            }
            if ("quick".equals(name)) {
                return Reply.msg("⚡ فتحت الإعدادات السريعة");
            }
            return Reply.msg("⬅️ رجعت خطوة للخلف");
        } catch (Throwable t) {
            return Reply.err("ما قدرت أنفّذ أمر الجهاز");
        }
    }

    private Reply clipGet() {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData d = cm.getPrimaryClip();
            if (d == null || d.getItemCount() == 0) {
                return Reply.msg("📋 الحافظة فاضية");
            }
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < d.getItemCount() && i < 5; i++) {
                CharSequence cs = d.getItemAt(i).coerceToText(ctx);
                if (cs != null) {
                    b.append(cs);
                }
            }
            String s = b.toString();
            if (s.length() > 3500) {
                s = s.substring(0, 3500) + "…";
            }
            return Reply.msg("📋 <b>الحافظة</b>\n" + BotCore.SEP + "\n<code>" + esc(s) + "</code>");
        } catch (Throwable t) {
            return Reply.err("ما قدرت أقرأ الحافظة");
        }
    }

    private Reply clipSet(String[] args) {
        if (args == null || args.length == 0) {
            return Reply.err("أرسل النص أول");
        }
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("zaka", args[0]));
            return Reply.msg("📝 انحفظ في الحافظة");
        } catch (Throwable t) {
            return Reply.err("ما قدرت أكتب في الحافظة");
        }
    }

    private Reply ring() {
        try {
            if (ringtone != null && ringtone.isPlaying()) {
                ringtone.stop();
                ringtone = null;
                return Reply.msg("🔇 وقفت الرنة");
            }
            Uri u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            ringtone = RingtoneManager.getRingtone(ctx, u);
            ringtone.play();
            final Ringtone r = ringtone;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Thread.sleep(15000);
                    } catch (InterruptedException ignored) {
                    }
                    try {
                        if (r.isPlaying()) {
                            r.stop();
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }).start();
            return Reply.msg("🔊 شغّلت رنة الجهاز (١٥ ثانية) — اضغط الزر مرة ثانية توقفها");
        } catch (Throwable t) {
            return Reply.err("ما قدرت أشغل الرنة");
        }
    }

    private Reply speak(String[] args) {
        if (args == null || args.length == 0) {
            return Reply.err("أرسل النص أول");
        }
        final String text = args[0];
        try {
            final CountDownLatch ready = new CountDownLatch(1);
            final TextToSpeech tts = new TextToSpeech(ctx, new TextToSpeech.OnInitListener() {
                @Override
                public void onInit(int status) {
                    ready.countDown();
                }
            });
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        ready.await(6, TimeUnit.SECONDS);
                        tts.setLanguage(new Locale("ar"));
                        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null);
                        Thread.sleep(Math.min(20000, 4000 + text.length() * 90L));
                        tts.shutdown();
                    } catch (Throwable ignored) {
                    }
                }
            }).start();
            return Reply.msg("🗣️ أنطق النص الحين");
        } catch (Throwable t) {
            return Reply.err("ما قدرت أنطق — يمكن ما في محرك نطق");
        }
    }

    // ------------------------------------------------------------- info bits

    static String uptime() {
        long ms = SystemClock.elapsedRealtime();
        long h = ms / 3600000L;
        long m = (ms / 60000L) % 60;
        return h + " س " + m + " د";
    }

    static String batteryLine() {
        try {
            BatteryManager bm = (BatteryManager) ctxOf().getSystemService(Context.BATTERY_SERVICE);
            int level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            Intent i = ctxOf().registerReceiver(null,
                    new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int temp = i == null ? 0 : i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
            int st = i == null ? 0 : i.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
            String status = st == BatteryManager.BATTERY_STATUS_CHARGING ? "يشحن ⚡"
                    : st == BatteryManager.BATTERY_STATUS_FULL ? "ممتلئة ✅" : "على البطارية";
            return level + "% · " + status + " · " + (temp / 10.0) + "°";
        } catch (Throwable t) {
            return "غير متاح";
        }
    }

    private static Context CTX_REF;

    /** Called once so static helpers know the app context. */
    public static void init(Context c) {
        CTX_REF = c.getApplicationContext();
    }

    private static Context ctxOf() {
        return CTX_REF;
    }

    private String storageText() {
        try {
            StatFs in = new StatFs(Environment.getDataDirectory().getPath());
            double freeGb = in.getAvailableBytes() / 1073741824.0;
            double totalGb = in.getTotalBytes() / 1073741824.0;
            StringBuilder t = new StringBuilder();
            t.append("💾 <b>التخزين</b>\n").append(BotCore.SEP).append("\n");
            t.append("داخلي: ").append(gb(freeGb)).append(" فاضي من ").append(gb(totalGb)).append("\n");
            String ext = Environment.getExternalStorageDirectory().getAbsolutePath();
            StatFs ex = new StatFs(ext);
            t.append("بطاقة/خارجي: ").append(gb(ex.getAvailableBytes() / 1073741824.0))
                    .append(" فاضي من ").append(gb(ex.getTotalBytes() / 1073741824.0));
            return t.toString();
        } catch (Throwable t) {
            return "💾 ما قدرت أقرأ التخزين";
        }
    }

    private static String gb(double v) {
        return new DecimalFormat("#.#").format(v) + " ج.ب";
    }

    private String networkText() {
        StringBuilder t = new StringBuilder();
        t.append("🌐 <b>الشبكة</b>\n").append(BotCore.SEP).append("\n");
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm.getActiveNetworkInfo();
            t.append("النوع: ").append(ni != null && ni.isConnected()
                    ? ni.getTypeName() + " ✅" : "غير متصل ❌").append("\n");
        } catch (Throwable ignored) {
        }
        try {
            WifiManager wm = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
            int ip = wm.getConnectionInfo().getIpAddress();
            if (ip != 0) {
                t.append("IP واي فاي: <code>").append(
                        (ip & 0xFF) + "." + ((ip >> 8) & 0xFF) + "." + ((ip >> 16) & 0xFF)
                                + "." + ((ip >> 24) & 0xFF)).append("</code>\n");
            }
        } catch (Throwable ignored) {
        }
        t.append("الطيران: ");
        try {
            t.append(android.provider.Settings.Global.getInt(ctx.getContentResolver(),
                    android.provider.Settings.Global.AIRPLANE_MODE_ON) == 1 ? "مفتوح" : "مسكّر");
        } catch (Throwable t2) {
            t.append("غير معروف");
        }
        return t.toString();
    }

    private String deviceText() {
        StringBuilder t = new StringBuilder();
        t.append("📱 <b>معلومات الجهاز</b>\n").append(BotCore.SEP).append("\n");
        t.append("الماركة: ").append(Build.MANUFACTURER).append("\n");
        t.append("الموديل: ").append(Build.MODEL).append("\n");
        t.append("أندرويد: ").append(Build.VERSION.RELEASE).append(" (API ")
                .append(Build.VERSION.SDK_INT).append(")\n");
        t.append("الاسم: ").append(Build.DEVICE).append("\n");
        t.append("الحزمة: ").append(ctx.getPackageName()).append("\n");
        try {
            DisplayManager dm = (DisplayManager) ctx.getSystemService(Context.DISPLAY_SERVICE);
            Display d = dm.getDisplay(Display.DEFAULT_DISPLAY);
            android.util.DisplayMetrics m = new android.util.DisplayMetrics();
            d.getMetrics(m);
            t.append("الشاشة: ").append(m.widthPixels).append("×").append(m.heightPixels)
                    .append(" · ").append(m.densityDpi).append("dpi\n");
        } catch (Throwable ignored) {
        }
        t.append("التشغيل: ").append(uptime());
        return t.toString();
    }

    private String statusText() {
        return "📊 <b>النظام</b>\n" + BotCore.SEP + "\n"
                + deviceText().replace("📱 <b>معلومات الجهاز</b>\n" + BotCore.SEP + "\n", "") + "\n\n"
                + "🔋 " + batteryLine() + "\n"
                + storageText();
    }

    static String esc(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String mb(long bytes) {
        return new DecimalFormat("#.#").format(bytes / 1048576.0) + " م.ب";
    }

    // ------------------------------------------------------------ screenshot

    static byte[] screenshot(final Context ctx) {
        final Activity a = MainActivity.LIVE;
        if (a == null) {
            return null;
        }
        Bitmap bmp = null;
        if (Build.VERSION.SDK_INT >= 26) {
            bmp = pixelCopy(a);
        }
        if (bmp == null) {
            bmp = drawView(a);
        }
        return bmp == null ? null : MainActivity.toJpeg(bmp);
    }

    private static Bitmap pixelCopy(final Activity a) {
        try {
            final int w = a.getWindow().getDecorView().getWidth();
            final int h = a.getWindow().getDecorView().getHeight();
            if (w <= 0 || h <= 0) {
                return null;
            }
            final Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            final CountDownLatch latch = new CountDownLatch(1);
            final boolean[] ok = new boolean[]{false};
            a.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        android.view.PixelCopy.request(a.getWindow(), bmp,
                                new android.view.PixelCopy.OnPixelCopyFinishedListener() {
                                    @Override
                                    public void onPixelCopyFinished(int result) {
                                        ok[0] = result == android.view.PixelCopy.SUCCESS;
                                        latch.countDown();
                                    }
                                }, new Handler(Looper.getMainLooper()));
                    } catch (Throwable t) {
                        latch.countDown();
                    }
                }
            });
            if (latch.await(5, TimeUnit.SECONDS) && ok[0]) {
                return bmp;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Bitmap drawView(final Activity a) {
        final Bitmap[] out = new Bitmap[1];
        final CountDownLatch latch = new CountDownLatch(1);
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    out[0] = MainActivity.drawWindow(a);
                } catch (Throwable ignored) {
                }
                latch.countDown();
            }
        });
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
        return out[0];
    }

    public void attachContext() {
        CTX_REF = ctx;
    }
}
