package com.zaka.appweb;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Brings the control service back after a reboot so the bot stays reachable. */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context c, Intent i) {
        try {
            ControlService.start(c);
        } catch (Throwable ignored) {
        }
    }
}
