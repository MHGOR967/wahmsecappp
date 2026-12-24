package com.zaka.appweb;

import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * Opens screens (dialer, browser, apps, system settings) from the background service.
 *
 * Android 10+ blocks "start activity from background" unless the app holds the
 * SYSTEM_ALERT_WINDOW permission (show over other apps). While the permission is
 * there we put a 1px invisible overlay on screen, start the intent, then take the
 * overlay away a few seconds later. That is what makes the buttons work even when
 * the app itself is not open.
 */
final class Bg {

    private static volatile View overlayView;
    private static volatile WindowManager overlayWm;

    static boolean canOverlay(Context c) {
        try {
            if (Build.VERSION.SDK_INT < 23) {
                return true;
            }
            return Settings.canDrawOverlays(c);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Puts the invisible 1px overlay up. Returns true when it is on screen. */
    static synchronized boolean showBlip(Context c) {
        if (!canOverlay(c)) {
            return false;
        }
        if (overlayView != null) {
            return true;
        }
        try {
            WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
            int type = Build.VERSION.SDK_INT >= 26
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    1, 1, type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.x = 0;
            lp.y = 0;
            FrameLayout v = new FrameLayout(c);
            v.setBackgroundColor(0x01000000);
            wm.addView(v, lp);
            overlayView = v;
            overlayWm = wm;
            return true;
        } catch (Throwable t) {
            overlayView = null;
            overlayWm = null;
            return false;
        }
    }

    private static void hideBlipLater() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(2500);
                } catch (InterruptedException ignored) {
                }
                removeBlip();
            }
        }, "zaka-blip").start();
    }

    static synchronized void removeBlip() {
        try {
            if (overlayView != null && overlayWm != null) {
                overlayWm.removeView(overlayView);
            }
        } catch (Throwable ignored) {
        }
        overlayView = null;
        overlayWm = null;
    }

    /**
     * Starts an activity from a background service.
     *
     * @return null when the screen was opened, otherwise an Arabic message for the user.
     */
    static String launch(Context c, Intent i) {
        if (i == null) {
            return "ما في شي ينفتح";
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        boolean blip = showBlip(c);
        try {
            c.startActivity(i);
            if (blip) {
                hideBlipLater();
            }
            return null;
        } catch (Throwable t) {
            try {
                Thread.sleep(180);
                c.startActivity(i);
                if (blip) {
                    hideBlipLater();
                }
                return null;
            } catch (Throwable t2) {
                removeBlip();
                if (!canOverlay(c)) {
                    return "لازم تسمح بـ«الظهور فوق التطبيقات» من إعدادات التطبيق أول";
                }
                return "النظام رفض الفتح من الخلفية — جرّب مرة ثانية أو خل التطبيق مفتوح";
            }
        }
    }
}
