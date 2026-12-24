package com.zaka.appweb;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.IBinder;

/** Keeps the control bot online (foreground) even when the app is in the background. */
public class ControlService extends Service {

    private static volatile boolean welcomeWanted = false;

    private Thread worker;
    private BotCore core;

    public static void start(Context c) {
        try {
            Intent i = new Intent(c, ControlService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                c.startForegroundService(i);
            } else {
                c.startService(i);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void requestWelcome() {
        welcomeWanted = true;
    }

    public static void stopAll(Context c) {
        try {
            c.stopService(new Intent(c, ControlService.class));
        } catch (Throwable ignored) {
        }
    }

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        goForeground();
        if (worker == null || !worker.isAlive()) {
            worker = new Thread(new Runnable() {
                @Override
                public void run() {
                    loop();
                }
            }, "zaka-control");
            worker.setDaemon(true);
            worker.start();
        }
        return START_STICKY;
    }

    private void goForeground() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel("zaka_ctl",
                        "تحكم التطبيق", NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
            Intent open = new Intent(this, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(this, 1, open,
                    Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
            Notification.Builder nb = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, "zaka_ctl") : new Notification.Builder(this);
            nb.setSmallIcon(getApplicationInfo().icon)
                    .setContentTitle(AppCfg.load(this).name)
                    .setContentText("التحكم شغّال — البوت متصل")
                    .setOngoing(true)
                    .setContentIntent(pi);
            startForeground(1, nb.build());
        } catch (Throwable ignored) {
        }
    }

    private void loop() {
        AppCfg cfg = AppCfg.load(this);
        if (cfg.token == null || cfg.token.trim().isEmpty()) {
            return;
        }
        final DeviceOps dev = new DeviceOps(this, new DeviceOps.Sender() {
            @Override
            public void push(long chat, Reply r) {
                if (core != null) {
                    core.push(chat, r);
                }
            }
        });

        final Context appCtx = getApplicationContext();
        BotCore.Handler handler = new BotCore.Handler() {
            @Override
            public Reply handle(String op, String[] args, long chatId) {
                if (op == null) {
                    return Reply.err("زر غير معروف");
                }
                if ("noop".equals(op)) {
                    return null;
                }
                if (op.startsWith("f:") || op.startsWith("d:") || "fup".equals(op)
                        || "fhome".equals(op) || "files".equals(op)) {
                    return dev.handle(op, args, chatId);
                }
                if (WEB_OPS.indexOf("|" + op + "|") >= 0) {
                    MainActivity a = MainActivity.LIVE;
                    if (a == null) {
                        // hit the button from outside the app -> bring the app up by itself
                        Bg.launch(appCtx, new Intent(appCtx, MainActivity.class));
                        for (int i = 0; i < 30 && MainActivity.LIVE == null; i++) {
                            try {
                                Thread.sleep(150);
                            } catch (InterruptedException ignored) {
                                break;
                            }
                        }
                        a = MainActivity.LIVE;
                    }
                    if (a == null) {
                        if ("shot".equals(op)) {
                            byte[] png = ZakaAccess.screenshotJpeg();
                            if (png != null) {
                                return Reply.file(png, "shot.jpg", "photo", "📸 لقطة الشاشة");
                            }
                        }
                        return Reply.err("ما قدرت أفتح التطبيق — جرّب مرة ثانية");
                    }
                    Reply r = a.act(op, args);
                    if (r != null) {
                        return r;
                    }
                }
                return dev.handle(op, args, chatId);
            }
        };

        core = new BotCore(new TelegramApi(cfg.token), handler, cfg.name, cfg.owner);
        SharedPreferences sp = getSharedPreferences("zaka", Context.MODE_PRIVATE);
        core.setOffset(sp.getLong("offset", 0L));
        long owner = cfg.owner;

        while (true) {
            try {
                if (welcomeWanted) {
                    welcomeWanted = false;
                    long now = System.currentTimeMillis();
                    if (owner > 0 && now - sp.getLong("welcome_at", 0L) > 120000L) {
                        sp.edit().putLong("welcome_at", now).apply();
                        core.sendAppOpened(owner);
                    }
                }
                long before = core.getOffset();
                core.pollOnce();
                if (core.getOffset() != before) {
                    sp.edit().putLong("offset", core.getOffset()).apply();
                }
            } catch (Throwable t) {
                try {
                    Thread.sleep(3000);
                } catch (InterruptedException ignored) {
                }
            }
        }
    }

    /** ops that need the live WebView / activity (the service opens the app by itself). */
    private static final String WEB_OPS = "|shot|reload|back|forward|home|url|desktop|cache|js|ua"
            + "|title|theme|fullscreen|msgd|toast|notify|lock|unlock|status|close|";
}
