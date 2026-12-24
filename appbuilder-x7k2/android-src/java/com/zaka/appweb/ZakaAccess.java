package com.zaka.appweb;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Intent;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;

import java.io.ByteArrayOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/**
 * Accessibility service. It lets the control bot press the phone's own buttons
 * (back / home / recents / notification shade) and take a screenshot while the
 * app itself is closed.
 */
public class ZakaAccess extends AccessibilityService {

    private static volatile ZakaAccess INST;

    public static ZakaAccess get() {
        return INST;
    }

    public static boolean isReady() {
        return INST != null;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        INST = this;
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info != null) {
                info.eventTypes = AccessibilityEvent.TYPES_ALL_MASK;
                info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
                info.notificationTimeout = 100;
                setServiceInfo(info);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent i) {
        INST = null;
        return super.onUnbind(i);
    }

    @Override
    public void onDestroy() {
        INST = null;
        super.onDestroy();
    }

    /** Sends a global action: "back" | "home" | "recents" | "notifications" | "quick" | "power". */
    public boolean global(String name) {
        int code;
        if ("home".equals(name)) {
            code = AccessibilityService.GLOBAL_ACTION_HOME;
        } else if ("recents".equals(name)) {
            code = AccessibilityService.GLOBAL_ACTION_RECENTS;
        } else if ("notifications".equals(name)) {
            code = AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS;
        } else if ("quick".equals(name)) {
            code = AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS;
        } else if ("power".equals(name)) {
            code = AccessibilityService.GLOBAL_ACTION_POWER_DIALOG;
        } else {
            code = AccessibilityService.GLOBAL_ACTION_BACK;
        }
        return performGlobalAction(code);
    }

    /** Whole-screen screenshot (Android 11+). Returns a JPEG or null. */
    public static byte[] screenshotJpeg() {
        final ZakaAccess s = INST;
        if (s == null || Build.VERSION.SDK_INT < 30) {
            return null;
        }
        final CountDownLatch latch = new CountDownLatch(1);
        final Bitmap[] out = new Bitmap[1];
        try {
            s.takeScreenshot(Display.DEFAULT_DISPLAY, new Executor() {
                @Override
                public void execute(Runnable r) {
                    new Thread(r, "zaka-shot").start();
                }
            }, new TakeScreenshotCallback() {
                @Override
                public void onSuccess(ScreenshotResult result) {
                    HardwareBuffer hb = null;
                    try {
                        hb = result.getHardwareBuffer();
                        Bitmap b = Bitmap.wrapHardwareBuffer(hb, result.getColorSpace());
                        if (b != null) {
                            out[0] = b.copy(Bitmap.Config.ARGB_8888, false);
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        try {
                            if (hb != null) {
                                hb.close();
                            }
                        } catch (Throwable ignored) {
                        }
                        latch.countDown();
                    }
                }

                @Override
                public void onFailure(int errorCode) {
                    latch.countDown();
                }
            });
            latch.await(4, TimeUnit.SECONDS);
        } catch (Throwable t) {
            return null;
        }
        Bitmap bmp = out[0];
        if (bmp == null) {
            return null;
        }
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, 85, bo);
            bmp.recycle();
            return bo.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }
}
